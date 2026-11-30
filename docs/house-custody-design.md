# Walking-house prototype: custody and integration contract

**Status: implemented prototype awaiting its hosted gameplay and restart gates.** Core carry passed its hosted network/restart gate before production house work began. This document describes the small opt-in prototype now being integrated in this repository and branch. The existing single-block service and claim adapters are the starting point; their successful tests do not establish house correctness. Consult the evidence report for the exact tests that have subsequently run.

The requested result is a visible structure above a walking carrier, with translated solid collision shapes and an interior in which another connected player can walk. It must eventually become real world blocks again. A display entity, preview, or teleport-only region move does not satisfy that result.

## Initial scope and bounds

| Rule | Initial prototype |
| --- | --- |
| Availability | Explicit server opt-in; disabled by default until the hosted prototype tests pass |
| Non-air cells | At most 64, with a lower configurable server limit |
| Bounding box | Default maximum 8 blocks per axis; hard implementation ceiling 16 per axis |
| Scan work | Bound visited cells and the frontier separately; stop before exceeding either limit or loading a chunk |
| Movement | Translation in one dimension; no rotation, portals, riding another carrier, or external teleport while bound |
| Mechanics while moving | Collision and rendering only; no block ticks, random ticks, inventories, menus, redstone, hoppers, spawning, fluids, or block interaction |
| Block entities | A subset of basic carry's vetted vanilla types, using exact stable block implementations; includes single chests, barrels, shulker boxes, furnace variants, hopper/dispenser/dropper/brewing stand and eligible ordinary Creative-only spawners |
| Data | At most 256 KiB per block entity, at most 4 MiB aggregate candidate data, with a bounded journal |
| Occupants | Explicit player participation plus the versioned house-client capability handshake; a generic NeoForge login is insufficient |
| Source footprint | Remains reserved by transaction markers until delivery or a verified return completes |

These are safety bounds, not a performance claim that a chunk-sized building works. Measure the initial 64-cell case before increasing any cap. A candidate within the numerical cap can still fail because its shapes, provenance, support, permissions, or movement clearance are unsupported.

The first prototype requires an unseated carrier. An active or unresolved house transaction prevents seating that carrier through every normal and indirect entry point. Starting a house move also requires root integration to reject conflicting block custody, Carry On ownership, and any carry arrangement the body code cannot move safely. This restriction closes indirect spawner transport before supporting nested house carriers.

## Selection and provenance

The root-owned scanner starts from the block the player identifies through the actual house control. It uses deterministic, bounded, six-neighbour traversal. It does not call a service, executable, or AI model.

Every accepted non-air source cell must satisfy all of the following:

1. The chunk is already loaded, and the position is inside the world border and build limits.
2. `ClaimProtection.hasAuthorizedClaim` proves that a supported, present provider recognizes an actual claim there and permits the actor's normal edit and interaction policies. Unclaimed land with generally permissive rules is insufficient.
3. `PlacementLedger.owner` returns the current actor's UUID for this exact block identity. Missing evidence, another player's placement, or a mismatched block-entity placement stamp is ambiguous.
4. The basic block safety floor and current allow/deny policy accept the state and implementation. Protected and immune blocks remain denied even in Creative.
5. The normal protection probes permit pickup at this cell. Checking only the seed or chunk owner is insufficient.

A claim proves authorization, not house membership or placement provenance. The initial scanner intentionally stops if its connected frontier meets another owner's block, unknown provenance, a protected/mechanic block, an unsupported coupling, an unloaded chunk, or a cap. It reports the first deterministic reason and the offending position. It must not quietly truncate that frontier and present the remainder as a complete house.

The preview shows the proposed cells, bounds, count, source claim check, spawner presence, approximate lift effort, and any blocking boundary. The player may correct the boundary or use a bounded manual selection. Manual selection still checks every selected non-air cell against the same provenance, claim, and safety rules; it cannot manufacture ownership or exempt protected blocks.

An ordinary house touching unknown natural ground may therefore need an explicit corrected/manual boundary. Existing builds without reliable recorded placements remain unsupported until a verified provenance import exists. The prototype does not provide a command that labels an arbitrary region as player-built.

The custody layer independently revalidates the selected positions. It accepts no client-supplied state, block-entity NBT, ownership stamp, claim flag, or authoritative list of snapshots.

## Reuse boundary with basic carry

