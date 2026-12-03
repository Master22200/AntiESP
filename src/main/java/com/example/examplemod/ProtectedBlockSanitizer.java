package com.example.examplemod;

import java.util.Locale;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;

import net.minecraftforge.common.Tags;

public final class ProtectedBlockSanitizer {

    private ProtectedBlockSanitizer() {
    }

    private record LoadedBlockState(
            BlockState state,
            BlockEntity blockEntity
    ) {
    }

    /**
     * Final read-only packet sanitizer.
     *
     * Returns:
     * null       -> leave the original packet state unchanged.
     * BlockState -> use the returned personalized state.
     */
    public static BlockState sanitize(
            ServerPlayer player,
            BlockPos pos,
            BlockState packetState
    ) {
        if (player == null || pos == null || packetState == null) {
            return null;
        }

        Level level = player.serverLevel();

        if (SableOreIntegration.isInPlayerSableContext(
                player,
                level,
                pos
        )) {
            return null;
        }

        /*
         * Never request a synchronous chunk load from packet sanitization.
         * If the chunk is unloading, use packet-only masking.
         */
        LevelChunk loadedChunk = getLoadedChunk(level, pos);

        if (loadedChunk == null) {
            return sanitizeWithoutServerState(level, packetState);
        }

        BlockState serverState = loadedChunk.getBlockState(pos);

        /*
         * Defensive guard for analysis and unexpected implementation states.
         * BlockState is normally non-null for a loaded block position.
         */
        if (serverState == null) {
            return sanitizeWithoutServerState(level, packetState);
        }

        BlockEntity blockEntity = loadedChunk.getBlockEntity(pos);

        LoadedBlockState authoritativeState =
                new LoadedBlockState(serverState, blockEntity);

        return sanitizeLoadedState(
                player,
                pos,
                level,
                authoritativeState,
                packetState
        );
    }

    private static BlockState sanitizeLoadedState(
            ServerPlayer player,
            BlockPos pos,
            Level level,
            LoadedBlockState authoritative,
            BlockState packetState
    ) {
        BlockState serverState = authoritative.state();
        BlockEntity blockEntity = authoritative.blockEntity();

        boolean serverIsOre = isOre(serverState);
        boolean packetIsOre = isOre(packetState);

        /*
         * Sable disassembly handoff.
         */
        if (serverIsOre
                && packetIsOre
                && handlePossibleSableRestore(
                        player,
                        pos,
                        packetState
                )) {
            return null;
        }

        boolean serverIsContainer =
                ProtectedContainerRegistry.isProtectedContainer(
                        serverState,
                        blockEntity
                );

        boolean packetIsContainer =
                ProtectedContainerRegistry.isProtectedContainer(
                        packetState
                );

        if (serverIsContainer || packetIsContainer) {
            return sanitizeContainerState(
                    player,
                    pos,
                    serverState,
                    packetState,
                    serverIsContainer,
                    packetIsContainer
            );
        }

        if (!serverIsOre && !packetIsOre) {
            return null;
        }

        /*
         * The packet contains an ore, but the authoritative state no longer
         * does. Restore the real server state instead of leaving stale ore.
         */
        if (!serverIsOre) {
            return serverState;
        }

        return sanitizeOreState(
                player,
                pos,
                level,
                serverState,
                packetIsOre
        );
    }

    private static boolean handlePossibleSableRestore(
            ServerPlayer player,
            BlockPos pos,
            BlockState packetState
    ) {
        OreVisibilityManager manager =
                ContainerGuard.getOreVisibilityManager();

        return manager != null
                && manager.handlePossibleSableRestore(
                        player,
                        pos,
                        packetState
                );
    }

    private static BlockState sanitizeContainerState(
            ServerPlayer player,
            BlockPos pos,
            BlockState serverState,
            BlockState packetState,
            boolean serverIsContainer,
            boolean packetIsContainer
    ) {
        if (!serverIsContainer) {
            return getContainerReplacementState();
        }

        BarrelVisibilityManager manager =
                ContainerGuard.getBarrelVisibilityManager();

        boolean visible = manager != null
                && manager.isBarrelVisible(player, pos);

        if (!visible) {
            return getContainerReplacementState();
        }

        if (serverState.equals(packetState)) {
            return null;
        }

        return serverState;
    }

