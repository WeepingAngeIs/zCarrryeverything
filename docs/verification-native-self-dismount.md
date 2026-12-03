# Native self-dismount followed by ordinary walking

## Selected gap and reused proof

At branch head `3003ca2520a15112b3fe497dee909bb4125fdd21`, no Actions job
or open assigned issue was active. The exact alpha.2 native core report from
run `46604172027` already proves native sneak self-dismount, safe grounding,
zero carry edges/live seats/riders and a cleared native vehicle. It did not
issue directional walking afterward. Its walking recovery assertion followed
a separate carrier drop. The later controlled-size hand-carry case also walks
after self-dismount, but uses a scaled carrier and is not substituted here.

Only the missing ordinary self-dismount-then-walk boundary is selected. Earlier
carry actions, doors, logout/reconnect, handoffs, scale, spawners, house,
portal, stress and original screenshots keep their existing run identities.

## Fixed candidate and runtime

- `carryeverything-0.1.0-alpha.2-neoforge-21.1.249.jar`, 341,707 bytes.
- SHA-256 `e6b91b080ef8146687951995bf33001518908cb8eb5b2524a8c8c8e3d996d1bf`.
- Production commit `765ea66cd8592478d16d2516a743ac5fe937e0b8`,
  original JAR artifact `15465561786` in run `46604172027`.
- Minecraft 1.21.1, NeoForge 21.1.249, Java 21.0.13.1+2-LTS.
- Carry On descriptor 2.2.6 (approved file 2.2.6.13), OPAC 0.33.0.

The hosted fixture downloads the original production archive and checks its
exact identity. No production source, JAR or dependency pin is changed. Only
test fixture code is compiled. Each actual JVM must identify the packaged
production code and pinned integrations. The client observer adds read-only
enumeration of tracked carry-seat UUIDs; it does not remove or repair seats.

## One ordinary gameplay path

Two real native players use the existing disposable flat-world fixture with
normal base/effective scale 1.0, Survival mode and no operator access. Both
enable participation through native commands. The carrier selects the head
seat and interacts with the passenger using the native glove path. Before
release the authoritative graph and independently enumerated live seats must
show one unique player rider, matching both clients' tracked seat UUIDs.

The passenger uses the native sneak key, waits for ordinary propagation, then
uses native forward input for twenty ticks and releases the key. The server
and native player must move more than 0.75 blocks. This first walk separates
the players if safe grounding put their ordinary bodies at the same spot.
After the recorded client boxes show separation, another twelve ticks of
native walking must move the passenger more than 0.75 blocks while the former
carrier stays still. After twelve settling ticks and thirty further idle ticks both
players must stop normally, retain their identities, health and inventory,
and stand safely with no carried pose. Server graph, live-seat/rider counts,
both native clients' tracked seats and unique player lists must remain clear.
No direct dismount or carry-manager call, teleport, or manually injected
movement packet performs the tested release or movement.

Two original rendered screenshots bracket the case: the seated player before
self-dismount and both players after walking/stopping. Their metadata records
the exact run, fixture commit, JAR, client state and server observations.

## Result

