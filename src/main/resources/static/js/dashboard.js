/* Панель UA-NetPulse: карта, програвач історії, таймлайн, аналітика */
(function () {
  const $ = id => document.getElementById(id);
  const state = {entity: 'UA', entityName: 'Україна', regionsLayer: null, probesLayer: null, mapState: null,
    signalChart: null, timelineChart: null, playing: null, events: []};

  const today = new Date();
  $('fTo').value = today.toISOString().slice(0, 10);
  $('fFrom').value = new Date(today.getTime() - 14 * 86400000).toISOString().slice(0, 10);
  $('fConf').addEventListener('input', () => $('fConfVal').textContent = Number($('fConf').value).toFixed(2));
  $('fConfVal').textContent = Number($('fConf').value).toFixed(2);

  function params(extra = {}) {
    const p = new URLSearchParams();
    p.set('from', $('fFrom').value);
    const to = new Date(Date.parse($('fTo').value) + 86400000).toISOString().slice(0, 10);
    p.set('to', to);
    p.set('minConfidence', $('fConf').value);
    p.set('detector', $('fDetector').value);
    p.set('fusion', $('fFusion').value);
    if ($('fRegion').value) p.set('region', $('fRegion').value);
    if ($('fAsn').value) p.set('asn', $('fAsn').value);
    Object.entries(extra).forEach(([k, v]) => v === null ? p.delete(k) : p.set(k, v));
    return p;
  }
  function periodMs() {
    return [Date.parse($('fFrom').value), Math.min(Date.now(), Date.parse($('fTo').value) + 86400000)];
  }

  // ---------- карта ----------
  const map = L.map('map', {zoomSnap: 0.25}).setView([48.5, 31.3], 5.6);
  L.tileLayer('https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png', {
    maxZoom: 10, opacity: 0.35, attribution: '© OpenStreetMap; межі: Natural Earth'
  }).addTo(map);

  async function loadRegions() {
    const geo = await NP.get('/api/geo/regions');
    state.regionsLayer = L.geoJSON(geo, {
      style: () => ({color: '#555', weight: 1, fillColor: '#bbb', fillOpacity: 0.75}),
      onEachFeature: (f, layer) => {
        layer.on('click', () => selectEntity(f.properties.iso, f.properties.name_uk));
        layer.bindTooltip(() => tooltipFor(f.properties.iso, f.properties.name_uk), {sticky: true});
      }
    }).addTo(map);
    state.probesLayer = L.layerGroup().addTo(map);
  }

  function tooltipFor(key, name) {
    const e = state.mapState && state.mapState.entities.find(x => x.key === key);
    if (!e || e.health === null) return `<b>${NP.esc(name)}</b> (${key})<br>немає даних`;
    const sig = Object.entries(e.signals || {}).map(([k, v]) => `${k}: ${v.toFixed(2)}`).join('<br>');
    return `<b>${NP.esc(name)}</b> (${key})<br>індекс: <b>${e.health.toFixed(1)}</b><br>${sig}`;
  }

  async function loadMapState(atIso) {
    const p = new URLSearchParams({detector: $('fDetector').value, fusion: $('fFusion').value});
    if (atIso) p.set('at', atIso);
    const s = await NP.get('/api/map?' + p);
    state.mapState = s;
    const byKey = Object.fromEntries(s.entities.map(e => [e.key, e]));
    state.regionsLayer.eachLayer(l => {
      const e = byKey[l.feature.properties.iso];
      l.setStyle({fillColor: NP.healthColor(e ? e.health : null)});
    });
    state.probesLayer.clearLayers();
    s.probes.filter(p => p.lat !== null).forEach(p => {
      L.circleMarker([p.lat, p.lon], {radius: 4, weight: 1, color: '#fff', fillOpacity: 0.95,
        fillColor: p.online ? '#1a9850' : '#d73027'})
        .bindTooltip(`Зонд #${p.id}<br>AS${p.asn ?? '?'} · ${p.region ?? '?'}<br>${p.online ? 'онлайн' : 'офлайн'}`)
        .addTo(state.probesLayer);
    });
    const ua = byKey['UA'];
    $('timeLabel').textContent = (atIso ? NP.fmt(atIso) : 'зараз') + (ua && ua.health !== null ? ` · UA ${ua.health.toFixed(0)}` : '');
    showEntityHealth();
  }

  // ---------- програвач історії ----------
  function sliderTime() {
    const [a, b] = periodMs();
    const v = Number($('timeSlider').value);
    return new Date(a + (b - a) * v / 100);
  }
  let sliderTimer = null;
  $('timeSlider').addEventListener('input', () => {
    clearTimeout(sliderTimer);
    const t = sliderTime();
    $('timeLabel').textContent = NP.fmt(t.toISOString());
    sliderTimer = setTimeout(() => loadMapState(t.toISOString()).catch(showError), 250);
  });
  $('btnNow').addEventListener('click', () => { stopPlay(); $('timeSlider').value = 100; loadMapState(null).catch(showError); });
  $('btnPlay').addEventListener('click', () => {
    if (state.playing) { stopPlay(); return; }
    $('btnPlay').textContent = '⏸';
    if (Number($('timeSlider').value) >= 100) $('timeSlider').value = 0;
    state.playing = setInterval(async () => {
      const v = Number($('timeSlider').value) + 1;
      if (v > 100) { stopPlay(); return; }
      $('timeSlider').value = v;
      try { await loadMapState(sliderTime().toISOString()); } catch (e) { showError(e); stopPlay(); }
    }, 900);
  });
  function stopPlay() { clearInterval(state.playing); state.playing = null; $('btnPlay').textContent = '▶'; }

  // ---------- сигнали сутності ----------
  async function selectEntity(key, name) {
    state.entity = key; state.entityName = name;
    $('entityTitle').textContent = `Сигнали: ${name} (${key})`;
    const p = params({region: null, asn: null, minConfidence: null, detector: null, fusion: null});
    p.set('entity', key);
    const series = await NP.get('/api/signals?' + p);
    const [a, b] = periodMs();
    if (state.signalChart) state.signalChart.destroy();
    state.signalChart = new Chart($('signalChart'), {
      type: 'line', data: {datasets: NP.seriesDatasets(series, true)},
      options: {animation: false, maintainAspectRatio: false, parsing: false, normalized: true,
        interaction: {mode: 'nearest', intersect: false},
        scales: {x: NP.timeAxis(a, b), y: {suggestedMin: 0, suggestedMax: 1.3}},
        plugins: {legend: {labels: {boxWidth: 10, font: {size: 11}}},
          tooltip: {callbacks: {title: items => NP.fmt(items[0].parsed.x)}}}}
    });
    showEntityHealth();
  }

  function showEntityHealth() {
    const e = state.mapState && state.mapState.entities.find(x => x.key === state.entity);
    if (!e) { $('entityHealth').innerHTML = ''; return; }
    $('entityHealth').innerHTML = `<span>Індекс здоров'я: <b>${e.health === null ? '—' : e.health.toFixed(1)}</b></span>`
      + `<span>Дані на: <b>${NP.fmt(e.latest)}</b></span>`
      + Object.entries(e.signals || {}).map(([k, v]) => `<span>${k}: <b>${v.toFixed(2)}</b></span>`).join('');
  }

  // ---------- таймлайн і таблиця подій ----------
  async function loadEvents() {
    const ev = await NP.get('/api/outages?' + params());
    state.events = ev;
    const labels = [...new Set(ev.map(e => e.entityName + ' (' + e.entity + ')'))].sort();
    const [a, b] = periodMs();
    if (state.timelineChart) state.timelineChart.destroy();
    state.timelineChart = new Chart($('timelineChart'), {
      type: 'bar',
      data: {labels, datasets: [{
        label: 'Відключення',
        data: ev.map(e => ({x: [Date.parse(e.start), Math.max(Date.parse(e.end), Date.parse(e.start) + 600000)],
          y: e.entityName + ' (' + e.entity + ')', id: e.id, c: e.confidence, d: e.depth})),
        backgroundColor: ev.map(e => NP.confColor(e.confidence)),
        borderColor: ev.map(e => NP.confColor(e.confidence, 1)), borderWidth: 1, minBarLength: 3, barThickness: 10
      }]},
      options: {indexAxis: 'y', animation: false, maintainAspectRatio: false, parsing: {xAxisKey: 'x', yAxisKey: 'y'},
        scales: {x: NP.timeAxis(a, b), y: {ticks: {font: {size: 10}}}},
        plugins: {legend: {display: false}, tooltip: {callbacks: {
          label: c => `${NP.fmt(c.raw.x[0])} – ${NP.fmt(c.raw.x[1])}; глибина ${(c.raw.d * 100).toFixed(0)}%, достовірність ${c.raw.c.toFixed(2)}`}}},
        onClick: (evt, els) => { if (els.length) window.location = '/events/' + state.timelineChart.data.datasets[0].data[els[0].index].id; }
      }
    });
    $('eventsTable').innerHTML = '<tr><th>#</th><th>Сутність</th><th>Початок</th><th>Тривалість</th><th>Глибина</th><th>Достовірність</th><th>Джерела</th><th>Першим</th><th>Зонди</th></tr>'
      + ev.slice().reverse().map(e => `<tr class="clickable" onclick="location='/events/${e.id}'"><td>${e.id}</td><td>${NP.esc(e.entityName)} <small>${e.entity}</small></td>`
        + `<td>${NP.fmt(e.start)}</td><td>${e.durationMinutes} хв</td><td>${(e.depth * 100).toFixed(0)}%</td>`
        + `<td style="background:${NP.confColor(e.confidence, 0.35)}">${e.confidence.toFixed(2)}</td><td>${e.sources}/${e.signals}</td>`
        + `<td>${e.firstSource ? NP.badge(e.firstSource) : ''}</td><td>${e.probesOffline}</td></tr>`).join('');
  }

  // ---------- аналітика ----------
  function statsRows(list, withHealth) {
    return '<tr><th>Назва</th><th>Подій</th><th>Простій, хв</th><th>Сер. тривалість</th><th>Макс. глибина</th><th>Доступність</th>'
      + (withHealth ? '<th>Індекс</th>' : '') + '</tr>'
      + list.map(s => `<tr class="clickable" data-key="${s.entityKey}"><td>${NP.esc(s.name)} <small>${s.entityKey}</small></td><td>${s.outages}</td>`
        + `<td>${s.downtimeMinutes}</td><td>${s.meanDurationMinutes}</td><td>${(s.maxDepth * 100).toFixed(0)}%</td>`
        + `<td>${s.availabilityPct.toFixed(2)}%</td>` + (withHealth ? `<td style="background:${NP.healthColor(s.healthIndex)}55">${s.healthIndex ?? '—'}</td>` : '') + '</tr>').join('');
  }
  async function loadAnalytics() {
    const p = params({region: null, asn: null});
    const [prov, reg, src, heat, status] = await Promise.all([
      NP.get('/api/analytics/providers?' + p), NP.get('/api/analytics/regions?' + p),
      NP.get('/api/analytics/sources?' + p), NP.get('/api/analytics/heatmap?' + p), NP.get('/api/status')]);
    $('providersTable').innerHTML = statsRows(prov, true);
    $('regionsTable').innerHTML = statsRows(reg, true);
    document.querySelectorAll('#providersTable tr[data-key], #regionsTable tr[data-key]').forEach(tr =>
      tr.addEventListener('click', () => selectEntity(tr.dataset.key, tr.cells[0].firstChild.textContent.trim()).catch(showError)));
    $('sourcesTable').innerHTML = '<tr><th>Джерело</th><th>Подій</th><th>Першим</th><th>Сер. затримка</th><th>Лише це джерело</th></tr>'
      + src.map(s => `<tr><td>${NP.badge(s.source)}</td><td>${s.events}</td><td>${(s.firstShare * 100).toFixed(0)}%</td>`
        + `<td>${s.meanDelayMinutes} хв</td><td>${s.uniqueEvents} (${(s.uniqueShare * 100).toFixed(0)}%)</td></tr>`).join('');
    renderHeatmap(heat);
    $('collectorsTable').innerHTML = '<tr><th>Колектор</th><th>Останній запуск</th><th>Стан</th><th>Успіх</th></tr>'
      + Object.entries(status.collectors).map(([k, v]) => `<tr><td>${k}</td><td>${NP.fmt(v.lastRun)}</td>`
        + `<td class="${v.lastStatus === 'OK' ? 'ok' : 'fail'}" title="${NP.esc(v.lastMessage || '')}">${v.lastStatus || '—'}</td><td>${NP.fmt(v.lastSuccess)}</td></tr>`).join('');
  }
  function renderHeatmap(h) {
    const max = Math.max(1, ...h.downtimeMinutes.flat());
    let html = '<table><tr><th></th>' + [...Array(24).keys()].map(x => `<th>${x}</th>`).join('') + '</tr>';
    h.days.forEach((d, i) => {
      html += `<tr><th>${d}</th>` + h.downtimeMinutes[i].map((v, j) => {
        const a = v / max;
        return `<td title="${d} ${j}:00 — ${v} хв, подій: ${h.counts[i][j]}" style="background:rgba(215,48,39,${a.toFixed(2)})">${h.counts[i][j] || ''}</td>`;
      }).join('') + '</tr>';
    });
    $('heatmap').innerHTML = html + '</table>';
  }

  async function loadAlerts() {
    const al = await NP.get('/api/alerts?active=true');
    const b = $('alertBanner');
    if (!al.length) { b.classList.add('hidden'); return; }
    b.classList.remove('hidden');
    b.innerHTML = '<b>Сповіщення:</b>' + al.slice(0, 6).map(a => `<div class="alert-item">⚠ ${NP.fmt(a.eventStart)} — ${NP.esc(a.message)}</div>`).join('');
  }

  function showError(e) { console.error(e); }

  async function refreshAll() {
    const p = params();
    $('lnkCsv').href = '/api/export.csv?' + p;
    $('lnkGeo').href = '/api/export.geojson?' + p;
    await Promise.all([loadMapState(null), loadEvents(), loadAnalytics(), loadAlerts(),
      selectEntity(state.entity, state.entityName)].map(x => x.catch(showError)));
  }

  $('btnApply').addEventListener('click', () => refreshAll());
  $('btnCollect').addEventListener('click', async () => {
    const r = await fetch('/api/collect?source=all', {method: 'POST'});
    const j = await r.json();
    alert(r.ok ? 'Збір запущено: ' + j.collectors.join(', ') : 'Помилка: ' + (j.detail || r.status));
  });

  loadRegions().then(refreshAll).catch(showError);
  setInterval(() => { if (!state.playing && Number($('timeSlider').value) >= 100) { loadMapState(null).catch(showError); loadAlerts().catch(showError); } }, 120000);
})();
