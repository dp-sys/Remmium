(() => {
  if (window.__remmiumDark) { window.__remmiumDark(); return; }
  const id = '__remmiumDarkStyle';
  function luminance(value) {
    const channels = value.match(/[\d.]+/g)?.map(Number);
    if (!channels || channels.length < 3 || channels.length === 4 && channels[3] < .1) return null;
    return .2126 * channels[0] + .7152 * channels[1] + .0722 * channels[2];
  }
  function apply() {
    if (!document.body || !document.documentElement) return;
    const body = getComputedStyle(document.body), root = getComputedStyle(document.documentElement);
    const authoredDark = (body.colorScheme || root.colorScheme || '').split(' ').includes('dark') && matchMedia('(prefers-color-scheme: dark)').matches;
    const bg = luminance(body.backgroundColor) ?? luminance(root.backgroundColor) ?? (authoredDark ? 0 : 255);
    const dark = bg < 100;
    const prior = document.getElementById(id);
    if (dark) { prior?.remove(); return; }
    if (prior) return;
    const style = document.createElement('style'); style.id = id;
    style.textContent = 'html {filter:invert(1) hue-rotate(180deg)!important;background:#fff!important} img,video,canvas,iframe,svg image {filter:invert(1) hue-rotate(180deg)!important}';
    (document.head || document.documentElement).appendChild(style);
  }
  window.__remmiumDark = apply;
  apply();
  const observer = new MutationObserver(apply);
  observer.observe(document.documentElement, {attributes:true, attributeFilter:['class','style']});
  if (document.body) observer.observe(document.body, {attributes:true, attributeFilter:['class','style']});
  matchMedia('(prefers-color-scheme: dark)').addEventListener('change', apply);
})();
