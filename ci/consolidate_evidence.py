#!/usr/bin/env python3
"""Package already observed evidence. Never launch or re-run a game or test."""
import hashlib
import json
import os
import re
import shutil
from pathlib import Path
from runtime_proof import ORIGINAL_JAR, ORIGINAL_SOURCE, validate as validate_runtime_proof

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
target_baseline = source.get("targetBaseline")
runtime_required = source.get("runtimeProofRequired") is True
size_gap = source.get("sizeGap")
branch_gap = source.get("branchGap")
handoff_gap = source.get("handoffGap")
hundred_gap = source.get("hundredGap")
root_disconnect_gap = source.get("rootDisconnectGap")
spawner_gap = source.get("spawnerGap")
self_dismount_gap = source.get("selfDismountGap")
cap_release_gap = source.get("capReleaseGap")
SIZE_KIND = "size-visual-evidence"
BRANCH_KIND = "branch-visual-evidence"
HANDOFF_KIND = "handoff-visual-evidence"
HUNDRED_KIND = "hundred-visual-evidence"
ROOT_DISCONNECT_KIND = "root-disconnect-visual-evidence"
SPAWNER_KIND = "spawner-visual-evidence"
SELF_DISMOUNT_KIND = "self-dismount-visual-evidence"
CAP_RELEASE_KIND = "cap-release-visual-evidence"
NARROW_KINDS = {CAP_RELEASE_KIND, SELF_DISMOUNT_KIND, SIZE_KIND, BRANCH_KIND, HANDOFF_KIND, HUNDRED_KIND, ROOT_DISCONNECT_KIND, SPAWNER_KIND}
SIZE_FLAGS = {"actualFaeTested": False, "controlledSizeOnly": True,
              "faeProfileStatus": "missing-effective-profile-and-unconfirmed-provider-hosting"}
BRANCH_FLAGS = {**SIZE_FLAGS, "controlledSizeOnly": False, "normalSizeBranchOnly": True}
HANDOFF_FLAGS = {**SIZE_FLAGS, "controlledSizeOnly": False, "normalSizeHandoffOnly": True}
HUNDRED_FLAGS = {**SIZE_FLAGS, "controlledSizeOnly": False, "rendered100Only": True, "is100PlayerTest": False}
ROOT_DISCONNECT_FLAGS = {**SIZE_FLAGS, "controlledSizeOnly": False, "normalSizeRootDisconnectOnly": True}
SPAWNER_FLAGS = {**SIZE_FLAGS, "controlledSizeOnly": False, "nonOpSpawnerOnly": True}
SELF_DISMOUNT_FLAGS = {**SIZE_FLAGS, "controlledSizeOnly": False, "normalSizeSelfDismountOnly": True}
CAP_RELEASE_FLAGS = {**SIZE_FLAGS, "controlledSizeOnly": False, "nativeCapReleaseOnly": True, "is100PlayerTest": False}
NARROW_FLAGS = {CAP_RELEASE_KIND: CAP_RELEASE_FLAGS, SELF_DISMOUNT_KIND: SELF_DISMOUNT_FLAGS, SIZE_KIND: SIZE_FLAGS, BRANCH_KIND: BRANCH_FLAGS, HANDOFF_KIND: HANDOFF_FLAGS,
                HUNDRED_KIND: HUNDRED_FLAGS, ROOT_DISCONNECT_KIND: ROOT_DISCONNECT_FLAGS, SPAWNER_KIND: SPAWNER_FLAGS}


def size_scope_matches(value):
    return (value.get("actualFaeTested") is False and value.get("controlledSizeOnly") is True
            and value.get("faeProfileStatus") == SIZE_FLAGS["faeProfileStatus"])


def branch_scope_matches(value):
    return (value.get("actualFaeTested") is False and value.get("controlledSizeOnly") is False
            and value.get("normalSizeBranchOnly") is True
            and value.get("faeProfileStatus") == BRANCH_FLAGS["faeProfileStatus"])


def hundred_scope_matches(value):
    return all(value.get(key) == expected for key, expected in HUNDRED_FLAGS.items())


def narrow_scope_matches(kind, value):
    if kind == CAP_RELEASE_KIND:
        return cap_release_scope_matches(value)
    if kind == SELF_DISMOUNT_KIND:
        return self_dismount_scope_matches(value)
    if kind == SPAWNER_KIND:
        return spawner_scope_matches(value)
    if kind == ROOT_DISCONNECT_KIND:
        return root_disconnect_scope_matches(value)
    if kind == HUNDRED_KIND:
        return hundred_scope_matches(value)
    if kind == HANDOFF_KIND:
        return handoff_scope_matches(value)
    return branch_scope_matches(value) if kind == BRANCH_KIND else size_scope_matches(value)


def handoff_scope_matches(value):
    return (value.get("actualFaeTested") is False and value.get("controlledSizeOnly") is False
            and value.get("normalSizeHandoffOnly") is True
            and value.get("faeProfileStatus") == HANDOFF_FLAGS["faeProfileStatus"])


def root_disconnect_scope_matches(value):
    return all(value.get(key) == expected for key, expected in ROOT_DISCONNECT_FLAGS.items())


def spawner_scope_matches(value):
    return all(value.get(key) == expected for key, expected in SPAWNER_FLAGS.items())


def self_dismount_scope_matches(value):
    return all(value.get(key) == expected for key, expected in SELF_DISMOUNT_FLAGS.items())


def cap_release_scope_matches(value):
    return all(value.get(key) == expected for key, expected in CAP_RELEASE_FLAGS.items())


base = "https://github.com/WeepingAngeIs/zCarrryeverything"
historical_commits = {"46515225082": "3a67b17190b324220e69228cb886ce3ebd4a344f",
                      "46520685887": "c198105585733f0efb25409ff2a177a769e146c8",
                      "46532127374": "90f4a876863bb82d65fbf8a830b97dbb1c3c892b",
                      "46536118185": "188d6d329f7489ca19957445095e6af5af5423c7"}
captures = []
reports = []
binaries = []
runtime_files = {}
errors = []
if runtime_required and not isinstance(target_baseline, dict):
    errors.append("The current runtime proof gate is missing its tested target baseline.")
if size_gap is not None:
    if (not isinstance(size_gap, dict) or size_gap.get("suite") != "size-only"
            or not size_scope_matches(size_gap)
            or size_gap.get("productionArchiveReused") is not True
            or size_gap.get("fixtureBuildInputsDiffer") is not True):
        raise SystemExit("The controlled-size evidence is missing its original-archive or missing-Fae scope")
    original = size_gap.get("originalArtifact", {})
    if (any(original.get(key) != value for key, value in ORIGINAL_SOURCE.items())
            or original.get("jar") != ORIGINAL_JAR):
        raise SystemExit("The controlled-size source does not identify the original delivered artifact")
