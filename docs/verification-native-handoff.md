# Native seated mob handoff: eight checks passed

The previous native core suite already passed seated turning/restraint, mining,
eating, item switching and inventory use. The previous
[branch/reconnect check](verification-native-branch.md) also passed. Neither
report contains an ordinary mob handoff between the two rendering players.
This follow-up adds only that uncovered scenario; the completed suites are not
replayed. The exact effective Fae profile and confirmed hosting permission for
its provider are still unavailable, as described in the existing
[public input audit](fae-input-audit.md). No new private input is used.

## Exact production input

- JAR: `carryeverything-0.1.0-alpha.2-neoforge-21.1.249.jar`
- Bytes: 341,707
- SHA-256: `e6b91b080ef8146687951995bf33001518908cb8eb5b2524a8c8c8e3d996d1bf`
- Production commit: `765ea66cd8592478d16d2516a743ac5fe937e0b8`
- Original [build run 46604172027](https://github.com/WeepingAngeIs/zCarrryeverything/actions/runs/46604172027)
  and [artifact 15465561786](https://github.com/WeepingAngeIs/zCarrryeverything/actions/runs/46604172027/artifacts/15465561786).

The original archive is downloaded unchanged. Only the separate disposable
fixture is compiled. Each JVM must prove the loaded archive and exact Minecraft
1.21.1, NeoForge 21.1.249, Java 21.0.13.1+2-LTS, Carry On 2.2.6 (release file
2.2.6.13) and Open Parties and Claims 0.33.0, with the existing dependency hashes.

## Actual hosted result

[Run 46848461107](https://github.com/WeepingAngeIs/zCarrryeverything/actions/runs/46848461107)
completed successfully, including native job
[143346684560](https://github.com/WeepingAngeIs/zCarrryeverything/actions/runs/46848461107/job/143346684560)
and its evidence collector. Tested fixture commit:
`03916d40c5561f31c9afb2c7938654dcee2abeb4`.
All previous gameplay jobs were skipped. Both actual clients and the dedicated
server subsequently stopped normally with exit code 0.

The [original native artifact 15586963994](https://github.com/WeepingAngeIs/zCarrryeverything/actions/runs/46848461107/artifacts/15586963994)
contains the original report, PNGs/sidecars, runtime proofs, logs and original
archive receipt. ZIP size: 1,127,124 bytes; SHA-256:
`3ff2ff02877373eed2d146d4d2f9633f3a45595a2011efd808a567467b55b090`.

| Check | Result |
| --- | --- |
| Original packaged JAR and exact loaded runtime in all three JVMs | Passed |
| Native glove setup: A holds the pig and seats B | Passed |
| Seated B cannot take the pig while A still holds it | Passed |
| A releases only its hand slot; seated B picks up the same grounded pig | Passed |
| B remains anchored while holding the pig and pressing ordinary movement keys | Passed |
| A cannot take the pig while seated B still holds it | Passed |
| B releases its hand slot; A picks up the same pig again | Passed |
| Final drop grounds both players and the original pig with zero carry seats | Passed |

The 372 completed server observations recorded zero block-collision, hazard
or noPhysics ticks, with a 0.002-block contact tolerance. Minimum health remained
20 for each player and 10 for the pig. The independent world census retained
exactly the original fixture pig UUID `f2a4d45f-3a66-4fe5-b1e9-9791952e2500`.
Live seat/passenger enumeration matched each expected graph, with zero duplicate
seat occurrences. During the seated receiver's 20 ticks of forward input and
subsequent settling, both player positions remained unchanged in all three axes.
Both clients independently converged to the server's bodies and vehicle IDs.

## Observed scenario and entry points

Two actual normal-size Survival players and one vanilla adult pig started in an
empty disposable arena. A seated B on its head and held the pig in its hand.
B tried to pick up the already-held pig: its original carrier remained.
A dropped only its selected hand slot, leaving B seated. B picked up that same
grounded pig into its hand, and ordinary movement input left B anchored.
A then tried to take the pig while B held it: that carrier also remained.
B dropped its hand slot; A picked up the same pig again. Finally A dropped
the pig and then B, leaving all three bodies safely grounded with zero seats.

Every attachment used the native glove interaction; release used the ordinary
selected-slot drop command. Fixture code prepared the floor, actors and mob,
then observed state. It never attached or reparented a tested carry relationship.
The pig has AI disabled to make the interaction target deterministic; this is
not a mob-AI behavior test. Players remain at vanilla base/effective scale 1.0.

Independent world enumeration found exactly one original fixture pig UUID, and
live seat/passenger enumeration agreed with the expected graph at each step.
Server entity-interaction observations show the attempted pickups reached the
entry point; counts include the production protection probe and are not a click
count. Both rendering clients independently observe all three bodies and their
vehicles at settled checkpoints. Completed server ticks record physical state,
health and hazards with the existing 0.002-block contact tolerance.

## Original screenshots

Original PNGs, sidecars, raw reports, JVM proofs and archive receipts retain the
exact source commit/run and flags
`actualFaeTested=false`, `controlledSizeOnly=false`, `normalSizeHandoffOnly=true`.
All four captures have two native clients connected and are stored under
`client-evidence/screenshots/` in the original artifact. The consolidated batch
preserves the same bytes. The receiver's third-person view partially occludes
the pig; exact carrier/slot identity is recorded in the corresponding server
and client observations, not inferred solely from pixels.

| Original PNG | Scenario | SHA-256 |
| --- | --- | --- |
| CarryB-native-handoff-before-release.png | Already-held pickup rejected; original carrier retained | 8482b524d9398890560a213f4622ed0998f2ad68f90a39023c420c5623f9dc9e |
| CarryB-native-handoff-seated-receiver.png | Seated receiver holds the same pig after release and pickup | 36a94d2d4e46b85ab29be53eeb32b419a775352f086fdc6313f76cbf8e9f5880 |
| CarryB-native-handoff-returned.png | Same pig returned to A through ordinary release and pickup | 31e2b924cc06883ef5286a3b194023eb988b62bb62e6ef20fbbc1ac59f174bbc |
| CarryB-native-handoff-final-grounded.png | Both players and original pig grounded, zero carry seats | b4e244bdd2cf8c19690ae602b091b48cd0906c70403c43e602bb2d086ce9b2b1 |

This new report directly records `rendered=true` and `realNeoForgeClients=2`;
no summary correction is required. The older branch report's documented erratum
remains attached only to that older evidence.

## Limits and reuse

This is a two-player **mob** handoff. It is not a three-player or
player-as-payload handoff, an atomic transfer feature, or an actual Fae test.
It adds no portal, claim, restart, house or 100-entity result. Audio is muted;
there is no audible pop assessment. Settled client checks do not exclude every
intermediate prediction/rendered frame. Existing house prototype and unsupported
modded compatibility scope remain separate.

Only `work/carry-everything-1.21.1` and the standard free hosted workflow are used.
No local build/game, Anya PC, live/TEST change, install, staging, merge or release.
