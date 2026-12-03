"""Native capacity denial and full release within the existing 100-pig fixture."""
from __future__ import annotations

import client_probe as native
import hundred_client_probe as hundred


def pigs(snapshot, expected, health=None, released=False):
    native.require(snapshot["stage"] == "real-client-stress"
                   and snapshot["carryLimits"] == {"maxCarried": 100, "maxDepth": 100}
                   and snapshot["liveStressEntities"] == 100,
                   "The existing fixture or its configured cap changed")
    bodies = snapshot["stressEntityStates"]
    native.require(len(bodies) == len({p["uuid"] for p in bodies}) == 100
                   and {p["uuid"] for p in bodies} == expected,
                   "Independent loaded-world enumeration lost or duplicated a pig")
    for pig in bodies:
        native.require(pig["type"] == "minecraft:pig" and pig["alive"] and not pig["removed"]
                       and pig["dimension"] == "minecraft:overworld" and pig["health"] > 0,
                       "A fixture pig died, disappeared or changed dimension")
        if health is not None:
            native.require(pig["health"] == health[pig["uuid"]], "A pig lost health during cap/release")
        if released:
            native.require(not pig["passenger"] and not pig["carried"] and pig.get("vehicle") is None
                           and not pig["shouldRiderSit"] and pig["pose"] == "STANDING"
                           and pig["safeGround"] and pig["onGround"] and pig["fallDistance"] == 0
                           and not any(pig[key] for key in ("blockCollision", "noPhysics", "inWall", "inLava", "onFire")),
                           "A released pig retained a seat/pose or was not safely grounded")
    return {p["uuid"]: p["health"] for p in bodies}


def players(snapshot, identities, inventories):
    native.require(set(snapshot["actors"]) == set(identities), "Connected player membership changed")
    for name, player in snapshot["actors"].items():
        native.require(player["uuid"] == identities[name] and player["realPlayer"]
                       and player["scale"] == player["scaleBase"] == 1.0
                       and player["gameMode"] == "survival" and not player["operator"]
                       and not player["operatorCommands"] and player["allow"]
                       and player["health"] == 20 and player["inventory"] == inventories[name]
                       and not player["carried"] and not player["passenger"]
                       and player["safeGround"] and player["pose"] == "STANDING",
                       "Native cap/release controls must remain ordinary consenting non-op players")


def unchanged(snapshot, original, expected, health, identities, inventories):
    hundred.membership(snapshot, expected)
    pigs(snapshot, expected, health)
    players(snapshot, identities, inventories)
    edges = lambda s: {(e["carrier"], e["rider"], e["slot"]) for e in s["tree"]["edges"]}
    native.require(edges(snapshot) == edges(original)
                   and snapshot["actualSeatRiderUuids"] == original["actualSeatRiderUuids"]
                   and snapshot["actualSeatEntityUuids"] == original["actualSeatEntityUuids"]
                   and snapshot["serverSessionId"] == original["serverSessionId"],
                   "Rejected native pickup mutated the original tree or its live seats")


def cleared(snapshot, expected, health, identities, inventories):
    pigs(snapshot, expected, health, released=True)
    players(snapshot, identities, inventories)
    native.require(all(snapshot[key] == 0 for key in
                       ("edgeCount", "liveSeatEntities", "actualSeatedRiders", "seatPassengerOccurrences",
                        "duplicateSeatPassengerOccurrences"))
                   and snapshot["actualSeatRiderUuids"] == snapshot["actualSeatEntityUuids"] == [],
                   "Full release left an authoritative edge, seat or ghost passenger")


