/* Tour: on wide screens the car screen stays fixed (sticky) and changes to the
   screenshot of the step in the middle of the viewport. Narrow / no JS = list. */
(() => {
  const root = document.querySelector('[data-demo="tour"]');
  if (!root || !('IntersectionObserver' in window)) return;
  const T = {
    es: { nav: 'Pasos del recorrido', step: 'Paso' },
    en: { nav: 'Tour steps', step: 'Step' }
  }[document.documentElement.lang === 'en' ? 'en' : 'es'];
  const BASE = document.body.dataset.base || '';
  const SUF = document.body.dataset.suffix || '';
  const url = (name) => BASE + 'img/' + name + SUF + '.webp';
  const wide = matchMedia('(min-width: 900px)');
  const still = matchMedia('(prefers-reduced-motion: reduce)');
  const steps = [...root.querySelectorAll('.ld-tour-step')];
  let stage, layers, dots, watcher, cur = -1, token = 0;

  // Current image of each step: { src, alt } (a view button can change it).
  const shown = steps.map((s) => {
    const img = s.querySelector('img');
    return { src: img.getAttribute('src'), alt: img.alt };
  });

  function preload(i) {
    if (steps[i]) new Image().src = shown[i].src;
  }

  function paint(i) {
    if (!stage) return;
    const { src, alt } = shown[i];
    const front = layers.find((l) => l.classList.contains('is-on'));
    if (front && front.getAttribute('src') === src) { front.alt = alt; return; }
    const back = layers.find((l) => l !== front);
    const mine = ++token;
    back.src = src;
    back.alt = alt;
    const swap = () => {
      if (mine !== token) return;
      back.classList.add('is-on');
      back.removeAttribute('aria-hidden');
      if (front) { front.classList.remove('is-on'); front.setAttribute('aria-hidden', 'true'); }
    };
    (back.decode ? back.decode() : Promise.resolve()).then(swap, swap);
  }

  function activate(i) {
    if (i === cur) return;
    cur = i;
    steps.forEach((s, k) => s.classList.toggle('is-active', k === i));
    if (dots) dots.forEach((d, k) => k === i ? d.setAttribute('aria-current', 'step') : d.removeAttribute('aria-current'));
    paint(i);
    preload(i + 1);
  }

  function go(i, focusStep) {
    const s = steps[i];
    s.scrollIntoView({ block: 'center', behavior: still.matches ? 'auto' : 'smooth' });
    if (focusStep) s.focus({ preventScroll: true });
    activate(i);
  }

  function build() {
    stage = document.createElement('div');
    stage.className = 'ld-tour-stage';
    const frame = document.createElement('div');
    frame.className = 'ld-tour-frame';
    layers = [0, 1].map(() => {
      const img = document.createElement('img');
      img.width = 1280; img.height = 720; img.decoding = 'async';
      img.setAttribute('aria-hidden', 'true');
      frame.append(img);
      return img;
    });
    const nav = document.createElement('div');
    nav.className = 'ld-tour-dots';
    nav.setAttribute('role', 'group');
    nav.setAttribute('aria-label', T.nav);
    dots = steps.map((s, i) => {
      const b = document.createElement('button');
      b.type = 'button';
      b.setAttribute('aria-label', T.step + ' ' + (i + 1) + ': ' + s.querySelector('h3').textContent);
      b.addEventListener('click', () => go(i, true));
      nav.append(b);
      return b;
    });
    nav.addEventListener('keydown', (e) => {
      const d = { ArrowRight: 1, ArrowDown: 1, ArrowLeft: -1, ArrowUp: -1 }[e.key];
      if (!d) return;
      e.preventDefault();
      const i = Math.max(0, Math.min(steps.length - 1, dots.indexOf(document.activeElement) + d));
      dots[i].focus();
      go(i);
    });
    stage.append(frame, nav);
    // Own grid box so the sticky screen stops before the closing chips.
    const list = root.querySelector('.ld-tour-steps');
    const body = document.createElement('div');
    body.className = 'ld-tour-body';
    list.before(body);
    body.append(stage, list);
  }

  function center() {
    if (stage) stage.style.top = Math.max(80, (innerHeight - stage.offsetHeight) / 2) + 'px';
  }

  function mode() {
    const on = wide.matches;
    root.classList.toggle('ld-tour-on', on);
    if (watcher) { watcher.disconnect(); watcher = null; }
    if (!on) return;
    if (!stage) build();
    center();
    const i = cur < 0 ? 0 : cur;
    cur = -1;
    activate(i);
    // Any crossing of the middle band: pick the step closest to the viewport middle.
    watcher = new IntersectionObserver(() => {
      const mid = innerHeight / 2;
      let best = 0, gap = Infinity;
      steps.forEach((s, k) => {
        const r = s.getBoundingClientRect();
        const d = r.top <= mid && r.bottom >= mid ? 0 : Math.min(Math.abs(r.top - mid), Math.abs(r.bottom - mid));
        if (d < gap) { gap = d; best = k; }
      });
      activate(best);
    }, { rootMargin: '-40% 0px -40% 0px' });
    steps.forEach((s) => watcher.observe(s));
  }

  function init() {
    root.classList.add('ld-tour-ready');
    steps.forEach((s, i) => {
      s.tabIndex = -1;
      s.addEventListener('focusin', () => { if (wide.matches) activate(i); });
      // Optional extra views of one step (e.g. Home / Layout / Wallpapers).
      const views = [...s.querySelectorAll('.ld-tour-views button')];
      views.forEach((b) => b.addEventListener('click', () => {
        views.forEach((v) => v.setAttribute('aria-pressed', String(v === b)));
        shown[i] = { src: url(b.dataset.img), alt: b.dataset.alt };
        const own = s.querySelector('img');
        own.src = shown[i].src;
        own.alt = shown[i].alt;
        if (wide.matches) { cur = -1; activate(i); }
      }));
    });
    mode();
    addEventListener('resize', center, { passive: true });
    // Safari ≤ 13 no tiene MediaQueryList.addEventListener
    if (wide.addEventListener) wide.addEventListener('change', mode); else wide.addListener(mode);
  }

  const near = new IntersectionObserver((es) => {
    if (es.some((e) => e.isIntersecting)) { near.disconnect(); init(); }
  }, { rootMargin: '300px 0px' });
  near.observe(root);
})();
