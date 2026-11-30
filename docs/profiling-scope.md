# Verified house evidence and timing scope

This addendum clarifies the original reports from [Actions run 46532127374](https://github.com/WeepingAngeIs/zCarrryeverything/actions/runs/46532127374), commit `90f4a876863bb82d65fbf8a830b97dbb1c3c892b`. The uploaded reports, PNGs and tested archive are unchanged. The later body-lifecycle correction is a separate production revision and requires its own hosted verification.

## What actually passed

The house job passed **29 automated checks with two actual NeoForge clients**. The subsequent original-PNG review nevertheless exposed a stale rendered house after partial-placement restart. The server's blocks, inventory and custody were correct, but a discarded body had entered entity tracking during loading and remained visible on clients. The original passing report is preserved as observed; it does not prove this missed visual condition was correct. The follow-up revision defers loaded-body reconciliation until after native entity registration and checks actual tracked bodies on both server and clients.

The run built and moved a 55-cell Survival house, then a 56-cell Creative house containing a player-placed vanilla spawner. Both structures fit a 4 × 4 × 4 boundary. The configurable maximum of 64 blocks was **not** exercised as a capacity test.

The completed checks include actual placement provenance; automatic and corrected manual selection; source and destination OPAC permissions; normal timed capture; exact block states and chest payload; independent occupant walking on the translated floor; solid walls and external clearance; spawner mode and protection restrictions; owner disconnect; and two normal server-process restarts of the same world. The second restart followed a real late placement veto and a native inventory transfer. Recovery preserved the already emptied chest, while the owner retained exactly seven diamonds with the original custom name, identity and serial. No world reset occurred between these stages.

The tested production archive is `carryeverything-0.1.0-alpha.2.jar`, 339,895 bytes, SHA-256 `8ea11a6d7054453ecf4c53f2d66180a8839e0e032b6e678c93c4ee6ed643fde1`. The native clients launched development classes and resources byte-matched against this archive. The same run's FTB profile passed both real connected-player claim scenarios and all ten required server GameTests; those FTB clients were protocol clients, not rendered FTB GUI tests.

## The timing fields have different boundaries

The historical names `serverMetrics`, `wholeServer`, `wholeServerBefore`, `wholeServerAfter`, `wholeServerBaseline` and `wholeServerCarrying` refer to Minecraft's `getTickTimesNanos()` ring. They must **not** be interpreted as elapsed time including every NeoForge handler.

The official [NeoForge 1.21.1 MinecraftServer patch at commit aad7f81200e1512646f289b2a26d3c9c5997a2a2](https://github.com/neoforged/NeoForge/blob/aad7f81200e1512646f289b2a26d3c9c5997a2a2/patches/net/minecraft/server/MinecraftServer.java.patch) places `fireServerTickPost` after the vanilla timing and logging work at the end of `tickServer`. Carry Everything invokes its carry service, assembly service and house controller from `ServerTickEvent.Post`. That work is outside the vanilla ring sample. This also explains why a measured house-controller interval can exceed the contemporaneous vanilla timing-ring average.

Future fixture output retains the existing JSON keys and assertions for comparability, but adds an explicit scope label and `includesNeoForgeServerTickPost: false`. The original run's metadata did not contain that clarification; this addendum supplies it. No inclusive total-server benchmark was captured in that run.

| Measurement | Observed value in run 46532127374 | Meaning |
| --- | --- | --- |
| Vanilla timing ring before the first lift | Mean **1.098136 ms**, maximum **3.208564 ms**, last 100 ticks | Idle two-client sample before NeoForge's server Post phase |
| Vanilla timing ring after the movement sample | Mean **1.115859 ms**, maximum **1.859785 ms**, last 100 ticks | A rolling sample that still excludes server Post handlers |
| House controller during the selected interval | Mean **2.419643 ms per controller tick**, 65 ticks | Controller movement, claim checks and pose/checkpoint work; excludes assembly warmup and unrelated server work |
| Collision/transport planner during that interval | Mean **64.191815 µs per planning call**, 260 calls | Planner component only; not a tick or complete-controller cost |
| Controller cumulative maximum at the end | **50.001090 ms** | Highest controller call since this server session started; not an interval maximum |
| Planner cumulative maximum at the end | **31.887395 ms** | Highest planner call since this server session started; not an interval maximum |

The selected movement interval spans server ticks 3474 through 3539, with 60 requested native carrier-input ticks. The component counters and means are cumulative, so the interval means are calculated from their weighted differences:

```text
interval mean = (after count × after mean − before count × before mean)
                / (after count − before count)

planner:    (1136 × 129.11425616197184 − 876 × 148.38347374429225) / 260
          = 64.1918153846154 microseconds per planning call

controller: (3539 × 218.43554167844025 − 3474 × 177.25002274035694) / 65
          = 2419.6431230769226 microseconds per controller tick
```

The rolling 100-tick samples and the 65-tick component interval are different windows. Do not subtract their averages, add their maxima, or combine them into an estimated inclusive server cost. These elapsed-time observations come from a short hosted verification run with 56 cells and two clients. They do not establish a 64-block capacity benchmark, large-house scaling, 100-player performance, or a frame-rate guarantee.

## Follow-up observations awaiting hosted verification

The stale-body regression now enumerates actual `HouseBodyEntity` instances from every loaded server world's `getAllEntities()` iterable, retaining removed entries if the iterable exposes them. Each native client independently enumerates its `ClientLevel.entitiesForRendering()` store. These observations do not use the controller or transport registry. The driver requires matching entity IDs, UUIDs and custody tokens, exactly one live initialized view while held, and zero views after world placement and partial-placement recovery. It also checks one frozen saved view before explicit HELD recovery, and zero saved views after a PLACING restart. Each count must converge through normal networking and remain correct for ten server ticks.

The follow-up fixture also adds `serverPhaseMetrics`: a bounded 100-entry elapsed-time ring starting in `ServerTickEvent.Pre` at `HIGHEST` priority and ending in `ServerTickEvent.Post` at `LOWEST` priority. This covers the vanilla tick work between those points and normal-priority Post handlers, including Carry Everything's carry, block, assembly and house services. It excludes work before the start, any later same-priority Post handler, and work outside those events. It is **not whole-process cost**. Samples and counters are separate for each server instance and removed on server stop.

The new field is recorded beside the unchanged vanilla ring for the idle and carrying stages of the 100-entity test, and the idle and movement stages of the two-client house test. It reports its exact scope, sample count, last completed tick, mean and maximum. The driver checks that samples exist and completed-tick counters advance during gameplay; it adds no new performance threshold. No values from this instrument or pass claims for the added lifecycle assertions are reported here before the new hosted run completes.

## Original images and their limits

The house artifact contains six original PNGs with per-image hashes, commit/JAR metadata and before/after server observations: automatic particle preview, reviewed manual candidate, airborne exterior, authorized world placement, occupant camera after walking, and recovered world structure.

`CarryB-house-native-interior-walking.png` faces a nearby oak wall. Its accurate caption is **wall-contact view after verified native interior walking**. It does not visually show the full room or floor. The separate gameplay observations establish the movement: the house translated approximately 3.0094 blocks, while the occupant walked 1.2 blocks sideways relative to it, remained supported at full health, and used neither a passenger seat nor flight. Client collision faults stayed at zero and baseline corrections remained at the single initial entry correction.

`CarryB-house-recovered-world-structure.png` also preserves the discovered stale visual body alongside the real placed house. Two server warnings about fetching a packet for a removed `HouseBodyEntity` corroborate the image. This is a visual lifecycle defect, not evidence of a duplicated authoritative inventory. A later corrected screenshot must identify its own build and run; this image must not be relabelled or replaced.

All original captures remain unedited. The preview image demonstrates actual candidate particles before confirmation; it is not an image of a moving collision body. Rotation, cross-dimension house transport, live moving inventories/redstone/spawning, arbitrary modded block entities, power-loss recovery and larger or chunk-scale houses remain outside this completed verification.
