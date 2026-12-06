/* «Для дослідника»: сирі події, порівняння джерел, сирі сигнали в UTC, журнал збору, експерименти. */
(function () {
  const {t, esc} = NP;
  const $ = id => document.getElementById(id);
  const DAY = 86400000;
  const utcInput = ms => new Date(ms).toISOString().slice(0, 16);
  const fromInput = v => Date.parse(v + ':00Z');
  const fmtUtc = ts => ts ? String(ts).replace('T', ' ').replace(/(\.\d+)?Z$/, '') : '—';
  const num = (x, d = 3) => x === null || x === undefined ? '—' : Number(x).toFixed(d);
  let rawChart = null;

  function table(el, head, rows) {
    el.innerHTML = rows.length ? '<table class="tbl tbl-compact mono"><thead><tr>' + head.map(h => `<th scope="col">${esc(h)}</th>`).join('')
      + '</tr></thead><tbody>' + rows.map(r => '<tr>' + r.map(c => `<td>${c}</td>`).join('') + '</tr>').join('') + '</tbody></table>'
      : `<p class="empty">${esc(t('common.noData'))}</p>`;
  }

  function params() {
    const p = new URLSearchParams({detector: $('detector').value, fusion: $('fusion').value,
      from: new Date(fromInput($('from').value)).toISOString(), to: new Date(fromInput($('to').value)).toISOString(),
      minConfidence: $('minConf').value || '0'});
    return p;
  }

  async function loadEvents() {
    const p = params();
    if ($('entity').value) p.set('entity', $('entity').value);
    $('lnkCsv').href = '/api/export.csv?' + params();
    $('lnkGeo').href = '/api/export.geojson?' + params();
    NP.loading($('events'), 'block', 6);
    NP.loading($('sources'), 'block', 3);
    try {
      const [ev, src] = await Promise.all([NP.get('/api/outages?' + p), NP.get('/api/analytics/sources?' + params())]);
      $('eventsCount').textContent = t('research.events.count', ev.length);
      table($('events'), ['id', 'entity', 'start UTC', 'end UTC', 'min', 'depth', 'conf', 'src', 'sig', 'first', 'probes', 'method'],
        ev.slice(0, 200).map(o => [`<a href="/outages/${o.id}">${o.id}</a>`, esc(o.entity), fmtUtc(o.start), fmtUtc(o.end), o.durationMinutes,
          num(o.depth), num(o.confidence), o.sources, o.signals, esc(o.firstSource || '—'), o.probesOffline, esc(o.detector + '+' + o.fusion)]));
      table($('sources'), ['source', 'events', 'first', 'first %', 'mean delay, min', 'unique', 'unique %'],
        src.map(s => [esc(s.source), s.events, s.firstDetections, num(100 * s.firstShare, 1), num(s.meanDelayMinutes, 1), s.uniqueEvents, num(100 * s.uniqueShare, 1)]));
    } catch (e) {
      NP.fail($('events'), e, loadEvents);
      $('sources').innerHTML = '';
    }
  }

  async function loadRaw() {
    const p = new URLSearchParams({entity: $('rawEntity').value, signal: $('rawSignal').value,
      from: new Date(fromInput($('from').value)).toISOString(), to: new Date(fromInput($('to').value)).toISOString()});
    try {
      const s = (await NP.get('/api/signals?' + p))[0];
      if (rawChart) rawChart.destroy();
      const pts = s ? s.points : [];
      rawChart = new Chart($('rawChart'), {
        type: 'line',
        data: {datasets: [
          {label: (s ? s.label : $('rawSignal').value) + ' — ' + t('research.raw.value'), data: pts.map(x => ({x: Date.parse(x.ts), y: x.value})),
            borderColor: '#1f4e9c', borderWidth: 1.5, pointRadius: 0, yAxisID: 'y'},
          {label: t('research.raw.normalized'), data: pts.map(x => ({x: Date.parse(x.ts), y: x.normalized})),
            borderColor: '#d97706', borderWidth: 1, pointRadius: 0, yAxisID: 'y1'}]},
        options: {animation: false, maintainAspectRatio: false, parsing: false, normalized: true,
          interaction: {mode: 'nearest', axis: 'x', intersect: false},
          scales: {
            x: {type: 'linear', title: {display: true, text: 'UTC'},
              ticks: {maxTicksLimit: 8, callback: v => new Date(v).toISOString().slice(5, 16).replace('T', ' ')}},
            y: {title: {display: true, text: t('research.raw.value')}},
            y1: {position: 'right', grid: {drawOnChartArea: false}, title: {display: true, text: t('research.raw.normalized')}}
          },
          plugins: {tooltip: {callbacks: {title: it => fmtUtc(new Date(it[0].parsed.x).toISOString()) + ' UTC'}}}}
      });
    } catch (e) {
      NP.fail($('rawChart').parentElement, e, () => location.reload());
    }
  }

  async function loadLog() {
    try {
      const log = await NP.get('/api/fetch-log?limit=25');
      table($('fetchLog'), ['collector', 'mode', 'window UTC', 'started UTC', 'status', 'req', 'rec', 'message'],
        log.map(l => [esc(l.collector), esc(l.mode), fmtUtc(l.windowFrom) + ' – ' + fmtUtc(l.windowTo), fmtUtc(l.startedAt),
          `<span class="log-${esc(l.status)}">${esc(l.status)}</span>`, l.requests, l.records, esc(l.message || '')]));
    } catch (e) { NP.fail($('fetchLog'), e, loadLog); }
  }

  async function loadExperiments() {
    try {
      const x = await NP.get('/api/research/experiments');
      if (!x.available) { NP.empty($('experiments'), t('research.experiments.none')); }
      else {
        table($('experiments'), x.header, x.rows.map(r => r.map(esc)));
      }
      const pngs = x.files.filter(f => f.endsWith('.png'));
      $('expCharts').innerHTML = pngs.map(f => `<figure><a href="/api/research/files/${encodeURIComponent(f)}" target="_blank" rel="noopener">`
        + `<img loading="lazy" src="/api/research/files/${encodeURIComponent(f)}" alt="${esc(f)}"></a><figcaption class="mono small">${esc(f)}</figcaption></figure>`).join('')
        + x.files.filter(f => !f.endsWith('.png')).map(f => `<a class="mono small file-link" href="/api/research/files/${encodeURIComponent(f)}">${esc(f)}</a>`).join(' ');
    } catch (e) { NP.fail($('experiments'), e, loadExperiments); }
  }

  document.addEventListener('DOMContentLoaded', async () => {
    const tg = $('researchToggle');
    tg.checked = NP.researchMode();
    tg.addEventListener('change', () => NP.setResearchMode(tg.checked));
    const now = Date.now();
    $('to').value = utcInput(now);
    $('from').value = utcInput(now - 7 * DAY);
    $('apply').addEventListener('click', () => { loadEvents(); loadRaw(); });
    $('collect').addEventListener('click', async () => {
      $('collect').disabled = true;
      try {
        const r = await fetch('/api/collect?source=all', {method: 'POST'});
        const j = await r.json();
        $('collectMsg').textContent = t('research.collect.started', j.message || j.status);
      } catch (e) { $('collectMsg').textContent = t('common.error', e.message); }
      setTimeout(() => { $('collect').disabled = false; loadLog(); }, 5000);
    });
    try {
      const cat = await NP.get('/api/signals/catalog');
      $('rawSignal').innerHTML = cat.map(s => `<option value="${esc(s.key)}">${esc(s.key)} — ${esc(s.label)}</option>`).join('');
    } catch (e) { /* каталог недоступний — вибір сигналу залишиться порожнім */ }
    $('rawEntity').addEventListener('change', loadRaw);
    $('rawSignal').addEventListener('change', loadRaw);
    loadEvents(); loadRaw(); loadLog(); loadExperiments();
  });
})();