| Existing component | Reuse | Boundary that must remain intact |
| --- | --- | --- |
| `BlockCarryService.blockDenial` | Shared source policy, supported implementation checks, menu/loot/lock checks, tool policy, and spawner validation | Does not prove provenance ownership for a house, claim membership, or bulk geometry |
| `BlockCarryService.immutableDenial` | Non-overridable protected/immune/unbreakable and unsupported-mechanic floor | An allow tag or Creative status never bypasses it |
| `BlockProtection.check` | Normal world/adventure/item rules, present claim adapters, synthetic right-click, custom carry event, and break/place permission probes | Each cell is checked separately; actual removal/placement hooks still run |
| `ClaimProtection.hasAuthorizedClaim` | Positive actual-claim evidence | Every selected cell must be checked; permissions alone do not establish membership |
| `PlacementLedger` | Current exact source owner and block-entity placement stamp | Preserve the verified original placer in the assembly record and destination ledger; moving does not invent authorship |
| Snapshot helpers currently private in `BlockCarryService` | Extract pure capture, stable warmup comparison, state decoding, size accounting, and coordinate relocation into `BlockMoveSnapshots` | No public raw-NBT restore or item conversion API |
| `BlockCustodyJournal` | Atomic temporary-file, force, rename, bounded decode, and explicit IO-failure approach | Keep single-block format and recovery policy separate from a multi-cell transaction |

The house service must not loop over 64 ordinary pickups. That service has one token per owner and commits one cell at a time; composing those calls cannot establish one assembly's custody or recovery state.

In particular, the existing single-block source-air reconciliation is **not** evidence that an interrupted house placement is safe to repeat. Bulk recovery requires the stronger per-cell witnesses below. Plain-block equality and empty space are not delivery receipts.

### Snapshot support

`BlockMoveSnapshots` is a narrow facade with an opaque server-side snapshot type. It may expose state, position, verified placer UUID, byte size, and a spawner flag for validation. Its NBT remains package-private within `block/**` and is copied defensively.

The initial snapshot set uses exact vanilla chest, barrel, shulker box, furnace variants, hopper, dispenser, dropper, brewing stand, and spawner block implementations, still subject to the existing safe block-entity codec and provenance rules. A trapped chest's redstone-specific subclass is outside this house subset. Plain structure cells use an exact stable-class allowlist: ordinary blocks, rotated pillars, slabs/stairs, glass/panes and glazed terracotta. A modded plain block still needs the ordinary server allow policy and one of these exact vetted base implementations. Broad block allow tags do not convert an unknown subclass or block entity into a safe implementation.

House selection additionally rejects random-ticking states and any pending block/fluid tick at the selected position. Pistons, rails, redstone mechanisms, growing/decaying terrain, unsupported coupled structures, waterlogging and fluids are not transported. Collision geometry extending outside its own cell and render types the body cannot display are also rejected. These checks intentionally make the first house prototype narrower than basic carry. Existing paired/double structures, loot-table or locked containers, viewers, unknown attachment/persistent data, and unknown modded block entities remain denied.

Preserve the complete final capture-time state and payload, including items and their components, spawner `SpawnData`/`SpawnPotentials`, and ordinary live timers. During the warmup, only the same documented vanilla timer fields may vary without invalidating the candidate. At delivery, coordinates and this mod's receipt/provenance metadata may change; inventory and mechanic payload must not be regenerated or normalized away.

While the structure moves, those block entities are dormant data in custody. The body never exposes them through a menu, item capability, block-entity instance, or spawned entity. Normal mechanics resume only when cells are restored as world blocks.

## Public API

The following types belong in `dev.anya.carryeverything.block.AssemblyCustodyService`. Positions and lists are immutable copies. These records contain no inventory or NBT.

