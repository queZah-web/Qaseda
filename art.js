/* رسم المباني والجنود. كل الإحداثيات بوحدة المربع. */
(function (root) {
  'use strict';
  const C = { ink: '#2b2118', stone: '#a9adb0', stoneD: '#777d83', stoneL: '#d3d6d8', wood: '#a8662f', woodD: '#74421b', roof: '#d2452d', roofD: '#982a18', iron: '#3c444d', ironL: '#6b7783', gold: '#ffc93c', skin: '#e9b184' };
  const box = (c, f, x, y, w, h) => { c.fillStyle = f; c.fillRect(x, y, w, h); };
  const dot = (c, f, x, y, r, ry) => { c.fillStyle = f; c.beginPath(); c.ellipse(x, y, r, ry || r, 0, 0, 7); c.fill(); };
  const poly = (c, f, ...p) => { c.fillStyle = f; c.beginPath(); p.forEach(q => c.lineTo(q[0], q[1])); c.fill(); };
  const line = (c, f, w, ...p) => { c.strokeStyle = f; c.lineWidth = w; c.lineCap = 'round'; c.beginPath(); p.forEach(q => c.lineTo(q[0], q[1])); c.stroke(); };
  const drum = (c, x, y, r, h, top, side) => { dot(c, side, x, y, r, r * .5); box(c, side, x - r, y - h, 2 * r, h); box(c, '#0002', x, y - h, r, h); dot(c, top, x, y - h, r, r * .5); };

  const B = {
    castle(c) {
      box(c, C.stoneD, .5, 1.3, 3, 2.2); box(c, C.stone, .5, 1.3, 1.6, 2.2);
      poly(c, C.roof, [.9, 1.4], [2, .1], [2, 1.4]); poly(c, C.roofD, [2, .1], [3.1, 1.4], [2, 1.4]);
      for (const x of [.55, 3.45]) { drum(c, x, 3.4, .5, 2, C.stoneL, C.stone); poly(c, C.roof, [x - .6, 1.4], [x, .3], [x, 1.55]); poly(c, C.roofD, [x, .3], [x + .6, 1.4], [x, 1.55]); }
      box(c, C.woodD, 1.55, 2.6, .9, .9); dot(c, C.woodD, 2, 2.6, .45); box(c, C.gold, 1.2, 1.8, .25, .4); box(c, C.gold, 2.55, 1.8, .25, .4);
      line(c, C.ink, .07, [2, .2], [2, -.55]); poly(c, C.gold, [2, -.55], [2.7, -.35], [2, -.15]);
    },
    cannon(c, a) {
      dot(c, C.woodD, 1, 1.35, .85, .5); dot(c, C.wood, 1, 1.2, .85, .5);
      const x = Math.cos(a), y = Math.sin(a) * .7;
      line(c, C.iron, .55, [1 - x * .2, .95 - y * .2], [1 + x * .65, .85 + y * .65]); line(c, C.ironL, .14, [1 - x * .2, .82 - y * .2], [1 + x * .6, .72 + y * .6]); dot(c, C.ink, 1 + x * .75, .85 + y * .75, .19);
    },
    tower(c) {
      line(c, C.woodD, .2, [.4, 1.75], [.6, .4]); line(c, C.woodD, .2, [1.6, 1.75], [1.4, .4]); line(c, C.wood, .13, [.45, 1.5], [1.45, .6]); line(c, C.wood, .13, [1.55, 1.5], [.55, .6]);
      box(c, C.wood, .25, .1, 1.5, .45); box(c, C.woodD, .25, .42, 1.5, .13); dot(c, '#d6538f', 1, -.05, .25); dot(c, C.skin, 1, -.3, .19); line(c, C.woodD, .07, [1.35, -.45], [1.5, -.1], [1.35, .15]);
    },
    mortar(c) { dot(c, C.stoneD, 1, 1.3, .9, .55); dot(c, C.stone, 1, 1.15, .9, .55); drum(c, 1, 1.15, .5, .5, C.ironL, C.iron); dot(c, C.ink, 1, .65, .33, .17); },
    airdef(c) {
      dot(c, C.stoneD, 1, 1.4, .85, .5); dot(c, C.stoneL, 1, 1.25, .85, .5);
      for (const x of [.6, 1, 1.4]) { line(c, '#e8eef2', .24, [x, 1.2], [x + .1, .25]); poly(c, C.roof, [x - .05, .3], [x + .13, -.2], [x + .26, .3]); }
    },
    store(c) {
      box(c, C.woodD, .35, 1.1, 2.3, 1.6); box(c, C.wood, .35, 1.1, 1.3, 1.6); dot(c, C.woodD, 1.5, 1.1, 1.15, .55); dot(c, '#d99a1c', 1.5, 1.05, .95, .42);
      for (const [x, y] of [[1, 1], [1.5, .8], [2, 1], [1.5, 1.1]]) dot(c, C.gold, x, y, .33, .24);
      box(c, C.iron, .35, 1.9, 2.3, .17);
    },
    elixir(c) {
      box(c, C.woodD, .5, 2.3, 2, .4); drum(c, 1.5, 2.4, 1, 1.5, '#f3a6ee', '#c23bc4'); box(c, '#e768e2', .7, 1.1, .5, 1.2); dot(c, '#ffd9fb', 1.2, .85, .4, .15); box(c, C.iron, .5, 1.6, 2, .16);
    },
    dark(c) { dot(c, C.stoneD, 1, 1.5, .9, .4); drum(c, 1, 1.45, .7, .9, '#4b3a66', '#1d1430'); box(c, '#33254f', .45, .7, .3, .7); dot(c, '#7d63ad', .8, .5, .3, .1); },
    house(c) {
      box(c, '#e6cf9f', .3, .9, 1.4, .85); box(c, '#c4a770', 1, .9, .7, .85); poly(c, C.roof, [.1, 1], [1, .05], [1, 1]); poly(c, C.roofD, [1, .05], [1.9, 1], [1, 1]); box(c, C.woodD, .5, 1.2, .35, .55);
    },
    wall(c) { box(c, C.stoneD, .06, .35, .88, .6); box(c, C.stoneL, .06, .02, .88, .42); box(c, C.stone, .5, .06, .4, .34); }
  };

  const man = (c, col, dark, s, t) => {
    const k = Math.sin(t * 12) * .12;
    line(c, C.ink, .13 * s, [-.12 * s, -.2 * s], [(-.13 + k) * s, 0]); line(c, C.ink, .13 * s, [.12 * s, -.2 * s], [(.13 - k) * s, 0]);
    dot(c, dark, .04 * s, -.4 * s, .28 * s, .3 * s); dot(c, col, -.03 * s, -.42 * s, .25 * s, .28 * s); dot(c, C.skin, .03 * s, -.82 * s, .23 * s);
  };
  const T = {
    warrior(c, t) { man(c, '#f0b429', '#b67d12', 1, t); dot(c, '#f4d35e', 0, -.95, .24, .15); line(c, '#eef3f6', .09, [.3, -.4], [.58, -.95]); },
    archer(c, t) { man(c, '#3ba55d', '#23703c', .95, t); dot(c, '#d6538f', -.05, -.9, .25, .2); line(c, C.woodD, .07, [.3, -.85], [.5, -.45], [.3, -.05]); },
    giant(c, t) { man(c, '#c9753b', '#8d4a1e', 1.75, t); dot(c, C.skin, .55, -.6, .2); dot(c, C.skin, -.5, -.6, .2); dot(c, '#6b3a17', .05, -1.62, .36, .18); },
    bomber(c, t) { man(c, '#8b95a1', '#5c6570', .9, t); dot(c, C.ink, .33, -.75, .23); dot(c, '#ff8a1f', .43, -1, .09); },
    goblin(c, t) { man(c, '#5a7d2a', '#3b551a', .9, t); dot(c, '#7fc241', .03, -.75, .23); poly(c, '#7fc241', [-.15, -.85], [-.5, -1], [-.15, -.65]); poly(c, '#7fc241', [.2, -.85], [.5, -1], [.2, -.65]); dot(c, C.wood, -.35, -.35, .22); },
    wizard(c, t) { man(c, '#2f64c8', '#1d3f86', 1, t); poly(c, '#2447a0', [-.32, -.95], [0, -1.6], [.35, -.95]); dot(c, '#ff8a1f', .42, -.6, .16); dot(c, '#ffe066', .42, -.6, .08); },
    balloon(c, t) {
      const y = -1.6 + Math.sin(t * 2) * .08; line(c, C.woodD, .05, [-.4, y + .4], [-.2, y + 1.05]); line(c, C.woodD, .05, [.4, y + .4], [.2, y + 1.05]);
      dot(c, '#b3261e', 0, y, .75, .8); dot(c, '#ef5340', -.12, y - .05, .58, .74); dot(c, '#ffd9c9', -.3, y - .3, .13, .2); box(c, C.wood, -.28, y + 1, .56, .35);
    },
    dragon(c, t) {
      const w = Math.sin(t * 7) * .5, y = -1.5;
      poly(c, '#57309c', [-.2, y], [-1.7, y - .7 - w], [-1.1, y + .4]); poly(c, '#7043bd', [.2, y], [1.3, y - .9 - w], [.9, y + .35]);
      line(c, '#7a4fd0', .3, [-.5, y + .1], [-1.1, y + .45], [-1.6, y + .3]); dot(c, '#7a4fd0', 0, y, .72, .46); dot(c, '#ffd36b', .1, y + .2, .45, .2);
      line(c, '#7a4fd0', .36, [.5, y - .1], [.95, y - .45]); dot(c, '#8f66e0', 1.1, y - .5, .36, .27); dot(c, '#fff', 1.15, y - .58, .08);
    }
  };

  function ground(c, G) {
    for (let y = 0; y < G; y++) for (let x = 0; x < G; x++) box(c, (x + y) % 2 ? '#86c04a' : '#7fb944', x, y, 1.02, 1.02);
    c.strokeStyle = '#ffffff66'; c.lineWidth = .1; c.setLineDash([.6, .5]); c.strokeRect(2, 2, G - 4, G - 4); c.setLineDash([]);
  }
  root.Art = { box, dot, line, B, T, ground };
})(self);
