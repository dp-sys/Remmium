(() => {
  if (window.__remmiumContext || !window.RemmiumContext) return;
  window.__remmiumContext = true;
  document.addEventListener('contextmenu', event => {
    if (!event.isTrusted) return;
    const path = event.composedPath();
    const link = path.find(node => node instanceof HTMLAnchorElement && node.href);
    const image = path.find(node => node instanceof HTMLImageElement && (node.currentSrc || node.src));
    if (!link && !image) return;
    event.preventDefault();
    window.RemmiumContext.postMessage(JSON.stringify({page: location.href, link: link?.href || '', text: (link?.innerText || link?.textContent || image?.alt || '').trim().slice(0, 5000), image: image?.currentSrc || image?.src || ''}));
  }, true);
})();
