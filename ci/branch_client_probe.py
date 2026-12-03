"""Normal-size native branching, clearance and middle-carrier reconnect only.

Uses the previously delivered production archive. The completed controlled-size,
core, house and provider suites are not replayed by this module.
"""
from __future__ import annotations

import client_probe as native


def members(snapshot: dict) -> dict:
    return {body["uuid"]: body for body in [*snapshot["actors"].values(), *snapshot["fixtures"].values()]}


def physical(snapshot: dict, identities: dict, health: dict, expected_edges: set[tuple[str, str, str]]) -> None:
    require = native.require
    observation = snapshot["nativeBranch"]
    require(snapshot["stage"] == "real-client-branch", "Wrong native branch fixture")
    require(not {"neoorigins", "origins_fantasy", "originsfantasy"}.intersection(observation["loadedModIds"]),
            "This independent fixture must not substitute an Origins provider")
    require(all(player["realPlayer"] and abs(player["scale"] - 1) < 0.0001
                and abs(player["scaleBase"] - 1) < 0.0001 for player in snapshot["actors"].values()),
            "Branch scenario requires ordinary-size real players")
    require(set(observation["independentWorldPigUuids"]) == {identities["hand"], identities["nested"]}
            and len(observation["independentWorldPigUuids"]) == 2, "Independent world enumeration lost or duplicated a mob")
    count = len(expected_edges)
    require(snapshot["edgeCount"] == snapshot["liveSeatEntities"] == snapshot["actualSeatedRiders"]
            == snapshot["seatPassengerOccurrences"] == count
            and snapshot["duplicateSeatPassengerOccurrences"] == 0 and snapshot["allSeatPassengersAlive"],
            "Carry graph and independent actual seat membership disagree")
    tree = snapshot.get("tree")
    if tree is None:
        # The fixture emits a root-specific tree summary only while CarryA is
        # online. Its global manager edge count and independent seat counts
        # above remain authoritative when that root disconnects.
        require("CarryA" not in snapshot["actors"] and count == 0,
                "A nonempty or online-root branch is missing its tree summary")
        actual_edges = set()
    else:
        actual_edges = {(edge["carrier"], edge["rider"], edge["slot"]) for edge in tree["edges"]}
    require(actual_edges == expected_edges, "The expected branch relationships changed")
    require(set(snapshot["actualSeatRiderUuids"]) == {edge[1] for edge in expected_edges},
            "Actual seat riders disagree with the exact branch members")
    parents = {rider: (carrier, slot) for carrier, rider, slot in expected_edges}
    for identity, body in members(snapshot).items():
        require(body["alive"] and not body["removed"] and body["dimension"] == "minecraft:overworld",
                "A branch member disappeared or changed dimension")
        require(body["health"] >= health[identity] and body["clear"] and not body["blockCollision"]
                and not body["inWall"] and not body["inLava"] and not body["onFire"] and not body["noPhysics"],
                "A branch member took damage or exceeded the recorded collision/hazard checks")
        if identity in parents:
            parent, slot = parents[identity]
            require(body["carried"] and body["passenger"] and body.get("carrier") == parent
                    and body.get("seat") == slot and body.get("vehicleType") == "carryeverything:seat",
                    "A body lost its expected native vehicle")
        else:
            require(not body["carried"] and not body["passenger"] and body.get("vehicle") is None
                    and not body["shouldRiderSit"] and body["safeGround"],
                    "An uncarried member is not safely grounded with cleared vehicle state")
    require(observation["blockCollisionTicks"] == observation["hazardTicks"] == observation["noPhysicsTicks"] == 0,
            "A completed server tick recorded a collision, hazard or noPhysics shortcut")
    require(all(minimum >= health[identity] for identity, minimum in observation["minimumHealth"].items()),
            "A branch member lost health between checkpoints")


def clients_match(rcon, clients: list, identities: dict) -> dict:
    def matching():
        server = rcon.fixture()
        expected = members(server)
        states = {}
        for client in clients:
            state = client.state()
            if not state.get("connected") or state.get("screen") is not None:
                return None
            native.require(not {"neoorigins", "origins_fantasy", "originsfantasy"}.intersection(state["loadedModIds"]),
                           "An Origins provider was loaded in this independent native fixture")
            actual = {body["uuid"]: body for body in [*state.get("players", []), *state.get("trackedPigEntities", [])]}
            if set(actual) != set(expected) or set(state["trackedLivingPigUuids"]) != {identities["hand"], identities["nested"]}:
                return None
            for identity, body in expected.items():
                view = actual[identity]
                if any(abs(view[axis] - body[axis]) > 0.15 for axis in ("x", "y", "z")):
                    return None
                if view["passenger"] != body["passenger"] or view.get("vehicle") != body.get("vehicle"):
                    return None
                if view["shouldRiderSit"] != body["shouldRiderSit"]:
                    return None
                if view["blockCollision"] or view["inWall"] or view["inLava"] or view["onFire"] or view["noPhysics"]:
                    return None
                if any(abs(view["boundingBox"][axis] - body["boundingBox"][axis]) > 0.15
                       for axis in ("minX", "minY", "minZ", "maxX", "maxY", "maxZ")):
                    return None
            own = server["actors"][client.name]
            if state.get("vehicle") != own.get("vehicle") or state["shouldRiderSit"] != own["shouldRiderSit"]:
                return None
            states[client.name] = state
        return {"server": server, "clients": states}
    return native.eventually(matching, "Both native views must converge to the independently observed branch", 40)


