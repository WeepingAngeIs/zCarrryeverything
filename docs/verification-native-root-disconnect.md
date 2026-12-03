# Native root-carrier disconnect on the exact alpha.2 JAR

## Why this single case

At branch head `4432b1727031cae300fee44ccfb8ded45b5fa6cf`, all existing Actions
runs were complete and the repository had no open assigned issue. Exact-candidate
native evidence already covers drop, self-dismount, seated handoff and middle
carrier logout/reconnect. Root-carrier logout had protocol-client coverage, but
not an original native view of a continuously connected player passenger.

The exact effective `origins_fantasy:fae` profile, including current overrides,
and confirmed hosted-use permission for the exact Origins Fantasy provider are
still unavailable. Public identity/configuration inspection does not establish
those inputs. No synthetic size result or actual Fae pass is substituted.

## Fixed candidate and runtime

- `carryeverything-0.1.0-alpha.2-neoforge-21.1.249.jar`, 341,707 bytes.
- SHA-256 `e6b91b080ef8146687951995bf33001518908cb8eb5b2524a8c8c8e3d996d1bf`.
- Production commit `765ea66cd8592478d16d2516a743ac5fe937e0b8`,
  [original run 46604172027](https://github.com/WeepingAngeIs/zCarrryeverything/actions/runs/46604172027),
  [JAR artifact 15465561786](https://github.com/WeepingAngeIs/zCarrryeverything/actions/runs/46604172027/artifacts/15465561786).
- Minecraft 1.21.1, NeoForge 21.1.249, Temurin Java 21.0.13.1+2-LTS,
  Carry On descriptor 2.2.6 (file 2.2.6.13), OPAC 0.33.0.

The original archive is downloaded with its pinned receipt. All three actual
JVMs must prove the loaded archive, resources, dependencies and Java version.
Only the fixture may be compiled; production compilation and packaging are
forbidden in this verification task. Production sources, Java fixture sources,
dependency pins and build wiring are unchanged.

## Gameplay path and observations

Reuse the already approved `real-client-branch` disposable fixture: two normal
Survival players and two adult vanilla pigs with AI disabled. The existing
fixture prepares terrain, positions and items only. Every attachment uses the
actual native glove interaction: A HEAD -> B HEAD -> nested pig, plus A HAND ->
the other pig. No carry graph is directly seeded.

A closes its native connection. B must remain continuously connected while B
and both original pigs reach safe ground with zero graph edges, actual seat
entities, riders or duplicate passenger membership. B must keep rendering the
world, have no vehicle or seated pose, and walk with native movement input.
A then rejoins through Minecraft's ordinary native connection screen in the
same client process. Both players must remain grounded and unseated, and A's
native walking must not drag B. All original UUIDs are retained exactly once.

The existing independent server observer checks completed Post ticks for body
collisions (0.002-block contact tolerance), hazards, noPhysics and minimum
health. Native bodies are compared at settled observations and original PNG
captures, not every predicted client frame. Original capture metadata records
actual connected-player count: only B is connected during the offline image.

## Result

Pending the dedicated `rendered_root_disconnect` job. The raw report and
original screenshots from its actual run are authoritative; this prepared
checkpoint does not claim a pass.

The first native attempt, [run 47031493235](https://github.com/WeepingAngeIs/zCarrryeverything/actions/runs/47031493235),
stopped with a reader `KeyError: tree` after the root disconnected. The fixture
intentionally omits the root-specific tree summary while CarryA is offline.
The raw observation already had zero global manager edges, zero independently
counted seats/riders, a grounded standing passenger at health 20 and both pigs
at health 10. This partial observation is not a completed case pass.

The reader now accepts that missing summary only when CarryA is absent and all
global edge and independent seat/rider counts are zero. It does not insert a
synthetic tree into the report. The original failed artifact `15684216695`
(653,011 bytes, SHA-256
`cd64a97d08b8a2801218c950063f8957d12fff5f9f864b2852f0e806c71649b2`)
and its original screenshots are retained separately. Only this unfinished
case is retried; the production JAR is unchanged.

## Boundaries

This is one ordinary disconnect/reconnect case. It does not assess network
timeout, abrupt process failure or the audible pop (the hosted clients are
muted). Actual Fae and full Unyielding remain unverified. No completed doorway,
middle logout, drop, self-dismount, handoff, scale, house, claim, portal or stress
suite is replayed. Earlier originals retain their own run, commit and scope in
the consolidated artifact. No live/TEST/PC changes, install, paid runner,
repository exposure, merge or release are part of this task.
