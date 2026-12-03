# AntiESP 1.21.1 — performance changes (stages 1–4, included in 1.0.0)

This change set updates the ore tracking and personalized chunk serialization paths. It is intended to reduce repeated bookkeeping without weakening the visibility checks.

## Implemented changes

1. **Avoid unnecessary invalidation.** Hiding an ore in a personalized packet is not a server-side state transition, so `markOreHidden` is now a compatibility no-op. The unused `pendingHideUntil` map is removed. `resetChunk` skips empty chunks and invalidates the candidate cache only when tracked membership changes. A newly revealed ore still invalidates the cache because it has genuinely left the candidate set. Invalidation is idempotent while the cache is already dirty.
2. **Share candidate storage.** `lookPriorityCandidates` and `hiddenCandidates` are replaced by `candidatePositions`; fast-look, gaze-priority and background processing retain separate cursors over that list.
3. **Avoid per-player global ore sorting.** The 81 chunk offsets for the 9×9 tracked area are precomputed and ordered near-to-far once. A player cache rebuild walks those chunk buckets and no longer sorts every ore position by exact distance. The fast-look path still ranks its selected candidates by view-direction score.
4. **Batch chunk work.** During each section scan the serializer collects ore positions and their source states. It calls the manager once to register the batch and once to evaluate visibility. The batch reuses player/level/snapshot/time state and avoids a second server-world block-state lookup for each ore. When release diagnostics are disabled, per-ore diagnostic counters and reason-map updates are skipped.

## Intentionally unchanged

- Server blocks are not modified to hide ore; personalization remains per player.
- Distance, physical-proximity, fresh-placement and Sable exceptions remain as before.
- `MAX_VISIBILITY_CHECKS_PER_TICK` remains 48.
- `MAX_FAST_LOOK_LOS_CHECKS_PER_TICK` remains 12.
- `MAX_PRIORITY_LOS_CHECKS_PER_TICK` remains 8.
- Fast-look and background candidate scan caps remain 512 and 256.
- All nine LOS sample points and the `ClipContext.Block.VISUAL` trace behavior remain unchanged.
- A visible ore never reveals connected neighbors automatically.
- Independent `PalettedContainer` copying for palette-resize safety is retained.

## Build and evidence record

The supplied project archive contains two successful user-side clean-build logs:

- `build-release.log`: `BUILD SUCCESSFUL` in 1m 12s.
- `build-palette-fix.log`: `BUILD SUCCESSFUL` in 1m 20s, including the
  independent palette-copy fix.

The original release verifier passed against the packaged
`antiesp-1.0.0-all.jar`. In the supplied archive, all 37 project class files in
that JAR are byte-for-byte equal to `build/classes/java/main`. The extended release verifier checks that Create and Sable are explicitly
optional and inspects the packaged candidate. The project operator then ran a
clean Gradle 9.2.1 build for RC1 successfully and reported all static release
checks passing. The subsequent stable 1.0.0 version promotion changes metadata
and documentation only; the final stable JAR and its SHA-256 are produced by
the clean build command in `RELEASE_1.0.0.md`.

The latest supplied profiler capture (integrated server via `runClient`) reports
8.49 ms median MSPT and 35.5 ms 95th-percentile MSPT. The AntiESP chunk-send
path is about 1.14 ms in that capture, with `copyAndMaskOreBlockStates` about
0.69 ms. The project operator reports that the largest recorded spikes were
caused by actions such as changing render distance or minimizing the game, not
normal gameplay. Do not treat these figures as a dedicated-server benchmark.

The operator reports that the release acceptance checklist is complete. The
manual cases below remain a regression plan for future changes; they are not
being requested again solely for the final version-label/documentation promotion.

## Runtime acceptance / stage 5

Run the same mod set, world, view distance and Java memory settings for each comparison. Warm up the world before collecting data.

1. **Stationary:** stand still in a previously generated and fully loaded area for at least 2 minutes. Record median and 95th-percentile MSPT.
2. **Normal movement:** walk and fly at normal speed through already-generated chunks for at least 2 minutes. Record MSPT and check for delayed ore reveal.
3. **Fast spectator movement:** fly quickly through both loaded and previously unexplored chunks. Record MSPT, chunk-send spikes and whether movement pauses.
4. **Privacy regression:** place an exposed ore connected to more ore behind a solid wall. Looking at the exposed block must not reveal the hidden blocks behind the wall. Repeat around a corner and across a chunk boundary.
5. **Responsiveness:** look directly at a previously hidden ore with a clear line of sight. Confirm it becomes visible promptly. Repeat with an intervening opaque block; it must remain hidden.
6. **Stability:** repeat chunk-border movement, chunk unload/reload, relog and (separately) Create/Sable restoration scenarios.

Compare the new results to the prior profiler capture. The earlier capture was from the integrated server in `runClient`; a dedicated-server result should be collected separately so the comparison is not confused by client rendering and integrated-server overhead. No target MSPT value is assumed until measured.
