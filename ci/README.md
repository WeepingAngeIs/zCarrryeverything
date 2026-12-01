# Hosted acceptance evidence

All builds, launches and tests run on GitHub-hosted runners. `run_network_probe.py`
refuses to run outside GitHub Actions and creates an isolated world under `build`.

The test source set is a separate `carryeverything_test` mod. It is excluded from
the distributable JAR. Its administrative fixture commands are registered only
with `-Dcarryeverything.ci=true` and require server permission level 4.

## New target and packaged-JAR runtime proof

The target-baseline rebuild requires Minecraft 1.21.1, NeoForge 21.1.249,
Java runtime 21.0.13.1+2-LTS, Carry On 2.2.6 and OPAC 0.33.0. The machine-readable
target is maintained in `ci/target-baseline.json`. Build declarations describe
intent; reports must also observe the actual loaded runtime.

Both native suites use the combined `unyieldingTest` profile. The production mod
must be loaded from the actual packaged player JAR, with the fixture mod kept
separate. Each server/client process records JVM version/runtime/vendor, loaded
Minecraft/NeoForge/mod versions, the loader-selected production file's path,
SHA-256 and size, and representative class/resource origins. The harness rejects
development-output substitution or a mismatch with the delivered production
archive. The same checks apply after normal restarts. Required dependency files
are identified by runtime version and hash, rather than a Gradle declaration or
the mere presence of a downloaded file.

The old native reports' `matchedMainOutputFiles` and ModDev `launchMode` record
development-output byte matching. Preserve those reports as historical evidence;
do not turn that older check into a packaged-JAR launch claim. New runtime gates
must pass before any rebuilt-target compatibility result is reported.

The first matched run, `46604172027` / `765ea66cd8592478d16d2516a743ac5fe937e0b8`,
passed the main gate, native core (12 checks), native house (40) and Carry On
profile (15 GameTests). Its OPAC report passed all four scenarios, but a late
expected disconnect callback failed after the packet stream had closed. The
targeted recheck `46607345739` passed four scenarios and 22 assertions with
clean protocol, RCON, packet-log and server shutdown. Successful jobs are reused
without replay, and the failed original
OPAC artifact is retained with its actual job conclusion.

## Evidence boundaries

The network probe uses four independent TCP connections and the Minecraft 1.21.1
login, configuration and play protocols. These produce real connected
`ServerPlayer` instances. Attach, movement, turning, hotbar switching, inventory
clicks, item use, mining and block interaction are client packets. Setup and
read-only state snapshots use the test-only administrative command through
localhost RCON. Server-side GameTests are labeled separately and never represented
as multiplayer-client coverage.

The client retains only the recipe-discovery packet as opaque bytes because its
vanilla recipe decoder cannot interpret NeoForge's custom ingredient codecs.
The exact payload and SHA-256 are recorded in the evidence. Recipe discovery and
crafting are consequently outside this network suite. Inventory, item use,
entity interaction and every other packet retain their normal decoders; any
unexpected partial decoding, client disconnect or RCON failure aborts the suite.
RCON commands and completion markers are serialized after a response, avoiding
Minecraft's one-request-per-read RCON limitation.

Final shutdown waits for both the protocol client's `end` event and its actual
socket `close`, then closes RCON and awaits the packet stream's finish. The
report is finalized only after these barriers. Unexpected disconnects and all
protocol, socket, stream and timeout errors remain failures; an expected logout
does not suppress transport errors. This prevents the observed OPAC logging race
without weakening any gameplay assertion.

Portal negatives are separate: the first refuses a member during preflight;
the second permits preflight and vetoes that member's second travel event after
earlier members have actually changed dimensions. Received dimension packets and
final server snapshots prove partial transfer, rollback and safe grounding. A
low top-slab ceiling test uses normal crouch input and a hand passenger hitting
a wall to check that clearance correction preserves the crouching pose.
Root, middle and leaf logout/rejoin cases check the distinct affected branches.
A normal movement roundtrip crosses the loaded x16 chunk boundary and compares
the exact rider and seat UUID sets. This does not claim an unloaded-chunk test.

