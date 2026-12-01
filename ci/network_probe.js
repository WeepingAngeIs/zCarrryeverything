'use strict'

// Hosted CI only. Four actual TCP clients exercise production packet handlers.
// This file does not pretend that protocol clients render or run the Fae pack.
if (process.env.GITHUB_ACTIONS !== 'true') {
  throw new Error('Network acceptance may run only on GitHub Actions; local launch refused.')
}

const fs = require('node:fs')
const path = require('node:path')
const net = require('node:net')
const { EventEmitter } = require('node:events')
const { finished: streamFinished } = require('node:stream/promises')
const { createHash } = require('node:crypto')
const protocol = require('minecraft-protocol')
const minecraftData = require('minecraft-data')('1.21.1')

// Recipe discovery is outside these tests. NeoForge can send custom ingredient
// codecs in this one packet; retain its exact bytes for inspection instead of
// interpreting them with minecraft-protocol's vanilla recipe schema. Inventory,
// item use, movement, passengers, chat, and every other packet remain decoded.
const customPackets = {
  [minecraftData.version.majorVersion]: {
    play: { toClient: { types: { packet_declare_recipes: 'restBuffer' } } }
  }
}

class StrictClient extends protocol.Client {
  setSerializer (state) {
    super.setSerializer(state)
    const parse = this.deserializer.parsePacketBuffer.bind(this.deserializer)
    this.deserializer.parsePacketBuffer = buffer => {
      try {
        const parsed = parse(buffer)
        if (parsed.metadata.size !== buffer.length) {
          throw new Error(`Incomplete ${state} packet decoding: ${parsed.metadata.size}/${buffer.length} bytes`)
        }
        return parsed
      } catch (error) {
        // FullPacketParser otherwise prints partialReadError and silently drops
        // the packet. Treat every unexpected decode failure as a fatal probe.
        if (error.partialReadError) this.emit('error', error)
        throw error
      }
    }
  }
}

const host = process.env.CARRY_TEST_HOST || '127.0.0.1'
const port = Number(process.env.CARRY_TEST_PORT || 25565)
const evidence = process.env.CARRY_TEST_EVIDENCE || path.resolve('../build/network-evidence')
const ftbMode = process.env.CARRY_TEST_FTB === 'true'
const opacMode = process.env.CARRY_TEST_OPAC === 'true'
const installFtbProtocol = ftbMode ? require('./ftb_protocol').installFtbProtocol : null
const restartResume = process.env.CARRY_TEST_PHASE === 'restart-resume'
fs.mkdirSync(evidence, { recursive: true })
const packets = fs.createWriteStream(path.join(evidence, 'packets.ndjson'), { flags: restartResume ? 'a' : 'w' })
const report = restartResume ? JSON.parse(fs.readFileSync(path.join(evidence, 'report.json'), 'utf8')) : {
  started: new Date().toISOString(),
  protocol: '1.21.1',
  implementation: 'minecraft-protocol@1.68.0',
  commit: process.env.GITHUB_SHA || null,
  workflowRun: process.env.GITHUB_RUN_ID || null,
  requestedTcpClients: 4,
  realTcpClients: 0,
  renderedNeoForgeClients: false,
  faePackTested: false,
  scaleAttributeProxyOnly: true,
  thirdPartyClaimModsTested: false,
  actualHundredPlayerTest: false,
  profile: ftbMode ? 'actual-ftb-claims' : opacMode ? 'actual-opac-claims' : 'standalone',
  opaquePackets: ['play.toClient.declare_recipes'],
  tests: [],
  limitations: [
    'Protocol clients exercise real login and server packet handling, but do not render Minecraft.',
    'Actual Fae/Origins and third-party protection/dungeon artifacts were not supplied in this repository.',
    '100-live-entity stress uses stationary registered test mobs and production admin seatmob commands, not 100 players.'
  ]
}
let currentTest = null
let sentPackets = restartResume ? report.sentPackets : 0
let receivedPackets = restartResume ? report.receivedPackets : 0
let infrastructureFailure = null
class InfrastructureError extends Error {}
function failInfrastructure (message, cause) {
  const error = new InfrastructureError(message, cause ? { cause } : undefined)
  infrastructureFailure ||= error
  process.exitCode = 1
  return error
}
function requireInfrastructure () {
  if (infrastructureFailure) throw infrastructureFailure
}
packets.on('error', error => {
  failInfrastructure('Packet evidence stream failed: ' + error.message, error)
})
const delay = ms => new Promise(resolve => setTimeout(resolve, ms))
const ticks = n => delay(n * 50)
const log = (kind, value) => packets.write(JSON.stringify({ at: new Date().toISOString(), kind, ...value }) + '\n')

function check (name, condition, detail = {}) {
  if (currentTest) currentTest.assertions.push({ name, passed: !!condition, ...detail })
  if (!condition) throw new Error(name + ': ' + JSON.stringify(detail))
}

class Rcon extends EventEmitter {
  constructor () {
    super()
    this.buffer = Buffer.alloc(0)
    this.nextId = 10
    this.queue = Promise.resolve()
    this.expectedClose = false
    this.closed = false
  }

  async connect () {
    this.socket = net.createConnection({ host, port: Number(process.env.CARRY_TEST_RCON_PORT || 25575) })
    this.socket.setNoDelay(true)
    this.socket.on('data', chunk => {
      try { this.read(chunk) } catch (error) { this.transportFailed(error) }
    })
    this.socket.on('error', error => this.transportFailed(error))
    this.socket.on('close', () => {
      this.closed = true
      if (!this.expectedClose) this.transportFailed(new Error('RCON socket closed unexpectedly'))
    })
    await new Promise((resolve, reject) => {
      this.socket.once('connect', resolve)
      this.socket.once('error', reject)
    })
    const authenticated = new Promise((resolve, reject) => {
      const timeout = setTimeout(() => reject(new Error('RCON authentication timed out')), 10000)
      const listener = frame => {
        if (frame.type !== 2) return
        clearTimeout(timeout)
        this.off('frame', listener)
        frame.id === -1 ? reject(new Error('RCON authentication rejected')) : resolve()
      }
      this.on('frame', listener)
    })
    this.write(1, 3, process.env.CARRY_TEST_RCON_PASSWORD || 'carry-ci-local-only')
    await authenticated
  }

  transportFailed (cause) {
    this.closed = true
    this.emit('transportError', failInfrastructure('RCON transport failed: ' + cause.message, cause))
  }

  read (chunk) {
    this.buffer = Buffer.concat([this.buffer, chunk])
    while (this.buffer.length >= 4) {
      const length = this.buffer.readInt32LE(0)
      if (length < 10 || length > 16777216) throw new Error('Invalid RCON frame length ' + length)
      if (this.buffer.length < length + 4) return
      const frame = this.buffer.subarray(4, 4 + length)
      this.buffer = this.buffer.subarray(4 + length)
      this.emit('frame', { id: frame.readInt32LE(0), type: frame.readInt32LE(4), text: frame.subarray(8, -2).toString('utf8') })
    }
  }

  write (id, type, text) {
    const payload = Buffer.from(text, 'utf8')
    const frame = Buffer.alloc(payload.length + 14)
    frame.writeInt32LE(payload.length + 10, 0)
    frame.writeInt32LE(id, 4)
    frame.writeInt32LE(type, 8)
    payload.copy(frame, 12)
    this.socket.write(frame)
  }

  command (command) {
    const operation = this.queue.then(() => new Promise((resolve, reject) => {
      requireInfrastructure()
      if (this.closed) throw failInfrastructure('RCON command on a closed socket: ' + command)
      const id = this.nextId
      const fence = id + 1
      this.nextId += 2
      const chunks = []
      let fenceSent = false
      let finished = false
      const timeout = setTimeout(() => finish(failInfrastructure('RCON command timed out: ' + command)), 10000)
      const finish = error => {
        if (finished) return
        finished = true
        clearTimeout(timeout)
        this.off('frame', receive)
        this.off('transportError', fail)
        error ? reject(error) : resolve(chunks.join(''))
      }
      const fail = error => finish(error)
      const receive = frame => {
        if (frame.id === id) {
          chunks.push(frame.text)
          if (!fenceSent) {
            // Minecraft's RCON reader expects one request per socket read.
            // Sending both requests together can coalesce into one TCP read,
            // causing the server to close the connection. The first response
            // proves the original request has already been consumed.
            fenceSent = true
            this.write(fence, 2, 'list')
          }
        }
        if (frame.id === fence) finish()
      }
      this.on('frame', receive)
      this.on('transportError', fail)
      this.write(id, 2, command)
      log('admin-command', { command })
    }))
    this.queue = operation.catch(() => {})
    return operation
  }

  async close () {
    this.expectedClose = true
    if (!this.socket || this.socket.closed) return
    await new Promise((resolve, reject) => {
      const closed = () => { clearTimeout(timeout); resolve() }
      const timeout = setTimeout(() => {
        this.socket.off('close', closed)
        reject(failInfrastructure('RCON socket did not close within 5 seconds'))
      }, 5000)
      this.socket.once('close', closed)
      this.socket.end()
    })
  }
}

const interesting = new Set([
  'login', 'respawn', 'position', 'set_passengers', 'entity_destroy', 'update_health',
  'window_items', 'set_slot', 'block_change', 'death_combat_event', 'kick_disconnect',
  'disconnect', 'system_chat', 'entity_status'
])

