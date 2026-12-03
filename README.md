# AntiESP — Minecraft 1.20.1 / NeoForge

**Minecraft 1.20.1 · NeoForge 47.1.106 · Java 17**

AntiESP is a server-side anti-ESP / anti-Xray protection mod. It sends
personalized chunk and block-state data to each player while keeping the
authoritative server world unchanged. It is a protection mod, not an X-Ray
client.

## License

AntiESP's original source code is licensed under the MIT License. See
[`LICENSE`](LICENSE). Third-party components retain their own licenses; see
[`THIRD-PARTY-NOTICES.md`](THIRD-PARTY-NOTICES.md).

## Current release scope

- Per-player ore masking and visibility checks.
- Individual ore visibility checks; connected veins are not automatically revealed.
- Temporary reveal retention: turning the camera does not hide an already revealed ore; it is hidden again when the player moves beyond the configured range or the chunk is no longer tracked.
- Protected-container masking and interaction/mining protection for supported container families.
- Sanitization of vanilla block, section, block-entity, block-event, level-event, particle, sound and bundle packet paths.
- The current audit has identified an unfiltered explosion affected-block list and possible item-drop entity side channel. The current tree is a release candidate, not a final security-certified release; see `RELEASE-BLOCKERS-RU.md`.
- Optional Create 6.0.8 integration for Minecraft 1.20.1 / NeoForge.

## Create behavior and explicit security exception

While a Create contraption is assembled or moving, its real ore states are sent to every observing client. AntiESP does not rewrite Create's contraption spawn NBT or block-change payloads. After disassembly, the post-restoration hook re-registers the restored ore positions with the ordinary per-player visibility manager. Consequently, client-side X-Ray software can inspect ore inside a moving contraption. This behavior is intentional and was selected to preserve the real ore appearance on moving machines.

Create is optional. Without Create, the base AntiESP protection remains available. Create development dependencies are not shaded or Jar-in-Jar bundled into AntiESP's production JAR. End users install Create separately.

## Not included in the 1.20.1 release

Sable and Aeronautics integrations are intentionally omitted from this release. They are not declared as dependencies and no Sable Companion classes or service providers are packaged.

## Build from source

Requirements: JDK 17 and an internet connection for Gradle dependencies.

```powershell
java -version
.\gradlew.bat --no-daemon --no-configuration-cache clean build
.\scripts\verify-release.ps1
```

## Release identity

- Mod ID: `antiesp` (keep unchanged).
- Display name: `AntiESP (Anti-Xray Protection)`.
- Target: Minecraft 1.20.1 / NeoForge 47.1.106 / Java 17.
- Optional compatibility: Create 6.0.8.
- License: MIT.

## Important validation note

A successful Gradle build proves compilation and packaging, not every runtime/network security property. Do not publish this candidate while `RELEASE-BLOCKERS-RU.md` lists open blockers. Complete the release test matrix in `RELEASE-TEST-PLAN-RU.md`, especially explosion/drop packet checks, multiplayer packet checks, long-session memory checks, and profiling with large container counts.
