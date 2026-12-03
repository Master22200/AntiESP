#!/usr/bin/env python3
"""Static and property checks for the AntiESP 1.20.1 optimization transfer.

This is not a Java compiler or Minecraft gameplay test.
"""
from __future__ import annotations

import math
import random
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
ORE = ROOT / "src/main/java/com/example/examplemod/OreVisibilityManager.java"
SERIALIZER = ROOT / "src/main/java/com/example/examplemod/PersonalizedChunkSerializer.java"


def require(condition: bool, message: str) -> None:
    if not condition:
        raise SystemExit(f"FAIL: {message}")
    print(f"PASS: {message}")


def minimum_cell_gap(cell_offset: int) -> int:
    return max(0, (abs(cell_offset) - 1) * 16)


def check_geometry_prefilter() -> None:
    rng = random.Random(120101)
    trials = 250_000
    checked = 0
    for _ in range(trials):
        player_x = rng.random() * 16.0
        player_z = rng.random() * 16.0
        player_eye_y = rng.uniform(-64.0, 320.0)
        block_x = rng.randint(-80, 95) + 0.5
        block_y = rng.randint(-80, 400) + 0.5
        block_z = rng.randint(-80, 95) + 0.5

        dx = block_x - player_x
        dy = block_y - player_eye_y
        dz = block_z - player_z
        actual_sqr = dx * dx + dy * dy + dz * dz
        if actual_sqr > 64.0 * 64.0:
            continue

        player_chunk_x = math.floor(player_x / 16.0)
        player_chunk_z = math.floor(player_z / 16.0)
        player_section_y = math.floor(player_eye_y / 16.0)
        target_chunk_x = math.floor(block_x / 16.0)
        target_chunk_z = math.floor(block_z / 16.0)
        target_section_y = math.floor(block_y / 16.0)

        off_x = target_chunk_x - player_chunk_x
        off_z = target_chunk_z - player_chunk_z
        off_y = target_section_y - player_section_y

        require_range = max(abs(off_x), abs(off_z), abs(off_y)) <= 4
        min_sqr = (
            minimum_cell_gap(off_x) ** 2
            + minimum_cell_gap(off_z) ** 2
            + minimum_cell_gap(off_y) ** 2
        )
        if not (require_range and min_sqr <= 64.0 * 64.0):
            raise SystemExit(
                "FAIL: conservative cell prefilter excluded a sampled in-radius position "
                f"(offsets={off_x},{off_y},{off_z}, minSqr={min_sqr}, actualSqr={actual_sqr})"
            )
        checked += 1

    print(f"PASS: geometry property test checked {checked:,} in-radius positions")


def main() -> None:
    ore = ORE.read_text(encoding="utf-8")
    serializer = SERIALIZER.read_text(encoding="utf-8")

    require("Map<Long, Map<Integer, Set<BlockPos>>> oresByChunk" in ore,
            "ore index uses chunk -> sectionY -> positions")
    require("computeIfAbsent(sectionY, ignored -> new HashSet<>())" in ore,
            "ore registration inserts into the vertical-section index")
    require("chunkSections.remove(sectionY)" in ore and "data.oresByChunk.remove(chunkKey)" in ore,
            "ore removal prunes empty sections and chunks")
    require("Map<Integer, Set<BlockPos>> oresBySection = data.oresByChunk.remove(chunkKey)" in ore,
            "chunk-unwatch removes the nested index and cleans player state")
    require("priorityAnchorSectionY" in ore and "minimumCellGap" in ore,
            "candidate cache invalidates on X/Z chunk and eye-section changes")
    require("LOOK_PRIORITY_REFRESH_DISTANCE" not in ore,
            "old fixed eight-block cache refresh threshold is removed")
    require("return !data.revealedOres.contains(pos);" in ore,
            "canonical nested index avoids duplicate tracked-set lookup during cache build")

    require("copyPalettedContainerForMutation(originalStates)" in serializer,
            "serializer starts from a complete independent palette copy")
    require("originalSection.maybeHas(ORE_BLOCK_PREDICATE)" in serializer,
            "sections without ores skip the 4096-position ore scan")
    require("source.write(buffer);" in serializer and "copy.read(buffer);" in serializer,
            "palette copy preserves complete palette/storage through packet-format round trip")
    require("if (buffer.isReadable())" in serializer and "buffer.release();" in serializer,
            "palette-copy buffer consumption is checked and released")
    require("destinationStates.set(localX, localY, localZ, replacement);" in serializer,
            "serializer writes only hidden ore positions that actually change")
    require("for (int localY = 0; localY < 16; localY++)" in serializer,
            "source palette still receives a coordinate-aware single scan when ores exist")

    require((ROOT / "src/main/java/com/example/examplemod/CreateContraptionIntegration.java").is_file(),
            "Create integration source remains in the project")
    require((ROOT / "src/main/java/com/example/examplemod/HiddenOreMiningGuard.java").is_file(),
            "hidden-ore mining guard remains in the project")
    require((ROOT / "src/main/java/com/example/examplemod/mixin/CreateContraptionMixin.java").is_file(),
            "Create mixin source remains in the project")

    check_geometry_prefilter()
    print("\nAll optimization-transfer static checks passed.")
    print("Reminder: this is not a Gradle compile, Mixin runtime, or gameplay test.")


if __name__ == "__main__":
    main()
