/*
 * UA-NetPulse: спільні компоненти інтерфейсу.
 * Тексти беруться з window.NP_MSG (messages_uk.properties), налаштування — з window.NP_CFG.
 * Сирі значення API тут лише візуалізуються; людські підписи (statusLabel, summaryText, …)
 * формує сервер (HumanFormatter).
 */
const NP = (() => {
  const MSG = window.NP_MSG || {};
  const CFG = window.NP_CFG || {};
  const TZ = CFG.zone || 'Europe/Kyiv';
  const DAY = 86400000;

  /** Текст за ключем із підстановкою {0}, {1}, … */
  function t(key, ...args) {
    const s = MSG[key];
    if (s === undefined) return key;
    return s.replace(/\{(\d+)\}/g, (m, i) => (args[i] === undefined ? m : String(args[i])));
  }

  /** Форма множини: 0 — «година», 1 — «години», 2 — «годин». */
  function pluralForm(n) {
    const a = Math.abs(n), m10 = a % 10, m100 = a % 100;
    if (m10 === 1 && m100 !== 11) return 0;
    if (m10 >= 2 && m10 <= 4 && (m100 < 12 || m100 > 14)) return 1;
    return 2;
  }
  function plural(n, key) {
    const f = (MSG['plural.' + key] || '').split(',');
    return (f[pluralForm(n)] || f[f.length - 1] || '').trim();
  }
  const count = (n, key) => `${n} ${plural(n, key)}`;

  function esc(s) {
    return String(s ?? '').replace(/[&<>"']/g, c => ({'&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;'}[c]));
  }

  // ---------------------------------------------------------------- час (Київ)
  const fDayMonth = new Intl.DateTimeFormat('uk-UA', {timeZone: TZ, day: 'numeric', month: 'long'});
  const fDayMonthShort = new Intl.DateTimeFormat('uk-UA', {timeZone: TZ, day: 'numeric', month: 'short'});
  const fYear = new Intl.DateTimeFormat('uk-UA', {timeZone: TZ, year: 'numeric'});
  const fTime = new Intl.DateTimeFormat('uk-UA', {timeZone: TZ, hour: '2-digit', minute: '2-digit', hourCycle: 'h23'});
  const toMs = ts => (typeof ts === 'number' ? ts : Date.parse(ts));

  function time(ts) { return ts == null ? '—' : fTime.format(toMs(ts)); }
  /** «6 грудня, 14:35» (з роком, якщо не поточний). */
  function dateTime(ts) {
    if (ts == null) return '—';
    const ms = toMs(ts);
    let d = fDayMonth.format(ms);
    if (fYear.format(ms) !== fYear.format(Date.now())) d += ' ' + fYear.format(ms);
    return t('time.dateTime', d, fTime.format(ms));
  }
  /** «щойно», «12 хв тому», «2 год тому», далі — дата. */
  function relative(ts) {
    if (ts == null) return '—';
    const s = (Date.now() - toMs(ts)) / 1000;
    if (s < 60) return t('time.justNow');
    if (s < 3600) return t('time.minutesAgo', Math.floor(s / 60));
    if (s < 6 * 3600) return t('time.hoursAgo', Math.floor(s / 3600));
    return dateTime(ts);
  }
  /** Зсув київського часу від UTC у хвилинах для моменту ms. */
  function kyivOffset(ms) {
    const d = new Date(ms);
    return (Date.parse(d.toLocaleString('en-US', {timeZone: 'Europe/Kyiv'}))
      - Date.parse(d.toLocaleString('en-US', {timeZone: 'UTC'}))) / 60000;
  }
  /** «Круглі» поділки осі часу за київським часом (повні години або півночі). */
  function timeTicks(from, to) {
    const span = to - from, H = 3600000;
    const steps = [H / 6, H / 4, H / 2, H, 2 * H, 3 * H, 6 * H, 12 * H, DAY, 2 * DAY, 7 * DAY, 14 * DAY];
    const step = steps.find(s => span / s <= 7) || 30 * DAY;
    const out = [];
    const off = kyivOffset(from) * 60000;
    let t0 = Math.ceil((from + off) / Math.min(step, DAY)) * Math.min(step, DAY) - off;
    if (step > DAY) t0 = Math.ceil((from + off) / DAY) * DAY - off;
    for (let x = t0; x <= to && out.length < 40; x += step) {
      // поправка на перехід на літній/зимовий час для поділок «опівночі»
      const fix = step >= DAY ? (kyivOffset(from) - kyivOffset(x)) * 60000 : 0;
      out.push({value: x + fix});
    }
    return out;
  }
  function axisLabel(ms, spanMs) {
    return spanMs <= 1.5 * DAY ? fTime.format(ms) : fDayMonthShort.format(ms) + (spanMs <= 4 * DAY ? ' ' + fTime.format(ms) : '');
  }

  // ---------------------------------------------------------------- статуси
  const COLORS = {ok: '#2e9e4f', degraded: '#f2c230', serious: '#ef7d22', down: '#d32f2f', nodata: '#c3c9d1'};
  const ICONS = {ok: '✓', degraded: '!', serious: '▲', down: '✕', nodata: '?'};
  const STATUS_ORDER = ['ok', 'degraded', 'serious', 'down', 'nodata'];

  function statusKeyOf(index) {
    if (index == null || Number.isNaN(index)) return 'nodata';
    if (index >= CFG.statusOk) return 'ok';
    if (index >= CFG.statusDegraded) return 'degraded';
    if (index >= CFG.statusSerious) return 'serious';
    return 'down';
  }
  /** Статус словами з кольором та іконкою (колір не єдиний носій інформації). */
  function chip(key, label, big) {
    return `<span class="chip st-${esc(key)}${big ? ' chip-big' : ''}"><span class="chip-icon" aria-hidden="true">${ICONS[key] || ''}</span>${esc(label || t('status.' + key))}</span>`;
  }
  function confidence(key, label, hint) {
    return `<span class="conf conf-${esc(key)}">${esc(t('outages.col.confidence'))}: <b>${esc(label)}</b></span>${info(hint)}`;
  }
  /** Діапазон індексу для статусу (для легенди): «80–100». */
  function statusRange(key) {
    const r = {ok: [CFG.statusOk, 100], degraded: [CFG.statusDegraded, CFG.statusOk - 1],
      serious: [CFG.statusSerious, CFG.statusDegraded - 1], down: [0, CFG.statusSerious - 1]}[key];
    return r ? t('status.range', r[0], r[1]) : '';
  }
  function legend(withSensors) {
    const items = STATUS_ORDER.map(k => `<li>${chip(k)}${k !== 'nodata' ? ` <span class="muted">${statusRange(k)}</span>` : ''}</li>`);
    if (withSensors) {
      items.push(`<li><span class="dot dot-on" aria-hidden="true"></span>${esc(t('map.sensorOnline'))}</li>`);
      items.push(`<li><span class="dot dot-off" aria-hidden="true"></span>${esc(t('map.sensorOffline'))}</li>`);
    }
    return `<ul class="legend" aria-label="${esc(t('map.legend'))}">${items.join('')}</ul>`;
  }

  // ---------------------------------------------------------------- підказки ⓘ
  function info(text) {
    if (!text) return '';
    return `<button type="button" class="info" data-tip="${esc(text)}" aria-label="${esc(t('common.info'))} ${esc(text)}">ⓘ</button>`;
  }
  let tipEl = null;
  function showTip(btn) {
    hideTip();
    tipEl = document.createElement('div');
    tipEl.className = 'tip';
    tipEl.setAttribute('role', 'tooltip');
    tipEl.textContent = btn.dataset.tip;
    document.body.appendChild(tipEl);
    const r = btn.getBoundingClientRect(), w = tipEl.offsetWidth, h = tipEl.offsetHeight;
    let x = r.left + r.width / 2 - w / 2 + window.scrollX;
    x = Math.max(8 + window.scrollX, Math.min(x, window.scrollX + document.documentElement.clientWidth - w - 8));
    let y = r.top + window.scrollY - h - 8;
    if (r.top - h - 8 < 0) y = r.bottom + window.scrollY + 8;
    tipEl.style.left = x + 'px';
    tipEl.style.top = y + 'px';
    btn.setAttribute('aria-expanded', 'true');
    tipEl._owner = btn;
  }
  function hideTip() {
    if (tipEl) { tipEl._owner && tipEl._owner.setAttribute('aria-expanded', 'false'); tipEl.remove(); tipEl = null; }
  }
  document.addEventListener('mouseover', e => { const b = e.target.closest && e.target.closest('.info'); if (b) showTip(b); });
  document.addEventListener('mouseout', e => { const b = e.target.closest && e.target.closest('.info'); if (b) hideTip(); });
  document.addEventListener('focusin', e => { if (e.target.classList && e.target.classList.contains('info')) showTip(e.target); });
  document.addEventListener('focusout', e => { if (e.target.classList && e.target.classList.contains('info')) hideTip(); });
  document.addEventListener('click', e => {
    const b = e.target.closest && e.target.closest('.info');
    if (b) { e.preventDefault(); e.stopPropagation(); (tipEl && tipEl._owner === b) ? hideTip() : showTip(b); } else hideTip();
  });
  document.addEventListener('keydown', e => { if (e.key === 'Escape') hideTip(); });

  // ---------------------------------------------------------------- стани
  function loading(el, kind = 'block', lines = 3) {
    if (!el) return;
    const inner = kind === 'chart' ? '<div class="sk sk-chart"></div>'
      : Array.from({length: lines}, (_, i) => `<div class="sk sk-line" style="width:${90 - i * 12}%"></div>`).join('');
    el.innerHTML = `<div class="skeleton" aria-busy="true">${inner}<span class="sr-only">${esc(t('common.loading'))}</span></div>`;
  }
  function empty(el, text) {
    if (el) el.innerHTML = `<p class="empty"><span aria-hidden="true">○</span> ${esc(text || t('common.noData'))}</p>`;
  }
  function fail(el, err, retry) {
    if (!el) return;
    el.innerHTML = `<div class="error" role="alert"><p>${esc(t('common.error', err && err.message ? err.message : err))}</p>`
      + (retry ? `<button type="button" class="btn secondary">${esc(t('common.retry'))}</button>` : '') + '</div>';
    if (retry) el.querySelector('button').addEventListener('click', retry);
  }

  async function get(url) {
    return request(url, {headers: {Accept: 'application/json, application/geo+json'}});
  }

  /** POST для службових дій (ручний збір, резервна копія). */
  async function post(url) {
    return request(url, {method: 'POST', headers: {Accept: 'application/json'}});
  }

  async function request(url, init) {
    const r = await fetch(url, init);
    if (!r.ok) {
      let msg = r.status + ' ' + r.statusText;
      try { const j = await r.json(); msg = j.detail || msg; } catch (e) { /* відповідь не JSON */ }
      const err = new Error(msg);
      err.status = r.status;
      throw err;
    }
    return r.json();
  }

  // ---------------------------------------------------------------- стан у URL
  const qs = {
    get(name, def) { const v = new URLSearchParams(location.search).get(name); return v === null || v === '' ? def : v; },
    set(obj, defaults = {}) {
      const p = new URLSearchParams(location.search);
      Object.entries(obj).forEach(([k, v]) => (v === null || v === undefined || v === '' || v === defaults[k]) ? p.delete(k) : p.set(k, v));
      const s = p.toString();
      history.replaceState(null, '', location.pathname + (s ? '?' + s : ''));
    }
  };

  // ---------------------------------------------------------------- період
  const PERIODS = {hour: 3600000, day: DAY, week: 7 * DAY, month: 30 * DAY, quarter: 90 * DAY};
  function periodBar(el, value, options, onChange) {
    el.setAttribute('role', 'group');
    el.setAttribute('aria-label', t('period.label'));
    el.classList.add('segmented');
    el.innerHTML = options.map(o => `<button type="button" data-p="${o}" aria-pressed="${o === value}">${esc(t('period.' + o))}</button>`).join('');
    el.addEventListener('click', e => {
      const b = e.target.closest('button[data-p]');
      if (!b) return;
      el.querySelectorAll('button').forEach(x => x.setAttribute('aria-pressed', String(x === b)));
      onChange(b.dataset.p);
    });
  }
  function periodRange(p) {
    const to = Date.now();
    return {from: to - (PERIODS[p] || PERIODS.week), to, period: p};
  }
  const iso = ms => new Date(ms).toISOString();

  // ---------------------------------------------------------------- режим дослідника
  const RESEARCH_KEY = 'np.research';
  function researchMode() { try { return localStorage.getItem(RESEARCH_KEY) === '1'; } catch (e) { return false; } }
  function setResearchMode(on) {
    try { localStorage.setItem(RESEARCH_KEY, on ? '1' : '0'); } catch (e) { /* приватний режим браузера */ }
    document.body.classList.toggle('research-mode', on);
  }

  // ---------------------------------------------------------------- навігація (мобільне меню)
  document.addEventListener('DOMContentLoaded', () => {
    document.body.classList.toggle('research-mode', researchMode());
    const btn = document.querySelector('.nav-toggle');
    const nav = document.getElementById('mainNav');
    if (btn && nav) {
      btn.addEventListener('click', () => {
        const open = btn.getAttribute('aria-expanded') !== 'true';
        btn.setAttribute('aria-expanded', String(open));
        nav.classList.toggle('open', open);
      });
    }
  });

  // ---------------------------------------------------------------- графік сигналів
  const SIGNAL_COLORS = {
    'ioda.bgp': '#1f4e9c', 'ioda.active': '#d26a00', 'ioda.telescope': '#7b3fa0', 'ioda.gtr': '#8c6d1f',
    'atlas.online': '#0f8b8d', 'atlas.rtt': '#c2185b', 'atlas.loss': '#5d4037',
    'ripe.visibility': '#2e7d32', 'ripe.prefixes': '#558b2f', 'ripe.updates': '#757575'
  };
  const DEFAULT_SIGNALS = {
    COUNTRY: ['ioda.bgp', 'ioda.active', 'ioda.telescope', 'atlas.online'],
    REGION: ['ioda.bgp', 'ioda.active', 'atlas.online'],
    ASN: ['ioda.bgp', 'ioda.active', 'ripe.visibility', 'atlas.online']
  };
  const MAX_LINES = 4;
  const GAP_MS = 25 * 60000;

  function entityType(key) {
    if (key === 'UA') return 'COUNTRY';
    return /^AS\d+$/.test(key) ? 'ASN' : 'REGION';
  }

  /** Рядок → точки Chart.js у % від норми; великі пропуски розривають лінію. */
  function toPoints(s) {
    const out = [];
    let prev = null;
    for (const p of s.points) {
      if (p.normalized === null || p.normalized === undefined) continue;
      const x = Date.parse(p.ts);
      if (prev !== null && x - prev > GAP_MS) out.push({x: prev + 60000, y: null});
      out.push({x, y: Math.min(200, Math.round(p.normalized * 1000) / 10)});
      prev = x;
    }
    return out;
  }

  /**
   * Графік «% від звичайного рівня» з перемикачами показників (не більше 4 ліній),
   * сірою смугою норми й виділеними збоями.
   *
   * @param box     контейнер
   * @param opts    {series, outages, from, to, entity, title}
   */
  function signalChart(box, opts) {
    const series = (opts.series || []).filter(s => s.points.some(p => p.normalized !== null));
    if (!series.length) { empty(box, t('chart.noSignals')); return null; }
    const type = entityType(opts.entity || 'UA');
    const avail = series.map(s => s.signal);
    let selected = (DEFAULT_SIGNALS[type] || []).filter(s => avail.includes(s));
    avail.forEach(s => { if (selected.length < 3 && !selected.includes(s) && s !== 'ripe.updates') selected.push(s); });
    if (opts.selected) selected = opts.selected.filter(s => avail.includes(s)).slice(0, MAX_LINES);

    box.innerHTML = `<div class="sig-chips" role="group" aria-label="${esc(t('chart.signals'))}"></div>`
      + '<p class="chart-limit muted" hidden></p>'
      + '<div class="chart-wrap"><canvas></canvas></div>'
      + `<ul class="chart-legend"><li><span class="sw sw-normal" aria-hidden="true"></span>${esc(t('chart.normalBand'))}</li>`
      + `<li><span class="sw sw-outage" aria-hidden="true"></span>${esc(t('chart.outageBand'))}</li></ul>`
      + `<p class="muted small">${esc(t('chart.how'))}</p>`;
    const chips = box.querySelector('.sig-chips');
    const limit = box.querySelector('.chart-limit');
    chips.innerHTML = series.map(s => `<span class="sig-chip"><button type="button" data-s="${esc(s.signal)}" aria-pressed="${selected.includes(s.signal)}">`
      + `<span class="sw" style="background:${SIGNAL_COLORS[s.signal] || '#555'}" aria-hidden="true"></span>${esc(s.name || s.label)}</button>${info(s.hint)}</span>`).join('');

    const canvas = box.querySelector('canvas');
    const from = opts.from, to = opts.to, span = to - from;
    const outages = opts.outages || [];
    const bands = {
      id: 'npBands',
      beforeDatasetsDraw(c) {
        const {ctx, chartArea: a, scales: {x, y}} = c;
        ctx.save();
        const yTop = Math.max(a.top, y.getPixelForValue(110)), yBot = Math.min(a.bottom, y.getPixelForValue(90));
        ctx.fillStyle = 'rgba(110,120,135,0.16)';
        ctx.fillRect(a.left, yTop, a.width, Math.max(0, yBot - yTop));
        ctx.fillStyle = 'rgba(211,47,47,0.14)';
        outages.forEach(o => {
          const x0 = Math.max(a.left, x.getPixelForValue(Date.parse(o.start)));
          const x1 = Math.min(a.right, x.getPixelForValue(Math.max(Date.parse(o.end), Date.parse(o.start) + 600000)));
          if (x1 > x0) ctx.fillRect(x0, a.top, Math.max(2, x1 - x0), a.height);
        });
        ctx.restore();
      }
    };
    const datasets = () => series.filter(s => selected.includes(s.signal)).map(s => ({
      label: s.name || s.label, data: toPoints(s), borderColor: SIGNAL_COLORS[s.signal] || '#555',
      backgroundColor: SIGNAL_COLORS[s.signal] || '#555', borderWidth: 2, pointRadius: 0, pointHoverRadius: 4,
      tension: 0.15, spanGaps: false
    }));
    const chart = new Chart(canvas, {
      type: 'line', data: {datasets: datasets()}, plugins: [bands],
      options: {
        animation: false, maintainAspectRatio: false, parsing: false, normalized: true,
        interaction: {mode: 'nearest', axis: 'x', intersect: false},
        scales: {
          x: {type: 'linear', min: from, max: to, title: {display: true, text: t('chart.xAxis')},
            afterBuildTicks: ax => { ax.ticks = timeTicks(from, to); },
            ticks: {maxRotation: 0, autoSkip: true, callback: v => axisLabel(v, span)}},
          y: {min: 0, suggestedMax: 120, title: {display: true, text: t('chart.yAxis')}, ticks: {callback: v => v + ' %'}}
        },
        plugins: {
          legend: {display: false},
          tooltip: {callbacks: {
            title: it => dateTime(it[0].parsed.x),
            label: c => `${c.dataset.label}: ${t('chart.tooltip', Math.round(c.parsed.y))}`
          }}
        }
      }
    });
    const describe = () => canvas.setAttribute('aria-label', t('chart.aria', opts.title || '',
      series.filter(s => selected.includes(s.signal)).map(s => s.name).join(', ')));
    canvas.setAttribute('role', 'img');
    describe();
    chips.addEventListener('click', e => {
      const b = e.target.closest('button[data-s]');
      if (!b) return;
      const s = b.dataset.s;
      limit.hidden = true;
      if (selected.includes(s)) {
        if (selected.length === 1) return;
        selected = selected.filter(x => x !== s);
      } else {
        selected.push(s);
        if (selected.length > MAX_LINES) {
          selected.shift();
          limit.textContent = t('chart.signals.limit', MAX_LINES);
          limit.hidden = false;
        }
      }
      chips.querySelectorAll('button[data-s]').forEach(x => x.setAttribute('aria-pressed', String(selected.includes(x.dataset.s))));
      chart.data.datasets = datasets();
      chart.update();
      describe();
    });
    return chart;
  }

  // ---------------------------------------------------------------- карта областей
  /**
   * Карта областей із кольорами статусів і датчиками.
   *
   * @param el       контейнер
   * @param opts     {onSelect(key, name), sensors: true}
   * @return {update(mapState), select(key), map}
   */
  async function regionMap(el, opts = {}) {
    const map = L.map(el, {zoomSnap: 0.25, scrollWheelZoom: false}).setView([48.6, 31.3], 5.5);
    const tiles = L.tileLayer('https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png',
      {maxZoom: 10, opacity: 0.45, attribution: '© OpenStreetMap; межі: Natural Earth'});
    let tileNote = false;
    tiles.on('tileerror', () => {
      if (tileNote) return;
      tileNote = true;
      const n = document.createElement('p');
      n.className = 'muted small';
      n.textContent = t('map.tiles.unavailable');
      el.after(n);
    });
    tiles.addTo(map);
    el.setAttribute('role', 'region');
    el.setAttribute('aria-label', t('map.title'));
    const geo = await get('/api/geo/regions');
    let byKey = {};
    let selectedKey = null;
    const style = f => {
      const e = byKey[f.properties.iso];
      const sel = f.properties.iso === selectedKey;
      return {color: sel ? '#0f2a4a' : '#ffffff', weight: sel ? 3 : 1, fillOpacity: 0.85,
        fillColor: COLORS[e ? e.statusKey : 'nodata']};
    };
    const tip = f => {
      const e = byKey[f.properties.iso];
      const name = esc(f.properties.name_uk);
      if (!e) return `<b>${name}</b><br>${chip('nodata')}`;
      return `<b>${name}</b><br>${chip(e.statusKey, e.statusLabel)}`
        + (e.mainCause ? `<br>${esc(e.mainCause)}` : '')
        + (e.latestText ? `<br><span class="muted">${esc(t('common.dataAsOf', e.latestText))}</span>` : '')
        + (opts.onSelect ? `<br><span class="muted">${esc(t('map.tooltip.click'))}</span>` : '');
    };
    const layer = L.geoJSON(geo, {
      style,
      onEachFeature: (f, l) => {
        l.bindTooltip(() => tip(f), {sticky: true, className: 'np-tooltip'});
        if (opts.onSelect) l.on('click', () => opts.onSelect(f.properties.iso, f.properties.name_uk));
        l.on('mouseover', () => l.setStyle({weight: 3, color: '#0f2a4a'}));
        l.on('mouseout', () => l.setStyle(style(f)));
      }
    }).addTo(map);
    map.fitBounds(layer.getBounds(), {padding: [4, 4]});
    const sensors = L.layerGroup().addTo(map);
    return {
      map,
      update(state) {
        byKey = Object.fromEntries((state.entities || []).map(e => [e.key, e]));
        layer.setStyle(style);
        sensors.clearLayers();
        if (opts.sensors === false) return;
        (state.probes || []).filter(p => p.lat !== null).sort((a, b) => (a.online === b.online ? 0 : a.online ? -1 : 1)).forEach(p => {
          L.circleMarker([p.lat, p.lon], {radius: p.online ? 3 : 4.5, weight: 1, color: p.online ? '#ffffff' : '#3a0000',
            fillOpacity: 1, fillColor: p.online ? '#1b6e35' : '#d32f2f'})
            .bindTooltip(`${esc(t('map.tooltip.sensor'))}: ${esc(p.online ? t('event.sensors.online') : t('event.sensors.offline'))}`)
            .addTo(sensors);
        });
      },
      select(key) { selectedKey = key; layer.setStyle(style); }
    };
  }

  // ---------------------------------------------------------------- спільні шматки розмітки
  function outageItem(o) {
    return `<li class="outage-item sev-${esc(o.statusKey)}">`
      + `<div class="oi-head">${chip(o.statusKey, o.statusLabel)}`
      + `<a class="oi-title" href="/outages/${o.id}">${esc(o.entityName)}</a>`
      + (o.ongoing ? `<span class="badge-live">${esc(t('outage.ongoing'))}</span>` : '')
      + `<span class="oi-conf">${confidence(o.confidenceKey, o.confidenceLabel, o.confidenceHint)}</span></div>`
      + `<p class="oi-text">${esc(o.summaryText)}</p>`
      + `<p class="research-only muted small">#${o.id} · ${esc(o.entity)} · ${esc(o.start)} – ${esc(o.end)} UTC · depth=${o.depth} · confidence=${o.confidence} · ${esc(o.detector)}+${esc(o.fusion)}</p>`
      + '</li>';
  }

  return {t, plural, count, esc, time, dateTime, relative, axisLabel, COLORS, statusKeyOf, chip, confidence, legend,
    statusRange, info, loading, empty, fail, get, post, qs, PERIODS, periodBar, periodRange, iso, researchMode, setResearchMode,
    signalChart, regionMap, entityType, outageItem, timeTicks, cfg: CFG};
})();
