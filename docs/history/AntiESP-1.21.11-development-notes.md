# AntiESP 1.21.11 вЂ” development history

This file keeps a concise historical record of the initial port and the dev.2 optimization pass. Current project status is maintained in the root `PORT-STATUS-RU.md`; release-facing changes are maintained in `CHANGELOG.md`.

## dev.1 вЂ” first core-only source adaptation

- Retargeted the core project to Minecraft 1.21.11 and NeoForge 21.11.48.
- Updated the build toolchain and mappings for the 1.21.11 development environment.
- Migrated identifier API usage and updated particle-packet reconstruction to preserve its flags.
- Rechecked chunk sender, packet-send, player-action and chunk-data accessor targets against the 1.21.11 API.
- Removed Create and Sable external integrations from this core-only branch.
- Added a dependency-free vanilla-coordinate compatibility seam.

## dev.2 вЂ” candidate-cache and chunk-serialization optimization

- Reorganized the per-player ore index as `chunk -> sectionY -> Set<BlockPos>`. Add, remove and chunk-unwatch paths maintain the nested index alongside tracked ore membership.
- Candidate rebuilding now visits nearby chunk columns and only ore-bearing vertical sections whose conservative cell bounds can intersect the 64-block discovery range. Exact distance, view-cone and LOS checks remain in candidate processing.
- Rebuild invalidation now follows X/Z chunk changes, eye-height section changes and relevant tracked/revealed membership changes. Movement by eight blocks inside the same cell no longer forces a rebuild on its own.
- Removed a redundant tracked-set membership lookup while traversing the canonical ore index; retained stale-entry validation during processing.
- Added an early palette check so sections copied only for container handling can skip the 4096-position ore scan when no ore state is present.
- The independent resize-safe `PalettedContainer` copy path was retained.

## Resource metadata correction

The initial dev.2 metadata experiment was revised. The current source and processed resource use `min_format: [75, 0]` and `max_format: [75, 0]`; the final file does not contain `pack_format` or `supported_formats`. A previous `supported_formats` warning in `latest.log` belongs to the earlier metadata revision, not the current source. The user confirmed no repeat of the metadata error after the last F3+T resource reload; a fresh cold-start check with the final clean release artifact remains part of release validation.

## Validation history

The preparation environment could not resolve `services.gradle.org`, so its local build attempt was unavailable. Subsequently, the project operator reported successful Windows `compileJava` and `clean build`, launched the client, and supplied dev.2 Spark profiles. These later local results supersede the initial preparation-environment limitation. They do not replace dedicated-server, multi-player or complete security regression testing.