class Actor {
  constructor (name) {
    this.name = name
    this.position = { x: 0, y: 65, z: 0, yaw: 0, pitch: 0 }
    this.sequence = 0
    this.slots = []
    this.stateId = 0
    this.mountPackets = []
    this.actionBars = []
    this.ftbInvitations = []
    this.respawns = 0
    this.expectedEnd = false
    this.disconnected = false
    this.sneaking = false
  }

  async connect () {
    this.expectedEnd = false
    this.disconnected = false
    this.sneaking = false
    this.failure = null
    this.client = protocol.createClient({
      host, port, username: this.name, auth: 'offline', version: '1.21.1',
      Client: StrictClient, customPackets,
      disableChatSigning: true,
      clientSettings: { viewDistance: 3 }
    })
    if (installFtbProtocol) {
      installFtbProtocol(this.client, {
        log: (kind, value) => log(kind, { actor: this.name, ...value }),
        onError: error => this.client.emit('error', error)
      })
    }
    let readyResolve, readyReject
    const ready = new Promise((resolve, reject) => { readyResolve = resolve; readyReject = reject })
    const timeout = setTimeout(() => readyReject(new Error(this.name + ' login/position timed out')), 30000)
    this.client.on('error', error => {
      this.failure = error.toString()
      failInfrastructure(this.name + ' protocol error: ' + this.failure, error)
      log('client-error', { actor: this.name, error: this.failure })
      readyReject(error)
    })
    this.client.on('end', reason => {
      this.disconnected = true
      clearInterval(this.heartbeat)
      log('client-end', { actor: this.name, expected: this.expectedEnd, reason })
      if (!this.expectedEnd) {
        this.failure = 'Unexpected disconnect: ' + reason
        failInfrastructure(this.name + ': ' + this.failure)
        readyReject(infrastructureFailure)
      }
    })
    this.client.on('packet', (data, metadata) => {
      receivedPackets++
      if (interesting.has(metadata.name)) {
        log('received', { actor: this.name, packet: metadata.name, data: JSON.parse(JSON.stringify(data, (_, v) => typeof v === 'bigint' ? v.toString() : v)) })
      }
    })
    this.client.on('login', data => { this.id = data.entityId })
    this.client.on('declare_recipes', data => {
      if (!Buffer.isBuffer(data)) {
        failInfrastructure('Opaque recipe packet schema was not applied')
        return
      }
      const hash = createHash('sha256').update(data).digest('hex')
      const filename = 'recipes-' + hash + '.bin'
      fs.writeFileSync(path.join(evidence, filename), data)
      log('opaque-packet', { actor: this.name, packet: 'declare_recipes', bytes: data.length, sha256: hash, file: filename })
    })
    // NeoForge starts configuration with ping(0); vanilla-compatible clients
    // must answer it before the server begins registry/configuration packets.
    this.client.on('ping', data => { if (!infrastructureFailure) this.send('pong', { id: data.id }) })
    this.client.on('respawn', () => { this.respawns++ })
    this.client.on('set_passengers', data => this.mountPackets.push(data))
    this.client.on('system_chat', data => {
      if (data.isActionBar && data.content?.type === 'string') this.actionBars.push(data.content.value)
      if (ftbMode) {
        // Retain the actual server-generated join command from its invitation.
        // FTB TeamArgument identifies parties by name#short-UUID, not name alone.
        const collect = node => {
          if (typeof node === 'string' && /^\/ftbteams party join CarryTest#[0-9a-f]{8}$/i.test(node)) this.ftbInvitations.push(node.slice(1))
          else if (node && typeof node === 'object') Object.values(node).forEach(collect)
        }
        collect(data.content)
      }
    })
    this.client.on('window_items', data => {
      if (data.windowId === 0) { this.slots = data.items; this.stateId = data.stateId }
    })
    this.client.on('set_slot', data => {
      if (data.windowId === 0 || data.windowId === -2) {
        this.slots[data.slot] = data.item
        this.stateId = data.stateId
      }
    })
    this.client.on('chunk_batch_finished', () => { if (!infrastructureFailure) this.send('chunk_batch_received', { chunksPerTick: 64 }) })
    this.client.on('position', data => {
      if (infrastructureFailure) return
      const relative = (name, mask) => typeof data.flags === 'object' ? !!data.flags[name] : !!(data.flags & mask)
      for (const [name, mask] of [['x', 1], ['y', 2], ['z', 4], ['yaw', 8], ['pitch', 16]]) {
        this.position[name] = Number(data[name]) + (relative(name, mask) ? this.position[name] : 0)
      }
      this.send('teleport_confirm', { teleportId: data.teleportId })
      this.send('position_look', { ...this.position, onGround: true })
      readyResolve()
    })
    this.client.on('playerJoin', () => {
      this.heartbeat = setInterval(() => {
        if (!infrastructureFailure && this.client.state === 'play' && !this.disconnected) this.send('flying', { onGround: true }, false)
      }, 50)
    })
    try { await ready } finally { clearTimeout(timeout) }
    log('logged-in', { actor: this.name, entityId: this.id, uuid: this.client.uuid })
  }

  send (packet, data, record = true) {
    requireInfrastructure()
    if (this.disconnected) throw new Error(this.name + ' is disconnected')
    if (packet === 'entity_action' && data.actionId === 'start_sneaking') this.sneaking = true
    if (packet === 'entity_action' && data.actionId === 'stop_sneaking') this.sneaking = false
    sentPackets++
    if (record) log('sent', { actor: this.name, packet, data })
    this.client.write(packet, data)
  }

  command (command) { this.send('chat_command', { command }) }
  select (slot) { this.send('held_item_slot', { slotId: slot }) }
  interact (entityId) { this.send('use_entity', { target: entityId, mouse: 0, hand: 0, sneaking: this.sneaking }) }
  turn (yaw, pitch = 0) {
    this.position.yaw = yaw; this.position.pitch = pitch
    this.send('look', { yaw, pitch, onGround: true })
  }
  lookAt (from, target) {
    const dx = target.x - from.x, dy = target.y - from.eyeY, dz = target.z - from.z
    this.turn(Math.atan2(dz, dx) * 180 / Math.PI - 90, -Math.atan2(dy, Math.hypot(dx, dz)) * 180 / Math.PI)
  }
  clickBlock (location, face, cursor = { x: 0.5, y: 0.5, z: 0.5 }) {
    this.send('block_place', {
      hand: 0, location, direction: face, cursorX: cursor.x, cursorY: cursor.y,
      cursorZ: cursor.z, insideBlock: false, sequence: ++this.sequence
    })
  }
  useItem () {
    this.send('use_item', { hand: 0, sequence: ++this.sequence, rotation: { x: this.position.yaw, y: this.position.pitch } })
  }
  async move (from, to, step = 0.12) {
    const count = Math.max(1, Math.ceil(Math.hypot(to.x - from.x, to.y - from.y, to.z - from.z) / step))
    for (let i = 1; i <= count; i++) {
      const f = i / count
      this.position.x = from.x + (to.x - from.x) * f
      this.position.y = from.y + (to.y - from.y) * f
      this.position.z = from.z + (to.z - from.z) * f
      this.send('position_look', { ...this.position, onGround: true })
      await ticks(1)
    }
    await ticks(3)
  }
  async disconnect () {
    this.expectedEnd = true
    clearInterval(this.heartbeat)
    this.client.end('CI requested normal logout')
    await ticks(3)
  }

  async finish () {
    this.expectedEnd = true
    clearInterval(this.heartbeat)
    if (!this.client) return
    const socket = this.client.socket
    if (!socket) throw failInfrastructure(this.name + ' has no protocol socket during cleanup')
    // Protocol "end" can precede the underlying socket's final close/error.
    // Both barriers must complete before closing the evidence stream.
    await new Promise((resolve, reject) => {
      let endedAlready = this.disconnected
      let closedAlready = socket.closed === true
      let timeout
      const cleanup = () => {
        clearTimeout(timeout)
        this.client.off('end', ended)
        socket.off('close', closed)
      }
      const complete = () => {
        if (endedAlready && closedAlready) {
          cleanup()
          this.socketClosed = true
          resolve()
        }
      }
      const ended = () => { endedAlready = true; complete() }
      const closed = () => { closedAlready = true; complete() }
      timeout = setTimeout(() => {
        cleanup()
        reject(failInfrastructure(this.name + ' did not complete its expected disconnect within 5 seconds'))
      }, 5000)
      this.client.once('end', ended)
      socket.once('close', closed)
      try {
        if (!endedAlready) this.client.end('CI complete')
        complete()
      } catch (error) {
        cleanup()
        reject(failInfrastructure(this.name + ' disconnect failed: ' + error.message, error))
      }
    })
  }
}

const rcon = new Rcon()
const actors = Object.fromEntries(['CarryA', 'CarryB', 'CarryC', 'CarryD'].map(name => [name, new Actor(name)]))
const A = actors.CarryA, B = actors.CarryB, C = actors.CarryC, D = actors.CarryD

function fixtureJson (text) {
  const prefix = 'CARRYTEST_JSON '
  const position = text.indexOf(prefix)
  if (position < 0) throw new Error('Fixture command did not return JSON: ' + text)
  const value = JSON.parse(text.slice(position + prefix.length).trim())
  if (value.error) throw new Error(value.error)
  return value
}
const fixture = async command => fixtureJson(await rcon.command('carrytest ' + command))
const state = async () => fixture('snapshot')

async function setup (name) {
  const result = await fixture('setup ' + name)
  await ticks(6)
  const observed = await state()
  log('prepared', { stage: name, snapshot: observed })
  for (const [actorName, player] of Object.entries(observed.actors)) {
    actors[actorName].position = { x: player.x, y: player.y, z: player.z, yaw: player.yaw, pitch: player.pitch }
  }
  return result.snapshot || observed
}

async function until (predicate, label, timeout = 6000) {
  const deadline = Date.now() + timeout
  let last
  while (Date.now() < deadline) {
    last = await state()
    if (predicate(last)) return last
    for (const actor of Object.values(actors)) {
      if (actor.failure && !actor.expectedEnd) throw new Error(actor.name + ': ' + actor.failure)
    }
    await ticks(4)
  }
  log('timeout-state', { label, snapshot: last })
  throw new Error('Timed out: ' + label + '. State: ' + JSON.stringify(last))
}

async function optIn () {
  for (const actor of Object.values(actors)) { actor.command('carry allow on'); actor.command('carry shoulders on') }
  await until(s => Object.values(s.actors).every(p => p.allow && p.shoulders), 'consent commands')
}

async function attach (carrier, riderName, seat = 'head') {
  carrier.select(0)
  carrier.command('carry seat ' + seat)
  await ticks(2)
  const before = await state()
  const target = before.actors[riderName] || before.fixtures[riderName]
  if (!target) throw new Error('Missing target ' + riderName)
  carrier.interact(target.id)
  return until(s => {
    const rider = s.actors[riderName] || s.fixtures[riderName]
    return rider && rider.carrier === s.actors[carrier.name].uuid
  }, 'attach ' + carrier.name + ' -> ' + riderName + ' at ' + seat)
}

async function tree (kind = 'tree', shoulder = true) {
  await setup(kind)
  await optIn()
  await attach(A, 'CarryB', 'head')
  await attach(B, 'CarryC', 'hand')
  if (shoulder) await attach(A, 'CarryD', 'left')
  return state()
}

async function run (name, action) {
  requireInfrastructure()
  const item = { name, started: new Date().toISOString(), assertions: [], status: 'running' }
  report.tests.push(item)
  currentTest = item
  const begin = Date.now()
  try {
    await action()
    item.status = 'passed'
    process.stdout.write('PASS ' + name + '\n')
  } catch (error) {
    item.status = 'failed'; item.error = error.stack || error.toString()
    process.stderr.write('FAIL ' + name + ': ' + error.message + '\n')
    if (!infrastructureFailure) {
      try { item.failureState = await state() } catch (snapshotError) { item.snapshotError = snapshotError.toString() }
    }
  }
  item.durationMs = Date.now() - begin
  currentTest = null
  fs.writeFileSync(path.join(evidence, 'report.json'), JSON.stringify(report, null, 2))
  requireInfrastructure()
}

async function aimSource (actor = A) {
  const s = await state()
  const from = s.actors[actor.name]
  const east = from.x >= 3
  actor.lookAt(from, { x: east ? 3 : 2, y: 65.5, z: 0.5 })
  await ticks(2)
  actor.clickBlock({ x: 2, y: 65, z: 0 }, east ? 5 : 4, { x: east ? 1 : 0, y: 0.5, z: 0.5 })
}

async function acquireBlock (timeout = 12000, actor = A) {
  await aimSource(actor)
  await ticks(2)
  let s = await state()
  check('block pickup is not instantaneous', !s.actors[actor.name].heldBlock && s.source.block !== 'minecraft:air', { source: s.source.block })
  s = await until(v => v.actors[actor.name].heldBlock && v.source.block === 'minecraft:air', 'mining-duration block acquisition', timeout)
  return s
}

async function attemptPlace (actor = A) {
  let s = await state()
  await actor.move(s.actors[actor.name], { x: 3.5, y: 65, z: 0.5 })
  s = await state()
  actor.lookAt(s.actors[actor.name], { x: 4.5, y: 65, z: 0.5 })
  await ticks(2)
  actor.clickBlock({ x: 4, y: 64, z: 0 }, 1, { x: 0.5, y: 1, z: 0.5 })
  await ticks(5)
  return state()
}

async function actualFtbClaims () {
  report.limitations = report.limitations.filter(line => !line.includes('third-party protection'))
  report.limitations.push('The FTB profile tests actual installed FTB Chunks/Teams server permissions with real protocol clients; its graphical interfaces and other claim mods are not tested.')
  const protocolReady = () => Object.values(actors).every(actor => {
      const state = actor.client.ftbState
      return state && !state.failed && state.handshake.version === 1 && state.handshake.playChannelsDeclared && state.handshake.firstPlayPayloadSeen && state.general && state.serverId
  })
  const protocolReadiness = () => Object.fromEntries(Object.values(actors).map(actor => [actor.name, {
    handshake: actor.client.ftbState?.handshake, general: actor.client.ftbState?.general,
    serverId: actor.client.ftbState?.serverId, receivedCounts: actor.client.ftbState?.receivedCounts,
    failed: actor.client.ftbState?.failed
  }]))
  const ensureOwnerClaim = async () => {
    let s = await state()
    if (!s.ftb.players.CarryA.source.claimed) {
      A.command('ftbteams party create CarryTest')
      await ticks(12)
      A.command('ftbchunks claim')
      s = await until(v => v.ftb?.players.CarryA.source.claimed && v.ftb.players.CarryA.source.ownerId === v.actors.CarryA.uuid, 'actual owner claim command', 12000)
    }
    check('real claim prerequisite belongs to the intended owner', s.ftb.players.CarryA.source.ready && s.ftb.players.CarryA.source.claimed && s.ftb.players.CarryA.source.ownerId === s.actors.CarryA.uuid)
    return s
  }
  await run('actual-ftb-owner-and-unallied-pickup-paired-controls', async () => {
    // Login readiness does not imply all optional S2C state has arrived yet.
    try {
      await until(protocolReady, 'all four clients receive their negotiated initial FTB state')
    } finally {
      log('ftb-protocol-readiness', protocolReadiness())
    }
    check('all four clients negotiated only implemented optional FTB payloads', protocolReady(), protocolReadiness())
    await setup('block-chest')
    let s = await state()
    check('actual FTB provider is installed and query is ready', !!s.ftb && s.ftb.players.CarryA.source.ready, { ftb: s.ftb })
    check('fresh source chunk starts unclaimed', !s.ftb.players.CarryA.source.claimed)
    check('editable unclaimed land is not an authorized claim', !s.ftb.players.CarryA.sourceHasAuthorizedClaim)
    check('unallied player can edit unclaimed land before claim', s.ftb.players.CarryB.source.blockEditAllowed && s.ftb.players.CarryB.source.blockInteractAllowed)
    s = await ensureOwnerClaim()
    const owner = s.ftb.players.CarryA.source, stranger = s.ftb.players.CarryB.source
    // The claim command broadcasts SendChunkPacket. GeneralData is an
    // independent aggregate snapshot and is not refreshed by this command.
    await until(() => A.client.ftbState.claims['minecraft:overworld/0/0']?.claimed
      && A.client.ftbState.claims['minecraft:overworld/0/0'].teamId === owner.teamId,
    'owner receives decoded real claim packet for the observed team')
    check('client claim packet agrees with actual server owner team', A.client.ftbState.claims['minecraft:overworld/0/0'].teamId === owner.teamId)
    check('owner permission is positive without admin bypass', owner.actorMember && owner.blockEditAllowed && owner.blockInteractAllowed && !owner.bypassProtection, { owner })
    check('unallied player is denied by the real claim', !stranger.actorMember && !stranger.actorAlly && !stranger.blockEditAllowed && !stranger.bypassProtection, { stranger })
    check('authorized-claim predicate distinguishes owner and stranger', s.ftb.players.CarryA.sourceHasAuthorizedClaim && !s.ftb.players.CarryB.sourceHasAuthorizedClaim)
    await B.move(s.actors.CarryB, { x: 3.5, y: 65, z: 0.5 })
    s = await state()
    B.lookAt(s.actors.CarryB, { x: 3, y: 65.5, z: 0.5 })
    await ticks(2)
    B.clickBlock({ x: 2, y: 65, z: 0 }, 5, { x: 1, y: 0.5, z: 0.5 })
    await ticks(12)
    s = await state()
    check('unallied packet pickup preserves source and custody', s.source.block === 'minecraft:chest' && s.source.fingerprint === s.expectedChest && !s.actors.CarryB.heldBlock)
    check('no synthetic denial fixture caused the FTB rejection', Object.values(s.denials).every(count => count === 0))
    await acquireBlock()
    s = await attemptPlace()
    check('owner normal pickup and placement succeeds in the same claim', s.destination.block === 'minecraft:chest' && s.destination.fingerprint === s.expectedChest && !s.actors.CarryA.heldBlock)
    report.actualClaimProvider = { versions: s.ftb.versions, owner: s.ftb.players.CarryA.source, unallied: s.ftb.players.CarryB.source }
  })

  await run('actual-ftb-destination-denial-and-party-member-retry', async () => {
    await setup('ftb-outside')
    // Establish the real claim independently if the preceding scenario failed
    // before its setup. Never manufacture provider state in the fixture.
    let s = await ensureOwnerClaim()
    const policy = s.ftb.players.CarryB
    check('source is editable unclaimed land', policy.outsideSource.ready && !policy.outsideSource.claimed && policy.outsideSource.blockEditAllowed)
    check('editable outside source is not counted as a claim', !policy.outsideHasAuthorizedClaim)
    check('destination is the owner claim and denies unrelated player', policy.claimedDestination.claimed && !policy.claimedDestination.blockEditAllowed && !policy.claimedDestination.bypassProtection)
    B.lookAt(s.actors.CarryB, { x: -2, y: 65.5, z: 3.5 })
    await ticks(2)
    B.clickBlock({ x: -2, y: 65, z: 3 }, 4, { x: 0, y: 0.5, z: 0.5 })
    s = await until(v => v.actors.CarryB.heldBlock && v.outsideSource.block === 'minecraft:air', 'unallied player acquires its unclaimed source chest', 12000)
    await B.move(s.actors.CarryB, { x: -0.5, y: 65, z: 3.5 })
    s = await state()
    B.lookAt(s.actors.CarryB, { x: 0.5, y: 65, z: 3.5 })
    await ticks(2)
    B.clickBlock({ x: 0, y: 64, z: 3 }, 1, { x: 0.5, y: 1, z: 0.5 })
    await ticks(8)
    s = await state()
    check('actual destination claim denies placement without losing cargo', s.claimedDestination.block === 'minecraft:air' && s.actors.CarryB.heldBlock && s.outsideSource.block === 'minecraft:air')
    check('destination denial uses no synthetic fixture', Object.values(s.denials).every(count => count === 0))
    const invitationStart = B.ftbInvitations.length
    const expectedJoin = 'ftbteams party join CarryTest#' + s.ftb.players.CarryA.source.teamId.slice(0, 8)
    A.command('ftbteams party invite CarryB')
    await until(() => B.ftbInvitations.slice(invitationStart).includes(expectedJoin),
      'B receives the actual invitation command for A\'s observed party')
    B.command(expectedJoin)
    s = await until(v => v.ftb.players.CarryB.claimedDestination.actorMember && v.ftb.players.CarryB.claimedDestination.blockEditAllowed, 'real invite and party join changes member rights', 12000)
    check('member positive control retains normal protection settings', !s.ftb.players.CarryB.claimedDestination.bypassProtection)
    check('normal party membership authorizes the claim predicate', s.ftb.players.CarryB.destinationHasAuthorizedClaim)
    B.lookAt(s.actors.CarryB, { x: 0.5, y: 65, z: 3.5 })
    B.clickBlock({ x: 0, y: 64, z: 3 }, 1, { x: 0.5, y: 1, z: 0.5 })
    s = await until(v => v.claimedDestination.block === 'minecraft:chest' && !v.actors.CarryB.heldBlock, 'authorized member places its retained chest')
    check('same filled chest survives denied-then-authorized placement', s.claimedDestination.fingerprint === s.expectedChest && s.outsideSource.block === 'minecraft:air')
    report.actualClaimMember = s.ftb.players.CarryB.claimedDestination
  })
  report.thirdPartyClaimModsTested = report.tests.every(test => test.status === 'passed')
  report.ftbProtocolState = Object.fromEntries(Object.values(actors).map(actor => [actor.name, actor.client.ftbState]))
}

async function resumeHeldChest (initial) {
  await run('held-chest-real-server-restart-and-placement', async () => {
    const checkpoint = JSON.parse(fs.readFileSync(path.join(evidence, 'restart-checkpoint.json'), 'utf8'))
    check('server boot identity changed across normal process restart', initial.serverSessionId !== checkpoint.serverSessionId,
      { before: checkpoint.serverSessionId, after: initial.serverSessionId })
    check('the same TCP player rejoined with saved identity', initial.actors.CarryA.uuid === checkpoint.playerUuid)
    check('custody survived restart without recreating the source', initial.actors.CarryA.heldBlock && initial.source.block === 'minecraft:air' && initial.destination.block === 'minecraft:air')
    check('the player inventory loaded its saved glove', initial.actors.CarryA.inventory[0].item === 'carryeverything:carry_glove')
    A.select(0)
    let s = await attemptPlace()
    check('rejoined player places the held chest through normal packet', s.destination.block === 'minecraft:chest' && !s.actors.CarryA.heldBlock)
    check('restart preserves the exact original filled chest once', s.destination.fingerprint === checkpoint.expectedChest && s.source.block === 'minecraft:air',
      { expected: checkpoint.expectedChest, actual: s.destination.fingerprint })
    report.restartProof = {
      completed: true, beforeSession: checkpoint.serverSessionId, afterSession: initial.serverSessionId,
      playerUuid: checkpoint.playerUuid, expectedChest: checkpoint.expectedChest,
      actualChest: s.destination.fingerprint, sourceAfter: s.source.block, heldAfter: s.actors.CarryA.heldBlock
    }
  })
}

async function actualOpacClaims () {
  report.limitations = report.limitations.filter(line => !line.includes('third-party protection'))
  report.limitations.push('The OPAC profile tests the actual installed Open Parties and Claims server with real protocol clients; its optional graphical/UI channel remains unadvertised and is not claimed as tested.')
  await run('actual-opac-non-op-owner-and-unallied-source-controls', async () => {
    await setup('block-chest')
    let s = await state()
    check('actual OPAC provider is present with a fresh unclaimed source', s.opac?.players.CarryB.source.ready && !s.opac.players.CarryB.source.claimed, { opac: s.opac })
    B.command('oclaims claim')
    s = await until(v => v.opac?.players.CarryB.source.claimed && v.opac.players.CarryB.source.owner === v.actors.CarryB.uuid, 'ordinary non-op player claims the source chunk', 12000)
    const owner = s.opac.players.CarryB.source, stranger = s.opac.players.CarryA.source
    check('owner has full access with all override modes off', owner.ready && owner.fullAccess && !owner.adminMode && !owner.moderatorMode, { owner })
    check('unrelated operator has no claim access or override', stranger.ready && !stranger.fullAccess && !stranger.adminMode && !stranger.moderatorMode, { stranger })
    check('claim predicate distinguishes real owner and stranger', s.opac.players.CarryB.sourceHasAuthorizedClaim && !s.opac.players.CarryA.sourceHasAuthorizedClaim)
    await aimSource()
    await ticks(12)
    s = await state()
    check('real OPAC denies stranger pickup without touching inventory', s.source.block === 'minecraft:chest' && s.source.fingerprint === s.expectedChest && !s.actors.CarryA.heldBlock)
    check('OPAC negative did not use synthetic denial flags', Object.values(s.denials).every(count => count === 0))
    await B.move(s.actors.CarryB, { x: 3.5, y: 65, z: 0.5 })
    await acquireBlock(12000, B)
    s = await attemptPlace(B)
    check('non-op owner picks up and places exact chest inside own claim', s.source.block === 'minecraft:air' && s.destination.block === 'minecraft:chest' && s.destination.fingerprint === s.expectedChest && !s.actors.CarryB.heldBlock)
    report.actualOpacProvider = { version: s.opac.version, owner, stranger }
  })

  await run('actual-opac-destination-denial-preserves-held-chest', async () => {
    await setup('opac-outside')
    let s = await state()
    const policy = s.opac.players.CarryA
    check('outside source is unclaimed with normal full access', policy.outsideSource.ready && !policy.outsideSource.claimed && policy.outsideSource.fullAccess && !policy.outsideHasAuthorizedClaim)
    check('target is the other player claim with no overrides', policy.claimedDestination.claimed && !policy.claimedDestination.fullAccess && !policy.claimedDestination.adminMode && !policy.claimedDestination.moderatorMode)
    A.lookAt(s.actors.CarryA, { x: -2, y: 65.5, z: 3.5 })
    await ticks(2)
    A.clickBlock({ x: -2, y: 65, z: 3 }, 4, { x: 0, y: 0.5, z: 0.5 })
    s = await until(v => v.actors.CarryA.heldBlock && v.outsideSource.block === 'minecraft:air', 'normal pickup from unclaimed source', 12000)
    await A.move(s.actors.CarryA, { x: -0.6, y: 65, z: 3.5 })
    s = await state()
    A.lookAt(s.actors.CarryA, { x: 0.5, y: 65, z: 3.5 })
    await ticks(2)
    A.clickBlock({ x: 0, y: 64, z: 3 }, 1, { x: 0.5, y: 1, z: 0.5 })
    await ticks(8)
    s = await state()
    check('actual OPAC target protection leaves custody intact', s.claimedDestination.block === 'minecraft:air' && s.actors.CarryA.heldBlock && s.outsideSource.block === 'minecraft:air')
    check('destination denial has no synthetic event cause', Object.values(s.denials).every(count => count === 0))
    await A.move(s.actors.CarryA, { x: -3.5, y: 65, z: 3.5 })
    s = await state()
    A.lookAt(s.actors.CarryA, { x: -1.5, y: 65, z: 3.5 })
    await ticks(2)
    A.clickBlock({ x: -2, y: 64, z: 3 }, 1, { x: 0.5, y: 1, z: 0.5 })
    s = await until(v => !v.actors.CarryA.heldBlock && v.outsideSource.block === 'minecraft:chest', 'retained cargo can be placed back on unclaimed ground')
    check('the original chest payload survives denied destination then allowed retry', s.outsideSource.fingerprint === s.expectedChest && s.claimedDestination.block === 'minecraft:air')
  })

  await run('actual-opac-creative-spawner-protection-and-owner-control', async () => {
    await setup('opac-spawner')
    let s = await state()
    await B.move(s.actors.CarryB, { x: 3.5, y: 65, z: 0.5 })
    s = await state()
    B.lookAt(s.actors.CarryB, { x: 2.5, y: 65, z: 0.5 })
    B.clickBlock({ x: 2, y: 64, z: 0 }, 1, { x: 0.5, y: 1, z: 0.5 })
    await until(v => v.source.block === 'minecraft:spawner', 'claim owner places real Creative spawner item')
    await fixture('setup opac-spawner-configure')
    await aimSource()
    await ticks(12)
    s = await state()
    check('Creative stranger cannot lift a verified player spawner from another claim', !s.opac.players.CarryA.source.fullAccess && s.source.block === 'minecraft:spawner' && s.source.fingerprint === s.expectedSpawner && !s.actors.CarryA.heldBlock)
    check('Creative negative used actual OPAC protection', Object.values(s.denials).every(count => count === 0))
    await acquireBlock(5000, B)
    s = await attemptPlace(B)
    check('Creative owner moves the same ordinary spawner in own claim', s.destination.block === 'minecraft:spawner' && s.destination.fingerprint === s.expectedSpawner && s.source.block === 'minecraft:air' && !s.actors.CarryB.heldBlock)
  })

  await run('actual-opac-each-passenger-needs-source-portal-access', async () => {
    await setup('portal')
    // No actor is in the Nether yet. Keep the prepared landing chunk loaded so
    // the public protection API can distinguish ready/unclaimed from unloaded.
    await rcon.command('execute in minecraft:the_nether run forceload add 0 0')
    await until(v => v.opac.players.CarryA.netherLanding.ready, 'prepared destination claim query becomes ready')
    await optIn()
    let s = await attach(B, 'CarryA', 'head')
    const owner = s.opac.players.CarryB.portalSource
    const passenger = s.opac.players.CarryA.portalSource
    const destination = s.opac.players.CarryA.netherLanding
    check('root owns source portal without admin or moderator mode', owner.ready && owner.claimed && owner.owner === s.actors.CarryB.uuid && owner.fullAccess && !owner.adminMode && !owner.moderatorMode)
    check('carried player lacks source rights despite unclaimed destination access', passenger.ready && passenger.claimed && !passenger.fullAccess && !passenger.adminMode && !passenger.moderatorMode && destination.ready && !destination.claimed && destination.fullAccess, { passenger, destination })
    const beforeRespawns = { A: A.respawns, B: B.respawns }
    const feedbackStart = B.actionBars.length
    await B.move(s.actors.CarryB, { x: 12.5, y: 65, z: 0.5 })
    s = await until(v => v.edgeCount === 0 && B.actionBars.slice(feedbackStart).some(text => text.includes('openpartiesandclaims claim adapter cannot authorize')), 'actual carry portal preflight refuses the unallied source passenger', 25000)
    check('source refusal safely grounds both original players', ['CarryA', 'CarryB'].every(name => s.actors[name].dimension === 'minecraft:overworld' && s.actors[name].safeGround && !s.actors[name].passenger && s.actors[name].alive) && s.liveSeatEntities === 0)
    check('neither player crossed dimensions and no synthetic veto caused refusal', A.respawns === beforeRespawns.A && B.respawns === beforeRespawns.B && Object.values(s.denials).every(count => count === 0))
    await setup('portal')
    s = await until(v => !v.actors.CarryB.portalCooldown, 'owner waits outside for normal portal cooldown', 20000)
    await B.move(s.actors.CarryB, { x: 12.5, y: 65, z: 0.5 })
    s = await until(v => v.actors.CarryB.dimension === 'minecraft:the_nether', 'owner solo paired control enters actual portal', 25000)
    s = await until(v => B.respawns > beforeRespawns.B, 'owner client receives actual Nether dimension packet')
    check('owner portal access works while the unallied player stays in source', B.respawns > beforeRespawns.B && s.actors.CarryA.dimension === 'minecraft:overworld' && A.respawns === beforeRespawns.A)
  })
  report.thirdPartyClaimModsTested = report.tests.every(test => test.status === 'passed')
}

async function main () {
  await rcon.connect()
  await Promise.all(Object.values(actors).map(actor => actor.connect()))
  await rcon.command('op CarryA')
  const initial = await state()
  if (restartResume) report.rejoinedPlayersAfterRestart = initial.actors
  else report.initialPlayers = initial.actors
  report.realTcpClients = Object.keys(initial.actors).length
  if (Object.keys(initial.actors).length !== 4 || !Object.values(initial.actors).every(p => p.realPlayer)) {
    throw new Error('The harness did not establish four real ServerPlayers')
  }
  if (ftbMode) {
    await actualFtbClaims()
    return
  }
  if (opacMode) {
    await actualOpacClaims()
    return
  }
  if (restartResume) {
    await resumeHeldChest(initial)
    return
  }

  await run('explicit-consent-and-normal-entity-interaction', async () => {
    await setup('tree')
    D.command('carry allow off')
    A.command('carry seat head')
    await ticks(3)
    let s = await state()
    A.interact(s.actors.CarryD.id)
    await ticks(5)
    s = await state()
    check('opted-out player remains unseated', !s.actors.CarryD.carried && !s.actors.CarryD.passenger)
    await optIn()
    s = await attach(A, 'CarryD')
    check('opted-in paired control attaches', s.actors.CarryD.carrier === s.actors.CarryA.uuid)
    await until(v => Object.values(actors).every(a => a.mountPackets.some(p => p.passengers.includes(v.actors.CarryD.id))), 'all four clients receive passenger synchronization', 3000)
    check('server sends passenger synchronization to all four connections', Object.values(actors).every(a => a.mountPackets.some(p => p.passengers.includes(s.actors.CarryD.id))))
  })

  await run('nested-head-shoulder-hands-and-scaled-geometry', async () => {
    let s = await tree()
    check('three real player edges form branching tree', s.edgeCount === 3)
    check('small scale carrier holds taller player', s.actors.CarryA.scale === 0.5 && s.actors.CarryB.scale === 1.25 && s.actors.CarryB.carrier === s.actors.CarryA.uuid)
    check('head player holds another player in hands', s.actors.CarryC.carrier === s.actors.CarryB.uuid && s.actors.CarryC.seat === 'HAND')
    check('optional shoulder is an independent branch', s.actors.CarryD.carrier === s.actors.CarryA.uuid && s.actors.CarryD.seat === 'LEFT_SHOULDER')
    check('head seating uses the taller rider native scaled attachment', Math.abs(s.actors.CarryB.y + s.actors.CarryB.vehicleAttachment.y - s.actors.CarryA.y - s.actors.CarryA.height - 0.04) < 0.01,
      { rootHeight: s.actors.CarryA.height, riderAttachment: s.actors.CarryB.vehicleAttachment, feetY: s.actors.CarryB.y })
    check('small shoulder rider native attachment stays above the floor', s.actors.CarryD.scale === 0.5 && Math.abs(s.actors.CarryD.y + s.actors.CarryD.vehicleAttachment.y - s.actors.CarryA.y - s.actors.CarryA.height * 0.63) < 0.01 && s.actors.CarryD.clear)
    const anchored = s.actors.CarryB
    B.turn(137, -12)
    B.send('position_look', { x: anchored.x + 1, y: anchored.y, z: anchored.z, yaw: 137, pitch: -12, onGround: true })
    await ticks(8)
    s = await state()
    check('rider turns independently', Math.abs(s.actors.CarryB.yaw - 137) < 1 && Math.abs(s.actors.CarryB.pitch + 12) < 1)
    check('rider cannot walk away from fixed seat', Math.hypot(s.actors.CarryB.x - anchored.x, s.actors.CarryB.y - anchored.y, s.actors.CarryB.z - anchored.z) < 0.1)
    await A.move(s.actors.CarryA, { x: 2.5, y: 65, z: 2.5 })
    s = await state()
    check('whole tree moves without graph loss', s.edgeCount === 3 && s.actors.CarryA.x > 2)
    check('all members retain clearance and health', Object.values(s.actors).every(p => p.clear && p.health >= 20))
  })

  await run('seated-inventory-switch-eat-and-reachable-mining', async () => {
    let s = await tree()
    await fixture('setup food')
    await ticks(4)
    check('inventory window state received from real server', B.slots.length >= 40 && B.slots[38] && B.slots[39])
    B.send('window_click', {
      windowId: 0, stateId: B.stateId, slot: 38, mouseButton: 3, mode: 2,
      changedSlots: [{ location: 38, item: B.slots[39] }, { location: 39, item: B.slots[38] }], cursorItem: { itemCount: 0 }
    })
    s = await until(v => v.actors.CarryB.inventory[2].item === 'minecraft:apple' && v.actors.CarryB.inventory[3].item === 'minecraft:bread', 'seated inventory hotbar swap')
    check('inventory click succeeds while seated and carrying', s.actors.CarryB.carried && s.actors.CarryC.carried)
    B.select(3)
    await ticks(3)
    B.useItem()
    s = await until(v => v.actors.CarryB.food > 6 && v.actors.CarryB.inventory[3].count === 3, 'seated bread consumption', 7000)
    check('selected item and food change on server', s.actors.CarryB.selected === 3 && s.actors.CarryB.carried)
    await fixture('setup mining')
    s = await state()
    B.select(1)
    B.lookAt(s.actors.CarryB, { x: s.minePosition.x + 0.5, y: s.minePosition.y + 0.5, z: s.minePosition.z + 0.5 })
    await ticks(3)
    s = await state()
    check('mining target and hand passenger have independent clearance', s.edgeCount === 3 && s.actors.CarryB.carried && s.actors.CarryC.carried && s.mine.block === 'minecraft:stone')
    const destroyProgress = s.mine.destroyProgress
    check('vanilla exposes finite reachable mining progress', Number.isFinite(destroyProgress) && destroyProgress > 0, { destroyProgress })
    const miningTicks = Math.ceil(1 / destroyProgress) + 2
    B.send('block_dig', { status: 0, location: s.minePosition, face: 4, sequence: ++B.sequence })
    await ticks(miningTicks)
    B.send('block_dig', { status: 2, location: s.minePosition, face: 4, sequence: ++B.sequence })
    s = await until(v => v.mine.block === 'minecraft:air', 'seated survival mining', 5000)
    check('reachable block breaks through dig packets', s.actors.CarryB.carried && s.actors.CarryC.carried, { miningTicks, destroyProgress })
  })

  await run('modded-fixture-and-protection-cancelled-entity', async () => {
    await setup('entity-denied')
    let s = await state()
    A.interact(s.fixtures.vanilla.id)
    await ticks(5)
    s = await state()
    check('earlier entity protection hook prevents pickup', !s.fixtures.vanilla.carried && s.denials.entity > 0)
    await setup('entity')
    s = await attach(A, 'vanilla')
    check('unprotected vanilla control picks up', s.fixtures.vanilla.carried)
    await setup('modded-entity')
    s = await attach(A, 'modded')
    check('registered configured modded entity picks up', s.fixtures.modded.type === 'carryeverything_test:fixture_pig' && s.fixtures.modded.carried)
  })

  await run('door-interaction-and-fit-aware-traversal', async () => {
    await setup('door')
    await attach(A, 'door-rider')
    let s = await state()
    await A.move(s.actors.CarryA, { x: 3.7, y: 65, z: 0.5 })
    A.select(2)
    s = await state()
    A.lookAt(s.actors.CarryA, { x: 5, y: 65.5, z: 0.5 })
    A.clickBlock({ x: 5, y: 65, z: 0 }, 4, { x: 0, y: 0.5, z: 0.5 })
    s = await until(v => v.door.state.includes('open=true'), 'normal door use')
    await A.move(s.actors.CarryA, { x: 7, y: 65, z: 0.5 })
    s = await state()
    check('fitting scaled carrier and mob traverse an open door', s.actors.CarryA.x > 6 && s.fixtures['door-rider'].carried && s.fixtures['door-rider'].clear)
    await setup('door')
    await optIn()
    await attach(A, 'CarryB')
    s = await state()
    await A.move(s.actors.CarryA, { x: 3.7, y: 65, z: 0.5 })
    A.select(2)
    s = await state()
    A.lookAt(s.actors.CarryA, { x: 5, y: 65.5, z: 0.5 })
    A.clickBlock({ x: 5, y: 65, z: 0 }, 4, { x: 0, y: 0.5, z: 0.5 })
    await until(v => v.door.state.includes('open=true'), 'door opening for oversized tree')
    s = await state()
    await A.move(s.actors.CarryA, { x: 7, y: 65, z: 0.5 })
    s = await state()
    check('oversized tree stops before unsafe ceiling', s.actors.CarryA.x < 5 && s.actors.CarryB.carried && s.actors.CarryB.clear && s.actors.CarryB.health >= 20)
    A.command('carry drop all')
    s = await until(v => !v.actors.CarryB.carried && v.actors.CarryB.safeGround, 'safe drop at blocked doorway')
    await A.move(s.actors.CarryA, { x: 7, y: 65, z: 0.5 })
    s = await state()
    check('root can continue after safe drop', s.actors.CarryA.x > 6)
  })

  await run('crouch-clearance-rollback-preserves-pose-and-branch', async () => {
    await setup('crouch-clearance')
    A.send('entity_action', { entityId: A.id, actionId: 'start_sneaking', jumpBoost: 0 })
    let s = await until(v => v.actors.CarryA.pose === 'CROUCHING' && v.actors.CarryA.shift, 'normal crouch input')
    await A.move(s.actors.CarryA, { x: 0.5, y: 65, z: 0.5 })
    await attach(A, 'crouch-rider', 'hand')
    s = await state()
    check('crouching carrier and hand passenger fit low ceiling', s.actors.CarryA.height <= 1.5 && s.actors.CarryA.clear && s.fixtures['crouch-rider'].clear)
    await A.move(s.actors.CarryA, { x: 2.5, y: 65, z: 0.5 })
    s = await state()
    check('passenger clearance stops root before its own body reaches wall', s.actors.CarryA.x < 2.2 && s.actors.CarryA.x > 1)
    check('rollback preserves crouch and live hand branch', s.actors.CarryA.pose === 'CROUCHING' && s.actors.CarryA.shift && s.edgeCount === 1 && s.fixtures['crouch-rider'].carried)
    check('both bodies remain clear and healthy after correction', s.actors.CarryA.clear && s.fixtures['crouch-rider'].clear && s.actors.CarryA.health >= 20)
    A.command('carry drop all')
    s = await until(v => v.edgeCount === 0 && v.liveSeatEntities === 0, 'drop clears low-ceiling hand seat')
    await A.move(s.actors.CarryA, { x: -2.5, y: 65, z: 0.5 })
    A.send('entity_action', { entityId: A.id, actionId: 'stop_sneaking', jumpBoost: 0 })
    s = await until(v => v.actors.CarryA.pose === 'STANDING' && !v.actors.CarryA.shift, 'player stands normally after leaving ceiling')
    check('player is not stuck in a pose after drop', s.actors.CarryA.clear && s.actors.CarryA.health >= 20)
  })

  await run('normal-sneak-dismount-and-command-drop', async () => {
    await tree('logout')
    C.send('steer_vehicle', { sideways: 0, forward: 0, jump: 2 })
    C.send('entity_action', { entityId: C.id, actionId: 'start_sneaking', jumpBoost: 0 })
    let s = await until(v => !v.actors.CarryC.carried && !v.actors.CarryC.passenger && v.actors.CarryC.safeGround, 'normal sneak dismount')
    C.send('entity_action', { entityId: C.id, actionId: 'stop_sneaking', jumpBoost: 0 })
    check('dismounted player is alive on safe ground', s.actors.CarryC.health >= 20)
    A.command('carry drop all')
    s = await until(v => v.edgeCount === 0 && v.liveSeatEntities === 0, 'drop all clears live seats')
    check('drop all retains four players safely', Object.keys(s.actors).length === 4 && Object.values(s.actors).every(p => p.clear && !p.passenger))
  })

  await run('middle-player-logout-and-real-rejoin', async () => {
    let s = await tree('logout')
    const beforeUuid = s.actors.CarryB.uuid
    await B.disconnect()
    s = await until(v => !v.actors.CarryB && !v.actors.CarryC.carried && v.actors.CarryC.safeGround, 'middle logout grounds affected rider')
    check('unaffected shoulder branch remains valid', s.actors.CarryD.carrier === s.actors.CarryA.uuid)
    check('logout removes orphan seat entities', s.liveSeatEntities === s.edgeCount && s.edgeCount === 1)
    await B.connect()
    s = await until(v => v.actors.CarryB && v.actors.CarryB.logins >= 2 && !v.actors.CarryB.carried && !v.actors.CarryB.passenger && v.actors.CarryB.safeGround, 'same player safely rejoins')
    check('rejoin preserves identity without duplicated player', s.actors.CarryB.uuid === beforeUuid && Object.keys(s.actors).length === 4)
  })

  await run('leaf-passenger-logout-and-real-rejoin', async () => {
    let s = await tree('logout')
    const beforeUuid = s.actors.CarryC.uuid
    const beforeLogins = s.actors.CarryC.logins
    const remainingRiders = [s.actors.CarryB.uuid, s.actors.CarryD.uuid].sort()
    await C.disconnect()
    s = await until(v => !v.actors.CarryC && v.edgeCount === 2 && v.liveSeatEntities === 2,
      'leaf logout removes only its own carry seat')
    check('parent and sibling branch retain original seating', s.actors.CarryB.carrier === s.actors.CarryA.uuid && s.actors.CarryD.carrier === s.actors.CarryA.uuid && JSON.stringify([...s.actualSeatRiderUuids].sort()) === JSON.stringify(remainingRiders))
    await C.connect()
    s = await until(v => v.actors.CarryC && v.actors.CarryC.logins > beforeLogins && !v.actors.CarryC.carried && !v.actors.CarryC.passenger && v.actors.CarryC.safeGround,
      'same leaf passenger rejoins on safe ground')
    check('leaf rejoin preserves identity and does not recreate stale seats', s.actors.CarryC.uuid === beforeUuid && s.actors.CarryC.alive && s.actors.CarryC.health >= 20 && s.edgeCount === 2 && s.actualSeatedRiders === 2 && Object.keys(s.actors).length === 4)
  })

  await run('loaded-chunk-boundary-preserves-tree-and-seats', async () => {
    let s = await tree('chunk-boundary')
    const seats = JSON.stringify(s.actualSeatEntityUuids)
    const riders = JSON.stringify(s.actualSeatRiderUuids)
    const members = ['CarryA', 'CarryB', 'CarryC', 'CarryD']
    check('fixture begins in the original loaded chunk', members.every(name => Math.floor(s.actors[name].x / 16) === 0))
    await A.move(s.actors.CarryA, { x: 18.5, y: 65, z: 0.5 })
    s = await until(v => members.every(name => Math.floor(v.actors[name].x / 16) === 1), 'normal movement carries all four members across x16')
    check('chunk crossing preserves the exact live seat and rider identities', s.edgeCount === 3 && s.liveSeatEntities === 3 && JSON.stringify(s.actualSeatEntityUuids) === seats && JSON.stringify(s.actualSeatRiderUuids) === riders && s.duplicateSeatPassengerOccurrences === 0)
    check('members remain clear and healthy across the boundary', members.every(name => s.actors[name].clear && s.actors[name].alive && s.actors[name].health >= 20))
    await A.move(s.actors.CarryA, { x: 14.5, y: 65, z: 0.5 })
    s = await until(v => members.every(name => Math.floor(v.actors[name].x / 16) === 0), 'normal movement returns the intact tree across x16')
    check('return crossing retains the original tree', s.edgeCount === 3 && JSON.stringify(s.actualSeatEntityUuids) === seats && JSON.stringify(s.actualSeatRiderUuids) === riders)
  })

  await run('root-player-logout-and-real-rejoin', async () => {
    await tree('logout')
    await A.disconnect()
    let s = await until(v => !v.actors.CarryA && v.edgeCount === 0 && ['CarryB', 'CarryC', 'CarryD'].every(n => v.actors[n] && v.actors[n].safeGround && !v.actors[n].passenger), 'root logout grounds all riders')
    check('root logout leaves no live carry seats', s.liveSeatEntities === 0)
    await A.connect()
    s = await until(v => v.actors.CarryA && !v.actors.CarryA.carried && v.actors.CarryA.safeGround, 'root rejoins safely')
    check('all four players remain after root rejoin', Object.keys(s.actors).length === 4)
  })

  await run('middle-player-death-and-respawn', async () => {
    await tree('death')
    await rcon.command('kill CarryB')
    let s = await until(v => v.actors.CarryB && !v.actors.CarryB.alive && !v.actors.CarryC.carried && v.actors.CarryC.safeGround, 'middle death cleans affected branch')
    check('child survives carrier death', s.actors.CarryC.alive && s.actors.CarryC.health >= 20)
    B.send('client_command', { actionId: 'perform_respawn' })
    s = await until(v => v.actors.CarryB && v.actors.CarryB.alive && !v.actors.CarryB.passenger, 'real respawn request')
    check('respawn does not reconstruct stale seats', !s.actors.CarryB.carried && s.liveSeatEntities === s.edgeCount)
  })

  await run('whole-tree-nether-roundtrip-and-drop', async () => {
    let s = await tree('portal', false)
    await A.move(s.actors.CarryA, { x: 12.5, y: 65, z: 0.5 })
    s = await until(v => ['CarryA', 'CarryB', 'CarryC'].every(n => v.actors[n].dimension === 'minecraft:the_nether'), 'whole tree enters Nether through real portal', 25000)
    check('Nether preserves both seat edges', s.edgeCount === 2 && s.actors.CarryB.carrier === s.actors.CarryA.uuid && s.actors.CarryC.carrier === s.actors.CarryB.uuid)
    check('all traveled actors receive actual dimension packets', A.respawns > 0 && B.respawns > 0 && C.respawns > 0)
    check('unattached fourth player stays in Overworld', s.actors.CarryD.dimension === 'minecraft:overworld')
    await A.move(s.actors.CarryA, { x: 5.5, y: s.actors.CarryA.y, z: 0.5 })
    await ticks(320)
    s = await state()
    await A.move(s.actors.CarryA, { x: 2.5, y: 65, z: 0.5 })
    s = await until(v => ['CarryA', 'CarryB', 'CarryC'].every(n => v.actors[n].dimension === 'minecraft:overworld'), 'whole tree returns through real portal', 25000)
    check('roundtrip preserves parent and hand seats', s.edgeCount === 2 && s.actors.CarryC.seat === 'HAND')
    A.command('carry drop all')
    s = await until(v => v.edgeCount === 0 && v.liveSeatEntities === 0 && ['CarryB', 'CarryC'].every(n => v.actors[n].safeGround && !v.actors[n].passenger), 'safe drop after return')
    check('all members remain in correct dimension after drop', ['CarryA', 'CarryB', 'CarryC'].every(n => s.actors[n].dimension === 'minecraft:overworld'))
  })

  await run('blocked-member-travel-keeps-tree-safe', async () => {
    let s = await tree('portal-blocked', false)
    const identities = ['CarryA', 'CarryB', 'CarryC'].map(name => s.actors[name].uuid)
    await A.move(s.actors.CarryA, { x: 12.5, y: 65, z: 0.5 })
    s = await until(v => v.denials.travel > 0, 'member travel event reaches denying protection', 25000)
    await ticks(20)
    s = await state()
    check('blocked member prevents a split across dimensions', ['CarryA', 'CarryB', 'CarryC'].every(n => s.actors[n].dimension === 'minecraft:overworld'))
    check('preflight denial safely grounds the affected tree', s.edgeCount === 0 && s.liveSeatEntities === 0 && ['CarryA', 'CarryB', 'CarryC'].every(n => s.actors[n].safeGround && !s.actors[n].passenger && s.actors[n].alive))
    check('preflight denial preserves all original identities', ['CarryA', 'CarryB', 'CarryC'].every((n, i) => s.actors[n].uuid === identities[i]))
    await fixture('deny travel false')
  })

  await run('late-member-travel-veto-rolls-back-partial-transfer', async () => {
    let s = await tree('portal-late-veto', false)
    const identities = ['CarryA', 'CarryB', 'CarryC'].map(name => s.actors[name].uuid)
    const beforeRespawns = { A: A.respawns, B: B.respawns, C: C.respawns }
    await A.move(s.actors.CarryA, { x: 12.5, y: 65, z: 0.5 })
    s = await until(v => v.denials.travel === 1 && v.memberNetherTravelAttempts === 2, 'actual second member travel event is vetoed', 25000)
    s = await until(v => v.edgeCount === 0 && v.liveSeatEntities === 0 && ['CarryA', 'CarryB', 'CarryC'].every(n => v.actors[n].dimension === 'minecraft:overworld' && v.actors[n].safeGround && !v.actors[n].passenger), 'partial trip rolls back and grounds all original members')
    // RCON can observe completed rollback before either TCP connection has
    // received its final respawn packet. Require both observations explicitly.
    s = await until(v => A.respawns - beforeRespawns.A >= 2 && B.respawns - beforeRespawns.B >= 2,
      'both transferred clients receive their outward and return dimension packets')
    check('root actually entered and returned across dimensions', A.respawns - beforeRespawns.A >= 2)
    check('earlier passenger actually entered and returned', B.respawns - beforeRespawns.B >= 2)
    check('vetoed passenger never left source dimension', C.respawns === beforeRespawns.C)
    check('rollback leaves all original players alive without duplicate seats', ['CarryA', 'CarryB', 'CarryC'].every((n, i) => s.actors[n].uuid === identities[i] && s.actors[n].alive && s.actors[n].health >= 20) && Object.keys(s.actors).length === 4)
  })

  await run('filled-chest-survival-pickup-and-exact-placement', async () => {
    await setup('block-chest')
    let s = await acquireBlock()
    const expected = s.expectedChest
    s = await attemptPlace()
    check('filled chest placed and source is empty', s.destination.block === 'minecraft:chest' && s.source.block === 'minecraft:air' && !s.actors.CarryA.heldBlock)
    check('all original chest item components survive', s.destination.fingerprint === expected, { expected, actual: s.destination.fingerprint })
  })

  for (const [stage, denial] of [['block-denied', 'pickup'], ['block-break-denied', 'break']]) {
    await run(stage + '-with-allowed-paired-control', async () => {
      await setup(stage)
      check('protection negative starts without old custody', !(await state()).actors.CarryA.heldBlock)
      await aimSource()
      await ticks(12)
      let s = await state()
      check('protection listener actually denied the action', s.denials[denial] > 0)
      check('denied source and original payload remain intact', s.source.block === 'minecraft:chest' && s.source.fingerprint === s.expectedChest && !s.actors.CarryA.heldBlock)
      await fixture('deny ' + denial + ' false')
      s = await acquireBlock()
      check('allowed paired control reaches actual custody', s.actors.CarryA.heldBlock && s.source.block === 'minecraft:air')
      s = await attemptPlace()
      check('paired control finishes with exact chest placement and empty custody', s.destination.block === 'minecraft:chest' && s.destination.fingerprint === s.expectedChest && !s.actors.CarryA.heldBlock)
    })
  }

  await run('denied-placement-preserves-custody-and-payload', async () => {
    await setup('block-place-denied')
    await acquireBlock()
    let s = await attemptPlace()
    check('placement hook rejects attempted placement', s.denials.place > 0)
    check('denied placement leaves empty target and held custody', s.destination.block === 'minecraft:air' && s.actors.CarryA.heldBlock)
    await fixture('deny place false')
    s = await attemptPlace()
    check('retry restores identical filled chest exactly once', s.destination.block === 'minecraft:chest' && s.destination.fingerprint === s.expectedChest && !s.actors.CarryA.heldBlock && s.source.block === 'minecraft:air')
  })

  await run('bedrock-and-wrong-tool-denial-and-obsidian-duration', async () => {
    await setup('block-bedrock')
    await aimSource()
    await ticks(10)
    let s = await state()
    check('Survival bedrock denied', s.source.block === 'minecraft:bedrock' && !s.actors.CarryA.heldBlock)
    await rcon.command('gamemode creative CarryA')
    await aimSource()
    await ticks(10)
    s = await state()
    check('Creative bedrock also denied', s.source.block === 'minecraft:bedrock' && !s.actors.CarryA.heldBlock)
    await setup('block-wrong-tool')
    await aimSource()
    await ticks(20)
    s = await state()
    check('wooden pickaxe cannot acquire obsidian', s.source.block === 'minecraft:obsidian' && !s.actors.CarryA.heldBlock)
    await setup('block-obsidian')
    const before = Date.now()
    s = await acquireBlock(18000)
    const duration = Date.now() - before
    check('correct tool requires substantive mining time', duration >= 7000, { durationMs: duration })
    check('correct tool eventually acquires obsidian', s.actors.CarryA.heldBlock && s.source.block === 'minecraft:air')
    s = await attemptPlace()
    check('obsidian acquisition finishes with placement and empty custody', s.destination.block === 'minecraft:obsidian' && !s.actors.CarryA.heldBlock)
  })

  await run('unproven-spawner-denied-even-in-creative', async () => {
    await setup('block-unknown-spawner')
    check('unproven spawner negative starts without previous cargo', !(await state()).actors.CarryA.heldBlock)
    const feedbackStart = A.actionBars.length
    await aimSource()
    await ticks(12)
    const s = await state()
    check('unproven/generated fixture spawner fails closed', s.source.block === 'minecraft:spawner' && !s.actors.CarryA.heldBlock)
    check('denial specifically requires verified player placement', A.actionBars.slice(feedbackStart).some(text => text.includes('Only verified player-placed ordinary spawners')), { feedback: A.actionBars.slice(feedbackStart) })
  })

  await run('player-placed-spawner-creative-gate-and-exact-payload', async () => {
    await setup('block-spawner-place')
    let s = await state()
    A.lookAt(s.actors.CarryA, { x: 2.5, y: 65, z: 0.5 })
    A.clickBlock({ x: 2, y: 64, z: 0 }, 1, { x: 0.5, y: 1, z: 0.5 })
    await until(v => v.source.block === 'minecraft:spawner', 'real Creative item placement creates provenance')
    await fixture('setup spawner-configure')
    await fixture('setup spawner-survival')
    await aimSource()
    await ticks(10)
    s = await state()
    check('Survival cannot pick up a known player spawner', s.source.block === 'minecraft:spawner' && !s.actors.CarryA.heldBlock)
    await fixture('setup spawner-creative')
    await fixture('deny pickup true')
    await aimSource()
    await ticks(10)
    s = await state()
    check('Creative spawner still obeys claim hook', s.denials.pickup > 0 && s.source.block === 'minecraft:spawner' && !s.actors.CarryA.heldBlock)
    await fixture('deny pickup false')
    s = await acquireBlock(5000)
    const expected = s.expectedSpawner
    await fixture('setup spawner-survival')
    s = await attemptPlace()
    check('mode switch to Survival cannot place held spawner', s.destination.block === 'minecraft:air' && s.actors.CarryA.heldBlock)
    await fixture('setup spawner-creative')
    s = await attemptPlace()
    check('Creative places the same spawner exactly once', s.destination.block === 'minecraft:spawner' && !s.actors.CarryA.heldBlock && s.source.block === 'minecraft:air')
    check('SpawnData and weighted SpawnPotentials survive', s.destination.fingerprint === expected, { expected, actual: s.destination.fingerprint })
  })

  await run('100-live-entities-admin-entry-cap-cycle-and-tick-cost', async () => {
    let s = await setup('stress')
    const ids = s.stressEntities
    check('102 actual registered fixture mobs exist', ids.length === 102 && s.liveStressEntities === 102)
    await ticks(120)
    s = await state()
    const serverBaseline = s.serverMetrics
    const serverPhaseBaseline = s.serverPhaseMetrics
    check('vanilla timing-ring baseline is sampled with the same idle mob population', serverBaseline.sampleTicks > 0 && s.edgeCount === 0, { serverBaseline })
    check('inclusive server phase timing has actual idle samples', serverPhaseBaseline.sampleTicks > 0 && serverPhaseBaseline.totalObservedTicks > 0 && serverPhaseBaseline.lastCompletedServerTick >= 0, { serverPhaseBaseline })
    for (let i = 99; i >= 0; i--) {
      A.command('carry seatmob ' + ids[i] + ' ' + ids[i + 1] + ' head')
      await ticks(2)
      if (i % 10 === 0) {
        s = await state()
        check('live tree expands through admin command to ' + (100 - i) + ' edges', s.edgeCount === 100 - i, { actual: s.edgeCount })
      }
    }
    s = await state()
    check('100 carried entities are alive and seated', s.edgeCount === 100 && s.liveSeatEntities === 100 && s.liveStressEntities === 102)
    A.command('carry seatmob ' + ids[1] + ' ' + ids[0] + ' hand')
    await ticks(4)
    s = await state()
    check('live cycle attempt does not mutate tree', s.edgeCount === 100 && s.liveSeatEntities === 100)
    A.command('carry seatmob ' + ids[101] + ' ' + ids[0] + ' head')
    await ticks(4)
    s = await state()
    check('101st carried member exceeds configured hard cap', s.edgeCount === 100 && s.liveSeatEntities === 100)
    await fixture('metrics-reset')
    await ticks(200)
    s = await state()
    check('live carry ticking measured over sustained interval', s.metrics.measuredTicks >= 150 && s.metrics.activeEdges === 100, { metrics: s.metrics })
    check('mean carry work stays below one 20 TPS tick budget', s.metrics.meanTickMicros < 50000, { metrics: s.metrics })
    check('vanilla timing ring is observed during sustained 100-entity carry', s.serverMetrics.sampleTicks > 0, { serverMetrics: s.serverMetrics })
    check('inclusive server phase timing advances during actual 100-entity carry', s.serverPhaseMetrics.sampleTicks > 0
      && s.serverPhaseMetrics.totalObservedTicks > serverPhaseBaseline.totalObservedTicks
      && s.serverPhaseMetrics.lastCompletedServerTick > serverPhaseBaseline.lastCompletedServerTick,
      { before: serverPhaseBaseline, after: s.serverPhaseMetrics })
    report.liveEntityStress = { carried: 100, totalFixtureMobs: 102, realPlayerConnections: 4, metrics: s.metrics,
      wholeServerBaseline: serverBaseline, wholeServerCarrying: s.serverMetrics,
      serverPhaseBaseline, serverPhaseCarrying: s.serverPhaseMetrics }
    await setup('reset')
    s = await until(v => v.edgeCount === 0 && v.liveSeatEntities === 0, 'stress cleanup removes every carry seat')
    check('stress cleanup preserves the four connected players', Object.keys(s.actors).length === 4)
  })

  // Preserve this world and custody journal after every other standalone test.
  // The Python launcher performs an ordinary server stop and a fresh process
  // launch. The resume phase reconnects without calling fixture setup/reset.
  // Ordinary assertion failures remain failures but do not suppress this
  // independent lifecycle proof while the server and connections are healthy.
  await run('held-chest-persisted-before-normal-restart', async () => {
    await setup('block-chest')
    const s = await acquireBlock()
    check('restart checkpoint owns exactly one removed filled chest', s.actors.CarryA.heldBlock && s.source.block === 'minecraft:air' && s.destination.block === 'minecraft:air')
    const checkpoint = {
      serverSessionId: s.serverSessionId, playerUuid: s.actors.CarryA.uuid,
      expectedChest: s.expectedChest, created: new Date().toISOString()
    }
    fs.writeFileSync(path.join(evidence, 'restart-checkpoint.json'), JSON.stringify(checkpoint, null, 2))
    report.restartProof = { completed: false, checkpoint }
  })
}

;(async () => {
  try {
    await main()
  } catch (error) {
    report.fatalError = error.stack || error.toString()
    process.stderr.write(report.fatalError + '\n')
  } finally {
    const disconnected = await Promise.allSettled(Object.values(actors).map(actor => actor.finish()))
    for (const result of disconnected) {
      if (result.status === 'rejected') failInfrastructure('Protocol-client cleanup failed: ' + result.reason, result.reason)
    }
    try { await rcon.close() } catch (error) { failInfrastructure('RCON cleanup failed: ' + error.message, error) }
    let packetLogFinished = false
    try {
      const completed = streamFinished(packets)
      packets.end()
      await completed
      packetLogFinished = true
    } catch (error) {
      failInfrastructure('Packet evidence did not finish: ' + error.message, error)
    }
    if (infrastructureFailure && !report.fatalError) report.fatalError = infrastructureFailure.stack || infrastructureFailure.toString()
    report.teardown = {
      clientEnds: Object.fromEntries(Object.values(actors).map(actor => [actor.name,
        { created: !!actor.client, expected: actor.expectedEnd, disconnected: actor.disconnected,
          socketClosed: actor.socketClosed === true }])),
      rconClosed: !rcon.socket || rcon.socket.closed === true,
      packetLogFinished
    }
    report.finished = new Date().toISOString()
    report.sentPackets = sentPackets
    report.receivedPackets = receivedPackets
    if (ftbMode) report.ftbProtocolState = Object.fromEntries(Object.values(actors).map(actor => [actor.name, actor.client?.ftbState || null]))
    report.status = report.fatalError || report.tests.some(test => test.status !== 'passed') ? 'failed' : 'passed'
    report.coverage = { passed: report.tests.filter(test => test.status === 'passed').length, failed: report.tests.filter(test => test.status === 'failed').length }
    fs.writeFileSync(path.join(evidence, 'report.json'), JSON.stringify(report, null, 2))
    process.exitCode = report.status === 'passed' ? 0 : 1
    setTimeout(() => process.exit(process.exitCode), 1000).unref()
  }
})()