def picture(report, rcon, client, label, scenario):
    client.command("camera", mode="THIRD_PERSON_BACK")
    client.command("look", yaw=-25, pitch=25)
    client.command("wait", ticks=10)
    return native.capture(report, rcon, client, scenario, label,
                          "Two real normal-size players and two vanilla pigs; three carried members before logout")


def run_branch_suite(rcon, a, b, report):
    try:
        run_branch_cases(rcon, a, b, report)
    except Exception as error:
        report["branchFailure"] = {"error": str(error)}
        try:
            report["branchFailure"]["server"] = rcon.fixture()
        except Exception as observation_error:
            report["branchFailure"]["serverObservationError"] = str(observation_error)
        try:
            if a.state().get("connected"):
                native.capture(report, rcon, a, "Native branch failure observation", "native-branch-failure")
        except Exception as capture_error:
            report["branchFailure"]["captureError"] = str(capture_error)
        native.save(native.EVIDENCE / "report.json", report)
        raise


def run_branch_cases(rcon, a, b, report):
    native.trace("stage", name="native-normal-size-branch")
    report["clients"] = {client.name: client.state() for client in (a, b)}
    report["realNeoForgeClients"] = len(report["clients"])
    report["rendered"] = all(state.get("renderedWorldFrames", 0) >= 10
                             for state in report["clients"].values())
    native.require(report["realNeoForgeClients"] == 2 and report["rendered"],
                   "The branch suite requires two actually rendering native clients")
    rcon.fixture("setup real-client-branch")
    for client in (a, b):
        client.command("command", text="carry allow on")
    a.command("wait", ticks=12)
    initial = rcon.fixture()
    identities = {"root": initial["actors"]["CarryA"]["uuid"], "middle": initial["actors"]["CarryB"]["uuid"],
                  "hand": initial["fixtures"]["branch-hand"]["uuid"], "nested": initial["fixtures"]["branch-nested"]["uuid"]}
    health = {identity: body["health"] for identity, body in members(initial).items()}
    physical(initial, identities, health, set())
    for client in (a, b):
        client.command("observe_entities", uuids=[identities["hand"], identities["nested"]])
    a.command("command", text="carry seat head")
    a.command("interact", target=identities["middle"])
    native.snapshot_when(rcon, lambda s: s["edgeCount"] == 1, "Native head attachment did not arrive")
    b.command("command", text="carry seat head")
    b.command("interact", target=identities["nested"])
    native.snapshot_when(rcon, lambda s: s["edgeCount"] == 2, "Seated native player could not seat the nested mob")
    a.command("command", text="carry seat hand")
    a.command("interact", target=identities["hand"])
    native.snapshot_when(rcon, lambda s: s["edgeCount"] == 3, "Simultaneous native hand branch did not attach")
    a.command("wait", ticks=12)
    edges = {(identities["root"], identities["middle"], "HEAD"), (identities["root"], identities["hand"], "HAND"),
             (identities["middle"], identities["nested"], "HEAD")}
    assembled = rcon.fixture()
    physical(assembled, identities, health, edges)
    native.check(report, "native-glove-builds-nested-and-simultaneous-hand-branch", identities=identities,
                 initial=initial, observed=clients_match(rcon, [a, b], identities))
    picture(report, rcon, b, "native-branch-assembled", "Normal-size nested head seats with a simultaneous hand branch")

    passed = None
    for _ in range(12):
        a.command("walk", forward=True, yaw=-90, pitch=0, ticks=8)
        a.command("wait", ticks=6)
        current = rcon.fixture()
        physical(current, identities, health, edges)
        if min(body["boundingBox"]["minX"] for body in members(current).values()) > 6.2:
            passed = current
            break
    native.require(passed is not None, "The full normal-size branch did not cross the five-high opening")
    native.check(report, "native-branch-crosses-five-high-opening", observed=clients_match(rcon, [a, b], identities), clearance=5)

    a.command("walk", forward=True, yaw=-90, pitch=0, ticks=50)
    a.command("wait", ticks=12)
    blocked = rcon.fixture()
    physical(blocked, identities, health, edges)
    tall = [body for body in members(blocked).values() if body["boundingBox"]["maxY"] > 68]
    native.require(blocked["actors"]["CarryA"]["x"] > 10 and len(tall) >= 2
                   and all(body["boundingBox"]["maxX"] <= 13.002 for body in tall),
                   "The three-high negative did not stop the too-tall nested branch at its lintel")
    native.check(report, "native-branch-stops-before-three-high-lintel", observed=clients_match(rcon, [a, b], identities), clearance=3)
    picture(report, rcon, b, "native-branch-clearance-stop", "Full normal-size branch stopped before a three-high lintel")

    native.trace("stage", name="native-middle-carrier-disconnect")
    before_logins = blocked["nativeBranch"]["logins"]["CarryB"]
    before_logouts = blocked["nativeBranch"]["logouts"].get("CarryB", 0)
    b.command("disconnect")
    native.eventually(lambda: not any(b.state().get(key, True) for key in
                      ("hasNativePlayer", "hasNativeWorld", "hasNativeConnection")),
                      "The native middle carrier did not fully close its connection")
    offline = native.snapshot_when(rcon, lambda s: "CarryB" not in s["actors"] and s["edgeCount"] == 1
                                   and s["nativeBranch"]["logouts"].get("CarryB", 0) > before_logouts,
                                   "Middle-carrier logout did not detach its affected subtree")
    remaining = {(identities["root"], identities["hand"], "HAND")}
    physical(offline, identities, health, remaining)
    native.check(report, "native-middle-carrier-logout-grounds-nested-mob", server=offline,
                 observed=clients_match(rcon, [a], identities), disconnectedClient=b.state())
    # Move the surviving branch back into open space before its own camera turns.
    a.command("walk", back=True, yaw=-90, pitch=0, ticks=12)
    a.command("wait", ticks=12)
    physical(rcon.fixture(), identities, health, remaining)
    picture(report, rcon, a, "native-branch-middle-offline", "Nested mob grounded after the middle carrier logs out; root hand branch retained")

    frames_before = b.state()["renderedWorldFrames"]
    b.command("reconnect")
    native.eventually(lambda: b.state().get("connected") and b.state().get("screen") is None
                      and b.state()["renderedWorldFrames"] > frames_before + 10,
                      "Native reconnect did not return to an actively rendered world", 120)
    rejoined = native.snapshot_when(rcon, lambda s: "CarryB" in s["actors"]
                                    and s["nativeBranch"]["logins"].get("CarryB", 0) > before_logins
                                    and s["actors"]["CarryB"]["safeGround"],
                                    "Rejoined native middle carrier did not reach safe ground")
    b.command("wait", ticks=20)
    rejoined = rcon.fixture()
    physical(rejoined, identities, health, remaining)
    observed = clients_match(rcon, [a, b], identities)
    native.runtime_proof.validate(b.state()["runtimeProof"], report["packagedJar"], "unyieldingTest", "native reconnect")
    native.require(b.state()["runtimeProof"]["process"] == report["runtimeProofs"][0]["clients"]["CarryB"]["process"],
                   "The ordinary reconnect unexpectedly substituted its client process")
    native.check(report, "native-reconnect-renders-grounded-middle-without-stale-seat", observed=observed,
                 framesBefore=frames_before, framesAfter=b.state()["renderedWorldFrames"])
    before_walk = rejoined["actors"]["CarryB"]["x"]
    b.command("walk", forward=True, yaw=90, pitch=0, ticks=16)
    b.command("wait", ticks=10)
    free = rcon.fixture()
    physical(free, identities, health, remaining)
    native.require(before_walk - free["actors"]["CarryB"]["x"] > 0.75,
                   "The reconnected middle carrier could not walk independently")
    native.check(report, "reconnected-middle-carrier-native-walking", beforeX=before_walk,
                 observed=clients_match(rcon, [a, b], identities))

    a.command("command", text="carry drop")
    native.snapshot_when(rcon, lambda s: s["edgeCount"] == 0, "Final native drop did not release the remaining hand branch")
    a.command("wait", ticks=20)
    final = rcon.fixture()
    physical(final, identities, health, set())
    native.check(report, "remaining-hand-branch-native-drop-without-loss", observed=clients_match(rcon, [a, b], identities))
    picture(report, rcon, b, "native-branch-reconnected-grounded", "Middle player reconnected; both native players grounded, both original mobs retained, no carry seats remain")
    report["branchMonitoring"] = rcon.fixture()["nativeBranch"]
    report["finalServer"] = rcon.fixture()
    report["clients"] = {client.name: client.state() for client in (a, b)}
    native.save(native.EVIDENCE / "report.json", report)
