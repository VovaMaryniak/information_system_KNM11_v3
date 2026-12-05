/* Сторінка узгодженої події */
(async function () {
  const $ = id => document.getElementById(id);
  const id = $('eventRoot').dataset.eventId;
  try {
    const d = await NP.get('/api/outages/' + id);
    const e = d.event;
    $('evTitle').textContent = `Подія #${e.id}: ${e.entityName} (${e.entity})`;
    $('evSummary').innerHTML = [
      ['Початок', NP.fmt(e.start)], ['Кінець', NP.fmt(e.end)], ['Тривалість', e.durationMinutes + ' хв'],
      ['Глибина падіння', (e.depth * 100).toFixed(0) + '%'], ['Достовірність', e.confidence.toFixed(2)],
      ['Джерел / сигналів', e.sources + ' / ' + e.signals], ['Першим виявив', e.firstSource ? NP.badge(e.firstSource) : '—'],
      ['Відключених зондів', e.probesOffline], ['Метод', e.detector + ' + ' + e.fusion],
      ['Пов\'язані сутності', e.relatedEntities || '—']
    ].map(([k, v]) => `<span>${k}: <b>${v}</b></span>`).join('');

    const s0 = Date.parse(e.start), s1 = Date.parse(e.end);
    const all = d.series.flatMap(s => s.points.map(p => Date.parse(p.ts)));
    const min = Math.min(...all, s0), max = Math.max(...all, s1);
    const band = {
      id: 'band',
      beforeDatasetsDraw(chart) {
        const {ctx, chartArea, scales} = chart;
        const x0 = scales.x.getPixelForValue(s0), x1 = scales.x.getPixelForValue(s1);
        ctx.save(); ctx.fillStyle = 'rgba(215,48,39,0.12)';
        ctx.fillRect(x0, chartArea.top, Math.max(2, x1 - x0), chartArea.bottom - chartArea.top); ctx.restore();
      }
    };
    new Chart($('evChart'), {
      type: 'line', data: {datasets: NP.seriesDatasets(d.series, true)}, plugins: [band],
      options: {animation: false, maintainAspectRatio: false, parsing: false,
        interaction: {mode: 'nearest', intersect: false},
        scales: {x: NP.timeAxis(min, max), y: {suggestedMin: 0, suggestedMax: 1.3, title: {display: true, text: 'v / звичайний рівень'}}},
        plugins: {legend: {labels: {boxWidth: 10, font: {size: 11}}}, tooltip: {callbacks: {title: it => NP.fmt(it[0].parsed.x)}}}}
    });

    $('contribTable').innerHTML = '<tr><th>Джерело</th><th>Сигнал</th><th>Початок</th><th>Кінець</th><th>Затримка</th><th>Глибина</th></tr>'
      + d.contributions.map(c => `<tr><td>${NP.badge(c.source)}</td><td>${c.signal}</td><td>${NP.fmt(c.start)}</td><td>${NP.fmt(c.end)}</td>`
        + `<td>${c.delayMinutes === 0 ? '<b>першим</b>' : '+' + c.delayMinutes + ' хв'}</td><td>${(c.depth * 100).toFixed(0)}%</td></tr>`).join('');

    const map = L.map('probeMap').setView([48.5, 31.3], 5);
    L.tileLayer('https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png', {maxZoom: 12, opacity: 0.5, attribution: '© OpenStreetMap'}).addTo(map);
    const geo = await NP.get('/api/geo/regions');
    L.geoJSON(geo, {style: f => ({color: '#666', weight: 1, fillOpacity: f.properties.iso === e.entity ? 0.35 : 0.03,
      fillColor: '#d73027'})}).addTo(map);
    const pts = d.offlineProbes.filter(p => p.lat !== null);
    pts.forEach(p => L.circleMarker([p.lat, p.lon], {radius: 5, color: '#fff', weight: 1, fillColor: '#d73027', fillOpacity: 1})
      .bindTooltip(`#${p.id} AS${p.asn}`).addTo(map));
    if (pts.length) map.fitBounds(pts.map(p => [p.lat, p.lon]), {maxZoom: 9, padding: [30, 30]});
    $('probesTable').innerHTML = d.offlineProbes.length
      ? '<tr><th>Зонд</th><th>ASN</th><th>Область</th><th>Поточний статус</th></tr>' + d.offlineProbes.map(p =>
        `<tr><td><a href="https://atlas.ripe.net/probes/${p.id}/" target="_blank">#${p.id}</a></td><td>${p.asn ?? ''}</td><td>${p.region ?? ''}</td><td>${p.status}</td></tr>`).join('')
      : '<tr><td>Зонди Atlas у цій сутності не відключались (або відсутні).</td></tr>';
  } catch (err) {
    $('evTitle').textContent = 'Помилка: ' + err.message;
  }
})();
