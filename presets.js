/* قواعد جاهزة للتجربة. ring يرسم سوراً مربعاً. */
(function (root) {
  const ring = (x0, y0, x1, y1) => {
    const o = [];
    for (let x = x0; x <= x1; x++) o.push({ t: 'wall', x, y: y0 }, { t: 'wall', x, y: y1 });
    for (let y = y0 + 1; y < y1; y++) o.push({ t: 'wall', x: x0, y }, { t: 'wall', x: x1, y });
    return o;
  };
  const b = (t, ...xy) => xy.map(([x, y]) => ({ t, x, y }));
  const P = {
    village: { name: 'قرية', base: [...b('castle', [10, 10]), ...b('cannon', [7, 7], [15, 15]), ...b('tower', [15, 7]), ...b('store', [6, 13], [11, 16]), ...b('house', [3, 4], [18, 4], [4, 18], [19, 18], [11, 4])] },
    fort: { name: 'حصن', base: [...ring(6, 6, 17, 17), ...b('castle', [10, 10]), ...b('cannon', [7, 7], [15, 15], [11, 19]), ...b('tower', [15, 7], [7, 15]), ...b('mortar', [11, 7]), ...b('airdef', [11, 15]), ...b('store', [2, 10]), ...b('elixir', [19, 10]), ...b('house', [3, 3], [19, 3], [3, 19], [19, 19], [11, 3])] },
    citadel: { name: 'قلعة محصنة', base: [...ring(4, 4, 19, 19), ...ring(8, 8, 15, 15), ...b('castle', [10, 10]), ...b('cannon', [5, 5], [17, 5], [5, 17], [17, 17]), ...b('tower', [11, 5], [11, 17], [5, 11]), ...b('mortar', [17, 10]), ...b('airdef', [8, 5], [14, 17]), ...b('store', [5, 13]), ...b('elixir', [16, 13]), ...b('dark', [8, 17]), ...b('house', [2, 2], [20, 2], [2, 20], [20, 20])] }
  };
  if (typeof module !== 'undefined' && module.exports) module.exports = P; else root.Presets = P;
})(typeof self !== 'undefined' ? self : this);