def views(a, b, expected, seat_ids, health, identities):
    def settled():
        result = {c.name: c.state() for c in (a, b)}
        for state in result.values():
            if (not state.get("connected") or state.get("screen") is not None
                    or state.get("renderedWorldFrames", 0) < 10
                    or sorted(state.get("trackedCarrySeatUuids", ["missing"])) != sorted(seat_ids)):
                return None
            bodies = state.get("trackedPigEntities", [])
            if (len(bodies) != 100 or {p["uuid"] for p in bodies} != expected
                    or set(state.get("trackedLivingPigUuids", [])) != expected):
                return None
            if any(p["health"] != health[p["uuid"]] for p in bodies):
                return None
            if seat_ids:
                if {p.get("vehicle") for p in bodies} != set(seat_ids) or not all(p["passenger"] for p in bodies):
                    return None
            elif any(p["passenger"] or p.get("vehicle") is not None or p["shouldRiderSit"]
                     or p["pose"] != "STANDING"
                     or any(p[key] for key in ("blockCollision", "noPhysics", "inWall", "inLava", "onFire"))
                     for p in bodies):
                return None
            people = state.get("players", [])
            if len(people) != 2 or {p["uuid"] for p in people} != set(identities.values()):
                return None
            if any(p["passenger"] or p.get("vehicle") is not None or p["shouldRiderSit"] for p in people):
                return None
        return result
    return native.eventually(settled, "Both native clients must track the same 100 pigs and exact seat membership")


def run_cap_release_suite(rcon, a, b, report):
    try:
        run_case(rcon, a, b, report)
    except Exception as error:
        report["capReleaseFailure"] = {"error": str(error)}
        try:
            report["capReleaseFailure"]["server"] = rcon.fixture()
            report["capReleaseFailure"]["clients"] = {c.name: c.state() for c in (a, b)}
            if b.state().get("connected"):
                native.capture(report, rcon, b, "Native cap/release failure observation", "cap-release-failure")
        except Exception as observation_error:
            report["capReleaseFailure"]["observationError"] = str(observation_error)
        native.save(native.EVIDENCE / "report.json", report)
        raise


