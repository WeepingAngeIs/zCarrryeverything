# Carry Everything

Standalone carry trees and protected block movement for **Minecraft 1.21.1 / NeoForge 21.1.249**. This is an isolated development build for Cobblemon Unyielding. Installations, releases and publication are outside this branch's scope.

## Controls

Craft a **Carry Glove** from two leather and one string (shapeless).

| Action | Control |
| --- | --- |
| Allow other players to carry you | `/carry allow on` (off by default) |
| Enable your shoulder seats | `/carry shoulders on` |
| Choose your next seat | `/carry seat head`, `left`, `right`, or `hand` |
| Pick up an eligible living entity | Hold the glove and right-click the entity |
| Drop the selected seat branch | `/carry drop`, or right-click air with the glove in your main hand |
| Drop all your child branches | `/carry drop all` |
| Leave your current seat | Sneak or `/carry leave` |
| Begin block pickup | Glove in **offhand**, actual mining tool in **main hand**, right-click the block |
| Complete pickup | Keep the same tool, position and aim for the block's breaking time |
| Cancel block pickup | Move/look away or `/carry cancel` |
| Place the held block | Right-click a valid support face while holding the glove |
| Inspect/recover custody | `/carry status`, `/carry recover` |
| Admin encounter setup | `/carry seatmob <carrier> <rider> <head\|left\|right\|hand>` |
| Admin service profile | `/carry profile` |

The mod is intended on both NeoForge clients and the server. Dedicated-server classes never load client renderers. Standard inventory, hotbar, eating, turning and reach-limited mining remain vanilla actions while seated. The server validates carrying and block movement.

## Carry rules

A carrier can have a head seat, two optional shoulder seats and a hand slot simultaneously. Each rider may have its own children. The default cap is 16 carried entities per tree; the server can configure up to 100, plus the root. Hands are checked without deleting or replacing equipment. Player participation is required and players can leave independently.

Clearance uses actual body sizes, the seated rider's scaled native vehicle attachment, and swept collision checks. A small carrier is allowed to lift a taller rider if the geometry and normal interaction reach fit. A tall head stack cannot fit inside an ordinary two-block doorway; it stops at the last clear position. Hand carries can pass when their combined actual bounds fit. There is no collision bypass or automatic body shrinking.

Root/middle logout and death detach the affected branches. Recovery records and persisted seats protect nonplayer passengers across unload/reload. A failed search for safe ground preserves the passenger on a recovery seat instead of dropping it into a hazard.

Nether transfers coordinate the complete tree using the portal's real destination. Every member and landing position is preflighted; failures ground affected riders and clear seating. The current FTB public API adapter cannot preflight another dimension and therefore blocks that case; see [FTB integration limits](docs/ftb-claims.md). Crash-atomic transfer under arbitrary third-party callbacks is not established.

## Blocks and spawners

Ordinary block pickup follows actual survival mining progress and the held tool. Tough blocks need a correct tool; obsidian is not instant. Claims, interaction, break and placement protections are checked, including again at completion. A held block is a durable custody record, not a duplicable inventory item. Supported single vanilla storage blocks preserve state and contents; unknown block entities and coupled mechanics fail closed.

**Bedrock, negative-hardness/unbreakable blocks, protected dungeon/mechanic blocks, immune blocks and protected tags do not move.** Eligible ordinary spawners require actual Creative mode, exact vanilla type, verified forward player placement and all normal permission checks. Unknown/generated spawners, modded spawners, trial spawners and protected spawners stay excluded. Creative spawner rules also apply to indirect carrier chains; changing game mode cannot create an exception.

Read [block custody and recovery](docs/block-safety.md) before using the development build with valuable inventories. Ambiguous interrupted placement is quarantined with its token; it is not reconstructed speculatively.

## Configuration

`world/serverconfig/carryeverything-server.toml` groups settings under:

- `seating`
- `carryableEntities`
- `protectedBlocks`
- `toughBlocks`
- `mobBehavior`
- `housePrototype`

