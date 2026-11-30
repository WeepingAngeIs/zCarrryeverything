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
fs.mkdirSync(evidence, { recursive: true })
const packets = fs.createWriteStream(path.join(evidence, 'packets.ndjson'))
const report = {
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
  profile: ftbMode ? 'actual-ftb-claims' : 'standalone',
  opaquePackets: ['play.toClient.declare_recipes'],
  tests: [],
  limitations: [
    'Protocol clients exercise real login and server packet handling, but do not render Minecraft.',
    'Actual Fae/Origins and third-party protection/dungeon artifacts were not supplied in this repository.',
    '100-live-entity stress uses stationary registered test mobs and production admin seatmob commands, not 100 players.'
  ]
}
let currentTest = null
let sentPackets = 0
let receivedPackets = 0
let infrastructureFailure = null
class InfrastructureError extends Error {}
function failInfrastructure (message, cause) {
  const error = new InfrastructureError(message, cause ? { cause } : undefined)
  infrastructureFailure ||= error
  return error
}
function requireInfrastructure () {
  if (infrastructureFailure) throw infrastructureFailure
}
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

  close () { this.expectedClose = true; this.socket?.end() }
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
    this.respawns = 0
    this.expectedEnd = false
    this.disconnected = false
  }

  async connect () {
    this.expectedEnd = false
    this.disconnected = false
    this.failure = null
    this.client = protocol.createClient({
      host, port, username: this.name, auth: 'offline', version: '1.21.1',
      Client: StrictClient, customPackets,
      disableChatSigning: true,
      clientSettings: { viewDistance: 3 }
    })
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
    sentPackets++
    if (record) log('sent', { actor: this.name, packet, data })
    this.client.write(packet, data)
  }

  command (command) { this.send('chat_command', { command }) }
  select (slot) { this.send('held_item_slot', { slotId: slot }) }
  interact (entityId) { this.send('use_entity', { target: entityId, mouse: 0, hand: 0, sneaking: false }) }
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

async function aimSource () {
  const s = await state()
  A.lookAt(s.actors.CarryA, { x: 2, y: 65.5, z: 0.5 })
  await ticks(2)
  A.clickBlock({ x: 2, y: 65, z: 0 }, 4, { x: 0, y: 0.5, z: 0.5 })
}

async function acquireBlock (timeout = 12000) {
  await aimSource()
  await ticks(2)
  let s = await state()
  check('block pickup is not instantaneous', !s.actors.CarryA.heldBlock && s.source.block !== 'minecraft:air', { source: s.source.block })
  s = await until(v => v.actors.CarryA.heldBlock && v.source.block === 'minecraft:air', 'mining-duration block acquisition', timeout)
  return s
}

async function attemptPlace () {
  let s = await state()
  await A.move(s.actors.CarryA, { x: 3.5, y: 65, z: 0.5 })
  s = await state()
  A.lookAt(s.actors.CarryA, { x: 4.5, y: 65, z: 0.5 })
  await ticks(2)
  A.clickBlock({ x: 4, y: 64, z: 0 }, 1, { x: 0.5, y: 1, z: 0.5 })
  await ticks(5)
  return state()
}

async function actualFtbClaims () {
  report.limitations = report.limitations.filter(line => !line.includes('third-party protection'))
  report.limitations.push('The FTB profile tests actual installed FTB Chunks/Teams server permissions with real protocol clients; its graphical interfaces and other claim mods are not tested.')
  await run('actual-ftb-owner-and-unallied-pickup-paired-controls', async () => {
    await setup('block-chest')
    let s = await state()
    check('actual FTB provider is installed and query is ready', !!s.ftb && s.ftb.players.CarryA.source.ready, { ftb: s.ftb })
    check('fresh source chunk starts unclaimed', !s.ftb.players.CarryA.source.claimed)
    check('unallied player can edit unclaimed land before claim', s.ftb.players.CarryB.source.blockEditAllowed && s.ftb.players.CarryB.source.blockInteractAllowed)
    A.command('ftbteams party create CarryTest')
    await ticks(12)
    A.command('ftbchunks claim')
    s = await until(v => v.ftb?.players.CarryA.source.claimed && v.ftb.players.CarryA.source.ownerId === v.actors.CarryA.uuid, 'actual owner claim command', 12000)
    const owner = s.ftb.players.CarryA.source, stranger = s.ftb.players.CarryB.source
    check('owner permission is positive without admin bypass', owner.actorMember && owner.blockEditAllowed && owner.blockInteractAllowed && !owner.bypassProtection, { owner })
    check('unallied player is denied by the real claim', !stranger.actorMember && !stranger.actorAlly && !stranger.blockEditAllowed && !stranger.bypassProtection, { stranger })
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
    let s = await state()
    const policy = s.ftb.players.CarryB
    check('source is editable unclaimed land', policy.outsideSource.ready && !policy.outsideSource.claimed && policy.outsideSource.blockEditAllowed)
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
    A.command('ftbteams party invite CarryB')
    await ticks(10)
    B.command('ftbteams party join CarryTest')
    s = await until(v => v.ftb.players.CarryB.claimedDestination.actorMember && v.ftb.players.CarryB.claimedDestination.blockEditAllowed, 'real invite and party join changes member rights', 12000)
    check('member positive control retains normal protection settings', !s.ftb.players.CarryB.claimedDestination.bypassProtection)
    B.lookAt(s.actors.CarryB, { x: 0.5, y: 65, z: 3.5 })
    B.clickBlock({ x: 0, y: 64, z: 3 }, 1, { x: 0.5, y: 1, z: 0.5 })
    s = await until(v => v.claimedDestination.block === 'minecraft:chest' && !v.actors.CarryB.heldBlock, 'authorized member places its retained chest')
    check('same filled chest survives denied-then-authorized placement', s.claimedDestination.fingerprint === s.expectedChest && s.outsideSource.block === 'minecraft:air')
    report.actualClaimMember = s.ftb.players.CarryB.claimedDestination
  })
  report.thirdPartyClaimModsTested = report.tests.every(test => test.status === 'passed')
}

