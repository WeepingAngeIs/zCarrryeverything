#!/usr/bin/env python3
"""Launch the isolated test server and protocol probes on a hosted Actions runner.

This script is a CI entry point. It is intentionally not invoked during local authoring.
It creates its own world under build/network-server and never points at a user world.
"""
from __future__ import annotations

import os
import json
from pathlib import Path
import socket
import struct
import subprocess
import sys
import time
import runtime_proof


ROOT = Path(__file__).resolve().parents[1]
RUN = ROOT / "build" / "network-server"
EVIDENCE = ROOT / "build" / "network-evidence"


def wait_port(port: int, process: subprocess.Popen, seconds: int = 300) -> None:
    deadline = time.monotonic() + seconds
    while time.monotonic() < deadline:
        if process.poll() is not None:
            raise RuntimeError(f"Dedicated server exited before listening: {process.returncode}")
        try:
            with socket.create_connection(("127.0.0.1", port), timeout=0.5):
                return
        except OSError:
            time.sleep(0.25)
    raise TimeoutError(f"Dedicated server did not open port {port} within {seconds} seconds")


def normal_rcon_stop() -> None:
    """Authenticate, then send one normal stop command after the auth response."""
    with socket.create_connection(("127.0.0.1", 25575), timeout=5) as connection:
        connection.settimeout(5)

        def send(request: int, kind: int, text: str) -> None:
            payload = text.encode("utf-8")
            connection.sendall(struct.pack("<iii", len(payload) + 10, request, kind) + payload + b"\0\0")

        def receive_exact(length: int) -> bytes:
            chunks = bytearray()
            while len(chunks) < length:
                chunk = connection.recv(length - len(chunks))
                if not chunk:
                    raise ConnectionError("RCON closed before normal stop acknowledgement")
                chunks.extend(chunk)
            return bytes(chunks)

        def receive() -> tuple[int, int, bytes]:
            length, = struct.unpack("<i", receive_exact(4))
            if not 10 <= length <= 16_777_216:
                raise RuntimeError(f"Invalid RCON frame length {length}")
            data = receive_exact(length)
            request, kind = struct.unpack("<ii", data[:8])
            return request, kind, data[8:-2]

        send(1, 3, "carry-ci-local-only")
        while True:
            request, kind, _ = receive()
            if kind == 2:
                if request != 1:
                    raise RuntimeError("Normal-stop RCON authentication rejected")
                break
        send(2, 2, "stop")
        request, _, _ = receive()
        if request != 2:
            raise RuntimeError("Normal server stop did not return its command response")


def stop_server(process: subprocess.Popen) -> dict:
    record = {"requestedAt": time.time(), "normalCommand": False}
    if process.poll() is None:
        try:
            normal_rcon_stop()
            record["normalCommand"] = True
            process.wait(timeout=45)
        except (OSError, RuntimeError, subprocess.TimeoutExpired) as error:
            record["shutdownError"] = str(error)
            process.terminate()
            try:
                process.wait(timeout=10)
            except subprocess.TimeoutExpired:
                process.kill()
                process.wait(timeout=10)
    record.update(exitCode=process.returncode, exitedAt=time.time())
    record["graceful"] = record["normalCommand"] and process.returncode == 0
    return record