After the standalone scenarios, if the server and connections remain healthy,
the probe acquires a filled chest and
saves its expected contents and owner UUID. The launcher issues a normal RCON
`stop`, requires a clean server-process exit, then launches the same world again.
The same TCP identities rejoin and place the journaled chest without fixture
reset. `server-lifecycle.json`, two server logs, changed boot identifiers, and
the exact before/after payload comparison record the real restart boundary.
An earlier ordinary assertion failure remains a failed overall run but does
not suppress this independent restart check. A broken connection, failed
checkpoint, or abnormal process exit prevents a persistence success claim.

These protocol clients do **not** render a screen or run NeoForge client mods.
They cannot prove animations, camera behavior, UI appearance or exact Fae/Origins
integration. Scaled players test only Minecraft's scale geometry. No actual Fae
pack or dungeon mod artifacts were supplied in this repository. The optional
FTB profile below uses actual publisher artifacts; the standalone profile uses
explicit synthetic protection events. The test entity is explicitly registered
as `carryeverything_test:fixture_pig`, not presented as a real modpack mob.

The 100-node logical graph test and a 100-live-entity test, when reported, are
separate from a 100-player stress test. Four connections are never reported as
100 players.

Stress evidence records CarryManager's own work separately from Minecraft's
rolling `getTickTimesNanos()` ring. That vanilla ring excludes NeoForge server
Post handlers, including the carry services; historical `wholeServer*` names
do not change its boundary. The test-only `serverPhaseMetrics` ring measures
Pre at HIGHEST priority through Post at LOWEST priority, including NORMAL Post
handlers but excluding work outside those points and any later same-priority
handler. Neither measurement is whole-process cost. Idle samples use the same
four players and 102 fixture mobs; the carrying sample follows 200 ticks with
100 carried entities. These short runner-specific samples do not establish
100-player performance, a capacity guarantee or a controlled speed improvement.

The rendered-client `real-client-stress` fixture prepares 100 visible vanilla
pigs for a separate screenshot run. It provides four groups of 25: each group
has a 13-pig hand spine and 12 head leaves. Actual commands assemble 96 internal
edges, and the real carrier's glove interactions add the head, left shoulder,
right shoulder and hand roots. The resulting shape has four outward comb
branches, 48 nested branch points and 101 total nodes including the player.
Every snapshot reports the actual graph separately from independently enumerated
live seat entities, unique passengers and duplicate passenger occurrences.
Fixture preparation alone is not evidence that this assembly or a screenshot
succeeded; the rendered-client report must contain those observations.

## Optional real-provider profiles

The target rebuild's compatibility matrix is Carry On and OPAC. The FTB controls
described below remain available, but their previous passing report is historical
and is not part of the new combined target's runtime claim. The combined native
profile loads Carry On 2.2.6 and OPAC 0.33.0 simultaneously; separate provider
profiles alone cannot establish that combined execution.

`CARRY_TEST_FTB=true bash ci/run-network-tests.sh` launches the server with
`-PftbTest` and runs the two focused FTB scenarios instead of the standalone
suite. Four actual TCP clients use ordinary `/ftbteams` and `/ftbchunks` commands
to create a party, claim a chunk, invite another player and join the party.
Public FTB API observations record claim owner, membership, ally status, edit
rights, interaction rights and admin bypass. Both positive and negative controls
require normal protection with bypass disabled. Source pickup and destination
placement are actual client interactions; fixture code neither creates claims
nor modifies FTB settings.

These clients implement NeoForge's optional `c:version`/`c:register` negotiation
and advertise only seven FTB Chunks payloads with complete strict decoders:
general claim counts, server identity, player visibility, single/multiple chunk
updates, distant player positions, and death positions. Decoded state is retained
in the report and compared with the actual claim owner/team. Unsupported FTB UI
channels remain unadvertised; malformed or unexpected FTB packets fail the run.
This is an explicit optional protocol consumer, not a claimed NeoForge client.

