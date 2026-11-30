# Basic block carry: policy and custody

## Player controls and normal breaking effort

Use the carry glove in the offhand and the actual mining tool in the main hand for tough blocks. A main-hand glove works for blocks that can be harvested by hand. The glove has no mining-power bonus. The carrier must remain within normal interaction reach, keep the source under the crosshair, stay within 0.3 blocks of the starting position, and keep the same tool. Changing the source inventory, moving, looking away, changing tools, dying, logging out, changing dimensions, or losing permission cancels acquisition.

Ordinary block acquisition accumulates the target's actual `BlockState.getDestroyProgress` once per server tick. The server imposes at least six ticks by default. A tool's normal mining speed, appropriate-tool requirement, underwater/airborne penalty and other vanilla/modded mining factors still apply. Blocks harder than 3 additionally require an effective mining tool in the main hand. There is no creative-mode instant-carry exception for fortification blocks. Obsidian consequently needs an appropriate pickaxe and the normal breaking effort. The same normal tool-durability charge is applied after successful capture.

An explicitly requested exception exists for **ordinary, proven player-placed vanilla spawners in Creative only**: they use the mandatory six-tick lift delay without needing a harvesting tool. The actor must actually be in Creative, and the mod's placement ledger must have observed a player place that exact source block. Generated or unknown-provenance spawners, trial spawners, protected dungeon mechanisms, modded spawner implementations and claim-denied spawners remain immovable. An allow tag cannot bypass these checks. Switching to Survival while a spawner is in custody locks placement/recovery and hides its carried visual; the server must also reject portal and indirect carry of a non-Creative custodian. The same public spawner gate is available to the later house prototype.

## Simple server categories

- **Protected blocks:** permanent safety exclusions, protected/denied tags and IDs, and detected claim providers. Bedrock and unbreakable blocks can never be enabled by an allow list.
- **Tough blocks:** hardness threshold (default 3), minimum lift time (default 6 ticks), and maximum wait (default 12,000 ticks). These settings never multiply mining speed above vanilla progress.
- **Carryable blocks:** optional modded plain-block eligibility and additional ID or `#namespace:tag` allow/deny selectors.

These categories complement the mod's separate carryable-entity and seating settings.

## Protection checks

Pickup checks normal game-mode build permission, adventure restrictions, world border, loaded chunks, spawn/world `mayInteract`, `mayUseItemAt`, the held item's normal block-breaking permission, and the block's `canHarvestBlock` and `canEntityDestroy` rules. It posts the ordinary right-click and block-break protection events, plus `CarryBlockPermissionEvent`. It repeats checks during the wait and immediately before source removal. The block's actual `onDestroyedByPlayer` removal hook still has the final say.

Placement checks the destination, normal item/build permission, claim adapters, right-click and ordinary placement events, entity occupancy, support for the saved state, and loaded chunks. It performs an intended-state placement probe before mutation and the ordinary placement event against the staged world state before loading the carried inventory. Cancellation restores the empty destination and retains custody. Unexpected callback changes lock recovery; the implementation does not overwrite them.

Detected `ftbchunks`, `openpartiesandclaims`, `flan`, `claimchunk` and `griefdefender` installations require an explicit verified `ClaimProtection.Adapter`. Additional provider IDs can be configured. Removing a built-in provider from configuration does not bypass this requirement. No adapter ships as a claim of full-pack compatibility in this initial build. Thus known unsupported claim providers disable block moving and entity-carry requests safely. Unknown protection mods must be declared and/or implement the public cancellable hook. Ordinary break and placement event cancellations are honored regardless. Compatibility with an unidentified protection implementation cannot be promised without testing it.

## Permanent exclusions and supported storage

Bedrock, negative-hardness blocks, `minecraft:wither_immune`, `carryeverything:protected_blocks`, `c:immovable`, and `c:relocation_not_supported` are non-overridable exclusions. Command/structure/jigsaw blocks, portals, protected dungeon mechanisms such as trial spawners/vaults, reinforced deepslate, live piston parts and other explicitly unsafe mechanics remain in place. Paired doors/beds, double chests, fluids/waterlogged states, gravity blocks and unsupported coupled mechanics are rejected.

Single vanilla chests, barrels, shulker boxes, furnaces, blast furnaces, smokers, hoppers, dispensers, droppers and brewing stands have storage support, together with the Creative-only ordinary spawner exception above. Their block state, complete supported block-entity NBT, item components and contents are saved together. During the lift only documented vanilla timer counters may tick; item/configuration changes still cancel. The actual capture-time snapshot includes the full live timer values. Open menus, unopened loot tables, locked inventories, additional NeoForge attachments and unknown persistent block-entity data reject acquisition. There is no generic unsafe NBT-copy option for arbitrary modded block entities. A dedicated verified adapter is needed before supporting them. Modded static blocks made from supported vanilla base classes can use server ID/tag allowances; unknown custom mechanics fail closed even when an allow selector matches.

## Durable custody and recovery

One non-item custody token belongs to one player UUID. It is never represented by a droppable block or container item, so item duplication, death drops and disconnected player inventory cannot create another usable copy. Disconnect and death cancel only an unfinished pickup; a successfully carried block remains in custody across login and dimension changes.

The world has an NBT journal at `data/carryeverything-block-custody.dat`. Each change is written to a temporary file, forced to storage, then atomically renamed. A filesystem without atomic replacement refuses acquisition. Source removal cannot begin before its PREPARED snapshot is committed. The implementation flushes the source chunk cache before the HELD commit, and the destination chunk cache before releasing custody. This intentionally conservative save barrier can cost server time; it must be profiled before increasing acquisition frequency. An I/O error or unexpected callback preserves the recovery record and prevents another copy being placed.

Use `/carry block status` to see the token and original/destination locations. Use `/carry block recover` after a restart or interrupted transaction. Recovery requires the recorded chunks to be loaded; it does not load unexplored chunks on demand. A matching durable placement receipt on a supported block entity proves that placement already succeeded and retires the pending token. If the original source is empty and no conflicting placement exists, custody resumes. If a source/destination is occupied without conclusive evidence, recovery stays locked and reports the token. No snapshot is silently overwritten or discarded. An administrator must inspect the journal and the named world locations together before repairing an ambiguous case; a permissive “give duplicate” command is deliberately absent.

Plain blocks cannot store a block-entity placement receipt. An interruption after an ordinary block appears but before the journal retires can therefore require administrator reconciliation. Raw operating-system power loss, storage hardware dishonesty, third-party mutations during save, unknown mixins and manual world-file edits are outside the tested guarantee. The journal retains evidence and refuses automatic duplication in ambiguous states.

## Validation boundaries

Unit tests cover slow-block timing, mandatory warmup and invalid mining-progress rejection. Hosted gameplay tests must separately prove real packet entry, chest contents, protected-event cancellation, denied placement, bedrock rejection, and no instant obsidian lifting. No local builds or live-world installations are used. The exact claim mod and modded inventory implementations in Cobblemon Unyielding require their own integration fixtures before they can be described as supported.
