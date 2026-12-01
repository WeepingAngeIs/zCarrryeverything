# Test evidence and original in-game captures

All game execution and builds use this repository's standard free GitHub-hosted workflow on the isolated development branch. Evidence does not imply an installation or approval to use this experimental build on a live server.

## Different evidence types

| Evidence | Actual execution | Visual evidence |
| --- | --- | --- |
| Unit tests | Pure logical carry graph and pickup-progress policy | No screenshot |
| GameTests | NeoForge server with explicitly mock actors using ordinary interaction methods | No screenshot |
| Network acceptance | Four independent TCP clients creating real ServerPlayers; normal interaction, movement, inventory, item, dig and command packets | No screenshot; these protocol clients do not render |
| Rendered client acceptance | Two actual Minecraft 1.21.1 NeoForge clients using normal game-mode methods, native key input and inventory screens | Original PNGs plus scenario sidecars and independent server state |
| Headless 100-entity stress | 100 carried registered test mobs in an all-head-seat column, with four connected protocol clients | No screenshot |
| Historical rendered 100-entity scene | 100 vanilla pigs in four outward comb arms, plus one actual player carrier; two connected NeoForge clients | Original alpha.1 visual run; it is not a screenshot of a new build or the headless column |

No test here establishes 100 connected players, the actual Fae/Origins implementation, or the complete Cobblemon Unyielding pack. Scale-attribute coverage is explicitly a geometry proxy. Synthetic protection events and registered test entities are identified as fixtures. Actual Carry On, FTB and OPAC profiles identify their publisher versions and separate results.

## Matched-target runtime and component origins

