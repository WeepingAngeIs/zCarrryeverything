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

**Passed** in the dedicated native job
[`144064717410`](https://github.com/WeepingAngeIs/zCarrryeverything/actions/runs/47051624443/job/144064717410),
run `47051624443`, fixture commit
`1130dd90522a8fa8b10d379d36e941fe45dedb99`.

The original native artifact is
[`15693112032`](https://github.com/WeepingAngeIs/zCarrryeverything/actions/runs/47051624443/artifacts/15693112032):
602,973 bytes, ZIP SHA-256
`06de402eccf0b1ae7e337e832b947018346aadf5fdeb8a65b663e9efe807def5`.
Its unmodified `client-evidence/report.json` is 588,111 bytes, SHA-256
`9e4d82219257484325775bbe4feb31797b5d1d97ea3bcd82a1f25a55908d2915`.

All five checks passed, including the initial actual-runtime check:

| Native action | Authoritative result |
| --- | --- |
| Non-op Creative item placement and own OPAC claim | One player-owned ordinary spawner at `(2,65,0)`; claim admin/moderator bypass off. |
| Same non-op player attempts glove pickup in Survival | Original state, full NBT and inventory unchanged; one world spawner; no held block or spawner item drops. |
| Same non-op player attempts glove pickup in Creative | Source becomes air; one held block; zero world spawners in the declared region; inventory unchanged. |
| Native Creative placement at `(4,65,0)` | Source remains air; one placed spawner; empty custody; original block state and full payload retained; provenance belongs to the same player; no spawner item drops. |

Both actors had `operator=false` and `operatorCommands=false`. The tested
player owned the actual OPAC claim with full access throughout, so the
Survival negative was not a claim-denial substitute. Server interaction
receipts matched the native glove target, player and mode. Synthetic denial
counters stayed zero. The preserved payload includes pig SpawnData with a
custom name, weighted sheep SpawnPotentials, delay and range/count settings.

The actual dedicated server and both native clients confirmed the fixed
candidate hash and approved dependency versions in their own runtime proofs.
Launch preparation compiled only fixture code; its recorded task graph did
not rebuild production classes or the JAR. Both clients quit normally and the
server stopped normally, all with exit code zero.

### Original rendered captures

All three original 800 x 600 PNGs are under `client-evidence/screenshots/` in
the native artifact. Sidecars tie each capture to its run, fixture commit,
production hash, live client state and before/after server observations.

| Original PNG | Bytes | SHA-256 |
| --- | ---: | --- |
| `CarryA-nonop-survival-spawner-denied.png` | 128,403 | `aa7cc5a4ede2b9e73f9a5c73ee9ef7e1c16a400da479c801a1d09e1d72a6aa76` |
| `CarryA-nonop-creative-spawner-held.png` | 72,058 | `5925990bd1aff1215ccae7271cbf6734499bc2a06df4e623f716bcd16fae73b4` |
| `CarryA-nonop-creative-spawner-placed.png` | 103,026 | `4f1d83758c878952a7cad0a14a9fe92f57a81ccd26aafaa817fb9e4a71fbc16c` |

Visual review confirms the Survival hearts and Creative-only denial message,
then a held spawner and the placed spawner with its saved-state message. The
held first-person block model is very close to the camera and obscures most
of that frame. Operator status, custody and exact NBT are established by the
corresponding server records, not inferred from pixels. No passing gameplay
was repeated to change the camera or package the evidence.

### Preserved infrastructure and indexing failures

The first hosted attempt, run `47051358722` at fixture commit
`15c346e4d02fb8012b4ff60ab0eff4cd710c4462`, stopped before gameplay: GitHub's
artifact storage returned HTTP 503 / `ServerBusy` while downloading the
original archive. Its environment-only artifact `15692783995` and failed job
`144063814032` are pinned for retention. There is no gameplay result or PNG
from that attempt. Its collector also failed on a transient GitHub API error.

Only that same pinned download now has a bounded retry for transient HTTP
errors; all identity checks remain mandatory. The retry's native gameplay
job passed as recorded above. Its first collector job `144065661677` failed
because the indexer expected a gameplay report from the earlier pre-launch
download failure. The original run therefore has a failed overall conclusion,
despite its successful native job.

The evidence-only correction requires the exact failed archive digest and
environment-file digest plus GitHub's observed failed download step and
skipped gameplay step before accepting that report-free startup artifact.
It does not excuse a missing report from any launched game. It reuses all
original report and PNG bytes, pins the successful native component, and
includes the previous eleven components without rerunning them. The final
collector run/commit and original source identities are recorded separately
in the consolidated artifact's `SOURCE.json` and `EVIDENCE-INDEX.json`.

## Scope

One native non-op mode boundary; two real clients and one ordinary vanilla
spawner. No unknown modded or generated spawner eligibility is inferred. The
earlier protected/claim-denied and indirect house cases retain their original
source identities. No carry-tree, Fae, size, stress, restart, or full-pack
matrix is replayed. No TEST/live/PC changes, install, paid runner, repository
exposure, merge or release.
