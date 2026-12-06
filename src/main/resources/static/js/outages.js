/* Сторінка «Збої»: фільтри (зберігаються в URL), часова шкала, список за серйозністю, теплова карта. */
(function () {
  const {t, esc, qs} = NP;
  const $ = id => document.getElementById(id);
  const PERIODS = ['day', 'week', 'month', 'quarter'];
  const DEFAULTS = {period: 'week', region: '', provider: '', conf: 'medium', state: 'all'};
  const PAGE = 20;
  const TIMELINE_ROWS = 15;
  const f = {
    period: PERIODS.includes(qs.get('period')) ? qs.get('period') : DEFAULTS.period,
    region: qs.get('region', ''),
    provider: qs.get('provider', ''),
    conf: ['medium', 'high', 'all'].includes(qs.get('conf')) ? qs.get('conf') : DEFAULTS.conf,
    state: qs.get('state') === 'active' ? 'active' : 'all'
  };
  let timeline = null;
  let shown = PAGE;
  let items = [];

  const minConf = () => f.conf === 'high' ? NP.cfg.confidenceHigh : f.conf === 'medium' ? NP.cfg.confidenceMedium : 0;
  const entity = () => f.region || f.provider;
  const bySeverity = (a, b) => (b.severity - a.severity) || (b.depth - a.depth) || (b.confidence - a.confidence);

  function syncControls() {
    $('fRegion').value = f.region;
    $('fProvider').value = f.provider;
    $('fConfidence').value = f.conf;
    $('fState').value = f.state;
    $('fPeriod').querySelectorAll('button').forEach(b => b.setAttribute('aria-pressed', String(b.dataset.p === f.period)));
    $('btnReset').disabled = Object.keys(DEFAULTS).every(k => f[k] === DEFAULTS[k]);
  }

  // ------------------------------------------------------------ часова шкала
  function dropLegend() {
    const c = NP.cfg;
    return [['degraded', null, 100 - c.statusDegraded], ['serious', 100 - c.statusDegraded, 100 - c.statusSerious],
      ['down', 100 - c.statusSerious, 100]]
      .map(([k, a, b]) => `<span class="tl-item">${NP.chip(k, t('status.' + k))} <span class="muted small">${esc(a === null ? t('outages.timeline.dropUpTo', b) : t('outages.timeline.drop', a, b))}</span></span>`).join('');
  }

  function renderTimeline(list, r) {
    if (timeline) { timeline.destroy(); timeline = null; }
    const box = $('timeline');
    if (!list.length) { NP.empty(box, t('outages.timeline.empty')); return; }
    const counts = {};
    list.forEach(o => { counts[o.entityName] = (counts[o.entityName] || 0) + 1; });
    const rows = Object.keys(counts).sort((a, b) => counts[b] - counts[a]).slice(0, TIMELINE_ROWS);
    const data = list.filter(o => rows.includes(o.entityName))
      .map(o => ({x: [Date.parse(o.start), Date.parse(o.end)], y: o.entityName, o}));
    box.innerHTML = `<div class="chart-wrap" style="height:${Math.max(160, 40 + rows.length * 28)}px"><canvas role="img"></canvas></div>`
      + `<div class="tl-legend">${dropLegend()}</div>`
      + (Object.keys(counts).length > rows.length ? `<p class="muted small">${esc(t('outages.timeline.more', rows.length))}</p>` : '');
    const canvas = box.querySelector('canvas');
    canvas.setAttribute('aria-label', t('outages.timeline.title') + ' ' + t('outages.count', NP.count(list.length, 'outage')));
    const span = r.to - r.from;
    timeline = new Chart(canvas, {
      type: 'bar',
      data: {labels: rows, datasets: [{data, minBarLength: 4, borderRadius: 2, barPercentage: 0.8, categoryPercentage: 0.9,
        backgroundColor: c => NP.COLORS[c.raw ? c.raw.o.statusKey : 'nodata'],
        borderColor: c => c.raw && c.raw.o.ongoing ? '#7a0000' : 'transparent', borderWidth: 1}]},
      options: {
        indexAxis: 'y', animation: false, maintainAspectRatio: false,
        scales: {
          x: {type: 'linear', min: r.from, max: r.to, title: {display: true, text: t('chart.xAxis')},
            afterBuildTicks: ax => { ax.ticks = NP.timeTicks(r.from, r.to); },
            ticks: {maxRotation: 0, callback: v => NP.axisLabel(v, span)}},
          y: {ticks: {autoSkip: false, font: {size: 12}}}
        },
        plugins: {legend: {display: false}, tooltip: {callbacks: {
          title: it => it[0].raw.o.entityName + ' — ' + it[0].raw.o.statusLabel,
          label: it => it.raw.o.summaryText.length > 90 ? [it.raw.o.whenText, it.raw.o.durationText + ' · ' + it.raw.o.dropText] : it.raw.o.summaryText,
          footer: () => t('outages.timeline.click')
        }}},
        onClick: (e, els) => { if (els.length) location.href = '/outages/' + data[els[0].index].o.id; },
        onHover: (e, els) => { e.native.target.style.cursor = els.length ? 'pointer' : 'default'; }
      }
    });
  }

  // ------------------------------------------------------------ список
  function renderList() {
    const total = items.length;
    $('list').innerHTML = total ? items.slice(0, shown).map(NP.outageItem).join('')
      : `<li class="empty">${esc(t('common.noOutages'))}</li>`;
    $('listMore').innerHTML = total > shown
      ? `<span class="muted small">${esc(t('outages.list.shown', shown, total))}</span> <button type="button" class="btn secondary" id="btnMore">${esc(t('outages.list.more'))}</button>`
      : '';
    const more = $('btnMore');
    if (more) more.addEventListener('click', () => { shown += PAGE; renderList(); });
  }

  // ------------------------------------------------------------ теплова карта
  function renderHeatmap(h) {
    const box = $('heatmap');
    const max = Math.max(1, ...h.downtimeMinutes.flat());
    if (!h.counts.flat().some(x => x > 0)) { NP.empty(box, t('common.noOutages')); return; }
    const cell = (d, hr) => {
      const m = h.downtimeMinutes[d][hr], n = h.counts[d][hr];
      const a = m ? 0.12 + 0.88 * m / max : 0;
      const label = t('outages.heatmap.cell', h.days[d], String(hr).padStart(2, '0'), NP.count(n, 'outage'), m);
      return `<td style="background:${m ? `rgba(211,47,47,${a.toFixed(2)})` : '#f0f2f5'}" title="${esc(label)}"><span class="sr-only">${esc(label)}</span></td>`;
    };
    box.innerHTML = '<div class="heatmap"><table><caption class="sr-only">' + esc(t('outages.heatmap.hint')) + '</caption><thead><tr><th></th>'
      + Array.from({length: 24}, (_, i) => `<th scope="col">${i % 3 === 0 ? i : ''}</th>`).join('') + '</tr></thead><tbody>'
      + h.days.map((d, di) => `<tr><th scope="row">${esc(d)}</th>${Array.from({length: 24}, (_, hr) => cell(di, hr)).join('')}</tr>`).join('')
      + '</tbody></table></div>'
      + `<p class="hm-legend muted small">${esc(t('outages.heatmap.hour'))} → · ${esc(t('outages.heatmap.legend.low'))}`
      + ' <span class="hm-grad" aria-hidden="true"></span> ' + esc(t('outages.heatmap.legend.high')) + '</p>';
  }

  // ------------------------------------------------------------ завантаження
  async function load() {
    syncControls();
    qs.set(f, DEFAULTS);
    const r = NP.periodRange(f.period);
    const p = new URLSearchParams({from: NP.iso(r.from), to: NP.iso(r.to), minConfidence: minConf()});
    if (entity()) p.set('entity', entity());
    NP.loading($('timeline'), 'chart');
    NP.loading($('list'), 'block', 5);
    NP.loading($('heatmap'), 'block', 4);
    $('count').textContent = '';
    try {
      const [list, heat] = await Promise.all([NP.get('/api/outages?' + p), NP.get('/api/analytics/heatmap?' + p)]);
      const filtered = f.state === 'active' ? list.filter(o => o.ongoing) : list;
      items = filtered.slice().sort(bySeverity);
      shown = PAGE;
      $('count').textContent = filtered.length ? t('outages.count', NP.count(filtered.length, 'outage')) : t('common.noOutages');
      renderTimeline(filtered, r);
      renderList();
      renderHeatmap(heat);
    } catch (e) {
      NP.fail($('timeline'), e, load);
      $('list').innerHTML = '';
      $('heatmap').innerHTML = '';
    }
  }

  document.addEventListener('DOMContentLoaded', () => {
    NP.periodBar($('fPeriod'), f.period, PERIODS, v => { f.period = v; load(); });
    $('fRegion').addEventListener('change', e => { f.region = e.target.value; if (f.region) f.provider = ''; load(); });
    $('fProvider').addEventListener('change', e => { f.provider = e.target.value; if (f.provider) f.region = ''; load(); });
    $('fConfidence').addEventListener('change', e => { f.conf = e.target.value; load(); });
    $('fState').addEventListener('change', e => { f.state = e.target.value; load(); });
    $('btnReset').addEventListener('click', () => { Object.assign(f, DEFAULTS); load(); });
    load();
  });
})();