Entity tags: `carryeverything:allowed_entities`, `carryeverything:denied_entities`.
Block tags: `carryeverything:allowed_blocks`, `carryeverything:denied_blocks`, `carryeverything:protected_blocks`.
Hard protection always wins over allow entries. Unknown claim providers require a verified adapter. Optional autonomous mob behavior is bounded and disabled by default; it never automatically picks up players or owned creatures and remains disabled in worlds with claim providers until a mob-policy adapter is available.

Optional public-API bridges cover [FTB Chunks](docs/ftb-claims.md) and [Open Parties and Claims](docs/opac-claims.md). Each retains the provider's actual permissions; a loaded incompatible provider remains blocked. The final run's compatibility evidence identifies the exact versions exercised.

## Carry On coexistence

Carry Everything works independently. The dedicated glove separates new pickup from Carry On's empty-hand controls; the optional adapter prevents mixed cargo and overlapping trees. Existing Carry On cargo must be placed before starting a Carry Everything carry. See the exact source pin and runtime validation boundary in [Carry On compatibility](docs/carryon-compatibility.md).

## Hosted verification

The current rebuild targets the authorized Unyielding baseline: Minecraft 1.21.1,
NeoForge 21.1.249, Java 21.0.13.1+2-LTS, Carry On 2.2.6 and OPAC 0.33.0.
The matched-build checkpoint will identify observed results; prior reports below
remain historical evidence for their recorded versions. Gameplay launches must
load the packaged production JAR and record its actual runtime origin and hash.


The [matched-baseline checkpoint](docs/verification-unyielding-baseline.md) records
the rebuilt artifact and observed scope. The [previous development checkpoint](docs/verification-46536118185.md)
remains historical evidence for NeoForge 21.1.268 and OPAC 0.34.1. Evidence-only
collection keeps its packaging run separate from the original build and gameplay run.

All compilation, unit tests, game launches and network acceptance run on standard `ubuntu-24.04` GitHub-hosted runners through `.github/workflows/verify.yml`. The final player JAR excludes the test mod. The workflow records binary SHA-256, byte size, archive inspection, commit and run ID.

GameTests are explicitly server-side mock-actor checks. The separate network harness logs real TCP sessions and production packets for four players; it does not render Minecraft and does not establish actual Fae/Origins or full Cobblemon-pack compatibility. The 100-carried-entity profile uses live registered fixture entities and production admin seating commands, not 100 connected players. Consult the final run's reports for observed results rather than treating the presence of a test as a passing result.

The additional visual job launches **two actual NeoForge clients** with software rendering on the same standard runner. It records original in-game PNGs, their scenario and count observations, commit/run, camera, actual packaged-JAR origins for production classes and resources, and exact observed JVM/mod versions and dependency hashes. The visible 100-entity scene uses four outward comb branches of vanilla pigs. It is separate from the earlier headless 100-entity column. See [evidence scope and original captures](docs/evidence.md).

## Walking-house prototype

The branch now includes an **experimental, disabled-by-default** walking-house implementation. It begins with at most **64 verified blocks**, a default eight-block limit per axis, translation in one dimension, and participating players with the actual house-client handshake. Chunk-scale carrying remains future work pending measurements. The Actions reports, not source presence or the configuration switch, establish what has actually run successfully.

Use `/carry house scan` while looking at a block you placed in a supported authorized claim. The deterministic scanner stops on unknown provenance, protected or unsupported cells, unloaded chunks and the cap. Review its particle preview, correct it with `include`/`exclude` or use an explicit `bounds` fallback, then confirm its server-issued candidate ID. Every selected cell retains the same safety and provenance requirements.

The implementation uses per-block moving collision shapes and a normal walking interior; it does not mount occupants to a seat or grant flight. It keeps inventory and spawner payloads dormant in durable custody until real-block placement. See [prototype controls, limits and recovery](docs/house-prototype.md) and [the custody contract](docs/house-custody-design.md). The earlier alpha.1 core checkpoint and its 100-entity screenshots predate this house implementation.
