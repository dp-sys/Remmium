(() => {
  if (window.__remmiumDownload || !window.RemmiumDownload) return;
  window.__remmiumDownload = true;
  const bridge = window.RemmiumDownload, frame = window.__remmiumFrameId || (window.__remmiumFrameId = Math.random().toString(36).slice(2));
  const nativeFetch = window.fetch?.bind(window), requests = new Map(), acks = new Map();
  const send = (type, data = {}) => {
    try { bridge.postMessage(JSON.stringify({type, frame, page: location.href, ...data})); } catch (_) {}
  };
  const ready = () => send('ready');
  ready();
  window.__remmiumDownloadReady = ready;
  document.addEventListener('DOMContentLoaded', ready);
  window.addEventListener('pageshow', ready);
  document.addEventListener('click', event => {
    if (!event.isTrusted) return;
    const anchor = event.composedPath().find(node => node instanceof HTMLAnchorElement && /^https?:/.test(node.href));
    if (anchor) send('link', {url: anchor.href});
  }, true);
  function cancel(id) {
    requests.get(id)?.abort();
    for (const [key, reject] of acks) if (key.startsWith(id + ':')) { reject(false); acks.delete(key); }
  }
  window.addEventListener('pagehide', () => {
    for (const id of requests.keys()) cancel(id);
    send('gone');
  });
  bridge.onmessage = async event => {
    let cmd;
    try { cmd = JSON.parse(event.data); } catch (_) { return; }
    if (typeof cmd.id !== 'string') return;
    if (cmd.type === 'cancel') { cancel(cmd.id); return; }
    if (cmd.type === 'ack') {
      const key = cmd.id + ':' + cmd.offset, resolve = acks.get(key);
      if (resolve) { acks.delete(key); resolve(true); }
      return;
    }
    if (cmd.type !== 'start' || requests.has(cmd.id) || !nativeFetch) return;
    const controller = new AbortController();
    requests.set(cmd.id, controller);
    try {
      const url = new URL(cmd.url);
      if (!/^https?:$/.test(url.protocol) || url.username || url.password) throw Error();
      const options = {method:'GET', credentials:'include', redirect:'follow', cache:'no-store', signal:controller.signal};
      try {
        const source = new URL(cmd.referrer);
        if (source.origin === self.origin) options.referrer = source.href;
      } catch (_) {}
      const headers = new Headers();
      for (const [name, value] of Object.entries(cmd.headers || {})) {
        if (['accept','accept-language','authorization'].includes(name.toLowerCase()) && typeof value === 'string') headers.set(name, value);
      }
      if (typeof cmd.range === 'string' && /^bytes=\d+-\d+$/.test(cmd.range)) headers.set('Range', cmd.range);
      options.headers = headers;
      const response = await nativeFetch(url.href, options);
      const mime = response.headers.get('content-type') || '';
      const encoding = response.headers.get('content-encoding') || '';
      const total = !encoding && response.type !== 'cors' ? Number(response.headers.get('content-length') || -1) : -1;
      let region = false;
      if ([403,451].includes(response.status) && response.body?.getReader) {
        const errorReader = response.body.getReader();
        try {
          const part = await errorReader.read();
          const prefix = part.value ? new TextDecoder().decode(part.value.subarray(0,4096)) : '';
          region = /geo[-_ ]?block(?:ed|ing)?|geographic(?:al)? restriction|countryblocked|regionblocked|not (?:available|allowed) in (?:your|this) (?:country|region)/i.test(prefix);
        } finally { await errorReader.cancel().catch(() => {}); }
      }
      send('start', {id:cmd.id, status:response.status, statusText:response.statusText, url:response.url, mime, total:Number.isSafeInteger(total) ? total : -1, range:response.headers.get('content-range') || '', region});
      if (!response.ok) return;
      if (!response.body?.getReader) { send('error', {id:cmd.id, reason:'Streaming response unavailable'}); return; }
      const reader = response.body.getReader();
      let offset = 0;
      try {
        while (true) {
          const item = await reader.read();
          if (item.done) break;
          for (let index = 0; index < item.value.length; index += 32768) {
            if (controller.signal.aborted) return;
            const bytes = item.value.subarray(index, index + 32768);
            let binary = '';
            for (const byte of bytes) binary += String.fromCharCode(byte);
            const key = cmd.id + ':' + offset;
            const accepted = await new Promise(resolve => {
              acks.set(key, resolve);
              send('chunk', {id:cmd.id, offset, data:btoa(binary)});
            });
            if (!accepted) return;
            offset += bytes.length;
          }
        }
        send('complete', {id:cmd.id, bytes:offset});
      } finally { await reader.cancel().catch(() => {}); }
    } catch (_) {
      if (!controller.signal.aborted) send('error', {id:cmd.id, reason:'WebView could not read the response (network or cross-origin restrictions)'});
    } finally {
      requests.delete(cmd.id);
      for (const key of acks.keys()) if (key.startsWith(cmd.id + ':')) acks.delete(key);
    }
  };
})();
