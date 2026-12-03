#!/usr/bin/env python3
"""Two actual NeoForge clients, software rendered on a standard Actions runner.

Only an isolated offline localhost fixture world is accepted. ModDevGradle creates
the native launch scripts once; production is discovered from the packaged JAR,
while test fixtures remain a separate module. Every JVM records and checks that
archive's actual mod-file, class CodeSources, resources, dependency hashes and JVM.
Gameplay uses ordinary client input/game-mode paths. RCON observes server state.
"""
from __future__ import annotations

import hashlib
import json
import math
import os
from pathlib import Path
import shutil
import signal
import socket
import struct
import subprocess
import sys
import time
import traceback
from typing import Callable, Any
import runtime_proof


ROOT = Path(__file__).resolve().parents[1]
BUILD = ROOT / "build"
RUN = BUILD / "client-probe-server"
EVIDENCE = BUILD / "client-evidence"
PASSWORD = "carry-ci-local-only"
PROFILE = os.environ.get("CARRY_CLIENT_PROFILE", "standalone")
SUITE = os.environ.get("CARRY_CLIENT_SUITE", "carry")
SIZE_SCOPE = {
    "actualFaeTested": False,
    "controlledSizeOnly": True,
    "faeProfileStatus": "missing-effective-profile-and-unconfirmed-provider-hosting",
    "scaleMechanism": "Vanilla minecraft:generic.scale base attribute; no provider mod, data, or reach power",
    "carrierScale": 0.67,
    "passengerScale": 1.0,
}
BRANCH_SCOPE = {
    "actualFaeTested": False,
    "controlledSizeOnly": False,
    "normalSizeBranchOnly": True,
    "faeProfileStatus": "missing-effective-profile-and-unconfirmed-provider-hosting",
    "scaleMechanism": "Unmodified vanilla player base and effective scale 1.0; no Origins provider loaded",
}
HANDOFF_SCOPE = {
    "actualFaeTested": False,
    "controlledSizeOnly": False,
    "normalSizeHandoffOnly": True,
    "faeProfileStatus": "missing-effective-profile-and-unconfirmed-provider-hosting",
    "scaleMechanism": "Unmodified vanilla player base and effective scale 1.0; no Origins provider loaded",
}
HUNDRED_SCOPE = {
    "actualFaeTested": False,
    "controlledSizeOnly": False,
    "rendered100Only": True,
    "is100PlayerTest": False,
    "faeProfileStatus": "missing-effective-profile-and-unconfirmed-provider-hosting",
}
ROOT_DISCONNECT_SCOPE = {
    "actualFaeTested": False,
    "controlledSizeOnly": False,
    "normalSizeRootDisconnectOnly": True,
    "faeProfileStatus": "missing-effective-profile-and-unconfirmed-provider-hosting",
    "scaleMechanism": "Unmodified vanilla player base and effective scale 1.0; no Origins provider loaded",
}
SPAWNER_SCOPE = {
    "actualFaeTested": False,
    "controlledSizeOnly": False,
    "nonOpSpawnerOnly": True,
    "faeProfileStatus": "missing-effective-profile-and-unconfirmed-provider-hosting",
}

SELF_DISMOUNT_SCOPE = {
    **ROOT_DISCONNECT_SCOPE,
    "normalSizeSelfDismountOnly": True,
}
SELF_DISMOUNT_SCOPE.pop("normalSizeRootDisconnectOnly")

CAP_RELEASE_SCOPE = {
    "actualFaeTested": False,
    "controlledSizeOnly": False,
    "nativeCapReleaseOnly": True,
    "is100PlayerTest": False,
    "faeProfileStatus": "missing-effective-profile-and-unconfirmed-provider-hosting",
}


def save(path: Path, data: Any) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    temporary = path.with_suffix(path.suffix + ".tmp")
    temporary.write_text(json.dumps(data, indent=2), encoding="utf-8")
    temporary.replace(path)


def trace(kind: str, **data: Any) -> None:
    row = {"kind": kind, "wallTime": time.time(), **data}
    with (EVIDENCE / "events.jsonl").open("a", encoding="utf-8") as output:
        output.write(json.dumps(row) + "\n")
    if kind in {"stage", "check", "failure"}:
        print("CARRY_REAL_CLIENT " + json.dumps(row), flush=True)


def require(condition: bool, message: str) -> None:
    if not condition:
        raise AssertionError(message)


def eventually(probe: Callable[[], Any], description: str, seconds: int = 40) -> Any:
    deadline = time.monotonic() + seconds
    heartbeat = time.monotonic() + 15
    while time.monotonic() < deadline:
        value = probe()
        if value:
            return value
        if time.monotonic() > heartbeat:
            print("CARRY_REAL_CLIENT waiting: " + description, flush=True)
            heartbeat = time.monotonic() + 15
        time.sleep(0.1)
    raise TimeoutError(description)


class Rcon:
    def __init__(self) -> None:
        self.socket = socket.create_connection(("127.0.0.1", 25575), timeout=10)
        self.socket.settimeout(15)
        self.socket.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
        self.sequence = 10
        self.send(1, 3, PASSWORD)
        while True:
            request, kind, _ = self.receive()
            if kind == 2:
                require(request == 1, "RCON authentication rejected")
                break

    def send(self, request: int, kind: int, text: str) -> None:
        payload = text.encode("utf-8")
        self.socket.sendall(struct.pack("<iii", len(payload) + 10, request, kind) + payload + b"\0\0")

    def receive_exact(self, length: int) -> bytes:
        parts = bytearray()
        while len(parts) < length:
            part = self.socket.recv(length - len(parts))
            if not part:
                raise ConnectionError("RCON closed before its response")
            parts.extend(part)
        return bytes(parts)

    def receive(self) -> tuple[int, int, str]:
        length, = struct.unpack("<i", self.receive_exact(4))
        require(10 <= length <= 16_777_216, "Invalid RCON frame length")
        frame = self.receive_exact(length)
        request, kind = struct.unpack("<ii", frame[:8])
        return request, kind, frame[8:-2].decode("utf-8")

    def command(self, command: str, fence: bool = True) -> str:
        request = self.sequence
        self.sequence += 2
        marker = request + 1
        self.send(request, 2, command)
        pieces = []
        marker_sent = False
        while True:
            response, _, text = self.receive()
            if response == request:
                pieces.append(text)
                if not fence:
                    break
                if not marker_sent:
                    # Send a marker only after the first response. Minecraft's
                    # RCON reader may reject two requests coalesced in one read.
                    self.send(marker, 2, "list")
                    marker_sent = True
            elif response == marker:
                break
            else:
                raise RuntimeError(f"Unexpected RCON response {response} for {request}")
        result = "".join(pieces)
        trace("admin", command=command, response=result)
        return result

    def fixture(self, command: str = "snapshot") -> dict:
        response = self.command("carrytest " + command)
        marker = "CARRYTEST_JSON "
        require(marker in response, "Fixture did not return JSON: " + response)
        result = json.loads(response.split(marker, 1)[1])
        require("error" not in result, "Fixture failed: " + str(result))
        return result

    def close(self) -> None:
        self.socket.close()


class Client:
    def __init__(self, name: str, suffix: str, environment: dict[str, str]) -> None:
        self.name = name
        self.directory = BUILD / ("client-probe-" + suffix)
        self.control = EVIDENCE / "control" / name
        self.control.mkdir(parents=True, exist_ok=True)
        self.sequence = 0
        self.log = (EVIDENCE / (name + ".log")).open("w", encoding="utf-8")
        # LWJGL's default extraction directory is shared across processes. The
        # earlier hosted run observed a simultaneous-start native extraction
        # failure, so each real client gets its own ordinary extraction folder.
        native_directory = self.directory / "lwjgl-natives"
        native_directory.mkdir(parents=True, exist_ok=True)
        client_environment = environment.copy()
        extraction_option = "-Dorg.lwjgl.system.SharedLibraryExtractPath=" + str(native_directory)
        client_environment["JAVA_TOOL_OPTIONS"] = (client_environment.get("JAVA_TOOL_OPTIONS", "")
                                                   + " " + json.dumps(extraction_option)).strip()
        self.process = subprocess.Popen(
            ["bash", str(BUILD / "moddev" / ("runClientProbe" + suffix.upper() + ".sh"))],
            cwd=ROOT, env=client_environment, stdout=self.log, stderr=subprocess.STDOUT, start_new_session=True,
        )

    def state(self) -> dict:
        if self.process.poll() is not None:
            raise RuntimeError(f"{self.name} exited prematurely ({self.process.returncode})")
        path = self.control / "state.json"
        if not path.exists():
            return {}
        state = json.loads(path.read_text(encoding="utf-8"))
        if state.get("fatal"):
            raise RuntimeError(self.name + ": " + state["fatal"])
        return state

    def command(self, op: str, timeout: int = 45, **parameters: Any) -> dict:
        self.sequence += 1
        request = {"id": f"{self.sequence:05}", "op": op, **parameters}
        result_path = self.control / (request["id"] + ".result.json")
        save(self.control / "command.json", request)
        trace("client-command", client=self.name, command=request)

        def response() -> dict | None:
            if result_path.exists():
                return json.loads(result_path.read_text(encoding="utf-8"))
            self.state()
            return None

        result = eventually(response, self.name + " command " + op, timeout)
        require(result.get("ok", False), self.name + " command failed: " + str(result))
        trace("client-result", client=self.name, result=result)
        return result

    def screenshot(self, label: str) -> dict:
        filename = self.name + "-" + label + ".png"
        response = self.command("screenshot", file=filename)
        source = self.directory / "screenshots" / filename
        eventually(lambda: source.exists() and source.stat().st_size > 1000, "Screenshot was not written")
        destination = EVIDENCE / "screenshots" / filename
        destination.parent.mkdir(exist_ok=True)
        shutil.copy2(source, destination)
        return {"file": str(destination.relative_to(EVIDENCE)), "bytes": destination.stat().st_size,
                "sha256": hashlib.sha256(destination.read_bytes()).hexdigest(), "originalCapture": True,
                "clientAtCapture": response["command"].get("clientAtCapture", response["state"]),
                "submittedPigRenderUuidsAtCapture": response["command"].get("submittedPigRenderUuidsAtCapture", [])}

    def shutdown(self) -> dict:
        result = {"normalQuit": False}
        if self.process.poll() is None:
            try:
                self.command("quit", timeout=10)
                self.process.wait(timeout=20)
                result["normalQuit"] = self.process.returncode == 0
            except Exception as error:
                result["error"] = str(error)
                terminate(self.process)
        result["exitCode"] = self.process.returncode
        self.log.close()
        return result