if branch_gap is not None and (size_gap is None or not isinstance(branch_gap, dict)
        or branch_gap.get("suite") != "branch-only" or not branch_scope_matches(branch_gap)
        or branch_gap.get("productionArchiveReused") is not True):
    raise SystemExit("The normal-size branch component must retain its independent scope and original archive")
if handoff_gap is not None and (branch_gap is None or not isinstance(handoff_gap, dict)
        or handoff_gap.get("suite") != "handoff-only" or not handoff_scope_matches(handoff_gap)
        or handoff_gap.get("productionArchiveReused") is not True):
    raise SystemExit("The native handoff component must retain its narrow scope and original archive")
if hundred_gap is not None and (handoff_gap is None or not isinstance(hundred_gap, dict)
        or hundred_gap.get("suite") != "hundred-only" or not hundred_scope_matches(hundred_gap)
        or hundred_gap.get("productionArchiveReused") is not True):
    raise SystemExit("The rendered-100 component must retain its capture-only scope and original archive")
if root_disconnect_gap is not None and (hundred_gap is None or not isinstance(root_disconnect_gap, dict)
        or root_disconnect_gap.get("suite") != "root-disconnect-only" or not root_disconnect_scope_matches(root_disconnect_gap)
        or root_disconnect_gap.get("productionArchiveReused") is not True):
    raise SystemExit("The root-disconnect component must retain its single native case and original archive")
if spawner_gap is not None and (root_disconnect_gap is None or not isinstance(spawner_gap, dict)
        or spawner_gap.get("suite") != "spawner-only" or not spawner_scope_matches(spawner_gap)
        or spawner_gap.get("productionArchiveReused") is not True):
    raise SystemExit("The spawner component must retain its non-op mode boundary and original archive")

if self_dismount_gap is not None and (spawner_gap is None or not isinstance(self_dismount_gap, dict)
        or self_dismount_gap.get("suite") != "self-dismount-only" or not self_dismount_scope_matches(self_dismount_gap)
        or self_dismount_gap.get("productionArchiveReused") is not True):
    raise SystemExit("The self-dismount component must retain its ordinary native case and original archive")

if cap_release_gap is not None and (self_dismount_gap is None or not isinstance(cap_release_gap, dict)
        or cap_release_gap.get("suite") != "cap-release-only" or not cap_release_scope_matches(cap_release_gap)
        or cap_release_gap.get("productionArchiveReused") is not True):
    raise SystemExit("The native cap/release component must retain its bounded fixture scope and original archive")

# The repair/packaging run is not the source of every component. Keep the
# original job identity beside each artifact instead of relabeling its contents.
component_roots = {}
component_by_kind = {}
preserved_roots = {}
for artifact in source["selectedArtifacts"]:
    origin = artifact.get("source")
    if not isinstance(origin, dict):
        raise SystemExit("Selected component has no original job provenance: " + artifact["name"])
    kind = origin["kind"]
    if kind in component_by_kind:
        raise SystemExit("Duplicate selected component kind: " + kind)
    expected_name = "carryeverything-" + kind + "-" + str(origin["runId"])
    if artifact["name"] != expected_name:
        raise SystemExit("Component name disagrees with its original run: " + artifact["name"])
    component_roots["current/" + artifact["name"]] = origin
    component_by_kind[kind] = artifact
for artifact in source.get("preservedFailures", []):
    relative = artifact["directory"]
    if not re.fullmatch(r"prior/failed-[A-Za-z0-9-]+-\d+-\d+", relative):
        raise SystemExit("Invalid preserved-failure directory: " + relative)
    if relative in preserved_roots or artifact["source"]["job"]["conclusion"] == "success":
        raise SystemExit("Invalid preserved-failure job provenance: " + relative)
    preserved_roots[relative] = artifact["source"]


def component_path(kind, suffix):
    artifact = component_by_kind.get(kind)
    if artifact is None:
        errors.append("Missing selected component: " + kind)
        return "missing/" + kind + "/" + suffix
    return "current/" + artifact["name"] + "/" + suffix


def origin_for(relative):
    root = "/".join(relative.split("/")[:2])
    if root in component_roots:
        return component_roots[root]
    if root in preserved_roots:
        return preserved_roots[root]
    if relative.startswith("current/"):
        raise SystemExit("File outside selected current component provenance: " + relative)
    match = re.match(r"prior/[^/]*-(\d+)/", relative)
    if match and match.group(1) in historical_commits:
        original_run = match.group(1)
        return {"kind": "historical", "runId": original_run,
                "commit": historical_commits[original_run], "reused": True}
    return None


def known_branch_summary_erratum(path, data, origin):
    """Derive two summary fields for one immutable report, preserving the raw file.

    The gameplay job recorded its real native clients but omitted the summary
    assignments. Do not generalize this correction to another report or job.
    All usual archive, runtime, screenshot and scope gates still apply below.
    """
    if not origin or origin["kind"] != BRANCH_KIND or str(origin["runId"]) != "46833424217":
        return {}
    erratum = json.loads((ROOT / "ci" / "branch-report-erratum.json").read_text())
    artifact = component_by_kind.get(BRANCH_KIND, {})
    if (erratum.get("schema") != 1 or erratum["runId"] != str(origin["runId"])
            or erratum["commit"] != origin["commit"] or erratum["jobId"] != origin["job"]["id"]
            or origin["job"]["conclusion"] != "success" or erratum["artifactId"] != artifact.get("id")
            or "sha256:" + erratum["artifactSHA256"] != artifact.get("digest")
            or erratum["reportBytes"] != path.stat().st_size or erratum["reportSHA256"] != digest(path)
            or erratum["recordedSummary"] != {key: data.get(key) for key in ("rendered", "realNeoForgeClients")}
            or erratum["derivedSummary"] != {"rendered": True, "realNeoForgeClients": 2}
            or data.get("status") != "passed" or not branch_scope_matches(data)
            or data.get("suite") != "branch-only" or data.get("profile") != "unyieldingTest"):
        raise SystemExit("The known branch reporting erratum does not match its exact original evidence")
    clients = data.get("clients", {})
    phases = data.get("runtimeProofs", [])
    if (set(clients) != {"CarryA", "CarryB"} or len(phases) != 1 or phases[0].get("phase") != "initial"
            or len(data.get("checks", [])) != 8 or not all(row.get("passed") is True for row in data["checks"])):
        raise SystemExit("The branch erratum lacks its original two-client observations and passing checks")
    for name, state in clients.items():
        proof = state.get("runtimeProof", {})
        if (state.get("username") != name or state.get("renderedWorldFrames", 0) < 10
                or not all(state.get(key) is True for key in
                           ("connected", "hasNativePlayer", "hasNativeWorld", "hasNativeConnection"))
                or proof != phases[0].get("clients", {}).get(name)):
            raise SystemExit("The branch summary is not corroborated by the original native client: " + name)
        validate_runtime_proof(proof, data["packagedJar"], "unyieldingTest", "branch erratum " + name,
                               target=target_baseline)
    shots = data.get("screenshots", [])
    if (len(shots) != 4 or [shot.get("connectedPlayers") for shot in shots] != [2, 2, 1, 2]
            or any(shot.get("originalCapture") is not True
                   or shot.get("clientAtCapture", {}).get("renderedWorldFrames", 0) < 10 for shot in shots)):
        raise SystemExit("The branch erratum lacks its four original rendered captures")
    return {**erratum["derivedSummary"], "recordedSummary": erratum["recordedSummary"],
            "summarySource": "Corroborated original client observations; see reportingErratum. Raw report unchanged.",
            "reportingErratum": erratum}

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
                or (artifact.get("source") is not None and receipt.get("source") != artifact["source"])
                or ("size_in_bytes" in artifact and receipt.get("bytes") != artifact["size_in_bytes"])):
            errors.append(f"Download receipt disagrees with selected artifact {artifact['id']}: {relative}")
    directory = OUT / relative
    if not directory.is_dir() or not any(item.is_file() for item in directory.rglob("*")):
        errors.append("Selected artifact directory is missing or empty: " + relative)

