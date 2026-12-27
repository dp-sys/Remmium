(() => {
  if (window.__remmiumMedia || !window.RemmiumMedia) return;
  window.__remmiumMedia = true;
  const bridge = window.RemmiumMedia, frame = window.__remmiumFrameId || (window.__remmiumFrameId = Math.random().toString(36).slice(2));
  const videos = new WeakSet(), roots = new WeakSet(), blobs = new Map(), mse = new Map(), mimeBySource = new WeakMap();
  const ids = new WeakMap(), encrypted = new WeakSet(), acknowledged = new Map(), playedVideos = new WeakSet();
  const watched = new Set(), running = new WeakMap(), canvasTargets = new WeakMap();
  let sequence = 0, active = null, button = null, pending = false, allowed = 0;
  let position = 1, travel = 0, drag = null, suppressClick = false;
  const clamp = (value, min, max) => Math.max(min, Math.min(max, value));
  const send = (type, data = {}) => {
    try { bridge.postMessage(JSON.stringify({type, frame, page: location.href, ...data})); } catch (_) {}
  };
  const absolute = url => { try { return new URL(url, location.href).href; } catch (_) { return ''; } };
  const report = (url, mime, size, explicit = false, label = '', original = url) => {
    url = absolute(url);
    if (/^https?:/.test(url) && (/(video|audio|mpegurl|dash\+xml)/i.test(mime || '') || /\.(m3u8|mpd|mp4|webm|m4a|mp3|aac|ogg)([?#]|$)/i.test(url)))
      send('resource', {url, original: absolute(original), mime: mime || '', size: Number(size) || 0, player: active ? ids.get(active) : 0, explicit, label});
  };
  const originalFetch = window.fetch;
  if (originalFetch) window.fetch = function (...args) {
    const original = args[0] instanceof Request ? args[0].url : String(args[0]);
    return originalFetch.apply(this, args).then(response => {
      report(response.url, response.headers.get('content-type'), response.headers.get('content-length'), false, '', original);
      return response;
    });
  };
  const originalOpen = XMLHttpRequest.prototype.open;
  XMLHttpRequest.prototype.open = function (...args) {
    const original = String(args[1]);
    this.addEventListener('loadend', () => {
      try { report(this.responseURL, this.getResponseHeader('content-type'), this.getResponseHeader('content-length'), false, '', original); } catch (_) {}
    }, {once: true});
    return originalOpen.apply(this, args);
  };
  const makeUrl = URL.createObjectURL;
  URL.createObjectURL = function (value) {
    const url = makeUrl.call(this, value);
    if (value instanceof Blob) blobs.set(url, value);
    else if (typeof MediaSource !== 'undefined' && value instanceof MediaSource) mse.set(url, value);
    return url;
  };
  const revoke = URL.revokeObjectURL;
  URL.revokeObjectURL = function (url) { blobs.delete(url); mse.delete(url); return revoke.call(this, url); };
  if (typeof MediaSource !== 'undefined') {
    const addSourceBuffer = MediaSource.prototype.addSourceBuffer;
    MediaSource.prototype.addSourceBuffer = function(mime) {
      const buffer = addSourceBuffer.call(this, mime);
      mimeBySource.set(this, [...(mimeBySource.get(this) || []), String(mime)]);
      return buffer;
    };
  }
  const describe = (video, thumbnail = false) => {
    const src = video.currentSrc || video.src || video.querySelector('source')?.src || '';
    let poster = absolute(video.poster || '');
    if (!video.poster) poster = '';
    if (thumbnail) {
      try {
        const canvas = document.createElement('canvas'); canvas.width = 160; canvas.height = 90;
        canvas.getContext('2d').drawImage(video, 0, 0, 160, 90);
        poster = canvas.toDataURL('image/jpeg', .65);
      } catch (_) {}
    }
    return {player: ids.get(video), src, poster, duration: Number.isFinite(video.duration) ? video.duration : -1,
      width: video.videoWidth, height: video.videoHeight, title: document.title.slice(0, 200),
      drm: encrypted.has(video) || !!video.mediaKeys, blob: blobs.has(src), mse: mse.has(src),
      blobSize: blobs.get(src)?.size || 0, blobMime: blobs.get(src)?.type || '', mseMime: (mimeBySource.get(mse.get(src)) || []).join(',')};
  };
  const present = video => video && (video.isConnected || canvasTargets.get(video)?.isConnected);
  const hide = () => {
    if (drag) { suppressClick = true; drag = null; }
    if (button) button.style.setProperty('display','none','important');
  };
  function gone() {
    if (active) send('stopped', {player: ids.get(active)});
    active = null; allowed = 0; hide();
  }
  function schedule() {
    if (!pending) { pending = true; requestAnimationFrame(layout); }
  }
  function makeButton() {
    if (button) return;
    button = document.createElement('button');
    button.setAttribute('aria-label', 'Download playing media; drag left or right to move');
    button.setAttribute('data-remmium-media-control', '');
    const svg = document.createElementNS('http://www.w3.org/2000/svg', 'svg');
    svg.setAttribute('viewBox', '0 0 24 24');
    svg.setAttribute('aria-hidden', 'true');
    svg.style.cssText = 'width:24px!important;height:24px!important;margin:4px!important;display:block!important;pointer-events:none!important;';
    const path = document.createElementNS('http://www.w3.org/2000/svg', 'path');
    path.setAttribute('d', 'M12 3 V15 M7 10 L12 15 L17 10 M4 17 V21 H20 V17');
    path.setAttribute('fill', 'none'); path.setAttribute('stroke', 'white'); path.setAttribute('stroke-width', '1.7');
    path.setAttribute('stroke-linecap', 'round'); path.setAttribute('stroke-linejoin', 'round');
    svg.appendChild(path); button.appendChild(svg);
    button.style.cssText = 'all:initial!important;position:fixed!important;z-index:2147483647!important;width:32px!important;height:32px!important;display:none!important;box-sizing:border-box!important;color:white!important;background:#202632e6!important;border-radius:16px!important;cursor:pointer!important;touch-action:none!important;user-select:none!important;-webkit-user-select:none!important;';
    button.addEventListener('pointerdown', event => {
      if (!event.isTrusted || !event.isPrimary || event.button !== 0 || !present(active) || allowed !== ids.get(active)) return;
      suppressClick = false;
      drag = {id: event.pointerId, player: allowed, x: event.clientX, y: event.clientY, position, moved: false};
      try { button.setPointerCapture(event.pointerId); } catch (_) {}
      event.stopPropagation();
    });
    const move = event => {
      if (!drag || drag.id !== event.pointerId) return;
      event.stopPropagation();
      const dx = event.clientX - drag.x, dy = event.clientY - drag.y;
      if (Math.abs(dx) > 6 || Math.abs(dy) > 6) drag.moved = true;
      if (drag.moved) {
        suppressClick = true;
        if (travel > 0) position = clamp(drag.position + dx / travel, 0, 1);
        schedule();
      }
    };
    button.addEventListener('pointermove', move);
    button.addEventListener('pointerup', event => {
      if (!drag || drag.id !== event.pointerId) return;
      move(event);
      if (drag.moved && allowed === drag.player) send('position', {player: allowed, position});
      drag = null;
    });
    const cancelDrag = event => {
      if (!drag || drag.id !== event.pointerId) return;
      event.stopPropagation();
      if (drag.moved && allowed === drag.player) send('position', {player: allowed, position});
      suppressClick = true;
      drag = null;
    };
    button.addEventListener('pointercancel', cancelDrag);
    button.addEventListener('lostpointercapture', cancelDrag);
    for (const event of ['touchstart','touchmove','touchend','touchcancel'])
      button.addEventListener(event, value => value.stopPropagation(), {passive: true});
    button.addEventListener('click', event => {
      event.stopPropagation(); event.preventDefault();
      if (suppressClick) { suppressClick = false; return; }
      if (!event.isTrusted || !present(active) || allowed !== ids.get(active)) return;
      send('select', describe(active, true));
    });
  }
  function layout() {
    pending = false;
    if (!present(active)) { gone(); return; }
    if (allowed !== ids.get(active)) { hide(); return; }
    let box = active.getBoundingClientRect();
    const canvas = canvasTargets.get(active);
    if (canvas?.isConnected && (!active.isConnected || box.width < 32 || box.height < 32 || box.bottom < 0 || box.top > innerHeight || box.right < 0 || box.left > innerWidth || getComputedStyle(active).visibility === 'hidden' || getComputedStyle(active).opacity === '0'))
      box = canvas.getBoundingClientRect();
    const left = Math.max(0, box.left), right = Math.min(innerWidth, box.right);
    const top = Math.max(0, box.top), bottom = Math.min(innerHeight, box.bottom);
    if (right - left < 32 || bottom - top < 32) { hide(); schedule(); return; }
    makeButton();
    const fs = document.fullscreenElement;
    const parent = fs && fs !== active ? fs : document.documentElement;
    if (button.parentNode !== parent) parent.appendChild(button);
    button.style.setProperty('display', 'block', 'important');
    const inset = Math.min(4, (right - left - 32) / 2);
    travel = right - left - 32 - inset * 2;
    button.style.setProperty('top', Math.min(bottom - 32, top + 4) + 'px', 'important');
    button.style.setProperty('left', (left + inset + travel * position) + 'px', 'important');
    schedule();
  }
  function playing(video) {
    if (!present(video)) return;
    running.set(video, true);
    if (active === video && playedVideos.has(video)) { send('updated', describe(video)); return; }
    playedVideos.add(video);
    allowed = 0; hide();
    active = video;
    for (const source of video.querySelectorAll('source[src]')) report(source.src, source.type, 0, true, source.getAttribute('label') || source.dataset.resolution || '');
    send('played', describe(video));
  }
  function watch(video) {
    watched.add(video);
    if (videos.has(video)) return;
    videos.add(video); ids.set(video, ++sequence);
    video.addEventListener('play', () => playing(video));
    video.addEventListener('playing', () => { if (!playedVideos.has(video)) playing(video); else if (active === video) send('updated', describe(video)); });
    video.addEventListener('pause', () => running.set(video, false));
    video.addEventListener('ended', () => running.set(video, false));
    video.addEventListener('loadedmetadata', () => { if (active === video) send('updated', describe(video)); });
    video.addEventListener('encrypted', () => { encrypted.add(video); if (active === video) send('updated', describe(video)); });
    video.addEventListener('emptied', () => { if (active === video) gone(); });
    if (!video.paused && !video.ended && video.readyState >= 2) playing(video);
  }
  function scan(root) {
    if (!root || roots.has(root)) return;
    roots.add(root);
    const capture = event => {
      const video = event.target;
      if (!(video instanceof HTMLVideoElement)) return;
      watch(video);
      if (event.type === 'play' || !playedVideos.has(video) || !running.get(video) || active === video) playing(video);
    };
    root.addEventListener('play', capture, true);
    root.addEventListener('playing', capture, true);
    const visit = node => {
      if (node instanceof HTMLVideoElement) watch(node);
      if (node.shadowRoot) scan(node.shadowRoot);
      if (node.querySelectorAll) node.querySelectorAll('*').forEach(e => {
        if (e instanceof HTMLVideoElement) watch(e);
        if (e.shadowRoot) scan(e.shadowRoot);
      });
    };
    visit(root);
    new MutationObserver(records => {
      records.forEach(record => record.addedNodes.forEach(visit));
      if (active && !present(active)) gone();
    }).observe(root, {subtree: true, childList: true});
  }
  const attach = Element.prototype.attachShadow;
  Element.prototype.attachShadow = function (...args) { const root = attach.apply(this, args); scan(root); return root; };
  const originalPlay = HTMLMediaElement.prototype.play;
  HTMLMediaElement.prototype.play = function (...args) {
    if (this instanceof HTMLVideoElement) watch(this);
    return originalPlay.apply(this, args);
  };
  // Canvas-backed players can draw or upload a genuine playing video that is hidden or detached.
  function canvasVideo(source, canvas) {
    if (!(source instanceof HTMLVideoElement) || !(canvas instanceof HTMLCanvasElement) || !canvas.isConnected) return;
    canvasTargets.set(source, canvas);
    if (!watched.has(source)) watch(source);
    if (!source.paused && !source.ended && source.readyState >= 2 && !running.get(source)) playing(source);
  }
  if (typeof CanvasRenderingContext2D !== 'undefined') {
    const draw = CanvasRenderingContext2D.prototype.drawImage;
    CanvasRenderingContext2D.prototype.drawImage = function (source, ...args) {
      const result = draw.call(this, source, ...args);
      canvasVideo(source, this.canvas);
      return result;
    };
  }
  for (const type of [window.WebGLRenderingContext, window.WebGL2RenderingContext]) {
    if (!type) continue;
    for (const name of ['texImage2D','texSubImage2D']) {
      if (!Object.prototype.hasOwnProperty.call(type.prototype, name)) continue;
      const upload = type.prototype[name];
      type.prototype[name] = function (...args) {
        const result = upload.apply(this, args);
        const source = args.find(arg => arg instanceof HTMLVideoElement);
        if (source) canvasVideo(source, this.canvas);
        return result;
      };
    }
  }
  scan(document);
  document.addEventListener('fullscreenchange', schedule);
  window.addEventListener('pagehide', gone);
  setInterval(() => {
    for (const video of watched) {
      if (!present(video)) { watched.delete(video); running.delete(video); continue; }
      const isPlaying = !video.paused && !video.ended && video.readyState >= 2;
      if (isPlaying && !running.get(video)) playing(video);
      else if (!isPlaying && (video.paused || video.ended)) running.set(video, false);
    }
    if (!active) return;
    if (!present(active)) gone();
    else send('alive', {player: ids.get(active)});
  }, 1500);
  bridge.onmessage = async event => {
    let command;
    try { command = JSON.parse(event.data); } catch (_) { return; }
    if (command.type === 'overlay') {
      allowed = command.show && active && command.player === ids.get(active) ? command.player : 0;
      if (allowed) {
        if (!drag && Number.isFinite(command.position)) position = clamp(command.position, 0, 1);
        schedule();
      } else hide();
      return;
    }
    if (command.type === 'ack') {
      const key = command.id + ':' + command.offset;
      const resolve = acknowledged.get(key);
      if (resolve) { acknowledged.delete(key); resolve(); }
      return;
    }
    if (command.type !== 'blob' || typeof command.id !== 'string' || !blobs.has(command.url)) return;
    try {
      const blob = blobs.get(command.url);
      for (let offset = 0; offset < blob.size; offset += 49152) {
        const bytes = new Uint8Array(await blob.slice(offset, offset + 49152).arrayBuffer());
        let binary = ''; for (const byte of bytes) binary += String.fromCharCode(byte);
        await new Promise((resolve, reject) => {
          const key = command.id + ':' + offset;
          const timer = setTimeout(() => { acknowledged.delete(key); reject(new Error('No acknowledgement')); }, 15000);
          acknowledged.set(key, () => { clearTimeout(timer); resolve(); });
          send('chunk', {id: command.id, offset, data: btoa(binary), total: blob.size});
        });
      }
      send('complete', {id: command.id, total: blob.size});
    } catch (_) { send('blobError', {id: command.id}); }
  };
})();
