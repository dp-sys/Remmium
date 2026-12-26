(() => {
  if (window.__remmiumMedia || !window.RemmiumMedia) return;
  window.__remmiumMedia = true;
  const bridge = window.RemmiumMedia, frame = Math.random().toString(36).slice(2);
  const videos = new WeakSet(), roots = new WeakSet(), blobs = new Map(), mse = new Set();
  const ids = new WeakMap();
  let sequence = 0, active = null, encrypted = false, button = null, pending = false;
  const send = (type, data = {}) => {
    try { bridge.postMessage(JSON.stringify({type, frame, page: location.href, ...data})); } catch (_) {}
  };
  const absolute = url => { try { return new URL(url, location.href).href; } catch (_) { return ''; } };
  const report = (url, mime, size) => {
    url = absolute(url);
    if (/^https?:/.test(url) && (/(video|audio|mpegurl|dash\+xml)/i.test(mime || '') || /\.(m3u8|mpd|mp4|webm|m4a|mp3|aac|ogg)([?#]|$)/i.test(url)))
      send('resource', {url, mime: mime || '', size: Number(size) || 0, player: active ? ids.get(active) : 0});
  };
  const originalFetch = window.fetch;
  if (originalFetch) window.fetch = function (...args) {
    return originalFetch.apply(this, args).then(response => {
      report(response.url, response.headers.get('content-type'), response.headers.get('content-length'));
      return response;
    });
  };
  const originalOpen = XMLHttpRequest.prototype.open;
  XMLHttpRequest.prototype.open = function (...args) {
    this.addEventListener('loadend', () => {
      try { report(this.responseURL, this.getResponseHeader('content-type'), this.getResponseHeader('content-length')); } catch (_) {}
    }, {once: true});
    return originalOpen.apply(this, args);
  };
  const makeUrl = URL.createObjectURL;
  URL.createObjectURL = function (value) {
    const url = makeUrl.call(this, value);
    if (value instanceof Blob) blobs.set(url, value);
    else if (typeof MediaSource !== 'undefined' && value instanceof MediaSource) mse.add(url);
    return url;
  };
  const revoke = URL.revokeObjectURL;
  URL.revokeObjectURL = function (url) { blobs.delete(url); mse.delete(url); return revoke.call(this, url); };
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
      drm: encrypted || !!video.mediaKeys, blob: blobs.has(src), mse: mse.has(src)};
  };
  const playable = video => video && !video.paused && !video.ended && video.readyState >= 2 && (!Number.isFinite(video.duration) || video.duration >= 3);
  const hide = () => { if (button) button.style.display = 'none'; };
  function makeButton() {
    if (button) return;
    button = document.createElement('button');
    button.setAttribute('aria-label', 'Download playing media');
    button.textContent = '↓';
    button.style.cssText = 'all:initial!important;position:fixed!important;z-index:2147483647!important;width:32px!important;height:32px!important;display:none;box-sizing:border-box!important;text-align:center!important;line-height:32px!important;font:18px sans-serif!important;color:white!important;background:#182c2de6!important;border-radius:16px!important;cursor:pointer!important;';
    button.addEventListener('click', event => {
      if (!event.isTrusted || !playable(active)) return;
      event.stopPropagation(); event.preventDefault();
      send('select', describe(active, true));
    });
  }
  function layout() {
    pending = false;
    if (!playable(active)) { hide(); return; }
    const box = active.getBoundingClientRect();
    if (box.width < 64 || box.height < 40 || box.bottom < 0 || box.top > innerHeight || box.right < 0 || box.left > innerWidth) { hide(); return; }
    makeButton();
    const fs = document.fullscreenElement;
    const parent = fs && fs !== active ? fs : document.documentElement;
    if (button.parentNode !== parent) parent.appendChild(button);
    button.style.setProperty('display', 'block', 'important');
    button.style.setProperty('top', Math.max(0, Math.min(innerHeight - 32, box.top + 4)) + 'px', 'important');
    button.style.setProperty('left', Math.max(0, Math.min(innerWidth - 32, box.right - 36)) + 'px', 'important');
    pending = true; requestAnimationFrame(layout);
  }
  function playing(video) {
    active = video;
    send('playing', describe(video));
    if (!pending) { pending = true; requestAnimationFrame(layout); }
  }
  function watch(video) {
    if (videos.has(video)) return;
    videos.add(video); ids.set(video, ++sequence);
    video.addEventListener('play', () => playing(video));
    video.addEventListener('playing', () => playing(video));
    video.addEventListener('encrypted', () => { encrypted = true; if (active === video) send('playing', describe(video)); });
    for (const event of ['pause', 'ended', 'emptied']) video.addEventListener(event, () => {
      if (active === video) { send('stopped', {player: ids.get(video)}); active = null; hide(); }
    });
    if (playable(video)) playing(video);
  }
  function scan(root) {
    if (!root || roots.has(root)) return;
    roots.add(root);
    const visit = node => {
      if (node instanceof HTMLVideoElement) watch(node);
      if (node.shadowRoot) scan(node.shadowRoot);
      if (node.querySelectorAll) node.querySelectorAll('*').forEach(e => {
        if (e instanceof HTMLVideoElement) watch(e);
        if (e.shadowRoot) scan(e.shadowRoot);
      });
    };
    visit(root);
    new MutationObserver(records => records.forEach(record => record.addedNodes.forEach(visit))).observe(root, {subtree: true, childList: true});
  }
  const attach = Element.prototype.attachShadow;
  Element.prototype.attachShadow = function (...args) { const root = attach.apply(this, args); scan(root); return root; };
  scan(document);
  document.addEventListener('fullscreenchange', () => { if (active && !pending) layout(); });
  bridge.onmessage = async event => {
    let command;
    try { command = JSON.parse(event.data); } catch (_) { return; }
    if (command.type !== 'blob' || typeof command.id !== 'string' || !blobs.has(command.url)) return;
    try {
      const blob = blobs.get(command.url);
      for (let offset = 0; offset < blob.size; offset += 49152) {
        const bytes = new Uint8Array(await blob.slice(offset, offset + 49152).arrayBuffer());
        let binary = ''; for (const byte of bytes) binary += String.fromCharCode(byte);
        send('chunk', {id: command.id, offset, data: btoa(binary), total: blob.size});
        await new Promise(resolve => setTimeout(resolve, 0));
      }
      send('complete', {id: command.id, total: blob.size});
    } catch (_) { send('blobError', {id: command.id}); }
  };
})();
