package com.example.examplemod;

import com.mojang.logging.LogUtils;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;
import java.util.concurrent.atomic.AtomicReference;

import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.IronBarsBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.event.level.ChunkWatchEvent;
import net.minecraftforge.event.TickEvent;

public class OreVisibilityManager {

    private static final Logger LOGGER = LogUtils.getLogger();

    /* Verbose per-player diagnostics are opt-in for development only. */
    private static final boolean ORE_DEBUG = false;

    private static final LongAdder GLOBAL_VISIBILITY_CALLS = new LongAdder();
    private static final LongAdder GLOBAL_VISIBILITY_TRUE = new LongAdder();
    private static final LongAdder GLOBAL_VISIBILITY_FALSE = new LongAdder();

    private static final double MAX_DISTANCE = 64.0D;
    private static final double MAX_DISTANCE_SQR = MAX_DISTANCE * MAX_DISTANCE;
    private static final double FAST_RENDER_DISTANCE = 40.0D;
    private static final double FAST_RENDER_DISTANCE_SQR = FAST_RENDER_DISTANCE * FAST_RENDER_DISTANCE;

    private static final int PHYSICAL_PROXIMITY_RADIUS = 2;
    private static final int PHYSICAL_PROXIMITY_SIZE = PHYSICAL_PROXIMITY_RADIUS * 2 + 1;
    private static final int PHYSICAL_PROXIMITY_VOLUME =
            PHYSICAL_PROXIMITY_SIZE * PHYSICAL_PROXIMITY_SIZE * PHYSICAL_PROXIMITY_SIZE;

    private static final long FRESH_PLACED_ORE_TICKS = 40L;
    private static final long SABLE_RESTORE_GRACE_TICKS = 20L;
    private static final int CANDIDATE_CHUNK_RADIUS = 4;

    private static final int MAX_VISIBILITY_CHECKS_PER_TICK = 48;
    private static final int MAX_LOOK_PRIORITY_SCAN_PER_TICK = 64;
    private static final int MAX_FAST_LOOK_CANDIDATE_SCAN_PER_TICK = 512;
    /*
     * Spend a little more of the existing per-tick visibility budget on the
     * blocks currently in front of the player. MAX_VISIBILITY_CHECKS_PER_TICK
     * remains unchanged, so this does not increase the total LOS-check budget.
     */
    private static final int MAX_FAST_LOOK_LOS_CHECKS_PER_TICK = 16;
    private static final int MAX_PRIORITY_LOS_CHECKS_PER_TICK = 8;
    private static final int MAX_HIDDEN_CANDIDATE_SCAN_PER_TICK = 256;

    private static final String SOURCE_FAST_LOOK = "FAST_LOOK";
    private static final String SOURCE_LOOK_PRIORITY = "LOOK_PRIORITY";
    private static final String SOURCE_BACKGROUND = "BACKGROUND";

    private static final double FAST_LOOK_ROTATION_THRESHOLD_DEGREES = 2.0D;
    private static final double FAST_LOOK_ROTATION_COS =
            Math.cos(Math.toRadians(FAST_LOOK_ROTATION_THRESHOLD_DEGREES));

    private static final int MAX_REVEALED_RECHECKS_PER_TICK = 8;
    private static final int REVEALED_RECHECK_INTERVAL_TICKS = 4;
    private static final int BACKGROUND_CYCLE_INTERVAL_TICKS = 2;
    private static final double POSITION_INVALIDATION_DISTANCE = 0.125D;
    private static final double POSITION_INVALIDATION_DISTANCE_SQR =
            POSITION_INVALIDATION_DISTANCE * POSITION_INVALIDATION_DISTANCE;
    private static final float ROTATION_INVALIDATION_DEGREES = 1.0F;
    private static final double VIEW_CONE_TOTAL_DEGREES = 150.0D;
    private static final double VIEW_CONE_HALF_DEGREES = VIEW_CONE_TOTAL_DEGREES / 2.0D;
    private static final double VIEW_CONE_COS = Math.cos(Math.toRadians(VIEW_CONE_HALF_DEGREES));
    private static final long SEALED_CACHE_REFRESH_INTERVAL_TICKS = 20L;

    /*
     * A stable near-to-far chunk traversal shared by all players. Sorting 81
     * offsets once is cheap; rebuilding and sorting every player's individual
     * ore positions every few ticks was not.
     */
    private static final List<ChunkOffset> CANDIDATE_CHUNK_OFFSETS =
            buildCandidateChunkOffsets();

    private static final double[][] VISIBILITY_SAMPLES = {
            {0.50D, 0.50D, 0.50D},
            {0.00D, 0.50D, 0.50D},
            {1.00D, 0.50D, 0.50D},
            {0.50D, 0.50D, 0.00D},
            {0.50D, 0.50D, 1.00D},
            {0.00D, 0.50D, 0.00D},
            {0.00D, 0.50D, 1.00D},
            {1.00D, 0.50D, 0.00D},
            {1.00D, 0.50D, 1.00D}
    };

    private static final Map<UUID, PlayerOreData> PLAYER_DATA = new ConcurrentHashMap<>();

    private static List<ChunkOffset> buildCandidateChunkOffsets() {
        List<ChunkOffset> offsets = new ArrayList<>(
                (CANDIDATE_CHUNK_RADIUS * 2 + 1) * (CANDIDATE_CHUNK_RADIUS * 2 + 1));
        for (int dx = -CANDIDATE_CHUNK_RADIUS; dx <= CANDIDATE_CHUNK_RADIUS; dx++) {
            for (int dz = -CANDIDATE_CHUNK_RADIUS; dz <= CANDIDATE_CHUNK_RADIUS; dz++) {
                offsets.add(new ChunkOffset(dx, dz));
            }
        }
        offsets.sort(Comparator.comparingInt(offset ->
                offset.x() * offset.x() + offset.z() * offset.z()));
        return List.copyOf(offsets);
    }

