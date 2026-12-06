/* Сторінка «Карта»: карта з програвачем історії та панель вибраної області з графіком і збоями. */
(function () {
  const {t, esc, chip, qs} = NP;
  const $ = id => document.getElementById(id);
  const MAP_PERIODS = ['day', 'week', 'month'];
  const CHART_PERIODS = ['hour', 'day', 'week', 'month'];
  const state = {
    region: qs.get('region', 'UA'),
    mapPeriod: MAP_PERIODS.includes(qs.get('mp')) ? qs.get('mp') : 'day',
    period: CHART_PERIODS.includes(qs.get('period')) ? qs.get('period') : 'day',
    current: null,      // стан «зараз» (для панелі області)
    playing: null,
    chart: null
  };
  let mapView = null;
  let mapRange = NP.periodRange(state.mapPeriod);

  const saveUrl = () => qs.set({region: state.region, mp: state.mapPeriod, period: state.period},
    {region: 'UA', mp: 'day', period: 'day'});
  const entityOf = key => state.current && state.current.entities.find(e => e.key === key);
  const bySeverity = (a, b) => (b.severity - a.severity) || (b.depth - a.depth) || (b.confidence - a.confidence);

  // ------------------------------------------------------------ карта і програвач
  async function loadMapAt(atMs) {
    const p = new URLSearchParams();
    if (atMs !== null) p.set('at', NP.iso(atMs));
    const s = await NP.get('/api/map?' + p);
    mapView.update(s);
    $('playerTime').textContent = atMs === null ? t('map.player.now') + ' (' + NP.dateTime(Date.now()) + ')' : NP.dateTime(atMs);
    return s;
  }

  const sliderTime = () => {
    const v = Number($('slider').value);
    return v >= 100 ? null : mapRange.from + (mapRange.to - mapRange.from) * v / 100;
  };

  let debounce = null;
  function onSlider() {
    clearTimeout(debounce);
    const at = sliderTime();
    $('playerTime').textContent = at === null ? t('map.player.now') : NP.dateTime(at);
    debounce = setTimeout(() => loadMapAt(at).catch(showMapError), 250);
  }

  function stopPlay() {
    clearInterval(state.playing);
    state.playing = null;
    $('btnPlay').textContent = '▶ ' + t('map.player.play');
    $('btnPlay').setAttribute('aria-label', t('map.player.play'));
  }

  function togglePlay() {
    if (state.playing) { stopPlay(); return; }
    if (Number($('slider').value) >= 100) $('slider').value = 0;
    $('btnPlay').textContent = '⏸ ' + t('map.player.pause');
    $('btnPlay').setAttribute('aria-label', t('map.player.pause'));
    let busy = false;
    state.playing = setInterval(async () => {
      if (busy) return;
      const v = Number($('slider').value) + 2;
      if (v >= 100) { stopPlay(); $('slider').value = 100; await loadMapAt(null).catch(showMapError); return; }
      $('slider').value = v;
      busy = true;
      try { await loadMapAt(sliderTime()); } catch (e) { showMapError(e); stopPlay(); } finally { busy = false; }
    }, 800);
  }

  function showMapError(e) {
    const box = document.createElement('div');
    NP.fail(box, e);
    $('map').before(box);
  }

  // ------------------------------------------------------------ панель області
  function renderStatus() {
    const key = state.region;
    const e = entityOf(key);
    const name = key === 'UA' ? t('map.region.all') : (e ? e.name : key);
    $('regionTitle').textContent = name;
    $('btnAll').hidden = key === 'UA';
    if (!e) { $('regionStatus').innerHTML = `<p>${chip('nodata')}</p>`; return; }
    $('regionStatus').innerHTML = `<p class="region-status"><span class="muted">${esc(t('map.region.status'))}:</span> `
      + chip(e.statusKey, e.statusLabel, true) + '</p>'
      + (e.mainCause ? `<p>${esc(e.mainCause)}</p>` : '')
      + (e.latestText ? `<p class="muted small">${esc(t('common.dataAsOf', e.latestText))}</p>` : '')
      + `<p class="research-only muted small">${esc(key)} · index=${e.health === null ? '—' : e.health.toFixed(1)}</p>`;
  }

  async function loadPanel() {
    const key = state.region;
    renderStatus();
    const e = entityOf(key);
    const loc = e && e.nameLocative ? e.nameLocative : (key === 'UA' ? 'в Україні' : key);
    $('chartTitle').textContent = t('chart.question', loc, t('period.q.' + state.period));
    const r = NP.periodRange(state.period);
    NP.loading($('chart'), 'chart');
    NP.loading($('regionOutages'), 'block', 3);
    const op = new URLSearchParams({from: NP.iso(r.from), to: NP.iso(r.to), minConfidence: NP.cfg.publicMinConfidence});
    if (key !== 'UA') op.set('entity', key);
    try {
      const [series, outages] = await Promise.all([
        NP.get('/api/signals?' + new URLSearchParams({entity: key, from: NP.iso(r.from), to: NP.iso(r.to)})),
        NP.get('/api/outages?' + op)]);
      if (state.chart) { state.chart.destroy(); state.chart = null; }
      state.chart = NP.signalChart($('chart'), {series, outages: outages.filter(o => o.entity === key),
        from: r.from, to: r.to, entity: key, title: $('chartTitle').textContent});
      $('regionOutagesTitle').textContent = key === 'UA' ? t('map.country.outages') : t('map.region.outages');
      const list = outages.sort(bySeverity).slice(0, key === 'UA' ? 8 : 20);
      $('regionOutages').innerHTML = list.length ? list.map(NP.outageItem).join('')
        : `<li class="empty">${esc(t('map.region.noOutages'))}</li>`;
    } catch (err) {
      NP.fail($('chart'), err, loadPanel);
      $('regionOutages').innerHTML = '';
    }
  }

  function select(key) {
    state.region = key;
    mapView.select(key === 'UA' ? null : key);
    saveUrl();
    loadPanel();
    if (window.matchMedia('(max-width: 1000px)').matches) $('regionPanel').scrollIntoView({behavior: 'smooth'});
  }

  // ------------------------------------------------------------ запуск
  async function init() {
    $('legend').innerHTML = NP.legend(true);
    NP.periodBar($('playerPeriod'), state.mapPeriod, MAP_PERIODS, p => {
      state.mapPeriod = p;
      mapRange = NP.periodRange(p);
      saveUrl();
      onSlider();
    });
    NP.periodBar($('chartPeriod'), state.period, CHART_PERIODS, p => { state.period = p; saveUrl(); loadPanel(); });
    $('slider').addEventListener('input', () => { stopPlay(); onSlider(); });
    $('btnPlay').addEventListener('click', togglePlay);
    $('btnNow').addEventListener('click', () => { stopPlay(); $('slider').value = 100; onSlider(); });
    $('btnAll').addEventListener('click', () => select('UA'));
    NP.loading($('regionStatus'), 'block', 2);
    try {
      mapView = await NP.regionMap($('map'), {onSelect: key => select(key)});
      state.current = await loadMapAt(null);
      mapView.select(state.region === 'UA' ? null : state.region);
      loadPanel();
    } catch (e) {
      NP.fail($('map'), e, () => location.reload());
    }
  }

  document.addEventListener('DOMContentLoaded', init);
})();
