# AntiESP — Server-Side Minecraft Protection

AntiESP is a server-side NeoForge mod designed to reduce X-ray and ESP information leaks. It personalizes outgoing chunk and block-state data for each player while keeping the authoritative server world unchanged.

> **Current source snapshot:** Minecraft 1.21.11 / NeoForge 21.11.48, development version `1.0.0-1.21.11-dev.2`. This repository branch is a core-only development port. It is not presented as a final stable release.

## Repository branches

This repository contains three independently maintained source branches:

| Branch | Minecraft | Loader | Java | Source-line status |
|---|---|---|---:|---|
| `main` | 1.21.11 | NeoForge 21.11.48 | 21 | Core-only development port; Create and Sable integrations are not included. |
| `mc-1.21.1` | 1.21.1 | NeoForge 21.1.x | 21 | Separate source line with optional Create and Sable compatibility. |
| `mc-1.20.1` | 1.20.1 | NeoForge 47.1.106 | 17 | Legacy/candidate source line; known validation blockers are documented in `RELEASE-BLOCKERS-RU.md`. |

All three branches exist in the remote repository. Each branch has its own build configuration, loader/API constraints, documentation and validation history. Do not copy source files between branches without adapting and testing them.

A published CurseForge file must not be assumed to be byte-for-byte equivalent to the current HEAD of a source branch. The exact relationship between a distributable JAR, its source commit and its SHA-256 must be verified before creating a corresponding Git tag or GitHub Release. A successful CI build proves compilation and packaging for that source commit; it does not certify every gameplay or network-security property.
## Core features

- Per-player personalized chunk serialization.
- Server-side ore visibility decisions using distance and line-of-sight checks.
- Protected container and block-entity handling.
- Sanitization of relevant block, section, block-entity, sound and particle update paths.
- Server-side guards for protected-container interaction and mining.
- Candidate caching and bounded visibility processing.
- No authoritative server-world block replacement to hide ores; filtering is applied to data sent to individual clients.

Feature availability and integration support can differ by branch. See the branch-specific documentation and source.

## Minecraft 1.21.11 branch status

The `main` branch targets Minecraft 1.21.11, NeoForge 21.11.48 and Java 21. It excludes Create, Sable, Sable Companion and Aeronautics. The internal `SubLevelCompatibility` class is a dependency-free vanilla-coordinate compatibility adapter; it does not provide Sable integration.

The user-reported development validation includes a successful Gradle build and client launch, Mixin application checks in logs, and Spark profiling on a one-player integrated server. These results are useful development evidence, not a substitute for dedicated-server, multi-player or complete security regression tests. See [`PORT-STATUS-RU.md`](PORT-STATUS-RU.md).

## Build on Windows

Use the JDK version listed for the selected branch. From that branch's project root:

```powershell
java -version
.\gradlew.bat --version
.\gradlew.bat --no-daemon --no-configuration-cache clean build
```

For local runtime checks where supported by the branch:

```powershell
.\gradlew.bat --no-daemon --no-configuration-cache runClient
.\gradlew.bat --no-daemon --no-configuration-cache runServer
```

A successful build does not by itself prove that every Mixin, packet path or gameplay protection works. Review the test plan and inspect runtime logs.

## Current validation priorities for 1.21.11

- Dedicated-server startup and clean cold-start resource metadata validation.
- Multi-player isolation: different players must receive independently personalized data.
- Direct START/STOP/ABORT mining actions against hidden ores.
- Individual and bundled block/section/block-entity update paths.
- TNT and creeper explosions, item drops, sounds and particles as possible information side channels.
- Protected containers, chunk watch/unwatch, reconnects and dimension changes.
- Performance under repeatable chunk-generation and multi-player workloads.

Do not interpret the development status as a claim that every item above has passed.

## Performance notes

A supplied Spark capture during fast chunk flight on a one-player integrated server reported 19.93 TPS over 5 minutes, 7.33 ms median MSPT, 54 ms 95th-percentile MSPT and 458 ms maximum MSPT. This is one workload-specific capture, not a dedicated-server benchmark or a guarantee for other hardware/player counts.

## License

The original AntiESP source code is licensed under the MIT License. See [`LICENSE`](LICENSE). Third-party components retain their own licenses and notices; see [`THIRD-PARTY-NOTICES.md`](THIRD-PARTY-NOTICES.md).