async function main () {
  await rcon.connect()
  await Promise.all(Object.values(actors).map(actor => actor.connect()))
  await rcon.command('op CarryA')
  const initial = await state()
  report.initialPlayers = initial.actors
  report.realTcpClients = Object.keys(initial.actors).length
  if (Object.keys(initial.actors).length !== 4 || !Object.values(initial.actors).every(p => p.realPlayer)) {
    throw new Error('The harness did not establish four real ServerPlayers')
  }
  if (ftbMode) {
    await actualFtbClaims()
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
    check('server sends passenger synchronization', Object.values(actors).some(a => a.mountPackets.some(p => p.passengers.includes(s.actors.CarryD.id))))
  })

  await run('nested-head-shoulder-hands-and-scaled-geometry', async () => {
    let s = await tree()
    check('three real player edges form branching tree', s.edgeCount === 3)
    check('small scale carrier holds taller player', s.actors.CarryA.scale === 0.5 && s.actors.CarryB.scale === 1.25 && s.actors.CarryB.carrier === s.actors.CarryA.uuid)
    check('head player holds another player in hands', s.actors.CarryC.carrier === s.actors.CarryB.uuid && s.actors.CarryC.seat === 'HAND')
    check('optional shoulder is an independent branch', s.actors.CarryD.carrier === s.actors.CarryA.uuid && s.actors.CarryD.seat === 'LEFT_SHOULDER')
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
    B.send('block_dig', { status: 0, location: s.minePosition, face: 4, sequence: ++B.sequence })
    await ticks(16)
    B.send('block_dig', { status: 2, location: s.minePosition, face: 4, sequence: ++B.sequence })
    s = await until(v => v.mine.block === 'minecraft:air', 'seated survival mining', 5000)
    check('reachable block breaks through dig packets', s.actors.CarryB.carried && s.actors.CarryC.carried)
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
    await A.move(s.actors.CarryA, { x: 12.5, y: 65, z: 0.5 })
    s = await until(v => v.denials.travel > 0, 'member travel event reaches denying protection', 25000)
    await ticks(20)
    s = await state()
    check('blocked member prevents a split across dimensions', ['CarryA', 'CarryB', 'CarryC'].every(n => s.actors[n].dimension === 'minecraft:overworld'))
    check('blocked attempt leaves a valid safe tree', s.edgeCount === 2 && s.liveSeatEntities === 2 && ['CarryA', 'CarryB', 'CarryC'].every(n => s.actors[n].clear && s.actors[n].alive))
    await fixture('deny travel false')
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
      await aimSource()
      await ticks(12)
      let s = await state()
      check('protection listener actually denied the action', s.denials[denial] > 0)
      check('denied source and original payload remain intact', s.source.block === 'minecraft:chest' && s.source.fingerprint === s.expectedChest && !s.actors.CarryA.heldBlock)
      await fixture('deny ' + denial + ' false')
      s = await acquireBlock()
      check('allowed paired control reaches actual custody', s.actors.CarryA.heldBlock && s.source.block === 'minecraft:air')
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
  })

  await run('unproven-spawner-denied-even-in-creative', async () => {
    await setup('block-unknown-spawner')
    await aimSource()
    await ticks(12)
    const s = await state()
    check('unproven/generated fixture spawner fails closed', s.source.block === 'minecraft:spawner' && !s.actors.CarryA.heldBlock)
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
    report.liveEntityStress = { carried: 100, totalFixtureMobs: 102, realPlayerConnections: 4, metrics: s.metrics }
    await setup('reset')
    s = await until(v => v.edgeCount === 0 && v.liveSeatEntities === 0, 'stress cleanup removes every carry seat')
    check('stress cleanup preserves the four connected players', Object.keys(s.actors).length === 4)
  })
}

;(async () => {
  try {
    await main()
  } catch (error) {
    report.fatalError = error.stack || error.toString()
    process.stderr.write(report.fatalError + '\n')
  } finally {
    for (const actor of Object.values(actors)) {
      actor.expectedEnd = true
      clearInterval(actor.heartbeat)
      if (actor.client && !actor.disconnected) actor.client.end('CI complete')
    }
    rcon.close()
    report.finished = new Date().toISOString()
    report.sentPackets = sentPackets
    report.receivedPackets = receivedPackets
    report.status = report.fatalError || report.tests.some(test => test.status !== 'passed') ? 'failed' : 'passed'
    report.coverage = { passed: report.tests.filter(test => test.status === 'passed').length, failed: report.tests.filter(test => test.status === 'failed').length }
    fs.writeFileSync(path.join(evidence, 'report.json'), JSON.stringify(report, null, 2))
    packets.end()
    process.exitCode = report.status === 'passed' ? 0 : 1
    setTimeout(() => process.exit(process.exitCode), 1000).unref()
  }
})()