def terminate(process: subprocess.Popen) -> None:
    if process.poll() is not None:
        return
    os.killpg(process.pid, signal.SIGTERM)
    try:
        process.wait(timeout=10)
    except subprocess.TimeoutExpired:
        os.killpg(process.pid, signal.SIGKILL)
        process.wait(timeout=10)


def wait_port(process: subprocess.Popen) -> None:
    def open_port() -> bool:
        if process.poll() is not None:
            raise RuntimeError("Dedicated client fixture server exited: " + str(process.returncode))
        try:
            with socket.create_connection(("127.0.0.1", 25575), timeout=0.3):
                return True
        except OSError:
            return False
    eventually(open_port, "Dedicated client fixture server startup", 240)


def prepared_world() -> None:
    RUN.mkdir(parents=True, exist_ok=True)
    (RUN / "eula.txt").write_text("eula=true\n", encoding="utf-8")
    (RUN / "server.properties").write_text("\n".join([
        "server-ip=127.0.0.1", "server-port=25565", "online-mode=false",
        "enforce-secure-profile=false", "enable-rcon=true", "rcon.port=25575",
        "rcon.password=" + PASSWORD, "broadcast-rcon-to-ops=false", "spawn-protection=0",
        "gamemode=survival", "difficulty=normal", "max-players=2", "view-distance=6",
        "simulation-distance=2", "level-name=carry-real-client-world", "level-type=minecraft:flat",
        "generate-structures=false", "allow-flight=false", "max-tick-time=60000",
        "motd=Isolated Carry Everything rendered client CI", "",
    ]), encoding="utf-8")
    if SUITE == "house":
        config = RUN / "carry-real-client-world" / "serverconfig" / "carryeverything-server.toml"
        config.parent.mkdir(parents=True, exist_ok=True)
        config.write_text("\n".join([
            "[housePrototype]", "enabled = true", "maximumBlocks = 64", "maximumAxis = 8",
            "maximumPickupTicks = 12000", "previewLifetimeTicks = 600", "",
        ]), encoding="utf-8")
    for suffix in ("a", "b"):
        directory = BUILD / ("client-probe-" + suffix)
        directory.mkdir(parents=True, exist_ok=True)
        (directory / "options.txt").write_text("\n".join([
            "graphicsMode:0", "renderDistance:" + ("6" if suffix == "b" else "2"), "simulationDistance:2", "maxFps:30",
            "enableVsync:false", "pauseOnLostFocus:false", "soundCategory_master:0.0",
            "onboardAccessibility:false", "tutorialStep:none", "guiScale:1", "mipmapLevels:0",
            "bobView:false", "entityShadows:false", "",
        ]), encoding="utf-8")


def check(report: dict, name: str, **observed: Any) -> None:
    row = {"name": name, "passed": True, **observed}
    report["checks"].append(row)
    trace("check", **row)
    save(EVIDENCE / "report.json", report)


def record_packaged_jar() -> dict:
    result = runtime_proof.packaged_jar()
    save(EVIDENCE / "packaged-jar.json", result)
    return result


def observe_runtime_session(rcon: Rcon, clients: list[Client], report: dict, phase: str) -> None:
    """Check all three actual JVMs before gameplay, including each real restart."""
    observed = {"phase": phase, "clients": {}}
    for client in clients:
        def ready() -> dict | None:
            state = client.state()
            return state if state.get("connected") and state.get("screen") is None \
                and state.get("renderedWorldFrames", 0) >= 10 else None
        state = eventually(ready, client.name + " packaged-JAR login and runtime proof", 240)
        proof = state.get("runtimeProof", {})
        runtime_proof.validate(proof, report["packagedJar"], PROFILE, client.name + " " + phase)
        require(proof["side"] == "CLIENT", client.name + " did not observe the native client side")
        observed["clients"][client.name] = proof
    server = rcon.fixture()
    observed["server"] = server.get("runtimeProof", {})
    runtime_proof.validate(observed["server"], report["packagedJar"], PROFILE, "dedicated server " + phase)
    require(observed["server"]["side"] == "DEDICATED_SERVER", "The server proof was not from a dedicated server")
    processes = [observed["server"]["process"], *(proof["process"] for proof in observed["clients"].values())]
    require(len({(process["pid"], process["startTime"]) for process in processes}) == 3,
            "Runtime proof did not identify three separate actual JVM processes")
    if report.get("runtimeProofs"):
        previous = report["runtimeProofs"][-1]
        require(previous["server"]["process"] != observed["server"]["process"]
                and all(previous["clients"][name]["process"] != proof["process"]
                        for name, proof in observed["clients"].items()),
                "Normal restart reused stale runtime proof from an earlier process")
    report.setdefault("runtimeProofs", []).append(observed)
    save(EVIDENCE / ("runtime-proof-" + phase + ".json"), observed)
    check(report, "packaged-jar-and-exact-runtime-" + phase, runtimeProof=observed)


def capture(report: dict, rcon: Rcon, client: Client, scenario: str, label: str,
            topology: str | None = None) -> dict:
    before = rcon.fixture()
    shot = client.screenshot(label)
    after = rcon.fixture()
    shot.update(scenario=scenario, commit=report["commit"], runId=report["runId"], packagedJar=report["packagedJar"],
                scope="Actual rendered NeoForge client in the isolated fixture world",
                serverBeforeCapture=before, serverAfterCapture=after,
                topology=topology, connectedPlayers=len(after["actors"]))
    if SUITE == "size-only":
        shot.update(SIZE_SCOPE)
        shot["productionOrigin"] = report["packagedJar"]["productionOrigin"]
        shot["scope"] = "Original capture of two real NeoForge clients using controlled vanilla base scales, not a Fae provider test"
    elif SUITE == "branch-only":
        shot.update(BRANCH_SCOPE)
        shot["productionOrigin"] = report["packagedJar"]["productionOrigin"]
        shot["scope"] = "Original native normal-size branching, clearance and middle-carrier reconnect capture; actual Fae remains untested"
    elif SUITE == "handoff-only":
        shot.update(HANDOFF_SCOPE)
        shot["productionOrigin"] = report["packagedJar"]["productionOrigin"]
        shot["scope"] = "Original native normal-size seated mob handoff between two real clients; actual Fae remains untested"
    elif SUITE == "hundred-only":
        shot.update(HUNDRED_SCOPE)
        shot["productionOrigin"] = report["packagedJar"]["productionOrigin"]
        shot["scope"] = "Original exact-alpha.2 100-pig branching capture; two connected clients, no new stress profile or Fae test"
        shot["renderCountMeaning"] = "Unique vanilla pigs submitted to the actual living-entity renderer in the captured framebuffer; occlusion can hide parts of bodies"
    elif SUITE == "root-disconnect-only":
        shot.update(ROOT_DISCONNECT_SCOPE)
        shot["productionOrigin"] = report["packagedJar"]["productionOrigin"]
        shot["scope"] = "Original native root-carrier disconnect/reconnect with a continuously connected player passenger; actual Fae remains untested"
    elif SUITE == "spawner-only":
        shot.update(SPAWNER_SCOPE)
        shot["productionOrigin"] = report["packagedJar"]["productionOrigin"]
        shot["scope"] = "Original native non-op Survival spawner denial and matched non-op Creative pickup/place in the player's own actual OPAC claim"
    elif SUITE == "cap-release-only":
        shot.update(CAP_RELEASE_SCOPE)
        shot["productionOrigin"] = report["packagedJar"]["productionOrigin"]
        shot["scope"] = "Original native 100-rider cap denial and ordinary full release within the existing two-client/100-pig fixture; original wide branching frame reused"
    elif SUITE == "self-dismount-only":
        shot.update(SELF_DISMOUNT_SCOPE)
        shot["productionOrigin"] = report["packagedJar"]["productionOrigin"]
        shot["scope"] = "Original normal-size native self-dismount, walking and key-release stop; both clients and server clear seats and unique players"
    else:
        shot["renderCountMeaning"] = "Unique vanilla pigs submitted to the living-entity renderer in the captured frame; occlusion can hide parts of bodies"
    sidecar = EVIDENCE / Path(shot["file"]).with_suffix(".metadata.json")
    save(sidecar, shot)
    report["screenshots"].append(shot)
    save(EVIDENCE / "report.json", report)
    return shot


