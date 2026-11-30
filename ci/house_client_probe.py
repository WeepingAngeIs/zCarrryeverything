"""Actual two-client house acceptance, imported only by the hosted native launcher.

World preparation and observation use the test fixture. Placement, selection,
claims, party membership, pickup, movement, inventory actions and recovery use
the real clients' normal input/game-mode/command entry points.
"""
from __future__ import annotations

from concurrent.futures import ThreadPoolExecutor
import json
import math
from pathlib import Path
import time
from typing import Any, Callable

import client_probe as native


SOURCE = (2, 65, 2)
DESTINATION = (16, 65, 2)
FINAL_DESTINATION = (16, 65, 10)
FLOATING = (8, 67, 2)
OTHER_PLACER = (5, 68, 5)
RESERVATION = "carryeverything:custody_reservation"


class HouseFixture:
    def __init__(self, connection: native.Rcon):
        self.connection = connection

    def command(self, text: str, fence: bool = True) -> str:
        return self.connection.command(text, fence=fence)

    def fixture(self, operation: str = "snapshot") -> dict:
        reply = self.connection.command("carryhousetest " + operation)
        marker = "CARRYHOUSETEST_JSON "
        native.require(marker in reply, "House fixture did not return JSON: " + reply)
        result = json.loads(reply.split(marker, 1)[1])
        native.require("error" not in result, "House fixture failed: " + str(result))
        return result


def wait_state(fixture: HouseFixture, predicate: Callable[[dict], bool], label: str,
               seconds: int = 40) -> dict:
    return native.snapshot_when(fixture, predicate, label, seconds)


def position_text(position: tuple[int, int, int]) -> str:
    return " ".join(str(part) for part in position)


def offset_key(cell: dict) -> tuple[int, int, int]:
    return tuple(cell["offset"][axis] for axis in ("x", "y", "z"))


def world_key(cell: dict) -> tuple[int, int, int]:
    return tuple(cell["position"][axis] for axis in ("x", "y", "z"))


def canonical_region(region: list[dict]) -> dict[str, dict]:
    return {",".join(map(str, offset_key(cell))): {
        "block": cell["block"], "state": cell["state"],
        "fingerprint": cell.get("fingerprint"), "owner": cell.get("owner")
    } for cell in region}


def region_cell(region: list[dict], offset: tuple[int, int, int]) -> dict:
    return next(cell for cell in region if offset_key(cell) == offset)


def selected_cells(region: list[dict]) -> list[dict]:
    return [cell for cell in region if cell["block"] != "minecraft:air"]


def unchanged(snapshot: dict, region_name: str, expected: dict[str, dict]) -> bool:
    return canonical_region(snapshot[region_name]) == expected


def body_overhead(snapshot: dict) -> bool:
    body = snapshot.get("houseBodyEntity")
    if not body or body["frozen"] or "houseBodyView" not in snapshot:
        return False
    actor = snapshot["actors"].get("CarryA")
    if not actor:
        return False
    size = snapshot["houseBodyView"]["size"]
    target = {"x": actor["x"] - size["x"] / 2, "y": actor["y"] + actor["height"] + 0.75,
              "z": actor["z"] - size["z"] / 2}
    return math.sqrt(sum((body["origin"][axis] - target[axis]) ** 2 for axis in target)) < 0.025


def verify_tracked_bodies(fixture: HouseFixture, a: native.Client, b: native.Client,
                          report: dict, expected: int, token: str | None, label: str) -> dict:
    """Independent world/client entity enumeration, with ordinary packet convergence."""
    first_matching_tick: int | None = None
    last: dict = {}

    def converged() -> dict | None:
        nonlocal first_matching_tick, last
        server = fixture.fixture()
        clients = {client.name: client.state() for client in (a, b)}
        bodies = server["worldTrackedHouseBodies"]
        last = {"serverTick": server["tick"], "serverBodies": bodies,
                "clients": {name: {"count": state.get("trackedHouseBodyCount"),
                                     "bodies": state.get("trackedHouseBodies")} for name, state in clients.items()}}
        native.require(server["worldTrackedHouseBodyCount"] == len(bodies), "Server body-count observation is inconsistent")
        matches = len(bodies) == expected and not any(body["removed"] for body in bodies)
        if expected == 1:
            matches = matches and bodies[0]["token"] == token
        server_ids = {(body["id"], body["uuid"], body["token"]) for body in bodies}
        for state in clients.values():
            native.require("trackedHouseBodies" in state and "trackedHouseBodyCount" in state,
                           "Native client lacks independent house-entity telemetry")
            observed = state["trackedHouseBodies"]
            matches = matches and state["trackedHouseBodyCount"] == len(observed) == expected
            matches = matches and all(not body["removed"] and body["initialized"] for body in observed)
            matches = matches and {(body["id"], body["uuid"], body["token"]) for body in observed} == server_ids
        if not matches:
            first_matching_tick = None
            return None
        if first_matching_tick is None:
            first_matching_tick = server["tick"]
        # Keep observing through ten real server ticks so an immediately empty
        # client list cannot conceal a delayed stale spawn packet.
        if server["tick"] - first_matching_tick < 10:
            return None
        return {"server": server, "clients": clients, "stableServerTicks": server["tick"] - first_matching_tick}

    try:
        observed = native.eventually(converged, label, 30)
    finally:
        native.trace("independent-house-body-tracking", name=label, expectedCount=expected,
                     expectedToken=token, observed=last)
    native.check(report, label, expectedCount=expected, expectedToken=token,
                 stableServerTicks=observed["stableServerTicks"],
                 serverBodies=observed["server"]["worldTrackedHouseBodies"],
                 clientBodies={name: state["trackedHouseBodies"] for name, state in observed["clients"].items()},
                 observation="Actual ServerLevel entity stores and both ClientLevel render-entity stores; no controller registry shortcut")
    return observed["server"]


def assert_diamond_payload(snapshot: dict) -> None:
    payloads = snapshot["houses"]["CarryA"]["inventoryDiamondPayloads"]
    native.require(sum(item["count"] for item in payloads) == 7 and all(
        item.get("name") == "House custody payload"
        and item.get("identity") == "house-real-client-single-inventory"
        and item.get("serial") == 324161 for item in payloads),
        "The original seven diamonds lost or duplicated their distinctive item components")


