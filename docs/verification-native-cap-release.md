# Native 100-rider capacity and full release

## Evidence review and selected gap

At branch head `53fd15c5f2905d3716af3544a802420932ae7d88`, the branch's
latest workflow `47070291267` was complete and successful. No branch job was
active and no open issue assigned an equivalent check. The exact alpha.2
native run `47018950779`, fixture commit
`86fc560c09c5704254c8845328de1c6c5d054131`, already proves an original
rendered four-branch frame matching 100 unique pig riders, 100 live seats
and 100 edges. That native suite ends after its capture; it does not attempt
the capacity boundary or explicitly release all 100 through ordinary input.
Its original report and PNG remain unchanged in the evidence batch.

The original alpha.2 standalone headless stress report in `46604172027`
has separate cap/cycle coverage and fixture-reset cleanup, which removes
the synthetic mobs; that is not ordinary full release with all pigs retained.
Smaller native release and self-dismount cases also exist. Neither is presented as native full-tree
cap/release proof with both Carry On and OPAC loaded.

## Unchanged candidate and approved fixture

- `carryeverything-0.1.0-alpha.2-neoforge-21.1.249.jar`, 341,707 bytes.
- SHA-256 `e6b91b080ef8146687951995bf33001518908cb8eb5b2524a8c8c8e3d996d1bf`.
- Production commit `765ea66cd8592478d16d2516a743ac5fe937e0b8`;
  original artifact `15465561786`, run `46604172027`.
- Minecraft 1.21.1, NeoForge 21.1.249, Java 21.0.13.1+2-LTS.
- Carry On descriptor 2.2.6, approved file 2.2.6.13; OPAC 0.33.0.

The existing free `ubuntu-24.04` Actions workflow downloads and verifies the
original production archive. Only test fixtures compile. No product source,
production JAR, dependency pin, default branch or deployed server changes.
All three actual JVMs must independently validate the same original JAR and
approved dependency versions.

This uses the already approved two native players and four groups of 25
vanilla pigs, with the existing `maxCarried=100`, `maxDepth=100`, disabled
pig AI and existing team collision rule. It creates no additional entity
and raises no limit. The original assembly is shared unchanged: 96 inner
links through native operator `/carry seatmob` commands and four root links
through native glove interaction. This is setup for the missing boundary,
not a repeat performance run or new wide-frame claim.

## Ordinary user-facing boundary

After setup both players lose operator access, remain ordinary Survival
players at unmodified scale 1.0, and enable carrying through their native
commands. The second player selects an empty head seat and tries to pick up
the existing root with the ordinary glove interaction. Carrying that root
and its 100 pigs would require 101 carried entities, so the existing cap of
100 must reject the action. This avoids adding a 101st pig or encountering
an occupied root slot before the capacity check.

The read-only observer records the actual native system feedback. It neither
injects nor changes messages. The original rendered denial frame is captured
with authoritative snapshots before and after it. The original 100 rider,
seat and edge identities must remain unchanged, with both players unseated.

The original carrier then sends the documented `/carry drop all` through
the native client. Independent enumeration of loaded pig entities must find
exactly the original 100 UUIDs alive, at unchanged health, safely grounded
and standing without a vehicle or carried pose. Server edges, live seats,
passengers and duplicate memberships must all be zero. Both real clients
must track those same 100 pigs and zero carry seats. The check repeats those
observations after 30 idle ticks, then captures the original release frame.

Released pigs can overlap on the common recovery ground because the approved
fixture disables their mutual pushing. The screenshot does not claim 100
separately visible silhouettes; independent server and native UUID counts
establish the total. The original wide branching PNG retains its original
run identity and is reused, not labeled as a new image.

## Result

