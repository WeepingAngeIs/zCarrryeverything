'use strict'

// Optional protocol support for the hosted, non-rendering TCP clients. This
// implements NeoForge's common channel handshake; it does not claim to be a
// NeoForge client, modify a server connection, or change any protection policy.
//
// Primary sources reviewed:
// NeoForge 21.1.268 sources.jar (NetworkRegistry, ConfigurationInitialization,
// CommonVersionPayload, CommonRegisterPayload, DinnerboneProtocolUtils):
// https://maven.neoforged.net/releases/net/neoforged/neoforge/21.1.268/neoforge-21.1.268-sources.jar
// Architectury 13.0.11 NetworkAggregator.BufCustomPacketPayload wraps each FTB
// packet in ByteBufCodecs.BYTE_ARRAY (VarInt byte length, then the packet bytes):
// https://maven.architectury.dev/dev/architectury/architectury-neoforge/13.0.11/architectury-neoforge-13.0.11-sources.jar
// Source archive SHA-256: 7ba695d67d8464139b4e15dad353cede171d62beb85a2d970eb73e53093d835a
// FTB Chunks packet codecs at 1d40219adef434233f976bc9f71f53d549aad9eb:
// https://github.com/FTBTeam/FTB-Chunks/tree/1d40219adef434233f976bc9f71f53d549aad9eb/common/src/main/java/dev/ftb/mods/ftbchunks/net
// ChunkSyncInfo uses fixed-width ints, not VarInts:
// https://github.com/FTBTeam/FTB-Chunks/blob/1d40219adef434233f976bc9f71f53d549aad9eb/common/src/main/java/dev/ftb/mods/ftbchunks/data/ChunkSyncInfo.java
// ResolvableProfile matches the harness library's vanilla profile-component
// schema: minecraft-data/data/pc/1.21.1/proto.yml, blob
// 3e4f8111a5d7aa9f5413eac2523e51d4aa354812.

const FTB_CHANNELS = Object.freeze([
  'ftbchunks:send_general_data_packet',
  'ftbchunks:login_data_packet',
  'ftbchunks:player_visibility_packet',
  'ftbchunks:send_chunk_packet',
  'ftbchunks:send_many_chunks_packet',
  'ftbchunks:send_player_position_packet',
  'ftbchunks:player_death_packet'
])
const SUPPORTED = new Set(FTB_CHANNELS)
const RESOURCE_ID = /^[a-z0-9_.-]+:[a-z0-9/._-]+$/
const MAX_COLLECTION = 65536

class Reader {
  constructor (data) {
    if (!Buffer.isBuffer(data)) throw new Error('Custom payload must contain a Buffer')
    this.data = data
    this.offset = 0
  }

  need (size) {
    if (size < 0 || this.offset + size > this.data.length) throw new Error('Truncated custom payload')
  }

  byte () { this.need(1); return this.data[this.offset++] }
  bool () {
    const value = this.byte()
    if (value !== 0 && value !== 1) throw new Error('Invalid boolean in custom payload')
    return value === 1
  }

  varInt () {
    let value = 0
    for (let i = 0; i < 5; i++) {
      const byte = this.byte()
      if (i === 4 && (byte & 0xf0) !== 0) throw new Error('VarInt exceeds 32 bits')
      value |= (byte & 0x7f) << (7 * i)
      if ((byte & 0x80) === 0) return value | 0
    }
    throw new Error('VarInt exceeds five bytes')
  }

  count (maximum = MAX_COLLECTION) {
    const count = this.varInt()
    if (count < 0 || count > maximum) throw new Error('Custom payload collection exceeds its bound')
    return count
  }

  byteArray (maximum) {
    const length = this.count(maximum)
    this.need(length)
    const value = this.data.subarray(this.offset, this.offset + length)
    this.offset += length
    return value
  }

  int () {
    this.need(4)
    const value = this.data.readInt32BE(this.offset)
    this.offset += 4
    return value
  }

  string (maxChars = 32767) {
    const length = this.count(maxChars * 3)
    this.need(length)
    const bytes = this.data.subarray(this.offset, this.offset + length)
    this.offset += length
    const value = bytes.toString('utf8')
    if (value.length > maxChars || !Buffer.from(value, 'utf8').equals(bytes)) throw new Error('Invalid UTF-8 string in custom payload')
    return value
  }

  resource () {
    const value = this.string()
    if (!RESOURCE_ID.test(value)) throw new Error('Invalid resource ID in custom payload')
    return value
  }

  uuid () {
    this.need(16)
    const hex = this.data.subarray(this.offset, this.offset + 16).toString('hex')
    this.offset += 16
    return `${hex.slice(0, 8)}-${hex.slice(8, 12)}-${hex.slice(12, 16)}-${hex.slice(16, 20)}-${hex.slice(20)}`
  }

  blockPos () {
    this.need(8)
    const packed = this.data.readBigUInt64BE(this.offset)
    this.offset += 8
    return {
      x: Number(BigInt.asIntN(26, packed >> 38n)),
      y: Number(BigInt.asIntN(12, packed & 0xfffn)),
      z: Number(BigInt.asIntN(26, (packed >> 12n) & 0x3ffffffn))
    }
  }