    private static BlockState sanitizeOreState(
            ServerPlayer player,
            BlockPos pos,
            Level level,
            BlockState serverState,
            boolean packetIsOre
    ) {
        OreVisibilityManager manager =
                ContainerGuard.getOreVisibilityManager();

        /*
         * Check the published ore-visibility state before applying any
         * distance restriction. Previously revealed ores must remain visible
         * even after the player moves more than 64 blocks away.
         *
         * Discovery distance is enforced by OreVisibilityManager itself.
         */
        boolean visible = manager != null
                && manager.isOreVisible(player, pos);

        if (visible) {
            /*
             * The packet already has the real ore state.
             */
            if (packetIsOre) {
                return null;
            }

            /*
             * The packet has an old masked state. Restore the authoritative
             * server ore state.
             */
            return serverState;
        }

        return getOreReplacementState(level, serverState);
    }

    /**
     * Returns an already-loaded server chunk without requesting a chunk load.
     */
    public static LevelChunk getLoadedChunk(
            Level level,
            BlockPos pos
    ) {
        if (!(level instanceof ServerLevel serverLevel) || pos == null) {
            return null;
        }

        return serverLevel.getChunkSource().getChunkNow(
                pos.getX() >> 4,
                pos.getZ() >> 4
        );
    }

    /**
     * Reads a block only from a chunk that is already loaded.
     * Returns null when the position is outside the currently loaded set.
     * Never requests a chunk load.
     */
    public static BlockState getLoadedBlockState(Level level, BlockPos pos) {
        LevelChunk chunk = getLoadedChunk(level, pos);
        return chunk == null ? null : chunk.getBlockState(pos);
    }

    /**
     * Reads a block entity only from a chunk that is already loaded.
     * Returns null when the position is outside the currently loaded set.
     * Never requests a chunk load.
     */
    public static BlockEntity getLoadedBlockEntity(Level level, BlockPos pos) {
        LevelChunk chunk = getLoadedChunk(level, pos);
        return chunk == null ? null : chunk.getBlockEntity(pos);
    }

    /**
     * Conservative fallback when the target chunk is not loaded.
     */
    public static BlockState sanitizeWithoutServerState(
            Level level,
            BlockState packetState
    ) {
        if (packetState == null) {
            return null;
        }

        if (ProtectedContainerRegistry.isProtectedContainer(packetState)) {
            return getContainerReplacementState();
        }

        if (isOre(packetState)) {
            return getOreReplacementState(level, packetState);
        }

        return null;
    }

    public static BlockState getContainerReplacementState() {
        return Blocks.AIR.defaultBlockState();
    }

    /**
     * Determines whether a block state is an ore.
     *
     * The common ORES tag is primary. The explicit vanilla list is a
     * fallback for ordinary Minecraft ores.
     */
    public static boolean isOre(BlockState state) {
        if (state == null) {
            return false;
        }

        if (state.is(Tags.Blocks.ORES)) {
            return true;
        }

        return isKnownVanillaOre(state.getBlock());
    }

    private static boolean isKnownVanillaOre(Block block) {
        return block == Blocks.COAL_ORE
                || block == Blocks.DEEPSLATE_COAL_ORE
                || block == Blocks.COPPER_ORE
                || block == Blocks.DEEPSLATE_COPPER_ORE
                || block == Blocks.IRON_ORE
                || block == Blocks.DEEPSLATE_IRON_ORE
                || block == Blocks.GOLD_ORE
                || block == Blocks.DEEPSLATE_GOLD_ORE
                || block == Blocks.REDSTONE_ORE
                || block == Blocks.DEEPSLATE_REDSTONE_ORE
                || block == Blocks.LAPIS_ORE
                || block == Blocks.DEEPSLATE_LAPIS_ORE
                || block == Blocks.DIAMOND_ORE
                || block == Blocks.DEEPSLATE_DIAMOND_ORE
                || block == Blocks.EMERALD_ORE
                || block == Blocks.DEEPSLATE_EMERALD_ORE
                || block == Blocks.NETHER_GOLD_ORE
                || block == Blocks.NETHER_QUARTZ_ORE
                || block == Blocks.ANCIENT_DEBRIS;
    }