for artifact in source["selectedArtifacts"]:
    require_download(artifact, "current/" + artifact["name"])
for artifact in source.get("preservedFailures", []):
    require_download(artifact, artifact["directory"])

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
    if any(p in {"playerdata", "advancements", "stats", "assets", "libraries", "region", "entities", "poi"}
           for p in path.relative_to(OUT).parts) \
            or path.name in {"usercache.json", "server.properties", "launcher_accounts.json", "ops.json",
                             "level.dat", "level.dat_old", "session.lock"} \
            or path.suffix.lower() in {".mca", ".mcc"}:
        raise SystemExit("Unexpected private/runtime data in evidence: " + relative)
    if path.suffix.lower() == ".jar" and not path.name.startswith("carryeverything-"):
        raise SystemExit("Downloaded game or dependency JARs are not evidence inputs: " + relative)
    artifact_root = "/".join(relative.split("/")[:2])
    if path.name == "runtime-proof.json" and (relative.startswith("current/") or artifact_root in preserved_roots):
        proof = json.loads(path.read_text())
        runtime_files[relative] = proof
        if artifact_root in preserved_roots:
            original = preserved_roots[artifact_root]
            if proof.get("commit") != original["commit"] or str(proof.get("runId")) != str(original["runId"]):
                errors.append("Preserved failed runtime observation disagrees with its original job: " + relative)
    if path.suffix.lower() == ".png":
        historical = relative.startswith("prior/")
        origin = origin_for(relative)
        if origin is None:
            raise SystemExit("Unknown historical capture provenance: " + relative)
        source_run = str(origin["runId"])
        source_commit = origin["commit"]
        if origin["kind"] != "historical":
            metadata_path = path.with_suffix(".metadata.json")
            if not metadata_path.is_file():
                raise SystemExit("Current capture is missing its original metadata: " + relative)
            metadata = json.loads(metadata_path.read_text())
            if (str(metadata.get("runId")) != source_run or metadata.get("commit") != source_commit
                    or metadata.get("sha256") != digest(path) or metadata.get("bytes") != path.stat().st_size):
                raise SystemExit("Current capture does not match its recorded source or original bytes: " + relative)
        captures.append({"file": relative, "bytes": path.stat().st_size, "sha256": digest(path),
                         "runId": source_run, "commit": source_commit,
                         "historical": origin["kind"] == "historical", "preservedFailure": historical and origin["kind"] != "historical",
                         "source": origin,
                         "runUrl": base + "/actions/runs/" + source_run,
                         "scope": "Original in-game capture; see the corresponding visual report for its scenario and result."})
        if origin["kind"] in NARROW_KINDS:
            if size_gap is None or not narrow_scope_matches(origin["kind"], metadata):
                raise SystemExit("Narrow native PNG metadata must retain its exact missing-Fae scope: " + relative)
            captures[-1].update(NARROW_FLAGS[origin["kind"]])
            captures[-1]["productionOrigin"] = metadata.get("packagedJar", {}).get("productionOrigin")
    if path.name == "report.json":
        data = json.loads(path.read_text())
        summary_erratum = known_branch_summary_erratum(path, data, origin_for(relative))
        reports.append({"file": relative, "status": data.get("status"), "source": origin_for(relative),
                        "preservedFailure": artifact_root in preserved_roots,
                        "commit": data.get("commit"), "runId": data.get("runId", data.get("workflowRun", data.get("run_id"))),
                        "rendered": bool(data.get("rendered", False)),
                        "realNeoForgeClients": data.get("realNeoForgeClients", 0),
                        "profile": data.get("profile"), "suite": data.get("suite"),
                        **{key: data.get(key) for key in SIZE_FLAGS},
                        "normalSizeBranchOnly": data.get("normalSizeBranchOnly"),
                        "normalSizeHandoffOnly": data.get("normalSizeHandoffOnly"),
                        "rendered100Only": data.get("rendered100Only"),
                        "is100PlayerTest": data.get("is100PlayerTest"),
                        "normalSizeRootDisconnectOnly": data.get("normalSizeRootDisconnectOnly"),
                        "nonOpSpawnerOnly": data.get("nonOpSpawnerOnly"),
                        "normalSizeSelfDismountOnly": data.get("normalSizeSelfDismountOnly"),
                        "nativeCapReleaseOnly": data.get("nativeCapReleaseOnly"),
                        "launchMode": data.get("launchMode"),
                        "targetBaseline": data.get("targetBaseline"),
                        "runtimeProofs": data.get("runtimeProofs", []),
                        "lifecycle": data.get("lifecycle", {}),
                        "tests": [{"name": test.get("name"), "status": test.get("status")}
                                  for test in data.get("tests", [])],
                        "checks": [{"name": check.get("name"), "passed": check.get("passed")}
                                   for check in data.get("checks", [])],
                        "screenshots": data.get("screenshots", []),
                        "binary": data.get("binary", data.get("packagedJar")),
                        **summary_erratum})
    if path.suffix == ".jar" and not path.name.endswith("-sources.jar"):
        binaries.append({"file": relative, "bytes": path.stat().st_size, "sha256": digest(path),
                         "source": origin_for(relative)})

for job, artifact_kind in (("visual", "visual-evidence"), ("houseVisual", "house-visual-evidence"),
                           ("sizeVisual", SIZE_KIND), ("branchVisual", BRANCH_KIND), ("handoffVisual", HANDOFF_KIND),
                           ("hundredVisual", HUNDRED_KIND), ("rootDisconnectVisual", ROOT_DISCONNECT_KIND),
                           ("spawnerVisual", SPAWNER_KIND), ("selfDismountVisual", SELF_DISMOUNT_KIND), ("capReleaseVisual", CAP_RELEASE_KIND)):
    if source["jobs"].get(job) != "success":
        continue
    expected = component_path(artifact_kind, "client-evidence/report.json")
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

