package com.example.examplemod;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;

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
         * Sable owns interaction routing inside the player's current
         * tracking/vehicle sub-level. Do not run the ordinary-world
         * AntiESP container guard there.
         */
        if (SableOreIntegration.isInPlayerSableContext(
                player,
                level,
                pos
        )) {
            return;
        }

        BlockState state =
                ProtectedBlockSanitizer.getLoadedBlockState(level, pos);

        // An interaction on an unloaded chunk must not make the guard
        // synchronously request that chunk. Vanilla cannot use it either.
        if (state == null) {
            event.setCancellationResult(InteractionResult.FAIL);
            event.setCanceled(true);
            return;
        }

        BlockEntity blockEntity =
                ProtectedBlockSanitizer.getLoadedBlockEntity(level, pos);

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
