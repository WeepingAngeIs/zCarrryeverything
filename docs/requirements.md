# Accepted scope

Standalone Minecraft 1.21.1 NeoForge mod in WeepingAngeIs/zCarrryeverything, branch work/carry-everything-1.21.1. All compilation and gameplay execution use standard free GitHub-hosted Actions. No default-branch merge, live/TEST install, paid runner, release or publication.

## Basic carrying

Server-owned acyclic carry trees, up to 100 carried entities, with independent head, optional shoulder and hand slots. Players in a seat stay anchored but retain rotation, inventory, held-item changes, eating, interactions and normal reach-limited mining. Seated carriers may have children. Geometry uses actual body sizes, including small carriers. Mob participation is optional and bounded. Consent, protected interactions and ordinary item/weapon slots remain authoritative.

Safe drop, self-dismount, root and mid-tree logout/death, passenger logout/rejoin, chunk transitions and dimension transfer must not strand riders in a void or leave seats/poses stale. The Nether transfer uses one tree transaction with preflight, permission checks, reconstruction on success and grounded recovery on failure. Blocked clearance must not clip bodies into blocks or hazards. One quiet pop per affected group.

Block transfer has explicit source and placement permission checks, inventory/state custody, broad configurable tags/IDs, and fail-closed unsupported cases. Bedrock, unbreakable/immune blocks, protected dungeon or mechanic blocks and walls never move. Hardness and the actual held mining tool determine pickup time; obsidian cannot become an instant pickup. Carry On coexistence uses an explicit nonempty Carry Glove and does not replace empty-hand interactions.

Ordinary spawner pickup belongs inside this same mod and JAR. The server requires actual Creative mode, a verified eligible vanilla spawner, and the normal source/placement protections. Survival, Adventure, Spectator and indirect movement through seats or houses cannot bypass the rule. Protected dungeon/mechanic spawners, unknown modded spawners and unproven generated spawners remain immovable even in Creative. Verify both single-block and house denial paths, authorized Creative pickup/place with complete spawner data, and protected/claim-denied paired controls.

## Evidence

Test real network connections where practical, including small/tall body geometry, branching/nested/hand seats, seated mining/eating/item switching, doors, portal round trip/drop/blocked transfer, mid-tree logout/reconnect, protected and inventory block cases. Stress/profile 100 entities separately from connected-player evidence. Mark absent actual Fae/Cobblemon/claim/modded integration evidence honestly.

## Later walking-house prototype

After basic carry is reliable, an explicitly experimental house system begins from a block identified by the user. Deterministic bounded connected scanning uses verified player-placement provenance; a claim alone does not establish ownership or house membership. Unknown provenance, protected/ambiguous mechanics and overflow stop the scan. Show a correctable preview and require confirmation; manual selection is a fallback.

The structure must visibly float above its carrier with live solid collision and a walkable interior, then become real blocks again. A visual-only display or teleport relocation does not satisfy this. Use a small measured cap before proposing chunk-scale limits. Validate source and destination rights, loaded chunks, clearance and occupants. Preserve state/inventories exactly once across failure/disconnect/restart with explicit recovery. Unknown modded block entities fail closed. Test a carrier and occupant using distinct connected players when practical. No external program, AI or service runs the scan.
