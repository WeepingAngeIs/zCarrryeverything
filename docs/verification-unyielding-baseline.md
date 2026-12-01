# Unyielding baseline rebuild: verification pending

**No new packaged-JAR runtime or gameplay result is claimed yet.** This document
is the checkpoint for the authorized alpha.2 rebuild on
`work/carry-everything-1.21.1`, starting from commit
`d6e963d09f9274b75bfb0457930c72e7263f6ba2`. That starting commit is not the new
tested commit. All compilation and game execution remain on the existing free
GitHub-hosted workflow. No installation, default-branch merge, release or
publication is part of this work.

## Required target and observed runtime

| Component | Required target | Observed runtime |
| --- | --- | --- |
| Minecraft | 1.21.1 | Pending |
| NeoForge | 21.1.249 | Pending |
| Java runtime | 21.0.13.1+2-LTS, Java 21 | Pending; record the actual vendor and VM identity as well |
| Carry On | 2.2.6 | Pending; must be present in the combined native processes |
| Open Parties and Claims | 0.33.0 | Pending; must be present in the combined native processes |
| Carry Everything | 0.1.0-alpha.2, actual packaged player JAR | Pending |

The machine-readable target is `ci/target-baseline.json`. Dependency declarations
and source/API reviews are prerequisites, not passing runtime evidence. The
loaded versions and file hashes must be observed in the running server and both
native clients. The combined `unyieldingTest` profile must contain Carry On and
OPAC at the same time. Standalone and OPAC protocol-client reports retain their
separate scopes.

## Exact artifact identity

| Field | Result |
| --- | --- |
| Tested production commit | Pending |
| Original build/gameplay run and attempt | Pending |
| Production JAR filename | Pending |
| Production JAR byte size | Pending |
| Production JAR SHA-256 | Pending |
| Server's loader-selected JAR, hash and class/resource origin | Pending |
| Client A's loader-selected JAR, hash and class/resource origin | Pending |
| Client B's loader-selected JAR, hash and class/resource origin | Pending |
| Dependency versions, source files and hashes in those processes | Pending |
| Runtime proof after each normal restart | Pending |
| Verified deliverable and evidence artifact links | Pending |

The production artifact must exclude fixtures and third-party dependencies.
The test fixture remains a separate mod. A matching development output directory,
a copied but unloaded JAR, or a loader declaration without the actual file and
runtime observations does not satisfy this checkpoint.

## Results to record

| Evidence | Required distinction | Observed result |
| --- | --- | --- |
| Build and archive inspection | Compile/package result and clean production contents | Pending |
| Unit tests | Actual count and failures for the new commit | Pending |
| Server GameTests | Explicitly mock-actor server execution | Pending |
| Standalone TCP acceptance | Actual connected players; normal packet entry points | Pending |
| Headless 100-entity stress | Actual column counts and timed work; no image or 100-player claim | Pending |
| Native combined core suite | Actual packaged JAR, both dependencies loaded, two rendered clients | Pending |
| Carry On profile | Actual 2.2.6 dependency and observed gameplay checks | Pending |
| OPAC profile | Actual 0.33.0 dependency, owner/unallied controls and protections | Pending |
| Native combined house suite | Separate enabled-prototype fixture, two clients and actual OPAC claims | Pending |
| Lifecycle | Actual normal restart/disconnect and independent body/custody observations | Pending |
| Original screenshots | Per-image run/JAR/runtime identity and honest visual scope | Pending |
| Evidence collection | Exact inspected source artifacts; packaging separate from gameplay | Pending |

Existing interaction, inventory, protection, spawner, portal, clearance and
recovery assertions remain requirements. New counts and outcomes are filled
from the completed reports; older passing counts are not carried forward.
House results must independently verify actual world/client body counts and
inventory conservation across the relevant failure/restart stages. Core success
does not establish house success.

## Historical evidence retained separately

- [Run 46536118185](verification-46536118185.md) tested NeoForge 21.1.268 and
  OPAC 0.34.1. Its 341,662-byte alpha.2 JAR has SHA-256
  `eae4bc635b64819bc0fb461317f000c92571a686b0621219d6c36253a994a951`.
  Its native clients used development-output byte matching, not the packaged-JAR
  runtime proof required above. Its core, house and FTB results remain historical.
- The original rendered 100-pig branching scene is
  [run 46520685887](https://github.com/WeepingAngeIs/zCarrryeverything/actions/runs/46520685887),
  alpha.1 SHA-256
  `76c76bf74c3f3f8358d141965b309354f11e39588cbbc9c0547e4fe2febb5dc0`.
  It has four outward comb branches and two connected clients. Reused images
  keep those original identities and do not depict this rebuild.
- Earlier headless 100-entity columns and their timings remain separate from
  branching screenshots. Historical FTB tests do not prove current combined
  Carry On/OPAC behavior or the complete target modpack.

Original artifact bytes, reported failures and screenshot limitations are
preserved. See [evidence scope](evidence.md) for their source runs and hashes.

## Profiling and limits

Record CarryManager and house-controller/planner work separately from the
vanilla timing ring and the test-only Pre(HIGHEST)-to-Post(LOWEST) phase ring.
The vanilla ring excludes server Post services; the phase ring includes NORMAL
Post work but is not whole-process cost. Report sample counts, interval
boundaries, actual maxima and any spikes. Historical timings, including the
59.426430 ms house phase peak, do not measure the rebuilt target. Do not compare
different rolling windows as a controlled performance improvement.

The actual Fae/Origins implementation and complete modpack remain unverified
unless their real artifacts are supplied and exercised. Scale-attribute fixtures
are geometry proxies. No existing result establishes 100 connected players,
forced mob-chunk unload/reload, abrupt power-loss recovery, or large-house
capacity. The house prototype remains disabled by default, translation-only and
uses frozen block mechanics. The previous largest house test was 56 cells in a
4 × 4 × 4 boundary, not the configured 64-block cap; the new observed size remains
pending. Rotation, house dimension transport, live moving inventories/redstone/
spawning and arbitrary modded block entities remain outside this checkpoint
unless new explicit evidence establishes them.
