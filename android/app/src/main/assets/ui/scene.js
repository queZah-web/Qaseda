'use strict'
// Draws the night scene: a beacon on a hill of blocks. Its beam follows the
// bot's status through the CSS in style.css.
;(() => {
  const CENTER = 180
  const TOP = 236 // where the beacon stands
  const HALF = 26 // half the width of one block
  const parts = []
  const shape = (points, fill, extra = '') => parts.push(`<polygon points="${points.map((p) => p.join()).join(' ')}" fill="${fill}" ${extra}/>`)

  // One block seen from the corner; (x, y) is the front corner of its base.
  function block (x, y, half, height, [top, left, right], extra) {
    const q = half / 2
    shape([[x - half, y - q], [x, y], [x, y - height], [x - half, y - q - height]], left, extra)
    shape([[x + half, y - q], [x, y], [x, y - height], [x + half, y - q - height]], right, extra)
    shape([[x, y - height], [x + half, y - q - height], [x, y - 2 * q - height], [x - half, y - q - height]], top, extra)
  }

  parts.push(`<defs>
    <linearGradient id="fade" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#fff" stop-opacity=".25"/><stop offset="1" stop-color="#fff"/></linearGradient>
    <mask id="rise"><rect width="360" height="300" fill="url(#fade)"/></mask>
    <radialGradient id="halo"><stop class="glow" offset="0" stop-opacity=".38"/><stop class="glow" offset="1" stop-opacity="0"/></radialGradient>
    <linearGradient id="dusk" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#0c1422"/><stop offset="1" stop-color="#1b3150"/></linearGradient>
  </defs><rect x="-400" width="1160" height="300" fill="url(#dusk)"/>`)

  // Square stars, placed by a fixed sequence so the sky never changes.
  let seed = 7
  const next = () => (seed = (seed * 16807) % 2147483647) / 2147483647
  for (let i = 0; i < 90; i++) {
    const size = next() > 0.8 ? 2.4 : 1.4
    parts.push(`<rect x="${(next() * 1000 - 320).toFixed(1)}" y="${(next() * 190).toFixed(1)}" width="${size}" height="${size}" fill="#cfe0ff" opacity="${(0.25 + next() * 0.6).toFixed(2)}"/>`)
  }
  parts.push('<g class="moon" fill="#e9eefb"><rect x="52" y="84" width="28" height="28"/><g fill="#c4cfe6"><rect x="58" y="90" width="8" height="8"/><rect x="69" y="99" width="6" height="8"/></g></g>')

  // Far hills in block steps.
  const hills = (base, step, color, heights) => heights.forEach((h, i) =>
    parts.push(`<rect x="${-400 + i * step}" y="${base - h}" width="${step + 0.5}" height="${300 - base + h}" fill="${color}"/>`))
  hills(232, 40, '#172a45', [20, 30, 40, 30, 30, 20, 10, 20, 30, 40, 50, 60, 50, 40, 20, 10, 0, 10, 30, 40, 50, 40, 30, 20, 30, 40, 30, 20, 10])
  hills(262, 30, '#101d32', [20, 20, 10, 10, 20, 30, 30, 20, 20, 10, 20, 30, 30, 40, 30, 20, 10, 10, 10, 10, 10, 20, 30, 30, 40, 40, 30, 20, 20, 10, 20, 30, 30, 20, 10, 10, 20, 20, 10])

  // The nearest ground matches the page, so the scene has no bottom edge.
  hills(286, 24, '#0c1422', [6, 6, 12, 12, 6, 6, 12, 18, 12, 12, 6, 6, 12, 12, 18, 24, 18, 12, 12, 6, 6, 6, 6, 6, 6, 6, 6, 12, 12, 18, 24, 18, 12, 12, 6, 6, 12, 18, 12, 6, 6, 12, 12, 6, 6, 12, 6, 6, 6])

  parts.push(`<circle class="halo" cx="${CENTER}" cy="${TOP - 34}" r="92" fill="url(#halo)"/>`)

  // Gold pyramid, back row first.
  const gold = ['#f7cf62', '#b98a24', '#dba936']
  for (const [dx, dy] of [[0, -HALF], [-HALF, -HALF / 2], [HALF, -HALF / 2], [0, 0]]) {
    block(CENTER + dx, TOP + 38 + dy, HALF, 24, gold)
  }

  parts.push(`<g class="beam" mask="url(#rise)"><rect x="${CENTER - 13}" y="-20" width="26" height="${TOP - 14}" opacity=".3"/><rect x="${CENTER - 6}" y="-20" width="12" height="${TOP - 8}" opacity=".95"/></g>`)

  // The beacon: dark base, glowing core, glass around it.
  block(CENTER, TOP, 20, 6, ['#2b2145', '#17112a', '#211938'])
  parts.push('<g class="core">')
  block(CENTER, TOP - 9, 10, 16, ['currentFill', 'currentFill', 'currentFill'].map(() => 'inherit'))
  parts.push('</g>')
  block(CENTER, TOP - 3, 20, 32, ['#d5f3ff', '#a9d8ef', '#c3e8fa'], 'fill-opacity=".2" stroke="#d5f3ff" stroke-opacity=".75" stroke-width="1.4" stroke-linejoin="round"')

  document.getElementById('sky').innerHTML = parts.join('')
})()
