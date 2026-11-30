# Hosted acceptance evidence

All builds, launches and tests run on GitHub-hosted runners. `run_network_probe.py`
refuses to run outside GitHub Actions and creates an isolated world under `build`.

The test source set is a separate `carryeverything_test` mod. It is excluded from
the distributable JAR. Its administrative fixture commands are registered only
with `-Dcarryeverything.ci=true` and require server permission level 4.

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

## Optional real-provider profiles

`CARRY_TEST_FTB=true bash ci/run-network-tests.sh` launches the server with
`-PftbTest` and runs the two focused FTB scenarios instead of the standalone
suite. Four actual TCP clients use ordinary `/ftbteams` and `/ftbchunks` commands
to create a party, claim a chunk, invite another player and join the party.
Public FTB API observations record claim owner, membership, ally status, edit
rights, interaction rights and admin bypass. Both positive and negative controls
require normal protection with bypass disabled. Source pickup and destination
placement are actual client interactions; fixture code neither creates claims
nor modifies FTB settings.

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
- Protocol-client API: https://github.com/PrismarineJS/node-minecraft-protocol/blob/master/docs/API.md
- Packet schema: https://github.com/PrismarineJS/minecraft-data/blob/master/data/pc/1.21.1/protocol.json
- Carry On pinned official release: https://modrinth.com/mod/carry-on/version/PV8oLZ1q
- Carry On event/API source audited for the compatibility fixture: https://github.com/Tschipp/CarryOn/tree/9f1cf66c8fe4c4192f62b0b15da30b5f6e845f9a
