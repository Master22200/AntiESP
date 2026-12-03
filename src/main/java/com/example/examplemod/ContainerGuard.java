package com.example.examplemod;

import org.slf4j.Logger;

import com.mojang.logging.LogUtils;

import net.minecraft.server.level.ServerPlayer;

import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;

import net.neoforged.neoforge.common.NeoForge;

@Mod(ContainerGuard.MODID)
public class ContainerGuard {

    public static final String MODID = "antiesp";

    public static final Logger LOGGER =
            LogUtils.getLogger();

    private static final BarrelVisibilityManager
            BARREL_VISIBILITY_MANAGER =
            new BarrelVisibilityManager();

    private static final OreVisibilityManager
            ORE_VISIBILITY_MANAGER =
            new OreVisibilityManager();

    private static final PlayerOrePlacementHandler
            PLAYER_ORE_PLACEMENT_HANDLER =
            new PlayerOrePlacementHandler();

    private static final HiddenContainerInteractionGuard
            HIDDEN_CONTAINER_INTERACTION_GUARD =
            new HiddenContainerInteractionGuard();

    private static final HiddenContainerMiningGuard
            HIDDEN_CONTAINER_MINING_GUARD =
            new HiddenContainerMiningGuard();

    @SuppressWarnings("java:S1118")
    public ContainerGuard(ModContainer modContainer) {

        NeoForge.EVENT_BUS.register(
                BARREL_VISIBILITY_MANAGER
        );

        NeoForge.EVENT_BUS.register(
                ORE_VISIBILITY_MANAGER
        );

        NeoForge.EVENT_BUS.register(
                PLAYER_ORE_PLACEMENT_HANDLER
        );

        NeoForge.EVENT_BUS.register(
                HIDDEN_CONTAINER_INTERACTION_GUARD
        );

        NeoForge.EVENT_BUS.register(
                HIDDEN_CONTAINER_MINING_GUARD
        );

        LOGGER.info(
                "ContainerGuard initialized"
        );
    }

    public static BarrelVisibilityManager getBarrelVisibilityManager() {
        return BARREL_VISIBILITY_MANAGER;
    }

    public static OreVisibilityManager getOreVisibilityManager() {
        return ORE_VISIBILITY_MANAGER;
    }

    public static void clearPlayerOreData(
            ServerPlayer player
    ) {
        ORE_VISIBILITY_MANAGER.clearPlayer(
                player
        );
    }
}