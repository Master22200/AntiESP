# Changelog

This file records notable source and development changes. Development snapshots are not stable releases unless explicitly marked as such.

## Minecraft 1.21.11 — development snapshots

### dev.2 — candidate-cache and chunk-serialization optimization

- Reorganized the per-player ore index from chunk-to-positions into chunk-to-section-to-positions, allowing candidate rebuilds to visit ore-bearing vertical sections only.
- Updated the nested index together with the tracked-position set when ore entries are added, removed or chunks are unwatched.
- Changed candidate-cache rebuild conditions to player X/Z chunk changes, eye-height section changes and relevant tracked/revealed membership changes; movement within the same chunk-section cell no longer forces a rebuild solely after an eight-block displacement.
- Removed a redundant tracked-set membership lookup while iterating the canonical ore index; retained candidate validity checks during processing.
- Added an early palette check so a section copied only for container handling can skip the full 4096-position ore scan when its palette contains no ore state.
- Preserved the independent, resize-safe `PalettedContainer` copy path.
- Corrected the 1.21.11 `pack.mcmeta` to use `min_format` and `max_format` `[75, 0]`; the current file does not use the obsolete `pack_format` or `supported_formats` fields.

### dev.1 — first core-only 1.21.11 adaptation

- Retargeted the core project to Minecraft 1.21.11 and NeoForge 21.11.48.
- Updated the build toolchain and mappings for the 1.21.11 development environment.
- Migrated identifier API usage and updated particle-packet reconstruction to preserve its flags.
- Rechecked the chunk sender, packet send, player-action and chunk-data accessor targets for the new API.
- Removed Create and Sable external integrations from this 1.21.11 core-only branch; those integrations remain in their respective older-version branches.

## Earlier version history

Historical notes for the original Minecraft 1.21.1 baseline are kept in [`docs/history/AntiESP-1.21.1-1.0.0-PATCH_NOTES.md`](docs/history/AntiESP-1.21.1-1.0.0-PATCH_NOTES.md). Development notes for the first 1.21.11 port are in [`docs/history/AntiESP-1.21.11-development-notes.md`](docs/history/AntiESP-1.21.11-development-notes.md).

## Stable releases

No stable 1.21.11 release is declared by this development changelog. Stable release entries will be added after the release artifact and required regression tests are verified.
