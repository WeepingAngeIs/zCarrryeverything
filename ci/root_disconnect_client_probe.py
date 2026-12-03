"""One native root-carrier disconnect, using the original packaged alpha.2 JAR.

Reuse the approved branch fixture and its independent body observations. Only
setup is shared with the completed branch case; no clearance, middle logout,
drop, handoff, size, Fae, house or stress scenario is replayed.
"""
from __future__ import annotations

import client_probe as native
from branch_client_probe import clients_match, members, physical


def picture(report, rcon, client, label, scenario):
    client.command("camera", mode="THIRD_PERSON_BACK")
    client.command("look", yaw=-25, pitch=25)
    client.command("wait", ticks=10)
    return native.capture(report, rcon, client, scenario, label,
                          "Root A HEAD->player B HEAD->pig; A HAND->pig before root logout; no seats afterward")


def run_root_disconnect_suite(rcon, a, b, report):
    try:
        run_case(rcon, a, b, report)
    except Exception as error:
        report["rootDisconnectFailure"] = {"error": str(error)}
        try:
            report["rootDisconnectFailure"]["server"] = rcon.fixture()
        except Exception as observation_error:
            report["rootDisconnectFailure"]["serverObservationError"] = str(observation_error)
        try:
            if b.state().get("connected"):
                native.capture(report, rcon, b, "Native root-disconnect failure observation", "native-root-disconnect-failure")
        except Exception as capture_error:
            report["rootDisconnectFailure"]["captureError"] = str(capture_error)
        native.save(native.EVIDENCE / "report.json", report)
        raise


