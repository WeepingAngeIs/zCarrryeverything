# Exact alpha.2 rendered 100-pig evidence

**Passed:** one original rendered frame of 100 carried vanilla pigs on the
unchanged packaged alpha.2 JAR. The [native job 143955485581](https://github.com/WeepingAngeIs/zCarrryeverything/actions/runs/47018950779/job/143955485581)
and the complete [workflow 47018950779](https://github.com/WeepingAngeIs/zCarrryeverything/actions/runs/47018950779)
succeeded at fixture commit `86fc560c09c5704254c8845328de1c6c5d054131`.
All other gameplay jobs were skipped. This is a focused visual verification,
not a replacement artifact or another headless stress/performance run.

## Original evidence

The [original native artifact 15678438705](https://github.com/WeepingAngeIs/zCarrryeverything/actions/runs/47018950779/artifacts/15678438705)
is 3,827,874 bytes, SHA-256
`8bc393a06584bb1652c5baf7e1773a473aef3b69324ddef4c5cfaf2de1e58bf5`.
It contains the untouched PNG, its capture metadata, raw report, command logs,
original-JAR receipt, fixture-only preparation log and all three JVM proofs.

| Original file | Bytes | SHA-256 |
| --- | ---: | --- |
| `CarryB-alpha2-100-pigs-four-branches.png` | 396,104 | `c3bc0e9d42249ded8507fa55c8e9d26ef853d23a02512298dddd6d121f64f352` |
| `client-evidence/report.json` | 844,980 | `3a2bbd59183954778ce8f2d9cd87bf2e1dd7728653325e8a093e123bc730f364` |

The PNG is an unedited 800 x 600 native capture. Visual inspection confirms
four outward arms in view from an elevated diagonal angle. It is not a column.
Bodies overlap in perspective; the independent UUID observations below establish
the count, rather than counting indistinct silhouettes by eye.

Three checks passed: exact loaded runtime/archive, independent tree membership,
and the original frame matched to that membership. At both server ticks 969 and
973 bracketing capture, the observations were:

| Observation | Before and after capture |
| --- | ---: |
| Live fixture pigs | 100 |
| Unique living riders on actual server seats | 100 |
| Independent live seat entities and UUIDs | 100 |
| Graph edges | 100 |
| Seat-passenger occurrences | 100 |
| Duplicate seat-passenger occurrences | 0 |

The rider, seat and graph-edge sets remained identical across the capture. The
observer tracked those same 100 live pig UUIDs, with 100 matching seat vehicle
UUIDs, and submitted exactly those 100 pig UUIDs to the actual renderer for the
captured frame. Its capture observation records rendered frame 513 and 457
rendered-world frames. The graph contains 101 nodes including its real player
root, four root branches, 48 nested branch points and maximum depth 13. Slots
are 49 HEAD, 49 HAND, one LEFT_SHOULDER and one RIGHT_SHOULDER.

All three runtime proofs were valid with no errors and loaded the exact original
JAR and pins below. Both native clients quit normally and the server stopped
normally, all with exit code zero. No production compilation or packaging task
appears in the fixture preparation task graph.

The first consolidated artifact from the native run retained all 39 earlier
PNG entries unchanged and added this single capture: 40 PNGs, 14 reports,
26 runtime-proof files, ten selected components and zero collector errors.
Those totals include separately labeled historical and preserved-failure
evidence; they are not counts of newly passing scenarios. A later evidence-only
packaging run records its own identity and reuses this exact native artifact.

## Fixed production and runtime

- `carryeverything-0.1.0-alpha.2-neoforge-21.1.249.jar`, 341,707 bytes.
- SHA-256 `e6b91b080ef8146687951995bf33001518908cb8eb5b2524a8c8c8e3d996d1bf`.
- Original production commit `765ea66cd8592478d16d2516a743ac5fe937e0b8`,
  run `46604172027`, artifact `15465561786`.
- Minecraft 1.21.1, NeoForge 21.1.249, Temurin Java 21.0.13.1+2-LTS,
  Carry On descriptor 2.2.6 (file 2.2.6.13), OPAC 0.33.0.
- Each of the dedicated server and two real native clients must independently
  prove the actually loaded JAR, resources, dependency hashes and runtime.
  Fixture preparation must not compile or package production code.

## Scope and capture

The already approved synthetic vanilla-pig fixture prepares four groups of 25
adult pigs, with AI disabled and team collision disabled. A native client sends
96 ordinary operator `/carry seatmob` commands to construct the nested parts;
four ordinary glove interactions attach their roots to the player's head,
left shoulder, right shoulder and hand. The graph is not directly seeded.
The result is four outward comb arms with 48 nested branch points and maximum
depth 13, not a column. The observer alone uses spectator mode and a camera
teleport. The root carrier remains a normal-size Survival player.

One original wide frame must match the exact set of 100 live rider UUIDs,
100 independent live seat UUIDs and 100 graph edges before and after capture.
The actual client must track those same 100 pigs and their 100 seat vehicles,
and submit the same 100 pig UUIDs through the living-entity renderer in the
captured framebuffer. Partial occlusion is possible; renderer submission does
not mean every pixel of every body is visible. Original PNG bytes and sidecar
metadata are retained with their actual fixture commit and Actions run.

There are **two connected players, not 100 connected players**. This does not
retest headless stress, smaller carry trees, clearances, dismount, Fae, house
movement or claim/portal matrices. No new performance result is claimed.
The earlier alpha.1 images from run 46520685887 and the alpha.2 headless column
retain their original identities in the consolidated evidence batch.
