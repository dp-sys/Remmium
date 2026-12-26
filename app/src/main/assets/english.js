(() => {
  if (window.__remmiumEnglish) return;
  window.__remmiumEnglish = true;
  try {
    Object.defineProperty(Navigator.prototype, 'language', {get: () => 'en-US', configurable: true});
    Object.defineProperty(Navigator.prototype, 'languages', {get: () => Object.freeze(['en-US', 'en']), configurable: true});
  } catch (_) {}
  const originalFetch = window.fetch;
  if (originalFetch) window.fetch = function(input, init) {
    try {
      const headers = new Headers(init?.headers || (input instanceof Request ? input.headers : undefined));
      headers.set('Accept-Language', 'en-US,en;q=0.9');
      return originalFetch.call(this, input, {...init, headers});
    } catch (_) { return originalFetch.call(this, input, init); }
  };
  const originalSend = XMLHttpRequest.prototype.send;
  XMLHttpRequest.prototype.send = function(...args) {
    try { this.setRequestHeader('Accept-Language', 'en-US,en;q=0.9'); } catch (_) {}
    return originalSend.apply(this, args);
  };
})();
