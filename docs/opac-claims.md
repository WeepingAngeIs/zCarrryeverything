# Open Parties and Claims integration

Carry Everything has an optional public-API adapter for Open Parties and Claims (OPAC). The mod remains standalone: OPAC is not bundled or required. A loaded OPAC version whose public API cannot be verified causes carry permission checks to fail closed.

## Permission rules

The bridge checks OPAC's full chunk access for the actual actor, dimension and chunk. A public interaction exception for a container does not by itself authorize moving that container and its inventory. Pickup also checks the public block-interaction API for breaking and ordinary use; placement checks the placement API. Entity pickup checks the actual target through the entity-interaction API. Normal NeoForge interaction, break and placement protections still run.

The bridge never enables administrator/moderator mode, grants a protection pass, changes party membership, or changes a claim option. It observes existing OPAC decisions. The read-only diagnostic record includes actual claim owner, full access, administrator mode and moderator mode so hosted tests can prove both allowed and denied cases without a hidden bypass.

OPAC's chunk-access API accepts an explicit dimension. Whole-tree portal preflight requires full access for **each actual traveler at both its source and destination**, using that public API. A passenger or mob does not inherit the root player's claim rights. The ordinary NeoForge travel events still run, but they are not a replacement for this check: OPAC protects normal portal use in `Entity.handlePortal`, which a directly transferred passenger does not execute. Its normal chunk-entry handler also skips the first cross-dimension section transition.

The full-access rule is deliberately conservative. It can refuse a public-portal exception or an owned mob when only a more specific OPAC exception would permit the trip. The bridge does not infer mob ownership, spoof an actor's world, or call OPAC's internal portal implementation. Providers without a verified two-endpoint travel API, including the current FTB bridge, continue to deny tree transfers. API failures and targetless entity-interaction queries cannot approve travel.

The house scanner requires an actual claim and edit permission, in addition to independently verified player-placement provenance. Wilderness permission is not proof of a house or claim.

## Source and validation boundary

Public API source inspected at [OPAC commit 937cfb4083fcd79302fbe58f5da0c6a449bb4c41](https://github.com/thexaero/open-parties-and-claims/tree/937cfb4083fcd79302fbe58f5da0c6a449bb4c41), on the Minecraft 1.21.1 branch:

- `OpenPACServerAPI.get(MinecraftServer)`
- `IChunkProtectionAPI.hasChunkAccess(Entity, ResourceLocation, int, int)`
- `onBlockInteraction`, `onEntityPlaceBlock`, `onEntityInteraction`
- `IServerClaimsManagerAPI.get(ResourceLocation, BlockPos)`
- `ServerPlayerDataAPI.from(ServerPlayer)`

The portal audit also reviewed the upstream [portal entry mixin](https://github.com/thexaero/open-parties-and-claims/blob/937cfb4083fcd79302fbe58f5da0c6a449bb4c41/Common/src/main/java/xaero/pac/common/mixin/MixinEntity.java), [portal and full-access implementation](https://github.com/thexaero/open-parties-and-claims/blob/937cfb4083fcd79302fbe58f5da0c6a449bb4c41/Common/src/main/java/xaero/pac/common/server/claims/protection/ChunkProtection.java), and [chunk-entry event handling](https://github.com/thexaero/open-parties-and-claims/blob/937cfb4083fcd79302fbe58f5da0c6a449bb4c41/Common/src/main/java/xaero/pac/common/event/CommonEvents.java). These source checks identified the need for a source permission check on every passenger. They are not runtime proof of the corrected portal path; that requires an Actions run including the correction and a source-denied-passenger regression.

The optional `opacTest` profile resolves the actual NeoForge 1.21.1 OPAC JAR. Consult the hosted run and its reports for observed results. Source inspection alone does not establish compatibility with a server's complete modpack, custom claim groups, or unknown addons.