`CARRY_TEST_OPAC=true bash ci/run-network-tests.sh` launches `-PopacTest` and
checks the actual Open Parties and Claims release. Non-op CarryB creates its
claim with `/oclaims claim`; owner pickup/placement succeeds while unrelated
CarryA is denied at both source and destination. Admin and moderator modes must
remain off. A third case checks an actually player-placed Creative spawner with
the same owner/stranger controls and exact contents. A fourth carries an unallied
player through the owner's source portal: the passenger's missing source access
must stop the whole tree even though the Nether destination is unclaimed. The
owner's solo portal trip supplies a normal positive control. OPAC's optional client
channel is intentionally unadvertised: its official packet sender supports this
and the probe does not claim to test OPAC's graphical interface.

`-PcarryonTest runGameTestServer` adds five tests only when the real Carry On JAR
is present. Its required network channels prevent the vanilla-compatible TCP
clients from joining that profile. These tests therefore use explicitly mock
actors, ordinary Player interaction methods, and Carry On's real event handlers.
They verify main/offhand glove ownership, ordinary Carry On pickup/placement,
existing cargo preservation, and prevention of conflicting pickup/stacking.
The upstream server key flag and elapsed actor tick count are fixture inputs;
no real keybinding or rendered-client behavior is claimed.

## Primary technical references

- NeoForge 1.21.1 GameTests: https://docs.neoforged.net/docs/1.21.1/misc/gametest/
- NeoForge optional payload behavior: https://github.com/neoforged/NeoForge/blob/1.21.1/src/main/java/net/neoforged/neoforge/network/registration/NetworkRegistry.java
- Payload registration: https://github.com/neoforged/NeoForge/blob/1.21.1/src/main/java/net/neoforged/neoforge/network/registration/PayloadRegistrar.java
- Whole-server tick timing API: https://github.com/neoforged/NeoForge/blob/1.21.1/src/main/java/net/neoforged/neoforge/server/command/TPSCommand.java
- Protocol-client API: https://github.com/PrismarineJS/node-minecraft-protocol/blob/master/docs/API.md
- Packet schema: https://github.com/PrismarineJS/minecraft-data/blob/master/data/pc/1.21.1/protocol.json
- Carry On pinned official release: https://modrinth.com/mod/carry-on/version/PV8oLZ1q
- Carry On event/API source audited for the compatibility fixture: https://github.com/Tschipp/CarryOn/tree/9f1cf66c8fe4c4192f62b0b15da30b5f6e845f9a

## Evidence content and privacy boundary

Upload only the production deliverable, selected fixture logs/reports, original
PNG captures and their metadata. Runtime manifests use an allowlist of JVM/mod
identity fields. They must not dump the environment, authentication arguments or
all system properties. Downloaded Minecraft/dependency JARs, assets, libraries,
world/chunk saves and player data remain outside the evidence artifact; runtime
dependencies are represented by version, original source and cryptographic hash.
Fixture identities are isolated CI identities, not copied live players.

The collector verifies exact source artifact IDs, ZIP digests and extraction
receipts, rejects recursively imported prior batches, and keeps current core,
current house and historical captures distinct. A targeted `[opac-recheck]`
run uses `ci/reuse-verification.json` to select the five successful original
components and only the new OPAC component. It first checks that production
source, build inputs, target baseline and JDK setup have not changed. Every
selected artifact has a source record containing its component kind, original
run/commit, exact job and reuse flag; every current report, PNG sidecar and JVM
proof is validated against its own origin and the same original production JAR.
Original failures are downloaded separately with their own verified receipts
and unchanged reports, even when gameplay passed before teardown failed.

Future evidence-only collections can pin a `components` array in
`ci/evidence-source.json`, with an exact artifact ID and job ID for each source.
The collector does not relabel reused native screenshots or runtime proofs with
the repair or packaging commit. A fresh run's results never inherit a different
build's pass counts. See
[`verification-unyielding-baseline.md`](../docs/verification-unyielding-baseline.md)
for exact observed results, original source links and remaining limits.