  profile () {
    const name = this.bool() ? this.string(16) : null
    const uuid = this.bool() ? this.uuid() : null
    const properties = []
    const size = this.count(1024)
    for (let i = 0; i < size; i++) {
      properties.push({ name: this.string(), value: this.string(), signature: this.bool() ? this.string() : null })
    }
    return { name, uuid, properties }
  }

  chunk () {
    const x = this.int()
    const z = this.int()
    const claimed = this.bool()
    if (!claimed) return { x, z, claimed, relativeTimeClaimed: 0, forceLoaded: false, relativeTimeForceLoaded: 0, expires: false, relativeForceLoadExpiryTime: 0 }
    const relativeTimeClaimed = this.int()
    const flags = this.byte()
    if ((flags & ~3) !== 0) throw new Error('Unknown FTB chunk flags')
    const forceLoaded = (flags & 1) !== 0
    const expires = (flags & 2) !== 0
    return {
      x, z, claimed, relativeTimeClaimed, forceLoaded,
      relativeTimeForceLoaded: forceLoaded ? this.int() : 0,
      expires, relativeForceLoadExpiryTime: expires ? this.int() : 0
    }
  }

  done () {
    if (this.offset !== this.data.length) throw new Error(`Custom payload has ${this.data.length - this.offset} unconsumed bytes`)
  }
}

function varInt (number) {
  const bytes = []
  let value = number >>> 0
  do {
    let byte = value & 0x7f
    value >>>= 7
    if (value !== 0) byte |= 0x80
    bytes.push(byte)
  } while (value !== 0)
  return Buffer.from(bytes)
}

function string (value) {
  const bytes = Buffer.from(value, 'utf8')
  return Buffer.concat([varInt(bytes.length), bytes])
}

function registerData () {
  return Buffer.concat([varInt(1), string('play'), varInt(FTB_CHANNELS.length), ...FTB_CHANNELS.map(string)])
}

function dinnerboneChannels (data) {
  if (!Buffer.isBuffer(data) || data.length > 1048576) throw new Error('Invalid channel advertisement')
  const channels = data.toString('ascii').split('\0').filter(Boolean)
  if (channels.length > 4096 || channels.some(id => id.length > 32767 || !RESOURCE_ID.test(id))) {
    throw new Error('Invalid advertised channel ID')
  }
  // toString('ascii') masks high bits; do not accept a non-ASCII lookalike.
  for (const byte of data) if (byte > 127) throw new Error('Non-ASCII advertised channel ID')
  return channels
}

function decodeFtb (channel, data) {
  // The NeoForge payload is Architectury's length-prefixed byte array. Its
  // inner bytes use the FTB codec. Require both lengths to match exactly;
  // accepting raw FTB bytes or silently ignoring a suffix would hide defects.
  const envelope = new Reader(data)
  const packet = envelope.byteArray(1048576)
  envelope.done()
  const reader = new Reader(packet)
  let value
  switch (channel) {
    case 'ftbchunks:send_general_data_packet':
      value = { claimed: reader.varInt(), loaded: reader.varInt(), maxClaimChunks: reader.varInt(), maxForceLoadChunks: reader.varInt() }
      break
    case 'ftbchunks:login_data_packet':
      value = { serverId: reader.uuid() }
      break
    case 'ftbchunks:player_visibility_packet': {
      const count = reader.count()
      value = { uuids: Array.from({ length: count }, () => reader.uuid()) }
      break
    }
    case 'ftbchunks:send_chunk_packet':
      value = { dimension: reader.resource(), teamId: reader.uuid(), chunks: [reader.chunk()] }
      break
    case 'ftbchunks:send_many_chunks_packet': {
      const dimension = reader.resource()
      const teamId = reader.uuid()
      const count = reader.count()
      value = { dimension, teamId, chunks: Array.from({ length: count }, () => reader.chunk()) }
      break
    }
    case 'ftbchunks:send_player_position_packet':
      value = { profile: reader.profile(), position: reader.bool() ? reader.blockPos() : null }
      break
    case 'ftbchunks:player_death_packet':
      value = { dimension: reader.resource(), position: reader.blockPos(), number: reader.int() }
      break
    default:
      throw new Error('Unsupported FTB channel ' + channel)
  }
  reader.done()
  return value
}

