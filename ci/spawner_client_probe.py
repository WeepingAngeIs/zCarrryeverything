"""One non-op Survival spawner denial and its matched native Creative control."""
from __future__ import annotations

import client_probe as native

SOURCE = [2, 65, 0]
DESTINATION = [4, 65, 0]


def role_and_claim(snapshot, mode):
    player = snapshot["actors"]["CarryA"]
    native.require(snapshot["stage"] == "real-client" and set(snapshot["actors"]) == {"CarryA", "CarryB"},
                   "Spawner check requires the existing two-client disposable fixture")
    native.require(player["realPlayer"] and player["gameMode"] == mode and not player["operator"]
                   and not player["operatorCommands"], "The tested player is not the expected non-op game mode")
    native.require(all(not p["operator"] and not p["operatorCommands"] for p in snapshot["actors"].values()),
                   "A fixture player unexpectedly retained operator access")
    claim = snapshot["opac"]["players"]["CarryA"]["source"]
    native.require(snapshot["opac"]["version"] == "0.33.0" and claim["ready"] and claim["claimed"]
                   and claim["owner"] == player["uuid"] and claim["fullAccess"]
                   and not claim["adminMode"] and not claim["moderatorMode"],
                   "The native control must own the actual OPAC claim with all bypass modes off")
    native.require(snapshot["edgeCount"] == snapshot["liveSeatEntities"] == snapshot["actualSeatedRiders"] == 0,
                   "An unrelated carry seat is present")
    native.require(all(value == 0 for value in snapshot["denials"].values()), "This check must not use synthetic denial flags")
    native.require(snapshot["nativeBlocks"]["droppedSpawnerItems"] == 0, "A spawner was duplicated into an item drop")
    native.require(all(p["health"] == 20 and p["safeGround"] for p in snapshot["actors"].values()),
                   "A fixture player left safe ground or took damage")


def received_interaction(snapshot, since, mode, position, item="carryeverything:carry_glove"):
    matches = [event for event in snapshot["nativeBlocks"]["interactions"][since:]
               if event["player"] == "CarryA" and event["position"] == position
               and event["gameMode"] == mode and event["item"] == item
               and not event["operator"] and not event["operatorCommands"]]
    native.require(bool(matches), "The ordinary native block use did not reach the server as the expected non-op player")
    return matches


def captured(report, rcon, client, label, scenario):
    client.command("camera", mode="FIRST_PERSON")
    return native.capture(report, rcon, client, scenario, label,
                          "Two real native clients; one ordinary player-placed spawner; non-op Survival and Creative controls")


def run_spawner_suite(rcon, a, b, report):
    try:
        run_case(rcon, a, b, report)
    except Exception as error:
        report["spawnerFailure"] = {"error": str(error)}
        try:
            report["spawnerFailure"]["server"] = rcon.fixture()
            if a.state().get("connected"):
                native.capture(report, rcon, a, "Non-op spawner failure observation", "nonop-spawner-failure")
        except Exception as observation_error:
            report["spawnerFailure"]["observationError"] = str(observation_error)
        native.save(native.EVIDENCE / "report.json", report)
        raise


