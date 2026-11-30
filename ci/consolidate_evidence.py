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
source = json.loads((OUT / "SOURCE.json").read_text())
evidence_run = str(source["sourceRunId"])
evidence_commit = source["sourceCommit"]
base = "https://github.com/WeepingAngeIs/zCarrryeverything"
historical_commits = {"46515225082": "3a67b17190b324220e69228cb886ce3ebd4a344f",
                      "46520685887": "c198105585733f0efb25409ff2a177a769e146c8",
                      "46532127374": "90f4a876863bb82d65fbf8a830b97dbb1c3c892b",
                      "46536118185": "188d6d329f7489ca19957445095e6af5af5423c7"}
captures = []
reports = []
binaries = []
errors = []

# Selection metadata describes intended inputs. Require separately recorded
# exact-ID downloads and their extracted contents before treating them as
# collected evidence; a downloader warning must never become a green batch.
downloaded = source.get("downloadedArtifacts", [])
def require_download(artifact, relative):
    receipts = [row for row in downloaded if row.get("id") == artifact["id"]]
    if len(receipts) != 1:
        errors.append(f"Expected one verified download receipt for artifact {artifact['id']}: {relative}")
    else:
        receipt = receipts[0]
        expected_hash = str(artifact.get("digest", "")).removeprefix("sha256:")
        if (receipt.get("name") != artifact["name"] or receipt.get("directory") != relative
                or not re.fullmatch(r"[0-9a-f]{64}", expected_hash)
                or receipt.get("sha256") != expected_hash
                or ("size_in_bytes" in artifact and receipt.get("bytes") != artifact["size_in_bytes"])):
            errors.append(f"Download receipt disagrees with selected artifact {artifact['id']}: {relative}")
    directory = OUT / relative
    if not directory.is_dir() or not any(item.is_file() for item in directory.rglob("*")):
        errors.append("Selected artifact directory is missing or empty: " + relative)

for artifact in source["selectedArtifacts"]:
    require_download(artifact, "current/" + artifact["name"])

failed_startup_id = source.get("preservedFailedStartupArtifact")
failed_startup_report = None
if failed_startup_id is not None:
    originals = [row for row in source.get("supersededArtifacts", []) if row.get("id") == failed_startup_id]
    if len(originals) != 1:
        errors.append("The preserved startup artifact is absent from source provenance: " + str(failed_startup_id))
    else:
        require_download(originals[0], "prior/startup-" + evidence_run)
    failed_startup_report = "prior/startup-" + evidence_run + "/client-evidence/report.json"

for path in sorted(OUT.rglob("*")):
    if not path.is_file():
        continue
    relative = str(path.relative_to(OUT))
    if any(part.startswith("carryeverything-evidence-batch-") for part in path.relative_to(OUT).parts):
        raise SystemExit("A previous consolidated batch must never be a component input: " + relative)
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
        source_run = match.group(1) if historical else evidence_run
        source_commit = historical_commits[source_run] if historical else evidence_commit
        if not historical:
            metadata_path = path.with_suffix(".metadata.json")
            if not metadata_path.is_file():
                raise SystemExit("Current capture is missing its original metadata: " + relative)
            metadata = json.loads(metadata_path.read_text())
            if (str(metadata.get("runId")) != source_run or metadata.get("commit") != source_commit
                    or metadata.get("sha256") != digest(path) or metadata.get("bytes") != path.stat().st_size):
                raise SystemExit("Current capture does not match its recorded source or original bytes: " + relative)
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

for job, artifact_kind in (("visual", "visual-evidence"), ("houseVisual", "house-visual-evidence")):
    if source["jobs"][job] != "success":
        continue
    expected = "current/carryeverything-" + artifact_kind + "-" + evidence_run + "/client-evidence/report.json"
    matching = [report for report in reports if report["file"] == expected]
    if len(matching) != 1:
        errors.append("A successful rendered job is missing its exact current report: " + expected)
    elif not matching[0]["rendered"] or matching[0]["status"] != "passed":
        errors.append("A successful rendered job requires a passing rendered report: " + expected)

