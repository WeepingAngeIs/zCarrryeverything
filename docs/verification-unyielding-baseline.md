# Matched Unyielding baseline: packaged runtime verified

The exact alpha.2 production JAR passed the main acceptance gate, the combined
native core suite, the separate combined native house suite, and the Carry On
profile in [run 46604172027](https://github.com/WeepingAngeIs/zCarrryeverything/actions/runs/46604172027).
Its original OPAC report also passed all four gameplay scenarios, but that job
failed during harness shutdown. **The targeted OPAC recheck passed all four
scenarios and 22 assertions with clean client, log and server shutdown** in
[run 46607345739](https://github.com/WeepingAngeIs/zCarrryeverything/actions/runs/46607345739).
The mixed-origin evidence collection also passed. The successful original jobs
are reused as exact artifacts; their gameplay and screenshots were not repeated.
Documentation-only delivery packaging retains its own run/commit in
`SOURCE.json` and `EVIDENCE-INDEX.json`, separate from the observed sources below.

All builds and game execution use the existing free GitHub-hosted workflow on
`work/carry-everything-1.21.1`. No installation, default-branch merge or release
has been performed by this verification.

## Exact production artifact

| Field | Observed identity |
| --- | --- |
| Production build commit | `765ea66cd8592478d16d2516a743ac5fe937e0b8` |
| Original build/gameplay run | `46604172027` |
| JAR | `carryeverything-0.1.0-alpha.2-neoforge-21.1.249.jar` |
| Byte size | **341,707** |
| SHA-256 | `e6b91b080ef8146687951995bf33001518908cb8eb5b2524a8c8c8e3d996d1bf` |
| Verified deliverable | [Original artifact 15465561786](https://github.com/WeepingAngeIs/zCarrryeverything/actions/runs/46604172027/artifacts/15465561786) |
| OPAC repair run/commit | [46607345739](https://github.com/WeepingAngeIs/zCarrryeverything/actions/runs/46607345739), `8f2a0feef454bd7d3bb9cffa560903930b307cf4`; passed, production/build/target inputs unchanged |
| Verified collection at repair commit | [Artifact 15466228175](https://github.com/WeepingAngeIs/zCarrryeverything/actions/runs/46607345739/artifacts/15466228175); final documentation-only packaging records its own identity |

The archive excludes the test fixture mod and third-party dependencies. The
loader-selected Carry Everything file in every observed game process was this
actual JAR. Representative production classes, client renderers and resources
resolved into its module/file, with exact entry hashes. The fixture had its own
separate origin. A development output directory or a merely copied, unloaded
JAR is not the basis for this result.

## Observed runtime and dependencies

The machine-readable target is `ci/target-baseline.json`. The following values
were read inside the running server and both native clients, including fresh
processes after each normal restart.

| Component | Observed runtime |
| --- | --- |
| Minecraft | **1.21.1** |
| NeoForge | **21.1.249** |
| Java feature / version | **21 / 21.0.13.1** |
| Java runtime and VM version | **21.0.13.1+2-LTS** |
| Java vendor | **Eclipse Adoptium**, from the pinned Temurin distribution |
| Carry Everything | **0.1.0-alpha.2**, actual packaged JAR above |
| Carry On | Loaded descriptor **2.2.6**, release file version **2.2.6.13** |
| Open Parties and Claims | **0.33.0** |

Carry On's actual loaded archive was 361,486 bytes, SHA-256
`d4f9576b6593db9486a89d35c1d84c31ee89141d99dbae2aa470350ab53c4e09`.
OPAC's actual loaded archive was 1,903,256 bytes, SHA-256
`77eadbbb7cbd7298d9a99070ebde552b765dd91bdad5054c9f845a17d2931765`.
The native `unyieldingTest` profile loaded both dependencies simultaneously.
Gradle's cached filenames differ from publisher download filenames; the runtime
version, exact bytes/hash and loader-selected path were observed together.

The native core report contains three process proofs: one dedicated server and
two actual rendered clients. The house report contains nine: the same three
roles across the initial launch and two ordinary process restarts. Each proof
was valid with no reported errors. Restart phases have new process identities;
the final standalone proof files match the last server/client processes.
Standalone and Carry On GameTest servers and standalone/OPAC protocol servers
retain their own separately scoped runtime proofs.

## Observed results and exact sources

| Component | Actual result | Original source |
| --- | --- | --- |
| Main build and archive inspection | Passed | [Job 142492611269](https://github.com/WeepingAngeIs/zCarrryeverything/actions/runs/46604172027/job/142492611269) |
| Unit tests | **8 passed** | Same main job |
| Server GameTests | **10 passed**, explicitly mock actors | Same main job |
| Standalone TCP acceptance | **25 scenarios / 121 assertions passed**, four connected protocol clients, including normal server restart | [Evidence artifact 15465003603](https://github.com/WeepingAngeIs/zCarrryeverything/actions/runs/46604172027/artifacts/15465003603) |
| Native combined core | **12 checks passed**, two rendered clients, three original PNGs | [Job 142492610806](https://github.com/WeepingAngeIs/zCarrryeverything/actions/runs/46604172027/job/142492610806), [artifact 15464798539](https://github.com/WeepingAngeIs/zCarrryeverything/actions/runs/46604172027/artifacts/15464798539) |
| Carry On server profile | **15 GameTests passed**: the ten baseline tests plus five provider checks | [Job 142492611250](https://github.com/WeepingAngeIs/zCarrryeverything/actions/runs/46604172027/job/142492611250), [artifact 15464519429](https://github.com/WeepingAngeIs/zCarrryeverything/actions/runs/46604172027/artifacts/15464519429) |
| Original OPAC protocol profile | **4 scenarios / 22 assertions passed; job failed in teardown** | [Job 142492611267](https://github.com/WeepingAngeIs/zCarrryeverything/actions/runs/46604172027/job/142492611267), [preserved original artifact 15465616035](https://github.com/WeepingAngeIs/zCarrryeverything/actions/runs/46604172027/artifacts/15465616035) |
| OPAC targeted recheck | **4 scenarios / 22 assertions passed; clean teardown; job success** | [Job 142503399592](https://github.com/WeepingAngeIs/zCarrryeverything/actions/runs/46607345739/job/142503399592), [artifact 15466776991](https://github.com/WeepingAngeIs/zCarrryeverything/actions/runs/46607345739/artifacts/15466776991) |
| Native combined house | **40 checks passed**, two rendered clients, six original PNGs, two normal restarts | [Job 142492611129](https://github.com/WeepingAngeIs/zCarrryeverything/actions/runs/46604172027/job/142492611129), [artifact 15465078661](https://github.com/WeepingAngeIs/zCarrryeverything/actions/runs/46604172027/artifacts/15465078661) |

These are distinct, partly overlapping suites; their counts are not combined
into a single number of unique gameplay cases. Native check totals include the
initial runtime proof and, for the house suite, each restart's runtime proof.

The original OPAC failure was `ERR_STREAM_WRITE_AFTER_END`: an expected client
disconnect callback wrote to the packet log after the harness had closed it.
All four scenarios had finished, and the Minecraft server exited normally.
The repair waits for each protocol end and actual socket close, closes RCON,
then awaits completion of the evidence stream. Real protocol, transport, stream
and timeout errors still fail the run. The original passed gameplay report and
failed job conclusion remain unchanged in the retained evidence.

The completed recheck records all four protocol clients' expected disconnects
and closed sockets, closed RCON, and a finished packet log. Its probe exit code
and normally stopped Minecraft server exit code are both zero. Its in-process
runtime proof is valid and observes the same 341,707-byte production JAR and
exact target/dependency identities.

The targeted collector uses exact original component/artifact/job IDs, checks
unchanged production/build/target/JDK inputs, and requires all current runtime
and archive identities to match the original JAR. Each PNG, report and runtime
proof keeps its own source run/commit. A later packaging commit or OPAC recheck
does not become the source of the reused native screenshots.

The verified repair collection was 16,362,074 bytes, SHA-256
`cf413ca5f240817149f458ad552d5abb0b60605776838218794ce2c4c3a59d8c`.
Its index contains 22 original PNGs, nine reports and two production JARs with
zero evidence errors. Those totals include explicitly historical captures,
reports, the alpha.1 archive and the original failed OPAC attempt; they are not
counts of new passing scenarios. Six selected components retain their exact
source jobs, and the failed original OPAC artifact has its own separate receipt.
Final documentation-only collection uses those original components again,
without recursively downloading this consolidated archive or replaying games.

## Core and house scope

The standalone server suite exercises normal interaction packets, consent,
nested head/shoulder/hand seating, a scale-attribute geometry proxy, seated
inventory/item switching/eating/mining, doors and clearance, safe drop/dismount,
root/middle/leaf logout and rejoin, death, and a loaded chunk-boundary roundtrip.
Actual Nether travel includes the whole eligible tree, a preflight denial and
a later veto after partial transfer, followed by rollback and grounding.
Block cases include filled-chest contents, claim/event denials, bedrock,
appropriate tools and obsidian time, Creative player-placed spawner gates,
and filled-chest custody across a real normal server restart.

The native core suite independently uses ordinary client game-mode methods,
native key input and inventory UI with Carry On and OPAC loaded. It observes
movement, no residual internal-push drift, head attachment, independent look,
seated mining/eating/inventory, and command/sneak dismount. Its three images show
head carrying, seated inventory and the post-dismount scene; they do not show
100 entities.

The house suite is a separately enabled experimental profile. Its fixtures
were built using real client block-placement actions, so the actor provenance
was observed through ordinary gameplay. It checks actual OPAC claims and party
membership, unclaimed/unallied source and destination denials, another player's
placement, a positive **three-block** automatic air-buffer scan, ambiguous-ground manual selection,
preview/confirmation and reservation witnesses. The Survival house had 55 cells;
the later Creative spawner house had **56 cells in a 4 × 4 × 4 boundary**.
Both full-house selections used the explicit manual-boundary fallback where
the ground made automatic selection ambiguous; the three-block fixture alone
establishes the positive automatic-scan result.

Two native players exercised a moving floor, independent interior walking,
solid wall contact and full-structure clearance. Spawner cases cover Survival,
mode changes, real claim denial, protection-event denial and prohibited
dimension transport. Normal owner logout, a held-house restart and a later
partial-placement restart preserve custody and exact delivered inventory
without replaying extracted contents.

Independent enumeration of actual server-world entities and both clients'
tracked entities observed **one / one / one house body while held**, and
**zero / zero / zero after placement and final recovery**, with bounded normal
network convergence and 10–12 stable ticks. This observes the actual world and
client views, separately from controller bookkeeping. The six original PNGs
include the candidate preview, reviewed house, carried exterior, placed house,
interior view and recovered world structure. The final image shows one placed
house without the former duplicate view. The interior image remains a close
wall/floor-corner view; it does not establish a broad room view. Collision and
movement evidence comes from the native inputs and independent state checks.

## Current headless stress and timing boundaries

The matched build's headless stress used 100 carried fixture mobs in an
all-head-seat column, 102 total fixture mobs and four connected protocol clients.
Actual graph edges, live seats, cap/cycle rejection and cleanup were checked.
It has no screenshot and does not establish 100 connected players.

| Measurement in original run 46604172027 | Samples | Mean | Maximum |
| --- | --- | --- | --- |
| CarryManager service work, 100 carried entities | 200 ticks | **0.279796 ms/tick** | **0.554793 ms** |
| Server phase, same-population idle baseline | Last 100 ticks | **1.039294 ms/tick** | **2.037623 ms** |
| Server phase during sustained 100-entity carry | Last 100 ticks | **1.006803 ms/tick** | **1.648797 ms** |
| House server phase, idle baseline | Last 100 ticks | **1.120328 ms/tick** | **4.310690 ms** |
| House server phase, before movement sample | Last 100 ticks | **5.034878 ms/tick** | **60.027420 ms** |
| House server phase, after movement sample | Last 100 ticks | **4.924192 ms/tick** | **15.691450 ms** |

The test-only server phase is `ServerTickEvent.Pre` at HIGHEST priority through
`Post` at LOWEST priority. It includes the vanilla tick body and NORMAL Post
services, but excludes work before/after those boundaries and later same-priority
handlers. It is not whole-process cost. Minecraft's separately recorded native
timing ring ends before NeoForge server Post services; historical
`wholeServer*` field names do not expand its scope.

For the house movement interval, subtracting cumulative work totals gives
**3.509391 ms per controller tick over 65 ticks** and **74.686308 microseconds
per planner call over 260 calls**, with 63 committed moves. Controller work
includes its hooks/checkpoints; the planner is a narrower component. Neither
cumulative maximum changed during this interval, so it would be incorrect to
label either maximum an interval peak. The rolling 100-tick phase windows
overlap and include ticks outside that 65-tick interval. The observed
60.027420 ms phase spike is retained. These short runner-specific samples do
not establish a capacity guarantee or a controlled performance improvement.

## Historical evidence and remaining limits

The original rendered 100-pig branching scene remains
[run 46520685887](https://github.com/WeepingAngeIs/zCarrryeverything/actions/runs/46520685887),
commit `c198105585733f0efb25409ff2a177a769e146c8`, alpha.1 SHA-256
`76c76bf74c3f3f8358d141965b309354f11e39588cbbc9c0547e4fe2febb5dc0`.
It has four outward comb branches and two connected clients. Its original PNGs
are reused unchanged and do not depict the matched-target rebuild or its
headless column. [The earlier alpha.2 checkpoint](verification-46536118185.md)
used NeoForge 21.1.268, OPAC 0.34.1 and development-output byte matching; its
341,662-byte JAR and FTB results remain historical.

The actual Fae/Origins implementation and complete Cobblemon Unyielding pack
remain unverified. Scale-attribute fixtures are geometry proxies. No current
result establishes 100 connected players, forced mob-chunk unload/reload,
abrupt power-loss recovery or the 64-cell house limit. The largest house here
was 56 cells. The prototype remains disabled by default, translation-only and
uses frozen block mechanics; house rotation/dimension transport, live moving
inventories/redstone/spawning and arbitrary modded block entities are outside
this checkpoint. Current combined Carry On/OPAC evidence does not update the
historical FTB result. See [evidence scope](evidence.md) and the
[profiling addendum](profiling-scope.md) for the original sources and boundaries.
