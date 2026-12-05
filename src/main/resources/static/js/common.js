/* Спільні утиліти UA-NetPulse */
const NP = {
  tz: 'Europe/Kyiv',
  fmt(ts) {
    if (!ts) return '—';
    return new Intl.DateTimeFormat('uk-UA', {timeZone: NP.tz, year: 'numeric', month: '2-digit', day: '2-digit',
      hour: '2-digit', minute: '2-digit'}).format(new Date(ts));
  },
  fmtShort(ms) {
    return new Intl.DateTimeFormat('uk-UA', {timeZone: NP.tz, month: '2-digit', day: '2-digit', hour: '2-digit',
      minute: '2-digit'}).format(new Date(ms));
  },
  async get(url) {
    const r = await fetch(url);
    if (!r.ok) {
      let msg = r.status + ' ' + r.statusText;
      try { const j = await r.json(); msg = j.detail || msg; } catch (e) { /* not json */ }
      throw new Error(msg);
    }
    return r.json();
  },
  healthColor(h) {
    if (h === null || h === undefined) return '#bbbbbb';
    if (h >= 90) return '#1a9850';
    if (h >= 75) return '#91cf60';
    if (h >= 50) return '#fee08b';
    if (h >= 25) return '#fc8d59';
    return '#d73027';
  },
  confColor(c, alpha = 0.85) {
    // 0 -> сірий/жовтий, 1 -> насичений червоний
    const r = Math.round(240 - 40 * c), g = Math.round(200 - 170 * c), b = Math.round(80 - 50 * c);
    return `rgba(${r},${g},${b},${alpha})`;
  },
  signalColors: {
    'ioda.bgp': '#6a3d9a', 'ioda.active': '#cab2d6', 'ioda.telescope': '#9e9ac8', 'ioda.gtr': '#fb9a99',
    'atlas.online': '#1f78b4', 'atlas.rtt': '#a6cee3', 'atlas.loss': '#17becf',
    'ripe.visibility': '#33a02c', 'ripe.prefixes': '#b2df8a', 'ripe.updates': '#999999'
  },
  esc(s) { return String(s ?? '').replace(/[&<>"']/g, c => ({'&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;'}[c])); },
  badge(src) { return `<span class="badge b-${src}">${src}</span>`; },
  timeAxis(min, max) {
    return {type: 'linear', min, max, ticks: {maxRotation: 0, autoSkip: true, maxTicksLimit: 8, callback: v => NP.fmtShort(v)}};
  },
  seriesDatasets(series, useNormalized) {
    return series.filter(s => s.points.length).map(s => ({
      label: s.label,
      data: s.points.map(p => ({x: Date.parse(p.ts), y: useNormalized ? p.normalized : p.value})).filter(p => p.y !== null),
      borderColor: NP.signalColors[s.signal] || '#555',
      backgroundColor: NP.signalColors[s.signal] || '#555',
      borderWidth: 1.4, pointRadius: 0, tension: 0.1, spanGaps: false,
      hidden: s.signal === 'ripe.updates'
    }));
  }
};