if failed_startup_report is not None:
    matching = [report for report in reports if report["file"] == failed_startup_report]
    if len(matching) != 1:
        errors.append("The pinned failed startup report is missing: " + failed_startup_report)
    elif (matching[0]["status"] != "failed" or matching[0]["rendered"]
            or str(matching[0]["runId"]) != evidence_run or matching[0]["commit"] != evidence_commit):
        errors.append("The preserved startup report disagrees with its failed source attempt: " + failed_startup_report)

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
if source["jobs"]["verify"] == "success" and len(current_binaries) != 1:
    errors.append("Successful verification must supply exactly one production JAR.")
for report in reports:
    if not report["file"].startswith("current/"):
        continue
    if str(report["runId"]) != evidence_run or report["commit"] != evidence_commit:
        errors.append("A current report has the wrong tested source: " + report["file"])
    if not report["rendered"]:
        continue
    job = "houseVisual" if "house-visual-evidence-" in report["file"] else "visual"
    if source["jobs"][job] == "success" and report["status"] != "passed":
        errors.append("A successful visual job selected a non-passing report: " + report["file"])
    binary = report["binary"]
    if not isinstance(binary, dict) or not binary.get("sha256"):
        errors.append("The rendered report did not record its exact production JAR: " + report["file"])
    elif current_binaries and not any(b["sha256"] == binary["sha256"] for b in current_binaries):
        errors.append("The rendered job's production JAR differs from the main verified JAR.")

index = {"commit": commit, "runId": run, "runUrl": base + "/actions/runs/" + run,
         "evidenceSource": source,
         "jobs": source["jobs"],
         "captures": captures, "reports": reports, "binaries": binaries, "evidenceErrors": errors,
         "boundaries": ["Original PNG bytes are preserved, not illustrated, cropped, or annotated.",
                        "The packaging run is separate from the tested source run in evidenceSource/SOURCE.json. Reused captures keep their original run, commit and exact JAR identity.",
                        "Only selected original component artifacts are inputs; no previous consolidated batch is recursively imported. Superseded native startup evidence is retained separately.",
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
checkpoint = ROOT / "docs" / ("verification-" + evidence_run + ".md")
if checkpoint.is_file():
    shutil.copy2(checkpoint, OUT / "VERIFICATION.md")
lines = ["# Carry Everything evidence batch", "", f"Packaging commit: `{commit}`", "",
         f"[Evidence packaging run {run}]({index['runUrl']})", "",
         f"Tested production commit: `{evidence_commit}`", "",
         f"[Original build and gameplay run {evidence_run}]({base}/actions/runs/{evidence_run})", "",
         "## How to read this batch", ""] + ["- " + s for s in index["boundaries"]]
if source["packagingOnly"]:
    lines += ["", "This run only collected and checked completed evidence. It did not compile the mod, launch Minecraft or repeat gameplay tests.",
              "The original build/gameplay run's conclusion may still be failure because its previous packaging job failed; SOURCE.json records the successful build and gameplay jobs separately."]
lines += ["", "Each original PNG is listed with its SHA-256, source commit and run in `EVIDENCE-INDEX.json`.",
          "The corresponding visual `report.json` identifies the scenario and any later failure. A capture is not a whole-suite pass.",
          "Historical artifacts are reused without rerunning their jobs. Current reports retain their independent pass/fail outcomes.",
          "The [profiling and visual-review addendum](PROFILING-AND-VISUAL-REVIEW.md) clarifies historical timing labels and the screenshot-discovered stale house view.",
          "See [the verified checkpoint](VERIFICATION.md) for the complete current-build scope and remaining gaps.",
          "", "## Original build and gameplay job outcomes", ""]
lines += [f"- {name}: {result}" for name, result in index["jobs"].items()]
lines += ["", "## Original captures", "", "| File | Source run | SHA-256 |", "| --- | --- | --- |"]
lines += [f"| [{c['file']}]({c['file']}) | [{c['runId']}]({c['runUrl']}) | `{c['sha256']}` |" for c in captures]
if errors:
    lines += ["", "## Evidence errors", ""] + ["- " + e for e in errors]
(OUT / "README.md").write_text("\n".join(lines) + "\n")
print(json.dumps({"captures": len(captures), "reports": len(reports), "binaries": len(binaries), "errors": errors}))
if errors:
    raise SystemExit(1)
