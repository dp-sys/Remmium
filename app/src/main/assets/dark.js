(() => {
  if (window.__remmiumDark) return window.__remmiumDark();
  const id = '__remmiumDarkStyle';
  const css = 'html {color-scheme:light!important;filter:invert(1) hue-rotate(180deg)!important;background:#fff!important} img,video,canvas,iframe,svg image {filter:invert(1) hue-rotate(180deg)!important}';
  let sheet = null;
  let adopted = false;
  function luminance(value) {
    const matches = value.match(/[\d.]+/g);
    const channels = matches && matches.map(Number);
    if (!channels || channels.length < 3 || channels.length === 4 && channels[3] < .1) return null;
    return .2126 * channels[0] + .7152 * channels[1] + .0722 * channels[2];
  }
  function apply() {
    if (!document.body || !document.documentElement) return false;
    if (sheet) sheet.disabled = true;
    const body = getComputedStyle(document.body), root = getComputedStyle(document.documentElement);
    const authoredDark = (root.colorScheme || body.colorScheme || '').split(' ').includes('dark') && matchMedia('(prefers-color-scheme: dark)').matches;
    let bg = luminance(body.backgroundColor);
    if (bg === null) bg = luminance(root.backgroundColor);
    if (bg === null) bg = authoredDark ? 0 : 255;
    if (bg < 100) return true;
    if (!sheet) {
      // Constructed stylesheets also work when a site's policy blocks inline style elements.
      try {
        if ('adoptedStyleSheets' in document && typeof CSSStyleSheet === 'function') {
          const constructed = new CSSStyleSheet();
          constructed.replaceSync(css);
          document.adoptedStyleSheets = [...document.adoptedStyleSheets, constructed];
          sheet = constructed;
          adopted = true;
        }
      } catch (_) {}
      if (!sheet) {
        const style = document.createElement('style'); style.id = id;
        style.textContent = css;
        (document.head || document.documentElement).appendChild(style);
        sheet = style.sheet;
        if (!sheet) { style.remove(); return false; }
      }
    } else if (adopted && !document.adoptedStyleSheets.includes(sheet)) {
      document.adoptedStyleSheets = [...document.adoptedStyleSheets, sheet];
    }
    sheet.disabled = false;
    return getComputedStyle(document.documentElement).filter.includes('invert(1)');
  }
  const handled = apply();
  const observer = new MutationObserver(apply);
  observer.observe(document.documentElement, {attributes:true, attributeFilter:['class','style']});
  if (document.body) observer.observe(document.body, {attributes:true, attributeFilter:['class','style']});
  const preference = matchMedia('(prefers-color-scheme: dark)');
  if (preference.addEventListener) preference.addEventListener('change', apply);
  else if (preference.addListener) preference.addListener(apply);
  window.__remmiumDarkStop = function () {
    observer.disconnect();
    if (preference.removeEventListener) preference.removeEventListener('change', apply);
    else if (preference.removeListener) preference.removeListener(apply);
    const prior = document.getElementById(id);
    if (prior) prior.remove();
    if (adopted && sheet) document.adoptedStyleSheets = document.adoptedStyleSheets.filter(s => s !== sheet);
    delete window.__remmiumDark;
    delete window.__remmiumDarkStop;
  };
  window.__remmiumDark = function () {
    const applied = apply();
    if (!applied) window.__remmiumDarkStop();
    return applied;
  };
  if (!handled) window.__remmiumDarkStop();
  return handled;
})();
