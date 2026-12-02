"""One native seated mob handoff, using the unchanged original alpha.2 archive."""
from __future__ import annotations

import client_probe as native


def bodies(snapshot):
    return {body["uuid"]: body for body in [*snapshot["actors"].values(), *snapshot["fixtures"].values()]}


def physical(snapshot, ids, health, edges):
    require = native.require
    observation = snapshot["nativeHandoff"]
    require(snapshot["stage"] == "real-client-handoff" and set(snapshot["actors"]) == {"CarryA", "CarryB"}
            and set(snapshot["fixtures"]) == {"handoff-pig"}, "Wrong handoff fixture members")
    require(not {"neoorigins", "origins_fantasy", "originsfantasy"}.intersection(observation["loadedModIds"]),
            "The handoff fixture must not substitute an Origins provider")
    require(all(player["realPlayer"] and abs(player["scale"] - 1) < 0.0001
                and abs(player["scaleBase"] - 1) < 0.0001 for player in snapshot["actors"].values()),
            "Handoff requires two ordinary-size real players")
    require(observation["independentWorldPigUuids"] == [ids["pig"]],
            "Independent world enumeration lost or duplicated the original pig")
    actual = {(edge["carrier"], edge["rider"], edge["slot"]) for edge in snapshot["tree"]["edges"]}
    require(actual == edges and snapshot["edgeCount"] == snapshot["liveSeatEntities"]
            == snapshot["actualSeatedRiders"] == snapshot["seatPassengerOccurrences"] == len(edges)
            and snapshot["duplicateSeatPassengerOccurrences"] == 0 and snapshot["allSeatPassengersAlive"],
            "Expected handoff graph and actual seat membership disagree")
    parents = {rider: (carrier, slot) for carrier, rider, slot in edges}
    require(set(snapshot["actualSeatRiderUuids"]) == set(parents), "Actual seat riders changed")
    members = bodies(snapshot)
    require(set(members) == set(ids.values()), "A handoff body disappeared")
    for identity, body in members.items():
        require(body["alive"] and not body["removed"] and body["dimension"] == "minecraft:overworld"
                and body["health"] >= health[identity] and body["clear"] and not body["blockCollision"]
                and not body["inWall"] and not body["inLava"] and not body["onFire"] and not body["noPhysics"],
                "A handoff member failed the physical safety observations")
        if identity in parents:
            parent, slot = parents[identity]
            require(body["carried"] and body["passenger"] and body.get("carrier") == parent
                    and body.get("seat") == slot and body.get("vehicleType") == "carryeverything:seat",
                    "A handoff member lost its exact carrier or slot")
        else:
            require(not body["carried"] and not body["passenger"] and body.get("vehicle") is None
                    and not body["shouldRiderSit"] and body["safeGround"],
                    "An uncarried handoff member is not grounded with cleared riding state")
    require(observation["blockCollisionTicks"] == observation["hazardTicks"] == observation["noPhysicsTicks"] == 0,
            "A completed server tick recorded a collision, hazard or noPhysics shortcut")
    require(all(value >= health[identity] for identity, value in observation["minimumHealth"].items()),
            "A handoff member lost health between checkpoints")


def clients_match(rcon, clients, ids):
    def matched():
        server = rcon.fixture()
        expected = bodies(server)
        states = {}
        for client in clients:
            state = client.state()
            if not state.get("connected") or state.get("screen") is not None:
                return None
            actual = {body["uuid"]: body for body in [*state.get("players", []), *state.get("trackedPigEntities", [])]}
            if set(actual) != set(expected) or state.get("trackedLivingPigUuids") != [ids["pig"]]:
                return None
            for identity, body in expected.items():
                view = actual[identity]
                if any(abs(view[axis] - body[axis]) > 0.15 for axis in ("x", "y", "z")):
                    return None
                if view["passenger"] != body["passenger"] or view.get("vehicle") != body.get("vehicle"):
                    return None
                if view["shouldRiderSit"] != body["shouldRiderSit"]:
                    return None
                if any(view[key] for key in ("blockCollision", "inWall", "inLava", "onFire", "noPhysics")):
                    return None
                if any(abs(view["boundingBox"][axis] - body["boundingBox"][axis]) > 0.15
                       for axis in ("minX", "minY", "minZ", "maxX", "maxY", "maxZ")):
                    return None
            own = server["actors"][client.name]
            if state.get("vehicle") != own.get("vehicle") or state["shouldRiderSit"] != own["shouldRiderSit"]:
                return None
            states[client.name] = state
        return {"server": server, "clients": states}
    return native.eventually(matched, "Both native clients did not converge to the actual handoff bodies", 45)


def pig_interaction(rcon, client, pig):
    before = rcon.fixture()["nativeHandoff"]["interactionEvents"].get(client.name, 0)
    client.command("interact", target=pig)
    server = native.snapshot_when(rcon, lambda s: s["nativeHandoff"]["interactionEvents"].get(client.name, 0) > before,
                                  "The native pig interaction did not reach the server event entry point")
    client.command("wait", ticks=12)
    return {"player": client.name, "target": pig, "eventsBefore": before,
            "eventsAfter": server["nativeHandoff"]["interactionEvents"][client.name],
            "countScope": "Entity-interaction events include production protection probes, not a click count"}


def picture(report, rcon, client, label, scenario):
    client.command("camera", mode="THIRD_PERSON_BACK")
    client.command("look", yaw=-25, pitch=25)
    client.command("wait", ticks=10)
    native.capture(report, rcon, client, scenario, label,
                   "Two real normal-size players and the same single vanilla pig; ordinary release then pickup")