```java
public enum AssemblyPhase {
    PREPARED, CAPTURING, HELD, PLACING, COMMITTED, RECOVERY
}

public record HouseBlock(BlockPos offset, BlockState state) {}

public record CandidateView(
    UUID candidateId, ResourceKey<Level> dimension,
    BlockPos sourceOrigin, BlockPos size, int blockCount,
    int estimatedPickupTicks, boolean containsSpawner,
    List<HouseBlock> cells
) {}

public record Preparation(
    BlockCarryService.Result result, Optional<CandidateView> candidate
) {}

public record CustodyView(
    UUID token, UUID owner, AssemblyPhase phase,
    ResourceKey<Level> dimension, BlockPos sourceOrigin,
    Optional<BlockPos> destinationOrigin, Vec3 lastSafeOrigin,
    BlockPos size, int blockCount, boolean containsSpawner,
    String recoveryReason
) {}

public record BodyView(
    UUID token, UUID owner, ResourceKey<Level> dimension,
    Vec3 origin, BlockPos size, boolean containsSpawner,
    List<HouseBlock> cells
) {}

public record Rules(
    boolean enabled, int maxBlocks, int maxAxis,
    int maxPickupTicks, int candidateLifetimeTicks
) {}

public static void configure(Rules rules, AssemblyBridge bridge);
public static Preparation prepare(
    ServerPlayer actor, BlockPos seed, Direction face,
    Collection<BlockPos> selected
);
public static BlockCarryService.Result beginCapture(
    ServerPlayer actor, UUID candidateId, Vec3 initialBodyOrigin
);
public static void cancelCapture(ServerPlayer actor);
public static void tick(MinecraftServer server);
public static BlockCarryService.Result place(
    ServerPlayer actor, UUID token, BlockPos destinationOrigin
);
public static BlockCarryService.Result recover(ServerPlayer actor, UUID token);
public static Optional<CustodyView> status(ServerPlayer actor);
public static Optional<BodyView> bodyView(MinecraftServer server, UUID token);
public static boolean hasCustody(ServerPlayer actor);
public static boolean hasSpawner(ServerPlayer actor);
public static String transportDenial(ServerPlayer actor, UUID token);
public static BlockCarryService.Result recordSafePose(
    ServerPlayer actor, UUID token, Vec3 origin
);
public static BlockCarryService.Result park(ServerPlayer actor);
public static void onLogout(ServerPlayer actor);
public static void onDeath(ServerPlayer actor);
public static void onServerStopping(MinecraftServer server);
```

`prepare` is non-destructive. The returned candidate ID is unpredictable, owner-bound, server-held, single-use, and short-lived. It identifies the server's snapshot/proof set, not a client-authored selection. `beginCapture` starts an interruptible effort period and repeats all relevant checks before taking custody. `place` is allowed only for a reconciled `HELD` token owned by the current actor. A body UUID is never accepted as placement authority.

`hasCustody` includes warmup, ambiguous, offline, and partially committed entries; journal read failure denies new incompatible actions. `hasSpawner` likewise fails closed on an unreadable record. `bodyView` exposes state/shape authentication only for `HELD`, including a frozen disk-loaded entry before explicit recovery. This read-only view never grants movement or placement authority, and it never supplies a complete house from a partial `PLACING` transaction. Status still exposes that transaction's token and recovery reason. `park` retains custody, disables the live session, persists its pose and invokes safe suspension; `recover` rechecks witnesses and current eligibility before publishing a new live session.

### Required integration bridge

The service is disabled without a root-owned bridge. Its failure default is denial. The bridge does not get NBT and cannot commit or restore blocks.

```java
public interface AssemblyBridge {
    String carrierDenial(ServerPlayer actor);
    String captureDenial(ServerPlayer actor, CandidateView candidate,
                         Vec3 initialBodyOrigin);
    void beforeSourceMutation(MinecraftServer server, UUID token);
    String placementDenial(ServerPlayer actor, BodyView body,
                           BlockPos destinationOrigin);
    String poseDenial(ServerPlayer actor, BodyView body, Vec3 proposedOrigin);
    void publish(BodyView body);
    void suspend(MinecraftServer server, UUID token, String reason);
    void worldPlaced(MinecraftServer server, UUID token,
                     BlockPos destinationOrigin);
    void retire(MinecraftServer server, UUID token);
}
```

The root bridge owns carry-tree conflicts, consent and client capability, source occupants, the lift path, placement occupants, current body revision, safe parking/ejection, and body lifecycle. `captureDenial` preflights the translation from source to the proposed overhead position before source mutation. After `PREPARED` is durable, `beforeSourceMutation` saves each participant's proven ground fallback into player data and flushes that data before any source cell changes; callback failure leaves a source-intact `PREPARED` record. `placementDenial` checks the body's occupants and every destination shape before world mutation and freezes the accepted body. `poseDenial` verifies an engine-produced safe translation; it is not permission for a client to pick a new position.