    @SubscribeEvent
    public void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase == TickEvent.Phase.END
                && event.player instanceof ServerPlayer player) {
            processPlayer(player);
        }
    }

    @SubscribeEvent
    public void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            clearPlayer(player);
        }
    }

    @SubscribeEvent
    public void onChunkUnWatch(ChunkWatchEvent.UnWatch event) {
        ServerPlayer player = event.getPlayer();
        if (player != null) {
            ChunkPos pos = event.getPos();
            resetChunk(player, pos.x, pos.z);
        }
    }

    @SubscribeEvent
    public void onBlockBreak(BlockEvent.BreakEvent event) {
        invalidateCacheFromEvent(event);
    }

    @SubscribeEvent
    public void onBlockPlace(BlockEvent.EntityPlaceEvent event) {
        invalidateCacheFromEvent(event);
    }

    @SubscribeEvent
    public void onFluidPlace(BlockEvent.FluidPlaceBlockEvent event) {
        invalidateCacheFromEvent(event);
    }

    @SubscribeEvent
    public void onNeighborNotify(BlockEvent.NeighborNotifyEvent event) {
        invalidateCacheFromEvent(event);
    }

    private void invalidateCacheFromEvent(BlockEvent event) {
        if (event.getLevel() instanceof ServerLevel level) {
            onBlockChanged(level, event.getPos());
        }
    }

    public void onBlockChanged(ServerLevel level, BlockPos changedPos) {
        if (level == null || changedPos == null) {
            return;
        }

        BlockPos pos = changedPos.immutable();
        SealedOreCache.invalidateAround(level, pos);

        for (PlayerOreData data : PLAYER_DATA.values()) {
            if (data.level == level) {
                invalidateSealedRefreshTimes(data, pos);
                /*
                 * A changed occluder can make an already tracked ore visible
                 * without changing the candidate set. Re-run the fast-look
                 * scan, but do not rebuild the shared candidate cache.
                 */
                data.fastLookPending = true;
                data.fastLookScanCursor = 0;
            }
        }
    }

    private void invalidateSealedRefreshTimes(PlayerOreData data, BlockPos pos) {
        data.lastSealedRefreshTicks.remove(pos);
        data.lastSealedRefreshTicks.remove(pos.above());
        data.lastSealedRefreshTicks.remove(pos.below());
        data.lastSealedRefreshTicks.remove(pos.north());
        data.lastSealedRefreshTicks.remove(pos.south());
        data.lastSealedRefreshTicks.remove(pos.east());
        data.lastSealedRefreshTicks.remove(pos.west());
    }

    public void clearPlayer(ServerPlayer player) {
        if (player != null) {
            PLAYER_DATA.remove(player.getUUID());
        }
    }

    public void beginRevealedSnapshotBatch(ServerPlayer player) {
        if (player == null) {
            return;
        }

        PlayerOreData data = PLAYER_DATA.get(player.getUUID());
        if (data != null) {
            data.revealedSnapshotBatchDepth++;
        }
    }

    public void endRevealedSnapshotBatch(ServerPlayer player) {
        if (player == null) {
            return;
        }

        PlayerOreData data = PLAYER_DATA.get(player.getUUID());
        if (data == null || data.revealedSnapshotBatchDepth <= 0) {
            return;
        }

        data.revealedSnapshotBatchDepth--;
        if (data.revealedSnapshotBatchDepth == 0) {
            if (data.revealedSnapshotDirty) {
                publishRevealedSnapshot(data);
                data.revealedSnapshotDirty = false;
            }
            flushPendingRevealPackets(player, data);
        }
    }

    private void flushPendingRevealPackets(ServerPlayer player, PlayerOreData data) {
        if (player == null || data == null || data.pendingRevealPackets.isEmpty()) {
            return;
        }

        List<BlockPos> pending = new ArrayList<>(data.pendingRevealPackets);
        data.pendingRevealPackets.clear();

        if (player.serverLevel() != data.level) {
            return;
        }

        for (BlockPos pos : pending) {
            revealCurrentServerState(player, pos);
        }
    }

    public void trackOre(ServerPlayer player, BlockPos pos) {
        if (player == null || pos == null) {
            return;
        }
        ServerLevel level = player.serverLevel();
        PlayerOreData data = getOrCreatePlayerData(player, level);
        if (addTrackedOre(data, level, pos)) {
            invalidateCandidateCache(data);
        }
    }

    /**
     * Registers all ore positions found in one serialized section. Player
     * state is resolved once and candidate-cache invalidation happens once,
     * regardless of how many new ores the section contains.
     */
    public void trackOres(ServerPlayer player, List<BlockPos> positions) {
        if (player == null || positions == null || positions.isEmpty()) {
            return;
        }

        ServerLevel level = player.serverLevel();
        PlayerOreData data = getOrCreatePlayerData(player, level);
        boolean addedAny = false;

        for (BlockPos pos : positions) {
            addedAny |= addTrackedOre(data, level, pos);
        }

        if (addedAny) {
            invalidateCandidateCache(data);
        }
    }

    private boolean addTrackedOre(PlayerOreData data, ServerLevel level, BlockPos pos) {
        if (pos == null) {
            return false;
        }
        BlockPos immutablePos = pos.immutable();
        if (ORE_DEBUG) data.debug.trackCalls++;
        if (SableOreIntegration.isInSubLevel(level, immutablePos)
                || !data.trackedOres.add(immutablePos)) {
            return false;
        }

        if (ORE_DEBUG) data.debug.trackNew++;
        long chunkKey = ChunkPos.asLong(
                SectionPos.blockToSectionCoord(immutablePos.getX()),
                SectionPos.blockToSectionCoord(immutablePos.getZ())
        );
        int sectionY = SectionPos.blockToSectionCoord(immutablePos.getY());
        data.oresByChunk
                .computeIfAbsent(chunkKey, ignored -> new HashMap<>())
                .computeIfAbsent(sectionY, ignored -> new HashSet<>())
                .add(immutablePos);
        return true;
    }

    private void markOreRevealed(ServerPlayer player, BlockPos pos) {
        if (player == null || pos == null) {
            return;
        }

        ServerLevel level = player.serverLevel();
        if (SableOreIntegration.isInSubLevel(level, pos)) {
            return;
        }

        PlayerOreData data = getOrCreatePlayerData(player, level);
        BlockPos immutablePos = pos.immutable();
        if (!data.trackedOres.contains(immutablePos)) {
            trackOre(player, immutablePos);
        }

        if (data.revealedOres.add(immutablePos)) {
            data.revealedOreList.add(immutablePos);
            data.revealedOreIndices.put(immutablePos, data.revealedOreList.size() - 1);
            // Revealing removes this position from the candidate set.
            invalidateCandidateCache(data);
        }
        requestRevealedSnapshotPublish(data);
    }

    public void markOreRevealedForChunk(ServerPlayer player, BlockPos pos) {
        if (player == null || pos == null) {
            return;
        }

        ServerLevel level = player.serverLevel();
        if (SableOreIntegration.isInSubLevel(level, pos)
                || SableOreIntegration.isInPlayerSableContext(player, level, pos)) {
            return;
        }

        BlockState state = level.getBlockState(pos);
        if (!ProtectedBlockSanitizer.isOre(state)) {
            return;
        }

        PlayerOreData data = getOrCreatePlayerData(player, level);
        updateViewState(player, data);
        if (ORE_DEBUG) data.debug.chunkPacketCalls++;

        long currentTick = level.getGameTime();
        boolean freshPlaced = isFreshPlacedOre(data, pos, currentTick);
        boolean physicallyNear = isWithinPhysicalProximity(player, pos);
        if (!freshPlaced && !physicallyNear) {
            if (!isWithinDistance(player, pos, MAX_DISTANCE_SQR)
                    || !isInsideViewCone(data, pos)
                    || isOreSealedForCandidate(level, data, pos, currentTick)
                    || !hasLineOfSight(player, data, pos)) {
                return;
            }
        }

        beginRevealedSnapshotBatch(player);
        try {
            revealSingleOreBlock(player, data, pos, state, false, "CHUNK_PACKET");
        } finally {
            endRevealedSnapshotBatch(player);
        }
    }

    public void markSableRestoredOre(ServerLevel level, BlockPos pos, BlockState restoredState) {
        if (level == null || pos == null || restoredState == null
                || !ProtectedBlockSanitizer.isOre(restoredState)
                || SableOreIntegration.isInSubLevel(level, pos)) {
            return;
        }

        onBlockChanged(level, pos);
        long expiresAt = level.getGameTime() + SABLE_RESTORE_GRACE_TICKS;
        BlockPos immutablePos = pos.immutable();

        for (ServerPlayer player : level.players()) {
            PlayerOreData data = getOrCreatePlayerData(player, level);
            trackOre(player, immutablePos);
            data.sableRestoredOres.put(immutablePos, expiresAt);
            data.freshPlacedOres.remove(immutablePos);

            if (isWithinPhysicalProximity(player, immutablePos)) {
                markOreRevealed(player, immutablePos);
                revealOre(player, immutablePos, restoredState);
                logDirectReveal(player, immutablePos, "SABLE_RESTORE");
            }
        }
    }

    public boolean handlePossibleSableRestore(ServerPlayer player, BlockPos pos, BlockState packetState) {
        if (player == null || pos == null || packetState == null
                || !ProtectedBlockSanitizer.isOre(packetState)) {
            return false;
        }

        PlayerOreData data = PLAYER_DATA.get(player.getUUID());
        if (data == null || data.level != player.serverLevel()) {
            return false;
        }

        Long expiresAt = data.sableRestoredOres.get(pos);
        if (expiresAt == null) {
            return false;
        }

        long currentTick = player.serverLevel().getGameTime();
        if (currentTick >= expiresAt) {
            data.sableRestoredOres.remove(pos);
            return false;
        }

        if (!isWithinPhysicalProximity(player, pos)) {
            return false;
        }

        BlockState serverState = player.serverLevel().getBlockState(pos);
        if (!ProtectedBlockSanitizer.isOre(serverState)) {
            data.sableRestoredOres.remove(pos);
            return false;
        }

        markOreRevealed(player, pos);
        return true;
    }

    public void onCreateOreRestored(ServerLevel level, BlockPos pos, BlockState restoredState) {
        if (level == null || pos == null || restoredState == null
                || !ProtectedBlockSanitizer.isOre(restoredState)
                || SableOreIntegration.isInSubLevel(level, pos)) {
            return;
        }

        onBlockChanged(level, pos);
        for (ServerPlayer player : level.players()) {
            processCreateOreForPlayer(player, level, pos, restoredState);
        }
    }

    private void processCreateOreForPlayer(ServerPlayer player, ServerLevel level,
                                           BlockPos pos, BlockState restoredState) {
        if (player == null || player.serverLevel() != level
                || !ProtectedBlockSanitizer.isOre(restoredState)) {
            return;
        }

        trackOre(player, pos);
        PlayerOreData data = PLAYER_DATA.get(player.getUUID());
        if (data == null) {
            return;
        }

        data.freshPlacedOres.remove(pos);
        data.sableRestoredOres.remove(pos);

        if (isWithinPhysicalProximity(player, pos)) {
            revealTrackedOre(player, pos, restoredState, "CREATE_RESTORE");
            return;
        }

        if (!isWithinDistance(data, pos, MAX_DISTANCE_SQR)
                || !isInsideViewCone(data, pos)
                || isOreSealedForCandidate(level, data, pos, level.getGameTime())) {
            hideRestoredOre(player, pos);
            return;
        }

        if (!hasLineOfSight(player, data, pos)) {
            hideRestoredOre(player, pos);
            return;
        }
        revealTrackedOre(player, pos, restoredState, "CREATE_RESTORE");
    }

    private void hideRestoredOre(ServerPlayer player, BlockPos pos) {
        hideOre(player, pos);
    }

    public void markPlayerPlacedOre(ServerPlayer player, BlockPos pos) {
        if (player == null || pos == null) {
            return;
        }

        ServerLevel level = player.serverLevel();
        if (SableOreIntegration.isInPlayerSableContext(player, level, pos)) {
            return;
        }

        BlockState state = level.getBlockState(pos);
        if (ProtectedBlockSanitizer.isOre(state)) {
            markPlayerPlacedOre(player, pos, state);
        }
    }

    public void markPlayerPlacedOre(ServerPlayer player, BlockPos pos, BlockState placedState) {
        if (player == null || pos == null || placedState == null
                || !ProtectedBlockSanitizer.isOre(placedState)) {
            return;
        }

        ServerLevel level = player.serverLevel();
        if (SableOreIntegration.isInPlayerSableContext(player, level, pos)) {
            return;
        }

        PlayerOreData data = getOrCreatePlayerData(player, level);
        BlockPos immutablePos = pos.immutable();
        onBlockChanged(level, immutablePos);
        trackOre(player, immutablePos);
        data.freshPlacedOres.put(immutablePos, level.getGameTime() + FRESH_PLACED_ORE_TICKS);
        markOreRevealed(player, immutablePos);

        BlockState currentState = level.getBlockState(immutablePos);
        if (ProtectedBlockSanitizer.isOre(currentState)) {
            revealOre(player, immutablePos, currentState);
            logDirectReveal(player, immutablePos, "PLAYER_PLACED");
        }
    }

    private boolean isFreshPlacedOre(PlayerOreData data, BlockPos pos, long currentTick) {
        Long expiresAt = data.freshPlacedOres.get(pos);
        if (expiresAt == null) {
            return false;
        }
        if (currentTick >= expiresAt) {
            data.freshPlacedOres.remove(pos);
            return false;
        }
        return true;
    }

    private void cleanupSableRestoredOres(PlayerOreData data, long currentTick) {
        data.sableRestoredOres.entrySet().removeIf(entry -> currentTick >= entry.getValue());
    }

    private void cleanupFreshPlacedOres(ServerPlayer player, PlayerOreData data, long currentTick) {
        if (data.freshPlacedOres.isEmpty()) {
            return;
        }

        ServerLevel level = player.serverLevel();
        var iterator = data.freshPlacedOres.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<BlockPos, Long> entry = iterator.next();
            BlockPos pos = entry.getKey();
            BlockState state = level.getBlockState(pos);
            boolean expired = currentTick >= entry.getValue();
            boolean noLongerOre = !ProtectedBlockSanitizer.isOre(state);

            if (expired || noLongerOre) {
                iterator.remove();
                if (noLongerOre) {
                    removeTrackedOre(data, pos);
                }
            }
        }
    }

    /**
     * Revokes this player's temporary reveal of one ore position.
     *
     * The published snapshot must be updated before sending the replacement
     * Block Update. ServerCommonPacketListenerImplMixin sanitizes outgoing
     * Block Updates too; publishing the hidden state first prevents that
     * sanitizer from turning our replacement back into the real ore state.
     */
    public void markOreHidden(ServerPlayer player, BlockPos pos) {
        if (player == null || pos == null) {
            return;
        }

        ServerLevel level = player.serverLevel();
        if (SableOreIntegration.isInSubLevel(level, pos)
                || SableOreIntegration.isInPlayerSableContext(player, level, pos)) {
            return;
        }

        PlayerOreData data = PLAYER_DATA.get(player.getUUID());
        if (data != null && data.level == level) {
            BlockPos immutablePos = pos.immutable();
            if (data.revealedOres.remove(immutablePos)) {
                removeFromRevealedList(data, immutablePos);
                /* Publish immediately: the replacement packet re-enters the send sanitizer. */
                publishRevealedSnapshot(data);
                invalidateCandidateCache(data);
            }
        }

        hideOre(player, pos);
    }

    public boolean tryRevealOreForPacket(ServerPlayer player, BlockPos pos) {
        if (player == null || pos == null) {
            return false;
        }

        ServerLevel level = player.serverLevel();
        if (SableOreIntegration.isInSubLevel(level, pos)
                || SableOreIntegration.isInPlayerSableContext(player, level, pos)) {
            return true;
        }

        BlockState state = level.getBlockState(pos);
        if (!ProtectedBlockSanitizer.isOre(state)) {
            return false;
        }

        PlayerOreData data = getOrCreatePlayerData(player, level);
        if (ORE_DEBUG) data.debug.packetQueryCalls++;
        updateViewState(player, data);
        trackOre(player, pos);
        BlockPos immutablePos = pos.immutable();

        if (data.revealedSnapshot.get().contains(immutablePos)) {
            return true;
        }

        long currentTick = level.getGameTime();
        if (isFreshPlacedOre(data, immutablePos, currentTick)
                || isWithinPhysicalProximity(player, immutablePos)) {
            return true;
        }

        if (!isWithinDistance(player, immutablePos, MAX_DISTANCE_SQR)
                || !isInsideViewCone(data, immutablePos)) {
            return false;
        }

        if (isOreSealedForCandidate(level, data, immutablePos, currentTick)) {
            return false;
        }

        if (ORE_DEBUG) data.debug.packetQueryLos++;
        if (!hasLineOfSight(player, data, immutablePos)) {
            return false;
        }

        if (ORE_DEBUG) data.debug.packetQueryHits++;
        beginRevealedSnapshotBatch(player);
        try {
            revealSingleOreBlock(player, data, immutablePos, state, false, "PACKET_QUERY");
        } finally {
            endRevealedSnapshotBatch(player);
        }
        return data.revealedOres.contains(immutablePos);
    }

    /** Чистая проверка для пакетных санитайзеров. */
    public boolean isOreVisible(ServerPlayer player, BlockPos pos) {
        if (player == null || pos == null) {
            return false;
        }

        if (ORE_DEBUG) GLOBAL_VISIBILITY_CALLS.increment();
        PlayerOreData data = PLAYER_DATA.get(player.getUUID());
        if (data != null && data.level == player.serverLevel()) {
            if (ORE_DEBUG) data.debug.visibilityQueries++;
        } else {
            data = null;
        }

        ServerLevel level = player.serverLevel();
        if (SableOreIntegration.isInSubLevel(level, pos)
                || SableOreIntegration.isInPlayerSableContext(player, level, pos)) {
            return recordVisibilityResult(data, true, "SABLE_CONTEXT");
        }
        if (data == null) {
            return recordVisibilityResult(data, false, "NO_PLAYER_DATA");
        }

        BlockState state = ProtectedBlockSanitizer.getLoadedBlockState(level, pos);
        if (state == null || !ProtectedBlockSanitizer.isOre(state)) {
            return recordVisibilityResult(data, false, "SERVER_STATE_NOT_ORE");
        }

        BlockPos immutablePos = pos.immutable();
        if (data.revealedSnapshot.get().contains(immutablePos)) {
            return recordVisibilityResult(data, true, "REVEALED_SNAPSHOT");
        }

        long currentTick = level.getGameTime();
        if (isFreshPlacedOre(data, immutablePos, currentTick)) {
            return recordVisibilityResult(data, true, "FRESH_PLACED");
        }
        if (isWithinPhysicalProximity(player, immutablePos)) {
            return recordVisibilityResult(data, true, "PHYSICAL_PROXIMITY");
        }
        if (!isWithinDistance(player, immutablePos, MAX_DISTANCE_SQR)) {
            return recordVisibilityResult(data, false, "OUT_OF_RANGE");
        }
        return recordVisibilityResult(data, false, "NOT_REVEALED");
    }

    /**
     * Batch form used by personalized chunk serialization. It resolves the
     * player's level/data/snapshot and game time once for the whole section,
     * while preserving the same visibility rules and diagnostics as
     * {@link #isOreVisible(ServerPlayer, BlockPos)}.
     */
    public boolean[] isOreVisibleBatch(ServerPlayer player, List<BlockPos> positions,
                                       List<BlockState> sourceStates) {
        if (positions == null || positions.isEmpty()) {
            return new boolean[0];
        }
        if (sourceStates == null || sourceStates.size() != positions.size()) {
            throw new IllegalArgumentException(
                    "Ore positions and source states must have the same size");
        }

        boolean[] visibleResults = new boolean[positions.size()];
        if (player == null) {
            return visibleResults;
        }

        ServerLevel level = player.serverLevel();
        PlayerOreData data = PLAYER_DATA.get(player.getUUID());
        if (data != null && data.level != level) {
            data = null;
        }
        Set<BlockPos> revealedSnapshot = data == null
                ? Set.of()
                : data.revealedSnapshot.get();
        long currentTick = level.getGameTime();

        for (int index = 0; index < positions.size(); index++) {
            BlockPos pos = positions.get(index);
            if (ORE_DEBUG) {
                GLOBAL_VISIBILITY_CALLS.increment();
                if (data != null) data.debug.visibilityQueries++;
            }
            boolean visible;
            String reason;

            if (pos == null) {
                visible = false;
                reason = "NULL_POSITION";
            } else if (SableOreIntegration.isInSubLevel(level, pos)
                    || SableOreIntegration.isInPlayerSableContext(player, level, pos)) {
                visible = true;
                reason = "SABLE_CONTEXT";
            } else if (data == null) {
                visible = false;
                reason = "NO_PLAYER_DATA";
            } else if (!ProtectedBlockSanitizer.isOre(sourceStates.get(index))) {
                visible = false;
                reason = "SERVER_STATE_NOT_ORE";
            } else if (revealedSnapshot.contains(pos)) {
                visible = true;
                reason = "REVEALED_SNAPSHOT";
            } else if (isFreshPlacedOre(data, pos, currentTick)) {
                visible = true;
                reason = "FRESH_PLACED";
            } else if (isWithinPhysicalProximity(player, pos)) {
                visible = true;
                reason = "PHYSICAL_PROXIMITY";
            } else if (!isWithinDistance(player, pos, MAX_DISTANCE_SQR)) {
                visible = false;
                reason = "OUT_OF_RANGE";
            } else {
                visible = false;
                reason = "NOT_REVEALED";
            }

            visibleResults[index] = recordVisibilityResult(data, visible, reason);
        }

        return visibleResults;
    }

    private boolean recordVisibilityResult(PlayerOreData data, boolean visible, String reason) {
        if (!ORE_DEBUG) {
            return visible;
        }

        if (visible) {
            GLOBAL_VISIBILITY_TRUE.increment();
        } else {
            GLOBAL_VISIBILITY_FALSE.increment();
        }

        if (data != null) {
            if (visible) {
                data.debug.visibilityTrue++;
            } else {
                data.debug.visibilityFalse++;
            }
            data.debug.lastVisibilityReason = reason;
            data.debug.visibilityReasons.merge(reason, 1L, Long::sum);
        }
        return visible;
    }

    public void resetChunk(ServerPlayer player, int chunkX, int chunkZ) {
        if (player == null) {
            return;
        }

        PlayerOreData data = PLAYER_DATA.get(player.getUUID());
        if (data == null) {
            return;
        }

        if (ORE_DEBUG) data.debug.chunkUnwatchCalls++;
        long chunkKey = ChunkPos.asLong(chunkX, chunkZ);
        Map<Integer, Set<BlockPos>> oresBySection = data.oresByChunk.remove(chunkKey);
        if (oresBySection == null || oresBySection.isEmpty()) {
            return;
        }

        // Evict only positions this player actually tracked in the released
        // chunk. Avoid scanning the entire per-level sealed cache on every
        // chunk-unwatch (which would make cleanup O(total cached positions)).
        // Other players can cheaply recompute these shared hints on demand.
        int removedCount = 0;
        for (Set<BlockPos> sectionOres : oresBySection.values()) {
            removedCount += sectionOres.size();
            for (BlockPos orePos : sectionOres) {
                SealedOreCache.remove(data.level, orePos);
            }
        }

        if (ORE_DEBUG) data.debug.chunkUnwatchRemoved += removedCount;
        ChunkRemovalResult removal = removeChunkOresFromPlayer(data, oresBySection);
        if (removal.snapshotChanged()) {
            removeRevealedEntriesFromMissingTracked(data);
            requestRevealedSnapshotPublish(data);
        }
        if (removal.trackedChanged()) {
            invalidateCandidateCache(data);
        }
    }

    private ChunkRemovalResult removeChunkOresFromPlayer(
            PlayerOreData data,
            Map<Integer, Set<BlockPos>> oresBySection
    ) {
        boolean trackedChanged = false;
        boolean snapshotChanged = false;
        for (Set<BlockPos> sectionOres : oresBySection.values()) {
            for (BlockPos pos : sectionOres) {
                trackedChanged |= data.trackedOres.remove(pos);
                data.freshPlacedOres.remove(pos);
                data.sableRestoredOres.remove(pos);
                data.lastSealedRefreshTicks.remove(pos);
                data.pendingRevealPackets.remove(pos);
                if (data.revealedOres.remove(pos)) {
                    removeFromRevealedList(data, pos);
                    snapshotChanged = true;
                }
            }
        }
        return new ChunkRemovalResult(trackedChanged, snapshotChanged);
    }

    private void processPlayer(ServerPlayer player) {
        ServerLevel level = player.serverLevel();
        PlayerOreData data = getOrCreatePlayerData(player, level);
        updateViewState(player, data);
        long currentTick = level.getGameTime();
        updatePose(player, data);
        updateFastLookInvalidation(data);
        updateLookPriorityInvalidation(player, data);

        if (data.candidateCacheDirty) {
            rebuildCandidateCache(player, data);
        }

        cleanupFreshPlacedOres(player, data, currentTick);
        cleanupSableRestoredOres(data, currentTick);
        processPhysicalProximity(player, data);

        int remainingBudget = MAX_VISIBILITY_CHECKS_PER_TICK;
        remainingBudget = processFastLook(player, data, remainingBudget);
        processRevealed(player, data, currentTick);
        int priorityBudget = Math.min(MAX_PRIORITY_LOS_CHECKS_PER_TICK, remainingBudget);
        int afterPriority = processLookPriority(player, data, priorityBudget);
        remainingBudget -= priorityBudget - afterPriority;
        processHiddenCandidates(player, data, currentTick, remainingBudget);
        reportOreDiagnostics(player, data, currentTick);
    }

    private void updateViewState(ServerPlayer player, PlayerOreData data) {
        data.eyePosition = player.getEyePosition();
        data.lookVector = player.getLookAngle().normalize();
    }

    private void updateFastLookInvalidation(PlayerOreData data) {
        Vec3 currentLook = data.lookVector;
        if (!data.fastLookInitialized) {
            data.fastLookAnchor = currentLook;
            data.fastLookInitialized = true;
            data.fastLookPending = true;
            return;
        }

        double dot = data.fastLookAnchor.dot(currentLook);
        if (dot <= FAST_LOOK_ROTATION_COS) {
            data.fastLookAnchor = currentLook;
            data.fastLookPending = true;
        }
    }

    private void updatePose(ServerPlayer player, PlayerOreData data) {
        double x = player.getX();
        double y = player.getY();
        double z = player.getZ();
        float yaw = player.getYRot();
        float pitch = player.getXRot();

        if (!Double.isFinite(data.lastX) || !Double.isFinite(data.lastY) || !Double.isFinite(data.lastZ)) {
            updateLastPose(data, x, y, z, yaw, pitch);
            return;
        }

        double dx = x - data.lastX;
        double dy = y - data.lastY;
        double dz = z - data.lastZ;
        boolean positionChanged = dx * dx + dy * dy + dz * dz >= POSITION_INVALIDATION_DISTANCE_SQR;
        boolean rotationChanged = angleDifference(yaw, data.lastYaw) >= ROTATION_INVALIDATION_DEGREES
                || angleDifference(pitch, data.lastPitch) >= ROTATION_INVALIDATION_DEGREES;

        if (positionChanged || rotationChanged) {
            updateLastPose(data, x, y, z, yaw, pitch);
        }
    }

    private void updateLastPose(PlayerOreData data, double x, double y, double z, float yaw, float pitch) {
        data.lastX = x;
        data.lastY = y;
        data.lastZ = z;
        data.lastYaw = yaw;
        data.lastPitch = pitch;
    }

    private void updateLookPriorityInvalidation(ServerPlayer player, PlayerOreData data) {
        if (data.candidateCacheDirty) {
            return;
        }

        /*
         * The candidate cache is built conservatively for every 16x16x16
         * section cell that could intersect the 64-block discovery sphere
         * from any point inside the player's current chunk/eye section.
         * Exact 3D distance is still checked by the candidate processors.
         * Therefore movement inside the same X/Z chunk and eye-Y section
         * does not require rebuilding the complete candidate list.
         */
        BlockPos playerPos = player.blockPosition();
        int chunkX = SectionPos.blockToSectionCoord(playerPos.getX());
        int chunkZ = SectionPos.blockToSectionCoord(playerPos.getZ());
        int eyeBlockY = BlockPos.containing(data.eyePosition).getY();
        int eyeSectionY = SectionPos.blockToSectionCoord(eyeBlockY);
        if (chunkX != data.priorityAnchorChunkX
                || chunkZ != data.priorityAnchorChunkZ
                || eyeSectionY != data.priorityAnchorSectionY) {
            invalidateCandidateCache(data);
        }
    }

    private void rebuildCandidateCache(ServerPlayer player, PlayerOreData data) {
        if (!data.candidateCacheDirty) {
            return;
        }

        data.candidatePositions.clear();
        data.lookPriorityCursor = 0;
        data.backgroundCursor = 0;
        data.lastBackgroundCycleTick = player.serverLevel().getGameTime();
        int centerChunkX = SectionPos.blockToSectionCoord(player.blockPosition().getX());
        int centerChunkZ = SectionPos.blockToSectionCoord(player.blockPosition().getZ());
        int eyeBlockY = BlockPos.containing(data.eyePosition).getY();
        int centerSectionY = SectionPos.blockToSectionCoord(eyeBlockY);

        for (ChunkOffset offset : CANDIDATE_CHUNK_OFFSETS) {
            int gapX = minimumCellGap(offset.x());
            int gapZ = minimumCellGap(offset.z());
            double horizontalDistanceSqr = gapX * gapX + gapZ * gapZ;
            if (horizontalDistanceSqr > MAX_DISTANCE_SQR) {
                continue;
            }

            long chunkKey = ChunkPos.asLong(
                    centerChunkX + offset.x(),
                    centerChunkZ + offset.z());
            Map<Integer, Set<BlockPos>> chunkSections = data.oresByChunk.get(chunkKey);
            if (chunkSections == null || chunkSections.isEmpty()) {
                continue;
            }

            for (Map.Entry<Integer, Set<BlockPos>> sectionEntry : chunkSections.entrySet()) {
                int gapY = minimumCellGap(sectionEntry.getKey() - centerSectionY);
                double minimumDistanceSqr = horizontalDistanceSqr + gapY * gapY;
                if (minimumDistanceSqr <= MAX_DISTANCE_SQR) {
                    addCandidateChunk(data, sectionEntry.getValue());
                }
            }
        }

        data.priorityAnchorChunkX = centerChunkX;
        data.priorityAnchorChunkZ = centerChunkZ;
        data.priorityAnchorSectionY = centerSectionY;
        data.candidateCacheDirty = false;
        data.fastLookScanCursor = 0;
        data.fastLookPending = !data.candidatePositions.isEmpty();
    }

    private static int minimumCellGap(int cellOffset) {
        return Math.max(0, (Math.abs(cellOffset) - 1) * 16);
    }

    private void addCandidateChunk(PlayerOreData data, Set<BlockPos> sectionOres) {
        for (BlockPos pos : sectionOres) {
            if (isValidCandidateCacheEntry(data, pos)) {
                data.candidatePositions.add(pos);
            }
        }
    }

    private boolean isValidCandidateCacheEntry(PlayerOreData data, BlockPos pos) {
        /*
         * The chunk/section index is canonical: every add/remove path updates
         * it together with trackedOres. A second trackedOres.contains(pos)
         * lookup repeats the same membership test. Exact distance and view
         * cone checks remain in FAST_LOOK / LOOK_PRIORITY / BACKGROUND.
         */
        return !data.revealedOres.contains(pos);
    }

    private void invalidateCandidateCache(PlayerOreData data) {
        if (data.candidateCacheDirty) {
            return;
        }
        data.candidateCacheDirty = true;
        data.fastLookPending = true;
        data.fastLookScanCursor = 0;
    }

    private void processPhysicalProximity(ServerPlayer player, PlayerOreData data) {
        BlockPos center = player.blockPosition();
        ServerLevel level = player.serverLevel();
        beginRevealedSnapshotBatch(player);
        try {
            for (int index = 0; index < PHYSICAL_PROXIMITY_VOLUME; index++) {
                int dx = index % PHYSICAL_PROXIMITY_SIZE - PHYSICAL_PROXIMITY_RADIUS;
                int dy = (index / PHYSICAL_PROXIMITY_SIZE) % PHYSICAL_PROXIMITY_SIZE - PHYSICAL_PROXIMITY_RADIUS;
                int dz = index / (PHYSICAL_PROXIMITY_SIZE * PHYSICAL_PROXIMITY_SIZE) - PHYSICAL_PROXIMITY_RADIUS;
                processPhysicalProximityPosition(player, data, level, center, dx, dy, dz);
            }
        } finally {
            endRevealedSnapshotBatch(player);
        }
    }

    private void processPhysicalProximityPosition(ServerPlayer player, PlayerOreData data,
                                                   ServerLevel level, BlockPos center,
                                                   int dx, int dy, int dz) {
        BlockPos pos = center.offset(dx, dy, dz);
        if (ORE_DEBUG) data.debug.proximityPositions++;
        int chunkX = pos.getX() >> 4;
        int chunkZ = pos.getZ() >> 4;
        if (!level.hasChunk(chunkX, chunkZ)) {
            return;
        }

        if (SableOreIntegration.isInSubLevel(level, pos)
                || SableOreIntegration.isInPlayerSableContext(player, level, pos)) {
            if (data.trackedOres.contains(pos)) {
                removeTrackedOre(data, pos);
            }
            return;
        }

        BlockState state = level.getBlockState(pos);
        if (!ProtectedBlockSanitizer.isOre(state)) {
            if (data.trackedOres.contains(pos)) {
                removeTrackedOre(data, pos);
            }
            return;
        }

        if (ORE_DEBUG) data.debug.proximityOres++;
        boolean alreadyRevealed = data.revealedOres.contains(pos);
        trackOre(player, pos);
        if (alreadyRevealed) {
            return;
        }

        if (ORE_DEBUG) data.debug.proximityRevealAttempts++;
        revealTrackedOre(player, pos, state, "PHYSICAL_PROXIMITY");
    }

    private int processFastLook(ServerPlayer player, PlayerOreData data, int remainingBudget) {
        int size = data.candidatePositions.size();
        if (remainingBudget <= 0 || size == 0) {
            if (size == 0) {
                data.fastLookPending = false;
                data.fastLookScanCursor = 0;
            }
            return remainingBudget;
        }
        if (!data.fastLookPending) {
            return remainingBudget;
        }
        if (data.fastLookScanCursor >= size) {
            data.fastLookScanCursor = 0;
        }
        scanFastLookCandidates(data, size);
        return processFastLookSelections(player, data, remainingBudget);
    }

    private void scanFastLookCandidates(PlayerOreData data, int size) {
        for (int index = 0; index < MAX_FAST_LOOK_LOS_CHECKS_PER_TICK; index++) {
            data.fastLookCandidates[index] = null;
            data.fastLookCandidateScores[index] = -Double.MAX_VALUE;
        }

        int scanned = 0;
        while (data.fastLookScanCursor < size && scanned < MAX_FAST_LOOK_CANDIDATE_SCAN_PER_TICK) {
            BlockPos pos = data.candidatePositions.get(data.fastLookScanCursor++);
            scanned++;
            if (ORE_DEBUG) data.debug.fastScanned++;
            if (isValidTrackedViewCandidate(data, pos, MAX_DISTANCE_SQR)) {
                double score = fastLookCandidateScore(data, pos);
                if (score > -Double.MAX_VALUE) {
                    if (ORE_DEBUG) data.debug.fastRanked++;
                    insertFastLookCandidate(data, pos, score);
                }
            }
        }

        data.fastLookPending = data.fastLookScanCursor < size;
        if (!data.fastLookPending) {
            data.fastLookScanCursor = 0;
        }
    }

    private int processFastLookSelections(ServerPlayer player, PlayerOreData data, int remainingBudget) {
        int losChecks = 0;
        int maxLosChecks = Math.min(MAX_FAST_LOOK_LOS_CHECKS_PER_TICK, remainingBudget);
        for (int index = 0; index < MAX_FAST_LOOK_LOS_CHECKS_PER_TICK
                && losChecks < maxLosChecks && remainingBudget > 0; index++) {
            BlockPos pos = data.fastLookCandidates[index];
            if (pos == null) {
                break;
            }
            if (ORE_DEBUG) data.debug.fastSelected++;
            int before = remainingBudget;
            remainingBudget = processSingleHiddenCandidate(player, data, pos, remainingBudget, SOURCE_FAST_LOOK);
            if (remainingBudget < before) {
                losChecks++;
            }
        }
        return remainingBudget;
    }

    private void insertFastLookCandidate(PlayerOreData data, BlockPos pos, double score) {
        int size = MAX_FAST_LOOK_LOS_CHECKS_PER_TICK;
        int insertAt = size;
        for (int index = 0; index < size; index++) {
            if (score > data.fastLookCandidateScores[index]) {
                insertAt = index;
                break;
            }
        }
        if (insertAt >= size) {
            return;
        }
        for (int index = size - 1; index > insertAt; index--) {
            data.fastLookCandidates[index] = data.fastLookCandidates[index - 1];
            data.fastLookCandidateScores[index] = data.fastLookCandidateScores[index - 1];
        }
        data.fastLookCandidates[insertAt] = pos;
        data.fastLookCandidateScores[insertAt] = score;
    }

    private double fastLookCandidateScore(PlayerOreData data, BlockPos pos) {
        Vec3 target = SableOreIntegration.projectToGlobal(data.level, pos);
        Vec3 direction = target.subtract(data.eyePosition);
        double distanceSqr = direction.lengthSqr();
        if (distanceSqr > MAX_DISTANCE_SQR) {
            return -Double.MAX_VALUE;
        }
        double length = Math.sqrt(distanceSqr);
        if (length <= 1.0E-8D) {
            return -Double.MAX_VALUE;
        }
        double dot = data.lookVector.dot(direction.scale(1.0D / length));
        if (dot < VIEW_CONE_COS) {
            return -Double.MAX_VALUE;
        }
        double normalizedDistance = (length - FAST_RENDER_DISTANCE)
                / (MAX_DISTANCE - FAST_RENDER_DISTANCE);
        double clampedDistance = Math.max(0.0D, Math.min(1.0D, normalizedDistance));
        double distanceFactor = 1.0D - clampedDistance;
        return dot * 100.0D + distanceFactor;
    }

    private int processLookPriority(ServerPlayer player, PlayerOreData data, int remainingBudget) {
        if (remainingBudget <= 0 || data.candidatePositions.isEmpty()) {
            return remainingBudget;
        }
        if (data.lookPriorityCursor >= data.candidatePositions.size()) {
            data.lookPriorityCursor = 0;
        }

        int scanned = 0;
        int losChecks = 0;
        while (remainingBudget > 0 && scanned < MAX_LOOK_PRIORITY_SCAN_PER_TICK
                && losChecks < MAX_PRIORITY_LOS_CHECKS_PER_TICK
                && data.lookPriorityCursor < data.candidatePositions.size()) {
            BlockPos pos = data.candidatePositions.get(data.lookPriorityCursor++);
            scanned++;
            if (ORE_DEBUG) data.debug.priorityScanned++;
            if (isValidTrackedViewCandidate(data, pos, FAST_RENDER_DISTANCE_SQR)) {
                if (ORE_DEBUG) data.debug.prioritySelected++;
                int before = remainingBudget;
                remainingBudget = processSingleHiddenCandidate(
                        player, data, pos, remainingBudget, SOURCE_LOOK_PRIORITY);
                if (remainingBudget < before) {
                    losChecks++;
                }
            }
        }
        if (data.lookPriorityCursor >= data.candidatePositions.size()) {
            data.lookPriorityCursor = 0;
        }
        return remainingBudget;
    }

    private boolean isValidTrackedViewCandidate(PlayerOreData data, BlockPos pos, double maxDistanceSqr) {
        if (!data.trackedOres.contains(pos) || data.revealedOres.contains(pos)) {
            return false;
        }
        return isWithinDistance(data, pos, maxDistanceSqr) && isInsideViewCone(data, pos);
    }

    private void processHiddenCandidates(ServerPlayer player, PlayerOreData data,
                                         long currentTick, int remainingBudget) {
        int size = data.candidatePositions.size();
        if (remainingBudget <= 0 || size == 0) {
            return;
        }

        if (data.backgroundCursor >= size) {
            if (currentTick - data.lastBackgroundCycleTick < BACKGROUND_CYCLE_INTERVAL_TICKS) {
                return;
            }
            data.backgroundCursor = 0;
            data.lastBackgroundCycleTick = currentTick;
        }

        int scanned = 0;
        while (remainingBudget > 0 && scanned < MAX_HIDDEN_CANDIDATE_SCAN_PER_TICK
                && data.backgroundCursor < size) {
            BlockPos pos = data.candidatePositions.get(data.backgroundCursor++);
            scanned++;
            if (ORE_DEBUG) data.debug.backgroundScanned++;
            if (isValidTrackedViewCandidate(data, pos, MAX_DISTANCE_SQR)) {
                if (ORE_DEBUG) data.debug.backgroundSelected++;
                remainingBudget = processSingleHiddenCandidate(
                        player, data, pos, remainingBudget, SOURCE_BACKGROUND);
            }
        }
    }

    private int processSingleHiddenCandidate(ServerPlayer player, PlayerOreData data,
                                             BlockPos pos, int remainingBudget, String source) {
        if (remainingBudget <= 0) {
            return 0;
        }
        if (isExcludedBySableContext(player, pos)) {
            removeTrackedOre(data, pos);
            return remainingBudget;
        }
        long currentTick = player.serverLevel().getGameTime();
        if (isFreshPlacedOre(data, pos, currentTick)) {
            return remainingBudget;
        }
        BlockState state = player.serverLevel().getBlockState(pos);
        if (!ProtectedBlockSanitizer.isOre(state)) {
            removeTrackedOre(data, pos);
            return remainingBudget;
        }
        if (isOreSealedForCandidate(player.serverLevel(), data, pos, currentTick)) {
            return remainingBudget;
        }
        return testCandidateLineOfSight(player, data, pos, state, remainingBudget, source);
    }

    private boolean isExcludedBySableContext(ServerPlayer player, BlockPos pos) {
        ServerLevel level = player.serverLevel();
        return SableOreIntegration.isInSubLevel(level, pos)
                || SableOreIntegration.isInPlayerSableContext(player, level, pos);
    }

    private int testCandidateLineOfSight(ServerPlayer player, PlayerOreData data, BlockPos pos,
                                         BlockState state, int remainingBudget, String source) {
        remainingBudget--;
        if (ORE_DEBUG) {
            switch (source) {
                case SOURCE_FAST_LOOK -> data.debug.fastLos++;
                case SOURCE_LOOK_PRIORITY -> data.debug.priorityLos++;
                case SOURCE_BACKGROUND -> data.debug.backgroundLos++;
                default -> { /* Other sources use separate diagnostic counters. */ }
            }
        }

        boolean visible = hasLineOfSight(player, data, pos);
        if (!visible) {
            return remainingBudget;
        }
        if (ORE_DEBUG) {
            switch (source) {
                case SOURCE_FAST_LOOK -> data.debug.fastHits++;
                case SOURCE_LOOK_PRIORITY -> data.debug.priorityHits++;
                case SOURCE_BACKGROUND -> data.debug.backgroundHits++;
                default -> { /* Other sources use separate diagnostic counters. */ }
            }
        }
        revealTrackedOre(player, pos, state, source);
        return remainingBudget;
    }

    private boolean isOreSealedForCandidate(ServerLevel level, PlayerOreData data,
                                             BlockPos pos, long currentTick) {
        if (ORE_DEBUG) data.debug.sealedChecks++;
        if (level == null || pos == null || !level.hasChunk(pos.getX() >> 4, pos.getZ() >> 4)
                || !ProtectedBlockSanitizer.isOre(level.getBlockState(pos))) {
            data.lastSealedRefreshTicks.remove(pos);
            return false;
        }

        boolean sealed = SealedOreCache.isSealed(level, pos);
        if (!sealed) {
            data.lastSealedRefreshTicks.remove(pos);
            return false;
        }

        Long lastRefresh = data.lastSealedRefreshTicks.get(pos);
        if (lastRefresh == null) {
            data.lastSealedRefreshTicks.put(pos, currentTick);
            if (ORE_DEBUG) data.debug.sealedSkips++;
            return true;
        }
        if (currentTick - lastRefresh >= SEALED_CACHE_REFRESH_INTERVAL_TICKS) {
            if (ORE_DEBUG) data.debug.sealedRefreshes++;
            SealedOreCache.refresh(level, pos);
            data.lastSealedRefreshTicks.put(pos, currentTick);
            sealed = SealedOreCache.isSealed(level, pos);
            if (!sealed) {
                data.lastSealedRefreshTicks.remove(pos);
                return false;
            }
        }
        if (ORE_DEBUG) data.debug.sealedSkips++;
        return true;
    }

    private void revealTrackedOre(ServerPlayer player, BlockPos pos, BlockState state, String source) {
        if (player == null || pos == null || state == null) {
            return;
        }
        ServerLevel level = player.serverLevel();
        if (isExcludedBySableContext(player, pos)) {
            return;
        }
        PlayerOreData data = getOrCreatePlayerData(player, level);
        List<BlockPos> packetsToReveal;
        beginRevealedSnapshotBatch(player);
        try {
            packetsToReveal = revealSingleOreBlock(player, data, pos, state, true, source);
        } finally {
            endRevealedSnapshotBatch(player);
        }
        for (BlockPos revealedPos : packetsToReveal) {
            BlockState currentState = player.serverLevel().getBlockState(revealedPos);
            if (!ProtectedBlockSanitizer.isOre(currentState)) {
                continue;
            }
            if (data.revealedSnapshotBatchDepth > 0) {
                data.pendingRevealPackets.add(revealedPos.immutable());
            } else {
                revealOre(player, revealedPos, currentState);
            }
        }
    }

    /**
     * Reveals exactly one ore block.
     *
     * The old implementation walked all face-connected blocks of the same
     * ore type and marked them visible after checking LOS only for the seed.
     * That allowed a visible edge of a vein to disclose ore hidden behind
     * solid blocks. Every ore now has to pass the normal visibility pipeline
     * independently; this helper never traverses neighbouring positions.
     *
     * Callers must establish the visibility condition first (LOS, physical
     * proximity, or a short-lived player-placement exemption).
     */
    private List<BlockPos> revealSingleOreBlock(ServerPlayer player, PlayerOreData data,
                                                  BlockPos orePos, BlockState expectedState,
                                                  boolean sendPacket, String source) {
        if (player == null || data == null || orePos == null || expectedState == null
                || !ProtectedBlockSanitizer.isOre(expectedState)
                || isExcludedBySableContext(player, orePos)) {
            return List.of();
        }

        ServerLevel level = player.serverLevel();
        if (data.level != level
                || !level.hasChunk(orePos.getX() >> 4, orePos.getZ() >> 4)
                || !isWithinDistance(player, orePos, MAX_DISTANCE_SQR)) {
            return List.of();
        }

        BlockPos immutablePos = orePos.immutable();
        BlockState currentState = level.getBlockState(immutablePos);
        if (!ProtectedBlockSanitizer.isOre(currentState)
                || currentState.getBlock() != expectedState.getBlock()) {
            return List.of();
        }

        if (ORE_DEBUG) data.debug.singleRevealCalls++;
        boolean wasRevealed = data.revealedOres.contains(immutablePos);
        trackOre(player, immutablePos);
        markOreRevealed(player, immutablePos);
        if (ORE_DEBUG) data.debug.singleRevealBlocks++;

        if (wasRevealed) {
            return List.of();
        }

        if (ORE_DEBUG) data.debug.singleRevealNewBlocks++;
        if (ORE_DEBUG) {
            LOGGER.debug("[AntiESP-OreDebug][SINGLE] player={} source={} pos={}",
                    player.getName().getString(), source, immutablePos);
        }
        return sendPacket ? List.of(immutablePos) : List.of();
    }

    private void processRevealed(ServerPlayer player, PlayerOreData data, long currentTick) {
        if (data.revealedOreList.isEmpty()) {
            return;
        }
        if (data.lastRevealedProcessTick != Long.MIN_VALUE
                && currentTick - data.lastRevealedProcessTick < REVEALED_RECHECK_INTERVAL_TICKS) {
            return;
        }
        data.lastRevealedProcessTick = currentTick;
        int maxVisited = Math.min(MAX_REVEALED_RECHECKS_PER_TICK * 4, data.revealedOreList.size());
        for (int visited = 0; visited < maxVisited && !data.revealedOreList.isEmpty(); visited++) {
            normalizeRevealedCursor(data);
            BlockPos pos = data.revealedOreList.get(data.revealedOreCursor++);
            processRevealedPosition(player, data, pos, currentTick);
        }
    }

    private void processRevealedPosition(ServerPlayer player, PlayerOreData data,
                                         BlockPos pos, long currentTick) {
        if (isExcludedBySableContext(player, pos)) {
            removeTrackedOre(data, pos);
            return;
        }
        ServerLevel level = player.serverLevel();
        BlockState state = level.getBlockState(pos);
        if (!ProtectedBlockSanitizer.isOre(state)) {
            removeTrackedOre(data, pos);
            revealCurrentServerState(player, pos);
            return;
        }

        /*
         * Once an ore has been revealed to this player, camera rotation and
         * temporary occlusion must not revoke that information. The view cone,
         * sealed-cache and LOS checks are used only when deciding whether a
         * hidden ore may be revealed; they are deliberately NOT used here.
         *
         * A revealed ore is hidden again only after the player moves beyond
         * MAX_DISTANCE. Chunk unwatch separately drops tracking when the
         * client is no longer watching that chunk.
         *
         * Keep this check before the fresh-placement exemption: even a newly
         * placed ore must not remain revealed after the player has moved far
         * away. Every position is still handled independently.
         */
        if (!isWithinDistance(data, pos, MAX_DISTANCE_SQR)) {
            markOreHidden(player, pos);
            return;
        }
        if (isFreshPlacedOre(data, pos, currentTick)) {
            return;
        }
    }

    private boolean hasLineOfSight(ServerPlayer player, PlayerOreData data, BlockPos pos) {
        if (ORE_DEBUG) data.debug.totalLosChecks++;
        ServerLevel level = player.serverLevel();
        Vec3 eye = SableOreIntegration.projectToContainingSubLevel(level, data.eyePosition, pos);
        for (double[] sample : VISIBILITY_SAMPLES) {
            Vec3 target = new Vec3(pos.getX() + sample[0], pos.getY() + sample[1], pos.getZ() + sample[2]);
            if (traceVisibilityRay(level, player, eye, target, pos)) {
                if (ORE_DEBUG) data.debug.totalLosHits++;
                return true;
            }
        }
        return false;
    }

    private boolean traceVisibilityRay(ServerLevel level, ServerPlayer player,
                                       Vec3 start, Vec3 target, BlockPos targetPos) {
        Vec3 currentStart = start;
        for (int iteration = 0; iteration < 64; iteration++) {
            BlockHitResult hit = level.clip(new ClipContext(currentStart, target,
                    ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, player));
            if (hit.getType() == HitResult.Type.MISS || hit.getBlockPos().equals(targetPos)) {
                return true;
            }
            BlockState hitState = level.getBlockState(hit.getBlockPos());
            if (!isTransparentForVisibility(hitState)) {
                return false;
            }
            Vec3 direction = target.subtract(currentStart);
            double length = direction.length();
            if (length <= 1.0E-5D) {
                return true;
            }
            currentStart = hit.getLocation().add(direction.scale(1.0D / length).scale(1.0E-4D));
        }
        return false;
    }

    private boolean isTransparentForVisibility(BlockState state) {
        if (state == null || state.isAir()) {
            return true;
        }
        Block block = state.getBlock();
        if (block instanceof DoorBlock
                || block instanceof TrapDoorBlock
                || block instanceof FenceGateBlock) {
            // Closed doors/gates are solid LOS blockers. Only an actually
            // open state may be treated as pass-through.
            return state.getValue(BlockStateProperties.OPEN);
        }
        if (block instanceof IronBarsBlock) {
            return true;
        }
        return !state.canOcclude();
    }

    private boolean isWithinPhysicalProximity(ServerPlayer player, BlockPos pos) {
        Vec3 playerCenter = Vec3.atCenterOf(player.blockPosition());
        Vec3 oreCenter = SableOreIntegration.projectToGlobal(player.serverLevel(), pos);
        return Math.abs(oreCenter.x - playerCenter.x) <= PHYSICAL_PROXIMITY_RADIUS
                && Math.abs(oreCenter.y - playerCenter.y) <= PHYSICAL_PROXIMITY_RADIUS
                && Math.abs(oreCenter.z - playerCenter.z) <= PHYSICAL_PROXIMITY_RADIUS;
    }

    private boolean isInsideViewCone(PlayerOreData data, BlockPos pos) {
        Vec3 target = SableOreIntegration.projectToGlobal(data.level, pos);
        Vec3 direction = target.subtract(data.eyePosition);
        if (direction.lengthSqr() <= 1.0E-8D) {
            return true;
        }
        return data.lookVector.dot(direction.normalize()) >= VIEW_CONE_COS;
    }

    private boolean isWithinDistance(ServerPlayer player, BlockPos pos, double maxDistanceSqr) {
        return SableOreIntegration.distanceSquared(player.serverLevel(), player.getEyePosition(), pos)
                <= maxDistanceSqr;
    }

    private boolean isWithinDistance(PlayerOreData data, BlockPos pos, double maxDistanceSqr) {
        return distanceToEyeSqr(data, pos) <= maxDistanceSqr;
    }

    private double distanceToEyeSqr(PlayerOreData data, BlockPos pos) {
        return SableOreIntegration.distanceSquared(data.level, data.eyePosition, pos);
    }

    private void revealOre(ServerPlayer player, BlockPos pos, BlockState state) {
        if (player == null || pos == null || state == null || isExcludedBySableContext(player, pos)) {
            return;
        }
        PlayerOreData data = PLAYER_DATA.get(player.getUUID());
        if (data != null) {
            if (ORE_DEBUG) data.debug.orePackets++;
        }
        player.connection.send(new ClientboundBlockUpdatePacket(pos, state));
    }

    private void revealCurrentServerState(ServerPlayer player, BlockPos pos) {
        if (player == null || pos == null || isExcludedBySableContext(player, pos)) {
            return;
        }
        BlockState state = player.serverLevel().getBlockState(pos);
        revealOre(player, pos, state);
    }

    private void hideOre(ServerPlayer player, BlockPos pos) {
        if (player == null || pos == null || isExcludedBySableContext(player, pos)) {
            return;
        }
        PlayerOreData data = PLAYER_DATA.get(player.getUUID());
        if (data != null && data.revealedSnapshot.get().contains(pos.immutable())) {
            return;
        }
        BlockState serverState = player.serverLevel().getBlockState(pos);
        if (!ProtectedBlockSanitizer.isOre(serverState)) {
            revealCurrentServerState(player, pos);
            return;
        }
        BlockState replacement = ProtectedBlockSanitizer.getOreReplacementState(player.serverLevel(), serverState);
        if (data != null) {
            if (ORE_DEBUG) data.debug.hidePackets++;
        }
        player.connection.send(new ClientboundBlockUpdatePacket(pos, replacement));
    }

    private void logDirectReveal(ServerPlayer player, BlockPos pos, String source) {
        if (!ORE_DEBUG) {
            return;
        }
        LOGGER.info("[AntiESP-OreDebug][DIRECT] player={} source={} pos={}",
                player.getName().getString(), source, pos);
    }

    private PlayerOreData getOrCreatePlayerData(ServerPlayer player, ServerLevel level) {
        UUID uuid = player.getUUID();
        PlayerOreData existing = PLAYER_DATA.get(uuid);
        if (existing != null && existing.level == level) {
            return existing;
        }
        PlayerOreData created = new PlayerOreData(level);
        PLAYER_DATA.put(uuid, created);
        return created;
    }

    private void removeTrackedOre(PlayerOreData data, BlockPos pos) {
        boolean wasTracked = data.trackedOres.remove(pos);
        if (wasTracked) {
            long chunkKey = ChunkPos.asLong(
                    SectionPos.blockToSectionCoord(pos.getX()),
                    SectionPos.blockToSectionCoord(pos.getZ())
            );
            Map<Integer, Set<BlockPos>> chunkSections = data.oresByChunk.get(chunkKey);
            if (chunkSections != null) {
                int sectionY = SectionPos.blockToSectionCoord(pos.getY());
                Set<BlockPos> sectionOres = chunkSections.get(sectionY);
                if (sectionOres != null) {
                    sectionOres.remove(pos);
                    if (sectionOres.isEmpty()) {
                        chunkSections.remove(sectionY);
                    }
                }
                if (chunkSections.isEmpty()) {
                    data.oresByChunk.remove(chunkKey);
                }
            }
        }
        data.freshPlacedOres.remove(pos);
        data.sableRestoredOres.remove(pos);
        data.lastSealedRefreshTicks.remove(pos);
        data.pendingRevealPackets.remove(pos);
        SealedOreCache.remove(data.level, pos);
        boolean snapshotChanged = data.revealedOres.remove(pos);
        if (snapshotChanged) {
            removeFromRevealedList(data, pos);
            requestRevealedSnapshotPublish(data);
        }
        if (wasTracked) {
            invalidateCandidateCache(data);
        }
    }

    private void removeFromRevealedList(PlayerOreData data, BlockPos pos) {
        Integer indexObject = data.revealedOreIndices.remove(pos);
        if (indexObject == null) {
            return;
        }
        int index = indexObject;
        int lastIndex = data.revealedOreList.size() - 1;
        if (index != lastIndex) {
            BlockPos last = data.revealedOreList.get(lastIndex);
            data.revealedOreList.set(index, last);
            data.revealedOreIndices.put(last, index);
            if (data.revealedOreCursor == lastIndex) {
                data.revealedOreCursor = index;
            }
        }
        data.revealedOreList.remove(lastIndex);
        normalizeRevealedCursor(data);
    }

    private void normalizeRevealedCursor(PlayerOreData data) {
        if (data.revealedOreList.isEmpty()) {
            data.revealedOreCursor = 0;
            return;
        }
        if (data.revealedOreCursor >= data.revealedOreList.size()) {
            data.revealedOreCursor = 0;
        }
    }

    private void requestRevealedSnapshotPublish(PlayerOreData data) {
        if (data.revealedSnapshotBatchDepth > 0) {
            data.revealedSnapshotDirty = true;
        } else {
            publishRevealedSnapshot(data);
        }
    }

    private void publishRevealedSnapshot(PlayerOreData data) {
        data.revealedSnapshot.set(Set.copyOf(data.revealedOres));
    }

    private void removeRevealedEntriesFromMissingTracked(PlayerOreData data) {
        for (int index = data.revealedOreList.size() - 1; index >= 0; index--) {
            BlockPos pos = data.revealedOreList.get(index);
            if (!data.revealedOres.contains(pos)) {
                data.revealedOreList.remove(index);
                data.revealedOreIndices.remove(pos);
            }
        }
        rebuildRevealedIndices(data);
        normalizeRevealedCursor(data);
    }

    private void rebuildRevealedIndices(PlayerOreData data) {
        data.revealedOreIndices.clear();
        for (int index = 0; index < data.revealedOreList.size(); index++) {
            data.revealedOreIndices.put(data.revealedOreList.get(index), index);
        }
    }

    private static float angleDifference(float a, float b) {
        float difference = Math.abs(a - b) % 360.0F;
        return difference > 180.0F ? 360.0F - difference : difference;
    }

    private void reportOreDiagnostics(ServerPlayer player, PlayerOreData data, long currentTick) {
        if (!ORE_DEBUG) {
            return;
        }
        if (data.lastDiagnosticsTick == Long.MIN_VALUE) {
            data.lastDiagnosticsTick = currentTick;
            return;
        }
        if (currentTick - data.lastDiagnosticsTick < 20L) {
            return;
        }

        data.lastDiagnosticsTick = currentTick;
        OreDebugCounters d = data.debug;
        LOGGER.info("[AntiESP-OreDebug] player={} dimension={} pos={} tracked={} revealed={} chunks={} "
                        + "track calls/new={}/{} visibility queries/true/false={}/{}/{} lastReason={} reasons={} "
                        + "globalVisibility calls/true/false={}/{}/{} proximity positions/ores/attempts={}/{}/{} "
                        + "FAST scan/ranked/selected/LOS/hits={}/{}/{}/{}/{} cursor={}/{} pending={} "
                        + "PRIORITY scan/selected/LOS/hits={}/{}/{}/{} BACKGROUND scan/selected/LOS/hits={}/{}/{}/{} "
                        + "LOS total/hits={}/{} SEALED checks/skips/refreshes={}/{}/{} chunkPacketCalls={} "
                        + "packetQueryCalls/LOS/hits={}/{}/{} SINGLE calls/blocks/new={}/{}/{} packets reveal/hide={}/{} "
                        + "chunkUnwatch calls/removed={}/{}",
                player.getName().getString(), data.level.dimension().location(), player.blockPosition(),
                data.trackedOres.size(), data.revealedOres.size(), data.oresByChunk.size(),
                d.trackCalls, d.trackNew, d.visibilityQueries, d.visibilityTrue, d.visibilityFalse,
                d.lastVisibilityReason, d.visibilityReasons, GLOBAL_VISIBILITY_CALLS.sum(),
                GLOBAL_VISIBILITY_TRUE.sum(), GLOBAL_VISIBILITY_FALSE.sum(), d.proximityPositions,
                d.proximityOres, d.proximityRevealAttempts, d.fastScanned, d.fastRanked, d.fastSelected,
                d.fastLos, d.fastHits, data.fastLookScanCursor, data.candidatePositions.size(),
                data.fastLookPending, d.priorityScanned, d.prioritySelected, d.priorityLos, d.priorityHits,
                d.backgroundScanned, d.backgroundSelected, d.backgroundLos, d.backgroundHits,
                d.totalLosChecks, d.totalLosHits, d.sealedChecks, d.sealedSkips, d.sealedRefreshes,
                d.chunkPacketCalls, d.packetQueryCalls, d.packetQueryLos, d.packetQueryHits,
                d.singleRevealCalls, d.singleRevealBlocks, d.singleRevealNewBlocks, d.orePackets, d.hidePackets,
                d.chunkUnwatchCalls, d.chunkUnwatchRemoved);
        data.debug = new OreDebugCounters();
    }

    private static final class OreDebugCounters {
        long trackCalls;
        long trackNew;
        long visibilityQueries;
        long visibilityTrue;
        long visibilityFalse;
        String lastVisibilityReason = "NONE";
        final Map<String, Long> visibilityReasons = new HashMap<>();
        long proximityPositions;
        long proximityOres;
        long proximityRevealAttempts;
        long fastScanned;
        long fastRanked;
        long fastSelected;
        long fastLos;
        long fastHits;
        long priorityScanned;
        long prioritySelected;
        long priorityLos;
        long priorityHits;
        long backgroundScanned;
        long backgroundSelected;
        long backgroundLos;
        long backgroundHits;
        long totalLosChecks;
        long totalLosHits;
        long sealedChecks;
        long sealedSkips;
        long sealedRefreshes;
        long chunkPacketCalls;
        long packetQueryCalls;
        long packetQueryLos;
        long packetQueryHits;
        long singleRevealCalls;
        long singleRevealBlocks;
        long singleRevealNewBlocks;
        long orePackets;
        long hidePackets;
        long chunkUnwatchCalls;
        long chunkUnwatchRemoved;
    }

    private static final class PlayerOreData {
        private final ServerLevel level;
        private final Map<Long, Map<Integer, Set<BlockPos>>> oresByChunk = new HashMap<>();
        private final Set<BlockPos> trackedOres = new HashSet<>();
        private final Set<BlockPos> revealedOres = new HashSet<>();
        private final Map<BlockPos, Long> freshPlacedOres = new HashMap<>();
        private final Map<BlockPos, Long> sableRestoredOres = new HashMap<>();
        private final List<BlockPos> revealedOreList = new ArrayList<>();
        private final Map<BlockPos, Integer> revealedOreIndices = new HashMap<>();
        private final Set<BlockPos> pendingRevealPackets = new HashSet<>();
        private final AtomicReference<Set<BlockPos>> revealedSnapshot = new AtomicReference<>(Set.of());
        private final Map<BlockPos, Long> lastSealedRefreshTicks = new HashMap<>();
        private int revealedSnapshotBatchDepth;
        private boolean revealedSnapshotDirty;
        private Vec3 fastLookAnchor = Vec3.ZERO;
        private boolean fastLookInitialized;
        private boolean fastLookPending;
        private int fastLookScanCursor;
        private final BlockPos[] fastLookCandidates = new BlockPos[MAX_FAST_LOOK_LOS_CHECKS_PER_TICK];
        private final double[] fastLookCandidateScores = new double[MAX_FAST_LOOK_LOS_CHECKS_PER_TICK];
        private final List<BlockPos> candidatePositions = new ArrayList<>();
        private int lookPriorityCursor;
        private boolean candidateCacheDirty = true;
        private int priorityAnchorChunkX = Integer.MIN_VALUE;
        private int priorityAnchorChunkZ = Integer.MIN_VALUE;
        private int priorityAnchorSectionY = Integer.MIN_VALUE;
        private int backgroundCursor;
        private int revealedOreCursor;
        private long lastBackgroundCycleTick = Long.MIN_VALUE;
        private long lastRevealedProcessTick = Long.MIN_VALUE;
        private long lastDiagnosticsTick = Long.MIN_VALUE;
        private double lastX = Double.NaN;
        private double lastY = Double.NaN;
        private double lastZ = Double.NaN;
        private float lastYaw;
        private float lastPitch;
        private Vec3 eyePosition = Vec3.ZERO;
        private Vec3 lookVector = Vec3.ZERO;
        private OreDebugCounters debug = new OreDebugCounters();

        private PlayerOreData(ServerLevel level) {
            this.level = level;
        }
    }

    private record ChunkOffset(int x, int z) {
    }

    private record ChunkRemovalResult(boolean trackedChanged, boolean snapshotChanged) {
    }

    private static final class ChunkPosLong {
        private ChunkPosLong() {
        }

        private static long asLong(int x, int z) {
            return (x & 0xFFFFFFFFL) << 32 | (z & 0xFFFFFFFFL);
        }
    }
}
