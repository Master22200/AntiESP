package com.example.examplemod;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

public final class HiddenContainerInteractionGuard {

    @SubscribeEvent
    public void onRightClickBlock(
            PlayerInteractEvent.RightClickBlock event
    ) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }

        Level level = event.getLevel();
        BlockPos pos = event.getPos();

        /*
         * optional sub-level owns interaction routing inside the player's current
         * tracking/vehicle sub-level. Do not run the ordinary-world
         * AntiESP container guard there.
         */
        if (SubLevelCompatibility.isInPlayerSpecialSubLevelContext(
                player,
                level,
                pos
        )) {
            return;
        }

        BlockState state =
                level.getBlockState(
                        pos
                );

        BlockEntity blockEntity =
                level.getBlockEntity(
                        pos
                );

        if (!ProtectedContainerRegistry.isProtectedContainer(
                state,
                blockEntity
        )) {
            return;
        }

        BarrelVisibilityManager manager =
                ContainerGuard
                        .getBarrelVisibilityManager();

        boolean visible =
                manager != null
                        && manager.isBarrelVisible(
                        player,
                        pos
                );

        if (visible) {
            return;
        }

        event.setCancellationResult(
                InteractionResult.FAIL
        );

        event.setCanceled(true);
    }
}
