# Walking-house prototype

This is a small, opt-in implementation in the same Carry Everything JAR. It follows the core carry checkpoint; it is not a chunk-sized building promise. Consult the exact Actions run and its separate house visual report for measured results and any remaining failures.

## Server settings

The existing `world/serverconfig/carryeverything-server.toml` contains one `housePrototype` group:

```toml
[housePrototype]
enabled = false
maximumBlocks = 64
maximumAxis = 8
maximumPickupTicks = 12000
previewLifetimeTicks = 600
```

The first prototype supports a lower configurable block cap up to 64 and a per-axis cap up to 16. These are implementation bounds. A numerical fit does not guarantee that a shape, mechanic, permission set or travel route is supported. A supported claim provider must positively recognize the source claim; permissive wilderness alone is insufficient.

## Select, preview and carry

1. Equip the Carry Glove and an appropriate ordinary mining tool. Look at one of your placed source blocks within your normal block interaction reach.
2. Run `/carry house scan`. The scanner follows six-neighbour connections in a fixed order and never loads unknown chunks to enlarge the candidate. It stops on unknown or another player's placement provenance, protected/unsupported blocks, or a bounded scan/size limit.
3. Inspect the particle outlines, count and bounds. Use `/carry house include <x y z>` or `exclude <x y z>` to correct a current connected candidate. If a natural floor or another ambiguous neighbour stopped the scan, `/carry house bounds <x1 y1 z1> <x2 y2 z2>` supplies an explicit fallback boundary. Every included non-air block must still pass provenance, protection and claim checks. There is no command that invents placement history.
4. Stand outside the candidate, still looking at its seed within reach, and run the suggested `/carry house confirm <candidate UUID>`. Remain still with the same aim and tool while the summed normal mining work completes. Obsidian contributes its ordinary tool-dependent break work; carrying a region is not an instant fortification removal path.
5. The structure first becomes a parked solid floor at its source. Each occupant acknowledges the moving-floor protocol before the bounded upward/lateral/downward lift places it above the carrier. Walking then translates the actual collision shapes and eligible occupants. Blocked movement restores the carrier's last valid position.
6. Use `/carry house place <token UUID> <origin x y z>` to return it to real blocks. The origin must be nearby and within the carrier's normal interaction reach. Every destination cell, movement route, occupant and permission is checked again. No automatic replacement of another block, fluid or entity is allowed.

The candidate ID becomes the custody token. `/carry house status` reports that token, phase, dimension, source, destination where applicable, and the recovery reason. `/carry house cancel` only cancels an uncommitted preview or warmup. `/carry house park` stops movement, retains the structure in custody and safely grounds its occupants where real permitted ground exists.

## What is live while carrying

The visible block states and collision shapes move with the carrier. A participating player can stand on the floor and use ordinary walking input inside the hollow structure. The server retains normal movement and collision checks, with a bounded revision history for the moving floor. This does not use a riding pose, continuous teleport correction or a flight ability.

Block mechanics are deliberately dormant during movement: no block ticks, redstone network, fluid flow, hopper transfers, chest menus or spawner activity. Vetted vanilla inventories and spawner data remain in the server's custody journal; the body contains only block states and offsets. A neutral chest rendering contains no inventory data. Unknown modded block entities, unsupported mechanics, coupled/multiblock states and protected blocks are refused.

The root carrier must be unseated and have no carry-tree passengers, other held block or Carry On cargo. Occupants must opt in with `/carry allow on`, have the matching house protocol, and have their own required claim permissions. This first prototype rejects occupants with other carried block/house custody or carry-tree children. Nonplayer occupants are unsupported. The house does not rotate or cross dimensions.

## Ordinary spawners

Only an eligible ordinary vanilla spawner that this player verifiably placed may enter a house candidate, and the actor must actually be Creative. Source and destination claims, normal interaction/break/place protections and protected-block tags still apply. Generated or unknown-provenance spawners, dungeon/mechanic spawners and unknown modded spawners remain excluded, including in Creative.

The server derives an immutable spawner-present flag from the validated cells. Changing the carrier to Survival locks and parks that custody. Seating its owner, moving it through another carrier, switching tokens or asking the client to claim Creative cannot bypass the gate. Recovery and placement require actual Creative again and current permissions. The spawner remains dormant until restored as a real world block.

## Disconnect, restart and interrupted placement

The journal is written before source removal. Empty-collision, protected markers identify exact reserved cells. The visible moving body is a collision/render view with no placeable payload. A normal carrier or occupant disconnect parks the house and grounds affected occupants with one quiet pop. A floor is retained if no safe real ground is available; it is not removed beneath someone.

After a normal restart, saved floors are frozen. Load the recorded source and destination chunks by ordinary permitted travel, inspect `/carry house status`, and use `/carry house recover <token>` (or `resume <token>` for a parked house). A fully captured house requires all exact source witnesses before movement resumes. Recovery checks current permissions, Creative spawner eligibility, client capability and occupant safety again.

If placement stopped after some blocks became real, those blocks are already authoritative. Recovery finishes only remaining cells with exact destination markers. It does not replay an old inventory into a chest from which someone has already removed items, rebuild a delivered plain block, or offer the complete house at a second destination.

An abrupt crash between Minecraft's chunk save and the separate journal can leave an ambiguous witness. Identical-looking blocks and air are not proof of an undelivered cell. Such a token stays quarantined with its payload and coordinates. Stop further edits to those recorded positions, preserve the world together with `data/carryeverything-assembly-custody.dat`, and have an administrator reconcile the recorded witnesses against a known consistent backup. Do not delete the journal or manually copy its inventories into the world. This prototype does not claim globally atomic world/journal writes under filesystem failure or third-party edits that destroy witnesses.

## Evidence and performance boundaries

The house job launches two actual NeoForge clients with software rendering and actual Open Parties and Claims in an isolated Actions world. The fixture may prepare terrain, give items, install an explicit negative protection veto, and observe state. Players place the selected source blocks through ordinary gameplay, then use the production house commands. Original preview, exterior and interior PNGs are separate evidence from the headless core tests.

`/carry house profile` measures the bounded movement planner. Controller metrics include its permission checks and pose checkpoints. Whole-server tick measurements are required as well; neither planner timings nor screenshots establish the cost of a chunk-sized building. The exact report records tested size, number of connected clients, native input observations, disabled flight, custody outcomes and remaining gaps. The reused 100-pig carry screenshots are the earlier core run's branching tree, not a walking-house test and not 100 connected players.