**Passed: six checks and two original rendered PNGs** in native job
[`144125086169`](https://github.com/WeepingAngeIs/zCarrryeverything/actions/runs/47069534636/job/144125086169),
run `47069534636`, fixture commit
`6846f5e841dca76074d5569e4702e79a8f97b083`.

The original native artifact is
[`15701777264`](https://github.com/WeepingAngeIs/zCarrryeverything/actions/runs/47069534636/artifacts/15701777264):
422,914 bytes, ZIP SHA-256
`d9ce9e4467a425399eac03bedee8ee4f7c8ebd7eece1746174a5e3df2f8a6129`.
Its unchanged `client-evidence/report.json` is 796,495 bytes, SHA-256
`ff68f3b2f6c7c5fbb4b00b1d29c9ce40a6ccdfcec9ee6e3466e45fa1c018c959`.

| Observed native step | Result |
| --- | --- |
| Initial runtime and ordinary head-seat interaction | Two real non-op Survival players at base/effective scale 1.0; one unique rider and live seat, matching both clients. |
| Passenger's native sneak self-dismount | Both players standing safely, health 20, unchanged inventories; zero graph edges, live seats, riders, passenger occurrences and duplicates. Both clients track zero carry seats and exactly the same two unique players. |
| First native walk out of initial body contact | Passenger moves 4.480929806110742 blocks. Initial player boxes overlap; carrier receives a 0.18679489763328427-block nudge in negative X. The final boxes are separate, with zero carry relationships. |
| Further independent native walk | Passenger moves another 2.586556058338707 blocks. Carrier displacement is exactly zero on all three axes. Native and server observations agree. |
| Native key release and thirty additional idle ticks | Both players' displacement is exactly zero on all three axes. No held movement keys, carried pose, vehicle, tracked seat or duplicate player remains. |

The server and both clients independently confirmed Minecraft 1.21.1,
NeoForge 21.1.249, Java 21.0.13.1+2-LTS, Carry On 2.2.6, OPAC 0.33.0 and
the unchanged alpha.2 archive hash. Original-JAR preparation did not compile
production classes or rebuild the JAR. Both clients quit normally and the
server stopped normally, each with exit code zero.

### Original rendered captures

Both unedited PNGs are 800 x 600, under `client-evidence/screenshots/` in the
native artifact. Their sidecars tie the captures to the exact native run,
fixture commit, production archive, live client and before/after server state.

| Original PNG | Bytes | SHA-256 |
| --- | ---: | --- |
| `CarryA-native-self-dismount-before.png` | 69,959 | `5122ad310a8fc61768710801606dd5c8ae14a5e10cd1c870f2b4bfc50a39f9f6` |
| `CarryA-native-self-dismount-walked-and-stopped.png` | 62,361 | `458e5473f336e76fa6f5e94caec27fafb492c7bb112fe8a3d1e69792da5284f8` |

Visual review confirms the first frame shows the seated player above the
carrier and the second shows both players separately on the floor, with the
former passenger farther away. The screenshot records a rendered instant;
native input receipts and authoritative coordinates establish movement and
the following stop. This is no new Fae or scale result.

### Preserved first attempt

The first run,
`47068726952`, at fixture commit `ead6cc2ffb78d7716cecee6de8e51beb66fd1a0d`,
failed an overstrict fixture assertion that the carrier must remain still
even during initial player contact. Its original report and two PNGs remain
pinned in artifact `15701960168`, job `144122359259`.

That report proves the native self-dismount cleared all server and both-client
seats. It records both normal players at `(0.5,65,0.5)` with overlapping native
boxes, then the passenger at `x=4.980929806110742` and the carrier at
`x=0.31593400711097097`. This is a 4.480929806110742-block native walk and a
0.18406599288902903-block carrier nudge while separating. Both players retained
health 20, standing pose and zero carry relationships. The first run is not
relabeled as a pass and did not finish the later idle-stop check.

The corrected observation records initial contact explicitly, then retains
the strict stationary-carrier check for additional native walking after the
players are separated, followed by the idle-stop check. It changes only the
fixture, not production behavior. The successful result above and the first
failed attempt remain separate. Final evidence-only collection pins the
successful original native component and reuses the previous twelve
components without replaying gameplay. The packaging run/commit are recorded
separately in `SOURCE.json` and `EVIDENCE-INDEX.json` in the consolidated
artifact; all original reports and captures retain their bytes and identities.

## Scope

One ordinary head-seat case, sampled at settled observations, with two real
normal-size players. This does not claim every intermediate prediction frame,
every seat slot, an audible-pop assessment, actual Fae, a Fae stand-in, or full
pack coverage. Standard free GitHub-hosted Actions and the approved disposable
fixture only. No live/TEST/PC changes, install, paid runner, exposure, merge or
release. The product JAR remains unchanged.