def run_case(rcon, a, b, report):
    native.trace("stage", name="native-root-carrier-disconnect")
    native.eventually(lambda: all(client.state().get("renderedWorldFrames", 0) >= 10 for client in (a, b)),
                      "Root-disconnect check requires two actually rendering native clients")
    report["clients"] = {client.name: client.state() for client in (a, b)}
    report["realNeoForgeClients"] = 2
    report["rendered"] = True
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
    native.snapshot_when(rcon, lambda s: s["edgeCount"] == 1, "Native passenger seating did not arrive")
    b.command("command", text="carry seat head")
    b.command("interact", target=identities["nested"])
    native.snapshot_when(rcon, lambda s: s["edgeCount"] == 2, "Native nested pig seating did not arrive")
    a.command("command", text="carry seat hand")
    a.command("interact", target=identities["hand"])
    native.snapshot_when(rcon, lambda s: s["edgeCount"] == 3, "Native hand pig pickup did not arrive")
    a.command("wait", ticks=12)
    edges = {(identities["root"], identities["middle"], "HEAD"), (identities["root"], identities["hand"], "HAND"),
             (identities["middle"], identities["nested"], "HEAD")}
    assembled = clients_match(rcon, [a, b], identities)
    physical(assembled["server"], identities, health, edges)
    native.require(set(members(assembled["server"])) == set(identities.values()), "Initial branch members changed")
    native.check(report, "root-disconnect-native-setup-with-player-passenger-and-two-pigs",
                 identities=identities, initial=initial, observed=assembled)
    picture(report, rcon, b, "native-root-disconnect-before", "Player passenger, nested pig and hand pig before the root disconnects")

    before = rcon.fixture()
    login_counts = before["nativeBranch"]["logins"]
    logout_counts = before["nativeBranch"]["logouts"]
    before_b_frames = b.state()["renderedWorldFrames"]
    processes = {name: report["runtimeProofs"][0]["clients"][name]["process"] for name in ("CarryA", "CarryB")}
    a.command("disconnect")
    native.eventually(lambda: not any(a.state().get(key, True) for key in
                      ("hasNativePlayer", "hasNativeWorld", "hasNativeConnection")),
                      "The root's ordinary native disconnect did not close its player, world and connection")
    native.snapshot_when(rcon, lambda s: set(s["actors"]) == {"CarryB"}
                         and s["nativeBranch"]["logouts"].get("CarryA", 0) == logout_counts.get("CarryA", 0) + 1
                         and s["edgeCount"] == 0 and all(body["safeGround"] for body in members(s).values()),
                         "Root logout did not ground the surviving player and both original pigs")
    b.command("wait", ticks=20)

    def cleared(clients, names):
        observed = clients_match(rcon, clients, identities)
        server = observed["server"]
        physical(server, identities, health, set())
        expected = {identities["hand"], identities["nested"]} | {identities["root"] if name == "CarryA"
                                                                   else identities["middle"] for name in names}
        native.require(set(server["actors"]) == set(names) and set(members(server)) == expected,
                       "Unexpected online players, missing original mobs or duplicate branch membership")
        native.require(server["nativeBranch"]["logins"].get("CarryB") == login_counts["CarryB"]
                       and server["nativeBranch"]["logouts"].get("CarryB", 0) == logout_counts.get("CarryB", 0),
                       "The surviving passenger disconnected or rejoined instead of recovering in place")
        for name, state in observed["clients"].items():
            native.require(state.get("vehicle") is None and not state["shouldRiderSit"] and state["pose"] == "STANDING"
                           and server["actors"][name]["pose"] == "STANDING",
                           "A cleared native player retained a vehicle or stuck pose")
            native.require(state["runtimeProof"]["process"] == processes[name], "An existing native client process was replaced")
        return observed

    offline = cleared([b], {"CarryB"})
    native.require(offline["clients"]["CarryB"]["renderedWorldFrames"] > before_b_frames + 10,
                   "The surviving passenger did not continue rendering the real world")
    native.check(report, "native-root-logout-grounds-live-player-and-all-mobs-with-zero-seats",
                 observed=offline, disconnectedClient=a.state(), passengerFramesBefore=before_b_frames)
    picture(report, rcon, b, "native-root-offline-passenger-grounded",
            "Root offline; the still-connected passenger and both original pigs are grounded with zero seats")

    before_walk = rcon.fixture()["actors"]["CarryB"]
    b.command("walk", forward=True, yaw=90, pitch=0, ticks=16)
    b.command("wait", ticks=10)
    walked = cleared([b], {"CarryB"})
    distance = before_walk["x"] - walked["server"]["actors"]["CarryB"]["x"]
    native.require(distance > 0.75, "The grounded passenger could not walk with native input while the root stayed offline")
    native.check(report, "surviving-passenger-native-walking-while-root-offline", distanceX=distance, observed=walked)

    frames_before = a.state()["renderedWorldFrames"]
    a.command("reconnect")
    native.eventually(lambda: a.state().get("connected") and a.state().get("screen") is None
                      and a.state()["renderedWorldFrames"] > frames_before + 10,
                      "The original root did not reconnect to a newly rendering native world", 120)
    native.snapshot_when(rcon, lambda s: set(s["actors"]) == {"CarryA", "CarryB"}
                         and s["nativeBranch"]["logins"].get("CarryA", 0) == login_counts["CarryA"] + 1
                         and s["actors"]["CarryA"]["safeGround"],
                         "Root reconnect did not restore the same player to safe ground")
    a.command("wait", ticks=20)
    rejoined = cleared([a, b], {"CarryA", "CarryB"})
    native.runtime_proof.validate(a.state()["runtimeProof"], report["packagedJar"], "unyieldingTest", "root native reconnect")
    native.check(report, "native-root-reconnect-keeps-passenger-grounded-without-reseating",
                 observed=rejoined, framesBefore=frames_before, framesAfter=a.state()["renderedWorldFrames"])

    root_before = rejoined["server"]["actors"]["CarryA"]
    passenger_before = rejoined["server"]["actors"]["CarryB"]
    a.command("walk", forward=True, yaw=180, pitch=0, ticks=12)
    a.command("wait", ticks=10)
    final = cleared([a, b], {"CarryA", "CarryB"})
    root_distance = root_before["z"] - final["server"]["actors"]["CarryA"]["z"]
    native.require(root_distance > 0.75 and all(abs(final["server"]["actors"]["CarryB"][axis] - passenger_before[axis]) < 0.08
                                              for axis in ("x", "y", "z")),
                   "Reconnected root could not walk independently or dragged its former passenger")
    native.check(report, "reconnected-root-walks-independently-with-all-original-members-retained",
                 distanceZ=root_distance, observed=final)
    picture(report, rcon, b, "native-root-rejoined-all-grounded",
            "Root reconnected and walked independently; both players and original pigs remain grounded with no stale seats")
    final = cleared([a, b], {"CarryA", "CarryB"})
    report["rootDisconnectMonitoring"] = final["server"]["nativeBranch"]
    report["finalServer"] = final["server"]
    report["clients"] = final["clients"]
    native.save(native.EVIDENCE / "report.json", report)