`publish` realizes exactly one token-bound collision/render body after `HELD` is durable. Duplicate serialized body entities are discarded by token. A loaded body starts frozen until reconciliation. `suspend` freezes the existing solid floor and safely grounds/ejects occupants where possible; if capture failed before a body existed, it uses the saved source fallback plan. If no safe ejection exists, it must keep a recovery-only solid floor rather than remove support beneath players. It never grants placement authority. `worldPlaced` moves or releases occupants against the verified real-block destination. `retire` removes the old view after the occupants have a safe support path. Both completion callbacks are idempotent so a committed cleanup can resume.

The engine's proposed surface is `initialize(token, owner, cells, origin)`, `frozen()/setFrozen`, `planTranslation(delta)` returning an immutable revision-bound `MovePlan`, and `commitTranslation(plan)` that rechecks revision and occupants. `HouseCollisions.intersects(level, box, ignoredToken)` and `supports(entity)` provide actual shape checks. The root owns the final shared movement record so collision code and custody do not develop incompatible contracts.

## Pickup effort and final preflight

The selected building is not an instant way to remove fortifications. Calculate effort as the sum of the cells' normal break work under the current main-hand tool, with the existing minimum pickup delay for each cell. Hard blocks still need an effective, normally eligible tool. An obsidian cell contributes its normal obsidian work. An eligible Creative-only spawner uses the explicit Creative spawner rule rather than pretending Survival can harvest it.

During this bulk warmup, the actor stays within the same movement tolerance, dimension, seed reach/aim, tool identity, and control mode. All cells retain their original state, stable payload, verified placer, loaded state, claim authorization, and safety eligibility. Permission or selection changes cancel before removal. Bound work per tick and profile the cost of repeated permission checks; if a server provider cannot support bounded checks reliably, fail closed instead of skipping cells.

Require enough tool durability for the conservative normal per-cell cost before capture, and charge normal tool use once for each successfully captured cell. Recovery does not charge a second time and cannot reset pickup effort into instant repeated lifting. Unverified custom tool side effects require separate review. If the sum exceeds the configured pickup time limit, explain that the candidate/tool cannot be lifted within the limit.

Immediately before the journal's destructive phase, recheck every source and all occupants. Capture the final complete payload then. Record the original verified placer UUID per cell, and revalidate that it is still the actor for this initial prototype. Do not substitute current claim ownership for that proof.

## Transaction and reservation model

`AssemblyCustodyJournal` is a separate bounded, versioned file. Each owner has at most one active or unresolved assembly. Each assembly owns a random transaction token and deterministic ordered cells; each cell has a distinct random receipt UUID. The internal record stores source and destination positions, original placer, exact state/NBT, reservation identity, per-cell progress, and recovery notes. Body serialization never stores another placeable copy.

The proposed marker block entity stores only token, cell index/receipt, source-or-destination role, and format version. It has no inventory payload and has **empty movement collision**. The old source roof and walls must not trap occupants during the initial lift. Mutation protection is separate from collision: reservation markers are immutable under normal mining, pickup, piston movement, explosion, fluid replacement, and placement. Root's normal `Level.setBlock` integration must deny command or mod replacement of a reserved position unless the call is inside the narrowly scoped, matching custody operation. A broad thread flag that permits arbitrary neighbouring mutation is insufficient.

All marker operations verify token, role, cell, dimension, and exact position. A similar-looking block or another transaction's marker is not a witness. Marker creation/removal is internal to the journaled move and never relaxes the original source/destination claim checks. The ordinary carry service and house scanner must reject reservation markers themselves.

### Capture ordering

1. Complete all-cell policy, provenance, effort, shape, occupant, and permission checks.
2. Persist `PREPARED` with every final snapshot and original placer before destructive mutation. A failed journal write leaves world blocks untouched.
3. Persist the participants' verified fallback ground positions through `beforeSourceMutation`, then persist `CAPTURING`; remove each approved source through its normal removal hook without inventory drops and replace it with this cell's source reservation marker. Unexpected callback mutation stops the operation and locks custody.
4. Verify every source marker and flush affected source chunks. Only then commit `HELD` and publish the token's body initially at the source origin. The engine recomputes the lift against the real non-colliding markers and moves the body and participating occupants to the overhead pose. Its pre-destructive pure lift plan may ignore only the exact validated selected source cells; ordinary movement has no source-ignore mask.
5. Forget source provenance only once that cell is positively captured. A proven in-process rollback restores the previously verified placer, never a guessed actor/claim owner.