def snapshot_when(rcon: Rcon, predicate: Callable[[dict], bool], description: str, seconds: int = 30) -> dict:
    def observe() -> dict | None:
        snapshot = rcon.fixture()
        return snapshot if predicate(snapshot) else None
    return eventually(observe, description, seconds)


def size_physical(snapshot: dict, label: str, slot: str | None) -> None:
    """Assert observed body geometry and all completed server ticks, not a model offset."""
    actors = snapshot["actors"]
    require(set(actors) == {"CarryA", "CarryB"}, label + ": expected the two real players only")
    for name, scale in (("CarryA", 0.67), ("CarryB", 1.0)):
        player = actors[name]
        require(player["realPlayer"] and player["alive"] and not player["removed"], label + ": invalid real player " + name)
        require(abs(player["scale"] - scale) < 1e-6 and abs(player["scaleBase"] - scale) < 1e-6,
                label + ": effective/base scale changed for " + name)
        require(player["pose"] == "STANDING" and not player["shift"] and abs(player["height"] - 1.8 * scale) < 1e-4
                and abs(player["width"] - 0.6 * scale) < 1e-4, label + ": unexpected actual body dimensions for " + name)
        bounds = player["boundingBox"]
        require(abs(bounds["maxX"] - bounds["minX"] - player["width"]) < 1e-4
                and abs(bounds["maxY"] - bounds["minY"] - player["height"]) < 1e-4,
                label + ": reported dimensions do not match the actual box for " + name)
        require(player["health"] == 20 and player["clear"]
                and not any(player[field] for field in ("blockCollision", "noPhysics", "inWall", "inLava", "onFire")),
                label + ": unsafe current physical state for " + name)
    monitor = snapshot["controlledSize"]
    require(monitor["actualFaeTested"] is False and monitor["controlledSizeOnly"] is True
            and monitor["faeProfileStatus"] == SIZE_SCOPE["faeProfileStatus"], label + ": wrong provider scope")
    require(monitor["observedTicks"] > 0 and all(monitor[key] == 0 for key in
            ("blockCollisionTicks", "hazardTicks", "noPhysicsTicks"))
            and monitor["carrierMinimumHealth"] == 20 and monitor["passengerMinimumHealth"] == 20,
            label + ": a completed server tick was unsafe: " + str(monitor))
    require(not {"neoorigins", "origins_fantasy", "originsfantasy"}.intersection(monitor["loadedModIds"]),
            label + ": an unauthorized Origins provider was loaded")
    require(actors["CarryA"]["safeGround"], label + ": the small carrier is not safely supported")
    rider = actors["CarryB"]
    if slot is None:
        require(snapshot["edgeCount"] == 0 and snapshot["liveSeatEntities"] == 0
                and snapshot["actualSeatedRiders"] == 0 and not rider["carried"] and not rider["passenger"]
                and rider.get("vehicle") is None and not rider["shouldRiderSit"] and rider["safeGround"],
                label + ": detach left a seat, ride pose, or unsupported player")
    else:
        require(snapshot["edgeCount"] == 1 and snapshot["liveSeatEntities"] == 1
                and snapshot["actualSeatedRiders"] == 1 and snapshot["seatPassengerOccurrences"] == 1
                and snapshot["duplicateSeatPassengerOccurrences"] == 0 and rider["carried"] and rider["passenger"]
                and rider["carrier"] == actors["CarryA"]["uuid"] and rider["seat"] == slot
                and rider["vehicleType"] == "carryeverything:seat" and rider["shouldRiderSit"] == (slot == "HEAD"),
                label + ": the actual one-rider membership or seat mode is wrong")


def size_clients(a: Client, b: Client, snapshot: dict, slot: str | None) -> dict:
    """Wait for both native entity stores to converge, including the remote player's box."""
    def observe() -> dict | None:
        states = {client.name: client.state() for client in (a, b)}
        for name, state in states.items():
            if not state.get("connected") or state.get("screen") is not None or state.get("health") != 20 \
                    or any(state.get("movementKeys", {}).values()):
                return None
            if state.get("vehicleType") != ("carryeverything:seat" if name == "CarryB" and slot else None):
                return None
            if state.get("shouldRiderSit") != (name == "CarryB" and slot == "HEAD"):
                return None
            players = {player["name"]: player for player in state.get("players", [])}
            if set(players) != {"CarryA", "CarryB"}:
                return None
            for actor_name, scale in (("CarryA", 0.67), ("CarryB", 1.0)):
                player = players[actor_name]
                expected = snapshot["actors"][actor_name]
                if player.get("pose") != "STANDING" or abs(player.get("scale", 0) - scale) > 1e-6 \
                        or abs(player.get("scaleBase", 0) - scale) > 1e-6 \
                        or abs(player.get("height", 0) - 1.8 * scale) > 1e-4 \
                        or abs(player.get("width", 0) - 0.6 * scale) > 1e-4 \
                        or player.get("passenger") != (actor_name == "CarryB" and slot is not None) \
                        or any(player.get(field, True) for field in ("blockCollision", "noPhysics", "inWall", "inLava", "onFire")) \
                        or any(abs(player[axis] - expected[axis]) > 0.12 for axis in ("x", "y", "z")):
                    return None
        return states
    return eventually(observe, "Both native clients did not converge to the observed controlled-size boxes and seat state")


def size_walk_until(rcon: Rcon, a: Client, slot: str, predicate: Callable[[dict], bool], description: str) -> dict:
    for _ in range(12):
        a.command("walk", forward=True, yaw=-90, pitch=0, ticks=8)
        a.command("wait", ticks=6)
        snapshot = rcon.fixture()
        size_physical(snapshot, description, slot)
        if predicate(snapshot):
            return snapshot
    raise AssertionError(description)


def size_picture(report: dict, rcon: Rcon, b: Client, label: str, scenario: str) -> None:
    # The actual passenger remains in the tested world. Only its ordinary camera
    # and independent look change; no spectator or teleport view substitutes it.
    b.command("camera", mode="THIRD_PERSON_BACK")
    b.command("look", yaw=-15, pitch=15)
    b.command("wait", ticks=8)
    capture(report, rcon, b, scenario, label, "One 0.67-scale real carrier and one 1.0-scale real player")


def run_size_suite(rcon: Rcon, a: Client, b: Client, report: dict) -> None:
    """Only the newly requested size/clearance gap, using the unchanged original JAR."""
    require(PROFILE == "unyieldingTest" and report["packagedJar"].get("productionOrigin") is not None,
            "The size-only suite requires the supplied original JAR and both pinned integrations")
    report.update(SIZE_SCOPE)
    report["clients"] = {client.name: client.state() for client in (a, b)}
    report["realNeoForgeClients"] = 2
    report["rendered"] = all(state.get("renderedWorldFrames", 0) >= 10 for state in report["clients"].values())
    require(report["rendered"], "The size-only suite requires two actually rendering native clients")
    failures = []
    for name, scenario in (("head", run_size_head), ("hand", run_size_hand)):
        try:
            scenario(rcon, a, b, report)
            report.setdefault("sizeScenarios", []).append({"name": name, "status": "passed"})
        except Exception as error:
            failure = {"name": name, "status": "failed", "failure": str(error), "traceback": traceback.format_exc()}
            # Preserve the failing state before the independently prepared next
            # case. A real geometry failure must never become a passing report.
            try:
                failure["server"] = rcon.fixture()
                failure["clients"] = {client.name: client.state() for client in (a, b)}
                capture(report, rcon, b, "Controlled-size " + name + " failure observation",
                        "controlled-size-" + name + "-failure")
            except Exception as observation_error:
                failure["observationError"] = str(observation_error)
            failures.append(failure)
            report.setdefault("sizeScenarios", []).append(failure)
            trace("failure", scenario=name, message=str(error), continuingOnlyIndependentSizeCase=True)
        save(EVIDENCE / "report.json", report)
    require(not failures, "Controlled-size scenario failure: " + "; ".join(
        failure["name"] + ": " + failure["failure"] for failure in failures))