def main() -> int:
    if os.environ.get("GITHUB_ACTIONS") != "true":
        raise SystemExit("This harness only runs on GitHub Actions; no local build or game launch.")
    RUN.mkdir(parents=True, exist_ok=True)
    EVIDENCE.mkdir(parents=True, exist_ok=True)
    (RUN / "eula.txt").write_text("eula=true\n", encoding="utf-8")
    (RUN / "server.properties").write_text("\n".join([
        "server-ip=127.0.0.1", "server-port=25565", "online-mode=false",
        "enforce-secure-profile=false", "enable-rcon=true", "rcon.port=25575",
        "rcon.password=carry-ci-local-only", "broadcast-rcon-to-ops=false",
        "spawn-protection=0", "gamemode=survival", "difficulty=normal",
        "max-players=8", "view-distance=3", "simulation-distance=3",
        "level-name=carry-ci-world", "level-type=minecraft:flat",
        "generate-structures=false", "allow-flight=true", "max-tick-time=60000",
        "motd=Isolated Carry Everything CI", "",
    ]), encoding="utf-8")
    env = os.environ.copy()
    env.update(CARRY_TEST_HOST="127.0.0.1", CARRY_TEST_PORT="25565",
               CARRY_TEST_RCON_PORT="25575", CARRY_TEST_RCON_PASSWORD="carry-ci-local-only",
               CARRY_TEST_EVIDENCE=str(EVIDENCE))
    checkpoint = EVIDENCE / "restart-checkpoint.json"
    checkpoint.unlink(missing_ok=True)
    lifecycle = []
    runtime_proofs = []
    profile = (["-PftbTest"] if os.environ.get("CARRY_TEST_FTB") == "true" else
               ["-PopacTest"] if os.environ.get("CARRY_TEST_OPAC") == "true" else [])
    profile_name = profile[0][2:] if profile else "standalone"
    with (EVIDENCE / "prepare-packaged-launch.log").open("w", encoding="utf-8") as output:
        subprocess.run([str(ROOT / "gradlew"), "--no-daemon", *profile, "jar", "createNetworkServerLaunchScript"],
                       cwd=ROOT, env=env, stdout=output, stderr=subprocess.STDOUT, timeout=720, check=True)
    packaged = runtime_proof.packaged_jar()
    env["CARRY_EXPECTED_JAR_SHA256"] = packaged["sha256"]
    launch_files = runtime_proof.preserve_launch_files(EVIDENCE / "launch", ["NetworkServer"])
    (EVIDENCE / "packaged-jar.json").write_text(json.dumps(packaged, indent=2), encoding="utf-8")
    phases = ["suite"] if profile else ["suite", "restart-resume"]
    overall_exit_code = 0
    for phase in phases:
        if phase == "restart-resume" and not checkpoint.exists():
            raise RuntimeError("Standalone suite did not leave a valid restart checkpoint")
        env["CARRY_TEST_PHASE"] = phase
        live_proof = RUN / "runtime-proof.json"
        live_proof.unlink(missing_ok=True)
        log_name = "dedicated-server.log" if phase == "suite" else "dedicated-server-restart.log"
        with (EVIDENCE / log_name).open("w", encoding="utf-8") as output:
            process = subprocess.Popen(
                ["bash", str(ROOT / "build/moddev/runNetworkServer.sh")],
                cwd=ROOT, env=env, stdin=subprocess.PIPE, stdout=output, stderr=subprocess.STDOUT,
                text=True,
            )
            record = {"phase": phase, "processPid": process.pid, "startedAt": time.time(), "log": log_name}
            lifecycle.append(record)
            try:
                wait_port(25575, process)
                proof = json.loads(live_proof.read_text(encoding="utf-8"))
                runtime_proof.validate(proof, packaged, profile_name, "protocol server " + phase)
                if proof["side"] != "DEDICATED_SERVER":
                    raise RuntimeError("Protocol fixture did not start a dedicated server")
                if runtime_proofs and proof["process"] == runtime_proofs[-1]["server"]["process"]:
                    raise RuntimeError("Server restart reused an earlier process's runtime proof")
                runtime_proofs.append({"phase": phase, "server": proof})
                probe = subprocess.run(["node", "network_probe.js"], cwd=ROOT / "ci", env=env,
                                       timeout=720 if phase == "suite" else 120, check=False)
                record["probeExitCode"] = probe.returncode
            finally:
                record["shutdown"] = stop_server(process)
                if live_proof.exists():
                    (EVIDENCE / ("runtime-proof-" + phase + ".json")).write_bytes(live_proof.read_bytes())
                report_path = EVIDENCE / "report.json"
                observed_report = json.loads(report_path.read_text()) if report_path.exists() else {}
                observed_report.update(packagedJar=packaged, runtimeProofs=runtime_proofs,
                                       launchMode="packaged-jar", launchFiles=launch_files,
                                       targetBaseline=runtime_proof.baseline())
                report_path.write_text(json.dumps(observed_report, indent=2), encoding="utf-8")
                (EVIDENCE / "server-lifecycle.json").write_text(json.dumps(lifecycle, indent=2), encoding="utf-8")
            if not record["shutdown"]["graceful"]:
                raise RuntimeError("The server did not exit normally; restart persistence evidence is invalid")
            if probe.returncode != 0:
                overall_exit_code = probe.returncode
                prior_report = json.loads((EVIDENCE / "report.json").read_text())
                can_resume = (phase == "suite" and not profile and checkpoint.exists()
                              and not prior_report.get("fatalError"))
                if not can_resume:
                    return overall_exit_code
                # Keep every earlier assertion failure in report.json. Resume
                # only this independent custody proof across the real restart.
    return overall_exit_code


if __name__ == "__main__":
    try:
        sys.exit(main())
    except Exception as failure:
        report_path = EVIDENCE / "report.json"
        report = json.loads(report_path.read_text()) if report_path.exists() else {}
        report.update(status="failed", launcherFailure=str(failure))
        report_path.write_text(json.dumps(report, indent=2), encoding="utf-8")
        raise
