"""One ordinary native self-dismount followed by walking and key-release stop."""
from __future__ import annotations

import client_probe as native


def actors(snapshot, identities, inventories):
    native.require(snapshot["stage"] == "real-client" and set(snapshot["actors"]) == set(identities),
                   "Expected the existing two-player normal-size fixture")
    for name, player in snapshot["actors"].items():
        native.require(player["uuid"] == identities[name] and player["realPlayer"]
                       and player["scale"] == 1.0 and player["gameMode"] == "survival"
                       and not player["operator"] and not player["operatorCommands"]
                       and player["health"] == 20 and player["inventory"] == inventories[name],
                       "Player identity, normal scale, mode, health or inventory changed")
    native.require(snapshot["duplicateSeatPassengerOccurrences"] == 0,
                   "A rider belongs to more than one live seat")


def clear(snapshot, identities, inventories):
    actors(snapshot, identities, inventories)
    native.require(all(snapshot[key] == 0 for key in
                       ("edgeCount", "liveSeatEntities", "actualSeatedRiders", "seatPassengerOccurrences"))
                   and snapshot["actualSeatRiderUuids"] == [] and snapshot["actualSeatEntityUuids"] == [],
                   "Server retained a carry edge, live seat or ghost passenger")
    native.require(all(not p["carried"] and not p["passenger"] and p["pose"] == "STANDING"
                       and p["safeGround"] for p in snapshot["actors"].values()),
                   "A released player is not standing safely on the ground")


def views(a, b, identities, seat_ids):
    """Wait for ordinary network propagation, then inspect both actual clients."""
    expected = set(identities.values())
    def settled():
        observed = {client.name: client.state() for client in (a, b)}
        for state in observed.values():
            if not state.get("connected") or state.get("screen") is not None or state.get("renderedWorldFrames", 0) < 10:
                return None
            players = state.get("players", [])
            if len(players) != 2 or {p["uuid"] for p in players} != expected:
                return None
            if sorted(state.get("trackedCarrySeatUuids", ["missing"])) != sorted(seat_ids):
                return None
            for player in players:
                seated = bool(seat_ids) and player["uuid"] == identities["CarryB"]
                if (player["scale"] != 1.0 or player["scaleBase"] != 1.0 or player["health"] != 20
                        or player["passenger"] != seated or player["shouldRiderSit"] != seated
                        or any(player[key] for key in ("blockCollision", "noPhysics", "inWall", "inLava", "onFire"))):
                    return None
                if not seated and (player.get("vehicle") is not None or player["pose"] != "STANDING"):
                    return None
                if seated and player.get("vehicle") not in seat_ids:
                    return None
            if any(state["movementKeys"].values()):
                return None
        return observed
    return native.eventually(settled, "Both native clients must show the same two players and exact live seats")


def picture(report, rcon, a, label, scenario):
    a.command("look", yaw=-45, pitch=-10)
    a.command("camera", mode="THIRD_PERSON_BACK")
    return native.capture(report, rcon, a, scenario, label,
                          "Two normal-size native players; ordinary self-dismount and movement; no size or Fae substitution")


def run_self_dismount_suite(rcon, a, b, report):
    try:
        run_case(rcon, a, b, report)
    except Exception as error:
        report["selfDismountFailure"] = {"error": str(error)}
        try:
            report["selfDismountFailure"]["server"] = rcon.fixture()
            report["selfDismountFailure"]["clients"] = {c.name: c.state() for c in (a, b)}
            if a.state().get("connected"):
                native.capture(report, rcon, a, "Native self-dismount failure observation", "self-dismount-failure")
        except Exception as observation_error:
            report["selfDismountFailure"]["observationError"] = str(observation_error)
        native.save(native.EVIDENCE / "report.json", report)
        raise