def assert_claim(claim: dict, owner: str, access: bool) -> None:
    native.require(claim["ready"] and claim["claimed"] and claim["owner"] == owner,
                   "The observed real OPAC claim has the wrong readiness or owner: " + str(claim))
    native.require(claim["fullAccess"] is access and not claim["adminMode"] and not claim["moderatorMode"],
                   "The actual claim permissions or bypass modes differ: " + str(claim))


def teleport(fixture: HouseFixture, client: native.Client, x: float, y: float, z: float) -> dict:
    """Fixture positioning only; carrying-owner movement never calls this helper."""
    fixture.command(f"tp {client.name} {x:.5f} {y:.5f} {z:.5f}")
    client.command("wait", ticks=4)
    return wait_state(fixture, lambda s: math.hypot(s["actors"][client.name]["x"] - x,
                                                  s["actors"][client.name]["z"] - z) < 0.15,
                      "Fixture position reaches the native client")


def aim(fixture: HouseFixture, client: native.Client, target: tuple[float, float, float]) -> None:
    actor = fixture.fixture()["actors"][client.name]
    dx, dy, dz = target[0] - actor["x"], target[1] - actor["eyeY"], target[2] - actor["z"]
    yaw = math.degrees(math.atan2(dz, dx)) - 90
    pitch = -math.degrees(math.atan2(dy, math.hypot(dx, dz)))
    client.command("look", yaw=yaw, pitch=pitch, ticks=4)


def house_command(client: native.Client, text: str, expect_feedback: bool = True) -> str:
    # The actual production response proves the command was handled. Native
    # client command submission can finish before the server's next tick.
    paths = list(native.EVIDENCE.glob("*server*.log"))
    cursors = {path: path.stat().st_size for path in paths}
    client.command("command", text="carry house " + text, ticks=4)
    if not expect_feedback:
        return ""

    def response() -> str | None:
        for path in native.EVIDENCE.glob("*server*.log"):
            with path.open("r", encoding="utf-8", errors="replace") as source:
                source.seek(cursors.get(path, 0))
                content = source.read()
            for line in content.split("\n")[:-1]:
                marker = "CARRY_RESPONSE " + client.name + ": "
                if marker in line:
                    return line.split(marker, 1)[1]
        return None

    observed = native.eventually(response, "Actual house command response: " + text, 20)
    native.trace("house-response", actor=client.name, command=text, response=observed)
    return observed


def login(fixture: HouseFixture, a: native.Client, b: native.Client, report: dict) -> dict:
    for client in (a, b):
        def ready() -> dict | None:
            state = client.state()
            if not (state.get("connected") and state.get("screen") is None
                    and state.get("renderedWorldFrames", 0) >= 10):
                return None
            native.require(state.get("username") == client.name, "Wrong native client identity")
            native.require(all(mod in state.get("mods", {}) for mod in ("neoforge", "carryeverything", "openpartiesandclaims")),
                           "The actual client lacks NeoForge, Carry Everything or OPAC")
            return state if state.get("house", {}).get("capabilityAcknowledged") else None
        observed = native.eventually(ready, client.name + " real house-capable OPAC client login", 240)
        report["clients"][client.name] = observed
    state = wait_state(fixture, lambda s: len(s["actors"]) == 2 and all(
        s["houses"][name]["network"]["capable"] for name in ("CarryA", "CarryB")),
        "Both real server players acknowledge the versioned house capability")
    native.require(all(actor["realPlayer"] for actor in state["actors"].values()), "A house actor is a FakePlayer")
    report["realNeoForgeClients"] = 2
    report["rendered"] = True
    return state


def capture(report: dict, fixture: HouseFixture, client: native.Client, label: str, scenario: str) -> dict:
    before = fixture.fixture()
    shot = client.screenshot(label)
    after = fixture.fixture()
    shot.update(scenario=scenario, commit=report["commit"], runId=report["runId"],
                packagedJar=report["packagedJar"], scope="Original actual NeoForge house-client capture",
                serverBeforeCapture=before, serverAfterCapture=after, connectedPlayers=len(after["actors"]))
    shot.pop("submittedPigRenderUuidsAtCapture", None)
    native.save(native.EVIDENCE / Path(shot["file"]).with_suffix(".metadata.json"), shot)
    report["screenshots"].append(shot)
    native.save(native.EVIDENCE / "report.json", report)
    return shot


def walk_to(fixture: HouseFixture, client: native.Client, x: float, z: float, seconds: int = 40) -> dict:
    deadline = time.monotonic() + seconds
    last = fixture.fixture()
    while time.monotonic() < deadline:
        actor = last["actors"][client.name]
        dx, dz = x - actor["x"], z - actor["z"]
        distance = math.hypot(dx, dz)
        if distance < 0.18:
            return last
        yaw = math.degrees(math.atan2(dz, dx)) - 90
        client.command("walk", forward=True, yaw=yaw, pitch=0,
                       ticks=max(1, min(8, int(distance / 0.215))))
        last = fixture.fixture()
    raise TimeoutError(f"Native walking did not reach ({x},{z}); final actor={last['actors'][client.name]}")


def place_block(fixture: HouseFixture, client: native.Client, position: tuple[int, int, int],
                support: tuple[int, int, int], face: str, slot: int,
                expected_block: str, vantage: tuple[float, float, float]) -> dict:
    teleport(fixture, client, *vantage)
    client.command("select", slot=slot)
    client.command("use_block", x=support[0], y=support[1], z=support[2], face=face, ticks=4)

    def placed(snapshot: dict) -> bool:
        regions = snapshot["sourceHouse"] + snapshot["firstHouseDestination"] + snapshot["floating"]
        cell = next((cell for cell in regions if world_key(cell) == position), None)
        return bool(cell and cell["block"] == expected_block and cell.get("owner") == snapshot["actors"][client.name]["uuid"])
    return wait_state(fixture, placed, "Real placement and recorded actor provenance at " + str(position), 12)


