"""One original rendered 100-pig frame using the already delivered alpha.2 JAR."""
from __future__ import annotations

import client_probe as native


def membership(snapshot, expected):
    topology = native.stress_topology(snapshot, expected)
    seats = snapshot["actualSeatEntityUuids"]
    native.require(len(seats) == len(set(seats)) == 100, "Independent seat UUID count is not 100")
    native.require(set(snapshot["actors"]) == {"CarryA", "CarryB"}
                   and all(p["realPlayer"] for p in snapshot["actors"].values()),
                   "The capture fixture must have exactly two real connected players")
    return topology


def client_membership(state, snapshot, expected):
    native.require(state.get("connected") and state.get("screen") is None
                   and state.get("renderedWorldFrames", 0) >= 10, "The observer is not rendering the actual world")
    tracked = state.get("trackedLivingPigUuids", [])
    bodies = state.get("trackedPigEntities", [])
    native.require(len(tracked) == len(set(tracked)) == len(bodies) == 100
                   and set(tracked) == {body["uuid"] for body in bodies} == expected,
                   "The native observer does not track exactly the 100 authoritative pig riders")
    vehicles = [body.get("vehicle") for body in bodies]
    native.require(len(set(vehicles)) == 100 and set(vehicles) == set(snapshot["actualSeatEntityUuids"])
                   and all(body.get("passenger") and body.get("vehicleType") == "carryeverything:seat"
                           and body.get("health", 0) > 0 for body in bodies),
                   "Native pig vehicle UUIDs disagree with the independently enumerated server seats")


def assemble_existing(rcon, a, b):
    """Unchanged approved two-client, four-by-25-pig setup; no capture or profile."""
    prepared = rcon.fixture("setup real-client-stress")["snapshot"]
    groups = prepared["stressGroups"]
    native.require(len(groups) == 4 and all(len(group) == 25 for group in groups),
                   "Use only the existing four groups of 25 vanilla pigs")
    expected = {identity for group in groups for identity in group}
    native.require(len(expected) == 100 and prepared["liveStressEntities"] == 100
                   and prepared["edgeCount"] == prepared["liveSeatEntities"] == 0,
                   "The existing fixture must start with 100 distinct unseated pigs")
    rcon.command("op CarryA")
    rcon.command("op CarryB")
    for client in (a, b):
        client.command("observe_entities", uuids=sorted(expected))
    a.command("command", text="carry shoulders on")
    a.command("select", slot=0)

    # Reuse the existing approved synthetic fixture and production user entry
    # points. Ninety-six nested edges use operator /carry seatmob commands;
    # four root edges use the real client's ordinary glove interaction.
    assembled = 0
    for arm, group in enumerate(groups):
        for index in range(11, -1, -1):
            for rider, slot in ((group[13 + index], "head"), (group[index + 1], "hand")):
                a.command("command", text=f"carry seatmob {group[index]} {rider} {slot}", ticks=1)
                assembled += 1
        native.snapshot_when(rcon, lambda s: s["edgeCount"] == assembled,
                             f"Production commands did not assemble arm {arm + 1}")
        native.trace("stage", name="exact-alpha2-100-arm-assembled", arm=arm + 1, edges=assembled)
    for group, slot in zip(groups, ("head", "left", "right", "hand")):
        a.command("command", text="carry seat " + slot)
        a.command("interact", target=group[0])
        assembled += 1
        native.snapshot_when(rcon, lambda s: s["edgeCount"] == assembled,
                             "Ordinary glove interaction did not collect the " + slot + " arm")
    a.command("look", yaw=0, pitch=0, ticks=10)
    full = rcon.fixture()
    topology = membership(full, expected)
    return expected, full, topology


