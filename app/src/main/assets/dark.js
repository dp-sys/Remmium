(() => {
  if (window.__remmiumDark) { window.__remmiumDark(); return; }
  const id = '__remmiumDarkStyle';
  function luminance(value) {
    const matches = value.match(/[\d.]+/g);
    const channels = matches && matches.map(Number);
    if (!channels || channels.length < 3 || channels.length === 4 && channels[3] < .1) return null;
    return .2126 * channels[0] + .7152 * channels[1] + .0722 * channels[2];
  }
  function apply() {
    if (!document.body || !document.documentElement) return;
    const prior = document.getElementById(id);
    if (prior && prior.sheet) prior.sheet.disabled = true;
    const body = getComputedStyle(document.body), root = getComputedStyle(document.documentElement);
    const authoredDark = (body.colorScheme || root.colorScheme || '').split(' ').includes('dark') && matchMedia('(prefers-color-scheme: dark)').matches;
    let bg = luminance(body.backgroundColor);
    if (bg === null) bg = luminance(root.backgroundColor);
    if (bg === null) bg = authoredDark ? 0 : 255;
    const dark = bg < 100;
    if (dark) { if (prior) prior.remove(); return; }
    if (prior) { if (prior.sheet) prior.sheet.disabled = false; return; }
    const style = document.createElement('style'); style.id = id;
    style.textContent = 'html {filter:invert(1) hue-rotate(180deg)!important;background:#fff!important} img,video,canvas,iframe,svg image {filter:invert(1) hue-rotate(180deg)!important}';
    (document.head || document.documentElement).appendChild(style);
  }
  window.__remmiumDark = apply;
  apply();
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
    delete window.__remmiumDark;
    delete window.__remmiumDarkStop;
  };
})();
