package com.example.examplemod;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.state.BlockState;

import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.event.level.BlockEvent;

/**
 * Registers player-placed ores as fresh ore for that player.
 */
public final class PlayerOrePlacementHandler {

    @SubscribeEvent
    public void onEntityPlace(
            BlockEvent.EntityPlaceEvent event
    ) {
        if (event.isCanceled()) {
            return;
        }

        if (!(event.getEntity()
                instanceof ServerPlayer player)) {

            return;
        }

        BlockState placedState =
                event.getPlacedBlock();

        if (!ProtectedBlockSanitizer.isOre(
                placedState
        )) {
            return;
        }

        OreVisibilityManager manager =
                ContainerGuard.getOreVisibilityManager();

        if (manager == null) {
            return;
        }

        BlockPos pos =
                event.getPos();

        manager.markPlayerPlacedOre(
                player,
                pos,
                placedState
        );
    }
}