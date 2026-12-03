package com.example.examplemod;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.Vec3;

/**
 * Dependency-free no-op compatibility facade for shared AntiESP code.
 *
 * Sable and Aeronautics integrations are intentionally excluded from the
 * Minecraft 1.20.1 release. Every method therefore preserves ordinary
 * world coordinates and returns false for sub-level membership.
 */
public final class SableOreIntegration {

    private SableOreIntegration() {
    }

    public static boolean isInSubLevel(Level level, BlockPos pos) {
        return false;
    }

    public static boolean isSableSubLevelChunk(LevelChunk chunk) {
        return false;
    }

    public static boolean isInPlayerSableContext(ServerPlayer player, Level level, BlockPos pos) {
        return false;
    }

    public static Vec3 projectToGlobal(Level level, BlockPos pos) {
        return pos == null ? Vec3.ZERO : Vec3.atCenterOf(pos);
    }

    public static Vec3 projectToGlobal(Level level, Vec3 pos) {
        return pos == null ? Vec3.ZERO : pos;
    }

    public static double distanceSquared(ServerLevel level, Vec3 eye, BlockPos pos) {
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