for relative, origin in preserved_roots.items():
    matching = [report for report in reports if report["file"].startswith(relative + "/")]
    startup = origin.get("startupFailure")
    if startup is not None:
        # A failed download happens before a report or rendered frame exists.
        # Require the observed skipped gameplay step and exact environment-only
        # member set; never excuse a missing report from a launched game.
        expected_members = startup.get("members", [])
        actual_members = [{"file": str(path.relative_to(OUT / relative)), "bytes": path.stat().st_size,
                           "sha256": digest(path)} for path in sorted((OUT / relative).rglob("*")) if path.is_file()]
        if (origin["kind"] != SPAWNER_KIND or startup.get("phase") != "original-jar-download"
                or startup.get("reportExpected") is not False
                or startup.get("failedStep", {}).get("conclusion") != "failure"
                or startup.get("skippedStep", {}).get("conclusion") != "skipped"
                or expected_members != actual_members or len(actual_members) != 1
                or actual_members[0]["file"] != "environment/java-runtime.json" or matching):
            errors.append("Report-free startup failure lacks its exact pre-launch evidence: " + relative)
    elif not matching:
        errors.append("Preserved failed job has no original report: " + relative)
    for report in matching:
        # A gameplay report may be passed while the job failed in teardown.
        # Retain both facts; never convert the failed original job into a pass.
        if str(report["runId"]) != str(origin["runId"]) or report["commit"] != origin["commit"]:
            errors.append("Preserved failed report disagrees with its original job: " + report["file"])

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
                capture["binary"] = shot.get("packagedJar", report["binary"])
                capture["launchMode"] = report.get("launchMode") or (report["binary"] or {}).get("launchMode")
                capture["targetBaseline"] = report.get("targetBaseline")
                if capture["source"]["kind"] in NARROW_KINDS:
                    if capture.get("productionOrigin") != (report["binary"] or {}).get("productionOrigin"):
                        errors.append("Narrow native PNG has a different original archive receipt: " + capture["file"])
    if capture["source"]["kind"] in NARROW_KINDS and "visualReport" not in capture:
        errors.append("Narrow native PNG is not present in its original visual report: " + capture["file"])
current_binaries = [b for b in binaries if b["file"].startswith("current/")]
if source["jobs"]["verify"] == "success" and len(current_binaries) != 1:
    errors.append("Successful verification must supply exactly one production JAR.")
for report in reports:
    if not report["file"].startswith("current/"):
        continue
    origin = report["source"]
    if str(report["runId"]) != str(origin["runId"]) or report["commit"] != origin["commit"]:
        errors.append("A current report has the wrong tested source: " + report["file"])
    if origin["kind"] == SIZE_KIND:
        if (size_gap is None or report["suite"] != "size-only" or report["profile"] != "unyieldingTest"
                or not size_scope_matches(report)):
            errors.append("The new native report must identify only controlled size and explicitly missing actual Fae coverage: " + report["file"])
    if origin["kind"] == BRANCH_KIND:
        if (branch_gap is None or report["suite"] != "branch-only" or report["profile"] != "unyieldingTest"
                or not branch_scope_matches(report)):
            errors.append("The branch report must identify normal-size branch/reconnect only and missing Fae coverage: " + report["file"])
    if origin["kind"] == HANDOFF_KIND:
        if (handoff_gap is None or report["suite"] != "handoff-only" or report["profile"] != "unyieldingTest"
                or not handoff_scope_matches(report)):
            errors.append("The handoff report must identify only the normal-size handoff and missing Fae coverage: " + report["file"])
    if origin["kind"] == HUNDRED_KIND:
        if (hundred_gap is None or report["suite"] != "hundred-only" or report["profile"] != "unyieldingTest"
                or not hundred_scope_matches(report)):
            errors.append("The rendered-100 report must identify one mob capture, two clients and the original archive: " + report["file"])
    if origin["kind"] == ROOT_DISCONNECT_KIND:
        if (root_disconnect_gap is None or report["suite"] != "root-disconnect-only" or report["profile"] != "unyieldingTest"
                or not root_disconnect_scope_matches(report)):
            errors.append("The root-disconnect report must identify its single native case and missing Fae scope: " + report["file"])
    if origin["kind"] == SPAWNER_KIND:
        if (spawner_gap is None or report["suite"] != "spawner-only" or report["profile"] != "unyieldingTest"
                or not spawner_scope_matches(report)):
            errors.append("The spawner report must identify only the non-op native mode boundary and original archive: " + report["file"])
    if origin["kind"] == CAP_RELEASE_KIND:
        if (cap_release_gap is None or report["suite"] != "cap-release-only" or report["profile"] != "unyieldingTest"
                or not cap_release_scope_matches(report)):
            errors.append("The native cap/release report must identify its existing fixture and original archive: " + report["file"])
    if origin["kind"] == SELF_DISMOUNT_KIND:
        if (self_dismount_gap is None or report["suite"] != "self-dismount-only" or report["profile"] != "unyieldingTest"
                or not self_dismount_scope_matches(report)):
            errors.append("The self-dismount report must identify its ordinary native case and original archive: " + report["file"])
    if not report["rendered"]:
        continue
    if origin["job"]["conclusion"] == "success" and report["status"] != "passed":
        errors.append("A successful visual job selected a non-passing report: " + report["file"])
    binary = report["binary"]
    if not isinstance(binary, dict) or not binary.get("sha256"):
        errors.append("The rendered report did not record its exact production JAR: " + report["file"])
    elif current_binaries and not any(b["sha256"] == binary["sha256"] for b in current_binaries):
        errors.append("The rendered job's production JAR differs from the main verified JAR.")

def packaged_identity(report=None):
    if len(current_binaries) == 1:
        binary = current_binaries[0]
        return {"file": Path(binary["file"]).name, "bytes": binary["bytes"], "sha256": binary["sha256"]}
    return report.get("binary") if report is not None else None


expected_jar = source.get("expectedProductionJar")
if expected_jar is not None and packaged_identity() != expected_jar:
    errors.append("The selected main production JAR differs from the exact inspected reuse identity.")
if runtime_required:
    for report in reports:
        if report["file"].startswith("current/") and report["status"] == "passed":
            identity = {key: (report["binary"] or {}).get(key) for key in ("file", "bytes", "sha256")}
            if identity != packaged_identity():
                errors.append("The passing component's production JAR differs from the main verified archive: " + report["file"])


