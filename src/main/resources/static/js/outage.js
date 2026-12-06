/* Сторінка одного збою: опис реченням, картки, графік, хто помітив, датчики, технічні деталі. */
(function () {
  const {t, esc, chip, info} = NP;
  const $ = id => document.getElementById(id);
  const id = document.body.dataset.eventId;

  function card(label, hint, value, sub) {
    return `<article class="kpi"><div class="kpi-label">${esc(label)}${hint ? ' ' + info(hint) : ''}</div>`
      + `<div class="kpi-value kpi-value-sm">${value}</div>${sub ? `<div class="kpi-sub">${sub}</div>` : ''}</article>`;
  }

  function render(d) {
    const o = d.event;
    document.title = t('outage.title', o.entityName) + ' — UA-NetPulse';
    $('title').textContent = t('outage.title', o.entityName);
    $('hero').className = 'hero st-' + o.statusKey + '-border';
    $('summary').innerHTML = `<p class="region-status">${chip(o.statusKey, o.statusLabel, true)} `
      + (o.ongoing ? `<span class="badge-live">${esc(t('outage.ongoing'))}</span>` : `<span class="muted">${esc(t('outage.finished'))}</span>`)
      + `</p><p class="summary">${esc(o.summaryText)}</p>`;

    const c = NP.cfg;
    const scale = [['degraded', null, 100 - c.statusDegraded], ['serious', 100 - c.statusDegraded, 100 - c.statusSerious],
      ['down', 100 - c.statusSerious, 100]].map(([k, a, b]) => `${t('status.' + k)} — ${a === null ? t('outages.timeline.dropUpTo', b) : t('outages.timeline.drop', a, b)}`).join('; ');
    $('cards').innerHTML = [
      card(t('event.when'), null, esc(o.whenText), o.whenText.startsWith(o.startText) ? '' : esc(o.startText)),
      card(t('event.duration'), null, esc(o.durationText), o.ongoing ? esc(t('outage.ongoing')) : ''),
      card(t('event.drop'), t('event.drop.hint'), esc(o.dropText), chip(o.statusKey, o.statusLabel)),
      card(t('event.confidence'), t('event.confidence.hint'), esc(o.confidenceLabel) + ' ' + info(o.confidenceHint),
        esc(o.sources === 1 ? t('outage.summary.sources.one')
          : t('outage.summary.sources.many', o.sources, NP.plural(o.sources, 'source.instr')))),
      card(t('event.first'), t('event.first.hint'), esc(o.firstSourceName || '—'), ''),
      card(t('event.sensors'), t('event.sensors.hint'),
        o.probesOffline ? esc(t('outage.summary.sensors', NP.count(o.probesOffline, 'sensor'))).replace(/\.$/, '') : esc(t('event.sensors.none')), '')
    ].join('');
    $('cards').insertAdjacentHTML('beforeend', `<p class="muted small cards-note">${esc(t('event.status.hint', scale))}</p>`);

    // графік
    $('chartTitle').textContent = t('chart.question.outage', o.entityLocative || o.entityName);
    const pts = d.series.flatMap(s => s.points.map(p => Date.parse(p.ts)));
    const from = pts.length ? Math.min(...pts) : Date.parse(o.start) - 7200000;
    const to = pts.length ? Math.max(...pts) : Date.parse(o.end) + 7200000;
    NP.signalChart($('chart'), {series: d.series, outages: [o], from, to, entity: o.entity, title: $('chartTitle').textContent});

    // хто помітив
    const contrib = d.contributions.slice().sort((a, b) => a.delayMinutes - b.delayMinutes);
    $('sources').innerHTML = contrib.length ? '<div class="tbl-wrap"><table class="tbl"><thead><tr>'
      + ['source', 'signal', 'delay', 'drop'].map(k => `<th scope="col">${esc(t('event.sources.col.' + k))}</th>`).join('')
      + '</tr></thead><tbody>' + contrib.map(x => `<tr><td>${esc(x.sourceName)}</td><td>${esc(x.signalName)}`
        + `<div class="muted small">${esc(x.rangeText)}</div><div class="research-only mono small">${esc(x.signal)}</div></td>`
        + `<td>${x.delayMinutes === 0 ? '<b>' + esc(x.delayText) + '</b>' : esc(x.delayText)}</td><td>${esc(x.dropText)}</td></tr>`).join('')
      + '</tbody></table></div>' : `<p class="empty">${esc(t('common.noData'))}</p>`;

    // датчики
    const probes = d.offlineProbes || [];
    if (!probes.length) {
      $('sensorsMap').remove();
      $('sensors').innerHTML = `<p class="empty">${esc(t('event.sensors.none'))}</p>`;
    } else {
      const map = L.map($('sensorsMap'), {scrollWheelZoom: false});
      L.tileLayer('https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png', {maxZoom: 12, opacity: 0.6,
        attribution: '© OpenStreetMap'}).addTo(map);
      const pts2 = probes.filter(p => p.lat !== null).map(p => {
        L.circleMarker([p.lat, p.lon], {radius: 6, color: '#3a0000', weight: 1, fillColor: '#d32f2f', fillOpacity: 1})
          .bindTooltip(`${esc(t('map.tooltip.sensor'))} #${p.id}`).addTo(map);
        return [p.lat, p.lon];
      });
      if (pts2.length) map.fitBounds(pts2, {padding: [30, 30], maxZoom: 9}); else map.setView([48.6, 31.3], 5);
      $('sensors').innerHTML = '<div class="tbl-wrap"><table class="tbl"><thead><tr>'
        + ['sensor', 'provider', 'region', 'now'].map(k => `<th scope="col">${esc(t('event.sensors.col.' + k))}</th>`).join('')
        + '</tr></thead><tbody>' + probes.map(p => `<tr><td>#${p.id}</td><td>${esc(p.providerName || t('event.sensors.otherProvider'))}</td>`
          + `<td>${esc(p.regionName || '—')}</td><td>${p.online ? '<span class="dot dot-on" aria-hidden="true"></span> ' + esc(t('event.sensors.online'))
            : '<span class="dot dot-off" aria-hidden="true"></span> ' + esc(t('event.sensors.offline'))}</td></tr>`).join('')
        + '</tbody></table></div>';
    }

    // технічні деталі (лише в режимі дослідника)
    const raw = Object.fromEntries(['id', 'entity', 'start', 'end', 'durationMinutes', 'depth', 'confidence', 'sources', 'signals',
      'firstSource', 'probesOffline', 'detector', 'fusion', 'relatedEntities'].map(k => [k, o[k]]));
    $('tech').textContent = JSON.stringify(raw, null, 2) + '\n\ncontributions:\n'
      + contrib.map(x => `${x.source.padEnd(9)} ${x.signal.padEnd(16)} ${x.start} – ${x.end} UTC  depth=${x.depth.toFixed(3)}  delay=${x.delayMinutes} хв`).join('\n');
  }

  async function load() {
    NP.loading($('summary'), 'block', 2);
    NP.loading($('cards'), 'block', 3);
    NP.loading($('chart'), 'chart');
    try {
      render(await NP.get('/api/outages/' + encodeURIComponent(id)));
    } catch (e) {
      if (e.status === 404 || e.status === 400) {
        $('content').innerHTML = `<section class="card"><h1>${esc(t('event.notFound'))}</h1></section>`;
      } else {
        NP.fail($('summary'), e, load);
        $('cards').innerHTML = '';
        $('chart').innerHTML = '';
      }
    }
  }

  document.addEventListener('DOMContentLoaded', load);
})();