def run_case(rcon, a, b, report):
    native.trace("stage", name="native-cap-denial-and-full-release-existing-100-pigs")
    report["clients"] = {c.name: c.state() for c in (a, b)}
    native.require(all(s.get("connected") and s.get("renderedWorldFrames", 0) >= 10
                       for s in report["clients"].values()), "Both native clients must render the fixture")
    report["rendered"] = True
    report["realNeoForgeClients"] = 2
    expected, assembled, topology = hundred.assemble_existing(rcon, a, b)
    # Bulk operator setup accumulates vanilla command spam debt. Leave the
    # normal guard intact and allow 2400 actual SERVER ticks without another
    # chat command before changing to ordinary non-op controls. Native wait
    # actions only let the real client keep ticking; no throttle is reset.
    original_health = pigs(assembled, expected)
    cooled = assembled
    while cooled["tick"] - assembled["tick"] < 2400:
        a.command("wait", ticks=400, timeout=60)
        cooled = rcon.fixture()
        hundred.membership(cooled, expected)
        pigs(cooled, expected, original_health)
    report["fixtureCommandCooldown"] = {
        "reason": "Let native operator setup command traffic age out before non-op controls; vanilla spam guard unchanged",
        "serverTicks": cooled["tick"] - assembled["tick"],
        "startTick": assembled["tick"], "endTick": cooled["tick"],
        "performanceProfile": False,
    }
    native.trace("stage", name="operator-setup-command-traffic-settled", **report["fixtureCommandCooldown"])
    # Reuse the approved assembly; operator commands only prepare the 96
    # mob-to-mob links. Both tested player actions below are non-op controls.
    for client in (a, b):
        rcon.command("deop " + client.name)
        client.command("command", text="carry allow on")
    b.command("command", text="carry seat head")
    b.command("select", slot=0)
    b.command("camera", mode="FIRST_PERSON")
    before = native.snapshot_when(rcon, lambda s: all(p["allow"] and not p["operator"]
                                  for p in s["actors"].values()), "Native participation/non-op preparation")
    identities = {name: p["uuid"] for name, p in before["actors"].items()}
    inventories = {name: p["inventory"] for name, p in before["actors"].items()}
    health = pigs(before, expected)
    unchanged(before, assembled, expected, health, identities, inventories)
    initial_views = views(a, b, expected, before["actualSeatEntityUuids"], health, identities)
    native.check(report, "existing-100-pig-tree-ready-at-unchanged-cap", topology=topology, server=before,
                 clients=initial_views, connectedPlayers=2, is100PlayerTest=False,
                 setup="Existing four groups of 25; 96 native operator seatmob commands and four native root glove interactions")

    # The second EXISTING player has no child seats. Picking up the existing
    # root would carry that root plus its 100 pigs: 101, over the fixed cap.
    # No additional entity is spawned, no capacity is raised, and no graph
    # mutation or direct server carry call performs this attempted pickup.
    sequence = initial_views["CarryB"]["systemMessageSequence"]
    interaction = b.command("interact", target=identities["CarryA"])
    def denial_received():
        state = b.state()
        replies = [m for m in state["receivedSystemMessages"] if m["sequence"] > sequence
                   and m["overlay"] and m["text"] == "This carry tree is at its capacity."]
        return replies if replies else None
    replies = native.eventually(denial_received, "Actual native capacity-denial feedback")
    denied_shot = native.capture(report, rcon, b, "Ordinary glove pickup denied at the configured 100-rider cap",
                                 "native-100-cap-denial", "Existing root plus 100 pigs would exceed cap; tree unchanged")
    for snapshot in (denied_shot["serverBeforeCapture"], denied_shot["serverAfterCapture"]):
        unchanged(snapshot, before, expected, health, identities, inventories)
    native.check(report, "native-non-op-glove-denies-101-with-existing-100-unchanged",
                 attemptedCarriedCount=101, configuredCapacity=100, extraSpawnedEntities=0,
                 nativeInput=interaction, receivedFeedback=replies, screenshot=denied_shot["file"],
                 server=denied_shot["serverAfterCapture"],
                 clients=views(a, b, expected, before["actualSeatEntityUuids"], health, identities))

    release = a.command("command", text="carry drop all")
    native.snapshot_when(rcon, lambda s: s["edgeCount"] == s["liveSeatEntities"] == 0,
                         "The ordinary native /carry drop all did not release the full tree")
    a.command("wait", ticks=12)
    released = rcon.fixture()
    cleared(released, expected, health, identities, inventories)
    native.check(report, "native-drop-all-clears-100-pigs-without-loss-or-ghost-seats",
                 server=released, clients=views(a, b, expected, [], health, identities), nativeInput=release)
    a.command("wait", ticks=30)
    stable = rcon.fixture()
    cleared(stable, expected, health, identities, inventories)
    stable_views = views(a, b, expected, [], health, identities)
    b.command("look", yaw=90, pitch=15)
    b.command("camera", mode="THIRD_PERSON_BACK")
    release_shot = native.capture(report, rcon, b, "All original pigs safely grounded after ordinary full release",
                                  "native-100-clean-release", "100 unique pigs remain; zero carry seats; bodies overlap on the shared recovery ground")
    for snapshot in (release_shot["serverBeforeCapture"], release_shot["serverAfterCapture"]):
        cleared(snapshot, expected, health, identities, inventories)
    native.check(report, "released-100-remain-clean-after-30-idle-ticks", quietTicks=30,
                 server=stable, clients=stable_views, screenshot=release_shot["file"],
                 countScope="Independent server enumeration and both clients' exact UUID sets; overlapping bodies are not 100 visually separable silhouettes")
    report["finalServer"] = release_shot["serverAfterCapture"]
    report["clients"] = {c.name: c.state() for c in (a, b)}
    report["reusedWideFrame"] = {"runId": "47018950779", "commit": "86fc560c09c5704254c8845328de1c6c5d054131",
                                  "file": "CarryB-alpha2-100-pigs-four-branches.png",
                                  "sha256": "c3bc0e9d42249ded8507fa55c8e9d26ef853d23a02512298dddd6d121f64f352"}
    native.save(native.EVIDENCE / "report.json", report)
