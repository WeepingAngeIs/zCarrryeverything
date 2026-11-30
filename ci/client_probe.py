#!/usr/bin/env python3
"""Two actual NeoForge clients, software rendered on a standard Actions runner.

Only an isolated offline localhost fixture world is accepted. ModDevGradle creates
the native launch scripts once; clients then launch concurrently without competing
Gradle builds. Gameplay comes from the test clients' normal Minecraft input/game
mode paths. RCON prepares the fixture and observes independent server state.
"""
from __future__ import annotations

import hashlib
import json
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


ROOT = Path(__file__).resolve().parents[1]
BUILD = ROOT / "build"
RUN = BUILD / "client-probe-server"
EVIDENCE = BUILD / "client-evidence"
PASSWORD = "carry-ci-local-only"
PROFILE = os.environ.get("CARRY_CLIENT_PROFILE", "standalone")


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
        self.process = subprocess.Popen(
            ["bash", str(BUILD / "moddev" / ("runClientProbe" + suffix.upper() + ".sh"))],
            cwd=ROOT, env=environment, stdout=self.log, stderr=subprocess.STDOUT, start_new_session=True,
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
        self.command("screenshot", file=filename)
        source = self.directory / "screenshots" / filename
        eventually(lambda: source.exists() and source.stat().st_size > 1000, "Screenshot was not written")
        destination = EVIDENCE / "screenshots" / filename
        destination.parent.mkdir(exist_ok=True)
        shutil.copy2(source, destination)
        return {"file": str(destination.relative_to(EVIDENCE)), "bytes": destination.stat().st_size,
                "sha256": hashlib.sha256(destination.read_bytes()).hexdigest()}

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
        "gamemode=survival", "difficulty=normal", "max-players=2", "view-distance=2",
        "simulation-distance=2", "level-name=carry-real-client-world", "level-type=minecraft:flat",
        "generate-structures=false", "allow-flight=false", "max-tick-time=60000",
        "motd=Isolated Carry Everything rendered client CI", "",
    ]), encoding="utf-8")
    for suffix in ("a", "b"):
        directory = BUILD / ("client-probe-" + suffix)
        directory.mkdir(parents=True, exist_ok=True)
        (directory / "options.txt").write_text("\n".join([
            "graphicsMode:0", "renderDistance:2", "simulationDistance:2", "maxFps:30",
            "enableVsync:false", "pauseOnLostFocus:false", "soundCategory_master:0.0",
            "onboardAccessibility:false", "tutorialStep:none", "guiScale:1", "mipmapLevels:0",
            "bobView:false", "entityShadows:false", "",
        ]), encoding="utf-8")


def check(report: dict, name: str, **observed: Any) -> None:
    row = {"name": name, "passed": True, **observed}
    report["checks"].append(row)
    trace("check", **row)
    save(EVIDENCE / "report.json", report)


def snapshot_when(rcon: Rcon, predicate: Callable[[dict], bool], description: str, seconds: int = 30) -> dict:
    def observe() -> dict | None:
        snapshot = rcon.fixture()
        return snapshot if predicate(snapshot) else None
    return eventually(observe, description, seconds)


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
    report["screenshots"].append(a.screenshot("head-carry"))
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
    report["screenshots"].append(b.screenshot("seated-inventory"))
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
    report["screenshots"].append(a.screenshot("after-dismount"))
    report["finalServer"] = rcon.fixture()
    for client in (a, b):
        report["clients"][client.name]["finalState"] = client.state()


def main() -> int:
    if os.environ.get("GITHUB_ACTIONS") != "true":
        raise SystemExit("This harness only runs on GitHub Actions; no local build or launch.")
    if not os.environ.get("DISPLAY"):
        raise SystemExit("Run this Actions harness under xvfb-run; actual rendering is required.")
    if PROFILE not in {"standalone", "ftbTest", "carryonTest"}:
        raise SystemExit("Unknown optional client profile " + PROFILE)
    workspace = Path(os.environ.get("GITHUB_WORKSPACE", "")).resolve()
    require(workspace == ROOT, "Client harness must run at its checked-out Actions workspace")
    for directory in (EVIDENCE, RUN, BUILD / "client-probe-a", BUILD / "client-probe-b"):
        if directory.exists():
            shutil.rmtree(directory)
    EVIDENCE.mkdir(parents=True)
    report = {"status": "running", "profile": PROFILE, "commit": os.environ.get("GITHUB_SHA"),
              "runId": os.environ.get("GITHUB_RUN_ID"), "runner": os.environ.get("RUNNER_OS"),
              "requestedNeoForgeClients": 2, "realNeoForgeClients": 0, "rendered": False, "allowFlight": False,
              "entryPoints": ["native QuickPlay multiplayer", "KeyMapping", "MultiPlayerGameMode", "ordinary client commands"],
              "notCovered": ["Fae/Origins mod integration", "100 connected players", "house carrying", "human visual judgment", "FTB claim controls"],
              "checks": [], "clients": {}, "screenshots": [], "lifecycle": {}}
    save(EVIDENCE / "report.json", report)
    prepared_world()
    environment = os.environ.copy()
    environment.update(LIBGL_ALWAYS_SOFTWARE="true", GALLIUM_DRIVER="llvmpipe", ALSOFT_DRIVERS="null")
    profile_arguments = [] if PROFILE == "standalone" else ["-P" + PROFILE]
    clients: list[Client] = []
    server = None
    server_log = None
    rcon = None
    try:
        trace("stage", name="prepare-native-launch-scripts")
        with (EVIDENCE / "prepare.log").open("w", encoding="utf-8") as output:
            subprocess.run([str(ROOT / "gradlew"), "--no-daemon", *profile_arguments,
                            "createClientProbeServerLaunchScript", "createClientProbeALaunchScript", "createClientProbeBLaunchScript"],
                           cwd=ROOT, env=environment, stdout=output, stderr=subprocess.STDOUT, timeout=720, check=True)
        server_log = (EVIDENCE / "dedicated-server.log").open("w", encoding="utf-8")
        server = subprocess.Popen(["bash", str(BUILD / "moddev" / "runClientProbeServer.sh")],
                                  cwd=ROOT, env=environment, stdout=server_log, stderr=subprocess.STDOUT, start_new_session=True)
        wait_port(server)
        rcon = Rcon()
        clients.append(Client("CarryA", "a", environment))
        clients.append(Client("CarryB", "b", environment))
        run_suite(rcon, clients[0], clients[1], report)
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