def check_runtime(proof, packaged, profile, side, label, origin):
    if not isinstance(proof, dict) or not isinstance(packaged, dict):
        errors.append(label + ": missing runtime observation or production archive identity")
        return
    if proof.get("commit") != origin["commit"] or str(proof.get("runId")) != str(origin["runId"]):
        errors.append(label + ": runtime observation belongs to a different tested commit or run")
    if proof.get("side") != side:
        errors.append(label + ": wrong running process side; expected " + side)
    try:
        validate_runtime_proof(proof, packaged, profile, label, target=target_baseline)
    except (AssertionError, KeyError, TypeError, ValueError, AttributeError) as failure:
        errors.append(str(failure))


def require_runtime_file(relative, profile, side="DEDICATED_SERVER", expected_process=None, packaged=None):
    proof = runtime_files.get(relative)
    if proof is None:
        errors.append("A successful runtime job is missing its original JVM proof: " + relative)
        return
    check_runtime(proof, packaged if packaged is not None else packaged_identity(), profile, side, relative, origin_for(relative))
    if expected_process is not None and proof.get("process") != expected_process:
        errors.append("The preserved JVM proof does not match the report's final process: " + relative)


def validate_original_input(report, artifact_root):
    """The new fixtures must have used the downloaded original, without a main build."""
    binary = report.get("binary") or {}
    origin = binary.get("productionOrigin")
    label = report["file"]
    if not isinstance(origin, dict):
        errors.append("Original-archive native report is missing the original-artifact receipt identity: " + label)
        return
    for key, expected in ORIGINAL_SOURCE.items():
        if origin.get(key) != expected:
            errors.append("Original-archive native production origin has the wrong " + key + ": " + label)
    receipt_file = artifact_root + "/original-jar-receipt.json"
    receipt_path = OUT / receipt_file
    if not receipt_path.is_file():
        errors.append("Original-archive native job is missing its original download receipt: " + receipt_file)
        return
    receipt = json.loads(receipt_path.read_text())
    if (any(receipt.get(key) != value for key, value in ORIGINAL_SOURCE.items())
            or any(receipt.get("jar", {}).get(key) != value for key, value in ORIGINAL_JAR.items())
            or receipt.get("jar", {}).get("path") != binary.get("path")
            or not Path(str(binary.get("path", ""))).is_absolute()
            or origin.get("jar") != receipt.get("jar")):
        errors.append("Original-archive native download receipt disagrees with the original archive or selected file: " + label)
    receipt_identity = origin.get("receipt", {})
    if receipt_identity.get("bytes") != receipt_path.stat().st_size or receipt_identity.get("sha256") != digest(receipt_path):
        errors.append("Original-archive native report does not preserve the exact original receipt bytes: " + label)

    prepare = OUT / artifact_root / "client-evidence/prepare.log"
    graphs = re.findall(r"CARRY_ORIGINAL_JAR_TASK_GRAPH ([^\r\n]+)", prepare.read_text() if prepare.is_file() else "")
    tasks = [task.strip() for task in graphs[0].split(",")] if len(graphs) == 1 else []
    names = {task.rsplit(":", 1)[-1] for task in tasks}
    forbidden = names & {"compileJava", "processResources", "classes", "jar", "sourcesJar"}
    required = {"compileGametestJava", "createClientProbeServerLaunchScript",
                "createClientProbeALaunchScript", "createClientProbeBLaunchScript"}
    if len(graphs) != 1 or forbidden or not required.issubset(names):
        errors.append("Original-archive native launch preparation lacks an unambiguous fixture-only task graph: " + label)
    report["originalArchiveInput"] = {"receiptFile": receipt_file, "receiptSHA256": digest(receipt_path),
                                      "taskGraph": tasks, "forbiddenProductionTasks": sorted(forbidden)}


if runtime_required and isinstance(target_baseline, dict):
    native_profile = target_baseline["scope"]["nativeProfile"]
    successful_profiles = source.get("compatibilityProfiles", {})
    # A GameTest process has no native client report. Its own in-process file is
    # required, rather than assuming that the declared Gradle dependency loaded.
    if source["jobs"]["verify"] == "success":
        require_runtime_file(component_path("evidence", "gametest-server/runtime-proof.json"), "standalone")
    if successful_profiles.get("carryonTest") == "success":
        require_runtime_file(component_path("carryonTest", "gametest-server/runtime-proof.json"), "carryonTest")

    required_reports = []
    if source["jobs"]["verify"] == "success":
        required_reports.append(component_path("evidence", "network-evidence/report.json"))
    if successful_profiles.get("opacTest") == "success":
        required_reports.append(component_path("opacTest", "network-evidence/report.json"))
    for relative in required_reports:
        matches = [report for report in reports if report["file"] == relative]
        if len(matches) != 1 or matches[0]["status"] != "passed":
            errors.append("A successful protocol job requires its exact passing report: " + relative)

    for report in reports:
        if not report["file"].startswith("current/") or report["status"] != "passed":
            continue
        if report.get("targetBaseline") != target_baseline or report.get("launchMode") != "packaged-jar":
            errors.append("A current passing report does not identify the actual packaged target runtime: " + report["file"])
        phases = report.get("runtimeProofs")
        if not isinstance(phases, list) or not phases:
            errors.append("A current passing report has no in-process runtime observations: " + report["file"])
            continue
        packaged = packaged_identity(report)
        artifact_root = "/".join(report["file"].split("/")[:2])
        if report["rendered"]:
            expected_phases = ["initial"] + ["restart-" + str(i + 1)
                                              for i in range(len(report["lifecycle"].get("restarts", [])))]
            if report["source"]["kind"] in NARROW_KINDS:
                validate_original_input(report, artifact_root)
                packaged = report["binary"]
                expected_phases = ["initial"]
                if report["lifecycle"].get("restarts"):
                    errors.append("The narrow native suites must not repeat the previous lifecycle suites: " + report["file"])
            if report.get("profile") != native_profile:
                errors.append("A passing native suite did not use the combined target profile: " + report["file"])
            if report.get("realNeoForgeClients") != 2:
                errors.append("A passing native suite did not report both actual NeoForge clients: " + report["file"])
            if [phase.get("phase") for phase in phases] != expected_phases:
                errors.append("Native runtime phases do not cover the initial process and every restart: " + report["file"])
            process_ids = {"server": set(), "CarryA": set(), "CarryB": set()}
            for phase in phases:
                phase_processes = set()
                observations = {"server": phase.get("server")}
                clients = phase.get("clients", {})
                if not isinstance(clients, dict) or set(clients) != {"CarryA", "CarryB"}:
                    errors.append("A native runtime phase is missing one of the two actual clients: " + report["file"])
                    clients = {}
                observations.update({name: clients.get(name) for name in ("CarryA", "CarryB")})
                for role, proof in observations.items():
                    label = report["file"] + " " + str(phase.get("phase")) + " " + role
                    check_runtime(proof, packaged, native_profile, "DEDICATED_SERVER" if role == "server" else "CLIENT", label, report["source"])
                    identity = tuple((proof or {}).get("process", {}).get(key) for key in ("pid", "startTime"))
                    if identity in process_ids[role]:
                        errors.append(label + ": restart reused the previous JVM identity")
                    process_ids[role].add(identity)
                    phase_processes.add(identity)
                if len(phase_processes) != 3:
                    errors.append("A native phase did not identify three distinct actual JVMs: " + report["file"])
            final_phase = phases[-1]
            for role, directory in (("server", "client-probe-server"), ("CarryA", "client-probe-a"), ("CarryB", "client-probe-b")):
                proof = final_phase.get("server") if role == "server" else final_phase.get("clients", {}).get(role)
                require_runtime_file(artifact_root + "/" + directory + "/runtime-proof.json", native_profile,
                                     "DEDICATED_SERVER" if role == "server" else "CLIENT",
                                     (proof or {}).get("process"), packaged)
        else:
            profile = {"standalone": "standalone", "actual-opac-claims": "opacTest"}.get(report.get("profile"))
            if profile is None:
                errors.append("Unexpected current protocol profile: " + str(report.get("profile")))
                continue
            expected_phases = ["suite", "restart-resume"] if profile == "standalone" else ["suite"]
            if [phase.get("phase") for phase in phases] != expected_phases:
                errors.append("Protocol runtime proof does not cover its actual launch/restart phases: " + report["file"])
            process_ids = set()
            for phase in phases:
                proof = phase.get("server")
                label = report["file"] + " " + str(phase.get("phase"))
                check_runtime(proof, packaged, profile, "DEDICATED_SERVER", label, report["source"])
                identity = tuple((proof or {}).get("process", {}).get(key) for key in ("pid", "startTime"))
                if identity in process_ids:
                    errors.append(label + ": server restart did not provide a new JVM identity")
                process_ids.add(identity)
            require_runtime_file(artifact_root + "/network-server/runtime-proof.json", profile,
                                 expected_process=(phases[-1].get("server") or {}).get("process"), packaged=packaged)

