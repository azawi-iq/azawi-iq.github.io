/* ============================================================================
 * AZAWI · link between the screens (laptop / zebra) and the warehouse map.
 *
 * map.html is Rasool's 3D map «خريطة مخزن الرئيسي 3D» with its demo products
 * replaced by the real items (see the «AZAWI» marks in map.html; rebuilt by
 * scripts/build_map.py). This file loads BEFORE the map's own script:
 *   1. window.AZAWI — the real items, read from the screen that opened the map
 *      (same site), and AZAWI.levels(LV) which sizes every rack to the levels the
 *      system's locations use (racks are not equal).
 *   2. After the map has drawn: answers the screen's messages (go to an item's
 *      rack and level, or the whole warehouse) and Esc → close.
 * Messages: see src/shared/map.js in the screens.
 * ========================================================================== */
(function () {
  'use strict';
  const inScreen = window.parent !== window;
  const PART = /^([A-Z]+\d+)-(.+)$/;           // R3-A3+A4 → room R3, parts A3, A4
  const SLOT = /^([A-Z])(\d+)$/;               // A3 → rack A, level 3
  const LOC = /^([A-Z]+\d+)-([A-Z])(\d+)$/;    // R3-B2 → room R3, rack R3-B, level 2

  /* ---- 1. real items, before the map draws ---- */
  let raw = [];
  try { if (inScreen && window.parent.WarehouseMap) raw = window.parent.WarehouseMap.mapItems(); } catch (e) { /* opened on its own */ }

  const items = [];                              // one entry per place an item sits
  raw.forEach(i => {
    const m = PART.exec(i.loc || '');
    if (!m) return;                              // e.g. «R3» alone: the room only (pin on the room when asked)
    m[2].split(/[+-]/).forEach(part => {         // «H3+G1»; a typo like «R4-H3-G1» reads the same
      const q = SLOT.exec(part);
      if (q) items.push(Object.assign({}, i, { rack: `${m[1]}-${q[1]}`, lv: +q[2] }));
      else if (part === 'ZONE') items.push(Object.assign({}, i, { rack: `${m[1]}-ZONE`, lv: 0, zone: true }));
    });
  });

  /** Racks get as many levels as the system uses on them; racks without items keep the drawing's number. */
  function levels(LV) {
    const top = {};
    items.forEach(p => { if (!p.zone) top[p.rack] = Math.max(top[p.rack] || 0, p.lv); });
    Object.keys(top).forEach(id => {
      const [room, letter] = id.split('-'), i = letter.charCodeAt(0) - 65;
      if (LV[room] && i < LV[room].length) LV[room][i] = top[id];
    });
  }

  window.AZAWI = { items, levels };

  /* ---- 2. after the map has drawn ---- */
  if (!inScreen) return;
  const tell = type => window.parent.postMessage({ type }, location.origin);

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

    if (RK[d.loc]) { pick(RK[d.loc].z, d.loc); return; }   // a whole zone, e.g. R5-ZONE
    const m = LOC.exec(d.loc || '');
    if (!m) { try { pick(String(d.loc || '').split('-')[0] || null); } catch (e) { wholeWarehouse(); } return; }
    const room = m[1], rack = `${room}-${m[2]}`, k = RK[rack];
    if (!k) { try { pick(room); } catch (e) { wholeWarehouse(); } return; }

    // fresh numbers for this rack (the screen has the latest counts)
    for (let i = 0; i < k.levels; i++) {
      const x = (d.levels || [])[i];
      k.slots[i] = x ? slot(x.sku, x.name, x.qty, rack, i + 1) : null;
    }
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

  document.addEventListener('DOMContentLoaded', () => {
    // Zebra (map.html?compact=1): no top bar / search — the 📍 already says which item.
    if (new URLSearchParams(location.search).get('compact') === '1') {
      const css = document.createElement('style');
      css.textContent = 'header{display:none!important}';
      document.head.appendChild(css);
      try { size(); } catch (e) { /* laid out on first show */ }
    }
    tell('azawi-map-ready');
  });
})();