**Passed: five checks and two original rendered PNGs**, native job
[`144177179178`](https://github.com/WeepingAngeIs/zCarrryeverything/actions/runs/47084605609/job/144177179178),
run `47084605609`, fixture commit
`5ae6f5c95b655de3b64ae4a54b01233cede99f3e`.

The original native artifact is
[`15708985166`](https://github.com/WeepingAngeIs/zCarrryeverything/actions/runs/47084605609/artifacts/15708985166):
5,030,164 bytes, ZIP SHA-256
`66c72944ebd6995c4e2459f9755bdbfa42076fd199ad190e404097c40752dd71`.
The unmodified `client-evidence/report.json` is 3,851,745 bytes, SHA-256
`9a6d62ff30620ca884e4669d3acaaa9f4b4ef19a3dbf44ae090fc157f9e1647f`.

| Actual native observation | Result |
| --- | --- |
| Runtime | Server and both native clients independently identify the original 341,707-byte alpha.2 JAR and its exact SHA-256, Minecraft 1.21.1, NeoForge 21.1.249, Java 21.0.13.1+2-LTS, Carry On 2.2.6 and OPAC 0.33.0. |
| Existing tree at cap | 100 unique original pigs, 100 live seats and 100 graph edges; four root branches; both native players remain connected. Configured capacity and depth stay 100. |
| Ordinary non-op glove pickup of root | The second player receives the actual overlay message `This carry tree is at its capacity.` Attempting to carry the root and its pigs would require 101 carried entities. No extra entity is created, and all original rider, seat and edge identities remain unchanged. |
| Ordinary non-op `/carry drop all` | The same 100 pigs remain alive at unchanged health 10, safely grounded and standing. Zero graph edges, seats, passengers or duplicate memberships. Both clients track those same 100 pigs and zero seats. |
| Thirty additional idle ticks | The release stays clear. Both original normal-size Survival players remain non-op, alive at health 20, unseated and with unchanged inventories. |

Both native clients quit normally and the dedicated server stopped normally,
each with exit code zero. The preparation pause lasted 2,414 actual server
ticks; no anti-spam guard was reset or disabled and no performance result is
inferred from that idle interval. The product JAR remained unchanged.

### Original rendered captures and visual limits

Both unedited PNGs are 800 x 600 under `client-evidence/screenshots/` in the
native artifact, with sidecars tying their original bytes to the exact run,
fixture commit, JAR and authoritative before/after observations.

| Original PNG | Bytes | SHA-256 |
| --- | ---: | --- |
| `CarryB-native-100-cap-denial.png` | 36,944 | `b036e416f51b6a20c1ce1410a4bf8ea99b55509ec7216ac8eb327b1e4ee921c0` |
| `CarryB-native-100-clean-release.png` | 90,499 | `785d7c81fc290727482c2bbccbea0822ac2ecb83de42d51a7adb648dd32e0e17` |

Visual inspection confirms the capacity message is readable. Pig geometry
obscures the close first-person world view in that denial frame; it is not
a clear overview or new clearance proof. The release frame shows the players
and the ground-level pig cluster. All 100 pigs share `(0.5,65,0.5)` in the
unchanged collision-disabled fixture, so that PNG cannot visually distinguish
100 silhouettes. Independent authoritative and both-client UUID counts
establish their survival, membership and release.

The original wide branching PNG
`CarryB-alpha2-100-pigs-four-branches.png`, SHA-256
`c3bc0e9d42249ded8507fa55c8e9d26ef853d23a02512298dddd6d121f64f352`,
remains the wide visual proof, at its actual run `47018950779` and fixture
commit `86fc560c09c5704254c8845328de1c6c5d054131`. It is reused unchanged.
These are native client game-mode glove interactions and native commands;
this does not claim a separate physical mouse/crosshair-selection assessment.

Final evidence-only collection pins the new native component, reuses all
thirteen previous components and retains the failed setup attempt separately.
The packaging run and commit are recorded in `SOURCE.json` and
`EVIDENCE-INDEX.json`; every original report and capture retains its own
bytes, tested run and commit. Gameplay is not replayed by collection.

### Preserved setup interruption

The first native attempt, run `47082635461`, fixture commit
`96e158307b2a47b9783c16911011b8727d307245`, failed before the requested
cap/release actions. Its original artifact `15706727733` and failure PNG
are retained. After the original 100-edge assembly, the root client was no
longer connected; the preserved snapshot retains 100 live pigs and zero seats.
Evidence-only inspection in run `47084136898`, commit
`c1c70dd52e3addaa60560a9ec66a170f3b27990b`, confirms both the server and
native client reported **Kicked for spamming**. All 100 original pigs were
alive at health 10 and safely grounded with zero seats after that disconnect.
This remains a failed setup attempt, not a cap or ordinary-release pass.

The fixture correction lets 2,400 actual server ticks elapse without another
chat command after bulk operator assembly, before removing operator access.
The vanilla spam guard is neither reset nor disabled. Both native clients
continue ticking on the same fixture; pig identity and health remain checked.
This is a setup pause, not a performance interval. The corrected native
result is recorded above; the first failed attempt remains unchanged.

## Scope

One native cap-denial and complete-release case using two connected players
and 100 carried pigs. This is not 100 connected players, a Fae or scale
substitute, an AI/pathfinding profile, an audible-pop assessment, full-pack
coverage or every intermediate client prediction frame. Prior headless
stress, small-tree gameplay, doorways, self-dismount, disconnect, spawner,
house, portal and claims matrices are retained without replaying them.
No TEST/live/PC changes, paid runner, new exposure, install, merge or release.
