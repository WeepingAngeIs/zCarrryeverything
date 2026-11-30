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

These protocol clients do **not** render a screen or run NeoForge client mods.
They cannot prove animations, camera behavior, UI appearance or exact Fae/Origins
integration. Scaled players test only Minecraft's scale geometry. No actual Fae
pack or third-party claims/dungeon mod artifacts were supplied in this repository;
those integrations remain unverified. The test entity is explicitly registered
as `carryeverything_test:fixture_pig`, not presented as a real modpack mob.

The 100-node logical graph test and a 100-live-entity test, when reported, are
separate from a 100-player stress test. Four connections are never reported as
100 players.

## Primary technical references

- NeoForge 1.21.1 GameTests: https://docs.neoforged.net/docs/1.21.1/misc/gametest/
- NeoForge optional payload behavior: https://github.com/neoforged/NeoForge/blob/1.21.1/src/main/java/net/neoforged/neoforge/network/registration/NetworkRegistry.java
- Payload registration: https://github.com/neoforged/NeoForge/blob/1.21.1/src/main/java/net/neoforged/neoforge/network/registration/PayloadRegistrar.java
- Protocol-client API: https://github.com/PrismarineJS/node-minecraft-protocol/blob/master/docs/API.md
- Packet schema: https://github.com/PrismarineJS/minecraft-data/blob/master/data/pc/1.21.1/protocol.json
