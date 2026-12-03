package com.example.examplemod;

import org.slf4j.Logger;

import com.mojang.logging.LogUtils;

import net.minecraft.server.level.ServerPlayer;

import net.minecraftforge.fml.ModContainer;
import net.minecraftforge.fml.common.Mod;

import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TagsUpdatedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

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

        MinecraftForge.EVENT_BUS.register(this);

        MinecraftForge.EVENT_BUS.register(
                BARREL_VISIBILITY_MANAGER
        );

        MinecraftForge.EVENT_BUS.register(
                ORE_VISIBILITY_MANAGER
        );

        MinecraftForge.EVENT_BUS.register(
                PLAYER_ORE_PLACEMENT_HANDLER
        );

        MinecraftForge.EVENT_BUS.register(
                HIDDEN_CONTAINER_INTERACTION_GUARD
        );

        MinecraftForge.EVENT_BUS.register(
                HIDDEN_CONTAINER_MINING_GUARD
        );

        LOGGER.info(
                "ContainerGuard initialized"
        );
    }


    @SubscribeEvent
    public void onTagsUpdated(TagsUpdatedEvent event) {
        if (event.getUpdateCause() == TagsUpdatedEvent.UpdateCause.SERVER_DATA_LOAD) {
            PersonalizedChunkSerializer.clearOreClassificationCache();
            LOGGER.info("[AntiESP] Cleared ore classification cache after datapack tag reload");
        }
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