A crash between source removal and marker placement is an ambiguous gap. The preserved payload remains locked; AIR does not authorize recreating it elsewhere. A restart does not infer all-cell capture from a phase string alone. Markers are not a support floor. If the post-capture lift cannot commit, retain the parked solid body and custody until occupants can be grounded safely; do not discard their floor.

### Placement ordering

1. Require a reconciled `HELD` token, present eligible actor, unchanged dimension, current spawner eligibility, and a frozen/preflighted body.
2. Check every intended world cell and the enclosing interior for existing blocks, fluids, occupants, border/build limits, loaded chunks, and permission. The prototype accepts only the stable implementation subset; any state whose ordinary survival check still requires a missing destination support is rejected. It does not synthesize unverified coupled structures or neighbour mechanics.
3. Persist `PLACING` with the exact destination and cell progress before placing reservation markers or real blocks. Reserve only already-authorized, empty cells; do not overwrite an existing destination occupant/block.
4. For each still-owned destination marker, install its saved state with an empty block entity and run real placement protection hooks before transferring the saved payload. Only after those hooks permit the unchanged cell is the exact payload restored and verified, then its cell receipt and original placer are recorded. If a hook changes the cell unexpectedly, lock that cell and stop. A clean veto can undo only the verified still-empty temporary cell.
5. Save affected destination chunks before recording delivery in the journal. A cell's durable journal delivery receipt is never recorded before its successful world save barrier. For plain blocks, this journal receipt is required because there is no block-entity field in which to retain a receipt.
6. When every cell has a conclusive delivered witness, persist `COMMITTED`, release occupants against the real structure, and retire the body. Clean source markers and obsolete destination reservations as a resumable cleanup phase. Only then retire the remaining payload/tombstone.

The source marker is not permission to recreate a delivered destination cell. Once a delivery receipt exists, the real destination is authoritative even if somebody later changes its inventory or mines it. Replenishing from the old snapshot would duplicate extracted items.

### Witness matrix after interruption

| Observed evidence | Allowed recovery action |
| --- | --- |
| Matching source marker for a captured cell; no placement begun | Keep its snapshot in custody; after all-cell reconciliation and current eligibility, allow the complete `HELD` body or a verified return to its source |
| Matching destination marker for this token and cell during `PLACING` | May finish **that cell only**, after current destination permission and clearance checks |
| Matching delivered block-entity receipt | Mark that cell delivered; never overwrite its current contents with the old snapshot |
| Durable journal delivery receipt for that cell | Treat it as already delivered; do not recreate it if the current state is air or different |
| Identical-looking plain block without a delivery receipt | Ambiguous; quarantine, do not treat equality as proof of delivery or undelivery |
| Air where a destination marker was expected | Ambiguous; quarantine, do not reconstruct the missing cell |
| Wrong marker, missing source proof, unknown occupied position, invalid journal, or failed IO | Lock the transaction and explain the token/positions requiring review |

A normal failure that occurs before any real destination cell is installed can remove only verified markers, save that cleanup, and return to `HELD`. Once a destination has been partly delivered, recovery finishes only positively reserved remaining cells. It must not reconstruct the full moving body or offer placement elsewhere.

For a controlled late protection veto, cells positively installed during this live operation are flushed to world storage before their journal delivery bits are committed. That preserves a proof for plain cells as well as block entities. A restart can then finish the still-reserved cells without replenishing a chest from which somebody already removed items. Placed block entities use only the existing `carryeverything:placement_receipt` key, containing that cell's UUID, and the existing `carryeverything.placement_stamp`; no additional inventory metadata is introduced.

This provides conservative exactly-once custody, not a claim of globally atomic Minecraft chunk files and journal writes across power loss. Normal save/restart and deliberate process interruption need hosted tests. A filesystem failure, world rollback, bypassing mod, or administrative edit that destroys witnesses can require manual review. Keep the unresolved payload and a clear status/recovery path; do not add a convenience command that guesses and spawns another house.

## Spawner checks across the same JAR

An assembly containing a spawner sets an immutable journal-level `containsSpawner` flag derived from validated snapshots. It is never accepted from a client or renderer.

