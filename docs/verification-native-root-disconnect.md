# Native root-carrier disconnect on the exact alpha.2 JAR

**Passed:** the single native root-disconnect/reconnect case, six checks and
three original PNGs, on the unchanged alpha.2 archive. The native job
[143999494499](https://github.com/WeepingAngeIs/zCarrryeverything/actions/runs/47032193275/job/143999494499)
passed in [run 47032193275](https://github.com/WeepingAngeIs/zCarrryeverything/actions/runs/47032193275)
at fixture commit `ff9c432f6da12ca4f3af6d9af05609affc177a83`.
The complete workflow succeeded. All eight unrelated gameplay jobs were skipped.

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

| Observed checkpoint | Result |
| --- | --- |
| Native setup | Three actual riders, seats and graph edges, zero duplicates; two real players and two original pigs |
| Root offline | B remains connected, standing on safe Overworld ground at health 20; both pigs at health 10; all carry counts zero |
| Passenger input while root offline | B walks 3.449989930114064 blocks with native movement input |
| Root reconnect | Same client process, second server login and new rendered frames; B has one login and zero logouts throughout |
| Independent root walking | A walks 2.932816300683299 blocks; B stays in place; all original members retained and zero seats/edges |

The independent observer recorded 315 completed server Post ticks, zero block
collision, hazard or noPhysics ticks, and minimum health 20/20/10/10. Collision
checks use the recorded 0.002-block contact tolerance. Native views match at
settled checkpoints; this does not exclude every transient predicted frame.
B's rendered-world count increased from 154 before logout to 198 at grounded
recovery. A's reconnect check advanced its count from 179 to 222 in the same
client process. Both clients quit normally and the dedicated server stopped
normally, all with exit code zero.

All three JVM proofs are valid with no errors. Actual production class and
resource origins match the original JAR, with the exact Minecraft, NeoForge,
Java, Carry On and OPAC pins above. The preparation task graph contains only
fixture/native-launch preparation; no production compile or JAR task ran.

### Original evidence

The [original native artifact 15684685270](https://github.com/WeepingAngeIs/zCarrryeverything/actions/runs/47032193275/artifacts/15684685270)
is 915,949 bytes, SHA-256
`a579b62db3f2e2bc19712b2f67f7a02b3d575f0daba193b2ffb82362ebe81598`.
The raw `client-evidence/report.json` is 783,504 bytes, SHA-256
`ee6dfd392ae82b1e1efbeeda2952b90d714ea58cd8e5f2215318446aa522b9f1`.

| Original PNG | Bytes | Connected players | SHA-256 |
| --- | ---: | ---: | --- |
| `CarryB-native-root-disconnect-before.png` | 203,514 | 2 | `5f56e013b35e05e62f9d443d947936f1f7e60d59edae6f07ab7170ae61ddd5fb` |
| `CarryB-native-root-offline-passenger-grounded.png` | 167,309 | 1 | `4ef341ea4e3991cf7d70f2df2b9b9446fee281957e47ac96c44aef3834ae5236` |
| `CarryB-native-root-rejoined-all-grounded.png` | 148,180 | 2 | `e7356f2ef1b65e62d2b13b5f20569b5c17e4d2900d67cca7ade3438a0f2c8af5` |

All three are unedited 800 x 600 native framebuffer captures, visually
inspected. The first shows the assembled player/nested/hand arrangement. The
second shows B standing on the real floor after A leaves, without the black
void or seated pose. The third is B's view after A rejoins: B and floor remain
visible, while A is outside the camera frame and one pig is partly clipped by
the image edge. Bodies may overlap or be outside a frame; exact preservation
and reconnect results come from the matching server/client UUID observations,
not counting silhouettes in the PNG. No successful gameplay was rerun to
reframe a capture.

The first [consolidated artifact 15685105240](https://github.com/WeepingAngeIs/zCarrryeverything/actions/runs/47032193275/artifacts/15685105240)
is 27,036,423 bytes, SHA-256
`032c7ee6b7e018189c15b2f4a0a052f05860858beae144554a983e0dae74ad21`.
Its index has zero evidence errors, eleven exact selected components,
45 PNGs, 16 reports and 32 runtime-proof files. All 40 previous PNG identities
are unchanged; additions are these three passing-run captures and two separately
labeled captures from the failed reader attempt. Counts include historical and
failed evidence and must not be described as 45 new or passing screenshots.
The raw passing and failed reports are byte-for-byte unchanged. A final
evidence-only packaging run records its own identity and reuses those exact
original artifacts without launching another game.

### Preserved first attempt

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
