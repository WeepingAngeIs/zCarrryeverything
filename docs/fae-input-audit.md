# Public Fae input audit

Audit date: 2026-12-01 (user timezone). This document records public release and source inspection. It is separate from hosted gameplay results and does not establish the effective Fae definition in a current Cobblemon Unyielding profile.

## Decision and test scope

The public NeoOrigins add-on **Origins Fantasy** contains a Fae origin, and its released size configuration can be inspected. Two inputs remain unresolved: the effective current origin/power configuration and the add-on's conflicting license labels. Permission to host that add-on for this request has not been established. This audit makes no final legal determination about the add-on.

The selected fallback is a **controlled body-geometry test at scale 0.67, with vanilla reach**. It does not claim an actual Fae-provider compatibility result. The public Fae power also includes a reach bonus and additional origin powers, so geometry alone cannot establish their behavior. Any hosted result for the controlled fixture must identify its own run and evidence separately; this source audit records no gameplay pass.

## Correct public add-on

The relevant publisher project is DraconicArcher's [Origins Fantasy for NeoOrigins](https://www.curseforge.com/minecraft/mc-mods/origins-fantsy-neoorigins). The spelling `fantsy` is part of the real project URL. Its [exact 1.1.3 release page](https://www.curseforge.com/minecraft/mc-mods/origins-fantsy-neoorigins/files/8816068) identifies Minecraft 1.21.1, NeoForge, and the filename below. The author describes NeoOrigins as required and Iron's Spells and Spellbooks as optional.

| Field | Public release identity |
| --- | --- |
| CurseForge project | `1587502` |
| CurseForge file | `8816068` |
| Published filename | `Origins-Fantasy-1.21.1-NeoOrigins-1.1.3.jar` |
| Published release date | 2026-09-05 |
| Publisher-page Maven coordinate | `curse.maven:origins-fantsy-neoorigins-1587502:8816068` |
| Inspected archive bytes | `49288` |
| Computed SHA-256 | `ca075a878e78e5312d3df0ccc4292b805189ef32e7ba9f501d1889e49486ad8c` |
| Computed SHA-1 | `3208b26f03316b3778148e97bd5b4c3d39b48a8e` |

The archive was obtained through the Maven coordinate supplied on the publisher's release page: [exact CurseMaven artifact](https://www.cursemaven.com/curse/maven/origins-fantsy-neoorigins-1587502/8816068/origins-fantsy-neoorigins-1587502-8816068.jar). The digests above were computed from those downloaded bytes. An independently published CurseForge digest was not established during this audit.

The archive's `META-INF/neoforge.mods.toml` identifies `origins_fantasy`, but reports **version `1.0.0`**, despite the filename's `1.1.3`. It requires `minecraft` in `[1.21.1]` and `neoorigins` in `[0,)`. A runtime version string alone would therefore be insufficient to identify this exact release.

### License metadata conflict

The publisher's [license page](https://www.curseforge.com/minecraft/mc-mods/origins-fantsy-neoorigins/license) labels the project **All Rights Reserved**, with an exception for an explicit statement otherwise. The released `neoforge.mods.toml` instead contains `license="MIT"`. No separate license file was found inside this archive, and no public source repository for this add-on was established. These labels are recorded as an unresolved conflict, without silently treating either one as permission to redistribute or host the artifact.

### Released Fae data

The exact inspected archive contains:

- `data/origins_fantasy/origins/origins/fae.json`, selecting `origins_fantasy:fae_sized` among its powers. Its SHA-256 is `d062a6f6aafccfe42c06f0727e47b0f545340ea68ea4b1fbd52fbd6829f48500`.
- `data/origins_fantasy/origins/powers/fae_sized.json`, with type `neoorigins:size_scaling`, `scale=0.67`, `modify_reach=false`, and `reach_bonus=0.6`. Its SHA-256 is `05658f942f7d72572a894aac852b5ad3fd501c9956ef30fb68f387929d706c77`.