def build_house(fixture: HouseFixture, a: native.Client, b: native.Client, report: dict) -> dict:
    native.trace("stage", name="native-house-construction-with-real-placement-provenance")
    placed: set[tuple[int, int, int]] = set()
    for y in range(65, 69):
        for z in range(2, 6):
            for x in range(2, 6):
                if x not in (2, 5) and y not in (65, 68) and z not in (2, 5):
                    continue
                if x == 3 and z == 2 and y in (66, 67):
                    continue
                position = (x, y, z)
                below = (x, y - 1, z)
                if y == 65 or below in placed:
                    support, face = below, "UP"
                else:
                    support, face = (x - 1, y, z), "EAST"
                    native.require(support in placed, "Construction plan lacks a genuine adjacent support")
                client = b if position == OTHER_PLACER else a
                place_block(fixture, client, position, support, face, 0, "minecraft:oak_planks",
                            (x + 0.5, y + 2.0, z - 1.5))
                placed.add(position)
                if client is b:
                    teleport(fixture, b, 18.5, 65, 0.5)
    native.require(len(placed) == 54, "Unexpected hollow shell count")
    place_block(fixture, a, (3, 66, 4), (3, 65, 4), "UP", 1, "minecraft:chest", (3.5, 66, 3.5))
    for dx in range(3):
        target = (8 + dx, 67, 2)
        support = (8, 66, 2) if dx == 0 else (7 + dx, 67, 2)
        place_block(fixture, a, target, support, "UP" if dx == 0 else "EAST", 0,
                    "minecraft:oak_planks", (8 + dx + 0.5, 69, 0.5))
    fixture.fixture("remove-scaffold")
    fixture.fixture("seed-chest")
    teleport(fixture, a, 0.5, 65, 3.5)
    teleport(fixture, b, 18.5, 65, 0.5)
    fixture.fixture("kit tools")
    for client in (a, b):
        client.command("select", slot=0)
        client.command("command", text="carry allow on")
    state = fixture.fixture()
    native.require(len(selected_cells(state["sourceHouse"])) == 55, "The source is not the intended55-cell house")
    native.require(state["otherPlacerCell"]["owner"] == state["actors"]["CarryB"]["uuid"], "The other-placer negative lacks real B provenance")
    native.require(all(cell.get("owner") == state["actors"]["CarryA"]["uuid"] for cell in state["floating"]), "Floating scan cells lack actual A provenance")
    native.check(report, "native-house-built-by-real-item-placement", server=state, shellBlocks=54,
                 filledChest=1, totalHouseCells=55, otherPlacerNegative=True, provenanceInjected=False)
    return state


def look_at_source(fixture: HouseFixture, a: native.Client, origin: tuple[int, int, int]) -> None:
    teleport(fixture, a, origin[0] - 1.5, 65, origin[2] + 1.5)
    aim(fixture, a, (origin[0], origin[1] + 1.5, origin[2] + 1.5))


def bounds(fixture: HouseFixture, a: native.Client, origin: tuple[int, int, int]) -> str:
    high = tuple(part + 3 for part in origin)
    return house_command(a, "bounds " + position_text(origin) + " " + position_text(high))


def source_claim_controls(fixture: HouseFixture, a: native.Client, b: native.Client, report: dict) -> None:
    native.trace("stage", name="actual-opac-house-source-claims-and-bounded-selection")
    teleport(fixture, a, 6.5, 65, 2.5)
    aim(fixture, a, (8, 67.5, 2.5))
    before = fixture.fixture()
    native.require(before["houses"]["CarryA"]["claims"]["source"]["ready"]
                   and not before["houses"]["CarryA"]["claims"]["source"]["claimed"], "Source must start genuinely unclaimed")
    response = house_command(a, "scan")
    state = fixture.fixture()
    native.require("candidate" not in state["houses"]["CarryA"] and not state["houses"]["CarryA"]["hasCustody"], "Unclaimed house scan was accepted")
    native.check(report, "house-unclaimed-source-denied", response=response, server=state)

    teleport(fixture, b, 6.5, 65, 5.5)
    b.command("command", text="oclaims claim")
    state = wait_state(fixture, lambda s: s["houses"]["CarryB"]["claims"]["source"]["claimed"], "B's actual source claim")
    assert_claim(state["houses"]["CarryA"]["claims"]["source"], state["actors"]["CarryB"]["uuid"], False)
    response = house_command(a, "scan")
    state = fixture.fixture()
    native.require("candidate" not in state["houses"]["CarryA"] and unchanged(state, "sourceHouse", canonical_region(before["sourceHouse"])), "A foreign claim scan changed source or produced a candidate")
    native.check(report, "house-unallied-source-claim-denied", response=response, server=state)
    b.command("command", text="oclaims unclaim")
    wait_state(fixture, lambda s: not s["houses"]["CarryA"]["claims"]["source"]["claimed"], "B removes its temporary source claim")
    teleport(fixture, b, 18.5, 65, 0.5)
    b.command("command", text="oclaims claim")
    wait_state(fixture, lambda s: s["houses"]["CarryB"]["claims"]["firstDestination"]["claimed"], "B claims the separate destination chunk")
    teleport(fixture, a, 0.5, 65, 3.5)
    a.command("command", text="oclaims claim")
    wait_state(fixture, lambda s: s["houses"]["CarryA"]["claims"]["source"]["fullAccess"], "A claims its actual source chunk")
    teleport(fixture, a, -1.5, 65, 3.5)
    a.command("command", text="oclaims claim")
    state = wait_state(fixture, lambda s: s["houses"]["CarryA"]["claims"]["overheadStart"]["claimed"], "A claims the initial overhead footprint")
    assert_claim(state["houses"]["CarryA"]["claims"]["source"], state["actors"]["CarryA"]["uuid"], True)
    assert_claim(state["houses"]["CarryA"]["claims"]["firstDestination"], state["actors"]["CarryB"]["uuid"], False)

    teleport(fixture, a, 6.5, 65, 2.5)
    aim(fixture, a, (8, 67.5, 2.5))
    house_command(a, "scan")
    state = wait_state(fixture, lambda s: s["houses"]["CarryA"].get("candidate", {}).get("blockCount") == 3, "Automatic bounded scan recognizes the isolated real A-built component")
    native.check(report, "house-auto-scan-positive-with-real-air-buffer", server=state)
    teleport(fixture, a, 9.5, 65, -1.5)
    aim(fixture, a, (9.5, 67.5, 2))
    house_command(a, "preview", expect_feedback=False)
    capture(report, fixture, a, "house-auto-scan-particle-preview", "Original in-mod3-cell automatic candidate particle preview before confirmation; no moving house exists")
    house_command(a, "cancel")
    # This separate scan example lies along the later transport corridor. Remove
    # it through normal native mining, before the large house is ever captured.
    a.command("select", slot=0)
    for x in range(8, 11):
        a.command("mine_block", x=x, y=67, z=2, face="NORTH", ticks=20)
    wait_state(fixture, lambda s: all(cell["block"] == "minecraft:air" for cell in s["floating"]),
               "Native mining clears the completed scan example from the transport path")
    look_at_source(fixture, a, SOURCE)
    response = house_command(a, "scan")
    state = fixture.fixture()
    native.require("candidate" not in state["houses"]["CarryA"], "Natural ground was incorrectly absorbed into an automatic house")
    native.check(report, "house-auto-scan-ground-ambiguity-requires-manual-boundary", response=response, server=state)
    response = bounds(fixture, a, SOURCE)
    state = fixture.fixture()
    native.require("candidate" not in state["houses"]["CarryA"] and "provenance" in response.lower(), "Manual selection did not reject the actually B-placed cell")
    native.check(report, "house-other-placer-cell-denied-even-in-owner-claim", response=response, server=state)

    teleport(fixture, a, 4.5, 69, 5.5)
    a.command("select", slot=0)
    a.command("mine_block", x=5, y=68, z=5, face="UP", ticks=20)
    wait_state(fixture, lambda s: s["otherPlacerCell"]["block"] == "minecraft:air", "A normally mines the B-placed repair cell")
    fixture.fixture("kit repair")
    a.command("select", slot=2)
    a.command("use_block", x=5, y=67, z=5, face="UP", ticks=4)
    wait_state(fixture, lambda s: s["otherPlacerCell"].get("owner") == s["actors"]["CarryA"]["uuid"], "Replacement provenance comes from actual A placement")
    fixture.fixture("kit glove")
    a.command("select", slot=0)
    look_at_source(fixture, a, SOURCE)
    bounds(fixture, a, SOURCE)
    state = wait_state(fixture, lambda s: s["houses"]["CarryA"].get("candidate", {}).get("blockCount") == 55, "Manual boundary checks all55 cells")
    candidate_before = state["houses"]["CarryA"]["candidate"]["candidateId"]
    house_command(a, "exclude 5 68 5")
    state = wait_state(fixture, lambda s: s["houses"]["CarryA"].get("candidate", {}).get("blockCount") == 54, "Excluded roof corner changes the candidate")
    native.require(state["houses"]["CarryA"]["candidate"]["candidateId"] != candidate_before, "Edited selection reused old confirmation authority")
    house_command(a, "include 5 68 5")
    state = wait_state(fixture, lambda s: s["houses"]["CarryA"].get("candidate", {}).get("blockCount") == 55, "Reincluded roof restores the reviewed boundary")
    native.require(all(cell.get("owner") == state["actors"]["CarryA"]["uuid"] for cell in selected_cells(state["sourceHouse"])), "The positive house contains an unverified placer")
    house_command(a, "preview", expect_feedback=False)
    capture(report, fixture, a, "house-reviewed-candidate", "Actual55-cell manual boundary after automatic ambiguity")
    native.check(report, "house-corrected-manual-candidate-and-preview", server=state)


