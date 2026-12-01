"""Validate observations made inside the hosted Minecraft JVMs, not build outputs."""
from __future__ import annotations

import hashlib
import json
from pathlib import Path
from typing import Any
import zipfile


ROOT = Path(__file__).resolve().parents[1]


def baseline() -> dict:
    return json.loads((ROOT / "ci/target-baseline.json").read_text(encoding="utf-8"))


def require(condition: bool, message: str) -> None:
    if not condition:
        raise AssertionError(message)


def packaged_jar() -> dict:
    candidates = [path for path in (ROOT / "build/libs").glob("carryeverything-*.jar")
                  if not path.name.endswith("-sources.jar")]
    require(len(candidates) == 1, "Expected exactly one packaged player JAR from this build")
    jar = candidates[0].resolve()
    with zipfile.ZipFile(jar) as archive:
        require(archive.testzip() is None, "The packaged player JAR has a corrupt ZIP entry")
        require(not any(name.startswith("dev/anya/carryeverything/test/") or "carryeverything_test" in name
                        for name in archive.namelist()), "Test fixtures leaked into the deliverable JAR")
        require("META-INF/neoforge.mods.toml" in archive.namelist() and "carryeverything.mixins.json" in archive.namelist(),
                "The player JAR is missing its mod or mixin descriptor")
    return {"file": jar.name, "path": str(jar), "bytes": jar.stat().st_size,
            "sha256": hashlib.sha256(jar.read_bytes()).hexdigest(), "launchMode": "packaged-jar",
            "runtimeVerification": "Actual mod-file path, class CodeSources and resource origins are required in every JVM proof"}


def validate(proof: dict, packaged: dict, profile: str, label: str, target: dict | None = None) -> None:
    """Fail if any running process substituted source outputs, a dependency or JVM."""
    target = baseline() if target is None else target
    prefix = label + ": "
    require(proof.get("schema") == 1 and proof.get("valid") is True and proof.get("errors") == [],
            prefix + "runtime self-observation failed: " + str(proof.get("errors", proof)))
    require(proof.get("launchMode") == "packaged-jar" and proof.get("profile") == profile,
            prefix + "unexpected launch mode or runtime profile")
    require(proof.get("minecraftVersion") == target["minecraft"], prefix + "wrong running Minecraft version")
    for field in ("feature", "version", "runtimeVersion", "vmVersion"):
        require(proof.get("java", {}).get(field) == target["java"][field], prefix + "wrong running JVM " + field)
    require(proof.get("process", {}).get("pid", 0) > 0 and proof["process"].get("startTime", 0) > 0,
            prefix + "missing actual process identity")

    mods = proof.get("mods", {})
    for mod_id, version in {"minecraft": target["minecraft"], "neoforge": target["neoforge"],
                            "carryeverything": target["candidateVersion"]}.items():
        require(mods.get(mod_id, {}).get("version") == version, prefix + "wrong loaded " + mod_id + " version")
    required = {"standalone": (), "ftbTest": (), "carryonTest": ("carryon",),
                "opacTest": ("openpartiesandclaims",), "unyieldingTest": ("carryon", "openpartiesandclaims")}
    require(profile in required, prefix + "unknown integration profile")
    for mod_id in required[profile]:
        require(mod_id in mods, prefix + "required integration is missing: " + mod_id)
    for mod_id, expected in target["mods"].items():
        if mod_id not in mods:
            continue
        actual = mods[mod_id]
        require(actual.get("regularJar") is True and str(actual.get("path", "")).endswith(".jar"),
                prefix + mod_id + " was not loaded from an archive")
        for field in ("version", "bytes", "sha256"):
            require(actual.get(field) == expected[field], prefix + "wrong loaded " + mod_id + " " + field)

    actual = mods["carryeverything"]
    require(actual.get("regularJar") is True and str(actual.get("path", "")).endswith(".jar"),
            prefix + "Carry Everything was not loaded from a JAR")
    for field in ("file", "bytes", "sha256"):
        require(actual.get(field) == packaged[field] and proof.get("expectedJar", {}).get(field) == packaged[field],
                prefix + "loaded Carry Everything differs from delivered JAR: " + field)
    require(actual["path"] == proof["expectedJar"]["path"], prefix + "loaded and expected archive paths differ")
    production = proof.get("production", {})
    require(production.get("modFileJar") is True and production.get("moduleUri") == actual.get("moduleUri"),
            prefix + "loaded mod-file identity did not resolve to the deliverable")
    classes = production.get("classes", [])
    expected_classes = {"dev.anya.carryeverything." + name for name in
                        ("CarryEverything", "carry.CarryManager", "block.BlockCarryService", "house.HouseBodyEntity")}
    require(proof.get("side") in {"CLIENT", "DEDICATED_SERVER"}, prefix + "missing observed NeoForge side")
    if proof["side"] == "CLIENT":
        expected_classes.update({"dev.anya.carryeverything.client.CarryClient$SeatRenderer",
                                 "dev.anya.carryeverything.house.client.HouseRenderer"})
    require({entry.get("name") for entry in classes} == expected_classes, prefix + "missing representative production class origins")
    for entry in classes:
        require(entry.get("codeSourceMatchesModFile") is True and entry.get("resourceMatchesModFile") is True,
                prefix + "production class/resource originated outside the packaged module")
        require(entry.get("codeSource") == production["moduleUri"] == entry.get("moduleUri"),
                prefix + "production CodeSource is not the actual JAR module")
        require("/build/classes/" not in entry["codeSource"] and "/build/resources/" not in entry["codeSource"],
                prefix + "production class is still backed by a development output directory")
    resources = production.get("resources", [])
    require(len(resources) >= 8 and all(entry.get("matchesPackagedEntry") is True for entry in resources),
            prefix + "loaded production resources do not match the archive")
    require(proof.get("fixture", {}).get("excludedFromDeliverable") is True,
            prefix + "fixture module was not kept separate from the deliverable")


def preserve_launch_files(destination: Path, run_names: list[str]) -> list[dict[str, Any]]:
    """Preserve the exact generated launch descriptors used for the hosted processes."""
    destination.mkdir(parents=True, exist_ok=True)
    rows = []
    for source in sorted((ROOT / "build/moddev").iterdir()):
        if not source.is_file() or not any(name.lower() in source.name.lower() for name in run_names):
            continue
        if source.suffix not in {".sh", ".txt"}:
            continue
        data = source.read_bytes()
        (destination / source.name).write_bytes(data)
        rows.append({"file": source.name, "bytes": len(data), "sha256": hashlib.sha256(data).hexdigest()})
    require(any(row["file"].endswith(".sh") for row in rows), "No native launch script was preserved")
    return rows
