'use strict'

// Turns a Minecraft chat component (string, JSON or NBT) into plain text.
function plainText (reason) {
  if (typeof reason === 'string') {
    if (/^\s*[{["]/.test(reason)) {
      try { return plainText(JSON.parse(reason)) } catch { /* not JSON */ }
    }
    return reason.replace(/§./g, '').trim()
  }
  return flatten(unwrapNbt(reason)).replace(/§./g, '').trim() || 'unknown'
}

function flatten (part) {
  if (part == null) return ''
  if (typeof part !== 'object') return String(part)
  if (Array.isArray(part)) return part.map(flatten).join('')
  return flatten(part.text ?? part[''] ?? part.translate) + flatten(part.extra)
}

function unwrapNbt (tag) {
  if (!tag || typeof tag !== 'object' || typeof tag.type !== 'string' || !('value' in tag)) return tag
  if (tag.type === 'compound') {
    return Object.fromEntries(Object.entries(tag.value).map(([key, value]) => [key, unwrapNbt(value)]))
  }
  if (tag.type === 'list') return tag.value.value.map((value) => unwrapNbt({ type: tag.value.type, value }))
  return tag.value
}

module.exports = { plainText }