def confirm_house(fixture: HouseFixture, a: native.Client, count: int, source_region: str) -> tuple[dict, str]:
    prepared = fixture.fixture()
    candidate = prepared["houses"]["CarryA"]["candidate"]
    native.require(candidate["blockCount"] == count, "Wrong candidate for the normal confirm command")
    house_command(a, "confirm " + candidate["candidateId"])
    state = wait_state(fixture, lambda s: s["houses"]["CarryA"].get("custody", {}).get("phase") == "HELD"
                       and body_overhead(s),
                       "Normal timed confirmation captures and lifts the real house", max(50, int(candidate["estimatedPickupTicks"] / 20) + 30))
    token = state["houses"]["CarryA"]["custody"]["token"]
    markers = selected_cells(state[source_region])
    native.require(len(markers) == count and all(cell["block"] == RESERVATION and cell.get("reservationToken") == token
                   and cell.get("reservationRole") == "SOURCE" for cell in markers), "Captured source lacks complete independent reservation witnesses")
    native.require(len({cell["reservationReceipt"] for cell in markers}) == count, "Source reservation receipts are duplicated")
    native.require({cell["reservationIndex"] for cell in markers} == set(range(count)),
                   "Source reservation indices do not independently cover every captured cell exactly once")
    native.require(len(state["houseBodyEntity"]["cells"]) == count and len(state["houseBodyView"]["cells"]) == count,
                   "Collision body differs from authoritative custody view")
    native.require(not state["houses"]["CarryA"]["flying"], "Carry movement unexpectedly uses Creative flight")
    return state, token


def first_carry_and_party(fixture: HouseFixture, a: native.Client, b: native.Client, report: dict) -> dict[str, dict]:
    original = canonical_region(fixture.fixture()["sourceHouse"])
    a.command("wait", ticks=120)
    idle = fixture.fixture()
    native.require(idle["serverPhaseMetrics"]["sampleTicks"] > 0
                   and idle["serverPhaseMetrics"]["totalObservedTicks"] > 0
                   and idle["serverPhaseMetrics"]["lastCompletedServerTick"] >= 0,
                   "The idle server-phase timing ring contains no actual completed samples")
    native.check(report, "house-two-client-idle-server-baseline", serverTick=idle["tick"],
                 wholeServer=idle["serverMetrics"], controller=idle["houseControllerMetrics"],
                 planner=idle["houseTransportMetrics"], serverPhases=idle["serverPhaseMetrics"],
                 idleClientTicks=120, connectedPlayers=2)
    state, token = confirm_house(fixture, a, 55, "sourceHouse")
    state = verify_tracked_bodies(fixture, a, b, report, 1, token,
                                  "held-survival-house-has-one-actual-server-and-client-body")
    native.require(state["houses"]["CarryA"]["gameMode"] == "survival", "Baseline house capture must run in Survival")
    native.check(report, "survival-house-timed-capture-and-real-reservation-witnesses", server=state)
    b.command("command", text="gamemode spectator")
    native.camera_at(fixture, b, 8, 68, -7, (0.5, 68.2, 3.5))
    capture(report, fixture, b, "house-above-walking-carrier", "Original visible55-cell house above the actual Survival carrier")
    b.command("command", text="gamemode survival")
    teleport(fixture, b, 18.5, 65, 0.5)
    state = walk_to(fixture, a, 13.75, 3.5)
    before_origin = state["houseBodyEntity"]["origin"]
    response = house_command(a, "place " + token + " " + position_text(DESTINATION))
    state = fixture.fixture()
    native.require(state["houses"]["CarryA"]["hasCustody"] and state["houses"]["CarryA"]["custody"]["token"] == token
                   and all(cell["block"] == "minecraft:air" for cell in state["firstHouseDestination"]),
                   "Unallied destination denial changed custody or world cells")
    assert_claim(state["houses"]["CarryA"]["claims"]["firstDestination"], state["actors"]["CarryB"]["uuid"], False)
    native.check(report, "house-real-unallied-destination-claim-denial", response=response, server=state, bodyOriginBefore=before_origin)

    a.command("command", text="oparties create")
    a.command("wait", ticks=8)
    a.command("command", text="oparties member invite CarryB")
    b.command("wait", ticks=8)
    b.command("command", text="oparties join")
    state = wait_state(fixture, lambda s: s["houses"]["CarryA"]["claims"]["firstDestination"]["fullAccess"]
                       and s["houses"]["CarryB"]["claims"]["source"]["fullAccess"],
                       "Actual OPAC invitation and join authorize both players' respective claims")
    for name in ("CarryA", "CarryB"):
        native.require(all(not claim["adminMode"] and not claim["moderatorMode"] for claim in state["houses"][name]["claims"].values()), "Party positive changed a bypass mode")
    house_command(a, "place " + token + " " + position_text(DESTINATION))
    state = wait_state(fixture, lambda s: not s["houses"]["CarryA"]["hasCustody"] and unchanged(s, "firstHouseDestination", original),
                       "Authorized retry places the exact55-cell world house", 60)
    native.require(all(cell["block"] == "minecraft:air" for cell in state["sourceHouse"]), "Successful house placement left a second source copy")
    native.check(report, "house-real-party-authorized-placement-and-exact-nbt", server=state, original=original)
    verify_tracked_bodies(fixture, a, b, report, 0, None,
                          "first-placement-removes-every-actual-server-and-client-house-body")
    b.command("command", text="gamemode spectator")
    native.camera_at(fixture, b, 12, 69, -3, (18, 67, 4))
    capture(report, fixture, b, "house-placed-in-authorized-claim", "Actual55-cell house restored as world blocks with original chest payload")
    return original


