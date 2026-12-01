# Open Parties and Claims integration

Carry Everything has an optional public-API adapter for Open Parties and Claims (OPAC). The mod remains standalone: OPAC is not bundled or required. A loaded OPAC version whose public API cannot be verified causes carry permission checks to fail closed.

## Permission rules

The bridge checks OPAC's full chunk access for the actual actor, dimension and chunk. A public interaction exception for a container does not by itself authorize moving that container and its inventory. Pickup also checks the public block-interaction API for breaking and ordinary use; placement checks the placement API. Entity pickup checks the actual target through the entity-interaction API. Normal NeoForge interaction, break and placement protections still run.

The bridge never enables administrator/moderator mode, grants a protection pass, changes party membership, or changes a claim option. It observes existing OPAC decisions. The read-only diagnostic record includes actual claim owner, full access, administrator mode and moderator mode so hosted tests can prove both allowed and denied cases without a hidden bypass.

OPAC's chunk-access API accepts an explicit dimension. Whole-tree portal preflight requires full access for **each actual traveler at both its source and destination**, using that public API. A passenger or mob does not inherit the root player's claim rights. The ordinary NeoForge travel events still run, but they are not a replacement for this check: OPAC protects normal portal use in `Entity.handlePortal`, which a directly transferred passenger does not execute. Its normal chunk-entry handler also skips the first cross-dimension section transition.

The full-access rule is deliberately conservative. It can refuse a public-portal exception or an owned mob when only a more specific OPAC exception would permit the trip. The bridge does not infer mob ownership, spoof an actor's world, or call OPAC's internal portal implementation. Providers without a verified two-endpoint travel API, including the current FTB bridge, continue to deny tree transfers. API failures and targetless entity-interaction queries cannot approve travel.

The house scanner requires an actual claim and edit permission, in addition to independently verified player-placement provenance. Wilderness permission is not proof of a house or claim.

## Source and validation boundary

The requested rebuild baseline is **Minecraft 1.21.1, NeoForge 21.1.249, Java 21 and OPAC 0.33.0**. The combined compatibility profile also loads Carry On 2.2.6. Results produced with OPAC 0.34.1 remain historical evidence for that earlier baseline.

The OPAC dependency is pinned to its official [NeoForge 1.21.1 release, version ID `yWmXD7GW`](https://modrinth.com/mod/open-parties-and-claims/version/yWmXD7GW), using Maven coordinate `maven.modrinth:gF3BGWvG:yWmXD7GW`. The [published version metadata](https://api.modrinth.com/v2/version/yWmXD7GW) identifies the runtime and matching source archive. Both downloaded archives were checked against the published SHA-1 and SHA-512 values; the SHA-256 values below identify the exact inspected bytes.

| Artifact | Bytes | SHA-256 |
| --- | ---: | --- |
| [open-parties-and-claims-neoforge-1.21.1-0.33.0.jar](https://cdn.modrinth.com/data/gF3BGWvG/versions/yWmXD7GW/open-parties-and-claims-neoforge-1.21.1-0.33.0.jar) | 1,903,256 | `77eadbbb7cbd7298d9a99070ebde552b765dd91bdad5054c9f845a17d2931765` |
| [open-parties-and-claims-neoforge-1.21.1-0.33.0-sources.jar](https://cdn.modrinth.com/data/gF3BGWvG/versions/yWmXD7GW/open-parties-and-claims-neoforge-1.21.1-0.33.0-sources.jar) | 1,234,262 | `baa46746f3869ff344b0fb51da31b9b3917756b5428ce44a0ae18a6780fe7191` |

The runtime descriptor declares mod version `0.33.0`, Minecraft range `[1.21, 1.21.1]` and NeoForge range `[21.0.0-beta, 21.2)`. The manifest records Java 21 and Minecraft 1.21.1. NeoForge 21.1.249 falls within the declared range; this metadata is a dependency compatibility check, not evidence that gameplay has passed.

### Released API inspection

The audit used the **exact published 0.33.0 source archive above** as its source pin. The previously inspected [Git commit 937cfb4083fcd79302fbe58f5da0c6a449bb4c41](https://github.com/thexaero/open-parties-and-claims/tree/937cfb4083fcd79302fbe58f5da0c6a449bb4c41) remains a historical reference, not the source identity for this release audit.

Every method reflected by the existing adapter is present with the required public signature:

- `OpenPACServerAPI.get(MinecraftServer)`, `getChunkProtection()` and `getServerClaimsManager()`.
- `IChunkProtectionAPI.hasChunkAccess(Entity, ResourceLocation, int, int)`, which queries the supplied dimension and chunk and retains coordinate-aware access overrides.
- `onBlockInteraction(Entity, InteractionHand, ItemStack, ServerLevel, BlockPos, Direction, boolean, boolean, boolean)`. The final flags are `breaking`, `messages` and `targetExceptions`; `true` means protection denies the interaction.
- `onEntityPlaceBlock(Entity, ServerLevel, BlockPos)`, with `true` likewise meaning placement is protected.
- `onEntityInteraction(Entity, Entity, Entity, ItemStack, InteractionHand, boolean, boolean, boolean)`. Its final flags are `attack`, `messages` and `targetExceptions`; `true` means denial.
- `IServerClaimsManagerAPI.get(ResourceLocation, BlockPos)` and `IPlayerChunkClaimAPI.getPlayerId()`.
- `ServerPlayerDataAPI.from(ServerPlayer)`, `isClaimsAdminMode()` and `isClaimsModeratorMode()`.

The released `ChunkProtection` implementation retains the existing full-access semantics: claim owners, configured full-access groups and authorized modes are evaluated by OPAC itself. The adapter still requires full access before the narrower block/entity checks, accepts only an explicit allowed result, and refuses API errors. No reflection fallback, policy change or claim bypass was needed for 0.33.0.

The same archive's `MixinEntity`, `ServerCore`, `ChunkProtection` and `CommonEvents` confirm the portal boundary described above. OPAC checks ordinary Nether portal use inside `Entity.handlePortal`; its first section transition into another dimension does not independently enforce chunk-entry protection. Carry Everything must therefore keep its explicit access checks for every actual traveler at both endpoints. Full access remains a conservative sufficient condition for OPAC's portal policy. Creative spawner rules, actual-claim requirements for houses, placement provenance, loaded-chunk checks and ordinary break/place events remain separate requirements.

### Harness compatibility and runtime gate

The released command implementations support the existing test entry points: `/oclaims claim`, `/oclaims unclaim`, `/oparties create`, `/oparties member invite`, `/oparties join` using the latest invitation, and `/oparties leave`. The NeoForge packet handler registers its channel as optional and checks `hasChannel` before sending player payloads, preserving the existing protocol-client claim-test approach. This source observation does not establish GUI coverage.

The rebuild must verify the actual loaded 0.33.0 artifact and its hash under NeoForge 21.1.249, including the combined Carry On runtime. Its hosted evidence must retain the owner/stranger source controls, denied destination with intact custody, Creative spawner positive and protection-negative controls, each passenger's portal permission, and native house source/destination/party checks. Packaged-JAR loading and observed runtime versions distinguish the rebuilt baseline from development-class or dependency-label checks.

No local build, server or game was launched for this source audit. Consult the new hosted run and its reports for actual outcomes. Source inspection alone does not establish compatibility with a complete modpack, custom claim groups, or unknown addons.