def run_case(rcon, a, b, report):
    native.trace("stage", name="native-nonop-spawner-mode-boundary")
    report["clients"] = {c.name: c.state() for c in (a, b)}
    native.require(all(s.get("renderedWorldFrames", 0) >= 10 for s in report["clients"].values()),
                   "Both actual native clients must render before the check")
    report["rendered"] = True
    report["realNeoForgeClients"] = 2
    rcon.fixture("setup real-client")
    # Existing disposable fixture preparation only. No tested block is placed,
    # removed, or moved by RCON or direct product APIs.
    rcon.command("tp CarryB 8.5 65 0.5")
    rcon.command("deop CarryA")
    rcon.command("deop CarryB")
    rcon.command("gamemode creative CarryA")
    a.command("command", text="oclaims claim")
    native.snapshot_when(rcon, lambda s: s["opac"]["players"]["CarryA"]["source"].get("owner")
                         == s["actors"]["CarryA"]["uuid"], "Non-op native claim command did not establish ownership")
    rcon.command("item replace entity CarryA hotbar.0 with minecraft:spawner 1")
    a.command("select", slot=0)
    a.command("wait", ticks=8)
    initial = rcon.fixture()
    role_and_claim(initial, "creative")
    native.require(initial["source"]["block"] == initial["destination"]["block"] == "minecraft:air"
                   and initial["nativeBlocks"]["worldSpawnerPositions"] == [], "Spawner fixture is not initially empty")
    a.command("use_block", x=2, y=64, z=0, face="UP", ticks=4)
    native.snapshot_when(rcon, lambda s: s["source"]["block"] == "minecraft:spawner", "Native Creative item placement did not create the ordinary spawner")
    rcon.fixture("setup spawner-configure")
    a.command("wait", ticks=4)
    prepared = rcon.fixture()
    role_and_claim(prepared, "creative")
    native.require(prepared["nativeBlocks"]["sourceOwner"] == prepared["actors"]["CarryA"]["uuid"]
                   and prepared["nativeBlocks"]["worldSpawnerPositions"] == [SOURCE],
                   "Native placement did not create one proven player-owned spawner")
    expected = prepared["expectedSpawner"]
    native.require(prepared["source"]["fingerprint"] == expected, "Spawner data seed was not observed intact")
    baseline_inventory = prepared["actors"]["CarryA"]["inventory"]
    native.check(report, "nonop-native-player-placement-and-own-opac-claim", server=prepared,
                 interaction=received_interaction(prepared, 0, "creative", [2, 64, 0], "minecraft:spawner"))

    rcon.command("gamemode survival CarryA")
    native.eventually(lambda: a.state().get("creative") is False, "The native client did not enter Survival")
    before = rcon.fixture()
    role_and_claim(before, "survival")
    since = len(before["nativeBlocks"]["interactions"])
    interaction = a.command("use_block", x=2, y=65, z=0, face="WEST", ticks=10)
    a.command("wait", ticks=4)
    denied = rcon.fixture()
    role_and_claim(denied, "survival")
    native.require(denied["source"] == prepared["source"] and denied["destination"]["block"] == "minecraft:air"
                   and not denied["actors"]["CarryA"]["heldBlock"]
                   and denied["nativeBlocks"]["worldSpawnerPositions"] == [SOURCE]
                   and denied["actors"]["CarryA"]["inventory"] == baseline_inventory,
                   "Non-op Survival changed the spawner, its data, inventory or custody")
    native.check(report, "nonop-survival-native-glove-denies-spawner-without-state-change", server=denied,
                 interaction=interaction, serverReceipts=received_interaction(denied, since, "survival", SOURCE))
    captured(report, rcon, a, "nonop-survival-spawner-denied", "Non-op Survival glove pickup denied; original spawner and data remain in the player's own claim")

    rcon.command("gamemode creative CarryA")
    native.eventually(lambda: a.state().get("creative") is True, "The native client did not enter Creative")
    before = rcon.fixture()
    role_and_claim(before, "creative")
    since = len(before["nativeBlocks"]["interactions"])
    interaction = a.command("use_block", x=2, y=65, z=0, face="WEST", ticks=10)
    held = native.snapshot_when(rcon, lambda s: s["actors"]["CarryA"]["heldBlock"] and s["source"]["block"] == "minecraft:air",
                                "Matched non-op Creative glove pickup did not enter custody")
    role_and_claim(held, "creative")
    native.require(held["destination"]["block"] == "minecraft:air" and held["nativeBlocks"]["worldSpawnerPositions"] == []
                   and held["actors"]["CarryA"]["inventory"] == baseline_inventory,
                   "Creative pickup left a world copy or changed the prepared inventory")
    native.check(report, "nonop-creative-native-glove-lifts-same-spawner", server=held,
                 interaction=interaction, serverReceipts=received_interaction(held, since, "creative", SOURCE))
    captured(report, rcon, a, "nonop-creative-spawner-held", "Same non-op player in Creative holds the spawner; source is empty and claim bypass modes are off")

    since = len(rcon.fixture()["nativeBlocks"]["interactions"])
    interaction = a.command("use_block", x=4, y=64, z=0, face="UP", ticks=6)
    placed = native.snapshot_when(rcon, lambda s: s["destination"]["block"] == "minecraft:spawner"
                                  and not s["actors"]["CarryA"]["heldBlock"], "Native Creative placement did not clear custody")
    role_and_claim(placed, "creative")
    native.require(placed["source"]["block"] == "minecraft:air" and placed["nativeBlocks"]["worldSpawnerPositions"] == [DESTINATION]
                   and placed["destination"]["state"] == prepared["source"]["state"]
                   and placed["destination"]["fingerprint"] == expected
                   and placed["nativeBlocks"]["destinationOwner"] == placed["actors"]["CarryA"]["uuid"]
                   and placed["actors"]["CarryA"]["inventory"] == baseline_inventory,
                   "Native placement did not preserve the single original spawner state and full payload")
    native.check(report, "nonop-creative-native-place-preserves-spawner-data-exactly-once", server=placed,
                 interaction=interaction, serverReceipts=received_interaction(placed, since, "creative", [4, 64, 0]),
                 expectedFingerprint=expected,
                 fingerprintScope="Full block-entity NBT except position and regenerated Carry Everything placement bookkeeping")
    captured(report, rcon, a, "nonop-creative-spawner-placed", "Same spawner placed once by the non-op Creative owner, with original SpawnData and weighted SpawnPotentials")
    report["finalServer"] = rcon.fixture()
    report["clients"] = {c.name: c.state() for c in (a, b)}
    native.save(native.EVIDENCE / "report.json", report)
