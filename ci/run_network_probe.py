#!/usr/bin/env python3
"""Launch the isolated test server and protocol probes on a hosted Actions runner.

This script is a CI entry point. It is intentionally not invoked during local authoring.
It creates its own world under build/network-server and never points at a user world.
"""
from __future__ import annotations

import os
from pathlib import Path
import socket
import subprocess
import sys
import time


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
    with (EVIDENCE / "dedicated-server.log").open("w", encoding="utf-8") as output:
        profile = ["-PftbTest"] if os.environ.get("CARRY_TEST_FTB") == "true" else []
        process = subprocess.Popen(
            [str(ROOT / "gradlew"), "--no-daemon", *profile, "runNetworkServer"],
            cwd=ROOT, env=env, stdin=subprocess.PIPE, stdout=output, stderr=subprocess.STDOUT,
            text=True,
        )
        try:
            wait_port(25575, process)
            probe = subprocess.run(["node", "network_probe.js"], cwd=ROOT / "ci", env=env,
                                   timeout=720, check=False)
            return probe.returncode
        finally:
            if process.poll() is None:
                try:
                    process.stdin.write("stop\n")
                    process.stdin.flush()
                    process.wait(timeout=30)
                except (BrokenPipeError, subprocess.TimeoutExpired):
                    process.terminate()
                    try:
                        process.wait(timeout=10)
                    except subprocess.TimeoutExpired:
                        process.kill()
                        process.wait(timeout=10)


if __name__ == "__main__":
    sys.exit(main())
