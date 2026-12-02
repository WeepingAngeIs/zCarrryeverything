# Native seated mob handoff: hosted result pending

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

## One planned scenario

Two actual normal-size Survival players and one vanilla adult pig start in an
empty disposable arena. A seats B on its head and holds the pig in its hand.
B tries to pick up the already-held pig: the original relationship must remain.
A drops only its selected hand slot, leaving B seated. B picks up that same
grounded pig into its hand, and ordinary movement input must leave B anchored.
A then tries to take the pig while B holds it: that relationship must also
remain. B drops its hand slot; A picks up the same pig again. Finally A drops
the pig and then B, leaving all three bodies safely grounded with zero seats.

Every attachment uses the native glove interaction; release uses the ordinary
selected-slot drop command. Fixture code prepares the floor, actors and mob,
then observes state. It never attaches or reparents a tested carry relationship.
The pig has AI disabled to make the interaction target deterministic; this is
not a mob-AI behavior test. Players remain at vanilla base/effective scale 1.0.

Independent world enumeration must find exactly one original pig UUID, and live
seat/passenger enumeration must agree with the expected graph at each step.
Server entity-interaction observations prove the attempted pickups reached the
entry point; counts include the production protection probe and are not a click
count. Both rendering clients independently observe all three bodies and their
vehicles at settled checkpoints. Completed server ticks record physical state,
health and hazards with the existing 0.002-block contact tolerance.

## Evidence and limits

Hosted result: **pending**. Original PNGs, sidecars, raw reports, JVM proofs and
archive receipts must retain the exact source commit/run and flags
`actualFaeTested=false`, `controlledSizeOnly=false`, `normalSizeHandoffOnly=true`.
Screenshots will show initial custody, the seated receiver holding the pig,
its return to A and final grounded bodies. No render-summary correction is
planned for this new report; it must record its two actual clients directly.

This is a two-player **mob** handoff. It is not a three-player or
player-as-payload handoff, an atomic transfer feature, or an actual Fae test.
It adds no portal, claim, restart, house or 100-entity result. Audio is muted;
there is no audible pop assessment. Settled client checks do not exclude every
intermediate prediction/rendered frame. Existing house prototype and unsupported
modded compatibility scope remain separate.

Only `work/carry-everything-1.21.1` and the standard free hosted workflow are used.
No local build/game, Anya PC, live/TEST change, install, staging, merge or release.
