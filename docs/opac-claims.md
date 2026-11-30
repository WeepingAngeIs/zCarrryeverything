# Open Parties and Claims integration

Carry Everything has an optional public-API adapter for Open Parties and Claims (OPAC). The mod remains standalone: OPAC is not bundled or required. A loaded OPAC version whose public API cannot be verified causes carry permission checks to fail closed.

## Permission rules

The bridge checks OPAC's full chunk access for the actual actor, dimension and chunk. A public interaction exception for a container does not by itself authorize moving that container and its inventory. Pickup also checks the public block-interaction API for breaking and ordinary use; placement checks the placement API. Entity pickup checks the actual target through the entity-interaction API. Normal NeoForge interaction, break and placement protections still run.

The bridge never enables administrator/moderator mode, grants a protection pass, changes party membership, or changes a claim option. It observes existing OPAC decisions. The read-only diagnostic record includes actual claim owner, full access, administrator mode and moderator mode so hosted tests can prove both allowed and denied cases without a hidden bypass.

Unlike the current FTB bridge, OPAC's chunk-access API accepts the destination dimension explicitly. Whole-tree portal landing preflight therefore can check OPAC destination access. Native travel protections still run separately for every member before and during transfer.

The house scanner requires an actual claim and edit permission, in addition to independently verified player-placement provenance. Wilderness permission is not proof of a house or claim.

## Source and validation boundary

Public API source inspected at [OPAC commit 937cfb4083fcd79302fbe58f5da0c6a449bb4c41](https://github.com/thexaero/open-parties-and-claims/tree/937cfb4083fcd79302fbe58f5da0c6a449bb4c41), on the Minecraft 1.21.1 branch:

- `OpenPACServerAPI.get(MinecraftServer)`
- `IChunkProtectionAPI.hasChunkAccess(Entity, ResourceLocation, int, int)`
- `onBlockInteraction`, `onEntityPlaceBlock`, `onEntityInteraction`
- `IServerClaimsManagerAPI.get(ResourceLocation, BlockPos)`
- `ServerPlayerDataAPI.from(ServerPlayer)`

The optional `opacTest` profile resolves the actual NeoForge 1.21.1 OPAC JAR. Consult the hosted run and its reports for observed results. Source inspection alone does not establish compatibility with a server's complete modpack, custom claim groups, or unknown addons.
