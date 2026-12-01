#!/usr/bin/env python3
"""Select the user's exact Java patch on the free hosted runner only."""
import hashlib
import json
import os
import pathlib
import re
import subprocess
import tarfile
import urllib.request

if os.environ.get("GITHUB_ACTIONS") != "true":
    raise SystemExit("JDK provisioning is restricted to the hosted verification workflow.")

URL = "https://github.com/adoptium/temurin21-binaries/releases/download/jdk-21.0.13.1%2B2/OpenJDK21U-jdk_x64_linux_hotspot_21.0.13.1_2.tar.gz"
SHA256 = "bb8a93f9ae6e7a693b2b721e85dbeff26ae1a77447985a8d7afcdd9c7cf6222e"
target = pathlib.Path(os.environ["RUNNER_TEMP"]) / "carry-jdk-21.0.13.1-2"
target.mkdir()
archive = target / "jdk.tar.gz"
with urllib.request.urlopen(URL, timeout=180) as response:
    archive.write_bytes(response.read())
if hashlib.sha256(archive.read_bytes()).hexdigest() != SHA256:
    raise SystemExit("The JDK archive differs from its pinned official release digest.")
with tarfile.open(archive, "r:gz") as bundle:
    bundle.extractall(target, filter="data")
roots = [p.parent.parent for p in target.glob("*/bin/java")]
if len(roots) != 1:
    raise SystemExit("Expected exactly one JDK in the official archive.")
java_root = roots[0]
result = subprocess.run([str(java_root / "bin/java"), "-XshowSettings:properties", "-version"],
                        capture_output=True, text=True, check=True)
properties = dict(re.findall(r"^\s+(java\.[\w.]+) = (.+)$", result.stderr, re.MULTILINE))
if properties.get("java.version") != "21.0.13.1" or properties.get("java.vm.version") != "21.0.13.1+2-LTS":
    raise SystemExit("The installed JVM does not match the requested live patch/build.")
with open(os.environ["GITHUB_ENV"], "a") as env_file:
    env_file.write(f"JAVA_HOME={java_root}\nCARRY_JAVA_HOME={java_root}\n")
with open(os.environ["GITHUB_PATH"], "a") as path_file:
    path_file.write(str(java_root / "bin") + "\n")
out = pathlib.Path("build/environment")
out.mkdir(parents=True, exist_ok=True)
metadata = {"javaVersion": properties["java.version"], "javaRuntimeVersion": properties.get("java.runtime.version"),
            "javaVmVersion": properties["java.vm.version"], "javaVendor": properties.get("java.vendor"),
            "distribution": "Eclipse Temurin", "archiveSHA256": SHA256, "archiveURL": URL,
            "source": "Official adoptium/temurin21-binaries jdk-21.0.13.1+2 Linux x64 release"}
(out / "java-runtime.json").write_text(json.dumps(metadata, indent=2) + "\n")
print(json.dumps(metadata))
