package com.example.examplemod;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.Vec3;

/**
 * Dependency-free compatibility seam retained so the core visibility code
 * does not need a broad refactor while optional sub-level integrations are
 * deliberately excluded from the first 1.21.11 port.
 *
 * This implementation represents ordinary vanilla world coordinates only.
 * It never loads optional mods and never transforms authoritative positions.
 */
public final class SubLevelCompatibility {

    private SubLevelCompatibility() {
    }

    public static boolean isInSubLevel(Level level, BlockPos pos) {
        return false;
    }

    public static boolean isSpecialSubLevelChunk(LevelChunk chunk) {
        return false;
    }

    public static boolean isInPlayerSpecialSubLevelContext(
            ServerPlayer player, Level level, BlockPos pos) {
        return false;
    }

    public static Vec3 projectToGlobal(Level level, BlockPos pos) {
        return pos == null ? Vec3.ZERO : Vec3.atCenterOf(pos);
    }

    public static Vec3 projectToGlobal(Level level, Vec3 pos) {
        return pos == null ? Vec3.ZERO : pos;
    }

    public static double distanceSquared(
            ServerLevel level, Vec3 eye, BlockPos pos) {
        if (eye == null || pos == null) {
            return Double.POSITIVE_INFINITY;
        }
        return eye.distanceToSqr(Vec3.atCenterOf(pos));
    }

    public static Vec3 projectToContainingSubLevel(
            ServerLevel level, Vec3 globalPosition, BlockPos targetPos) {
        return globalPosition;
    }
}
