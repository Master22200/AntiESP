package com.example.examplemod;

import dev.ryanhcode.sable.companion.SableCompanion;
import dev.ryanhcode.sable.companion.SubLevelAccess;
import dev.ryanhcode.sable.companion.math.JOMLConversion;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Position;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.Vec3;

import org.joml.Vector3d;

/**
 * Sable compatibility layer used only for AntiESP visibility calculations.
 *
 * The authoritative BlockPos is never changed. Coordinates are converted
 * only when calculating physical distance, view direction, or LOS.
 */
public final class SableOreIntegration {

    private SableOreIntegration() {
    }

    /**
     * Returns true when the specified block position belongs
     * to a Sable sub-level.
     */
    public static boolean isInSubLevel(
            Level level,
            BlockPos pos
    ) {
        if (level == null || pos == null) {
            return false;
        }

        return SableCompanion.INSTANCE.getContaining(level, pos) != null;
    }

    /**
     * Returns true when the specified chunk belongs
     * to a Sable sub-level.
     */
    public static boolean isSableSubLevelChunk(
            LevelChunk chunk
    ) {
        if (chunk == null) {
            return false;
        }

        Level level = chunk.getLevel();

        if (level == null) {
            return false;
        }

        ChunkPos chunkPos = chunk.getPos();

        return SableCompanion.INSTANCE.getContaining(
                level,
                chunkPos
        ) != null;
    }

    /**
     * Returns true while a player is associated with a Sable sub-level, either
     * by being physically contained in one or by tracking/riding a sub-level.
     * Candidate-cache pruning uses this conservative signal because ordinary
     * world-space section bounds are not valid for transformed Sable distances.
     */
    public static boolean isPlayerInSubLevelContext(
            ServerPlayer player,
            ServerLevel level
    ) {
        if (player == null || level == null || level != player.serverLevel()) {
            return false;
        }

        if (SableCompanion.INSTANCE.getTrackingOrVehicleSubLevel(player) != null) {
            return true;
        }

        return SableCompanion.INSTANCE.getContaining(level, player.blockPosition()) != null;
    }

    /**
     * Returns true only when the target position belongs to the Sable
     * context currently tracked/occupied by this player.
     */
    public static boolean isInPlayerSableContext(
            ServerPlayer player,
            Level level,
            BlockPos pos
    ) {
        if (player == null || level == null || pos == null) {
            return false;
        }

        if (level != player.serverLevel()) {
            return false;
        }

        SubLevelAccess positionSubLevel =
                SableCompanion.INSTANCE.getContaining(level, pos);

        SubLevelAccess playerSubLevel =
                SableCompanion.INSTANCE.getTrackingOrVehicleSubLevel(player);

        if (positionSubLevel != null) {
            if (playerSubLevel != null
                    && sameSubLevel(positionSubLevel, playerSubLevel)) {
                return true;
            }

            SubLevelAccess playerContaining =
                    SableCompanion.INSTANCE.getContaining(
                            level,
                            player.blockPosition()
                    );

            return playerContaining != null
                    && sameSubLevel(positionSubLevel, playerContaining);
        }

        return playerSubLevel != null
                && playerSubLevel.boundingBox().contains(
                        pos.getX() + 0.5D,
                        pos.getY() + 0.5D,
                        pos.getZ() + 0.5D
                );
    }

    private static boolean sameSubLevel(
            SubLevelAccess first,
            SubLevelAccess second
    ) {
        return first.getUniqueId().equals(second.getUniqueId());
    }

    public static Vec3 projectToGlobal(
            Level level,
            BlockPos pos
    ) {
        if (level == null || pos == null) {
            return Vec3.ZERO;
        }

        /*
         * Use the Position overload instead of the deprecated Vec3 overload.
         * Preserve block-center coordinates for visibility calculations.
         */
        Position centeredPosition = Vec3.atCenterOf(pos);

        return SableCompanion.INSTANCE.projectOutOfSubLevel(
                level,
                centeredPosition
        );
    }

    public static Vec3 projectToGlobal(
            Level level,
            Vec3 pos
    ) {
        if (level == null || pos == null) {
            return Vec3.ZERO;
        }

        /*
         * Vec3 implements Position. The cast selects the current API overload.
         */
        return SableCompanion.INSTANCE.projectOutOfSubLevel(
                level,
                (Position) pos
        );
    }

    public static double distanceSquared(
            ServerLevel level,
            Vec3 eye,
            BlockPos pos
    ) {
        if (level == null || eye == null || pos == null) {
            return Double.POSITIVE_INFINITY;
        }

        return SableCompanion.INSTANCE.distanceSquaredWithSubLevels(
                level,
                eye,
                Vec3.atCenterOf(pos)
        );
    }

    public static Vec3 projectToContainingSubLevel(
            ServerLevel level,
            Vec3 globalPosition,
            BlockPos targetPos
    ) {
        if (level == null
                || globalPosition == null
                || targetPos == null) {
            return globalPosition;
        }

        SubLevelAccess subLevel =
                SableCompanion.INSTANCE.getContaining(level, targetPos);

        if (subLevel == null) {
            return globalPosition;
        }

        Vector3d transformed =
                JOMLConversion.toJOML(globalPosition);

        subLevel.logicalPose()
                .transformPositionInverse(transformed);

        return JOMLConversion.toMojang(transformed);
    }
}