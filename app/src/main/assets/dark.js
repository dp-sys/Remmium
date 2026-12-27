(() => {
  if (window.__remmiumDark) return window.__remmiumDark();
  if (!document.body || !document.documentElement) return false;
  const attr = 'data-remmium-dark-palette';
  const base = 'html{color-scheme:dark!important;background-color:#181b21!important;color:#e9edf5!important}';
  let sheet, style, adopted = false, suspended = false, request = 0;
  try {
    if ('adoptedStyleSheets' in document && typeof CSSStyleSheet === 'function') {
      sheet = new CSSStyleSheet();
      sheet.replaceSync(base);
      document.adoptedStyleSheets = [...document.adoptedStyleSheets, sheet];
      adopted = true;
    }
  } catch (_) { sheet = null; }
  if (!sheet) {
    style = document.createElement('style');
    style.textContent = base;
    (document.head || document.documentElement).appendChild(style);
    sheet = style.sheet;
    if (!sheet) { style.remove(); return false; }
  }
  const pending = new Set(), palettes = new Map();
  const media = 'video,audio,img,picture,canvas,iframe,object,embed,svg,source,[data-remmium-media-control]';
  function rgba(value) {
    if (!/^rgba?\(/i.test(value)) return null;
    const v = value.match(/[\d.]+/g);
    if (!v || v.length < 3) return null;
    const n = v.map(Number);
    if (n.length === 4 && n[3] <= .05) return null;
    return [n[0], n[1], n[2], n.length === 4 ? n[3] : 1];
  }
  const luminance = rgb => .2126 * rgb[0] + .7152 * rgb[1] + .0722 * rgb[2];
  function converted(value, kind) {
    const rgb = rgba(value);
    if (!rgb) return '';
    const light = luminance(rgb);
    const foreground = kind === 'text';
    if (foreground ? light >= 155 : light < 105) return '';
    const target = foreground ? 205 + (155 - light) * .20 : (kind === 'border' ? 48 : 23) + (255 - light) * .13;
    const channels = rgb.slice(0, 3).map(c => Math.max(0, Math.min(255, Math.round((target + (c-light) * (foreground ? .65 : .32)) / 8) * 8)));
    return 'rgba(' + channels.join(',') + ',' + Math.round(rgb[3] * 10) / 10 + ')';
  }
  function authoredDark() {
    const body = getComputedStyle(document.body), root = getComputedStyle(document.documentElement);
    const background = rgba(body.backgroundColor) || rgba(root.backgroundColor);
    if (background) return luminance(background) < 100;
    return (root.colorScheme || body.colorScheme || '').split(' ').includes('dark') &&
      matchMedia('(prefers-color-scheme: dark)').matches;
  }
  function ruleFor(element) {
    if (element.closest(media)) return '';
    const computed = getComputedStyle(element);
    const declarations = [];
    const add = (property, color, kind) => {
      const value = converted(color, kind);
      if (value) declarations.push(property + ':' + value + '!important');
    };
    add('background-color', computed.backgroundColor, 'background');
    add('color', computed.color, 'text');
    for (const side of ['Top','Right','Bottom','Left']) {
      if (computed['border'+side+'Style'] !== 'none' && computed['border'+side+'Style'] !== 'hidden')
        add('border-'+side.toLowerCase()+'-color', computed['border'+side+'Color'], 'border');
    }
    const key = declarations.join(';');
    if (!key) return '';
    if (palettes.has(key)) return palettes.get(key);
    if (palettes.size >= 2048) return '';
    const id = String(palettes.size + 1);
    try { sheet.insertRule('['+attr+'="'+id+'"]{'+key+'}', sheet.cssRules.length); }
    catch (_) { return ''; }
    palettes.set(key, id);
    return id;
  }
  function queue(element) {
    if (!element || element.nodeType !== 1 || element.closest(media)) return;
    pending.add(element);
    element.querySelectorAll('*').forEach(child => { if (!child.closest(media)) pending.add(child); });
  }
  function schedule() {
    if (!request && pending.size) request = setTimeout(() => { request = 0; flush(); }, 40);
  }
  function flush() {
    if (!document.body || !document.documentElement) return;
    sheet.disabled = true;
    if (suspended || document.fullscreenElement || document.webkitFullscreenElement) return;
    if (authoredDark()) { pending.clear(); return; }
    if (adopted && !document.adoptedStyleSheets.includes(sheet))
      document.adoptedStyleSheets = [...document.adoptedStyleSheets, sheet];
    const batch = [];
    for (const element of pending) {
      pending.delete(element);
      if (element.isConnected) batch.push([element, ruleFor(element)]);
      if (batch.length >= 240) break;
    }
    for (const [element, id] of batch) {
      if (id) element.setAttribute(attr, id); else element.removeAttribute(attr);
    }
    sheet.disabled = false;
    if (pending.size) schedule();
  }
  function apply() {
    queue(document.documentElement);
    flush();
    return true;
  }
  const observer = new MutationObserver(records => {
    for (const record of records) {
      if (record.type === 'attributes') queue(record.target);
      else if (record.target.nodeName === 'STYLE' || Array.from(record.addedNodes).some(node => node.nodeName === 'STYLE' || node.nodeName === 'LINK')) queue(document.documentElement);
      else record.addedNodes.forEach(queue);
    }
    schedule();
  });
  observer.observe(document.documentElement, {subtree:true, childList:true, attributes:true, attributeFilter:['class','style','hidden']});
  const preference = matchMedia('(prefers-color-scheme: dark)');
  if (preference.addEventListener) preference.addEventListener('change', apply);
  else if (preference.addListener) preference.addListener(apply);
  document.addEventListener('fullscreenchange', apply);
  document.addEventListener('webkitfullscreenchange', apply);
  window.__remmiumDark = apply;
  window.__remmiumDarkSuspend = value => { suspended = !!value; if (suspended) sheet.disabled = true; else apply(); };
  window.__remmiumDarkStop = () => {
    observer.disconnect();
    if (request) clearTimeout(request);
    document.removeEventListener('fullscreenchange', apply);
    document.removeEventListener('webkitfullscreenchange', apply);
    if (preference.removeEventListener) preference.removeEventListener('change', apply);
    else if (preference.removeListener) preference.removeListener(apply);
    if (adopted) document.adoptedStyleSheets = document.adoptedStyleSheets.filter(s => s !== sheet);
    else if (style) style.remove();
    document.querySelectorAll('['+attr+']').forEach(el => el.removeAttribute(attr));
    delete window.__remmiumDark;
    delete window.__remmiumDarkSuspend;
    delete window.__remmiumDarkStop;
  };
  return apply();
})();
