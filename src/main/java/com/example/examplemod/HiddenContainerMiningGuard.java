package com.example.examplemod;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;

public final class HiddenContainerMiningGuard {

    @SubscribeEvent
    public void onLeftClickBlock(
            PlayerInteractEvent.LeftClickBlock event
    ) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }

        Level level =
                event.getLevel();

        BlockPos pos =
                event.getPos();

        /*
         * Sable/Aeronautics:
         *
         * AntiESP completely ignores mining interaction
         * inside the player's current Sable context.
         */
        if (SableOreIntegration.isInPlayerSableContext(
                player,
                level,
                pos
        )) {
            return;
        }

        if (!isHiddenContainer(
                player,
                level,
                pos
        )) {
            return;
        }

        /*
         * Ordinary AntiESP hidden container.
         *
         * Prevent the normal interaction/mining pipeline.
         */
        event.setCanceled(true);
    }

    /**
     * Checks whether a container is hidden from this player.
     *
     * The Level comes from the authoritative interaction event.
     */
    public static boolean isHiddenContainer(
            ServerPlayer player,
            Level level,
            BlockPos pos
    ) {
        if (player == null
                || level == null
                || pos == null) {
            return false;
        }

        /*
         * Sable/Aeronautics is outside ordinary AntiESP
         * container protection.
         */
        if (SableOreIntegration.isInPlayerSableContext(
                player,
                level,
                pos
        )) {
            return false;
        }

        BlockState serverState =
                ProtectedBlockSanitizer.getLoadedBlockState(level, pos);

        // Packet handling runs before vanilla's ordinary reach/chunk checks.
        // Do not synchronously load a chunk for an untrusted client position.
        if (serverState == null) {
            return true;
        }

        BlockEntity blockEntity =
                ProtectedBlockSanitizer.getLoadedBlockEntity(level, pos);

        if (!ProtectedContainerRegistry.isProtectedContainer(
                serverState,
                blockEntity
        )) {
            return false;
        }

        BarrelVisibilityManager manager =
                ContainerGuard.getBarrelVisibilityManager();

        if (manager == null) {
            return true;
        }

        return !manager.isBarrelVisible(
                player,
                level,
                pos
        );
    }

    /**
     * Compatibility overload for existing AntiESP code.
     */
    public static boolean isHiddenContainer(
            ServerPlayer player,
            BlockPos pos
    ) {
        if (player == null
                || pos == null) {
            return false;
        }

        return isHiddenContainer(
                player,
                player.serverLevel(),
                pos
        );
    }
}