def run_size_head(rcon: Rcon, a: Client, b: Client, report: dict) -> None:
    trace("stage", name="controlled-base-scale-head")
    rcon.fixture("setup real-client-size-head")
    for client in (a, b):
        client.command("command", text="carry allow on")
    snapshot_when(rcon, lambda s: all(player["allow"] for player in s["actors"].values()),
                  "Ordinary participation commands were not accepted")
    a.command("wait", ticks=12)
    initial = rcon.fixture()
    size_physical(initial, "controlled-scale setup", None)
    clients = size_clients(a, b, initial, None)
    require(all(not {"neoorigins", "origins_fantasy", "originsfantasy"}.intersection(state["loadedModIds"]) for state in clients.values()),
            "An unauthorized Origins provider was loaded in a native client")
    check(report, "controlled-base-scales-observed-by-server-and-both-clients", server=initial, clients=clients, **SIZE_SCOPE)
    size_picture(report, rcon, b, "controlled-size-standing-pair", "Controlled vanilla scales before attachment; no Fae provider")

    a.command("command", text="carry seat head")
    a.command("select", slot=0)
    a.command("interact", target=initial["actors"]["CarryB"]["uuid"])
    snapshot_when(rcon, lambda s: s["edgeCount"] == 1 and s["actors"]["CarryB"]["seat"] == "HEAD",
                  "Ordinary glove interaction did not create the controlled-size head seat")
    a.command("wait", ticks=10)
    mounted = rcon.fixture()
    size_physical(mounted, "head attachment", "HEAD")
    check(report, "controlled-size-native-glove-head-seat", server=mounted, clients=size_clients(a, b, mounted, "HEAD"))
    size_picture(report, rcon, b, "controlled-size-head-seat", "Normal player seated on a 0.67-scale carrier's head")

    passed = size_walk_until(rcon, a, "HEAD", lambda s: min(p["boundingBox"]["minX"] for p in s["actors"].values()) > 6.45,
                             "The head-seat pair did not traverse the three-high opening through native input")
    require(passed["actors"]["CarryA"]["x"] < 9, "Head traversal overran the separate two-high test approach")
    check(report, "head-seat-traverses-three-high-opening", server=passed, clients=size_clients(a, b, passed, "HEAD"),
          clearance={"width": 1, "height": 3}, movementEntry="ordinary native forward key")

    a.command("select", slot=1)
    a.command("use_block", x=11, y=65, z=0, face="WEST")
    opened = snapshot_when(rcon, lambda s: "open=true" in s["controlledSize"]["ordinaryDoor"]["state"],
                           "The ordinary native door interaction did not open the oak door")
    a.command("select", slot=0)
    a.command("walk", forward=True, yaw=-90, pitch=0, ticks=45)
    a.command("wait", ticks=12)
    blocked = rcon.fixture()
    size_physical(blocked, "head two-high clearance stop", "HEAD")
    carrier, rider = blocked["actors"]["CarryA"], blocked["actors"]["CarryB"]
    require(carrier["x"] > 9.5 and rider["boundingBox"]["maxX"] <= 11.002
            and rider["boundingBox"]["maxY"] > 67.25 and carrier["boundingBox"]["maxY"] < 67,
            "The two-high negative did not stop specifically at the normal passenger's too-tall box")
    check(report, "head-seat-safely-stops-at-open-two-high-door", doorOpened=opened["controlledSize"]["ordinaryDoor"],
          server=blocked, clients=size_clients(a, b, blocked, "HEAD"), clearance={"width": 1, "height": 2})
    size_picture(report, rcon, b, "controlled-size-head-clearance-stop", "Head-seat pair safely stopped before an open two-high doorway")

    a.command("command", text="carry drop")
    snapshot_when(rcon, lambda s: s["edgeCount"] == 0 and s["actors"]["CarryB"]["safeGround"],
                  "Ordinary drop did not safely ground the normal-size passenger")
    b.command("wait", ticks=12)
    dropped = rcon.fixture()
    size_physical(dropped, "head drop", None)
    drop_clients = size_clients(a, b, dropped, None)
    b.command("walk", forward=True, yaw=0, pitch=0, ticks=16)
    b.command("wait", ticks=10)
    free = rcon.fixture()
    size_physical(free, "free movement after head drop", None)
    require(free["actors"]["CarryB"]["z"] - dropped["actors"]["CarryB"]["z"] > 0.75,
            "Dropped passenger could not walk normally after the head-seat clearance stop")
    check(report, "head-drop-clears-seat-and-restores-native-walking", dropped=dropped, droppedClients=drop_clients,
          after=free, clients=size_clients(a, b, free, None))
    report["headScenarioMonitoring"] = free["controlledSize"]


def run_size_hand(rcon: Rcon, a: Client, b: Client, report: dict) -> None:
    trace("stage", name="controlled-base-scale-hand")
    rcon.fixture("setup real-client-size-hand")
    for client in (a, b):
        client.command("command", text="carry allow on")
    snapshot_when(rcon, lambda s: all(player["allow"] for player in s["actors"].values()),
                  "Ordinary participation commands were not accepted in the independent hand case")
    a.command("wait", ticks=12)
    a.command("command", text="carry seat hand")
    a.command("select", slot=0)
    a.command("interact", target=rcon.fixture()["actors"]["CarryB"]["uuid"])
    snapshot_when(rcon, lambda s: s["edgeCount"] == 1 and s["actors"]["CarryB"]["seat"] == "HAND",
                  "Ordinary glove interaction did not create the controlled-size hand carry")
    a.command("wait", ticks=10)
    hand = rcon.fixture()
    size_physical(hand, "hand attachment", "HAND")
    check(report, "controlled-size-native-glove-hand-carry", server=hand, clients=size_clients(a, b, hand, "HAND"))
    a.command("select", slot=1)
    a.command("use_block", x=11, y=65, z=0, face="WEST")
    snapshot_when(rcon, lambda s: "open=true" in s["controlledSize"]["ordinaryDoor"]["state"],
                  "The hand-carrying native player could not ordinarily open the oak door")
    a.command("select", slot=0)
    passed = size_walk_until(rcon, a, "HAND", lambda s: min(p["boundingBox"]["minX"] for p in s["actors"].values()) > 12.05,
                             "Hand carry did not traverse the ordinary open two-high oak doorway")
    require(passed["actors"]["CarryB"]["boundingBox"]["maxY"] < 67,
            "Hand carry appeared to pass without the real passenger box fitting the two-high opening")
    check(report, "hand-carry-traverses-ordinary-open-oak-door", server=passed, clients=size_clients(a, b, passed, "HAND"),
          clearance={"width": 1, "height": 2}, interactionEntry="MultiPlayerGameMode.useItemOn", movementEntry="ordinary native forward key")
    size_picture(report, rcon, b, "controlled-size-hand-door-traversal", "Normal player held through an ordinary open oak doorway by a 0.67-scale carrier")

    a.command("walk", forward=True, yaw=-90, pitch=0, ticks=40)
    a.command("wait", ticks=12)
    blocked = rcon.fixture()
    size_physical(blocked, "hand low-clearance stop", "HAND")
    carrier, rider = blocked["actors"]["CarryA"], blocked["actors"]["CarryB"]
    require(carrier["x"] > 14.5 and rider["boundingBox"]["maxX"] <= 17.002
            and rider["boundingBox"]["maxY"] > 66.5 and carrier["boundingBox"]["maxY"] < 66.5,
            "The low passage did not safely stop at the normal passenger's too-tall box")
    check(report, "hand-carry-safely-stops-at-one-and-half-high-clearance", server=blocked,
          clients=size_clients(a, b, blocked, "HAND"), clearance={"width": 1, "height": 1.5})
    size_picture(report, rcon, b, "controlled-size-hand-clearance-stop", "Hand-carried normal player safely stopped before a 1.5-high passage")

    b.command("walk", sneak=True, ticks=3)
    snapshot_when(rcon, lambda s: s["edgeCount"] == 0 and s["actors"]["CarryB"]["safeGround"],
                  "The actual sneak key did not safely self-dismount the hand-carried player")
    b.command("wait", ticks=12)
    dismounted = rcon.fixture()
    size_physical(dismounted, "native sneak self-dismount", None)
    dismount_clients = size_clients(a, b, dismounted, None)
    b.command("walk", forward=True, yaw=0, pitch=0, ticks=16)
    b.command("wait", ticks=10)
    free = rcon.fixture()
    size_physical(free, "free movement after native sneak", None)
    require(free["actors"]["CarryB"]["z"] - dismounted["actors"]["CarryB"]["z"] > 0.75,
            "Self-dismounted passenger could not walk normally after the tight clearance")
    check(report, "native-sneak-clears-hand-carry-and-restores-walking", dismounted=dismounted,
          dismountedClients=dismount_clients, after=free, clients=size_clients(a, b, free, None))
    report["handScenarioMonitoring"] = free["controlledSize"]
    report["clients"] = {client.name: client.state() for client in (a, b)}
    report["finalServer"] = free
    save(EVIDENCE / "report.json", report)


