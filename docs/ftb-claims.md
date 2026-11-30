# Optional FTB Chunks protection integration

## Scope and implementation

`FtbChunksAdapter` is a reflective bridge to the **public FTB Chunks 1.21.1 API**. It is optional; Carry Everything has no mandatory FTB dependency and bundles no FTB classes or JARs. Call `FtbChunksAdapter.tryRegister()` from common setup via `enqueueWork`. If FTB Chunks is absent, registration does nothing. If it is present but the API shape is incompatible, the existing unknown-provider gate continues to deny carrying.

The adapter delegates to `FTBChunksAPI.api().getManager().shouldPreventInteraction` with the actual server player, actual position, main hand and public `Protection` constants. Basic block removal/placement require both EDIT_BLOCK and INTERACT_BLOCK approval. Entity operations use INTERACT_ENTITY with the actual target, including FTB's entity-whitelist handling. The manager must report itself loaded; any API exception or unrecognized return value denies the action. The adapter never changes a claim, team membership, privacy mode, wilderness rule, fake-player rule, server configuration or admin bypass flag.

Delegating to the manager preserves the provider's own decisions for party membership, allies, public/private permissions, player permission overrides and already configured admin-bypass state. Ordinary NeoForge right-click, break and placement protections still run in addition to the adapter. The adapter does not infer that having a claim establishes block placement provenance.

## Explicit cross-dimension limitation

FTB's public `shouldPreventInteraction` resolves the dimension from `actor.level()`. It cannot safely authorize coordinates in another dimension before the player has travelled there. It also evaluates dimension-specific no-wilderness rules and player permission overrides through that actor context. Carry Everything therefore **denies a cross-dimension adapter query**; it does not temporarily teleport or spoof a player's level to pass a claim check.

The public `getChunk(ChunkDimPos)` and `ChunkTeamData.canPlayerUse` methods could check membership rights for an explicitly claimed destination, but they do not reproduce the complete unclaimed-destination policy. Until an appropriate complete-policy destination API is available and tested, whole-tree cross-dimension preflight with FTB Chunks remains unsupported and must report that limitation. Same-dimension source/destination checks for blocks and the later house prototype use the normal complete-policy API.

## Primary source pin

Reviewed FTB Chunks 1.21.1 commit: `1d40219adef434233f976bc9f71f53d549aad9eb`.

- [Public API and manager readiness](https://github.com/FTBTeam/FTB-Chunks/blob/1d40219adef434233f976bc9f71f53d549aad9eb/common/src/main/java/dev/ftb/mods/ftbchunks/api/FTBChunksAPI.java)
- [Public interaction check and bypass semantics](https://github.com/FTBTeam/FTB-Chunks/blob/1d40219adef434233f976bc9f71f53d549aad9eb/common/src/main/java/dev/ftb/mods/ftbchunks/api/ClaimedChunkManager.java)
- [Public action policies](https://github.com/FTBTeam/FTB-Chunks/blob/1d40219adef434233f976bc9f71f53d549aad9eb/common/src/main/java/dev/ftb/mods/ftbchunks/api/Protection.java)
- [Actual manager implementation, including wilderness and bypass rules](https://github.com/FTBTeam/FTB-Chunks/blob/1d40219adef434233f976bc9f71f53d549aad9eb/common/src/main/java/dev/ftb/mods/ftbchunks/data/ClaimedChunkManagerImpl.java)
- [Team privacy/member/ally handling](https://github.com/FTBTeam/FTB-Chunks/blob/1d40219adef434233f976bc9f71f53d549aad9eb/common/src/main/java/dev/ftb/mods/ftbchunks/data/ChunkTeamDataImpl.java)
- [NeoForge action-policy selection](https://github.com/FTBTeam/FTB-Chunks/blob/1d40219adef434233f976bc9f71f53d549aad9eb/neoforge/src/main/java/dev/ftb/mods/ftbchunks/neoforge/FTBChunksExpectedImpl.java)
- [Exact upstream dependency versions](https://github.com/FTBTeam/FTB-Chunks/blob/1d40219adef434233f976bc9f71f53d549aad9eb/gradle.properties)
- [Upstream NeoForge dependency coordinates](https://github.com/FTBTeam/FTB-Chunks/blob/1d40219adef434233f976bc9f71f53d549aad9eb/neoforge/build.gradle)
- [Upstream Maven repositories](https://github.com/FTBTeam/FTB-Chunks/blob/1d40219adef434233f976bc9f71f53d549aad9eb/build.gradle)
- [Upstream distribution license and dependency metadata](https://github.com/FTBTeam/FTB-Chunks/blob/1d40219adef434233f976bc9f71f53d549aad9eb/neoforge/src/main/resources/META-INF/neoforge.mods.toml)

## Hosted test dependencies

The pinned upstream build declares the following matching dependencies. Add them only to an optional hosted integration-test runtime; they are not bundled in Carry Everything's deliverable.

| Coordinate | Repository |
| --- | --- |
| `dev.ftb.mods:ftb-chunks-neoforge:2101.1.24` | `https://maven.ftb.dev/releases` |
| `dev.ftb.mods:ftb-library-neoforge:2101.1.39` | `https://maven.ftb.dev/releases` |
| `dev.ftb.mods:ftb-teams-neoforge:2101.1.9` | `https://maven.ftb.dev/releases` |
| `dev.architectury:architectury-neoforge:13.0.11` | `https://maven.architectury.dev/` |

The official FTB Maven index lists the Chunks 2101.1.24 release; Architectury's 13.0.11 POM/index is available. Direct FTB metadata downloads returned HTTP 403 in the authoring environment, so successful dependency resolution must be recorded by the hosted Actions run. Declared coordinates and source review alone are not runtime test evidence. FTB's artifacts retain their upstream license; the test setup does not redistribute them inside this mod.

## Required gameplay controls

Use a fresh hosted test world and real connected server players. Do not use an admin bypass or change protection defaults to obtain a passing result.

1. A claim owner can use `/ftbchunks claim` to claim their current chunk. `/ftbchunks info` verifies the claim. Test owner pickup/place and an unallied player's denied pickup with the original block and inventory unchanged.
2. Acquire a block outside the claim, then attempt to place it inside as an unallied player. Confirm the destination is unchanged and custody remains intact. Then return to an authorized location and place exactly once.
3. Test a denied entity pickup in the claim and an authorized owner interaction.
4. To test actual team rights, the owner creates a party with `/ftbteams party create CarryTest`, invites a connected player with `/ftbteams party invite PlayerName`, and that player joins with `/ftbteams party join CarryTest`. Alternatively use the normal `party allies add`/`remove` commands to test the default ALLIES policy and revocation. Verify both the newly allowed action and denial after revocation.
5. Check that a protected block and non-Creative spawner remain denied even for the claim owner. A claim cannot override Carry Everything's permanent exclusions or provenance requirement.

Source review establishes the API contract, not that this exact user's modpack uses FTB Chunks or that a particular hosted profile has passed. Final test reports must identify which controls actually ran and the exact dependency versions resolved.
