> Historical document: this records the 1.0.0-rc1 candidate and is retained for audit. The stable source version is now 1.0.0; see `RELEASE_1.0.0.md` for current build and release instructions.

# AntiESP 1.0.0 — Release Candidate 1 (RC1)

Date: 2026-11-26

Target: Minecraft 1.21.1 / NeoForge 21.1.250 / Java 21

## Scope of this RC packaging update

This update is limited to release metadata, version labeling, CI and
documentation. No Java source, Mixin class, Mixin JSON, or protection/visibility
algorithm was modified. The only embedded JAR resource changed from the
previously verified baseline is `META-INF/neoforge.mods.toml`.

Changes:

1. Set the candidate mod version to `1.0.0-rc1`; the intended stable release
   remains `1.0.0`.
2. Declare Create `modId=create` as an optional dependency with range
   `[6.0.10,6.1)`, matching the tested Create 6.0.10 integration.
3. Keep Sable optional with range `[2.0.5,2.1)`; Sable Companion 1.6.0 stays
   bundled inside the `-all.jar`.
4. Keep Create and Sable Mixin configs individually gated by their mod IDs and
   keep both integration JSON configs `required=false`.
5. Correct outdated README/CI statements: CI provisions pinned Gradle 9.2.1
   directly, while the committed Wrapper remains the local build path. Remove
   the obsolete root `README.txt` patch instructions.
6. Extend the static verifier to enforce optional dependency metadata in both
   source TOML and the packaged JAR.

## Artifact provenance

The original verified artifact is retained unchanged in
`release/evidence/antiesp-1.0.0-verified-baseline-all.jar`. Its SHA-256 is
recorded in `release/SHA256SUMS.txt`. The RC1 candidate is
`release/evidence/antiesp-1.0.0-rc1-all.jar`. It was created by updating only the
embedded `META-INF/neoforge.mods.toml` of the baseline archive. A comparison
confirms that every other JAR entry is byte-for-byte identical, including all
37 AntiESP class files and the embedded Sable Companion JAR.

This descriptor-only repack preserves the tested protection bytecode. It is
not represented as a fresh Gradle build. The packaging environment could not
resolve `services.gradle.org`, so a Gradle clean build after the metadata/version
edit was not possible here. The source project and Wrapper are included so the
user can reproduce the build in the configured Windows/Java 21 environment.

## Evidence reviewed

- `build-release.log`: clean Gradle build successful, 1m 12s.
- `build-palette-fix.log`: clean Gradle build successful, 1m 20s.
- The original static release verifier passed on the baseline JAR. The extended
  RC1 verifier (which now requires optional Create metadata) passes on the RC1
  candidate JAR.
- 37/37 compiled project classes are byte-for-byte equal between baseline JAR
  and the supplied `build/classes/java/main` outputs.
- Client startup log with Create/Sable and separate startup without Create/Sable
  show `ContainerGuard initialized`.
- Project operator reports completion of the 9/9 release acceptance checklist.
- Latest Spark profile: 8.49 ms median MSPT and 35.5 ms 95th percentile.

## Evidence limits

- The available logs do not conclusively demonstrate that the Sable sub-level
  assembly Mixin was applied and exercised.
- The supplied Spark capture was from the integrated server (`runClient`), not a
  dedicated-server benchmark.
- `compileTestJava` is reported as `NO-SOURCE`; automated Java unit tests are
  absent.
- The operator's 9/9 completion is recorded as operator-reported acceptance;
  this package does not contain an individual capture for every manual case.

## Release handling

For historical RC1 testing, the archived candidate was
`release/evidence/antiesp-1.0.0-rc1-all.jar`; do not use it as the stable
install target. The verified baseline JAR in `release/evidence/` is retained
for rollback and audit; it is not an additional mod to install. Do not install
both files.

The stable source now uses `mod_version=1.0.0`. Use the current build and
verification commands in `README.md` and `docs/RELEASE_1.0.0.md`.
