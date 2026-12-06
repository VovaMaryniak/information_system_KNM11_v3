/* Сторінка «Що зараз»: підсумок, картки, карта областей, активні збої; автооновлення. */
(function () {
  const {t, esc, chip, info} = NP;
  const $ = id => document.getElementById(id);
  let loadedAt = null;
  let mapView = null;

  function card(el, label, hint, value, sub) {
    el.innerHTML = `<div class="kpi-label">${esc(label)} ${info(hint)}</div><div class="kpi-value">${value}</div>`
      + (sub ? `<div class="kpi-sub">${sub}</div>` : '');
  }

  function render(o) {
    $('warnings').innerHTML = (o.loadingText ? `<p class="info-banner">${esc(o.loadingText)}</p>` : '')
      + o.warnings.map(w => `<p class="warn-banner">${esc(w.text)}</p>`).join('');
    const hero = $('hero');
    hero.className = 'hero st-' + o.country.statusKey + '-border';
    $('summary').innerHTML = `<p class="summary">${esc(o.summaryText)}</p>`
      + (o.problemsText ? `<p class="summary-problems">${esc(o.problemsText)}</p>` : '');

    card($('cardCountry'), t('now.card.country'), t('now.card.country.hint', NP.cfg.statusOk),
      chip(o.country.statusKey, o.country.statusLabel, true),
      o.country.indexText ? esc(t('map.tooltip.index', Math.round(o.country.index))) : esc(o.country.statusHint));
    card($('cardActive'), t('now.card.active'), t('now.card.active.hint'),
      o.activeOutages ? `<a href="#active">${o.activeOutages}</a>` : esc(t('now.card.active.none')),
      o.activeOutages ? esc(NP.plural(o.activeOutages, 'outage')) : '');
    const prov = p => `<a href="/providers?entity=${encodeURIComponent(p.key)}">${esc(p.name)}</a>`;
    card($('cardBest'), t('now.card.best'), t('now.card.best.hint'),
      o.bestProvider ? prov(o.bestProvider) : '—', o.bestProvider ? esc(o.bestProvider.availabilityText) : '');
    card($('cardWorst'), t('now.card.worst'), t('now.card.worst.hint'),
      o.worstProvider ? prov(o.worstProvider) : '—',
      o.worstProvider ? esc(`${o.worstProvider.outagesText} · ${o.worstProvider.availabilityText}`) : esc(t('now.card.worst.none')));
    card($('cardUpdated'), t('now.card.updated'), t('now.card.updated.hint'), esc(o.lastUpdateText), esc(o.lastUpdateExact));

    $('active').innerHTML = o.active.length
      ? `<ul class="outage-list">${o.active.slice(0, 8).map(NP.outageItem).join('')}</ul>`
      : `<p class="empty"><span aria-hidden="true">✓</span> ${esc(t('now.active.none'))}</p>`;
    const deg = o.degraded || [];
    if (deg.length) {
      const href = d => d.entityType === 'ASN' ? `/providers?entity=${encodeURIComponent(d.key)}` : `/map?region=${encodeURIComponent(d.key)}`;
      $('active').insertAdjacentHTML('beforeend', `<h3 class="sub-title">${esc(t('now.degraded.title'))} ${info(t('now.degraded.hint'))}</h3>`
        + '<ul class="outage-list">' + deg.slice(0, 8).map(d => `<li class="outage-item sev-${esc(d.statusKey)}">`
          + `<div class="oi-head">${chip(d.statusKey, d.statusLabel)}<a class="oi-title" href="${href(d)}">${esc(d.name)}</a></div>`
          + (d.mainCause ? `<p class="oi-text">${esc(d.mainCause)}.</p>` : '')
          + `<p class="research-only muted small">${esc(d.key)} · index=${d.index.toFixed(1)}</p></li>`).join('') + '</ul>');
    }
  }

  function showUpdated() {
    if (!loadedAt) return;
    const s = (Date.now() - loadedAt) / 1000;
    $('updated').textContent = s < 60 ? t('common.updatedJustNow') : t('common.updatedAgo', t('time.minutesAgo', Math.floor(s / 60)));
  }

  async function load(first) {
    if (first) {
      ['cardCountry', 'cardActive', 'cardBest', 'cardWorst', 'cardUpdated'].forEach(id => NP.loading($(id), 'block', 2));
      NP.loading($('summary'), 'block', 1);
      NP.loading($('active'), 'block', 4);
    }
    try {
      const [overview, state] = await Promise.all([NP.get('/api/overview'), NP.get('/api/map')]);
      render(overview);
      if (mapView) mapView.update(state);
      loadedAt = Date.now();
      showUpdated();
    } catch (e) {
      if (first) NP.fail($('summary'), e, () => load(true));
      else $('warnings').innerHTML = `<p class="warn-banner">${esc(t('common.error', e.message))}</p>`;
    }
  }

  document.addEventListener('DOMContentLoaded', async () => {
    $('legend').innerHTML = NP.legend(true);
    try {
      mapView = await NP.regionMap($('map'), {onSelect: key => { location.href = '/map?region=' + encodeURIComponent(key); }});
    } catch (e) {
      NP.fail($('map'), e);
    }
    await load(true);
    setInterval(() => load(false), (NP.cfg.autoRefreshSeconds || 60) * 1000);
    setInterval(showUpdated, 10000);
  });
})();
