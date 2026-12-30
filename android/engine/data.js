'use strict'
// Reads entries of data.pack, written by build.mjs.
const fs = require('fs')
const path = require('path')
const zlib = require('zlib')

const file = fs.openSync(path.join(__dirname, 'data.pack'), 'r')
const read = (position, length) => {
  const buffer = Buffer.alloc(length)
  fs.readSync(file, buffer, 0, length, position)
  return buffer
}
const headerLength = read(0, 4).readUInt32LE()
const index = JSON.parse(read(4, headerLength))
const cache = new Map()

module.exports = (name) => {
  if (!cache.has(name)) {
    const [offset, length] = index[name]
    cache.set(name, JSON.parse(zlib.inflateRawSync(read(4 + headerLength + offset, length))))
  }
  return cache.get(name)
}
