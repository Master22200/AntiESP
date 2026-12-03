# AntiESP 1.21.1 — Version 1.0.0

## Security fix: connected ore veins

The previous reveal path checked visibility for a seed ore and then walked
face-connected blocks of the same type, marking up to 64 positions as revealed.
That could disclose ore behind solid blocks if it was connected to an exposed
ore block.

The vein walk has been removed. The new `revealSingleOreBlock` path only marks
the exact candidate position passed to it. The lower-level `markOreRevealed`
mutator is now private, so another class cannot bypass the guarded reveal paths. Other ore blocks must independently
pass the normal visibility pipeline. The short physical-proximity and
player-placement/restoration exceptions remain intentional and are called out
in the manual acceptance plan.

`markOreRevealedForChunk` now also applies the normal distance/view-cone/sealed/
line-of-sight checks unless one of those explicit exceptions applies.

## Mixin production configuration

Fixed Java annotation syntax in five class-targeted Mixins. The valid form is
`@Mixin(value = Target.class, remap = false)`; Java does not permit the
single-element shorthand `@Mixin(Target.class, remap = false)` together with
additional named annotation members. The release verifier now rejects this
regression.

Every Mixin class, injector, `@At`, and accessor explicitly declares
`remap = false`, matching the Mojmap runtime namespace used by NeoForge 1.21.1.
The three Mixin configs remain registered in `META-INF/neoforge.mods.toml`.

No old Forge/SRG refmap pipeline was added: that is not the target namespace for
this NeoForge 1.21.1 project. This should be verified against the target runtime
logs in the real acceptance run.

## Build and QA

- `scripts/verify_release_artifact.py` checks ore privacy invariants, Mixin remap
  declarations, JSON validity, metadata registration, optional dependency
  declarations and packaged JAR contents.
- GitHub Actions provisions Gradle 9.2.1 explicitly, builds the stable
  `1.0.0` `-all.jar`, runs static/package checks and uploads the artifact.
- Verbose ore debug logging is disabled by default.
- `docs/RELEASE_TEST_PLAN.md` retains the multi-client, chunk, container, Create,
  Sable and long-session regression cases; the operator reports the 9/9 RC
  acceptance checklist complete.
- The complete Gradle Wrapper is committed: `gradlew`, `gradlew.bat`,
  `gradle-wrapper.jar` and `gradle-wrapper.properties`.
- `docs/PERFORMANCE_OPTIMIZATION_STAGE_1-4.md` records the four optimization
  stages, preserved visibility settings and measured profiler results.

## Performance optimization: ore candidate pipeline and chunk serializer

### Candidate-cache invalidation

- `markOreHidden` is now a compatibility no-op. Hiding a block in a player-specific chunk packet does not change server-side ore tracking and no longer marks candidate caches dirty.
- Removed `pendingHideUntil`; the supplied implementation never inserted entries into this map.
- `resetChunk` returns immediately when the watched chunk has no registered ore positions. When it does remove positions, candidate cache invalidation occurs only if tracked membership actually changed.
- Candidate-cache invalidation is idempotent while the cache is already dirty. A newly revealed ore still invalidates the cache once, because it genuinely leaves the candidate set.
- Ordinary block changes reset the fast-look scan and invalidate nearby sealed-cache refresh state without rebuilding the ore candidate set.

### Shared candidate collection and prioritization

- Replaced `lookPriorityCandidates` and `hiddenCandidates` with one `candidatePositions` list and independent `fastLookScanCursor`, `lookPriorityCursor`, and `backgroundCursor` cursors.
- Replaced repeated traversal of the same 9×9 chunk region with a precomputed static list of 81 chunk offsets, ordered nearest-to-farthest. The player-specific rebuild no longer globally sorts every ore position.
- The fast-look path retains its separate score-based top-candidate selection, preserving the view-direction priority path.

### Batched personalized chunk serialization

- The serializer collects ore positions and their already-read source `BlockState` values while scanning a section.
- Ore registration and visibility checks are submitted in batches rather than making separate manager calls for each ore.
- The visibility batch reuses the player, level, revealed snapshot, and game-time lookup, and uses the section's source states instead of performing a second world-state lookup per ore.
- The independent `PalettedContainer` copy (`recreate` + `write/read`) is unchanged to preserve the prior palette-resize crash fix.

### Release-mode diagnostics

- With `ORE_DEBUG = false`, per-ore diagnostic counters, `LongAdder` updates, and visibility-reason map updates are skipped. Setting `ORE_DEBUG = true` retains the diagnostic path.

### Preserved visibility settings

