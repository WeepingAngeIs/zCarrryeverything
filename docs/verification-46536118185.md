# Verification checkpoint: run 46536118185

Gameplay verification passed for Minecraft 1.21.1 / NeoForge on commit
[`188d6d329f7489ca19957445095e6af5af5423c7`](https://github.com/WeepingAngeIs/zCarrryeverything/commit/188d6d329f7489ca19957445095e6af5af5423c7),
using the retained attempts of [Actions run 46536118185](https://github.com/WeepingAngeIs/zCarrryeverything/actions/runs/46536118185).
All builds and game execution occurred on free GitHub-hosted runners.

## Exact tested archive

- File: `carryeverything-0.1.0-alpha.2.jar`
- Size: **341,662 bytes**
- SHA-256: **`eae4bc635b64819bc0fb461317f000c92571a686b0621219d6c36253a994a951`**
- [Verified JAR artifact](https://github.com/WeepingAngeIs/zCarrryeverything/actions/runs/46536118185/artifacts/15435345270)

The native client jobs launched ModDev development classes and resources;
their reports byte-match **129 main output files** against this same packaged
archive. The successful house job and successful core-client retry record the
same size and SHA-256. Later evidence-collection or documentation commits do
not change which production binary these results cover.

## Completed checks

| Suite | Result | What actually ran |
| --- | --- | --- |
| Unit tests | **8 passed** | Five carry-graph and three pickup-policy tests |
| Standalone server GameTests | **10 passed** | NeoForge server tests with explicitly mock actors and production interaction entry points |
| Standalone network acceptance | **25 scenarios passed** | Four independent TCP connections creating real ServerPlayers; ordinary gameplay packets and commands |
| Native core clients, retry | **11 checks passed** | Two actual rendered NeoForge clients using native movement, game-mode interactions and inventory screens |
| Native house clients | **37 checks passed** | Two actual rendered NeoForge clients, actual OPAC claims, house movement, restrictions and two normal process restarts |
| Carry On 2.2.6 | **15 GameTests passed** | Ten base tests plus five tests using the actual Carry On JAR; no rendered Carry On client claim |
| FTB profile | **10 GameTests and 2 network scenarios passed** | Four real protocol clients; 23 scenario assertions against actual FTB permissions |
| Open Parties and Claims 0.34.1 | **4 network scenarios passed** | Actual owner/unallied source and destination controls, Creative spawner protection, and each passenger's source-portal permission |

Primary reports are in the [core artifact](https://github.com/WeepingAngeIs/zCarrryeverything/actions/runs/46536118185/artifacts/15435126902),
[successful native core artifact](https://github.com/WeepingAngeIs/zCarrryeverything/actions/runs/46536118185/artifacts/15434207894),
[house artifact](https://github.com/WeepingAngeIs/zCarrryeverything/actions/runs/46536118185/artifacts/15433898170),
[Carry On artifact](https://github.com/WeepingAngeIs/zCarrryeverything/actions/runs/46536118185/artifacts/15434036950),
[FTB artifact](https://github.com/WeepingAngeIs/zCarrryeverything/actions/runs/46536118185/artifacts/15433179406),
and [OPAC artifact](https://github.com/WeepingAngeIs/zCarrryeverything/actions/runs/46536118185/artifacts/15434606374).
The FTB profile used Chunks 2101.1.24, Teams 2101.1.9, Library 2101.1.39 and
Architectury 13.0.11. These profiles ran separately; they do not establish a
combined full-modpack result.

The TCP scenarios cover nested head/shoulder/hand carrying, scaled geometry,
seated inventory/eating/mining, doors and crouch clearance, normal dismount,
root/middle/leaf logout and rejoin, death, a loaded chunk-boundary crossing,
whole-tree Nether roundtrip and partial-travel rollback. They also cover timed
block pickup, filled-chest custody, protection denials, bedrock and wrong-tool
exclusion, obsidian duration, Creative-only proven player-placed spawners, and
held-chest recovery after a normal server restart. Native core checks separately
verify actual client movement, input release without internal-tree drift,
seated gameplay and restored movement after drop/self-dismount.

### House lifecycle and images

The house suite moved a **55-cell Survival house** and a **56-cell Creative
spawner house**, both within a 4 × 4 × 4 boundary. Actual block placement supplied
provenance; actual OPAC commands supplied claims and party access. The occupant
walked about **1.2 blocks sideways relative to the house** while the house moved
about **3.0094 blocks**, remaining supported at full health without a passenger
seat or flight. Client collision faults stayed at zero, and the single initial
entry correction did not become repeated movement teleports.

The positive automatic-scan case used three connected, proven placed blocks
with an air boundary. Scanning the full grounded house encountered unknown
natural-ground provenance and correctly stopped. That house then used reviewed
manual bounds and include/exclude corrections. This is bounded provenance-based
selection with an explicit fallback, not verification of general automatic
recognition of existing grounded houses.

Eight new checks independently enumerate actual loaded server entities and
both clients' render-entity stores. IDs, UUIDs and custody tokens agree for
**10–11 stable server ticks**: exactly one body while HELD, including a frozen
saved body before explicit recovery; zero after first placement, after a
PLACING restart, after final recovery, and after the final screenshot. This
closes the stale visual-body defect found by reviewing the preceding run's
original recovery image. The corrected run has no removed-entity packet warning.

Both restarts shut down clients and server normally, reopened the same world,
and did not reset the fixture. After a real late placement veto, the player
removed the seven distinctive diamonds from the already delivered chest using
the native inventory screen. Partial-placement recovery left **seven in the
player inventory, zero in the chest**, no remaining custody, and no source copy.

All six PNGs are original and have per-image hashes and state sidecars. The
lower exterior shows the carrier beneath the house; the final recovery image
shows one placed world house without the stale floating copy. The interior
image shows a nearby wall corner and some floor, not a wide view of the room or
doorway. The automatic-scan image shows actual preview particles. Original
images from earlier runs remain unchanged and retain their earlier scope.

## Two distinct 100-entity results

The **current** stress scenario has 100 carried registered fixture mobs in an
all-head-seat column, 100 live seats/edges, four connected protocol players and
102 total fixture mobs. It uses the production admin seating command and checks
cap/cycle rejection and cleanup. It is headless and has no screenshot.

The **historical branching screenshots** belong to
[run 46520685887](https://github.com/WeepingAngeIs/zCarrryeverything/actions/runs/46520685887),
commit `c198105585733f0efb25409ff2a177a769e146c8`, alpha.1 JAR SHA-256
`76c76bf74c3f3f8358d141965b309354f11e39588cbbc9c0547e4fe2febb5dc0`.
Its [original visual artifact](https://github.com/WeepingAngeIs/zCarrryeverything/actions/runs/46520685887/artifacts/15428041318)
passed 14 native-client checks and shows 100 vanilla pigs in four outward comb
arms, one Survival player carrier and two connected NeoForge clients. Independent
counts cover unique riders, seats, mounted passengers, logical edges and renderer
submissions. The topology has 49 head seats, 49 hand seats, two shoulder seats and
depth 13, assembled through 96 production commands and four glove interactions.
Those unchanged images are not screenshots of the current column or alpha.2 JAR.
Neither result is a test of 100 connected players.

## Performance observations and measurement boundaries

The new `serverPhaseMetrics` ring measures **ServerTickEvent.Pre at HIGHEST
priority through Post at LOWEST priority**. It includes normal-priority carrying,
block, assembly and house handlers. It excludes work before/after those points,
including any later same-priority Post handler, and is not whole-process cost.
Samples and advancing completed-tick counters were checked. The existing
Minecraft `getTickTimesNanos()` ring remains separate and excludes server Post
handlers, as shown by the [official pinned NeoForge patch](https://github.com/neoforged/NeoForge/blob/aad7f81200e1512646f289b2a26d3c9c5997a2a2/patches/net/minecraft/server/MinecraftServer.java.patch).

| Observation | Mean | Maximum | Window |
| --- | ---: | ---: | --- |
| 100-entity carry service only | 0.348316 ms/tick | 4.568057 ms | 200 measured service ticks |
| 100-entity fixture, idle server phases | 1.245696 ms/tick | 1.959934 ms | Last 100 phase samples; same idle mob population |
| 100 carried entities, server phases | 1.339736 ms/tick | 1.677781 ms | Last 100 phase samples |
| House idle server phases | 0.896792 ms/tick | 2.755523 ms | Last 100 phase samples, before first lift |
| House active phases before movement sample | 4.253705 ms/tick | **59.426430 ms** | Last 100 phase samples |
| House active phases after movement sample | 4.236876 ms/tick | 9.809159 ms | Last 100 phase samples |
| House controller during movement | 3.205159 ms/tick | Not an interval measurement | Weighted counter difference over 65 ticks |
| House collision/transport planner during movement | 86.203992 µs/call | Not an interval measurement | Weighted counter difference over 260 calls |

House movement spans ticks 3494–3559, with 60 requested native input ticks.
Component interval means use `(after count × after mean − before count × before
mean) / (after count − before count)`. The rolling 100-tick windows differ from
that 65-tick interval. The **59.4 ms earlier phase peak is retained**; the later
window's lower maximum is not the session maximum. Do not combine these windows
into an estimated total, infer an improvement from small differences, or treat
these short hosted samples as capacity or frame-rate guarantees.

## Retained failures, retry and packaging status

The first standalone native-client attempt stopped at **zero checks** because
client A could not load LWJGL's `liblwjgl_stb.so` (`UnsatisfiedLinkError`). Its
failed [original artifact](https://github.com/WeepingAngeIs/zCarrryeverything/actions/runs/46536118185/artifacts/15434911805)
is retained. The unchanged-commit retry passed all 11 checks and recorded the
same production JAR hash. The house job passed independently on its original
attempt; no house replay was needed for that core-client startup failure.

The old consolidated evidence-batch job failed during packaging: it downloaded
a previous batch among its own inputs and assigned incorrect historical
provenance. This is a collector failure, separate from the completed gameplay
results above. The evidence-only collector uses exact inspected source artifact
IDs, excludes previous batches, and preserves the earlier startup failure
separately. A subsequent download-action omission in packaging run 46539093119
left out the successful native-core artifact even though it was selected;
download completeness was caught during the final archive inspection. The
collector now downloads every exact ID through REST, verifies the original ZIP
digest and size, and requires all selected folders, download receipts and both
successful native reports. It does not repeat builds or game tests. The resulting batch's
`README.md`, `SOURCE.json` and `EVIDENCE-INDEX.json` identify its packaging run
separately from this tested source run; the individual artifacts above remain
the original evidence.

## Limits

The actual Fae/Origins implementation and complete target modpack were not
installed in these jobs. Small/tall scale attributes and registered modded
fixtures are explicit substitutes for particular geometry/eligibility checks,
not proof of arbitrary mod compatibility. No 100-player session, forced
unload/reload of carried mob chunks, or abrupt power-loss recovery was tested;
the chunk test crosses a loaded boundary and the restart tests stop normally.

The house prototype is disabled by default and uses translation with frozen
block mechanics. Its 64-block configured cap was **not** exercised: the largest
tested house contains 56 cells. Rotation, house dimension travel, live moving
inventories/redstone/spawning, arbitrary modded block entities and larger or
chunk-scale structures are outside this verification.
