"""Inspect preserved hosted evidence only; never launch a game or alter a fixture."""
from pathlib import Path
import collections
import hashlib
import json
import os

if os.environ.get("GITHUB_ACTIONS") != "true":
    raise SystemExit("Hosted evidence inspection only")
out = Path("build/evidence-batch")
source = json.loads((out / "SOURCE.json").read_text())
origins = [r for r in source["preservedFailures"] if r["id"] == 15706727733]
if len(origins) != 1 or origins[0]["source"]["commit"] != "96e158307b2a47b9783c16911011b8727d307245":
    raise SystemExit("Missing exact original failed attempt")
root = out / origins[0]["directory"]
report_path = root / "client-evidence/report.json"
report = json.loads(report_path.read_text())
if report["status"] != "failed" or str(report["runId"]) != "47082635461":
    raise SystemExit("Wrong failure report")
snapshot = report["capReleaseFailure"]["server"]
bodies = snapshot["stressEntityStates"]
audit = {
    "inspectionOnly": True,
    "nativeAttemptPassed": False,
    "originalRun": "47082635461",
    "originalCommit": report["commit"],
    "originalArtifact": origins[0]["id"],
    "reportSHA256": hashlib.sha256(report_path.read_bytes()).hexdigest(),
    "failure": report["failure"],
    "jar": {k: report["packagedJar"][k] for k in ("file", "bytes", "sha256")},
    "server": {k: snapshot[k] for k in ("tick", "edgeCount", "liveSeatEntities", "actualSeatedRiders",
                "seatPassengerOccurrences", "duplicateSeatPassengerOccurrences", "liveStressEntities", "carryLimits")},
    "connectedPlayers": list(snapshot["actors"]),
    "independentPigCount": len(bodies),
    "independentUniquePigs": len({p["uuid"] for p in bodies}),
    "allPigsAlive": all(p["alive"] and not p["removed"] for p in bodies),
    "pigHealthCounts": dict(collections.Counter(p["health"] for p in bodies)),
    "allPigsReleasedAndSafe": all(p["safeGround"] and p["onGround"] and not p["passenger"]
                                and not p["carried"] and p.get("vehicle") is None
                                and p["pose"] == "STANDING" for p in bodies),
    "clientsAtFailure": {n: {k: s.get(k) for k in ("connected", "screen", "fatal", "systemMessageSequence")}
                         for n, s in report["capReleaseFailure"]["clients"].items()},
    "checks": [c["name"] for c in report["checks"]],
    "logExtracts": {},
    "snapshotsAroundInterruption": [],
    "originalCaptures": [{"file": s["file"], "bytes": s["bytes"], "sha256": s["sha256"]}
                         for s in report["screenshots"]],
}
for filename in ("client-probe-server/logs/latest.log", "client-probe-a/logs/latest.log"):
    text = (root / filename).read_text(errors="replace")
    audit["logExtracts"][filename] = [line for line in text.splitlines() if len(line) < 1400
        and any(term in line.lower() for term in ("disconnect", "lost connection", "spam", "de-op"))][-24:]
for line in (root / "client-evidence/events.jsonl").read_text().splitlines():
    row = json.loads(line)
    if row.get("kind") == "admin" and row.get("command") == "carrytest snapshot":
        state = json.loads(row["response"].split("CARRYTEST_JSON ", 1)[1])
        if state.get("edgeCount") == 100 or state.get("tick", 0) >= 1290:
            audit["snapshotsAroundInterruption"].append(
                {"tick": state["tick"], "edges": state["edgeCount"],
                 "players": list(state["actors"]), "livePigs": state["liveStressEntities"]})
(out / "CAP-ATTEMPT-AUDIT.json").write_text(json.dumps(audit, indent=2) + "\n")
print("CARRY_CAP_ATTEMPT_AUDIT " + json.dumps(audit, sort_keys=True))