def spawner_controls(fixture: HouseFixture, a: native.Client, b: native.Client, report: dict) -> tuple[dict[str, dict], str]:
    a.command("command", text="gamemode creative")
    fixture.fixture("kit spawner")
    place_block(fixture, a, (18, 66, 4), (18, 65, 4), "UP", 4, "minecraft:spawner", (18.5, 66, 3.5))
    fixture.fixture("seed-spawner")
    fixture.fixture("kit glove")
    a.command("select", slot=0)
    look_at_source(fixture, a, DESTINATION)
    original = canonical_region(fixture.fixture()["firstHouseDestination"])
    # Verified against OPAC's official LeavePartyCommand: an ordinary member
    # uses /oparties leave. The B-owned claim itself remains unchanged.
    b.command("command", text="oparties leave")
    state = wait_state(fixture, lambda s: not s["houses"]["CarryA"]["claims"]["firstDestination"]["fullAccess"],
                       "Actual party departure removes A's access to B's spawner-house claim")
    assert_claim(state["houses"]["CarryA"]["claims"]["firstDestination"], state["actors"]["CarryB"]["uuid"], False)
    response = bounds(fixture, a, DESTINATION)
    state = fixture.fixture()
    native.require(state["houses"]["CarryA"]["gameMode"] == "creative"
                   and "candidate" not in state["houses"]["CarryA"]
                   and not state["houses"]["CarryA"]["hasCustody"]
                   and unchanged(state, "firstHouseDestination", original),
                   "Creative house selection bypassed the actual claim protecting its spawner")
    native.check(report, "house-creative-spawner-real-opac-claim-denied", response=response, server=state)
    teleport(fixture, a, 18.5, 66, 3.5)
    a.command("use_block", x=18, y=66, z=4, face="NORTH", ticks=10)
    state = fixture.fixture()
    native.require(not state["actors"]["CarryA"]["heldBlock"]
                   and not state["houses"]["CarryA"]["hasCustody"]
                   and unchanged(state, "firstHouseDestination", original),
                   "The ordinary Creative glove interaction bypassed the actual spawner claim")
    native.check(report, "single-spawner-creative-real-opac-claim-denied", server=state,
                 interaction="Actual native gameMode.useItemOn with main-hand tool and offhand carry glove")
    a.command("command", text="oparties member invite CarryB")
    b.command("wait", ticks=8)
    b.command("command", text="oparties join")
    state = wait_state(fixture, lambda s: s["houses"]["CarryA"]["claims"]["firstDestination"]["fullAccess"]
                       and s["houses"]["CarryB"]["claims"]["source"]["fullAccess"],
                       "Actual invitation and join restore the paired spawner-house positive")
    assert_claim(state["houses"]["CarryA"]["claims"]["firstDestination"], state["actors"]["CarryB"]["uuid"], True)
    look_at_source(fixture, a, DESTINATION)
    a.command("command", text="gamemode survival")
    response = bounds(fixture, a, DESTINATION)
    state = fixture.fixture()
    native.require("candidate" not in state["houses"]["CarryA"] and unchanged(state, "firstHouseDestination", original), "Survival selected or removed a house spawner")
    native.check(report, "house-survival-spawner-preparation-denied", response=response, server=state)
    a.command("command", text="gamemode creative")
    fixture.fixture("deny-spawner true")
    response = bounds(fixture, a, DESTINATION)
    state = fixture.fixture()
    native.require(state["houseDenials"]["spawner"] > 0 and "candidate" not in state["houses"]["CarryA"]
                   and unchanged(state, "firstHouseDestination", original), "Explicit spawner protection was bypassed by Creative house selection")
    native.check(report, "house-creative-protected-spawner-event-denied", response=response, server=state,
                 protectionKind="Explicit test CarryBlockPermissionEvent, separate from actual OPAC claim controls")
    fixture.fixture("deny-spawner false")
    bounds(fixture, a, DESTINATION)
    state = wait_state(fixture, lambda s: s["houses"]["CarryA"].get("candidate", {}).get("containsSpawner"), "Creative player-spawner candidate")
    house_command(a, "confirm " + state["houses"]["CarryA"]["candidate"]["candidateId"])
    a.command("wait", ticks=8)
    a.command("command", text="gamemode survival")
    state = wait_state(fixture, lambda s: not s["houses"]["CarryA"]["hasCustody"] and unchanged(s, "firstHouseDestination", original),
                       "Mode change cancels the still-uncommitted spawner house lift")
    native.check(report, "house-spawner-mode-change-during-warmup-preserves-source", server=state)
    house_command(a, "cancel")
    a.command("command", text="gamemode creative")

    # The second player boards the real placed house through its actual door.
    b.command("command", text="gamemode survival")
    teleport(fixture, b, 17.5, 65, 0.5)
    b.command("walk", forward=True, jump=True, yaw=0, pitch=0, ticks=16)
    b.command("walk", forward=True, yaw=0, pitch=0, ticks=10)
    b.command("wait", ticks=10)
    state = wait_state(fixture, lambda s: 17.25 < s["actors"]["CarryB"]["x"] < 17.75
                       and 3.15 < s["actors"]["CarryB"]["z"] < 3.8 and abs(s["actors"]["CarryB"]["y"] - 66) < 0.12,
                       "B walks and jumps through the ordinary house doorway")
    native.require(state["actors"]["CarryB"]["health"] >= 20 and not state["houses"]["CarryB"]["flying"], "Door entry needed flight or caused damage")
    native.check(report, "house-second-native-player-enters-world-doorway", server=state)
    # The chest is inset by1/16, while the adjacent spawner occupies its full
    # block. Door entry stops against the chest at local z1.7625, which leaves
    # the player's box overlapping the spawner's z2 plane for a sideways step.
    # Walk back into the real clear front-row lane before testing lateral room.
    b.command("walk", forward=True, yaw=180, pitch=0, ticks=2)
    b.command("wait", ticks=8)
    state = wait_state(fixture, lambda s: 3.31 < s["actors"]["CarryB"]["z"] < 3.65
                       and abs(s["actors"]["CarryB"]["y"] - 66) < 0.12,
                       "Native occupant stands clear of both back-row inventory blocks before lift")
    look_at_source(fixture, a, DESTINATION)
    bounds(fixture, a, DESTINATION)
    state, token = confirm_house(fixture, a, 56, "firstHouseDestination")
    state = wait_state(fixture, lambda s: s["houses"]["CarryB"]["supportedByHouse"] and s["houses"]["CarryB"]["network"]["ready"]
                       and s["actors"]["CarryB"]["uuid"] in s["houseBodyEntity"]["occupants"],
                       "The lifted native occupant stands on the translated collision floor")
    native.require(state["houses"]["CarryA"]["custody"]["containsSpawner"], "Spawner custody flag was not derived from the actual selected cells")
    native.check(report, "creative-spawner-house-lifts-real-supported-occupant", server=state)
    verify_tracked_bodies(fixture, a, b, report, 1, token,
                          "held-spawner-house-has-one-actual-server-and-client-body")
    return original, token


