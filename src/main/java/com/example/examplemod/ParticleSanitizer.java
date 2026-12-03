package com.example.examplemod;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

public final class ParticleSanitizer {

    private ParticleSanitizer() {
    }

    /**
     * Returns a sanitized particle option for a protected ore.
     *
     * null means that the original particle may be sent unchanged.
     */
    public static ParticleOptions sanitize(
            ServerPlayer player,
            double x,
            double y,
            double z,
            ParticleOptions particle
    ) {
        if (player == null || particle == null) {
            return null;
        }

        if (!(particle instanceof BlockParticleOption blockParticle)) {
            return null;
        }

        BlockState particleState =
                blockParticle.getState();

        if (particleState == null) {
            return null;
        }

        if (!ProtectedBlockSanitizer.isOre(
                particleState
        )) {
            return null;
        }

        BlockPos particlePos =
                BlockPos.containing(
                        x,
                        y,
                        z
                );

        OreVisibilityManager oreVisibilityManager =
                ContainerGuard
                        .getOreVisibilityManager();

        boolean visible =
                oreVisibilityManager != null
                        && oreVisibilityManager.isOreVisible(
                        player,
                        particlePos
                );

        if (visible) {
            return null;
        }

        BlockState replacement =
                ProtectedBlockSanitizer.getOreReplacementState(
                        player.serverLevel(),
                        particleState
                );

        return new BlockParticleOption(
                blockParticle.getType(),
                replacement
        );
    }

    /**
     * Returns true when the particle itself contains a protected
     * container block state and the corresponding container is hidden.
     */
    public static boolean shouldSuppressContainerParticle(
            ServerPlayer player,
            double x,
            double y,
            double z,
            ParticleOptions particle
    ) {
        if (player == null || particle == null) {
            return false;
        }

        if (!(particle instanceof BlockParticleOption blockParticle)) {
            return false;
        }

        BlockState particleState =
                blockParticle.getState();

        if (particleState == null) {
            return false;
        }

        if (!ProtectedContainerRegistry.isProtectedContainer(
                particleState
        )) {
            return false;
        }

        BlockPos particlePos =
                BlockPos.containing(
                        x,
                        y,
                        z
                );

        BlockState serverState =
                ProtectedBlockSanitizer.getLoadedBlockState(
                        player.serverLevel(),
                        particlePos
                );

        // A container particle at an unloaded/unverifiable position is
        // suppressed rather than trusted. This path must never load chunks.
        if (serverState == null) {
            return true;
        }

        BlockEntity blockEntity =
                ProtectedBlockSanitizer.getLoadedBlockEntity(
                        player.serverLevel(),
                        particlePos
                );

        if (!ProtectedContainerRegistry.isProtectedContainer(
                serverState,
                blockEntity
        )) {
            return false;
        }

        BarrelVisibilityManager manager =
                ContainerGuard.getBarrelVisibilityManager();
        return manager == null
                || !manager.isBarrelVisible(player, particlePos);
    }
}