def run_suite(rcon: Rcon, a: Client, b: Client, report: dict) -> None:
    trace("stage", name="native-login")
    for client in (a, b):
        def ready() -> dict | None:
            state = client.state()
            if state.get("connected") and state.get("screen") is None and state.get("renderedWorldFrames", 0) >= 10:
                require(state.get("username") == client.name, "Native launch supplied the wrong username")
                require("neoforge" in state.get("mods", {}), "The client is not running NeoForge")
                require("carryeverything" in state["mods"], "Production carry mod is absent from the actual client")
                return state
            return None
        state = eventually(ready, client.name + " native NeoForge login and rendered world", 240)
        report["clients"][client.name] = state
        report["realNeoForgeClients"] = len(report["clients"])
    initial = snapshot_when(rcon, lambda s: len(s["actors"]) == 2, "Two real players did not reach server play state")
    require(all(p["realPlayer"] for p in initial["actors"].values()), "The server supplied a FakePlayer")
    report["rendered"] = True
    check(report, "two-rendering-neoforge-clients", server=initial,
          clientMods={name: state["mods"] for name, state in report["clients"].items()})

    rcon.fixture("setup real-client")
    for client in (a, b):
        client.command("command", text="carry allow on")
    snapshot_when(rcon, lambda s: all(p["allow"] for p in s["actors"].values()), "Ordinary participation commands were not accepted")
    b.command("wait", ticks=10)
    before = rcon.fixture()["actors"]["CarryB"]
    movement = b.command("walk", forward=True, yaw=0, pitch=0, ticks=20)
    free = snapshot_when(rcon, lambda s: s["actors"]["CarryB"]["z"] - before["z"] > 0.75,
                         "Normal key input did not move the free client")
    require(free["actors"]["CarryB"]["safeGround"], "Free movement did not remain on safe ground")
    check(report, "normal-key-free-movement", before=before, after=free["actors"]["CarryB"], client=movement["state"])

    trace("stage", name="glove-attach-and-anchor")
    rcon.fixture("setup real-client")
    a.command("wait", ticks=10)
    a.command("command", text="carry seat head")
    a.command("select", slot=0)
    target = rcon.fixture()["actors"]["CarryB"]["uuid"]
    a.command("interact", target=target)
    mounted = snapshot_when(rcon, lambda s: s["edgeCount"] == 1 and s["actors"]["CarryB"]["carried"], "Normal glove interaction did not attach the rider")
    eventually(lambda: b.state().get("vehicleType") == "carryeverything:seat", "Actual client did not receive its seat")
    require(mounted["actors"]["CarryB"]["carrier"] == mounted["actors"]["CarryA"]["uuid"], "Wrong logical carrier")
    check(report, "ordinary-game-mode-glove-attachment", server=mounted, client=b.state())
    a.command("camera", mode="THIRD_PERSON_BACK")
    capture(report, rcon, a, "two-real-players-head-carry", "head-carry", "One carrier and one seated player")
    anchored = rcon.fixture()["actors"]["CarryB"]
    b.command("walk", forward=True, yaw=0, pitch=0, ticks=20)
    after = rcon.fixture()["actors"]["CarryB"]
    require(after["carried"] and abs(after["x"] - anchored["x"]) < 0.05 and abs(after["z"] - anchored["z"]) < 0.05,
            "Mounted ordinary walking escaped the seat anchor")
    b.command("look", yaw=135, pitch=-15)
    turned = snapshot_when(rcon, lambda s: abs(s["actors"]["CarryB"]["yaw"] - 135) < 2,
                           "Seated client rotation did not reach the server")
    check(report, "anchored-walking-with-independent-look", before=anchored, after=turned["actors"]["CarryB"])

    root_before = rcon.fixture()["actors"]["CarryA"]
    a.command("walk", forward=True, yaw=0, pitch=0, ticks=20)
    def moved_and_anchored(snapshot: dict) -> bool:
        root = snapshot["actors"]["CarryA"]
        rider = snapshot["actors"]["CarryB"]
        return root["z"] - root_before["z"] > 0.75 and rider["carried"] and abs(rider["x"] - root["x"]) < 0.05 \
            and abs(rider["z"] - root["z"]) < 0.05

    # RCON may execute after a player movement packet and before the next server
    # Post tick updates seats. Require the completed geometry, not that transient.
    travelling = snapshot_when(rcon, moved_and_anchored,
                              "The carrying client and anchored rider did not complete their movement")
    root = travelling["actors"]["CarryA"]
    rider = travelling["actors"]["CarryB"]
    require(rider["carried"] and abs(rider["x"] - root["x"]) < 0.05 and abs(rider["z"] - root["z"]) < 0.05,
            "The rendered rider did not follow the moving carrier")
    expected_height = rider["y"] - root["y"]

    def client_follows() -> dict | None:
        state = b.state()
        tracked = next((p for p in state.get("players", []) if p["uuid"] == root["uuid"]), None)
        if tracked is not None and state.get("vehicleType") == "carryeverything:seat" \
                and abs(state["x"] - tracked["x"]) < 0.08 and abs(state["z"] - tracked["z"]) < 0.08 \
                and abs(state["y"] - tracked["y"] - expected_height) < 0.08 \
                and state["z"] - root_before["z"] > 0.75:
            return state
        return None

    followed = eventually(client_follows, "The actual rider client did not converge to its tracked carrier")
    check(report, "carrying-client-walks-with-seated-player", server=travelling, client=followed)

    # Let ordinary ground friction finish, then observe without sending movement.
    # The overlapping seated body must not continuously push its own carrier as
    # separate vanilla vehicle anchors interpolate on the rendering client.
    a.command("wait", ticks=15)
    idle_before = rcon.fixture()["actors"]["CarryA"]
    idle_client = a.command("wait", ticks=40)["state"]
    idle_after = rcon.fixture()
    stopped = idle_after["actors"]["CarryA"]
    require(not any(idle_client["movementKeys"].values()), "Native movement keys remained pressed after the walk")
    require(idle_after["edgeCount"] == 1 and idle_after["actors"]["CarryB"]["carried"],
            "The idle carry regression lost its attached rider")
    require(all(abs(stopped[axis] - idle_before[axis]) < 0.08 for axis in ("x", "y", "z"))
            and stopped["safeGround"] and stopped["health"] == 20,
            "An idle seated rider kept propelling its carrier after normal movement ended")
    check(report, "carry-stops-after-native-key-release", before=idle_before, after=stopped, client=idle_client)

    trace("stage", name="seated-ordinary-actions")
    rcon.fixture("setup mining")
    mine = rcon.fixture()["minePosition"]
    b.command("select", slot=1)
    mining = b.command("mine_block", **mine, face="WEST", ticks=120)
    mined = snapshot_when(rcon, lambda s: s["mine"]["block"] == "minecraft:air", "Ordinary seated mining did not destroy the reachable block")
    require(mined["actors"]["CarryB"]["carried"], "Mining detached the player")
    check(report, "seated-client-ordinary-mining", target=mine, server=mined, client=mining["state"])

    rcon.fixture("setup food")
    b.command("select", slot=2)
    b.command("use_item", ticks=40)
    fed = snapshot_when(rcon, lambda s: s["actors"]["CarryB"]["food"] > 6, "Seated normal item use did not eat bread")
    require(fed["actors"]["CarryB"]["inventory"][2]["count"] == 3, "Eating did not consume exactly one bread")
    require(fed["actors"]["CarryB"]["carried"], "Eating detached the player")
    check(report, "seated-client-eats-and-switches-items", player=fed["actors"]["CarryB"])

    opened = b.command("inventory_open")
    require((opened["state"].get("screen") or "").endswith(".InventoryScreen"), "Native inventory did not open while seated")
    for slot in (38, 39, 38):
        b.command("inventory_click", slot=slot, button=0, clickType="PICKUP")
    swapped = snapshot_when(rcon, lambda s: s["actors"]["CarryB"]["inventory"][2]["item"] == "minecraft:apple"
                            and s["actors"]["CarryB"]["inventory"][3]["item"] == "minecraft:bread",
                            "Native inventory click sequence did not swap slots")
    require(swapped["actors"]["CarryB"]["inventory"][2]["count"] == 5
            and swapped["actors"]["CarryB"]["inventory"][3]["count"] == 3, "Inventory swap changed item counts")
    capture(report, rcon, b, "seated-player-inventory", "seated-inventory", "One carrier and one seated player")
    b.command("inventory_close")
    check(report, "seated-native-inventory-with-exact-counts", player=swapped["actors"]["CarryB"])

    trace("stage", name="drop-and-recovered-walking")
    a.command("command", text="carry drop")
    grounded = snapshot_when(rcon, lambda s: s["edgeCount"] == 0 and s["actors"]["CarryB"]["safeGround"],
                             "Production drop did not safely ground the actual client")
    eventually(lambda: b.state().get("vehicle") is None, "Client retained a stale seat after drop")
    before = grounded["actors"]["CarryB"]
    b.command("walk", forward=True, yaw=180, pitch=0, ticks=20)
    recovered = snapshot_when(rcon, lambda s: before["z"] - s["actors"]["CarryB"]["z"] > 0.75,
                             "The dropped actual client could not walk normally")
    require(not recovered["actors"]["CarryB"]["passenger"] and recovered["actors"]["CarryB"]["pose"] == "STANDING",
            "Drop left a carried pose or passenger relationship")
    require(recovered["actors"]["CarryB"]["safeGround"], "Recovered movement left the fixture floor")
    check(report, "drop-clears-client-seat-and-restores-walking", before=before, after=recovered["actors"]["CarryB"])

    rcon.fixture("setup real-client")
    a.command("wait", ticks=10)
    a.command("select", slot=0)
    a.command("interact", target=target)
    snapshot_when(rcon, lambda s: s["edgeCount"] == 1, "Second ordinary attachment failed")
    eventually(lambda: b.state().get("vehicleType") == "carryeverything:seat", "Second client seat did not arrive")
    b.command("walk", sneak=True, ticks=3)
    dismounted = snapshot_when(rcon, lambda s: s["edgeCount"] == 0 and s["actors"]["CarryB"]["safeGround"],
                              "Native sneak dismount did not safely ground the rider")
    b.command("wait", ticks=5)
    require(b.state().get("vehicle") is None, "Native dismount left a client seat")
    check(report, "native-sneak-self-dismount", server=dismounted, client=b.state())
    capture(report, rcon, a, "native-sneak-dismount", "after-dismount", "No carry edges remain")
    report["finalServer"] = rcon.fixture()
    for client in (a, b):
        report["clients"][client.name]["finalState"] = client.state()


