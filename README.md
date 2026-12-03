# AntiESP 1.0.0 — Minecraft 1.21.1 / NeoForge

AntiESP is a server-side anti-Xray and protected-container mod for Minecraft
1.21.1 / NeoForge. It sends player-specific chunk and block-state views while
leaving the authoritative server world unchanged.

**Project version:** `1.0.0`

**Target environment:** Minecraft `1.21.1`, NeoForge `21.1.250`, Java `21`.

## Compatibility

### Required

- Minecraft 1.21.1.
- NeoForge in the declared range `[21.1.240, 21.2)`.
- Java 21.

### Optional integrations

- **Create** (`modId=create`): optional metadata range `[6.0.10, 6.1)`. The
  Create API is a `compileOnly` dependency and Create classes are not bundled
  into AntiESP. The integration Mixin is gated by `requiredMods=["create"]`.
  The tested reference version was Create 6.0.10.
- **Sable** (`modId=sable`): optional metadata range `[2.0.5, 2.1)`. Sable
  Companion 1.6.0 is bundled inside the `-all.jar` through Jar-in-Jar and
  provides the fallback API when the Sable mod is absent. The tested Sable
  reference version was 2.0.6.
- Create Aeronautics, Offroad, Simulated, Flywheel and Ponder are not declared
  as direct AntiESP dependencies. Their presence in a combined profile does
  not imply that every feature of each addon has a dedicated integration.

The base mod is designed to run without Create and without Sable. The recorded
client logs show successful initialization both with the main integrations
present and with both absent. A later packaged-JAR launch also confirmed that
`antiesp-1.0.0-rc1-all.jar` discovers the embedded Sable Companion when Create
and Sable are absent.

## Installation

Install **one** file in the `mods` folder:

```text
antiesp-1.0.0-all.jar
```

Use the `-all.jar` artifact. Do not install both the `-all.jar` and a regular
non-`all` JAR. The `-all.jar` contains Sable Companion 1.6.0. Create and Sable
remain optional mods; neither is required for the core protection.

## Build from source (Windows)

Requirements: JDK 21 and network access to the configured Gradle/plugin and
mod dependency repositories. The repository includes the Gradle 9.2.1 Wrapper.
Run these commands from the project root:

```powershell
.\gradlew.bat --stop
.\gradlew.bat --no-daemon --no-configuration-cache clean build
python scripts\verify_release_artifact.py --jar build\libs\antiesp-1.0.0-all.jar
```

The expected distributable is:

```text
build\libs\antiesp-1.0.0-all.jar
```

The verification script checks ore-privacy invariants, Mixin annotations,
Mixin JSON registration, optional Create/Sable dependency metadata, the
independent paletted-container copy, and the packaged JAR. A passing static
verification is not a substitute for gameplay testing.

## Protection and performance notes

- Ore is personalized per player; the authoritative server block states are
  not changed to hide ore.
- A visible ore block does not reveal an entire connected vein. Every ore
  position must independently pass the normal reveal pipeline or an explicitly
  retained proximity/placement/restoration exception.
- Hidden containers are protected through the block/entity packet and
  interaction guards; the acceptance/regression plan documents the scenarios.
- The independent `PalettedContainer` copy (`recreate` plus `write/read`) is
  retained to avoid palette-resize corruption.
- Candidate processing uses a shared near-to-far cache and independent cursors.
  Personalized chunk serialization batches ore registration and visibility
  checks.
- The established LOS sample points and per-tick visibility budgets were not
  reduced by the performance optimization.

## Recorded validation evidence

The project operator reports completion of the 9/9 pre-release acceptance
checklist. The latest supplied Spark capture reports median MSPT `8.49 ms` and
95th-percentile MSPT `35.5 ms`; the capture was from the integrated server via
`runClient`, not a dedicated-server benchmark. The operator attributes the rare
largest spikes to actions such as changing render distance or minimizing the
game, rather than ordinary gameplay.

The packaged RC1 `-all.jar` was launched under NeoForge 21.1.250 with Create and
Sable absent. The log shows the embedded `sable-companion-common-1.21.1-1.6.0`
Jar-in-Jar dependency, `ContainerGuard initialized`, world creation, player
login, save, and clean shutdown. This confirms the packaged launch path; it
cannot prove every possible gameplay/modpack interaction.

See:

- `PATCH_NOTES.md` — cumulative changes through 1.0.0.
- `docs/RELEASE_1.0.0.md` — final release record and build sign-off.
- `docs/RELEASE_TEST_PLAN.md` — recorded acceptance evidence and future
  regression scenarios.
- `docs/PERFORMANCE_OPTIMIZATION_STAGE_1-4.md` — performance changes and
  measurement context.
- `docs/RELEASE_CANDIDATE.md` — historical RC1 packaging record.

## License

AntiESP's original source code is licensed under the MIT License. See
[`LICENSE`](LICENSE). Third-party components retain their own licenses; see
[`THIRD-PARTY-NOTICES.md`](THIRD-PARTY-NOTICES.md).

`TEMPLATE_LICENSE.txt` remains applicable to NeoForged MDK template files and
must be kept with those files. It is a separate notice and is not replaced by
the AntiESP MIT license.
