# AntiESP 1.21.1 — release acceptance evidence and regression plan

## Recorded acceptance evidence carried forward to 1.0.0 (2026-11-26)

The project operator reports that the release checklist is complete (9/9). The
latest supplied evidence includes client startup with Create/Sable and a
separate startup without either main mod; both show `ContainerGuard
initialized`. The latest supplied Spark capture reports 8.49 ms median MSPT and
35.5 ms 95th-percentile MSPT. These records are accepted as the pre-release acceptance history carried
forward to stable 1.0.0; the test cases below are retained for future regression
runs after changes to protection or integration code, not as a request to repeat
all tests solely for the version-label/documentation promotion.


The corrected packaged-client launch used `antiesp-1.0.0-rc1-all.jar` (not the
non-`all` JAR used in an earlier failed attempt). NeoForge 21.1.250 discovered
the embedded `sable-companion-common-1.21.1-1.6.0.jar` from the parent JAR,
listed AntiESP and Sable Companion, logged `ContainerGuard initialized`,
created a new world, logged in the player, saved all dimensions, and shut down
normally with Create and Sable absent. This is packaged-JAR launch evidence;
it is not a substitute for per-case gameplay assertions.

The uploaded logs do not provide independent per-case artifacts for every
multiplayer, container and Sable scenario. In particular, the Sable log evidence
does not conclusively establish that the sub-level assembly Mixin was applied
and exercised. Do not interpret successful mod loading as proof of every
integration behavior.


This checklist is for a real dedicated NeoForge 1.21.1 server. A successful
Gradle build or the static script is not a substitute for these tests.

## Test environment

- Java 21.
- NeoForge 21.1.250 (or a version in the declared `[21.1.240, 21.2)` range).
- The exact `antiesp-1.0.0-all.jar` produced by the stable build/CI.
- Two clean clients with the same mod set; first run without Create/Sable, then
  repeat with the supported integration mods installed.
- A disposable test world and a backup before each run.

## Ore privacy regression

1. Build an exposed ore vein with a connected branch that continues behind a
   solid stone wall. Place the exposed block so client A can see it directly.
2. Keep client B far away or facing away so its view is different.
3. Join both clients and compare what each client receives. Seeing the exposed
   ore must not expose any connected ore behind the wall.
4. Mine/remove the exposed block. The next hidden block must remain hidden until
   it independently passes the normal reveal checks.
5. Repeat with the vein crossing a chunk boundary, at the maximum visibility
   distance, around a corner, and with blocks above/below the exposed block.
6. Approach a hidden ore to test the deliberately retained physical-proximity
   exception. Verify that only the ore within the configured proximity rule is
   revealed, not its connected neighbours.
7. Leave and re-enter the area; unload/reload chunks; teleport; change dimension;
   relog. Check for stale revealed-state entries or accidental permanent reveals.

## Chunk and packet handling

1. Have clients A and B track the same chunk from different positions.
2. Repeatedly move across chunk borders and vary view direction while both stay
   online.
3. Verify no chunk-load crashes, packet decode errors, missing light updates,
   or stuck invisible blocks.
4. Verify block changes, multi-block updates, block entities, light and chunk
   refreshes still reach the correct player.

## Protected containers and side channels

1. Test hidden containers behind solid blocks, around corners, and near the
   player. Test block-state visibility, block-entity data, open/break attempts,
   sounds and particles.
2. Confirm that rejected interactions do not mutate the server world or leak
   inventory contents.

## Optional integrations

- Without Create and Sable installed, the base mod must start and operate.
- With Create 6.0.10 installed, assemble/disassemble a contraption containing
  protected blocks; check tracking and restoration after movement.
- With Sable 2.0.5 installed, enter/leave sub-levels, move assemblies, restore
  blocks, and cross between sub-level and parent-world coordinates.

## Stability run

- Keep at least two clients connected for 60 minutes, with repeated chunk
  movement and ore/container interactions.
- Record TPS, MSPT (median and 95th percentile), process memory, GC pauses,
  server log warnings/errors, and client disconnects.
- Confirm memory returns to a stable plateau after players leave and that no
  per-player tracking state grows indefinitely after chunk unwatch/logout.
- Save `latest.log`, crash reports, and a short note of every reproduction step.

## Pass criteria

- No connected-ore reveal past a wall or corner.
- No crash, packet exception, or missing chunk/light synchronization.
- Correct behavior with each optional integration enabled and disabled.
- No unexplained sustained MSPT or memory growth during the 60-minute run.
- No new AntiESP errors/warnings during the run.
