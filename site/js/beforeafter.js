// W4 · Before/after slider (factory menu vs LiteDash) + Facebook in-app browser notice.
// Markup lives in the page (works without JS at 77 %, after on the left); this only makes it draggable and keyboard-friendly.
(() => {
  const root = document.querySelector('[data-demo="beforeafter"]');
  if (!root) return;
  const T = {
    es: { range: 'Comparar antes y después', value: p => `${p} % después, ${100 - p} % antes` },
    en: { range: 'Compare before and after', value: p => `${p}% after, ${100 - p}% before` },
  }[document.documentElement.lang === 'en' ? 'en' : 'es'];

  // Facebook / Instagram in-app browsers block the APK download: show the hint only there.
  if (/FBAN|FBAV|Instagram/i.test(navigator.userAgent || '')) {
    document.querySelectorAll('.ld-beforeafter-note.is-fb').forEach(n => { n.hidden = false; });
  }

  const stage = root.querySelector('.ld-beforeafter-stage');
  const range = root.querySelector('.ld-beforeafter-range');
  if (!stage || !range) return;
  range.setAttribute('aria-label', T.range);

  const set = p => {
    p = Math.max(0, Math.min(100, Math.round(p)));
    stage.style.setProperty('--pos', p + '%');
    range.value = p;
    range.setAttribute('aria-valuetext', T.value(p));
  };
  set(+range.value || 77);
  range.addEventListener('input', () => set(+range.value));

  // Tap or drag anywhere on the picture (never needs a long press); vertical swipes still scroll the page.
  const fromX = x => { const r = stage.getBoundingClientRect(); set((x - r.left) / r.width * 100); };
  let dragging = false;
  stage.addEventListener('pointerdown', e => {
    if (e.button > 0) return;
    dragging = true; fromX(e.clientX);
    try { stage.setPointerCapture(e.pointerId); } catch (_) { /* old browsers */ }
  });
  stage.addEventListener('pointermove', e => { if (dragging) fromX(e.clientX); });
  const stop = () => { dragging = false; };
  stage.addEventListener('pointerup', stop);
  stage.addEventListener('pointercancel', stop);
  // Clicking the picture moves focus to the range so arrow keys keep working right after.
  stage.addEventListener('click', () => range.focus({ preventScroll: true }));
})();
