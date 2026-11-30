#!/usr/bin/env python3
"""Package already observed evidence. Never launch or re-run a game or test."""
import hashlib
import json
import os
import re
import shutil
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / "build" / "evidence-batch"
if os.environ.get("GITHUB_ACTIONS") != "true":
    raise SystemExit("Evidence packaging runs on the existing hosted workflow only.")

def digest(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()

run = os.environ["GITHUB_RUN_ID"]
commit = os.environ["GITHUB_SHA"]
base = "https://github.com/WeepingAngeIs/zCarrryeverything"
historical_commits = {"46515225082": "3a67b17190b324220e69228cb886ce3ebd4a344f",
                      "46520685887": "c198105585733f0efb25409ff2a177a769e146c8",
                      "46532127374": "90f4a876863bb82d65fbf8a830b97dbb1c3c892b"}
captures = []
reports = []
binaries = []
for path in sorted(OUT.rglob("*")):
    if not path.is_file():
        continue
    relative = str(path.relative_to(OUT))
    # No world, player save files, downloaded game assets, or authentication
    # stores are evidence inputs. Fail if an upstream artifact adds them.
    if any(p in {"playerdata", "advancements", "stats", "assets", "libraries"} for p in path.relative_to(OUT).parts) \
            or path.name in {"usercache.json", "server.properties", "launcher_accounts.json", "ops.json"}:
        raise SystemExit("Unexpected private/runtime data in evidence: " + relative)
    if path.suffix.lower() == ".png":
        historical = relative.startswith("prior/")
        match = re.match(r"prior/[^/]*-(\d+)/", relative)
        if historical and (not match or match.group(1) not in historical_commits):
            raise SystemExit("Unknown historical capture provenance: " + relative)
        source_run = match.group(1) if historical else run
        source_commit = historical_commits[source_run] if historical else commit
        captures.append({"file": relative, "bytes": path.stat().st_size, "sha256": digest(path),
                         "runId": source_run, "commit": source_commit,
                         "runUrl": base + "/actions/runs/" + source_run,
                         "scope": "Original in-game capture; see the corresponding visual report for its scenario and result."})
    if path.name == "report.json":
        data = json.loads(path.read_text())
        reports.append({"file": relative, "status": data.get("status"),
                        "commit": data.get("commit"), "runId": data.get("runId", data.get("workflowRun", data.get("run_id"))),
                        "rendered": bool(data.get("rendered", False)),
                        "realNeoForgeClients": data.get("realNeoForgeClients", 0),
                        "screenshots": data.get("screenshots", []),
                        "binary": data.get("binary", data.get("packagedJar"))})
    if path.suffix == ".jar" and not path.name.endswith("-sources.jar"):
        binaries.append({"file": relative, "bytes": path.stat().st_size, "sha256": digest(path)})

errors = []
for capture in captures:
    capture["scenario"] = Path(capture["file"]).stem
    for report in reports:
        if str(report["runId"]) != capture["runId"]:
            continue
        for shot in report["screenshots"]:
            if shot.get("sha256") == capture["sha256"]:
                capture["scenario"] = shot.get("scenario", shot.get("label", capture["scenario"]))
                capture["visualReport"] = report["file"]
                capture["visualJobStatus"] = report["status"]
current_binaries = [b for b in binaries if b["file"].startswith("current/")]
for report in reports:
    if not report["file"].startswith("current/") or not report["rendered"]:
        continue
    binary = report["binary"]
    if not isinstance(binary, dict) or not binary.get("sha256"):
        errors.append("The rendered report did not record its exact production JAR: " + report["file"])
    elif current_binaries and not any(b["sha256"] == binary["sha256"] for b in current_binaries):
        errors.append("The rendered job's production JAR differs from the main verified JAR.")

index = {"commit": commit, "runId": run, "runUrl": base + "/actions/runs/" + run,
         "jobs": {"verify": os.environ.get("VERIFY_RESULT"), "visual": os.environ.get("VISUAL_RESULT"),
                  "houseVisual": os.environ.get("HOUSE_VISUAL_RESULT"),
                  "compatibility": os.environ.get("COMPATIBILITY_RESULT")},
         "captures": captures, "reports": reports, "binaries": binaries, "evidenceErrors": errors,
         "boundaries": ["Original PNG bytes are preserved, not illustrated, cropped, or annotated.",
                        "Headless GameTests and protocol-client tests have no screenshot.",
                        "The original 100-entity stress result is a head-seat column from run 46515225082 and has no screenshot.",
                        "A later rendered 100-entity scene is separate visual evidence with its own count, geometry, commit and run.",
                        "The completed branching 100-pig captures from run 46520685887 are reused unchanged. They show that original alpha.1 build; new house work is separately identified.",
                        "Run 46532127374 passed its then-current automated checks, but original-image review exposed a stale loaded house view. Its original captures and warnings are retained; later runs add independent native entity-count checks.",
                        "Historical wholeServer timing labels refer to a vanilla ring that excludes NeoForge server Post handlers. Read PROFILING-AND-VISUAL-REVIEW.md; newer serverPhaseMetrics explicitly measure from highest-priority Pre through lowest-priority Post.",
                        "100 carried entities does not mean 100 connected players.",
                        "Only isolated fixture worlds and test identities are used; world/player save data and game assets are excluded."]}
(OUT / "EVIDENCE-INDEX.json").write_text(json.dumps(index, indent=2) + "\n")
shutil.copy2(ROOT / "docs" / "profiling-scope.md", OUT / "PROFILING-AND-VISUAL-REVIEW.md")
lines = ["# Carry Everything evidence batch", "", f"Commit: `{commit}`", "", f"[Actions run {run}]({index['runUrl']})", "",
         "## How to read this batch", ""] + ["- " + s for s in index["boundaries"]]
lines += ["", "Each original PNG is listed with its SHA-256, source commit and run in `EVIDENCE-INDEX.json`.",
          "The corresponding visual `report.json` identifies the scenario and any later failure. A capture is not a whole-suite pass.",
          "Historical artifacts are reused without rerunning their jobs. Current reports retain their independent pass/fail outcomes.",
          "The [profiling and visual-review addendum](PROFILING-AND-VISUAL-REVIEW.md) clarifies historical timing labels and the screenshot-discovered stale house view.",
          "", "## Job outcomes", ""]
lines += [f"- {name}: {result}" for name, result in index["jobs"].items()]
lines += ["", "## Original captures", "", "| File | Source run | SHA-256 |", "| --- | --- | --- |"]
lines += [f"| [{c['file']}]({c['file']}) | [{c['runId']}]({c['runUrl']}) | `{c['sha256']}` |" for c in captures]
if errors:
    lines += ["", "## Evidence errors", ""] + ["- " + e for e in errors]
(OUT / "README.md").write_text("\n".join(lines) + "\n")
print(json.dumps({"captures": len(captures), "reports": len(reports), "binaries": len(binaries), "errors": errors}))
if errors:
    raise SystemExit(1)
