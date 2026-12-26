(() => {
  if (window.__remmiumPicker) return;
  let selected = null, history = [], preview = false, oldDisplay = '', oldPriority = '';
  const box = document.createElement('div');
  box.style.cssText = 'position:fixed!important;z-index:2147483647!important;pointer-events:none!important;border:2px solid #36bca0!important;background:#36bca033!important;box-sizing:border-box!important;display:none;';
  document.documentElement.appendChild(box);
  const update = () => {
    if (!selected || preview) { box.style.display = 'none'; return; }
    const rect = selected.getBoundingClientRect();
    box.style.display = 'block';
    Object.assign(box.style, {left: rect.left+'px', top: rect.top+'px', width: rect.width+'px', height: rect.height+'px'});
  };
  function undoPreview() {
    if (!preview || !selected) return;
    if (oldDisplay) selected.style.setProperty('display', oldDisplay, oldPriority);
    else selected.style.removeProperty('display');
    preview = false; update();
  }
  function tap(event) {
    event.preventDefault(); event.stopImmediatePropagation(); undoPreview();
    const target = event.target;
    if (target instanceof Element && target !== box) { selected = target; history = []; update(); }
  }
  function selector() {
    if (!selected) return '';
    let node = selected; const parts = [];
    while (node && node.nodeType === 1) {
      if (node.id) {
        const id = '#'+CSS.escape(node.id);
        if (document.querySelectorAll(id).length === 1) { parts.unshift(id); break; }
      }
      const tag = CSS.escape(node.localName);
      let position = 1, sibling = node.previousElementSibling;
      while (sibling) { if (sibling.localName === node.localName) position++; sibling = sibling.previousElementSibling; }
      parts.unshift(tag+':nth-of-type('+position+')');
      node = node.parentElement;
    }
    return parts.join(' > ');
  }
  document.addEventListener('click', tap, true);
  document.addEventListener('scroll', update, true);
  window.addEventListener('resize', update);
  window.__remmiumPicker = {
    widen() { undoPreview(); if (selected?.parentElement && selected.parentElement !== document.documentElement) { history.push(selected); selected = selected.parentElement; update(); } },
    narrow() { undoPreview(); if (history.length) { selected = history.pop(); update(); } else if (selected?.firstElementChild) { selected = selected.firstElementChild; update(); } },
    preview() { if (!selected) return; if (preview) undoPreview(); else { oldDisplay = selected.style.getPropertyValue('display'); oldPriority = selected.style.getPropertyPriority('display'); selected.style.setProperty('display','none','important'); preview = true; update(); } },
    selector,
    close() { undoPreview(); document.removeEventListener('click',tap,true); document.removeEventListener('scroll',update,true); window.removeEventListener('resize',update); box.remove(); delete window.__remmiumPicker; }
  };
})();
