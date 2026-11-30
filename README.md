# Carry Everything

Standalone carry trees and protected block movement for **Minecraft 1.21.1 / NeoForge 21.1.268**. This is an isolated development build for Cobblemon Unyielding. Installations, releases and publication are outside this branch's scope.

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

Clearance uses actual body sizes and swept collision checks. A small carrier is allowed to lift a taller rider if the geometry and normal interaction reach fit. A tall head stack cannot fit inside an ordinary two-block doorway; it stops at the last clear position. Hand carries can pass when their combined actual bounds fit. There is no collision bypass or automatic body shrinking.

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

All compilation, unit tests, game launches and network acceptance run on standard `ubuntu-24.04` GitHub-hosted runners through `.github/workflows/verify.yml`. The final player JAR excludes the test mod. The workflow records binary SHA-256, byte size, archive inspection, commit and run ID.

GameTests are explicitly server-side mock-actor checks. The separate network harness logs real TCP sessions and production packets for four players; it does not render Minecraft and does not establish actual Fae/Origins or full Cobblemon-pack compatibility. The 100-carried-entity profile uses live registered fixture entities and production admin seating commands, not 100 connected players. Consult the final run's reports for observed results rather than treating the presence of a test as a passing result.

## Later walking-house prototype

The accepted scope is recorded in [requirements](docs/requirements.md). Forward placement provenance is already tracked for safe spawner eligibility. The complete house system remains behind its later prototype gate until basic carry has reliable gameplay evidence; the configuration toggle by itself does not imply implemented walking houses.
