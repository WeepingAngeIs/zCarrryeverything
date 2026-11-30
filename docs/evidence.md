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
| Rendered 100-entity scene | 100 vanilla pigs in four outward comb arms, plus one actual player carrier; two connected NeoForge clients | Separate visual run/scope; it is not a screenshot of the earlier headless column |

No test here establishes 100 connected players, the actual Fae/Origins implementation, or the complete Cobblemon Unyielding pack. Scale-attribute coverage is explicitly a geometry proxy. Synthetic protection events and registered test entities are identified as fixtures. Actual Carry On, FTB and OPAC profiles identify their publisher versions and separate results.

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

## Current batch format

Each new visual job puts all its original PNGs and adjacent `.metadata.json`
files into one `carryeverything-visual-evidence-<run>` artifact. The metadata records:

- The scenario, topology, commit and Actions run.
- Exact PNG SHA-256 and byte length; images are not cropped, illustrated or annotated.
- Packaged production JAR SHA-256 and size, with every launched main class/resource byte-matched to that archive.
- Actual client camera and server snapshots immediately before and after capture.
- For the 100-entity scene, independent logical edges, unique live pigs, actual mounted passengers, unique seats and branch points.
- Actual living-entity renderer submissions for the captured frame. Submitting an entity does not prove every pixel of it is unobscured; inspect the original image too.

The observer uses a documented wider view distance for framing the whole tree.
Its visual profile is separate from the earlier headless timing sample. The
profile reports carry work and whole-server rolling tick timings independently;
no small timing difference is presented as a performance improvement without a
controlled measurement.

After the jobs finish, `carryeverything-evidence-batch-<run>` consolidates the
current reports/JAR/captures and the reused original headless/visual artifacts.
`EVIDENCE-INDEX.json` identifies each file's source run and hash and checks that
the visual job's packaged JAR matches the verified job's JAR when both are
available. Its README keeps the per-job outcomes. A packaging success does not
convert a failed gameplay job into a pass.

Only isolated test identities and fixture data are included. World/player save
files, authentication stores, downloaded Minecraft/mod assets and credentials
are excluded from the evidence package. The screenshots show the actual
Minecraft runtime and fixture scene; no external asset pack or generated image
is used to stand in for gameplay.