The new alpha.2 target is **Minecraft 1.21.1, NeoForge 21.1.249, Java runtime
21.0.13.1+2-LTS, Carry On 2.2.6 and Open Parties and Claims 0.33.0**. The
[target-baseline checkpoint](verification-unyielding-baseline.md) now records
actual packaged-JAR execution from commit
`765ea66cd8592478d16d2516a743ac5fe937e0b8`,
[run 46604172027](https://github.com/WeepingAngeIs/zCarrryeverything/actions/runs/46604172027).
The 341,707-byte JAR is
`carryeverything-0.1.0-alpha.2-neoforge-21.1.249.jar`, SHA-256
`e6b91b080ef8146687951995bf33001518908cb8eb5b2524a8c8c8e3d996d1bf`.
The main gate passed eight unit tests, ten server GameTests and 25 TCP scenarios
with 121 assertions; native core passed 12 checks, native house passed 40, and
the Carry On server profile passed 15 GameTests. These suite counts overlap and
are not a total of distinct gameplay cases.

The original OPAC report passed four scenarios and 22 assertions, but its job
failed in protocol-log teardown. Its original report, exact artifact and failed
job conclusion remain preserved. The targeted harness repair is
[run 46607345739](https://github.com/WeepingAngeIs/zCarrryeverything/actions/runs/46607345739),
commit `8f2a0feef454bd7d3bb9cffa560903930b307cf4`; it passed all four scenarios
and 22 assertions with all four sockets, RCON and the packet log closed and
probe/server exit codes zero. Its original
[artifact 15466776991](https://github.com/WeepingAngeIs/zCarrryeverything/actions/runs/46607345739/artifacts/15466776991)
retains the recheck origin and same production JAR identity. The
[verified collection at the repair commit](https://github.com/WeepingAngeIs/zCarrryeverything/actions/runs/46607345739/artifacts/15466228175)
passed with zero evidence errors; final documentation-only packaging records
its own identity in `SOURCE.json` and `EVIDENCE-INDEX.json`.
Only OPAC was rechecked. The five successful original
components, including the deliverable and native screenshots, are reused by
exact artifact/job ID without replaying their tests.

The previous checkpoint used NeoForge 21.1.268 and OPAC 0.34.1; its passing
counts and binary hash remain separate from this matched-target result.

The earlier rendered jobs launched ModDev development classes/resources and
compared their bytes against the archive. That remains accurately described as
**development-output byte matching**. The matched native jobs loaded the actual
player-facing production JAR. Each running server and both running clients
reported the loader-selected mod file, its SHA-256 and byte size, representative
production class/resource origins, exact loaded mod versions and actual JVM
identity. The delivered JAR must agree with all three processes; a successful
build, a copied file in `mods`, or a declared dependency is not runtime proof.
The house suite's two normal restarts produced fresh valid observations from
all three new processes: nine process proofs in total. Core has three. The
original runtime proof files preserve exact JVM/dependency values and origins.

Both new native suites use `unyieldingTest`, with Carry On 2.2.6 and OPAC 0.33.0
loaded together. Core carrying and the disabled-by-default house prototype keep
separate reports, assertions and original screenshots. Standalone and OPAC TCP
tests remain explicitly protocol-client evidence; Carry On's required channels
are exercised by native clients. FTB results remain historical unless a separate
new FTB run actually occurs. None of these profiles supplies the full target
modpack or the actual Fae implementation.

The historical 100-pig branching images below are preserved unchanged. New
headless column measurements identify their own server runtime and JAR. Reusing
an old branching image does not verify the same geometry on the rebuilt target.

The matched house report independently observed one actual house body in the
server world and each client while held, then zero after placement/recovery.
Its positive automatic scan was a three-block air-buffer fixture. The 55/56-cell
house selections used the manual fallback for an ambiguous ground boundary.
The six original house PNGs retain their own metadata and exact JAR hash. The
final image shows the recovered world structure without the previous duplicate
view. The interior capture is a close wall/floor corner, so native input and
independent position/collision assertions provide the interior movement evidence.

## Reused original evidence

The first saved in-game PNG is `CarryA-head-carry.png` from commit
`3a67b17190b324220e69228cb886ce3ebd4a344f`,
[run 46515225082](https://github.com/WeepingAngeIs/zCarrryeverything/actions/runs/46515225082).
Its original bytes are in
[carryeverything-rendered-clients-46515225082](https://github.com/WeepingAngeIs/zCarrryeverything/actions/runs/46515225082/artifacts/15424187508).
SHA-256: `67ad1fefcbbcae4ffce1be62de5b0976c2be952061f85c1d18ca3f72fda0460e`.

That capture shows one head-seated player viewed by another actual client. It exposed a visible gap above the carrier's head. The job subsequently failed a movement observation made before the next seat update; a screenshot is not evidence that the entire job passed. The subsequent geometry refinement uses the rider's native scaled vehicle attachment in the physical feet/collision calculation.

The original 100-entity headless result belongs to the same commit/run, in
[carryeverything-evidence-46515225082](https://github.com/WeepingAngeIs/zCarrryeverything/actions/runs/46515225082/artifacts/15424852488).
It has **no screenshot**. Its all-head-seat column, graph count, live seat count, cap/cycle rejection and timing results remain separate from the later branching visual scene. Historical jobs are not rerun merely to reproduce their evidence.

[Run 46517307096](https://github.com/WeepingAngeIs/zCarrryeverything/actions/runs/46517307096),
commit `9f9cff59294568c54c750b9762a58ef61889adcc`, passed ten rendered-client checks,
with normal client/server shutdown. Its three original captures show head seating,
seated inventory, and the scene after self-dismount:
[carryeverything-rendered-clients-46517307096](https://github.com/WeepingAngeIs/zCarrryeverything/actions/runs/46517307096/artifacts/15424993955).
This is two-player visual evidence; it does not show 100 entities. Other jobs in
that run had independent failures, retained in their reports.

### Completed 100-entity branching capture

[Run 46520685887](https://github.com/WeepingAngeIs/zCarrryeverything/actions/runs/46520685887),
commit `c198105585733f0efb25409ff2a177a769e146c8`, passed fourteen native-client
checks and saved the original wide and close 100-pig captures in
[carryeverything-visual-evidence-46520685887](https://github.com/WeepingAngeIs/zCarrryeverything/actions/runs/46520685887/artifacts/15428041318).
The exact alpha.1 production JAR SHA-256 is
`76c76bf74c3f3f8358d141965b309354f11e39588cbbc9c0547e4fe2febb5dc0`.

This is a **branching scene**, with four outward arms, 100 carried vanilla pigs
and one Survival player root. Two actual clients were connected. Independent
counts cover unique live riders, unique seats, native mounted passengers,
logical edges and the observer's renderer submissions. It has 49 head seats,
49 hand seats, one left and one right shoulder seat, and depth 13. The scene was
built through 96 production seating commands and four ordinary glove
interactions, without injecting a graph.

- `CarryB-100-entities-not-100-players-wide-branches.png`:
  `dc155a66f9d30b0a17fd153f2504d16d75c0792a03736d74b46f12bbab207ac1`.
- `CarryB-100-entities-not-100-players-close-seats.png`:
  `84f780a4727196b9c33d5c8463e048191aa2e26d257d5d1d3062ff633a5887b9`.

Those completed captures are reused unchanged in subsequent evidence batches.
They identify the alpha.1 build they actually show; they are not relabelled as
screenshots of later alpha.2 house work. A longer native idle observation in
run 46529701528 subsequently exposed internal rider/carrier pushing after
walking stopped. The next source revision adds a narrow same-tree push guard
and an explicit native idle regression. The original capture remains evidence
of its recorded scenario, not proof that every later-discovered issue was absent.

### First rendered house checkpoint

[Run 46529701528](https://github.com/WeepingAngeIs/zCarrryeverything/actions/runs/46529701528),
commit `b484038ee1ee1a04de06809afdfde6c28802b21e`, built alpha.2 with SHA-256
`079ace37879885f42ccfb6dd9a04777b2df099b74d317f0ade2efb53507a9860`.
Its main gate passed 25 network scenarios, nine server GameTests and normal
single-block custody restart recovery. Carry On and OPAC compatibility passed;
the separate FTB and rendered core jobs had retained failures.

The house job passed nineteen native-client checks before its sideways interior
walk stopped against the fixture's adjacent spawner. The real moving floor kept
the occupant supported with full health. The original assertions are retained;
the next fixture moves the occupant into a verified clear lane with ordinary
walking input before testing lateral movement.

Four original PNGs in
[carryeverything-house-visual-evidence-46529701528](https://github.com/WeepingAngeIs/zCarrryeverything/actions/runs/46529701528/artifacts/15431018672)
show a positive three-cell automatic scan, the reviewed 55-cell house, that
house above a walking Survival carrier, and its authorized real-block placement.
Its chest payload was verified exactly. The later 56-cell Creative spawner
house lift was reached, but the interior movement assertion, interior screenshot,
profiling and house restart/partial-placement checks had not yet passed in this
run. Consult later reports for those outcomes.

## Current batch format

Each new core visual job puts all its original PNGs and adjacent `.metadata.json`
files into `carryeverything-visual-evidence-<run>`; the house job uses
`carryeverything-house-visual-evidence-<run>`. Both are collected in the single
named batch artifact below. The metadata records:

- The scenario, topology, commit and Actions run.
- Exact PNG SHA-256 and byte length; images are not cropped, illustrated or annotated.
- Production JAR SHA-256, size and verification mode: historical development-output byte matching remains distinct from new in-process proof that the packaged JAR was actually loaded.
- For the new target, the observed server/client JVM identities, loaded dependency versions and source JAR identities, checked against the explicit target baseline.
- Actual client camera and server snapshots immediately before and after capture.
- For the 100-entity scene, independent logical edges, unique live pigs, actual mounted passengers, unique seats and branch points.
- Actual living-entity renderer submissions for the captured frame. Submitting an entity does not prove every pixel of it is unobscured; inspect the original image too.

The observer uses a documented wider view distance for framing the whole tree.
Its visual profile is separate from the earlier headless timing sample. The
profile reports carry work and Minecraft's built-in rolling timing ring
independently. That ring excludes NeoForge's later server Post handlers, where
the carry services run; historical `wholeServer*` labels overstate its scope.
Read the [timing and visual-review addendum](profiling-scope.md). No small timing
difference is presented as a performance improvement without a controlled
measurement, and a passing numeric suite does not supersede an observed visual
defect.

After the jobs finish, `carryeverything-evidence-batch-<run>` consolidates the
current reports/JAR/captures and the reused original headless/visual artifacts.
`EVIDENCE-INDEX.json` identifies each file's source run and hash and checks that
the visual job's packaged JAR matches the verified job's JAR when both are
available. Its README keeps the per-job outcomes. A packaging success does not
convert a failed gameplay job into a pass.

The collector retains the production build, verification/recheck run, packaging
run and each component's original artifact/job IDs separately.
`selectedArtifacts[].source` records `kind`, `runId`, `commit`, `job` and `reused`.
Reports, PNG metadata and runtime proofs are checked against that component's
original identity; every current production archive must match the selected
main JAR. `preservedFailures` keeps the original OPAC teardown failure outside
the selected successful components, without editing its report. A subsequent
evidence-only manifest can pin a `components` array with mixed original sources.
New target-runtime requirements apply to new current reports;
historical reports and PNGs keep their original launch mode, dependency versions
and limits. The evidence-only manifest pins inspected original component
artifact/job IDs; it never relabels the older checkpoint as a new build.

Only isolated test identities and fixture data are included. World/player save
files, authentication stores, downloaded Minecraft/mod assets and credentials
are excluded from the evidence package. The screenshots show the actual
Minecraft runtime and fixture scene; no external asset pack or generated image
is used to stand in for gameplay.
