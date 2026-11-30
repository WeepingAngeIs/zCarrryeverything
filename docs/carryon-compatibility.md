# Carry On coexistence

## Target and evidence

Carry Everything is standalone. The optional adapter targets Carry On **2.2.6 for Minecraft 1.21.1 NeoForge**. This is a source-audited compatibility target, not a claim that every Carry On build has been tested.

The upstream source audit is pinned to `Tschipp/CarryOn` commit `9f1cf66c8fe4c4192f62b0b15da30b5f6e845f9a` on its `1.21.1` branch. The pinned [project properties](https://github.com/Tschipp/CarryOn/blob/9f1cf66c8fe4c4192f62b0b15da30b5f6e845f9a/gradle.properties) identify the Minecraft version and mod version. No Carry On source or binary is bundled in Carry Everything.

At the time this adapter was authored, its evidence consisted of source inspection only. A successful compile without Carry On does not establish runtime compatibility. Hosted evidence must explicitly identify whether the real Carry On dependency was present and whether the interaction cases below passed.

## Why the glove prevents a second pickup

Upstream [`PickupHandler.canCarryGeneral`](https://github.com/Tschipp/CarryOn/blob/9f1cf66c8fe4c4192f62b0b15da30b5f6e845f9a/Common/src/main/java/tschipp/carryon/common/carry/PickupHandler.java) requires both hands to be empty, Carry On's carry key to be pressed, and no existing Carry On cargo. Holding the Carry Everything glove in either hand prevents that new-pickup path.

That check alone does not cover existing Carry On cargo. Its [NeoForge interaction handlers](https://github.com/Tschipp/CarryOn/blob/9f1cf66c8fe4c4192f62b0b15da30b5f6e845f9a/NeoForge/src/main/java/tschipp/carryon/events/CommonEvents.java) run at HIGH priority and have separate placement/stacking paths. [`PlacementHandler.tryStackEntity`](https://github.com/Tschipp/CarryOn/blob/9f1cf66c8fe4c4192f62b0b15da30b5f6e845f9a/Common/src/main/java/tschipp/carryon/common/carry/PlacementHandler.java) does not expose a separate cancellable stacking event.

## Adapter behavior

- A player must put down Carry On cargo before starting Carry Everything cargo or joining its carry tree.
- Carry On cannot pick up an actor or target that belongs to a Carry Everything tree or has its block in Carry Everything custody.
- Carry On cannot stack its cargo onto an entity in a Carry Everything tree.
- A player can put the glove away and use Carry On's ordinary ground placement to finish an existing Carry On carry.
- Cancelled interaction events stay cancelled. The adapter does not remove claims, bypass protections, transfer another mod's saved cargo, or rewrite Carry On configuration.

`CarryOnCompat.register` registers the exact reflected [Carry On `EntityPickupEvent`](https://github.com/Tschipp/CarryOn/blob/9f1cf66c8fe4c4192f62b0b15da30b5f6e845f9a/NeoForge/src/main/java/tschipp/carryon/events/EntityPickupEvent.java), whose public fields are `player` and `target`. Narrow HIGHEST-priority entity/block interaction listeners cover the separate stacking path before Carry On's HIGH-priority handlers. There is no listener for the base `Event` class.

The reflected data API is [`CarryOnDataManager.getCarryData(Player)`](https://github.com/Tschipp/CarryOn/blob/9f1cf66c8fe4c4192f62b0b15da30b5f6e845f9a/Common/src/main/java/tschipp/carryon/common/carry/CarryOnDataManager.java), then [`CarryOnData.isCarrying()` and `isKeyPressed()`](https://github.com/Tschipp/CarryOn/blob/9f1cf66c8fe4c4192f62b0b15da30b5f6e845f9a/Common/src/main/java/tschipp/carryon/common/carry/CarryOnData.java). These are common/server APIs; the adapter loads no Carry On client classes and adds no mandatory dependency.

If Carry On is present but these signatures cannot be verified, new mixed Carry Everything operations are refused with an action-bar explanation and a server log entry. Existing unrelated Carry On gameplay is left available where it can be identified safely. The user-facing recovery is to put down existing cargo and use one carrying system until the adapter is updated. Unknown signatures are not silently treated as permission.

## Real dependency for a hosted compatibility run

The author's [Modrinth release page](https://modrinth.com/mod/carry-on/version/PV8oLZ1q) identifies the NeoForge 1.21.1 release and supplies:

- Repository: `https://api.modrinth.com/maven`
- Coordinates: `maven.modrinth:joEfVgkn:PV8oLZ1q`
- Version API: `https://api.modrinth.com/v2/version/PV8oLZ1q`

Use that dependency only in the hosted test run's classpath. Record the downloaded filename and its API-provided hash in the evidence. Do not add it to the delivered mod JAR or make it a required production dependency.

Carry On's pinned [`registerPackets` implementation](https://github.com/Tschipp/CarryOn/blob/9f1cf66c8fe4c4192f62b0b15da30b5f6e845f9a/NeoForge/src/main/java/tschipp/carryon/CarryOnNeoForge.java) registers required NeoForge payloads. The standalone non-NeoForge protocol clients cannot be assumed to join that profile. Keep standalone network evidence separate from a real-dependency GameTest run unless a compatible client handshake has also been implemented and verified.

## Required runtime checks

1. With the glove in each hand in turn, one ordinary right-click performs at most one pickup.
2. With real Carry On cargo active, Carry Everything refuses another pickup and leaves that cargo unchanged.
3. Carry On pickup/stack attempts involving an active Carry Everything tree are refused; the tree, held entity, and inventories remain intact.
4. Putting the glove away permits ordinary Carry On ground placement, then either system can be used normally.
5. Seated looking, item switching, eating, mining, and self-dismount still work with both mods loaded.

These cases require real gameplay entry points and the actual dependency. Reflection registration or a mocked event alone is not sufficient evidence.