    /**
     * Returns the visual replacement for a hidden ore.
     */
    public static BlockState getOreReplacementState(
            Level level,
            BlockState oreState
    ) {
        if (oreState == null) {
            return Blocks.STONE.defaultBlockState();
        }

        if (oreState.is(Tags.Blocks.ORES_IN_GROUND_DEEPSLATE)) {
            return Blocks.DEEPSLATE.defaultBlockState();
        }

        if (oreState.is(Tags.Blocks.ORES_IN_GROUND_NETHERRACK)) {
            return Blocks.NETHERRACK.defaultBlockState();
        }

        if (oreState.is(Tags.Blocks.ORES_IN_GROUND_STONE)) {
            return Blocks.STONE.defaultBlockState();
        }

        Block block = oreState.getBlock();

        if (isDeepslateOre(block)) {
            return Blocks.DEEPSLATE.defaultBlockState();
        }

        if (isNetherOre(block)) {
            return Blocks.NETHERRACK.defaultBlockState();
        }

        if (isStoneOre(block)) {
            return Blocks.STONE.defaultBlockState();
        }

        /*
         * Dimension fallback for modded ores missing a ground-material tag.
         */
        if (level != null && level.dimension() == Level.NETHER) {
            return Blocks.NETHERRACK.defaultBlockState();
        }

        return Blocks.STONE.defaultBlockState();
    }

    private static boolean isDeepslateOre(Block block) {
        return block == Blocks.DEEPSLATE_COAL_ORE
                || block == Blocks.DEEPSLATE_COPPER_ORE
                || block == Blocks.DEEPSLATE_IRON_ORE
                || block == Blocks.DEEPSLATE_GOLD_ORE
                || block == Blocks.DEEPSLATE_REDSTONE_ORE
                || block == Blocks.DEEPSLATE_LAPIS_ORE
                || block == Blocks.DEEPSLATE_DIAMOND_ORE
                || block == Blocks.DEEPSLATE_EMERALD_ORE;
    }

    private static boolean isNetherOre(Block block) {
        return block == Blocks.NETHER_GOLD_ORE
                || block == Blocks.NETHER_QUARTZ_ORE
                || block == Blocks.ANCIENT_DEBRIS;
    }

    private static boolean isStoneOre(Block block) {
        return block == Blocks.COAL_ORE
                || block == Blocks.COPPER_ORE
                || block == Blocks.IRON_ORE
                || block == Blocks.GOLD_ORE
                || block == Blocks.REDSTONE_ORE
                || block == Blocks.LAPIS_ORE
                || block == Blocks.DIAMOND_ORE
                || block == Blocks.EMERALD_ORE;
    }

    /**
     * Determines whether LevelEvent 2001 must be suppressed.
     */
    public static boolean shouldSuppressLevelEvent(
            ServerPlayer player,
            int eventId,
            BlockPos pos,
            int data
    ) {
        if (player == null || pos == null || eventId != 2001) {
            return false;
        }

        Level level = player.serverLevel();

        if (SableOreIntegration.isInPlayerSableContext(
                player,
                level,
                pos
        )) {
            return false;
        }

        BlockState eventState = Block.stateById(data);

        boolean eventIsContainer =
                ProtectedContainerRegistry.isProtectedContainer(eventState);

        /*
         * Do not load an unloading chunk in order to inspect a packet.
         */
        LevelChunk loadedChunk = getLoadedChunk(level, pos);

        if (loadedChunk == null) {
            return eventIsContainer || isOre(eventState);
        }

        BlockState serverState = loadedChunk.getBlockState(pos);

        if (serverState == null) {
            return eventIsContainer || isOre(eventState);
        }

        BlockEntity serverBlockEntity = loadedChunk.getBlockEntity(pos);

        return shouldSuppressLoadedLevelEvent(
                player,
                pos,
                eventState,
                serverState,
                serverBlockEntity
        );
    }

