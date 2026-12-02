# Controlled size: exact original alpha.2 JAR passed the narrow native check

**Ten checks passed with two actual rendered Survival clients** in
[run 46810784971](https://github.com/WeepingAngeIs/zCarrryeverything/actions/runs/46810784971),
fixture commit **83160da97c846d0b27304e592c0925534eee072f**,
[job 143220151408](https://github.com/WeepingAngeIs/zCarrryeverything/actions/runs/46810784971/job/143220151408).
Both clients and the dedicated server exited normally. The run produced five
original PNGs. This is **controlled size only, not an actual Fae/Origins pass**.

## Original production archive and new evidence

| Field | Observed identity |
| --- | --- |
| Production JAR | carryeverything-0.1.0-alpha.2-neoforge-21.1.249.jar |
| JAR bytes | **341,707** |
| JAR SHA-256 | e6b91b080ef8146687951995bf33001518908cb8eb5b2524a8c8c8e3d996d1bf |
| Production build commit | 765ea66cd8592478d16d2516a743ac5fe937e0b8 |
| Original build run | [46604172027](https://github.com/WeepingAngeIs/zCarrryeverything/actions/runs/46604172027) |
| Original JAR artifact | [15465561786](https://github.com/WeepingAngeIs/zCarrryeverything/actions/runs/46604172027/artifacts/15465561786) |
| New fixture commit | 83160da97c846d0b27304e592c0925534eee072f |
| New native evidence artifact | [15571780579](https://github.com/WeepingAngeIs/zCarrryeverything/actions/runs/46810784971/artifacts/15571780579) |
| Native evidence ZIP bytes | **1,496,715** |
| Native evidence ZIP SHA-256 | 5297e5a250346b46af1deb2e2b10e3f7c3a761efd4b05ce3f3a1f644f750dbbd |

The production JAR was downloaded from the original artifact and was **not
rebuilt**. The downloader verified both the outer artifact and inner JAR.
Its exact receipt and JAR identity were unchanged before and after fixture
compilation. The actual Gradle task graph compiled only the separate fixtures
and prepared the three launch scripts; production compilation, resource
processing and packaging tasks were forbidden. Fixture build wiring differs
from the original build, while production source and target/JVM inputs remain
unchanged. Each game process independently identified the original loaded
archive, production class origins and resource hashes. The test fixture module
had its own separate origin and is absent from the delivered JAR.

## Actual runtime observed in all three JVMs

| Component | Observed runtime |
| --- | --- |
| Minecraft | **1.21.1** |
| NeoForge | **21.1.249** |
| Java feature / version | **21 / 21.0.13.1** |
| Java runtime and VM version | **21.0.13.1+2-LTS** |
| Java vendor | Eclipse Adoptium, pinned Temurin distribution |
| Carry Everything | **0.1.0-alpha.2**, original packaged archive above |
| Carry On | Loaded descriptor **2.2.6**, release file version **2.2.6.13** |
| Open Parties and Claims | **0.33.0** |

Carry On's loaded archive was **361,486 bytes**, SHA-256
d4f9576b6593db9486a89d35c1d84c31ee89141d99dbae2aa470350ab53c4e09.
OPAC's loaded archive was **1,903,256 bytes**, SHA-256
77eadbbb7cbd7298d9a99070ebde552b765dd91bdad5054c9f845a17d2931765.
Both integrations were present together on the dedicated server and both
native clients. The three runtime observations were valid with no errors,
and the selected/loaded production archive paths matched the receipt.

## Missing actual Fae inputs

The effective current **origins_fantasy:fae** origin/power profile, including
active resource/configuration overrides, is unavailable for this hosted
verification. Hosting permission for the exact **Origins Fantasy 1.1.3**
provider is also unconfirmed: its publisher page and released descriptor have
conflicting license labels. This records an unresolved input, not a final
legal determination. The public exact provider and **NeoOrigins 2.2.27** can
be identified; see [the public input audit](fae-input-audit.md).

No Origins/Fantasy code, data, archives, private profile files or recordings
were included in the fixture. Runtime mod lists confirmed that neither
NeoOrigins nor Origins Fantasy was loaded.

The fixture uses Minecraft's vanilla scale **base attribute**, **0.67 for
CarryA** and **1.0 for CarryB**, with vanilla reach. It does not run the
NeoOrigins size-power lifecycle, the public Fae's flat reach modifier,
other origin powers, or server-specific overrides. Every new report and
PNG sidecar retains:

- actualFaeTested: false
- controlledSizeOnly: true
- faeProfileStatus: missing-effective-profile-and-unconfirmed-provider-hosting

## Actual native gameplay results

The ten check entries include the initial three-JVM runtime proof. Setup and
observations use disposable fixture administration. Gameplay uses ordinary
consent commands, glove interactions through the native client game mode,
native movement keys, native door use, the ordinary drop command and the
passenger's actual sneak key. There is no traversal teleport, flight,
Spectator camera, reach extension or noPhysics shortcut.

| Case | Observed result |
| --- | --- |
| Scale and actual body dimensions | Server and both clients saw carrier scale 0.67, height 1.206 and width approximately 0.402; passenger scale 1.0, height 1.8 and width 0.6 |
| Head attachment | Ordinary glove interaction created one HEAD edge and one live seat, with normal passenger seated-render state |
| Head passage | Both actual boxes crossed the one-wide, three-high opening through native forward input |
| Head clearance | An opened ordinary two-high oak doorway safely stopped the taller combined body before the lintel; the passenger box top was approximately 2.446 blocks above the floor |
| Head drop | Ordinary drop cleared the edge/seat/passenger state, restored safe standing ground and independent native walking by approximately 3.45 blocks |
| Hand attachment | Ordinary glove interaction created one HAND edge and one live seat, without the seated render pose |
| Hand doorway | Native door use opened the oak door; both actual boxes moved entirely through its one-wide, two-high opening |
| Hand clearance | The held normal-size passenger stopped at the 1.5-high passage, while the smaller carrier's own box would fit |
| Native self-dismount | The actual sneak key cleared hand carry; the passenger reached safe ground, had no riding pose and independently walked approximately 3.45 blocks |
| Shutdown | Both clients quit normally and the dedicated server stopped normally; all exit codes were zero |

### Measurement boundaries

The server recorded actual boxes and health at each completed Post tick:

| Scenario | Observed ticks | Seated ticks | Block-collision detections | Hazard detections | noPhysics detections | Minimum health, each player |
| --- | --- | --- | --- | --- | --- | --- |
| HEAD | 310 | 209 | 0 | 0 | 0 | 20 |
| HAND | 273 | 191 | 0 | 0 | 0 | 20 |

The block-collision probe deflates each actual box by **0.002 blocks** as a
contact tolerance. The HAND stop's raw front coordinate was approximately
17.001330 at a passage beginning at x=17: this is within that tolerance, not
mathematically zero overlap. The evidence shows no detected overlap beyond
that contact tolerance, no suffocation/lava/fire observation and no health
loss. Both clients' actual boxes were checked at settled snapshots and capture
points. Transient client prediction or visual clipping between those samples
is **not excluded**.

## Five original in-game captures

All five images belong to **run 46810784971**, fixture commit
**83160da97c846d0b27304e592c0925534eee072f**, and the exact original production
JAR above. They are unedited 800 by 600 PNG captures from CarryB's native
Survival third-person camera, not generated pictures.

| Original filename | Visible scenario | PNG SHA-256 |
| --- | --- | --- |
| CarryB-controlled-size-standing-pair.png | Small carrier beside normal-size passenger, before attachment | 67c1358d296e97f3574850e6366c4a728a8411bfc470f4ea021d822e17648afa |
| CarryB-controlled-size-head-seat.png | Normal-size player seated on the small carrier's head | ee6dceff489390efae2bb6c84968aafc4da08a22b72bc6468c9d8a7faae819d3 |
| CarryB-controlled-size-head-clearance-stop.png | Head-seat pair halted at the open two-high doorway | 45e5933adf5786b6f7b8b7dec179843a152486eb29dcaa3ffbb6de5dad87497d |
| CarryB-controlled-size-hand-door-traversal.png | Held normal-size player after crossing the open oak doorway | 0300882661375f2cf483470ef99fc0503c42cdca400b3e5ae67623b00faf37d0 |
| CarryB-controlled-size-hand-clearance-stop.png | Hand-carried pair stopped at the low passage | 68d9b3836d15b11cda3c185a154f0a78a98c3d6768eae5b5b3a46d9efb096f82 |

The doorway traversal image is taken after crossing, with the oak doorway at
the edge of the view. Passage and recovery sequences are established by the
native input/state records, not by a still image alone. There is no separate
successful-run screenshot of post-dismount walking; its evidence is the
recorded native inputs and server/client observations.

## Preserved initial harness failure

[Run 46810277529](https://github.com/WeepingAngeIs/zCarrryeverything/actions/runs/46810277529),
commit **aa967155be02f4575a681994127a5a29537e8dad**, remains a failed gameplay
attempt. Its [original artifact 15570866345](https://github.com/WeepingAngeIs/zCarrryeverything/actions/runs/46810277529/artifacts/15570866345)
contains four original PNGs and the raw failed report.

The fixture reader indexed a vehicle field that Gson omits when its value is
null. HEAD stopped at the initial unmounted observation. The independent HAND
case passed attachment, doorway and low-clearance checks, then native sneak
safely detached the rider before the same reader error interrupted subsequent
verification. The correction changes only that one optional-field read;
all seat, geometry, health and ground checks remain. Production was unchanged.
The second run completed the previously interrupted narrow acceptance cases.
Both attempts' actual results and source identities remain separate in the
final consolidated evidence.

## Reused evidence and remaining scope

The completed core, house, Carry On and OPAC results in
[the matched-baseline checkpoint](verification-unyielding-baseline.md) remain
their original evidence. Their jobs and screenshots were not rerun for this
gap. The collector reuses exact original artifact/job IDs and adds the successful
size result plus the separately labeled failed attempt. It does not recursively
import earlier consolidated archives.

Historical 100-entity branching images remain from alpha.1 / NeoForge
21.1.268, [run 46520685887](https://github.com/WeepingAngeIs/zCarrryeverything/actions/runs/46520685887).
The matched alpha.2 build's 100-entity result is headless and has no screenshot.
Neither establishes 100 connected players. No new stress, house, portal,
claim, inventory, death, logout or restart suite was run for this gap.

This check does not establish full Cobblemon Unyielding compatibility or an
actual Fae result. The separate walking-house prototype remains disabled by
default with its previous mechanic and size limitations.

All game execution used the existing standard free GitHub-hosted workflow
and isolated branch. No live or Windows TEST installation, server change,
local build/game execution, paid runner, default-branch merge or release
was performed. The later evidence-only packaging run retains its own identity
in SOURCE.json and EVIDENCE-INDEX.json; it is not a new gameplay run.
