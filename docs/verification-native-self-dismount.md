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

Pending the corrected dedicated `rendered_self_dismount` job. The first run,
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
fixture, not production behavior. Original reports, screenshots, archive
receipts and the three actual JVM proofs will record the final result.

## Scope

One ordinary head-seat case, sampled at settled observations, with two real
normal-size players. This does not claim every intermediate prediction frame,
every seat slot, an audible-pop assessment, actual Fae, a Fae stand-in, or full
pack coverage. Standard free GitHub-hosted Actions and the approved disposable
fixture only. No live/TEST/PC changes, install, paid runner, exposure, merge or
release. The product JAR remains unchanged.