def run_case(rcon, a, b, report):
    native.trace("stage", name="normal-native-self-dismount-then-walk")
    report["clients"] = {c.name: c.state() for c in (a, b)}
    native.require(all(s.get("renderedWorldFrames", 0) >= 10 for s in report["clients"].values()),
                   "Both actual native clients must render before the check")
    report["rendered"] = True
    report["realNeoForgeClients"] = 2
    rcon.fixture("setup real-client")
    # Console use is limited to approved disposable-world preparation.
    for client in (a, b):
        rcon.command("deop " + client.name)
        client.command("command", text="carry allow on")
    native.snapshot_when(rcon, lambda s: all(p["allow"] for p in s["actors"].values()),
                         "Native player participation commands did not take effect")
    a.command("wait", ticks=10)
    initial = rcon.fixture()
    identities = {name: p["uuid"] for name, p in initial["actors"].items()}
    inventories = {name: p["inventory"] for name, p in initial["actors"].items()}
    clear(initial, identities, inventories)
    views(a, b, identities, [])

    a.command("command", text="carry seat head")
    a.command("select", slot=0)
    interaction = a.command("interact", target=identities["CarryB"])
    mounted = native.snapshot_when(rcon, lambda s: s["edgeCount"] == 1 and s["actors"]["CarryB"]["carried"],
                                   "Native glove interaction did not seat the ordinary player")
    actors(mounted, identities, inventories)
    native.require(mounted["liveSeatEntities"] == mounted["actualSeatedRiders"] == mounted["seatPassengerOccurrences"] == 1
                   and mounted["actualSeatRiderUuids"] == [identities["CarryB"]]
                   and mounted["actors"]["CarryB"]["carrier"] == identities["CarryA"]
                   and mounted["allSeatPassengersAlive"], "The mounted scene must contain one unique real rider")
    native.check(report, "normal-size-native-head-seat-before-self-dismount", server=mounted, interaction=interaction,
                 clients=views(a, b, identities, mounted["actualSeatEntityUuids"]))
    picture(report, rcon, a, "native-self-dismount-before", "Ordinary normal-size player seated before native self-dismount")

    sneak = b.command("walk", sneak=True, ticks=3)
    native.snapshot_when(rcon, lambda s: s["edgeCount"] == 0 and s["actors"]["CarryB"]["safeGround"],
                         "The native sneak key did not self-dismount and ground the player")
    b.command("wait", ticks=12)
    dismounted = rcon.fixture()
    clear(dismounted, identities, inventories)
    dismounted_clients = views(a, b, identities, [])
    native.check(report, "native-sneak-removes-server-and-both-client-seats", server=dismounted,
                 clients=dismounted_clients, nativeInput=sneak)

    walking = b.command("walk", forward=True, yaw=-90, pitch=0, ticks=20)
    b.command("wait", ticks=12)
    moved = rcon.fixture()
    clear(moved, identities, inventories)
    moved_clients = views(a, b, identities, [])
    displacement = moved["actors"]["CarryB"]["x"] - dismounted["actors"]["CarryB"]["x"]
    native.require(displacement > 0.75
                   and moved_clients["CarryB"]["x"] - dismounted_clients["CarryB"]["x"] > 0.75,
                   "Self-dismounted native player did not walk on both server and client")
    # Safe grounding can put both ordinary players at the same spot. Their
    # first movement then has vanilla entity contact; measure independent
    # movement only after the original client boxes confirm separation.
    before_boxes = {p["name"]: p["boundingBox"] for p in dismounted_clients["CarryA"]["players"]}
    after_boxes = {p["name"]: p["boundingBox"] for p in moved_clients["CarryA"]["players"]}
    def overlap(boxes):
        left, right = boxes["CarryA"], boxes["CarryB"]
        return all(left["min" + axis] < right["max" + axis] and left["max" + axis] > right["min" + axis]
                   for axis in ("X", "Y", "Z"))
    native.require(not overlap(after_boxes), "The native walk did not separate the two player bodies")
    native.check(report, "self-dismounted-player-walks-out-of-initial-contact", before=dismounted, after=moved,
                 clients=moved_clients, nativeInput=walking, horizontalDisplacement=displacement,
                 initialPlayerBoxesOverlap=overlap(before_boxes), initialBoxes=before_boxes, separatedBoxes=after_boxes,
                 initialCarrierDisplacement={axis: moved["actors"]["CarryA"][axis] - dismounted["actors"]["CarryA"][axis]
                                             for axis in ("x", "y", "z")})
    independent_input = b.command("walk", forward=True, yaw=-90, pitch=0, ticks=12)
    b.command("wait", ticks=12)
    independent = rcon.fixture()
    clear(independent, identities, inventories)
    independent_clients = views(a, b, identities, [])
    independent_distance = independent["actors"]["CarryB"]["x"] - moved["actors"]["CarryB"]["x"]
    native.require(independent_distance > 0.75
                   and independent_clients["CarryB"]["x"] - moved_clients["CarryB"]["x"] > 0.75,
                   "The separated player could not continue ordinary native walking")
    native.require(all(abs(independent["actors"]["CarryA"][axis] - moved["actors"]["CarryA"][axis]) < 0.08
                       for axis in ("x", "y", "z")), "Separated passenger movement still moved the former carrier")
    native.check(report, "self-dismounted-player-walks-independently-after-contact", before=moved, after=independent,
                 clients=independent_clients, nativeInput=independent_input, horizontalDisplacement=independent_distance)
    b.command("wait", ticks=30)
    stopped = rcon.fixture()
    clear(stopped, identities, inventories)
    stopped_clients = views(a, b, identities, [])
    native.require(all(abs(stopped["actors"][name][axis] - independent["actors"][name][axis]) < 0.08
                       for name in identities for axis in ("x", "y", "z")),
                   "Native key release left movement drift after self-dismount")
    native.check(report, "self-dismounted-player-stops-without-ghost-passenger", before=independent, after=stopped,
                 clients=stopped_clients, quietTicks=30)
    picture(report, rcon, a, "native-self-dismount-walked-and-stopped",
            "Former passenger walked with native input and stopped; no server or client seats or duplicate player remain")
    report["finalServer"] = rcon.fixture()
    report["clients"] = {c.name: c.state() for c in (a, b)}
    native.save(native.EVIDENCE / "report.json", report)