def run_handoff_suite(rcon, a, b, report):
    try:
        run_cases(rcon, a, b, report)
    except Exception as error:
        report["handoffFailure"] = {"error": str(error)}
        try:
            report["handoffFailure"]["server"] = rcon.fixture()
        except Exception as observation_error:
            report["handoffFailure"]["serverObservationError"] = str(observation_error)
        try:
            if a.state().get("connected"):
                native.capture(report, rcon, a, "Native handoff failure observation", "native-handoff-failure")
        except Exception as capture_error:
            report["handoffFailure"]["captureError"] = str(capture_error)
        native.save(native.EVIDENCE / "report.json", report)
        raise


def run_cases(rcon, a, b, report):
    native.trace("stage", name="native-seated-mob-handoff")
    native.eventually(lambda: all(client.state().get("renderedWorldFrames", 0) >= 10 for client in (a, b)),
                      "The handoff suite requires two actually rendering native clients")
    report["clients"] = {client.name: client.state() for client in (a, b)}
    report["realNeoForgeClients"] = len(report["clients"])
    report["rendered"] = True
    rcon.fixture("setup real-client-handoff")
    for client in (a, b):
        client.command("command", text="carry allow on")
    a.command("wait", ticks=12)
    initial = rcon.fixture()
    ids = {"root": initial["actors"]["CarryA"]["uuid"], "receiver": initial["actors"]["CarryB"]["uuid"],
           "pig": initial["fixtures"]["handoff-pig"]["uuid"]}
    health = {identity: body["health"] for identity, body in bodies(initial).items()}
    physical(initial, ids, health, set())
    for client in (a, b):
        client.command("observe_entities", uuids=[ids["pig"]])
    a.command("command", text="carry seat head")
    a.command("interact", target=ids["receiver"])
    native.snapshot_when(rcon, lambda s: s["actors"]["CarryB"].get("carrier") == ids["root"], "Native receiver seating failed")
    a.command("command", text="carry seat hand")
    first_pickup = pig_interaction(rcon, a, ids["pig"])
    base = {(ids["root"], ids["receiver"], "HEAD")}
    held_by_a = base | {(ids["root"], ids["pig"], "HAND")}
    held_by_b = base | {(ids["receiver"], ids["pig"], "HAND")}

    def observed(edges):
        view = clients_match(rcon, [a, b], ids)
        physical(view["server"], ids, health, edges)
        return view

    native.check(report, "native-handoff-initial-root-hand-and-seated-receiver", identities=ids,
                 interaction=first_pickup, observed=observed(held_by_a))
    b.command("command", text="carry seat hand")
    denied = pig_interaction(rcon, b, ids["pig"])
    native.check(report, "seated-receiver-cannot-take-an-already-held-mob", interaction=denied, observed=observed(held_by_a))
    picture(report, rcon, b, "native-handoff-before-release", "Seated receiver cannot take the pig before the root releases it")

    a.command("command", text="carry drop")
    native.snapshot_when(rcon, lambda s: s["edgeCount"] == 1 and s["fixtures"]["handoff-pig"]["safeGround"],
                         "Root hand release did not ground the pig while retaining the head passenger")
    a.command("wait", ticks=12)
    release_a = observed(base)
    received = pig_interaction(rcon, b, ids["pig"])
    native.check(report, "ordinary-root-release-and-seated-receiver-hand-pickup", release=release_a,
                 interaction=received, observed=observed(held_by_b))
    before = rcon.fixture()
    b.command("walk", forward=True, yaw=0, pitch=0, ticks=20)
    b.command("wait", ticks=12)
    anchored = observed(held_by_b)
    native.require(all(abs(anchored["server"]["actors"][name][axis] - before["actors"][name][axis]) < 0.08
                       for name in ("CarryA", "CarryB") for axis in ("x", "y", "z")),
                   "The seated receiver moved itself or its root while holding the handed-off mob")
    native.check(report, "seated-receiver-stays-anchored-while-holding-handed-off-mob", before=before, observed=anchored)
    picture(report, rcon, b, "native-handoff-seated-receiver", "Seated player holds the same pig after an ordinary handoff and stays anchored")

    denied = pig_interaction(rcon, a, ids["pig"])
    native.check(report, "root-cannot-take-mob-before-seated-receiver-releases-it", interaction=denied, observed=observed(held_by_b))
    b.command("command", text="carry drop")
    native.snapshot_when(rcon, lambda s: s["edgeCount"] == 1 and s["fixtures"]["handoff-pig"]["safeGround"],
                         "Seated receiver did not safely release its own hand slot")
    b.command("wait", ticks=12)
    release_b = observed(base)
    returned = pig_interaction(rcon, a, ids["pig"])
    native.check(report, "ordinary-seated-release-and-return-to-original-carrier", release=release_b,
                 interaction=returned, observed=observed(held_by_a))
    picture(report, rcon, b, "native-handoff-returned", "The same pig returned to the original carrier through normal release and pickup")

    a.command("command", text="carry drop")
    native.snapshot_when(rcon, lambda s: s["edgeCount"] == 1, "Final hand drop did not release the pig")
    a.command("command", text="carry seat head")
    a.command("command", text="carry drop")
    native.snapshot_when(rcon, lambda s: s["edgeCount"] == 0, "Final head drop did not release the receiver")
    a.command("wait", ticks=20)
    native.check(report, "handoff-final-drop-clears-all-seats-and-retains-one-original-mob", observed=observed(set()))
    picture(report, rcon, b, "native-handoff-final-grounded", "Both native players and the original pig grounded, with zero carry seats")
    final = observed(set())
    report["handoffMonitoring"] = final["server"]["nativeHandoff"]
    report["finalServer"] = final["server"]
    report["clients"] = final["clients"]
    native.save(native.EVIDENCE / "report.json", report)