def run_hundred_suite(rcon, a, b, report):
    native.require(native.PROFILE == "unyieldingTest" and report["packagedJar"].get("productionOrigin"),
                   "The capture requires the original production JAR and both pinned integrations")
    for client in (a, b):
        state = client.state()
        native.require(state.get("connected") and state.get("renderedWorldFrames", 0) >= 10,
                       "Both native clients must already render the fixture")
        report["clients"][client.name] = {"initialState": state}
    report["rendered"] = True
    report["realNeoForgeClients"] = 2
    native.trace("stage", name="exact-alpha2-rendered-100-only")
    expected, full, topology = assemble_existing(rcon, a, b)
    native.check(report, "exact-alpha2-100-independent-riders-seats-and-edges", topology=topology, server=full)

    # Camera only: no movement/stress interval, metrics reset or profiling pass.
    b.command("command", text="gamemode spectator")
    b.command("camera", mode="FIRST_PERSON")
    def observer_ready():
        state = b.state()
        return state if set(state.get("trackedLivingPigUuids", [])) == expected else None
    observer = native.eventually(observer_ready, "Observer tracking of all 100 original pig UUIDs")
    bounds = observer["trackedPigBounds"]
    center = tuple((bounds["min" + axis] + bounds["max" + axis]) * 0.5 for axis in ("X", "Y", "Z"))
    span = max(bounds["maxX"] - bounds["minX"], bounds["maxZ"] - bounds["minZ"], 12)
    native.camera_at(rcon, b, center[0] + span * 0.72, bounds["maxY"] + span * 0.55,
                     center[2] + span * 0.88, center)
    native.eventually(lambda: set(b.state().get("submittedPigRenderUuidsLastFrame", [])) == expected,
                      "The native wide frame must submit all 100 pig renderers")
    topology_text = "Four outward comb arms, four root seats, 48 nested branch points; 100 pig riders plus one player root"
    shot = native.capture(report, rcon, b, "exact-alpha2-100-pig-four-comb-branching-frame",
                          "alpha2-100-pigs-four-branches", topology_text)
    before, after = shot["serverBeforeCapture"], shot["serverAfterCapture"]
    membership(before, expected)
    membership(after, expected)
    native.require(before["actualSeatEntityUuids"] == after["actualSeatEntityUuids"]
                   and before["actualSeatRiderUuids"] == after["actualSeatRiderUuids"]
                   and before["serverSessionId"] == after["serverSessionId"],
                   "The authoritative scene membership changed across the captured frame")
    edges = lambda s: {(e["carrier"], e["rider"], e["slot"]) for e in s["tree"]["edges"]}
    native.require(edges(before) == edges(after), "The graph changed during the capture")
    submitted = shot["submittedPigRenderUuidsAtCapture"]
    native.require(len(submitted) == len(set(submitted)) == 100 and set(submitted) == expected,
                   "The captured framebuffer did not submit exactly the 100 authoritative pigs")
    client_membership(shot["clientAtCapture"], before, expected)
    native.check(report, "exact-alpha2-100-original-rendered-frame-matches-authoritative-counts",
                 file=shot["file"], sha256=shot["sha256"], topology=topology,
                 serverTicksBracketingCapture=[before["tick"], after["tick"]],
                 uniqueRiderUuids=sorted(expected), uniqueSeatUuids=before["actualSeatEntityUuids"],
                 uniqueRenderedPigCount=100, uniqueTrackedPigCount=100, graphEdges=100,
                 connectedPlayers=2, is100PlayerTest=False,
                 note="All 100 pig UUIDs were submitted to rendering; perspective and body overlap can obscure parts of pigs")
    report["visualStressTopology"] = topology
    report["headlessStressComparison"] = "This is only a matched-alpha.2 rendered branching frame. Existing headless column stress and timings are reused unchanged; no performance interval ran here."
    report["finalServer"] = after
    for client in (a, b):
        report["clients"][client.name]["finalState"] = client.state()
    # The shared harness performs normal client quit and server stop. Do not
    # replay the separately completed drop/dismount/lifecycle acceptance cases.
