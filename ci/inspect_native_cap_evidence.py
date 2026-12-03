"""Read only this hosted native report and original PNGs for remote inspection."""
import base64
from collections import Counter
import hashlib
import json
import os
from pathlib import Path

if os.environ.get("GITHUB_ACTIONS") != "true":
    raise SystemExit("Hosted evidence inspection only")
root = Path("build/client-evidence").resolve()
path = root / "report.json"
if not path.is_file():
    print("CARRY_CAP_INSPECTION " + json.dumps({"reportPresent": False, "passed": False}))
    raise SystemExit(0)
data = path.read_bytes()
report = json.loads(data)
if report.get("suite") != "cap-release-only":
    raise SystemExit("Refusing to inspect a different suite")
state = report.get("finalServer") or report.get("capReleaseFailure", {}).get("server", {})
pigs = state.get("stressEntityStates", [])
summary = {
    "runId": report["runId"], "commit": report["commit"], "status": report["status"],
    "failure": report.get("failure"), "reportBytes": len(data),
    "reportSHA256": hashlib.sha256(data).hexdigest(),
    "packagedJar": report["packagedJar"], "targetBaseline": report.get("targetBaseline"),
    "scope": {k: report.get(k) for k in ("nativeCapReleaseOnly", "actualFaeTested", "controlledSizeOnly", "is100PlayerTest", "rendered", "realNeoForgeClients")},
    "cooldown": report.get("fixtureCommandCooldown"),
    "checks": [{k: c[k] for k in ("name", "passed", "attemptedCarriedCount", "configuredCapacity",
                "extraSpawnedEntities", "receivedFeedback", "quietTicks", "screenshot") if k in c} for c in report["checks"]],
    "server": {k: state.get(k) for k in ("tick", "edgeCount", "liveSeatEntities", "actualSeatedRiders",
               "seatPassengerOccurrences", "duplicateSeatPassengerOccurrences", "liveStressEntities", "carryLimits")},
    "uniquePigCount": len({p["uuid"] for p in pigs}), "loadedPigCount": len(pigs),
    "allPigsAlive": bool(pigs) and all(p["alive"] and not p["removed"] for p in pigs),
    "pigHealthCounts": dict(Counter(p["health"] for p in pigs)),
    "allPigsSafelyReleased": bool(pigs) and all(p["safeGround"] and p["onGround"] and p["pose"] == "STANDING"
             and not p["passenger"] and not p["carried"] and p.get("vehicle") is None for p in pigs),
    "releasedPigLocations": dict(Counter(str((p["x"], p["y"], p["z"])) for p in pigs)),
    "connectedPlayers": list(state.get("actors", {})),
    "clients": {n: {"connected": s.get("connected"), "trackedPigs": len(s.get("trackedLivingPigUuids", [])),
                   "trackedSeats": s.get("trackedCarrySeatUuids"), "playerUUIDs": [p["uuid"] for p in s.get("players", [])]}
                for n, s in report.get("clients", {}).items()},
    "lifecycle": report.get("lifecycle"), "runtimeProofs": report.get("runtimeProofs", []),
    "originalCaptures": [],
}
for shot in report.get("screenshots", []):
    original = (root / shot["file"]).resolve()
    if original.parent != root / "screenshots" or original.suffix != ".png":
        raise SystemExit("Refusing a path outside the original screenshot directory")
    png = original.read_bytes()
    if len(png) != shot["bytes"] or hashlib.sha256(png).hexdigest() != shot["sha256"] or not png.startswith(b"\x89PNG\r\n\x1a\n") or len(png) > 2_000_000:
        raise SystemExit("Original PNG does not match its recorded identity")
    row = {k: shot[k] for k in ("file", "bytes", "sha256", "scenario", "runId", "commit")}
    summary["originalCaptures"].append(row)
    print("CARRY_CAP_ORIGINAL_PNG " + json.dumps({**row, "base64": base64.b64encode(png).decode("ascii")}))
(root / "native-cap-inspection.json").write_text(json.dumps(summary, indent=2) + "\n")
print("CARRY_CAP_INSPECTION " + json.dumps(summary, sort_keys=True))