index = {"commit": commit, "runId": run, "runUrl": base + "/actions/runs/" + run,
         "evidenceSource": source,
         "sizeGap": size_gap,
         "branchGap": branch_gap,
         "handoffGap": handoff_gap,
         "hundredGap": hundred_gap,
         "rootDisconnectGap": root_disconnect_gap,
         "spawnerGap": spawner_gap,
         "selfDismountGap": self_dismount_gap,
         "capReleaseGap": cap_release_gap,
         "jobs": source["jobs"],
         "captures": captures, "reports": reports, "binaries": binaries,
         "reportingErrata": [report["reportingErratum"] for report in reports if "reportingErratum" in report],
         "runtimeProofFiles": [{"file": file, "profile": proof.get("profile"), "side": proof.get("side"),
                                 "process": proof.get("process"), "valid": proof.get("valid"),
                                 "source": origin_for(file),
                                 "preservedFailure": "/".join(file.split("/")[:2]) in preserved_roots,
                                 "sha256": digest(OUT / file)} for file, proof in sorted(runtime_files.items())],
         "evidenceErrors": errors,
         "boundaries": ["Original PNG bytes are preserved, not illustrated, cropped, or annotated.",
                        "The packaging run, targeted recheck run, and production build can differ. Every selected component retains its actual source run, commit and job in SOURCE.json; reused captures and JVM proofs keep that origin.",
                        "Only selected original component artifacts are inputs; no previous consolidated batch is recursively imported. Original failed startup or teardown jobs are retained separately with their own reports and job conclusions.",
                        "New target-baseline reports require in-process proof of the actual packaged JAR, exact JVM and loaded dependencies. Historical development-output byte matching remains a different verification mode.",
                        "Current combined native core and house profiles are reported separately. Historical FTB results are not proof of the rebuilt Carry On/OPAC target.",
                        "Headless GameTests and protocol-client tests have no screenshot.",
                        "The original 100-entity stress result is a head-seat column from run 46515225082 and has no screenshot.",
                        "A later rendered 100-entity scene is separate visual evidence with its own count, geometry, commit and run.",
                        "The completed branching 100-pig captures from run 46520685887 are reused unchanged. They show that original alpha.1 build; new house work is separately identified.",
                        "Run 46532127374 passed its then-current automated checks, but original-image review exposed a stale loaded house view. Its original captures and warnings are retained; later runs add independent native entity-count checks.",
                        "Historical wholeServer timing labels refer to a vanilla ring that excludes NeoForge server Post handlers. Read PROFILING-AND-VISUAL-REVIEW.md; newer serverPhaseMetrics explicitly measure from highest-priority Pre through lowest-priority Post.",
                        "100 carried entities does not mean 100 connected players.",
                        "Only isolated fixture worlds and test identities are used; world/player save data and game assets are excluded."]}
if size_gap is not None:
    index["boundaries"] += [
        "The separately identified size-only suite uses controlled vanilla scale 0.67 for the carrier and 1.0 for the passenger. The effective Fae profile and provider hosting are unconfirmed; actualFaeTested remains false.",
        "The delivered production archive is downloaded unchanged from its original artifact. New fixture build wiring differs; production code, target baseline, JVM setup and the original six component results remain separately identified.",
        "Existing carry, house, provider and 100-entity evidence is reused without replaying those suites."]
if branch_gap is not None:
    index["boundaries"] += [
        "The separately identified branch-only component uses two normal-size real players and two vanilla pigs. It exercises native nested/simultaneous carry, clearances and middle-carrier disconnect/reconnect. The completed controlled-scale suite is reused unchanged and not repeated.",
        "The branch component is not actual Fae coverage. Server collision observations allow a 0.002-block contact tolerance; client checks cover settled snapshots, not every predicted frame."]
if handoff_gap is not None:
    index["boundaries"] += [
        "The handoff-only component uses two normal-size real players and the same single vanilla pig. A seated receiver accepts and returns the mob through ordinary release and glove pickup; attempts to take an already-held mob must retain its existing carrier. This is not a three-player or player-as-payload handoff.",
        "Existing core carry, branch/reconnect, controlled scale, house, integration and stress results are reused at their original identities. Actual Fae coverage remains unavailable. Handoff observations cover completed server ticks and settled native client states, with 0.002-block server contact tolerance and no audible pop assessment."]
if hundred_gap is not None:
    index["boundaries"] += [
        "The hundred-only component adds one matched-alpha.2 four-comb branching frame: 100 live vanilla pig riders, 100 seats, 100 graph edges, and two connected clients. Before/after server UUID sets match the actual observer tracking and captured-frame renderer submissions. Partial body occlusion remains possible.",
        "The original alpha.1 branching captures and alpha.2 headless stress keep their own identities. No headless stress, performance interval, Fae or smaller gameplay suite is replayed for this capture."]
