# Controlled size gap: hosted verification pending

This is a narrow geometry check using two actual rendered Minecraft clients.
It is **not an actual Fae/Origins compatibility result**. The effective Fae
profile is unavailable, and the provider's public license labels conflict;
see [the public input audit](fae-input-audit.md). No Origins/Fantasy code, data,
archives, private profile files or recordings are included in this fixture.

The fixture sets Minecraft's scale base attribute to **0.67 for the carrier**
and **1.0 for the passenger**. Reach remains vanilla. It does not execute
NeoOrigins' size-power lifecycle, its flat reach modifier, other origin powers,
or any server-specific overrides.

## Original production archive

| Field | Exact pinned input |
| --- | --- |
| File | `carryeverything-0.1.0-alpha.2-neoforge-21.1.249.jar` |
| Bytes | **341,707** |
| SHA-256 | `e6b91b080ef8146687951995bf33001518908cb8eb5b2524a8c8c8e3d996d1bf` |
| Production build commit | `765ea66cd8592478d16d2516a743ac5fe937e0b8` |
| Original build run | [46604172027](https://github.com/WeepingAngeIs/zCarrryeverything/actions/runs/46604172027) |
| Original artifact | [15465561786](https://github.com/WeepingAngeIs/zCarrryeverything/actions/runs/46604172027/artifacts/15465561786) |
| New fixture commit/run | Pending |

The hosted workflow downloads the original artifact, verifies its ZIP and JAR
size/hash, and extracts only that player JAR. Fixture compilation and runtime
use this supplied archive. The Gradle task graph forbids production compilation,
resource processing and packaging in this mode. The fixture build wiring has
changed, while production sources and the runtime baseline remain unchanged.
Each game process must prove its actual class/resource origin inside the
downloaded archive. The original production commit remains distinct from the
new fixture and evidence-packaging commits.

The required runtime is Minecraft **1.21.1**, NeoForge **21.1.249**, Java
**21.0.13.1+2-LTS**, Carry On loaded version **2.2.6**, and Open Parties and
Claims **0.33.0**. Both integrations must be present in the dedicated server
and both native clients. Their actual versions/hashes and the new runtime
proofs remain pending until the hosted job completes.

## Narrow acceptance cases

| Case | Required observation | Result |
| --- | --- | --- |
| Scale and dimensions | Server and both clients observe the controlled carrier/passenger scales and actual boxes | Pending |
| Head attachment | Ordinary glove interaction seats the normal-size player on the small carrier | Pending |
| Head-seat clearance | Native movement passes a three-high opening; an ordinary two-high lintel safely blocks the taller combined body | Pending |
| Drop | Passenger reaches safe ground, standing pose and independent movement | Pending |
| Hand carry | Ordinary glove interaction attaches the normal-size player to the small carrier's hand | Pending |
| Ordinary doorway | Native movement carries the held player through an opened ordinary oak door | Pending |
| Tight clearance | A 1.5-high ceiling safely blocks the held player without harmful clipping | Pending |
| Self-dismount | Native sneak releases the passenger onto safe ground and restores independent walking | Pending |
| Runtime and shutdown | Original JAR identity in all three JVMs; clean native-client/server shutdown | Pending |

The expected differences between head and hand clearance follow their actual
combined geometry. A blocked opening is an intended safety result, not a
requirement to compress a taller passenger through solid blocks. Setup and
observations use isolated fixture administration; attachment, gate traversal
and self-dismount use normal client interaction/input paths.

Original PNGs must record their own fixture commit/run, exact production-JAR
identity, scenario and image SHA-256. A static picture does not establish the
whole movement sequence; input/state reports retain the supporting checks.

## Evidence reuse and limits

The completed core, house, Carry On and OPAC results in
[the matched-baseline checkpoint](verification-unyielding-baseline.md) remain
their original evidence. Their jobs and screenshots are not rerun for this
gap. The new evidence collector reuses exact component artifact/job IDs and
keeps the new size-only report separate. Historical 100-entity imagery remains
historical; no new 100-entity or house result is claimed here.

This work uses the existing isolated branch and free standard GitHub-hosted
workflow. There is no live or Windows TEST installation, server change, local
game execution, paid runner, merge or release. The new runtime result is still
pending; the missing actual Fae-profile and licensing inputs are not resolved
by a controlled vanilla scale check.