- `MAX_VISIBILITY_CHECKS_PER_TICK = 48`.
- `MAX_FAST_LOOK_LOS_CHECKS_PER_TICK = 12`.
- `MAX_PRIORITY_LOS_CHECKS_PER_TICK = 8`.
- `MAX_FAST_LOOK_CANDIDATE_SCAN_PER_TICK = 512` and `MAX_HIDDEN_CANDIDATE_SCAN_PER_TICK = 256` are unchanged.
- All nine LOS sample points are unchanged. No LOS ray checks were removed or shortened.
- The connected-vein reveal traversal remains removed: each ore position must independently pass the existing reveal path.

## RC1 metadata and release packaging

- The Create dependency is explicitly declared optional in `neoforge.mods.toml`
  with the tested compatibility range `[6.0.10,6.1)`. Its integration Mixin
  remains gated by `requiredMods=["create"]` and its JSON config remains
  `required = false`.
- Sable remains optional with range `[2.0.5,2.1)`. Sable Companion 1.6.0 is
  bundled in the `-all.jar`; it is not the Sable mod itself.
- The mod version for the candidate is `1.0.0-rc1`; the intended final version
  remains `1.0.0`.
- The previously verified `antiesp-1.0.0-all.jar` is retained unchanged as a
  baseline artifact. The RC1 JAR changes only `META-INF/neoforge.mods.toml`;
  all other archive entries, including every Java class, are byte-for-byte
  identical to the baseline.
- The old root `README.txt` patch instructions were removed because they
  described an obsolete manual Sable patch workflow.
- The CI workflow now provisions its pinned Gradle 9.2.1 distribution directly;
  local builds use the committed Wrapper. The stale statement that the Wrapper
  JAR was missing has been removed.

## Evidence-based validation status

Passed / evidenced:

- The supplied `build-release.log` records `BUILD SUCCESSFUL` in 1m 12s.
- The supplied `build-palette-fix.log` records `BUILD SUCCESSFUL` in 1m 20s.
- The original static release verifier passed against the verified baseline JAR.
  The extended RC1 verifier additionally requires the new optional Create
  descriptor and passes against the RC1 candidate JAR.
- All 37 compiled project class files in the baseline `-all.jar` match the
  corresponding `build/classes/java/main` files byte-for-byte.
- Client logs show a successful load with Create/Sable and a separate successful
  load without either main mod; `ContainerGuard initialized` is present in both.
- The project operator reports the pre-release acceptance checklist as 9/9
  complete. These are operator-reported gameplay results; the archive does not
  contain a separate artifact for each individual in-game test case.
- The latest Spark profile reports 8.49 ms median MSPT and 35.5 ms 95th-percentile
  MSPT. The operator states the largest spikes came from menu/window/render
  distance actions rather than ordinary gameplay.

Limitations / not freshly repeated for RC1:

- No Gradle rebuild was performed in the packaging environment after the
  metadata-only RC1 changes because `services.gradle.org` could not be resolved.
  The RC1 JAR was produced by replacing only its embedded mod descriptor; this
  is explicitly recorded and can be reproduced from source with the Wrapper.
- The build logs report `compileTestJava NO-SOURCE`; there are no Java unit tests
  in this project.
- The logs establish that Create integration is applied when Create is present
  and skipped when absent. They do not unambiguously prove the Sable sub-level
  assembly Mixin itself was applied and exercised; retain this as a targeted
  evidence gap rather than making a stronger claim.
- Static checks, launch logs and profiler captures do not prove every possible
  gameplay/modpack interaction. The supplied runtime acceptance history is
  retained as the basis for RC1 rather than repeated from scratch.


## Stable release 1.0.0

- Promoted `mod_version` from `1.0.0-rc1` to `1.0.0`. Gradle therefore
  generates `antiesp-1.0.0-all.jar` and the embedded `neoforge.mods.toml`
  reports mod version `1.0.0`.
- Updated the README, release workflow, and final release documentation to use
  the stable version and final artifact name.
- Create remains optional in metadata with range `[6.0.10,6.1)`; its API remains
  `compileOnly` and its integration Mixin remains gated by `requiredMods=create`.
- Sable remains optional with range `[2.0.5,2.1)`. Sable Companion 1.6.0 remains
  bundled into the `-all.jar` through Jar-in-Jar; the Sable mod itself is not
  required.
- No Java source, Mixin class, Mixin JSON, visibility rule, LOS sample, or
  visibility-check budget was changed during this version-label/documentation
  promotion.
- RC1 build and packaged-launch evidence is retained as historical evidence.
  The final stable JAR must be generated from this source with the Wrapper and
  its own SHA-256 added to `release/SHA256SUMS.txt` after a successful build.
- The project operator reports the 9/9 acceptance checklist complete. The
  recorded profiler result is 8.49 ms median MSPT and 35.5 ms 95th percentile
  in an integrated-server capture; it is not represented as a dedicated-server
  benchmark.
