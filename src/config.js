'use strict'
const DEFAULT_PORTS = { java: 25565, bedrock: 19132 }
const DEFAULTS = {
  edition: 'java',
  host: 'localhost',
  port: 25565,
  username: 'QasedaBot',
  auth: 'offline',
  version: false,
  loginPassword: '',
  antiAfkSeconds: 30
}

// Returns the name of the first bad field and what is wrong with it, or null.
function findProblem (config) {
  if (!DEFAULT_PORTS[config.edition]) return ['edition', 'must be "java" or "bedrock"']
  if (typeof config.host !== 'string' || !/^[^\s/]+$/.test(config.host)) return ['host', 'is required, without spaces']
  if (!Number.isInteger(config.port) || config.port < 1 || config.port > 65535) {
    return ['port', 'must be a number from 1 to 65535']
  }
  if (!['offline', 'microsoft'].includes(config.auth)) return ['auth', 'must be "offline" or "microsoft"']
  if (config.auth === 'offline' && !/^\w{3,16}$/.test(config.username)) {
    return ['username', 'must be 3-16 English letters, digits or _']
  }
  if (!(config.antiAfkSeconds >= 5)) return ['antiAfkSeconds', 'must be 5 or more']
  return null
}

module.exports = { DEFAULTS, DEFAULT_PORTS, findProblem }
