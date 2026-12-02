# Independent normal-size native branch: eight checks passed

This narrow follow-up used two actual normal-size Minecraft clients and two
vanilla pigs in a disposable hosted fixture. It does not repeat the completed
[controlled-scale result](verification-controlled-size.md). The effective Fae
profile and provider hosting permission remain unavailable; see the preserved
[public input audit](fae-input-audit.md). No new private input is included.

## Exact production input

- JAR: carryeverything-0.1.0-alpha.2-neoforge-21.1.249.jar
- Bytes: 341,707
- SHA-256: e6b91b080ef8146687951995bf33001518908cb8eb5b2524a8c8c8e3d996d1bf
- Production commit: 765ea66cd8592478d16d2516a743ac5fe937e0b8
- Original [build run 46604172027](https://github.com/WeepingAngeIs/zCarrryeverything/actions/runs/46604172027)
  and [artifact 15465561786](https://github.com/WeepingAngeIs/zCarrryeverything/actions/runs/46604172027/artifacts/15465561786).

The original artifact was downloaded and verified unchanged. Only the separate
test fixture was compiled; the recorded Gradle task graph contains no production
compile or packaging task. All three running JVMs observed the original JAR, Minecraft
1.21.1, NeoForge 21.1.249, Java 21.0.13.1+2-LTS, Carry On loaded version 2.2.6
(release file 2.2.6.13), and Open Parties and Claims 0.33.0 with the existing
pinned dependency hashes. Runtime proofs also verify production class/resource
origins in that archive, independently of declared dependency versions.

## Actual hosted result

The native job [143295875913](https://github.com/WeepingAngeIs/zCarrryeverything/actions/runs/46833424217/job/143295875913)
passed in [run 46833424217](https://github.com/WeepingAngeIs/zCarrryeverything/actions/runs/46833424217),
fixture commit `22c5ae69aebf4d72d9fc852d179eedcec68ab014`.
Its [original artifact 15581730754](https://github.com/WeepingAngeIs/zCarrryeverything/actions/runs/46833424217/artifacts/15581730754)
is 1,330,811 bytes, SHA-256
`9e823fc5c82b5da84284ba1907760de1eca1f38525a22d96671ab9c4ac8c0f2d`.
Both native clients and the dedicated server subsequently exited normally with
code 0. The other gameplay jobs, including controlled size, were skipped.

| Case | Observed evidence | Result |
| --- | --- | --- |
| Exact runtime | Original alpha.2 JAR and exact loaded versions proved inside the server and both client JVMs | Passed |
| Native tree creation | Root seats a second player; seated player seats a pig; root simultaneously holds another pig, all through native glove interactions | Passed |
| Full-tree passage | All four actual bodies cross a one-wide, five-high opening under native movement | Passed |
| Lower clearance | A one-wide, three-high lintel stops the too-tall members with all three carry edges retained | Passed |
| Middle-carrier logout | Native disconnect removes the middle player; nested pig safely grounds while the root's independent hand branch remains | Passed |
| Native reconnect | Same client process rejoins through Minecraft's connection screen, with a second server login, fresh rendered world frames, safe ground and no stale seat/riding state | Passed |
| Independent movement | Reconnected player walks 3.87 blocks using native keys | Passed |
| Final drop | Root's ordinary drop releases its hand branch; both original pigs remain exactly once and no carry seats/edges remain | Passed |

The topology was root A -> head B -> head pig, plus A -> hand pig: three carried
members and four total bodies. Both players used vanilla base/effective scale
1.0 in Survival. No Origins provider was loaded. Fixture setup prepared only
the arena and mobs; it did not directly attach the tested graph or teleport the
traversing tree. Movement, glove interactions, disconnect, reconnect and drop
used the native gameplay entry points.

The 485 completed server observations recorded zero block-collision, hazard or
noPhysics ticks, with a 0.002-block contact tolerance. Minimum health stayed at
20 for both players and 10 for each pig. During the middle player's actual
absence, the remaining three bodies were observed; both native clients again
observed all four after reconnect. Independent world enumeration retained the
same two pig UUIDs; logical edges and actual seat/passenger enumeration agreed.

Both native clients independently reported tracked player/pig bodies, geometry
and vehicle membership at settled checkpoints. CarryB's world-render counter
advanced from 398 before reconnect to 443 at its reconnect check. Its JVM
identity was unchanged, while the server recorded a second login. CarryA stayed
connected. These checks cover completed server ticks and settled client
observations, not every intermediate prediction/rendered frame. Audio was muted;
there is no audible pop assessment. This is ordinary disconnect/reconnect, not
a crash, process restart or network-fault test.

## Original in-game screenshots

All four PNGs are in the original artifact's `client-evidence/screenshots/`.
They retain their original sidecars, exact JAR, fixture commit/run and flags
`actualFaeTested=false`, `controlledSizeOnly=false`, `normalSizeBranchOnly=true`.
The consolidated artifact preserves their original bytes and source identity.

| Original PNG | Scenario | Connected players at capture | SHA-256 |
| --- | --- | --- | --- |
| CarryB-native-branch-assembled.png | Nested head seats and simultaneous hand branch | 2 | e1544cfa89ae4474ab6f2b326f2bafcb9f6505a5b315826dde5f76367c724687 |
| CarryB-native-branch-clearance-stop.png | Full tree halted at lower lintel | 2 | ac4b07950d68503fcb2f460208bf970a725c86d95cc4eb66fd3f7b8c919737c3 |
| CarryA-native-branch-middle-offline.png | Nested pig grounded; separate root hand branch retained | 1 | 54bbdfa1ac30431270b18d76decd8e060cc06ca66350fc31bc30244808c5957c |
| CarryB-native-branch-reconnected-grounded.png | CarryB reconnected; both players grounded and final hand drop complete | 2 | 2607b546b26e7fa68c89fcd06549f0cf1639ec35cdc6fa0e5edb7140a97a8460 |

## Reporting erratum; gameplay was not rerun

The original report accidentally retained initialized summary fields
`rendered=false` and `realNeoForgeClients=0`. Its detailed final client states
record 712 and 570 rendered-world frames, alongside three valid JVM proofs,
four original PNGs and all eight passing checks. This made the original
[collector job 143297086665](https://github.com/WeepingAngeIs/zCarrryeverything/actions/runs/46833424217/job/143297086665)
fail; the native gameplay job itself passed. The workflow as a whole was
therefore not green.

The raw report remains unchanged: 1,087,899 bytes, SHA-256
`88fe8a664c273a9e0210a5b8f769fee86618fee45de2f1f20f816c6161a42ac8`.
The evidence-only collector pins that exact report, artifact and successful job,
corroborates its native client observations, and records an explicit derived
summary correction while retaining the recorded values. All ordinary archive,
runtime, screenshot and scope gates still apply. `BRANCH-REPORT-ERRATUM.json`
in the batch preserves the initial collector errors. Future branch fixture
reports assign those fields correctly, without replaying this successful game.

The final original caption says both players rejoined; only CarryB did.
CarryA stayed connected throughout. The caption is preserved with this explicit
clarification rather than rewriting the original sidecar.

## Reused evidence and remaining scope

The existing core, house, provider, scale and 100-entity evidence is reused with
its original source identities. No game from those completed suites is replayed.
The final collector adds this independent native component. Earlier failed
attempts remain separately identified. No full-pack, actual Fae, new stress,
house, portal, claim, death or process-restart result is claimed here. The exact
effective Fae profile (including overrides) and confirmed hosting authorization
for its actual provider are still unavailable. A public default or claim name
does not establish those inputs. The existing walking-house prototype and
unsupported modded compatibility remain separate scope.

Only the existing isolated branch and standard free GitHub-hosted workflow are
used. No local build/game launch, Anya PC use, live/TEST installation, staging,
server change, paid runner, default-branch merge or release is authorized here.