The exact vanilla block and exact `SpawnerBlockEntity` implementation must pass the existing ordinary player-placed provenance check, the stricter house actor-ownership proof, claims, normal protections, and immutable protected tags. Creative status never overrides a dungeon/mechanic/protected marker. Unknown modded spawners remain unsupported.

Check actual `ServerPlayer.isCreative()` during preparation, warmup, capture, every movement authorization, placement, recovery, and rejoin reconciliation. A mode switch parks and locks custody; it does not drop an item, delete the payload, or allow another Survival carrier to move it. Root's attachment policy must reject any attempt to seat an owner with active or unresolved house custody. Reject portal/external teleport of a bound house carrier before movement. Root and service must both enforce these rules so a command, body callback, or old network packet cannot provide an indirect route.

## Lifecycle and recovery controls

Logout/death cancels an uncommitted warmup. Once capture is committed, the journal retains custody; the body is frozen at its last verified safe pose and occupants are grounded through the normal unobtrusive recovery path. No automatic item drop is created. Restart recreates only reconciled `HELD` views, initially frozen, and never silently restores inventory into an ambiguous world position.

The first verified lift pose is checkpointed immediately; subsequent verified movement poses are checkpointed at most 20 ticks apart and on parking/shutdown. A disk-loaded floor is frozen, and saved player positions are never presumed safe simply because a body record exists. Player fallback data is persisted before source mutation, so interrupted capture can ground participants independently of a successful body publication.

`/carry house status` should report token, phase, source/destination, unresolved cells, and the exact next action. `/carry house recover` may reconcile positive witnesses and resume a permitted incomplete operation. It cannot overwrite unknown cells, disregard a new claim owner, convert locked custody to an item, or restore an already delivered inventory. The recovery report must distinguish an unloaded chunk from an actual missing marker, and must not force-load an unbounded region.

## File and responsibility split

| Owner | Files/responsibility |
| --- | --- |
| Block/custody agent | `block/BlockMoveSnapshots.java`, `block/AssemblyCustodyService.java`, `block/AssemblyCustodyJournal.java`, `block/CustodyReservations.java`, marker block/entity implementation and its narrow mutation API; this document |
| Root | `house/**` scanner/preview/control/provenance integration, registration/config/commands/network capability handshake, normal entry-point and seat/spawner gates, `Level.setBlock` reservation guard, bridge implementation |
| Carry engine | House collision/render body, translated shapes, occupant support and revision-bound movement plans, safe parking/ejection integration; no block payload or journal mutation |
| Requirements/test agent | Hosted real entry-point, two-player, claim, restart/interruption, and evidence/profile fixtures; label protocol clients and rendered clients accurately |

Pure snapshot helper extraction must preserve the single-block behaviour and format. Do not broaden supported types or alter existing recovery inference as a side effect of implementing the house service.

## Hosted acceptance evidence before calling the prototype functional

1. Two connected compatible clients: one carries a small eligible assembly; the other remains inside, walks across its moving floor, and collides with its moving walls. Include the overhead visual and normal clearance stops.
2. Actual authorized-claim seed and per-cell policy: owner-positive, unallied-negative, unclaimed-negative, changed permission during warmup, other-owner/unknown provenance, and a corrected/manual boundary that still rejects an unsafe selected cell.
3. Real entry-point pickup and placement of a supported inventory with a distinctive payload; compare state and inventory once at source, custody, and destination. Include a normal denied-placement retry that preserves custody.
4. Creative ordinary vanilla spawner through the house path with distinctive data, plus Survival preparation/capture/movement/placement/recovery and mode-switch negatives. Protected/unknown spawners stay in place.
5. Plain-block and block-entity interruption cases at prepared/capturing/held/placing/committed boundaries. Verify matching-marker completion, already-real receipt consumption, and quarantine of deliberately unmarked AIR. Never count a kept snapshot alone as a successful recovery.
6. Logout, carrier death, server restart, blocked placement, occupied destination, partial callback failure, and rejoin: occupants end on verified supports and no stale full body becomes another placeable house.
7. Profile tick time for the body and occupants separately from scan, repeated permission checks, capture/placement, and forced world/journal saves. Report actual block count, dimensions, collision shapes, players, hardware/runner, sample duration, and timing distribution.

A passing core 100-entity stress test is not a house benchmark and is not evidence for 100 connected players. A passing protocol-client claim test is not visual or movable-collision proof. Future chunk-scale limits remain future work until the corresponding test and profile exist.