    private static boolean shouldSuppressLoadedLevelEvent(
            ServerPlayer player,
            BlockPos pos,
            BlockState eventState,
            BlockState serverState,
            BlockEntity serverBlockEntity
    ) {
        boolean eventIsContainer =
                ProtectedContainerRegistry.isProtectedContainer(eventState);

        boolean serverIsContainer =
                ProtectedContainerRegistry.isProtectedContainer(
                        serverState,
                        serverBlockEntity
                );

        if (eventIsContainer && !serverIsContainer) {
            return true;
        }

        if (serverIsContainer) {
            BarrelVisibilityManager manager =
                    ContainerGuard.getBarrelVisibilityManager();

            return manager == null
                    || !manager.isBarrelVisible(player, pos);
        }

        boolean oreEvent = isOre(eventState);
        boolean serverOre = isOre(serverState);

        if (!oreEvent && !serverOre) {
            return false;
        }

        if (oreEvent && !serverOre) {
            return true;
        }

        OreVisibilityManager manager =
                ContainerGuard.getOreVisibilityManager();

        return manager == null
                || !manager.isOreVisible(player, pos);
    }


    /**
     * Block-event packets can trigger container animations and sounds.
     * Resolve only from an already-loaded chunk; while a chunk is unloading,
     * fail closed and suppress the event rather than forcing a chunk lookup.
     */
    public static boolean shouldSuppressBlockEvent(
            ServerPlayer player,
            BlockPos pos
    ) {
        if (player == null || pos == null) {
            return true;
        }

        Level level = player.serverLevel();
        if (SableOreIntegration.isInPlayerSableContext(player, level, pos)) {
            return false;
        }

        LevelChunk loadedChunk = getLoadedChunk(level, pos);
        if (loadedChunk == null) {
            return true;
        }

        BlockState serverState = loadedChunk.getBlockState(pos);
        BlockEntity blockEntity = loadedChunk.getBlockEntity(pos);
        if (!ProtectedContainerRegistry.isProtectedContainer(serverState, blockEntity)) {
            return false;
        }

        BarrelVisibilityManager manager = ContainerGuard.getBarrelVisibilityManager();
        return manager == null || !manager.isBarrelVisible(player, pos);
    }

    /**
     * Sanitizes a BlockEntityData packet independently from the current
     * server BlockEntity instance.
     */
    public static boolean shouldSuppressBlockEntityData(
            ServerPlayer player,
            ClientboundBlockEntityDataPacket packet
    ) {
        if (player == null || packet == null) {
            return false;
        }

        BlockPos pos = packet.getPos();

        if (pos == null) {
            return false;
        }

        Level level = player.serverLevel();

        if (SableOreIntegration.isInPlayerSableContext(
                player,
                level,
                pos
        )) {
            return false;
        }

        boolean packetIsContainer =
                isProtectedContainerBlockEntityType(packet.getType());

        LevelChunk loadedChunk = getLoadedChunk(level, pos);

        if (loadedChunk == null) {
            /*
             * The packet cannot be tied to an authoritative loaded block.
             * Fail closed during chunk unload instead of trusting a possibly
             * unknown modded BlockEntityType.
             */
            return true;
        }

        BlockState serverState = loadedChunk.getBlockState(pos);

        if (serverState == null) {
            return packetIsContainer;
        }

        BlockEntity serverBlockEntity = loadedChunk.getBlockEntity(pos);

        boolean serverIsContainer =
                ProtectedContainerRegistry.isProtectedContainer(
                        serverState,
                        serverBlockEntity
                );

        if (!serverIsContainer) {
            return packetIsContainer;
        }

        BarrelVisibilityManager manager =
                ContainerGuard.getBarrelVisibilityManager();

        return manager == null
                || !manager.isBarrelVisible(player, pos);
    }

    private static boolean isProtectedContainerBlockEntityType(
            BlockEntityType<?> type
    ) {
        if (type == null) {
            return false;
        }

        if (type == BlockEntityType.CHEST
                || type == BlockEntityType.TRAPPED_CHEST
                || type == BlockEntityType.ENDER_CHEST
                || type == BlockEntityType.BARREL
                || type == BlockEntityType.SHULKER_BOX) {
            return true;
        }

        var typeId = BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(type);

        if (typeId == null) {
            return false;
        }

        String path = typeId.getPath().toLowerCase(Locale.ROOT);

        return path.contains("chest")
                || path.contains("barrel")
                || path.contains("shulker")
                || path.contains("vault");
    }
}