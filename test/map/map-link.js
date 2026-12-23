/* ============================================================================
 * AZAWI · link between the screens (laptop / zebra) and the warehouse map.
 *
 * map.html is Rasool's 3D map «خريطة مخزن الرئيسي 3D» as it is, plus one line
 * at the very end:   <script src="map-link.js"></script>
 * When the map is replaced with a newer export, add that line again — nothing else.
 *
 * Uses the map's own globals: S, RK, go, pick, size, ren.
 * Messages: see src/shared/map.js in the screens.
 * ========================================================================== */
(function () {
  'use strict';
  if (window.parent === window) return;          // opened on its own: plain map
  const LOC = /^([A-Z]+\d+)-([A-Z])(\d+)$/;      // R3-B2 → room R3, rack R3-B, level 2
  const tell = type => window.parent.postMessage({ type }, location.origin);

  // Zebra (map.html?compact=1): no top bar / search — the 📍 already says which item.
  if (new URLSearchParams(location.search).get('compact') === '1') {
    const css = document.createElement('style');
    css.textContent = 'header{display:none!important}';
    document.head.appendChild(css);
    try { size(); } catch (e) { /* laid out on first show */ }
  }

  function slot(sku, name, qty, rack, lv) { return { sku, name, bc: '', qty, rack, lv, ic: 'box', mv: 0 }; }

  function wholeWarehouse() {
    const home = document.querySelector('.view.on [data-c="home"]');
    if (home) home.click(); else pick(null);
  }

  function show(d) {
    if (S.v !== 1) go(1);
    try { size(); } catch (e) { /* screen not laid out yet */ }
    const label = document.querySelector('.demo');
    if (d.all) { if (label) label.textContent = 'المخزن كله'; return wholeWarehouse(); }
    if (label) label.textContent = d.sku;

    if (RK[d.loc]) { pick(RK[d.loc].z, d.loc); return; }   // a whole zone / bin, e.g. R5-ZONE, WC-ZONE
    const m = LOC.exec(d.loc || '');
    if (!m) { try { pick(String(d.loc || '').split('-')[0] || null); } catch (e) { wholeWarehouse(); } return; }
    const room = m[1], rack = `${room}-${m[2]}`, k = RK[rack];
    if (!k) { try { pick(room); } catch (e) { wholeWarehouse(); } return; }

    for (let i = 0; i < k.levels; i++) {
      const x = (d.levels || [])[i];
      k.slots[i] = x ? slot(x.sku, x.name, x.qty, rack, i + 1) : null;
    }
    // A level higher than the rack has on the map goes on the top level.
    const lv = Math.min(Math.max(+m[3], 1), k.levels);
    k.slots[lv - 1] = slot(d.sku, d.name, d.qty, rack, lv);
    pick(room, rack, lv);
  }

  window.addEventListener('message', e => {
    if (e.source !== window.parent || e.origin !== location.origin || !e.data || e.data.type !== 'azawi-map') return;
    show(e.data);
  });

  window.addEventListener('keydown', e => {
    if (e.key !== 'Escape') return;
    e.preventDefault();
    e.stopImmediatePropagation();
    tell('azawi-map-close');
  }, true);

  tell('azawi-map-ready');
})();