def moving_interior(fixture: HouseFixture, a: native.Client, b: native.Client, report: dict) -> None:
    before = fixture.fixture()
    before_client = b.state()["house"]
    with ThreadPoolExecutor(max_workers=2) as actions:
        carrier = actions.submit(a.command, "walk", forward=True, yaw=0, pitch=0, ticks=14)
        occupant = actions.submit(b.command, "walk", forward=True, yaw=-90, pitch=0, ticks=18)
        carrier.result(); occupant.result()
    after = fixture.fixture()
    old_origin, origin = before["houseBodyEntity"]["origin"], after["houseBodyEntity"]["origin"]
    old_local_x = before["actors"]["CarryB"]["x"] - old_origin["x"]
    local_x = after["actors"]["CarryB"]["x"] - origin["x"]
    native.require(origin["z"] - old_origin["z"] > 0.7 and local_x - old_local_x > 0.45,
                   "Two native input streams did not independently move carrier and interior occupant")
    native.require(local_x <= 2.72 and after["houses"]["CarryB"]["supportedByHouse"]
                   and abs(after["actors"]["CarryB"]["y"] - origin["y"] - 1) < 0.12,
                   "The occupant passed the moving wall or lost the actual floor")
    native.require(after["actors"]["CarryB"]["health"] >= 20 and not after["actors"]["CarryB"]["passenger"]
                   and not after["houses"]["CarryB"]["flying"], "Interior movement used a seat, flight or caused harm")
    observed_client = b.state()["house"]
    native.require(observed_client["collisionFaults"] == 0 and observed_client["baselineCorrections"] == before_client["baselineCorrections"],
                   "Steady moving-floor gameplay relied on repeated baseline teleports or had client collision faults")
    native.require(after["houses"]["CarryB"]["network"]["rebasedPackets"] > 0, "No actual native movement packet used the acknowledged house frame")
    native.check(report, "two-native-players-walk-with-moving-floor-and-solid-wall", before=before, after=after,
                 clientBefore=before_client, clientAfter=observed_client)
    b.command("camera", mode="FIRST_PERSON")
    b.command("look", yaw=135, pitch=25)
    capture(report, fixture, b, "house-native-interior-walking", "Original Survival occupant view inside the carried house after independent keyboard movement")
    baseline = fixture.fixture()
    for yaw in (0, 180, 0, 180):
        a.command("walk", forward=True, yaw=yaw, pitch=0, ticks=15)
    measured = fixture.fixture()
    native.require(baseline["serverPhaseMetrics"]["sampleTicks"] > 0
                   and measured["serverPhaseMetrics"]["sampleTicks"] > 0
                   and measured["serverPhaseMetrics"]["totalObservedTicks"] > baseline["serverPhaseMetrics"]["totalObservedTicks"]
                   and measured["serverPhaseMetrics"]["lastCompletedServerTick"] > baseline["serverPhaseMetrics"]["lastCompletedServerTick"],
                   "The server-phase timing samples did not advance during actual native house movement")
    native.check(report, "house-native-movement-profile", blocks=56, bounds=[4, 4, 4], connectedPlayers=2,
                 nativeCarrierMovementTicks=60, serverTickStart=baseline["tick"], serverTickEnd=measured["tick"],
                 plannerBefore=baseline["houseTransportMetrics"], plannerAfter=measured["houseTransportMetrics"],
                 controllerBefore=baseline["houseControllerMetrics"], controllerAfter=measured["houseControllerMetrics"],
                 wholeServerBefore=baseline["serverMetrics"], wholeServerAfter=measured["serverMetrics"],
                 serverPhasesBefore=baseline["serverPhaseMetrics"], serverPhasesAfter=measured["serverPhaseMetrics"],
                 metricBoundary="Planner metrics exclude controller permission hooks and custody IO. Legacy wholeServer fields are Minecraft's rolling100-tick ring recorded before NeoForge ServerTickEvent.Post. serverPhases measures Pre HIGHEST through Post LOWEST, including NORMAL Post services but not work outside that boundary. Neither field is whole-process cost.")
    a.command("walk", forward=True, yaw=-90, pitch=0, ticks=45)
    blocked = fixture.fixture()
    native.require(blocked["actors"]["CarryA"]["x"] < 20.05 and blocked["houseBodyEntity"]["origin"]["x"] + 4 <= 22.02,
                   "Translated house crossed the actual stone clearance barrier")
    native.require(blocked["houses"]["CarryB"]["supportedByHouse"] and blocked["actors"]["CarryB"]["health"] >= 20,
                   "Clearance stop lost or hurt the interior occupant")
    native.check(report, "house-full-structure-clearance-stops-carrier", server=blocked)
    walk_to(fixture, a, 14.5, 3.5)


