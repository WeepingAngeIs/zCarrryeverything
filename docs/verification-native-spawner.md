# Native non-op spawner mode boundary on exact alpha.2

## Selected gap

At branch head `4a60d18195cf0f865b73ba7c9578690bb2363f4d`, all Actions jobs were
complete and no equivalent assignment or open issue was found. Existing exact
alpha.2 evidence already covers operator Survival denial, non-op Creative OPAC
owner pickup, actual claim denials, protected/unknown spawners and the separate
native house spawner gates. It does not identify a non-op Survival single-block
pickup attempt. Only that missing native boundary and its matched Creative
control are selected; the earlier matrices are reused.

## Fixed candidate

- `carryeverything-0.1.0-alpha.2-neoforge-21.1.249.jar`, 341,707 bytes.
- SHA-256 `e6b91b080ef8146687951995bf33001518908cb8eb5b2524a8c8c8e3d996d1bf`.
- Production commit `765ea66cd8592478d16d2516a743ac5fe937e0b8`,
  [original JAR artifact 15465561786](https://github.com/WeepingAngeIs/zCarrryeverything/actions/runs/46604172027/artifacts/15465561786).
- Minecraft 1.21.1, NeoForge 21.1.249, Java 21.0.13.1+2-LTS,
  Carry On descriptor 2.2.6 (file 2.2.6.13), OPAC 0.33.0.

The unchanged archive is downloaded from its original artifact and checked by
all three actual JVMs. Production sources, dependency pins and build wiring
are unchanged. The approved disposable fixture adds read-only authoritative
game mode/operator and interaction receipts; only fixture code is compiled.

## Ordinary gameplay path

The existing two-client native fixture prepares a flat world and ordinary test
items. Both players are non-operators. A claims the source chunk through the
normal OPAC command, with admin/moderator modes off, then places an ordinary
vanilla spawner through the native item interaction. The existing data seeder
sets a known SpawnData/weighted SpawnPotentials payload after actual placement
has established provenance. Setup mode changes use the disposable console;
all tested pickup/place actions use the native glove interaction.

The same player first attempts pickup in Survival. The source state and full
spawner payload, destination, inventory and custody must remain unchanged.
Then the same non-op player in Creative must lift and place the same spawner
inside their own actual OPAC claim, retaining its state and full payload once.
Read-only server event receipts prove that each ordinary interaction arrived
with the expected actor, game mode, non-op status, item and target.

Snapshots count spawners in the prepared source/destination region
`x=0..6, y=64..68, z=0..1`, check empty custody after placement and no dropped
spawner items. Fingerprints retain full block-entity NBT except coordinates
and regenerated Carry Everything placement bookkeeping. The seeded required
player range keeps timer data stable while comparing the payload.

## Result

The first hosted attempt, run `47051358722` at fixture commit
`15c346e4d02fb8012b4ff60ab0eff4cd710c4462`, stopped before gameplay: GitHub's
artifact storage returned HTTP 503 / `ServerBusy` while downloading the
original archive. Its environment-only artifact `15692783995` and failed job
`144063814032` are pinned for retention. There is no gameplay result or PNG
from that attempt. Its collector also failed on a transient GitHub API error.

Only that same pinned download now has a bounded retry for transient HTTP
errors; all identity checks remain mandatory. The dedicated native check is
still pending. The eventual run's raw report, original PNGs, exact archive
receipt and three JVM proofs are authoritative; this checkpoint claims no pass.

## Scope

One native non-op mode boundary; two real clients and one ordinary vanilla
spawner. No unknown modded or generated spawner eligibility is inferred. The
earlier protected/claim-denied and indirect house cases retain their original
source identities. No carry-tree, Fae, size, stress, restart, or full-pack
matrix is replayed. No TEST/live/PC changes, install, paid runner, repository
exposure, merge or release.