def stress_topology(snapshot: dict, expected_pigs: set[str]) -> dict:
    """Compare the graph with independently enumerated live seat passengers."""
    require(snapshot["edgeCount"] == 100 and snapshot["liveStressEntities"] == 100,
            "The visual stress scene is not 100 live carried entities")
    require(snapshot["liveSeatEntities"] == 100 and snapshot["actualSeatedRiders"] == 100
            and snapshot["seatPassengerOccurrences"] == 100 and snapshot["duplicateSeatPassengerOccurrences"] == 0
            and snapshot["allSeatPassengersAlive"], "Independent seat/passenger enumeration does not confirm 100 unique living riders")
    actual = snapshot["actualSeatRiderUuids"]
    require(len(actual) == len(set(actual)) == 100 and set(actual) == expected_pigs,
            "The actual seat membership differs from the 100 spawned vanilla pigs")
    tree = snapshot["tree"]
    root = snapshot["actors"]["CarryA"]["uuid"]
    require(tree["rootId"] == root and len(tree["nodes"]) == 101 and len(set(tree["nodes"])) == 101
            and set(tree["nodes"]) == expected_pigs | {root}, "The visual tree does not have exactly one player root plus 100 pig nodes")
    require(len(tree["edges"]) == 100 and {edge["rider"] for edge in tree["edges"]} == expected_pigs,
            "The graph disagrees with independent actual rider membership")
    children: dict[str, list[str]] = {}
    slots: dict[str, int] = {}
    for edge in tree["edges"]:
        children.setdefault(edge["carrier"], []).append(edge["rider"])
        slots[edge["slot"]] = slots.get(edge["slot"], 0) + 1
    require(len(children.get(root, [])) == 4, "The scene is a column instead of four simultaneous root branches")
    branching = sum(len(riders) > 1 for riders in children.values())
    require(branching == 49, "The scene does not contain the expected 48 nested comb branch points plus root")
    depths = {root: 0}
    pending = [root]
    while pending:
        parent = pending.pop()
        for child in children.get(parent, []):
            require(child not in depths, "Observed topology contains duplicate membership or a cycle")
            depths[child] = depths[parent] + 1
            pending.append(child)
    require(len(depths) == 101 and max(depths.values()) == 13, "Unexpected comb reachability or depth")
    return {"layout": "four outward comb arms", "root": "one real connected player",
            "carriedVanillaPigs": 100, "totalTreeNodes": 101, "edges": 100,
            "rootBranches": 4, "nestedBranchPoints": 48, "maximumDepth": 13,
            "slots": slots, "perArm": "13 pigs along hand links, with 12 separate head riders",
            "sourceNoAi": True, "connectedPlayers": len(snapshot["actors"]), "is100PlayerTest": False,
            "independentUniqueSeatRiders": len(set(actual)), "independentSeatEntities": snapshot["liveSeatEntities"]}


def camera_at(rcon: Rcon, client: Client, x: float, y: float, z: float, target: tuple[float, float, float]) -> None:
    # The observer alone uses ordinary spectator/teleport commands. The carrying
    # player's body and its tree are never moved by fixture camera setup.
    rcon.command(f"tp {client.name} {x:.5f} {y:.5f} {z:.5f}")
    client.command("wait", ticks=8)
    state = client.state()
    dx, dy, dz = target[0] - state["x"], target[1] - (state["y"] + 1.62), target[2] - state["z"]
    yaw = math.degrees(math.atan2(dz, dx)) - 90
    pitch = -math.degrees(math.atan2(dy, math.hypot(dx, dz)))
    client.command("look", yaw=yaw, pitch=pitch, ticks=8)


def run_visual_stress(rcon: Rcon, a: Client, b: Client, report: dict) -> None:
    trace("stage", name="100-live-entities-not-100-players-branch-assembly")
    prepared = rcon.fixture("setup real-client-stress")["snapshot"]
    groups = prepared["stressGroups"]
    require(len(groups) == 4 and all(len(group) == 25 for group in groups), "Visible stress fixture must provide four groups of 25")
    expected = {uuid for group in groups for uuid in group}
    require(len(expected) == 100 and prepared["liveStressEntities"] == 100, "Visible fixture did not spawn exactly 100 distinct live pigs")
    rcon.command("op CarryA")
    rcon.command("op CarryB")
    for client in (a, b):
        client.command("observe_entities", uuids=sorted(expected))
    a.command("command", text="carry shoulders on")
    a.command("select", slot=0)

    # Build bottom-up so each unseated subtree root remains within the production
    # three-block mob pickup distance. This never injects a carry graph directly.
    assembled_edges = 0
    for group_number, group in enumerate(groups):
        for index in range(11, -1, -1):
            for rider, slot in ((group[13 + index], "head"), (group[index + 1], "hand")):
                a.command("command", text=f"carry seatmob {group[index]} {rider} {slot}", ticks=1)
                assembled_edges += 1
        snapshot_when(rcon, lambda s: s["edgeCount"] == assembled_edges,
                      f"Production seatmob commands did not assemble arm {group_number + 1}")
        trace("stage", name="visible-arm-assembled", arm=group_number + 1, edges=assembled_edges)

    for group, slot in zip(groups, ("head", "left", "right", "hand")):
        a.command("command", text="carry seat " + slot)
        a.command("interact", target=group[0])
        assembled_edges += 1
        snapshot_when(rcon, lambda s: s["edgeCount"] == assembled_edges,
                      "Ordinary glove interaction did not collect the " + slot + " arm")
    a.command("look", yaw=0, pitch=0, ticks=10)
    full = rcon.fixture()
    topology = stress_topology(full, expected)
    check(report, "100-live-entity-branch-independent-count", topology=topology, server=full)

    # Keep a short, explicit live sample while both real clients stay connected.
    rcon.fixture("metrics-reset")
    b.command("wait", ticks=120)
    profiled = rcon.fixture()
    stress_topology(profiled, expected)
    check(report, "100-live-entity-rendered-profile", carryService=profiled["metrics"],
          wholeServer=profiled.get("serverMetrics"), sampleClientTicks=120, connectedPlayers=2,
          note="100 live vanilla entities; no AI pathfinding, not 100 player connections")

    b.command("command", text="gamemode spectator")
    b.command("camera", mode="FIRST_PERSON")
    observer = eventually(lambda: b.state() if set(b.state().get("trackedLivingPigUuids", [])) == expected else None,
                          "Actual observer client does not track all 100 fixture pigs")
    bounds = observer["trackedPigBounds"]
    center = tuple((bounds["min" + axis] + bounds["max" + axis]) * 0.5 for axis in ("X", "Y", "Z"))
    span = max(bounds["maxX"] - bounds["minX"], bounds["maxZ"] - bounds["minZ"], 12)
    camera_at(rcon, b, center[0] + span * 0.72, bounds["maxY"] + span * 0.55,
              center[2] + span * 0.88, center)
    eventually(lambda: expected.issubset(set(b.state().get("submittedPigRenderUuidsLastFrame", []))),
               "The wide camera did not submit all 100 pig entities to the actual renderer")
    topology_text = "Four outward comb arms; four root slots and 48 nested branch points; 100 pig riders plus one player root"
    wide = capture(report, rcon, b, "100-live-entities-four-branch-combs-wide",
                   "100-entities-not-100-players-wide-branches", topology_text)
    stress_topology(wide["serverBeforeCapture"], expected)
    stress_topology(wide["serverAfterCapture"], expected)
    require(expected.issubset(set(wide["submittedPigRenderUuidsAtCapture"])),
            "The original wide screenshot frame did not submit every fixture pig")

    root = full["actors"]["CarryA"]
    camera_at(rcon, b, root["x"] + 5.5, root["y"] + 2.0, root["z"] + 7.5,
              (root["x"], root["y"] + 1.35, root["z"]))
    close = capture(report, rcon, b, "100-live-entities-root-head-shoulders-and-hand-close",
                    "100-entities-not-100-players-close-seats", topology_text)
    stress_topology(close["serverBeforeCapture"], expected)
    stress_topology(close["serverAfterCapture"], expected)
    check(report, "100-live-entity-original-visual-evidence", topology=topology,
          wideFile=wide["file"], wideSha256=wide["sha256"], closeFile=close["file"], closeSha256=close["sha256"],
          wideSubmittedPigCount=len(set(wide["submittedPigRenderUuidsAtCapture"])),
          closeSubmittedPigCount=len(set(close["submittedPigRenderUuidsAtCapture"])))

    a.command("command", text="carry drop all")
    dropped = snapshot_when(rcon, lambda s: s["edgeCount"] == 0 and s["actualSeatedRiders"] == 0
                            and s["liveSeatEntities"] == 0, "The actual carrier's drop-all did not release the 100-entity tree")
    require(dropped["liveStressEntities"] == 100 and set(dropped["stressEntities"]) == expected,
            "Dropping the visual tree lost or replaced a living fixture entity")
    check(report, "100-live-entity-ordinary-drop-without-loss", server=dropped)
    report["visualStressTopology"] = topology
    report["headlessStressComparison"] = "The separate prior protocol stress fixture is an all-HEAD column; these original screenshots show a distinct four-arm branching fixture"


