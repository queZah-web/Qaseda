// Bundles the bot into two files for the Android app:
//   bot.js     all code
//   data.pack  the game data it reads, each entry compressed separately so
//              only the version in use is ever loaded into memory
import { build } from 'esbuild'
import fs from 'node:fs'
import path from 'node:path'
import zlib from 'node:zlib'
import { createRequire } from 'node:module'
import { fileURLToPath } from 'node:url'

const here = path.dirname(fileURLToPath(import.meta.url))
const root = path.resolve(here, '../..')
const out = path.resolve(process.argv[2] || path.join(here, '../app/src/main/assets/engine'))
const require = createRequire(path.join(root, 'package.json'))
const dataRoot = path.dirname(require.resolve('minecraft-data'))

// Never needed by a bot that only stands in place.
const SKIP = { pc: /\/(recipes|loginPacket|mapIcons|tints|commands|sounds|blockLoot|entityLoot|instruments)\.json$/, bedrock: /\/(?!protocol|version|steve)\w+\.json$/ }

const chunks = []
const index = {}
const seen = new Map()
let offset = 0
function pack (file) {
  if (index[file]) return
  const raw = fs.readFileSync(path.join(dataRoot, file))
  const text = JSON.stringify(JSON.parse(raw))
  if (!seen.has(text)) {
    const data = zlib.deflateRawSync(text, { level: 9 })
    seen.set(text, [offset, data.length])
    chunks.push(data)
    offset += data.length
  }
  index[file] = seen.get(text)
}

const packData = {
  name: 'pack-minecraft-data',
  setup (b) {
    b.onLoad({ filter: /minecraft-data[\\/]data\.js$/ }, (args) => {
      const code = fs.readFileSync(args.path, 'utf8').replace(/require\("\.\/(minecraft-data\/data\/(pc|bedrock)\/[^"]+\.json)"\)/g, (_, file, type) => {
        if (SKIP[type].test(file)) return 'undefined'
        pack(file)
        return `__data(${JSON.stringify(file)})`
      })
      return { contents: `const __data = require(${JSON.stringify(path.join(here, 'data.js'))})\n${code}`, resolveDir: path.dirname(args.path) }
    })
    // Precompiled protocols are not shipped on npm; always compile at runtime.
    b.onLoad({ filter: /bedrock-protocol[\\/]src[\\/]transforms[\\/]serializer\.js$/ }, (args) => ({
      contents: fs.readFileSync(args.path, 'utf8').replace(/^ {2}try \{ require\(`.*$/m, '')
    }))
  }
}

fs.mkdirSync(out, { recursive: true })
const result = await build({
  entryPoints: [path.join(here, 'main.js')],
  outfile: path.join(out, 'bot.js'),
  bundle: true,
  platform: 'node',
  target: 'node18',
  minifySyntax: true,
  minifyWhitespace: true,
  legalComments: 'none',
  absWorkingDir: root,
  plugins: [packData],
  alias: {
    'raknet-native': path.join(root, 'src/raknet.js'),
    'raknet-node': path.join(root, 'src/raknet.js'),
    'jsp-raknet': path.join(root, 'src/raknet.js')
  },
  logLevel: 'warning',
  logOverride: { 'require-resolve-not-external': 'silent' }
})
if (result.errors.length) process.exit(1)

const header = Buffer.from(JSON.stringify(index))
const size = Buffer.alloc(4)
size.writeUInt32LE(header.length)
fs.writeFileSync(path.join(out, 'data.pack'), Buffer.concat([size, header, ...chunks]))
for (const f of ['bot.js', 'data.pack']) console.log(f, (fs.statSync(path.join(out, f)).size / 1e6).toFixed(1), 'MB')
