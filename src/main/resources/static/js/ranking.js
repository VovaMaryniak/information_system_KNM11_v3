/* Рейтинг провайдерів або областей за часом без збоїв; рядок відкриває графік і збої. */
(function () {
  const {t, esc, chip, info, qs} = NP;
  const $ = id => document.getElementById(id);
  const type = document.body.dataset.type; // providers | regions
  const PERIODS = ['week', 'month', 'quarter'];
  const st = {
    period: PERIODS.includes(qs.get('period')) ? qs.get('period') : 'week',
    entity: qs.get('entity', '')
  };
  let rows = [];
  let current = {};
  let chart = null;

  const save = () => qs.set({period: st.period, entity: st.entity}, {period: 'week', entity: ''});
  const bySeverity = (a, b) => (b.severity - a.severity) || (b.depth - a.depth);

  function renderTable() {
    if (!rows.length) { NP.empty($('table'), t('common.noData')); return; }
    const th = (k, hint) => `<th scope="col">${esc(t('ranking.col.' + k))}${hint ? ' ' + info(t('ranking.col.' + k + '.hint')) : ''}</th>`;
    $('table').innerHTML = '<div class="tbl-wrap"><table class="tbl tbl-rank"><thead><tr>'
      + th('place') + th('name') + th('now', true) + th('availability', true) + th('outages', true) + th('downtime', true) + th('longest')
      + '<th scope="col" class="research-only">ASN / ISO</th></tr></thead><tbody>'
      + rows.map((r, i) => {
        const maxDown = Math.max(1, ...rows.map(x => x.downtimeMinutes));
        const now = current[r.entityKey];
        const sel = r.entityKey === st.entity;
        return `<tr data-key="${esc(r.entityKey)}"${sel ? ' class="selected" aria-selected="true"' : ''}>`
          + `<td class="num">${i + 1}</td>`
          + `<td><button type="button" class="link-btn" data-key="${esc(r.entityKey)}">${esc(r.name)}</button></td>`
          + `<td>${now ? chip(now.statusKey, now.statusLabel) : chip('nodata')}</td>`
          + `<td>${esc(r.availabilityText.replace(/ часу без збоїв$/, ''))}</td>`
          + `<td class="num">${r.outages}</td><td><div class="bar-cell"><span class="bar" style="--w:${(100 * r.downtimeMinutes / maxDown).toFixed(1)}" aria-hidden="true"></span>`
          + `<span>${esc(r.downtimeText)}</span></div></td><td>${esc(r.outages ? r.meanDurationText : '—')}</td>`
          + `<td class="research-only mono small">${esc(r.entityKey)} · mean depth ${r.meanDepth.toFixed(2)}</td></tr>`;
      }).join('') + '</tbody></table></div>';
  }

  async function showDetail(key) {
    st.entity = key;
    save();
    renderTable();
    const r = rows.find(x => x.entityKey === key);
    if (!r) { $('detail').hidden = true; return; }
    const range = NP.periodRange(st.period);
    $('detail').hidden = false;
    $('detailTitle').textContent = t('chart.question', r.nameLocative || r.name, t('period.q.' + st.period));
    const now = current[key];
    $('detailStatus').innerHTML = now ? `<p class="region-status"><span class="muted">${esc(t('map.region.status'))}:</span> ${chip(now.statusKey, now.statusLabel)}`
      + (now.mainCause ? ` <span>${esc(now.mainCause)}</span>` : '') + '</p>' : '';
    NP.loading($('chart'), 'chart');
    NP.loading($('detailOutages'), 'block', 3);
    $('detail').scrollIntoView({behavior: 'smooth', block: 'start'});
    try {
      const p = new URLSearchParams({entity: key, from: NP.iso(range.from), to: NP.iso(range.to)});
      const [series, outages] = await Promise.all([NP.get('/api/signals?' + p),
        NP.get('/api/outages?' + p + '&minConfidence=' + NP.cfg.publicMinConfidence)]);
      if (chart) { chart.destroy(); chart = null; }
      chart = NP.signalChart($('chart'), {series, outages, from: range.from, to: range.to, entity: key, title: $('detailTitle').textContent});
      $('detailOutages').innerHTML = outages.length ? outages.sort(bySeverity).slice(0, 15).map(NP.outageItem).join('')
        : `<li class="empty">${esc(t('common.noOutages'))}</li>`;
    } catch (e) {
      NP.fail($('chart'), e, () => showDetail(key));
      $('detailOutages').innerHTML = '';
    }
  }

  async function load() {
    save();
    NP.loading($('table'), 'block', 8);
    const range = NP.periodRange(st.period);
    try {
      const p = new URLSearchParams({from: NP.iso(range.from), to: NP.iso(range.to), minConfidence: NP.cfg.publicMinConfidence});
      const [stats, map] = await Promise.all([NP.get('/api/analytics/' + type + '?' + p), NP.get('/api/map')]);
      current = Object.fromEntries(map.entities.map(e => [e.key, e]));
      rows = stats.slice().sort((a, b) => (b.availabilityPct - a.availabilityPct) || (a.outages - b.outages)
        || a.name.localeCompare(b.name, 'uk'));
      renderTable();
      if (st.entity) showDetail(st.entity);
    } catch (e) {
      NP.fail($('table'), e, load);
    }
  }

  document.addEventListener('DOMContentLoaded', () => {
    NP.periodBar($('period'), st.period, PERIODS, v => { st.period = v; load(); });
    $('table').addEventListener('click', e => {
      const b = e.target.closest('[data-key]');
      if (b) showDetail(b.dataset.key);
    });
    $('btnClose').addEventListener('click', () => {
      st.entity = ''; save(); $('detail').hidden = true; renderTable();
    });
    load();
  });
})();