def main() -> int:
    if os.environ.get("GITHUB_ACTIONS") != "true":
        raise SystemExit("This harness only runs on GitHub Actions; no local build or launch.")
    if not os.environ.get("DISPLAY"):
        raise SystemExit("Run this Actions harness under xvfb-run; actual rendering is required.")
    if PROFILE not in {"standalone", "ftbTest", "carryonTest", "opacTest", "unyieldingTest"}:
        raise SystemExit("Unknown optional client profile " + PROFILE)
    if SUITE not in {"carry", "house", "size-only", "branch-only", "handoff-only", "hundred-only", "root-disconnect-only", "spawner-only", "self-dismount-only", "cap-release-only"}:
        raise SystemExit("Unknown rendered client suite " + SUITE)
    if SUITE in {"size-only", "branch-only", "handoff-only", "hundred-only", "root-disconnect-only", "spawner-only", "self-dismount-only", "cap-release-only"}:
        require(PROFILE == "unyieldingTest" and bool(os.environ.get("CARRY_PACKAGED_JAR"))
                and bool(os.environ.get("CARRY_ORIGINAL_JAR_RECEIPT")),
                "Narrow native testing requires the unchanged original archive and combined pinned profile")
    workspace = Path(os.environ.get("GITHUB_WORKSPACE", "")).resolve()
    require(workspace == ROOT, "Client harness must run at its checked-out Actions workspace")
    for directory in (EVIDENCE, RUN, BUILD / "client-probe-a", BUILD / "client-probe-b"):
        if directory.exists():
            shutil.rmtree(directory)
    EVIDENCE.mkdir(parents=True)
    report = {"status": "running", "profile": PROFILE, "suite": SUITE, "commit": os.environ.get("GITHUB_SHA"),
              "runId": os.environ.get("GITHUB_RUN_ID"), "runner": os.environ.get("RUNNER_OS"),
              "requestedNeoForgeClients": 2, "realNeoForgeClients": 0, "rendered": False, "allowFlight": False,
              "viewSettings": {"serverDistance": 6, "carrierClientDistance": 2, "observerClientDistance": 6, "simulationDistance": 2,
                               "note": "Server/observer view distance is a visual capture preset, separate from headless performance and not a 100-player claim"},
              "entryPoints": ["native QuickPlay multiplayer", "KeyMapping", "MultiPlayerGameMode", "ordinary client commands"],
              "notCovered": ["Fae/Origins mod integration", "100 connected players", "house carrying", "human visual judgment", "FTB claim controls"],
              "checks": [], "clients": {}, "screenshots": [], "lifecycle": {}, "runtimeProofs": [],
              "targetBaseline": runtime_proof.baseline(), "launchMode": "packaged-jar"}
    if SUITE == "house":
        report["notCovered"].remove("house carrying")
        report["notCovered"].extend(["larger or chunk-scale house capacity", "arbitrary modded block entities", "live mechanics while a house moves"])
    elif SUITE == "size-only":
        report.update(SIZE_SCOPE)
        report["notCovered"] = ["actual Fae/Origins provider or effective server profile", "provider powers or reach changes",
                                "continuous per-frame client prediction or visual clipping", "Cobblemon Unyielding as a full modpack",
                                "100 entities or players", "house carrying", "previously completed portal, claim, inventory, death, logout, or restart suites"]
        report["observationScope"] = "Actual server boxes and health are sampled every completed Post tick; both native clients' actual entity boxes are checked at recorded settled snapshots and original captures. Transient client prediction between samples is not excluded."
    elif SUITE == "branch-only":
        report.update(BRANCH_SCOPE)
        report["notCovered"] = ["actual Fae/Origins provider or effective profile", "the completed controlled-scale suite",
                                "continuous per-frame client prediction or visual clipping", "audible pop assessment",
                                "full Cobblemon Unyielding pack", "100 entities or players", "house carrying",
                                "previously completed portal, claims, inventory, death, or process-restart suites"]
        report["observationScope"] = "All four branch bodies are checked at completed server Post ticks with 0.002-block contact tolerance. Native client bodies are checked at settled snapshots and original captures; transient prediction between samples is not excluded."
    elif SUITE == "handoff-only":
        report.update(HANDOFF_SCOPE)
        report["notCovered"] = ["actual Fae/Origins provider or effective profile", "full Cobblemon Unyielding pack",
                                "three-player or player-as-payload handoffs", "every intermediate client prediction frame",
                                "audible pop assessment", "previously completed core, branch/reconnect, scale, claims, house and stress suites"]
        report["observationScope"] = "Two real normal-size players and one vanilla pig; completed server Post ticks use 0.002-block contact tolerance, both native clients are checked at settled observations. No direct reparenting or seeded carry graph."
    elif SUITE == "hundred-only":
        report.update(HUNDRED_SCOPE)
        report["notCovered"] = ["100 connected players", "AI or pathfinding load", "new headless stress or performance profile",
                                "Fae/Origins", "full Cobblemon Unyielding pack", "every body unobscured in the image",
                                "previously completed smaller-tree, clearance, dismount, handoff, house, portal or claim suites"]
        report["observationScope"] = "One original rendered frame of the existing four-comb 100-pig fixture. Graph and independent live seat/rider UUID sets bracket the capture and match the observer's tracked riders, vehicles and submitted render UUIDs."
    elif SUITE == "root-disconnect-only":
        report.update(ROOT_DISCONNECT_SCOPE)
        report["notCovered"] = ["actual Fae/Origins provider or effective profile", "full Cobblemon Unyielding pack",
                                "network timeout or abrupt process failure", "every intermediate client prediction frame",
                                "audible pop assessment", "previously completed drop, self-dismount, middle logout, clearance, handoff, scale, claims, house and stress suites"]
        report["observationScope"] = "One normal native root disconnect/reconnect on the existing approved two-player/two-pig fixture. The passenger stays connected and walks on safe ground. Completed server Post ticks use 0.002-block contact tolerance; native states and original captures are checked at settled observations."
    elif SUITE == "spawner-only":
        report.update(SPAWNER_SCOPE)
        report["notCovered"] = ["unknown modded or generated spawners", "full Cobblemon Unyielding pack", "Fae/Origins",
                                "previously completed protected/claim-denied spawner, indirect house, carry tree, release, scale, stress and restart suites"]
        report["observationScope"] = "One ordinary player-placed vanilla spawner. The same native non-op player attempts pickup in Survival, then Creative pickup/place inside their own OPAC claim with bypass modes off. Server interaction receipts, authoritative game mode and operator status, custody, bounded world counts and original spawner NBT are recorded."
    elif SUITE == "cap-release-only":
        report.update(CAP_RELEASE_SCOPE)
        report["notCovered"] = ["100 connected players", "Fae or scaled-body substitute", "full Cobblemon Unyielding pack",
                                "AI/pathfinding or new performance profile", "all pigs visually separable after release",
                                "previously completed smaller-tree, clearance, dismount, logout, house, portal or claim matrices"]
        report["observationScope"] = "Existing two native clients and 100 vanilla pigs at existing maxCarried=100. After approved assembly, non-op native glove pickup of the root would require 101 carried entities and must be denied with actual client feedback. Native /carry drop all must ground the same 100 UUIDs and clear server and both clients seats. Settled observations and 30 idle ticks; no new entities or cap change."
    elif SUITE == "self-dismount-only":
        report.update(SELF_DISMOUNT_SCOPE)
        report["notCovered"] = ["Fae/Origins or scaled-body stand-in", "full Cobblemon Unyielding pack",
                                "every intermediate prediction frame", "other seat slots", "audible pop assessment",
                                "previously completed carry actions, drop, logout, clearance, spawner, house, portal and stress matrices"]
        report["observationScope"] = "One ordinary head-seated normal-size player uses native sneak to dismount, then native forward input to walk and release to stop. Authoritative unique rider/seat counts, both native clients' tracked seats and unique players, normal poses and movement are checked at settled snapshots. Original production archive is reused."
    save(EVIDENCE / "report.json", report)
    prepared_world()
    environment = os.environ.copy()
    environment.update(LIBGL_ALWAYS_SOFTWARE="true", GALLIUM_DRIVER="llvmpipe", ALSOFT_DRIVERS="null")
    profile_arguments = [] if PROFILE == "standalone" else ["-P" + PROFILE]
    clients: list[Client] = []
    server = None
    server_log = None
    rcon = None
    restart_count = 0

    def restart_session() -> tuple[Rcon, Client, Client]:
        """A real normal stop/relaunch of the same fixture world, without preparation or resets."""
        nonlocal server, server_log, rcon, clients, restart_count
        restart_count += 1
        suffix = "before-restart-" + str(restart_count)
        trace("stage", name="normal-client-and-server-restart", restart=restart_count)
        old_clients = {}
        for client in reversed(clients):
            old_clients[client.name] = client.shutdown()
            old_clients[client.name]["processPid"] = client.process.pid
            require(old_clients[client.name]["normalQuit"], "Client did not close normally before restart: " + client.name)
            log = EVIDENCE / (client.name + ".log")
            if log.exists():
                log.replace(EVIDENCE / (client.name + "-" + suffix + ".log"))
            control = EVIDENCE / "control" / client.name
            if control.exists():
                control.replace(EVIDENCE / "control" / (client.name + "-" + suffix))
            logs = client.directory / "logs"
            if logs.exists():
                shutil.copytree(logs, EVIDENCE / ("logs-" + suffix) / client.name, dirs_exist_ok=True)
        require(server is not None and rcon is not None, "No running fixture server to restart")
        rcon.command("stop", fence=False)
        server.wait(timeout=45)
        require(server.returncode == 0, "Dedicated fixture server did not stop normally before restart")
        rcon.close()
        rcon = None
        if server_log is not None:
            server_log.close()
        if (RUN / "logs").exists():
            shutil.copytree(RUN / "logs", EVIDENCE / ("logs-" + suffix) / "server", dirs_exist_ok=True)
        restart_observation = {"index": restart_count, "clients": old_clients, "oldServerPid": server.pid,
                    "serverExitCode": server.returncode, "normalStop": True, "sameWorld": True, "preparedAgain": False}
        report["lifecycle"].setdefault("restarts", []).append(restart_observation)
        save(EVIDENCE / "report.json", report)
        server_log = (EVIDENCE / ("dedicated-server-after-restart-" + str(restart_count) + ".log")).open("w", encoding="utf-8")
        server = subprocess.Popen(["bash", str(BUILD / "moddev" / "runClientProbeServer.sh")],
                                  cwd=ROOT, env=environment, stdout=server_log, stderr=subprocess.STDOUT, start_new_session=True)
        restart_observation["newServerPid"] = server.pid
        wait_port(server)
        rcon = Rcon()
        clients = [Client("CarryA", "a", environment), Client("CarryB", "b", environment)]
        restart_observation["newClientPids"] = {client.name: client.process.pid for client in clients}
        save(EVIDENCE / "report.json", report)
        observe_runtime_session(rcon, clients, report, "restart-" + str(restart_count))
        return rcon, clients[0], clients[1]

    try:
        trace("stage", name="prepare-native-launch-scripts")
        supplied = os.environ.get("CARRY_PACKAGED_JAR")
        before = None
        archive_arguments = ["jar"]
        if supplied is not None:
            before = record_packaged_jar()
            report["packagedJarBeforeFixtureCompilation"] = before
            shutil.copy2(Path(os.environ["CARRY_ORIGINAL_JAR_RECEIPT"]), EVIDENCE / "original-jar-receipt.json")
            archive_arguments = ["-PcarryPackagedJar=" + before["path"]]
        with (EVIDENCE / "prepare.log").open("w", encoding="utf-8") as output:
            subprocess.run([str(ROOT / "gradlew"), "--no-daemon", *profile_arguments,
                            *archive_arguments, "createClientProbeServerLaunchScript", "createClientProbeALaunchScript", "createClientProbeBLaunchScript"],
                           cwd=ROOT, env=environment, stdout=output, stderr=subprocess.STDOUT, timeout=720, check=True)
        report["packagedJar"] = record_packaged_jar()
        if before is not None:
            require(report["packagedJar"] == before, "Fixture compilation changed the selected original production archive or its receipt")
        environment["CARRY_EXPECTED_JAR_SHA256"] = report["packagedJar"]["sha256"]
        report["launchFiles"] = runtime_proof.preserve_launch_files(EVIDENCE / "launch", ["ClientProbeServer", "ClientProbeA", "ClientProbeB"])
        save(EVIDENCE / "report.json", report)
        server_log = (EVIDENCE / "dedicated-server.log").open("w", encoding="utf-8")
        server = subprocess.Popen(["bash", str(BUILD / "moddev" / "runClientProbeServer.sh")],
                                  cwd=ROOT, env=environment, stdout=server_log, stderr=subprocess.STDOUT, start_new_session=True)
        wait_port(server)
        rcon = Rcon()
        clients.append(Client("CarryA", "a", environment))
        clients.append(Client("CarryB", "b", environment))
        observe_runtime_session(rcon, clients, report, "initial")
        if SUITE == "house":
            from house_client_probe import run_house_suite
            run_house_suite(rcon, clients[0], clients[1], report, restart_session)
        elif SUITE == "size-only":
            run_size_suite(rcon, clients[0], clients[1], report)
        elif SUITE == "branch-only":
            from branch_client_probe import run_branch_suite
            run_branch_suite(rcon, clients[0], clients[1], report)
        elif SUITE == "handoff-only":
            from handoff_client_probe import run_handoff_suite
            run_handoff_suite(rcon, clients[0], clients[1], report)
        elif SUITE == "hundred-only":
            from hundred_client_probe import run_hundred_suite
            run_hundred_suite(rcon, clients[0], clients[1], report)
        elif SUITE == "root-disconnect-only":
            from root_disconnect_client_probe import run_root_disconnect_suite
            run_root_disconnect_suite(rcon, clients[0], clients[1], report)
        elif SUITE == "spawner-only":
            from spawner_client_probe import run_spawner_suite
            run_spawner_suite(rcon, clients[0], clients[1], report)
        elif SUITE == "cap-release-only":
            from cap_release_client_probe import run_cap_release_suite
            run_cap_release_suite(rcon, clients[0], clients[1], report)
        elif SUITE == "self-dismount-only":
            from self_dismount_client_probe import run_self_dismount_suite
            run_self_dismount_suite(rcon, clients[0], clients[1], report)
        else:
            run_suite(rcon, clients[0], clients[1], report)
            reused_run = os.environ.get("CARRY_REUSE_100_RUN")
            if reused_run:
                require(reused_run == "46520685887", "Only the pinned inspected 100-entity evidence run may be reused")
                report["reusedEvidence"] = [{
                    "scenario": "100 live carried pigs in four branching combs; two connected players",
                    "runId": reused_run, "commit": "c198105585733f0efb25409ff2a177a769e146c8",
                    "actionsRun": "https://github.com/WeepingAngeIs/zCarrryeverything/actions/runs/" + reused_run,
                    "packagedJar": {"file": "carryeverything-0.1.0-alpha.1.jar",
                                    "sha256": "76c76bf74c3f3f8358d141965b309354f11e39588cbbc9c0547e4fe2febb5dc0"},
                    "scope": "Original inspected historical screenshots and counts; these do not test or depict the current JAR",
                }]
                trace("stage", name="reuse-inspected-100-entity-visual-evidence", runId=reused_run)
                save(EVIDENCE / "report.json", report)
            else:
                run_visual_stress(rcon, clients[0], clients[1], report)
        report["status"] = "passed"
    except Exception as error:
        report["status"] = "failed"
        report["failure"] = str(error)
        report["traceback"] = traceback.format_exc()
        trace("failure", message=str(error))
    finally:
        for client in reversed(clients):
            report["lifecycle"][client.name] = client.shutdown()
        if server is not None:
            stopped = {"normalStop": False}
            if server.poll() is None:
                try:
                    if rcon is None:
                        rcon = Rcon()
                    rcon.command("stop", fence=False)
                    server.wait(timeout=45)
                    stopped["normalStop"] = server.returncode == 0
                except Exception as error:
                    stopped["error"] = str(error)
                    terminate(server)
            stopped["exitCode"] = server.returncode
            report["lifecycle"]["server"] = stopped
        if rcon is not None:
            rcon.close()
        if server_log is not None:
            server_log.close()
        if report["status"] == "passed" and (not report["lifecycle"].get("server", {}).get("normalStop")
                or any(not report["lifecycle"].get(name, {}).get("normalQuit") for name in ("CarryA", "CarryB"))):
            report["status"] = "failed"
            report["failure"] = "A client or server did not exit normally"
        save(EVIDENCE / "report.json", report)
    print("CARRY_REAL_CLIENT_RESULT " + json.dumps({"status": report["status"], "checks": len(report["checks"]),
                                                  "failure": report.get("failure")}), flush=True)
    return 0 if report["status"] == "passed" else 1


if __name__ == "__main__":
    sys.exit(main())