/** Install immediately after createClient, before the caller's ping -> pong handler. */
function installFtbProtocol (client, { log, onError }) {
  if (client.ftbState) throw new Error('FTB protocol handler was installed twice')
  if (typeof log !== 'function' || typeof onError !== 'function') throw new Error('FTB protocol needs log and onError callbacks')
  let generation = 0
  const serverChannels = new Set()
  const freshHandshake = () => ({ generation: ++generation, commonAdvertised: false, version: null, playChannelsDeclared: false, firstPlayPayloadSeen: false })
  const state = client.ftbState = {
    handshake: freshHandshake(),
    advertisedPlayChannels: [...FTB_CHANNELS],
    serverPlayChannels: [],
    serverId: null,
    general: null,
    visiblePlayers: [],
    claims: Object.create(null),
    trackedPlayers: Object.create(null),
    lastDeath: null,
    receivedCounts: Object.create(null),
    failed: null
  }

  function guard (operation, channel) {
    if (state.failed) return
    try { operation() } catch (cause) {
      const error = new Error('Optional FTB protocol failed' + (channel ? ' (' + channel + ')' : '') + ': ' + cause.message, { cause })
      state.failed = error.message
      log('ftb-protocol-error', { channel: channel || null, message: error.message })
      onError(error)
    }
  }

  function send (channel, data) {
    client.write('custom_payload', { channel, data })
    log('ftb-protocol-sent', { channel, bytes: data.length, hex: data.toString('hex') })
  }

  client.on('state', current => {
    if (current === 'configuration') {
      state.handshake = freshHandshake()
      serverChannels.clear()
    }
  })

  // NeoForge schedules optional configuration tasks in handlePong(0). Its
  // unconditional minecraft:register handler accepts this declaration first.
  // Prepending guarantees registration precedes the existing pong listener;
  // this module neither sends pong nor changes the connection type.
  client.prependListener('ping', packet => guard(() => {
    if (client.state !== 'configuration' || packet.id !== 0) return
    if (state.handshake.commonAdvertised) throw new Error('Duplicate initial configuration ping')
    if (!serverChannels.has('c:version') || !serverChannels.has('c:register')) throw new Error('Server did not advertise the common registration protocol')
    send('minecraft:register', Buffer.from('c:version\0c:register\0', 'utf8'))
    state.handshake.commonAdvertised = true
  }, 'configuration ping'))

  client.prependListener('custom_payload', payload => guard(() => {
    const { channel, data } = payload
    if (channel === 'minecraft:register' || channel === 'minecraft:unregister') {
      const channels = dinnerboneChannels(data)
      for (const id of channels) {
        if (channel === 'minecraft:register') serverChannels.add(id)
        else serverChannels.delete(id)
      }
      log('ftb-server-channels', { channel, channels })
      return
    }
    if (channel === 'c:version') {
      if (client.state !== 'configuration' || !state.handshake.commonAdvertised || state.handshake.version !== null) throw new Error('Unexpected common version negotiation')
      const reader = new Reader(data)
      const count = reader.count(64)
      const versions = Array.from({ length: count }, () => reader.varInt())
      reader.done()
      if (!versions.includes(1)) throw new Error('No supported common protocol version')
      send('c:version', Buffer.from([1, 1]))
      state.handshake.version = 1
      return
    }
    if (channel === 'c:register') {
      if (client.state !== 'configuration' || state.handshake.version !== 1 || state.handshake.playChannelsDeclared) throw new Error('Unexpected common channel negotiation')
      const reader = new Reader(data)
      const version = reader.varInt()
      const phase = reader.string(32)
      const count = reader.count(4096)
      const channels = Array.from({ length: count }, () => reader.resource())
      reader.done()
      if (version !== 1 || phase !== 'play') throw new Error('Unsupported common channel version or phase')
      state.serverPlayChannels = channels
      send('c:register', registerData())
      state.handshake.playChannelsDeclared = true
      log('ftb-common-negotiated', { version, phase, clientboundChannels: [...FTB_CHANNELS], serverboundChannels: channels })
      return
    }
    if (!SUPPORTED.has(channel)) {
      if (channel.startsWith('ftbchunks:') || channel.startsWith('ftbteams:') || channel.startsWith('ftblibrary:')) {
        throw new Error('Received an FTB payload that this client did not advertise: ' + channel)
      }
      return
    }
    if (client.state !== 'play' || !state.handshake.playChannelsDeclared) throw new Error('FTB play payload arrived before common channel negotiation')
    const value = decodeFtb(channel, data)
    state.handshake.firstPlayPayloadSeen = true
    state.receivedCounts[channel] = (state.receivedCounts[channel] || 0) + 1
    switch (channel) {
      case 'ftbchunks:send_general_data_packet': state.general = value; break
      case 'ftbchunks:login_data_packet': state.serverId = value.serverId; break
      case 'ftbchunks:player_visibility_packet': state.visiblePlayers = value.uuids; break
      case 'ftbchunks:send_chunk_packet':
      case 'ftbchunks:send_many_chunks_packet':
        for (const chunk of value.chunks) state.claims[`${value.dimension}/${chunk.x}/${chunk.z}`] = { dimension: value.dimension, teamId: value.teamId, ...chunk }
        break
      case 'ftbchunks:send_player_position_packet': {
        const key = value.profile.uuid || value.profile.name
        if (!key) throw new Error('Tracked player profile has no identity')
        if (value.position === null) delete state.trackedPlayers[key]
        else state.trackedPlayers[key] = value
        break
      }
      case 'ftbchunks:player_death_packet': state.lastDeath = value; break
    }
    log('ftb-payload', { channel, bytes: data.length, value })
  }, payload.channel))

  return state
}

module.exports = { installFtbProtocol, FTB_CHANNELS }
