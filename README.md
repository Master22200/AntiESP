# AntiESP — Server-Side Minecraft Protection

AntiESP is a server-side NeoForge mod designed to reduce X-ray and ESP information leaks. It personalizes outgoing chunk and block-state data for each player while keeping the authoritative server world unchanged.

> **Current source snapshot:** Minecraft 1.21.11 / NeoForge 21.11.48, development version `1.0.0-1.21.11-dev.2`. This repository branch is a core-only development port. It is not presented as a final stable release.

## Planned branch layout

| Intended branch | Minecraft | Loader | Java | Integrations planned for that branch |
|---|---|---|---|---|
| `main` | 1.21.11 | NeoForge 21.11.48 | 21 | Core-only; no Create or Sable integration |
| `mc-1.21.1` | 1.21.1 | NeoForge | 21 | Create/Sable support maintained in its own source line |
| `mc-1.20.1` | 1.20.1 | NeoForge | 17 | Create 6.0.8 integration maintained in its own source line |

The repository is being organized into these independent branches. Until a branch is published, treat its row as the intended layout rather than proof that the remote branch already exists. API, loader and integration support are branch-specific; do not copy source files between branches without adapting and testing them.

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