def frozen_spawner_controls(fixture: HouseFixture, a: native.Client, b: native.Client,
                            token: str, report: dict) -> dict:
    a.command("command", text="gamemode survival")
    parked = wait_state(fixture, lambda s: s.get("houseBodyEntity", {}).get("frozen")
                        and s["houses"]["CarryA"]["hasSpawner"] and s["actors"]["CarryB"]["safeGround"],
                        "Survival mode parks spawner custody and gently grounds the occupant")
    native.require(parked["houses"]["CarryA"]["custody"]["token"] == token, "Mode change lost authoritative custody")
    origin = parked["houseBodyEntity"]["origin"]
    response_place = house_command(a, "place " + token + " " + position_text(FINAL_DESTINATION))
    response_recover = house_command(a, "recover " + token)
    a.command("walk", forward=True, yaw=180, pitch=0, ticks=5)
    state = fixture.fixture()
    native.require(state["houses"]["CarryA"]["hasSpawner"] and state["houseBodyEntity"]["origin"] == origin
                   and state["houseBodyEntity"]["frozen"] and all(cell["block"] == "minecraft:air" for cell in state["finalHouseDestination"]),
                   "Survival moved, placed or discarded spawner house custody")
    native.check(report, "house-survival-spawner-movement-placement-recovery-denied", server=state,
                 placementResponse=response_place, recoveryResponse=response_recover)
    guarded = fixture.fixture("travel-guard")
    travel = guarded["travelGuard"]
    native.require(travel["sameDimensionReturned"] and travel["sameDimensionStayed"]
                   and not travel["crossDimensionReturned"]
                   and travel["finalDimension"] == travel["sourceDimension"]
                   and travel["afterPosition"] == travel["beforePosition"],
                   "Actual boolean teleport API bypassed house custody or suppressed a same-level correction")
    native.require(guarded["houses"]["CarryA"]["custody"]["token"] == token
                   and guarded["houses"]["CarryA"]["hasSpawner"]
                   and guarded["houseBodyEntity"]["origin"] == origin
                   and unchanged(guarded, "firstHouseDestination", canonical_region(state["firstHouseDestination"])),
                   "Blocked direct travel changed the protected spawner house or its source witnesses")
    native.check(report, "house-actual-boolean-dimension-api-denies-custody-and-allows-same-level-correction",
                 server=guarded, entry="Test-only call of the real public API on the connected ServerPlayer; not a portal or native walking claim")
    a.command("command", text="gamemode creative")
    walk_to(fixture, a, 14.5, 3.5)
    house_command(a, "resume " + token)
    return wait_state(fixture, lambda s: s["houses"]["CarryA"].get("custody", {}).get("phase") == "HELD"
                      and body_overhead(s), "Creative owner explicitly resumes its parked house")


def remove_glove(client: native.Client) -> None:
    client.command("inventory_open")
    client.command("inventory_click", slot=45, button=8, clickType="SWAP")
    client.command("inventory_close")


