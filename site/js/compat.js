// W5 · "Does it work on my head unit?" — pick your head unit family, see what LiteDash does with it.
// Data = what user reports confirmed so far (same as the FAQ and the #radios section). Keep both in sync.
(() => {
  const root = document.querySelector('[data-demo="compat"]');
  if (!root) return;
  const lang = document.documentElement.lang === 'en' ? 'en' : 'es';

  // radio: 'yes' = FM controlled from the home screen without opening its app; 'opens' = LiteDash opens its app and comes back.
  // bt:    'yes' = factory Bluetooth song + controls on the home screen; 'android' = only if the unit has Android's Bluetooth player.
  const FAMILIES = [
    { id: 'topway', name: 'TopWay', hint: 'TS10, TS18', radio: 'yes', bt: 'yes' },
    { id: 'fyt', name: 'FYT', radio: 'opens', bt: 'yes' },
    { id: 'nwd', name: 'NWD', radio: 'yes', bt: 'yes' },
    { id: 'hcn', name: 'HCN', radio: 'yes', bt: 'android' },
    { id: 'microntek', name: 'Microntek', hint: 'MTCD, MTCE', radio: 'opens', bt: 'yes' },
    { id: 'autochips', name: 'Autochips', hint: '8227L, AC8257', radio: 'opens', bt: 'yes' },
    { id: 'clinkway', name: 'Clinkway', radio: 'opens', bt: 'yes' },
    { id: 'jancar', name: 'Jancar', radio: 'opens', bt: 'yes' },
    { id: 'reglink', name: 'Reglink', radio: 'opens', bt: 'yes' },
    { id: 'qf', name: 'QF', radio: 'opens', bt: 'yes' },
    { id: 'other', name: null, radio: 'opens', bt: 'android' },
  ];
  const SIZES = ['7', '9', '10', '11', 'portrait']; // inches, shown with a " mark

  const T = {
    es: {
      brand: 'Marca de tu pantalla', size: 'Tamaño', optional: '(opcional)', other: 'Otra / no sé', portrait: 'De pie',
      head: (b, s) => `${b}${s ? ' · ' + s : ''}: esto es lo que hace LiteDash`,
      radio: 'Radio FM de fábrica',
      radioYes: 'Estación, nombre y botones en tu inicio, <b>sin abrir su app</b>.',
      radioOpens: 'LiteDash <b>abre su app de radio y te regresa</b> solo.',
      bt: 'Bluetooth de fábrica',
      btYes: 'La canción de tu celular con <b>título y controles</b> en tu inicio.',
      btAndroid: 'Si trae el Bluetooth de Android, sale la canción con controles; si no, LiteDash <b>abre su app y te regresa</b>.',
      wheel: 'Mandos al volante', wheelText: 'LiteDash <b>aprende los botones</b> de tu volante, en cualquier pantalla.',
      any: 'No dependen de la marca',
      anyText: 'Escáner OBD (con adaptador ELM327), llantas (kit TPMS), mapa sin conexión y música por USB funcionan igual.',
      need: 'Lo que necesitas', needText: '<b>Android 6.0 o más nuevo</b> y 1 GB de RAM.',
      fits: s => ` Tu pantalla de ${s}: LiteDash se acomoda de 7" a 11", acostada o de pie.`,
      fitsPortrait: ' De pie también: el inicio se acomoda en vertical.',
      report: '¿Algo no responde?',
      reportText: 'Ajustes → Acerca de y ayuda → <b>Reportar un problema</b>: así se agrega tu pantalla.',
      note: 'Según los reportes de usuarios; cada pantalla es distinta.',
    },
    en: {
      brand: 'Your head unit brand', size: 'Size', optional: '(optional)', other: 'Other / not sure', portrait: 'Portrait',
      head: (b, s) => `${b}${s ? ' · ' + s : ''}: here's what LiteDash does`,
      radio: 'Factory FM radio',
      radioYes: 'Station, name and buttons on your home screen, <b>without opening its app</b>.',
      radioOpens: 'LiteDash <b>opens its radio app and brings you back</b>.',
      bt: 'Factory Bluetooth',
      btYes: 'Your phone\'s song with <b>title and controls</b> on your home screen.',
      btAndroid: 'If it has Android\'s Bluetooth, the song shows up with controls; if not, LiteDash <b>opens its app and brings you back</b>.',
      wheel: 'Steering wheel buttons', wheelText: 'LiteDash <b>learns your wheel buttons</b>, on any head unit.',
      any: 'Brand doesn\'t matter',
      anyText: 'OBD scanner (with an ELM327 adapter), tires (TPMS kit), offline maps and USB music work the same.',
      need: 'What you need', needText: '<b>Android 6.0 or newer</b> and 1 GB of RAM.',
      fits: s => ` Your ${s} screen: LiteDash fits 7" to 11", landscape or portrait.`,
      fitsPortrait: ' Portrait too: the home screen fits vertically.',
      report: 'Something not responding?',
      reportText: 'Settings → About &amp; help → <b>Report a problem</b>: that\'s how your unit gets added.',
      note: 'Based on user reports; every head unit is different.',
    },
  }[lang];

  const card = (kind, mark, title, text, wide) =>
    `<li class="ld-compat-card is-${kind}${wide ? ' is-wide' : ''}"><span class="ld-compat-mark" aria-hidden="true">${mark}</span><div><h3>${title}</h3><p>${text}</p></div></li>`;
  const sizeName = s => (s === 'portrait' ? T.portrait : s + '"');

  const build = () => {
    const chip = (group, value, label, hint) =>
      `<label><input type="radio" name="ld-compat-${group}" value="${value}"><span>${label}${hint ? `<small>${hint}</small>` : ''}</span></label>`;
    root.innerHTML =
      `<fieldset class="ld-compat-step"><legend>${T.brand}</legend><div class="ld-compat-chips">` +
      FAMILIES.map(f => chip('brand', f.id, f.name || T.other, f.hint)).join('') +
      `</div></fieldset><fieldset class="ld-compat-step"><legend>${T.size}<small>${T.optional}</small></legend><div class="ld-compat-chips">` +
      SIZES.map(s => chip('size', s, sizeName(s))).join('') +
      `</div></fieldset><div class="ld-compat-result" aria-live="polite" hidden></div><p class="ld-compat-note">${T.note}</p>`;

    const out = root.querySelector('.ld-compat-result');
    const render = () => {
      const b = root.querySelector('[name="ld-compat-brand"]:checked');
      const s = root.querySelector('[name="ld-compat-size"]:checked');
      if (!b) { out.hidden = true; return; }
      const f = FAMILIES.find(x => x.id === b.value);
      const size = s && s.value;
      const fits = !size ? '' : size === 'portrait' ? T.fitsPortrait : T.fits(sizeName(size));
      out.innerHTML = `<p class="ld-compat-head">${T.head(f.name || T.other, size && sizeName(size))}</p><ul class="ld-compat-grid">` +
        (f.radio === 'yes' ? card('yes', '✓', T.radio, T.radioYes) : card('part', '◐', T.radio, T.radioOpens)) +
        (f.bt === 'yes' ? card('yes', '✓', T.bt, T.btYes) : card('part', '◐', T.bt, T.btAndroid)) +
        card('yes', '✓', T.wheel, T.wheelText) +
        card('yes', '✓', T.any, T.anyText) +
        card('info', '→', T.need, T.needText + fits) +
        card('info', '→', T.report, T.reportText) +
        '</ul>';
      out.hidden = false;
    };
    root.addEventListener('change', render);
  };

  // Build only when the section gets close to the screen.
  if ('IntersectionObserver' in window) {
    const io = new IntersectionObserver(es => { if (es[0].isIntersecting) { io.disconnect(); build(); } }, { rootMargin: '300px' });
    io.observe(root);
  } else build();
})();