if root_disconnect_gap is not None:
    index["boundaries"] += [
        "The root-disconnect-only component reuses the approved two-player/two-pig fixture. The native root disconnects and reconnects; the player passenger remains continuously connected, returns to safe ground and walks with native input. Every carry relationship is created through native glove interactions.",
        "This is normal connection close and reconnect, not a timeout, process crash, audio assessment or Fae pass. Original drop, self-dismount, middle logout, clearance, handoff, scale, house, integration and stress evidence is reused without replaying those cases."]
if spawner_gap is not None:
    index["boundaries"] += [
        "The spawner-only component adds native non-op Survival pickup denial and a matched non-op Creative pickup/place control for the same player-placed vanilla spawner inside the player's actual OPAC claim. Server receipts identify actor mode and operator status; no bypass or synthetic denial flags are used.",
        "Full spawner NBT equality excludes coordinates and regenerated placement bookkeeping. World spawner counts cover the declared prepared source/destination region. Previous protected/claim-denied and indirect house spawner evidence remains at its original identity and is not replayed."]
if self_dismount_gap is not None:
    index["boundaries"] += [
        "The self-dismount-only component adds one ordinary head-seated player using native sneak, then native forward input and key-release stop. Both players keep unmodified scale 1.0. Server graph/live seat counts and both clients tracked seats/unique players establish cleanup at settled observations.",
        "Earlier normal-size native evidence showed self-dismount and zero seats but did not issue directional walking afterward; its separate drop-walking case and controlled-size hand-carry case are retained at their original scope, not substituted."]
if cap_release_gap is not None:
    index["boundaries"] += [
        "The cap-release-only component uses the same two real clients, 100 vanilla pigs and configured cap 100. Native non-op glove pickup of the existing root would require 101 carried entities; the native server message and unchanged UUID/edge sets establish cap denial. Ordinary native /carry drop all must ground the same 100 pigs with zero server/both-client seats.",
        "The existing operator mob assembly prepares this one boundary; no extra entity, capacity change, Fae substitute, new headless timing profile or replay of smaller gameplay cases. Released pigs can overlap on the shared recovery ground; independent identities establish count, not separate silhouettes. The original wide 100 frame keeps run 47018950779."]
(OUT / "EVIDENCE-INDEX.json").write_text(json.dumps(index, indent=2) + "\n")
shutil.copy2(ROOT / "docs" / "profiling-scope.md", OUT / "PROFILING-AND-VISUAL-REVIEW.md")
checkpoint = ROOT / "docs" / ("verification-" + evidence_run + ".md")
if not checkpoint.is_file() and runtime_required:
    checkpoint = ROOT / "docs" / "verification-unyielding-baseline.md"
if checkpoint.is_file():
    shutil.copy2(checkpoint, OUT / "VERIFICATION.md")
if size_gap is not None:
    size_checkpoint = (ROOT / "docs" / "verification-controlled-size.md").read_text(encoding="utf-8")
    size_checkpoint = size_checkpoint.replace(
        "](verification-unyielding-baseline.md)", "](VERIFICATION.md)")
    (OUT / "SIZE-VERIFICATION.md").write_text(size_checkpoint, encoding="utf-8")
    shutil.copy2(ROOT / "docs" / "fae-input-audit.md", OUT / "fae-input-audit.md")
if branch_gap is not None:
    branch_checkpoint = (ROOT / "docs" / "verification-native-branch.md").read_text(encoding="utf-8")
    branch_checkpoint = branch_checkpoint.replace(
        "](verification-controlled-size.md)", "](SIZE-VERIFICATION.md)")
    (OUT / "BRANCH-VERIFICATION.md").write_text(branch_checkpoint, encoding="utf-8")
if handoff_gap is not None:
    handoff_checkpoint = (ROOT / "docs" / "verification-native-handoff.md").read_text(encoding="utf-8")
    handoff_checkpoint = handoff_checkpoint.replace(
        "](verification-native-branch.md)", "](BRANCH-VERIFICATION.md)")
    (OUT / "HANDOFF-VERIFICATION.md").write_text(handoff_checkpoint, encoding="utf-8")
if hundred_gap is not None:
    shutil.copy2(ROOT / "docs" / "verification-rendered-100.md", OUT / "RENDERED-100-VERIFICATION.md")
if root_disconnect_gap is not None:
    shutil.copy2(ROOT / "docs" / "verification-native-root-disconnect.md", OUT / "ROOT-DISCONNECT-VERIFICATION.md")
if spawner_gap is not None:
    shutil.copy2(ROOT / "docs" / "verification-native-spawner.md", OUT / "SPAWNER-VERIFICATION.md")
if self_dismount_gap is not None:
    shutil.copy2(ROOT / "docs" / "verification-native-self-dismount.md", OUT / "SELF-DISMOUNT-VERIFICATION.md")
if cap_release_gap is not None:
    shutil.copy2(ROOT / "docs" / "verification-native-cap-release.md", OUT / "CAP-RELEASE-VERIFICATION.md")
if index["reportingErrata"]:
    shutil.copy2(ROOT / "ci" / "branch-report-erratum.json", OUT / "BRANCH-REPORT-ERRATUM.json")
production_origin = source.get("productionSource") or component_by_kind["verified-jar"]["source"]
lines = ["# Carry Everything evidence batch", "", f"Packaging commit: `{commit}`", "",
         f"[Evidence packaging run {run}]({index['runUrl']})", "",
         f"Verification/recheck source commit: `{evidence_commit}`", "",
         f"[Verification/recheck run {evidence_run}]({base}/actions/runs/{evidence_run})", "",
         f"Production JAR build commit: `{production_origin['commit']}`", "",
         f"[Original production build run {production_origin['runId']}]({base}/actions/runs/{production_origin['runId']})", "",
         "## How to read this batch", ""] + ["- " + s for s in index["boundaries"]]
if source["packagingOnly"]:
    lines += ["", "This run only collected and checked completed evidence. It did not compile the mod, launch Minecraft or repeat gameplay tests.",
              "A source workflow may have failed in another job. SOURCE.json retains the exact selected component jobs and each original conclusion."]
elif source.get("targetedRecheck"):
    lines += ["", "This verification run rechecked only the OPAC protocol job after a harness teardown repair. The successful main, native core, native house and Carry On components are exact original artifacts from the earlier matched build.",
              "The original OPAC gameplay report and its failed teardown job are preserved separately. Neither the passed jobs nor their screenshots were replayed or relabeled."]
lines += ["", "Each original PNG is listed with its SHA-256, source commit and run in `EVIDENCE-INDEX.json`.",
          "The corresponding visual `report.json` identifies the scenario and any later failure. A capture is not a whole-suite pass.",
          "Historical artifacts are reused without rerunning their jobs. Current reports retain their independent pass/fail outcomes.",
          "The [profiling and visual-review addendum](PROFILING-AND-VISUAL-REVIEW.md) clarifies historical timing labels and the screenshot-discovered stale house view.",
          "See [the checkpoint](VERIFICATION.md) for its explicitly observed or pending scope and remaining gaps; raw reports remain authoritative for this run's outcomes.",
          "", "## Original build and gameplay job outcomes", ""]