def run_house_suite(rcon: native.Rcon, a: native.Client, b: native.Client, report: dict,
                    restart: Callable[[], tuple[native.Rcon, native.Client, native.Client]]) -> None:
    fixture = HouseFixture(rcon)
    report["housePrototype"] = True
    report["houseConstructionUsesCreativeFlight"] = True
    report["houseCarryUsesFlight"] = False
    report["notCovered"] = [entry for entry in report.get("notCovered", []) if entry != "house carrying"]
    report["notCovered"].extend(["House rotation or interdimension movement", "House moving block ticks/inventory menus/redstone",
                                 "Unknown modpack block entities", "Power-loss or filesystem-failure recovery", "Unmarked journal witness tampering"])
    try:
        initial = login(fixture, a, b, report)
        native.check(report, "two-actual-opac-house-capable-rendering-clients", server=initial,
                     clientMods={name: state["mods"] for name, state in report["clients"].items()})
        fixture.command("op CarryA")
        fixture.command("op CarryB")
        fixture.fixture("setup")
        build_house(fixture, a, b, report)
        source_claim_controls(fixture, a, b, report)
        first_carry_and_party(fixture, a, b, report)
        source_with_spawner, token = spawner_controls(fixture, a, b, report)
        moving_interior(fixture, a, b, report)
        frozen_spawner_controls(fixture, a, b, token, report)

        # Park explicitly before the real disconnect and process restart. No
        # setup/reset runs again after this point.
        house_command(a, "park")
        parked = fixture.fixture()
        session_before = parked["houseServerSessionId"]
        owner_uuid = parked["actors"]["CarryA"]["uuid"]
        source_receipts = {cell["reservationReceipt"] for cell in selected_cells(parked["firstHouseDestination"])}
        a.command("disconnect")
        disconnected = wait_state(fixture, lambda s: "CarryA" not in s["actors"] and s["actors"]["CarryB"]["safeGround"],
                                  "Actual carrier disconnect preserves custody and safe occupant ground")
        native.check(report, "house-carrier-disconnect-retains-parked-custody", before=parked, after=disconnected)
        rcon, a, b = restart()
        fixture = HouseFixture(rcon)
        rejoined = login(fixture, a, b, report)
        native.require(rejoined["houseServerSessionId"] != session_before and rejoined["actors"]["CarryA"]["uuid"] == owner_uuid,
                       "House restart did not create a new server process with the same actual owner")
        native.require(rejoined["houses"]["CarryA"]["hasCustody"] and rejoined["houses"]["CarryA"]["hasSpawner"]
                       and rejoined["houses"]["CarryA"]["custody"]["token"] == token,
                       "Held spawner house custody did not survive normal restart")
        native.require({cell.get("reservationReceipt") for cell in selected_cells(rejoined["firstHouseDestination"])} == source_receipts,
                       "Restart did not retain the same independent source reservation witnesses")
        rejoined = verify_tracked_bodies(fixture, a, b, report, 1, token,
                                         "held-house-restart-preserves-one-tracked-body-before-recovery")
        native.require(rejoined["worldTrackedHouseBodies"][0]["frozen"],
                       "Saved HELD house resumed movement before the owner's explicit recovery")
        house_command(a, "recover " + token)
        recovered = wait_state(fixture, lambda s: s["houses"]["CarryA"]["custody"]["phase"] == "HELD"
                               and body_overhead(s),
                               "Normal owner recovery resumes reconciled held custody")
        native.check(report, "house-held-normal-process-restart-and-owner-recovery", before=parked, rejoined=rejoined, recovered=recovered)
        verify_tracked_bodies(fixture, a, b, report, 1, token,
                              "held-house-restart-reconciles-one-actual-server-and-client-body")

        # A late real placement veto permits earlier cells, including the
        # inventory, to become authoritative world blocks before it fails.
        walk_to(fixture, a, 13.75, 11.5)
        fixture.fixture("late-place-veto true")
        response = house_command(a, "place " + token + " " + position_text(FINAL_DESTINATION))
        partial = wait_state(fixture, lambda s: s["houseDenials"]["latePlacement"] > 0
                             and region_cell(s["finalHouseDestination"], (1, 1, 2))["block"] == "minecraft:chest",
                             "Actual final-cell veto leaves earlier delivered inventory real", 60)
        native.require(partial["houses"]["CarryA"]["custody"]["phase"] == "PLACING" and "houseBodyView" not in partial,
                       "Partially delivered house was exposed as complete movable custody")
        native.require(region_cell(partial["finalHouseDestination"], (3, 3, 3))["block"] == RESERVATION,
                       "Late failure did not retain its undelivered destination witness")
        native.check(report, "house-real-late-placement-veto-retains-partial-journal", response=response, server=partial)
        a.command("command", text="gamemode survival")
        remove_glove(a)
        wait_state(fixture, lambda s: s["houses"]["CarryA"]["offhand"] == "minecraft:air", "Normal inventory swap removes glove before ordinary chest use")
        walk_to(fixture, a, 13.75, 9.5)
        walk_to(fixture, a, 17.5, 9.5)
        a.command("use_block", x=17, y=66, z=12, face="NORTH", ticks=4)
        wait_state(fixture, lambda s: s["houses"]["CarryA"]["menuSlots"] > 46, "Native player opens the already-real delivered chest")
        a.command("inventory_click", slot=0, button=0, clickType="QUICK_MOVE")
        extracted = wait_state(fixture, lambda s: region_cell(s["finalHouseDestination"], (1, 1, 2)).get("diamonds") == 0
                               and s["houses"]["CarryA"]["inventoryDiamonds"] == 7,
                               "Native chest click transfers the7 unique diamonds to the player")
        assert_diamond_payload(extracted)
        a.command("inventory_close")
        remove_glove(a)  # The same ordinary swap returns the glove from hotbar8.
        a.command("command", text="gamemode creative")
        expected_final = json.loads(json.dumps(source_with_spawner))
        expected_final["1,1,2"]["fingerprint"] = region_cell(extracted["finalHouseDestination"], (1, 1, 2))["fingerprint"]
        native.check(report, "house-delivered-inventory-extracted-before-recovery", server=extracted,
                     transfer="Real QUICK_MOVE from chest slot0 to actual player inventory", expectedAfterRecovery=expected_final)
        partial_session = extracted["houseServerSessionId"]
        rcon, a, b = restart()
        fixture = HouseFixture(rcon)
        resumed = login(fixture, a, b, report)
        native.require(resumed["houseServerSessionId"] != partial_session, "Partial journal was not tested across a fresh server process")
        native.require(region_cell(resumed["finalHouseDestination"], (1, 1, 2)).get("diamonds") == 0
                       and resumed["houses"]["CarryA"]["inventoryDiamonds"] == 7,
                       "Restart replayed inventory into an already-real delivered chest")
        assert_diamond_payload(resumed)
        resumed = verify_tracked_bodies(fixture, a, b, report, 0, None,
                                        "partial-placement-restart-retires-every-saved-house-body-view")
        if resumed["houses"]["CarryA"]["hasCustody"]:
            native.require(resumed["houses"]["CarryA"]["custody"]["phase"] != "HELD" and "houseBodyView" not in resumed,
                           "Partial restart reconstructed a second complete house")
            house_command(a, "recover " + token)
        final = wait_state(fixture, lambda s: not s["houses"]["CarryA"]["hasCustody"]
                           and unchanged(s, "finalHouseDestination", expected_final),
                           "Recovery finishes matching remaining markers without replenishing delivered inventory", 60)
        native.require(all(cell["block"] == "minecraft:air" for cell in final["sourceHouse"] + final["firstHouseDestination"]),
                       "Recovery left another source copy or reservation")
        native.require(final["houses"]["CarryA"]["inventoryDiamonds"] == 7
                       and region_cell(final["finalHouseDestination"], (1, 1, 2)).get("diamonds") == 0,
                       "Diamond payload is not conserved exactly once across partial restart")
        assert_diamond_payload(final)
        native.check(report, "house-partial-process-restart-does-not-replay-delivered-nbt", before=partial, rejoined=resumed,
                     final=final, expectedFinal=expected_final, exactDiamondTotal=7)
        final = verify_tracked_bodies(fixture, a, b, report, 0, None,
                                     "final-recovery-removes-every-actual-server-and-client-house-body")
        b.command("command", text="gamemode spectator")
        native.camera_at(fixture, b, 11, 73, 4, (18, 67, 12))
        capture(report, fixture, b, "house-recovered-world-structure", "Original fully placed house after normal partial-journal restart and exact inventory conservation")
        verify_tracked_bodies(fixture, a, b, report, 0, None,
                              "recovered-world-capture-retains-zero-house-body-views")
        report["housePrototypeTested"] = True
        report["houseFinalState"] = final
        report["houseWorldResetAfterConstruction"] = False
        report["houseOriginalDiamondTotal"] = 7
    except Exception:
        try:
            report["houseFailureState"] = fixture.fixture()
            report["houseFailureClients"] = {client.name: client.state() for client in (a, b)}
        except Exception as observation_error:
            report["houseFailureObservationError"] = str(observation_error)
        native.save(native.EVIDENCE / "report.json", report)
        raise
