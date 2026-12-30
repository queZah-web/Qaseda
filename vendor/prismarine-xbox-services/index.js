'use strict'
// bedrock-protocol needs this package only to join a friend's world through
// Xbox Live, which the bot does not do. The real one is not on npm and would
// make `npm install` depend on git, so this empty one stands in for it.
class XboxClient {
  constructor () {
    throw new Error('Joining Xbox worlds is not supported')
  }
}

module.exports = { XboxClient }