lines += [f"- {name}: {result}" for name, result in index["jobs"].items()]
if size_gap is not None:
    lines += ["", "## Controlled-size native gap check", "",
              "This separate size-only report tests a 0.67-scale carrier and a 1.0-scale passenger using Minecraft's base scale attribute. Actual Fae compatibility remains unverified: `actualFaeTested: false`, `controlledSizeOnly: true`.",
              "The effective Fae profile and provider hosting are unconfirmed. The test uses the original delivered JAR and exact download receipt; fixture build wiring changed, so this is not a claim that build.gradle is unchanged.",
              "See [the size-only checkpoint](SIZE-VERIFICATION.md) and its component report for the actual result. The existing baseline checkpoint and all earlier source identities remain separate."]
if branch_gap is not None:
    lines += ["", "## Independent normal-size native branch", "",
              "The existing scale result is reused unchanged. The separately identified branch-only report uses ordinary-size real players and vanilla mobs for nested carry, full-tree clearance and a native middle-carrier reconnect.",
              "See [the branch checkpoint](BRANCH-VERIFICATION.md) for the actual outcome and original evidence; no actual Fae pass is claimed."]
if handoff_gap is not None:
    lines += ["", "## Native seated mob handoff", "",
              "This handoff-only component adds one independent two-client mob exchange with an anchored seated receiver, guarded pickup before release, and ordinary drop/pickup in both directions. Existing gameplay suites are not replayed.",
              "See [the handoff checkpoint](HANDOFF-VERIFICATION.md) and its original report/captures for the actual result. No actual Fae, three-player or player-as-payload handoff pass is claimed."]
if hundred_gap is not None:
    lines += ["", "## Exact-alpha.2 rendered 100-pig frame", "",
              "The separately identified hundred-only component uses the original alpha.2 production archive with both pinned integrations. It matches the original frame to authoritative unique rider, seat and edge counts, with two actual native clients.",
              "See [the rendered-100 checkpoint](RENDERED-100-VERIFICATION.md) and the raw report for the observed outcome. This is not 100 connected players, a new headless profile or a Fae pass."]
if root_disconnect_gap is not None:
    lines += ["", "## Native root-carrier disconnect", "",
              "This separate root-disconnect-only component uses the original production archive with both pinned integrations. It checks the continuously connected passenger's safe grounding and native walking, then the root's native reconnect and independent walking with no stale seats.",
              "See [the root-disconnect checkpoint](ROOT-DISCONNECT-VERIFICATION.md) and its original report/captures for the actual result. This is one ordinary disconnect case, not an actual Fae or abrupt-failure pass."]
if spawner_gap is not None:
    lines += ["", "## Native non-op spawner mode boundary", "",
              "The separate spawner-only component uses the original alpha.2 archive and both pinned integrations for one non-op Survival denial and the same player's matched Creative pickup/place control. Earlier spawner and house matrices are reused.",
              "See [the spawner checkpoint](SPAWNER-VERIFICATION.md) and the original native report/captures for the actual result, operator/mode observations, full spawner payload comparison and bounded count scope."]
if cap_release_gap is not None:
    lines += ["", "## Native configured capacity and full release", "",
              "Only the uncovered native cap/release boundary uses the approved two-client, 100-pig fixture and original alpha.2 archive with both integrations. Earlier wide 100 imagery and headless profile keep their actual source identities.",
              "See [the native cap/release checkpoint](CAP-RELEASE-VERIFICATION.md) and its original report/captures for the actual result and scope. This is 100 carried mobs, not 100 connected players."]
if self_dismount_gap is not None:
    lines += ["", "## Native self-dismount followed by walking", "",
              "One ordinary normal-size player self-dismounts with the native sneak key, walks out of initial body contact, then walks independently while the former carrier stays still and stops normally. Server and both native client seat/player identities are recorded on the original alpha.2 archive with both integrations.",
              "See [the self-dismount checkpoint](SELF-DISMOUNT-VERIFICATION.md) and its original report/captures. This is no Fae or controlled size substitute; prior completed suites are reused."]
if index["reportingErrata"]:
    lines += ["", "### Original branch report summary erratum", "",
              "The original branch report left `rendered=false` and `realNeoForgeClients=0` at their initial values, although its per-client observations, runtime proofs and four original PNGs record two rendering native clients. This made the first collector job fail; the gameplay job itself passed.",
              "The original report and all captures remain byte-for-byte unchanged. The index explicitly retains `recordedSummary` and derives the two corrected summary fields only after matching the exact report/artifact digests and corroborating those observations. All normal archive, runtime, screenshot and scope checks still run.",
              "See [the exact erratum](BRANCH-REPORT-ERRATUM.json) for the original collector failure and caption clarification. No gameplay was rerun to repair this reporting error."]
lines += ["", "## Selected component origins", "",
          "| Component | Original run | Commit | Job | Result | Reused |",
          "| --- | --- | --- | --- | --- | --- |"]
for artifact in source["selectedArtifacts"]:
    origin = artifact["source"]
    job = origin["job"]
    lines.append(f"| {origin['kind']} | [{origin['runId']}]({base}/actions/runs/{origin['runId']}) | `{origin['commit']}` | [{job['id']}]({job['url']}) | {job['conclusion']} | {origin['reused']} |")
if source.get("preservedFailures"):
    lines += ["", "## Preserved original failed jobs", ""]
    for artifact in source["preservedFailures"]:
        origin = artifact["source"]
        job = origin["job"]
        detail = ("The pinned artifact download failed and the native gameplay step was skipped; this environment-only artifact has no gameplay report or screenshot."
                  if origin.get("startupFailure") else "Its original report's gameplay status remains unchanged.")
        lines.append(f"- {origin['kind']}: original job [{job['id']}]({job['url']}) was **{job['conclusion']}** in run {origin['runId']}, commit `{origin['commit']}`. Exact artifact {artifact['id']} is retained at `{artifact['directory']}`. {detail}")
lines += ["", "## Original captures", "", "| File | Source run | SHA-256 |", "| --- | --- | --- |"]
lines += [f"| [{c['file']}]({c['file']}) | [{c['runId']}]({c['runUrl']}) | `{c['sha256']}` |" for c in captures]
if errors:
    lines += ["", "## Evidence errors", ""] + ["- " + e for e in errors]
(OUT / "README.md").write_text("\n".join(lines) + "\n")
print(json.dumps({"captures": len(captures), "reports": len(reports), "binaries": len(binaries), "errors": errors}))
if errors:
    raise SystemExit(1)