The origin has other powers. A fixture that changes only a player's scale does not load or validate that complete definition. Public default data also does not prove that a server's active resources, configuration, attributes, and other powers leave those defaults unchanged.

## Exact NeoOrigins runtime and source

NeoOrigins has a separately verifiable public release and an MIT source license. The relevant version is [Modrinth version `o7CeCqhv`](https://modrinth.com/mod/neo-origins/version/o7CeCqhv), also published as [GitHub release `v2.2.27`](https://github.com/CyberDay1/NeoOrigins/releases/tag/v2.2.27). The exact release's published metadata is available through the [Modrinth version API](https://api.modrinth.com/v2/version/o7CeCqhv).

| Field | Exact NeoOrigins identity |
| --- | --- |
| Modrinth project / version | `RUtQ9kfe` / `o7CeCqhv` |
| Version label | `v2.2.27+1.21.1` |
| Filename | `neoorigins-2.2.27+1.21.1.jar` |
| Maven coordinate | `maven.modrinth:RUtQ9kfe:o7CeCqhv` |
| Archive bytes | `12234068` |
| SHA-256 | `731e35d0623207b32431026ca0bf3a69626ae2abc07ac9706245373d0fc9a0d7` |
| SHA-1 | `7cfa74aa5d10db17899a26d91d021961c6f3bbd2` |
| Source commit for tag `v2.2.27` | `af467a3bc118f6bbc0970d68f7e03fa631d7e6f2` |

The [exact Modrinth CDN archive](https://cdn.modrinth.com/data/RUtQ9kfe/versions/o7CeCqhv/neoorigins-2.2.27%2B1.21.1.jar) was inspected without installation or launch. Its computed SHA-256 matched the official GitHub release asset digest; its SHA-1 and SHA-512 matched Modrinth's published hashes.

The released descriptor reports mod version `2.2.27`, requires NeoForge `[21.1.224,)` and Minecraft `[1.21.1,1.22)`, and declares no other required mod. The exact source uses Java 21. These declared requirements include the requested Minecraft 1.21.1 / NeoForge 21.1.249 / Java 21 baseline; that fact is not a runtime compatibility test. See the pinned [mod descriptor](https://github.com/CyberDay1/NeoOrigins/blob/af467a3bc118f6bbc0970d68f7e03fa631d7e6f2/src/main/resources/META-INF/neoforge.mods.toml), [build](https://github.com/CyberDay1/NeoOrigins/blob/af467a3bc118f6bbc0970d68f7e03fa631d7e6f2/build.gradle), and [MIT license](https://github.com/CyberDay1/NeoOrigins/blob/af467a3bc118f6bbc0970d68f7e03fa631d7e6f2/LICENSE).

### Meaning of the size power at that version

The exact tagged implementation is [SizeScalingPower.java](https://github.com/CyberDay1/NeoOrigins/blob/af467a3bc118f6bbc0970d68f7e03fa631d7e6f2/src/main/java/com/cyberday1/neoorigins/power/builtin/SizeScalingPower.java).

It adds `scale - 1` to Minecraft's `SCALE` attribute. For a player whose base scale is 1 and who has no other scale modifiers, the Fae value therefore yields 0.67. The implementation does not mirror this value into Pehkui.

When `modify_reach` is true, the implementation also applies a proportional modifier to block and entity interaction range. The Fae file sets that flag false, but its independent `reach_bonus=0.6` still adds 0.6 to **both** ranges. “No proportional reach scaling” must not be reported as “no reach modification.”

Modifier identifiers are scoped to the power, and scale adjustments from multiple powers can add together. Removing one power removes its own modifiers. A supplied power value therefore cannot establish the final effective size or reach without observing the active player and complete relevant configuration.

## Evidence boundary

This audit establishes public artifact identities, released data, and the behavior of one exact tagged implementation. It does not establish the effective current Fae profile, resolve the Fantasy license metadata conflict, or validate Fae gameplay with Carry Everything. No local build, test, or game launch was performed for this audit, and no third-party provider archive was added to this repository.
