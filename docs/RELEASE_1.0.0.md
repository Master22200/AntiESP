# AntiESP 1.0.0 — final release record

Date: 2026-11-26

Target: Minecraft 1.21.1 / NeoForge 21.1.250 / Java 21

Source version: `1.0.0`

## Release scope

This finalization promotes the accepted RC1 source version to stable `1.0.0`
and updates user/release documentation and CI artifact naming. It does not
modify Java source, Mixin classes, Mixin JSON files, ore visibility behavior,
container protection, LOS sampling, or the per-tick visibility budgets.

The `mod_version` property in `gradle.properties` is now `1.0.0`. Gradle's
expected distributable name is `antiesp-1.0.0-all.jar`.

## Compatibility and dependencies

- Minecraft: `1.21.1` (declared `[1.21.1]`).
- NeoForge: tested `21.1.250`; declared range `[21.1.240,21.2)`.
- Java: 21.
- Create: optional `[6.0.10,6.1)`, `compileOnly`, Mixin config gated by
  `requiredMods=["create"]`.
- Sable: optional `[2.0.5,2.1)`, Mixin config gated by
  `requiredMods=["sable"]`.
- Sable Companion `1.6.0` is bundled through Jar-in-Jar in the `-all.jar` and
  supplies the standalone fallback API when Sable is absent.

## Evidence carried forward from RC1

- Operator-reported pre-release acceptance checklist: `9/9` complete.
- Client logs show `ContainerGuard initialized` with Create/Sable present and
  with both absent.
- The corrected packaged-RC1 launch log identifies
  `antiesp-1.0.0-rc1-all.jar`, discovers the embedded
  `sable-companion-common-1.21.1-1.6.0.jar`, lists AntiESP and Sable Companion,
  initializes `ContainerGuard`, creates a world, logs in the player, saves all
  dimensions, and shuts down normally without Create or Sable.
- Latest supplied Spark capture: median `8.49 ms` MSPT and 95th percentile
  `35.5 ms`. This was an integrated-server capture (`runClient`), not a
  dedicated-server benchmark. The operator attributes the rare maximum spikes
  to actions such as changing render distance and minimizing the game, not
  ordinary gameplay.
- RC1 clean Gradle build and static artifact verification succeeded on the
  operator's machine. The packaged-RC1 test was performed with the `-all.jar`;
  an earlier failed attempt used the non-`all` JAR and is not a product defect.

These are carried-forward records, not a claim that every possible modpack
combination or all manual cases were repeated during final version promotion.

## Final stable build sign-off

Run from the repository root with JDK 21 and network access to configured
repositories:

```powershell
.\gradlew.bat --stop
.\gradlew.bat --no-daemon --no-configuration-cache clean build
python scripts\verify_release_artifact.py --jar build\libs\antiesp-1.0.0-all.jar
Get-FileHash .\build\libs\antiesp-1.0.0-all.jar -Algorithm SHA256
```

Expected build output:

```text
build/libs/antiesp-1.0.0-all.jar
```

Expected static verifier ending:

```text
All static release checks passed.
```

Final stable JAR SHA-256: **PENDING final 1.0.0 build**. Add the hash to
`release/SHA256SUMS.txt` after the clean build and verifier both succeed. Do not
reuse the RC1 hash as the stable JAR hash.

## Historical files

- `docs/RELEASE_CANDIDATE.md` and the RC1 JAR/checksums are retained as
  historical candidate evidence only.
- `release/evidence/antiesp-1.0.0-verified-baseline-all.jar` is the earlier
  verified baseline, not the stable 1.0.0 install target.
- Install only the newly built `antiesp-1.0.0-all.jar`; do not install both a
  regular and an `-all` JAR.

## Remaining evidence limits

- `compileTestJava` was previously reported as `NO-SOURCE`; this repository
  does not currently contain automated Java unit tests.
- The supplied logs do not conclusively prove that the Sable sub-level assembly
  Mixin itself was applied and exercised.
- The supplied performance capture is not a dedicated-server benchmark.
- Static verification, build success, and launch logs cannot prove every
  possible gameplay or modpack interaction.
