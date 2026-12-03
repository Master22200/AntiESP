package com.example.examplemod;

import net.minecraft.util.Mth;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.event.level.ChunkWatchEvent;
import net.minecraftforge.event.TickEvent;


/**
 * Tracks protected-container visibility separately for every player.
 *
 * The real server world is never changed.
 *
 * For a particular player:
 *
 *     visible container -> real BlockState
 *     hidden container  -> AIR
 *
 * Sable / Aeronautics sub-levels are intentionally excluded from
 * AntiESP container tracking. Their containers remain fully visible.
 *
 * Scheduling model:
 *
 *     - PlayerTickEvent.Post detects player pose changes and processes
 *       only dirty players.
 *     - Dirty processing is coalesced to at most once every
 *       DIRTY_UPDATE_INTERVAL_TICKS game ticks per player.
 *     - A small round-robin fallback periodically rechecks players
 *       even when no movement was observed. This is deliberately bounded
 *       so the fallback cannot recreate the old "all players every 2 ticks"
 *       burst.
 *
 * The visibility algorithm itself is intentionally unchanged:
 *
 *     - physical proximity: 10 blocks
 *     - maximum distance: 64 blocks
 *     - view angle: 180 degrees
 *     - 9 visibility samples
 *     - existing voxel/DDA ray traversal
 */
public final class BarrelVisibilityManager {

    private static final double MAX_DISTANCE = 64.0D;

    /*
     * Бесплатное физическое раскрытие контейнера.
     * Если расстояние между физическими AABB игрока и контейнера
     * не превышает одного блока, view cone и LOS не нужны.
     */
    private static final double PHYSICAL_REVEAL_DISTANCE = 10.0D;

    private static final double PHYSICAL_REVEAL_DISTANCE_SQR =
            PHYSICAL_REVEAL_DISTANCE * PHYSICAL_REVEAL_DISTANCE;

    private static final double MAX_VIEW_ANGLE_DEGREES = 180.0D;

    /*
     * Dirty-player processing is deliberately kept at the old
     * two-tick cadence so that continuous movement/rotation cannot
     * turn this system into a full container scan every single tick.
     */
    private static final int DIRTY_UPDATE_INTERVAL_TICKS = 2;

    /*
     * Consistency fallback.
     *
     * A small number of players are considered every server tick in
     * round-robin order. A player is actually reprocessed only after
     * this many ticks since their previous full visibility update.
     *
     * This guarantees eventual recovery from world changes which did
     * not generate one of AntiESP's explicit invalidation events without
     * restoring the previous all-players-every-2-ticks workload.
     */
    private static final int FALLBACK_INTERVAL_TICKS = 20;

    /*
     * Hard upper bound on the amount of full player visibility work
     * introduced by the consistency fallback during one server tick.
     */
    private static final int FALLBACK_PLAYERS_PER_TICK = 2;

    private static final double RAY_EPSILON = 0.000001D;

    private record TrackingChunkKey(
            Level level,
            ChunkPos chunkPos
    ) {
    }

    private record ContainerKey(
            Level level,
            BlockPos pos
    ) {
    }

    /**
     * Per-player scheduling state.
     *
     * This does not replace the authoritative visibility state.
     * It only controls when the existing visibility algorithm is run.
     */
    private static final class PlayerUpdateState {

        private boolean poseInitialized;

        private double lastX;
        private double lastY;
        private double lastZ;

        private float lastYRot;
        private float lastXRot;

        private boolean dirty;

        private int ticksSinceLastUpdate;

        private void observePose(
                ServerPlayer player
        ) {
            double x =
                    player.getX();

            double y =
                    player.getY();

            double z =
                    player.getZ();

            float yRot =
                    player.getYRot();

            float xRot =
                    player.getXRot();

            if (!poseInitialized) {
                poseInitialized = true;

                lastX = x;
                lastY = y;
                lastZ = z;

                lastYRot = yRot;
                lastXRot = xRot;

                return;
            }

            boolean changed =
                    Double.compare(
                            lastX,
                            x
                    ) != 0
                            || Double.compare(
                            lastY,
                            y
                    ) != 0
                            || Double.compare(
                            lastZ,
                            z
                    ) != 0
                            || Float.compare(
                            lastYRot,
                            yRot
                    ) != 0
                            || Float.compare(
                            lastXRot,
                            xRot
                    ) != 0;

            lastX = x;
            lastY = y;
            lastZ = z;

            lastYRot = yRot;
            lastXRot = xRot;

            if (changed) {
                dirty = true;
            }
        }

        private void markDirty() {
            dirty = true;
        }

        private void tickSinceLastUpdate() {
            if (ticksSinceLastUpdate < FALLBACK_INTERVAL_TICKS) {
                ticksSinceLastUpdate++;
            }
        }

        private boolean isDirtyAndReady() {
            return dirty
                    && ticksSinceLastUpdate
                    >= DIRTY_UPDATE_INTERVAL_TICKS;
        }

        private boolean isFallbackReady() {
            return ticksSinceLastUpdate
                    >= FALLBACK_INTERVAL_TICKS;
        }

        private void resetAfterProcessing() {
            dirty = false;
            ticksSinceLastUpdate = 0;
        }
    }

    private final Map<UUID, Map<TrackingChunkKey, Set<BlockPos>>> containersByPlayer =
            new HashMap<>();

    private final Map<UUID, Set<ContainerKey>> visibleContainersByPlayer =
            new HashMap<>();

    private final Map<UUID, ServerLevel> levelByPlayer =
            new HashMap<>();

    private final Map<UUID, PlayerUpdateState> playerUpdateStates =
            new HashMap<>();

    private int fallbackPlayerCursor;

    private static final class RayTraversal {

        private int blockX;
        private int blockY;
        private int blockZ;

        private final int stepX;
        private final int stepY;
        private final int stepZ;

        private final double tDeltaX;
        private final double tDeltaY;
        private final double tDeltaZ;

        private double tMaxX;
        private double tMaxY;
        private double tMaxZ;

        private double currentT;

        private RayTraversal(
                Vec3 start,
                Vec3 direction
        ) {
            this.blockX =
                    floorBlock(
                            start.x
                    );

            this.blockY =
                    floorBlock(
                            start.y
                    );

            this.blockZ =
                    floorBlock(
                            start.z
                    );

            this.stepX =
                    calculateStep(
                            direction.x
                    );

            this.stepY =
                    calculateStep(
                            direction.y
                    );

            this.stepZ =
                    calculateStep(
                            direction.z
                    );

            this.tDeltaX =
                    calculateDelta(
                            direction.x
                    );

            this.tDeltaY =
                    calculateDelta(
                            direction.y
                    );

            this.tDeltaZ =
                    calculateDelta(
                            direction.z
                    );

            this.tMaxX =
                    calculateInitialT(
                            direction.x,
                            blockX,
                            start.x,
                            stepX
                    );

            this.tMaxY =
                    calculateInitialT(
                            direction.y,
                            blockY,
                            start.y,
                            stepY
                    );

            this.tMaxZ =
                    calculateInitialT(
                            direction.z,
                            blockZ,
                            start.z,
                            stepZ
                    );

            this.currentT = 0.0D;
        }

        private static int floorBlock(
                double value
        ) {
            return (int) Math.floor(
                    value
            );
        }

        private static int calculateStep(
                double delta
        ) {
            return Integer.compare(
                    Double.compare(
                            delta,
                            0.0D
                    ),
                    0
            );
        }

        private static double calculateDelta(
                double delta
        ) {
            return delta == 0.0D
                    ? Double.POSITIVE_INFINITY
                    : Math.abs(
                            1.0D / delta
                    );
        }

        private static double calculateInitialT(
                double delta,
                int block,
                double start,
                int step
        ) {
            if (delta == 0.0D) {
                return Double.POSITIVE_INFINITY;
            }

            double nextBoundary =
                    step > 0
                            ? block + 1.0D
                            : block;

            return Math.abs(
                    (nextBoundary - start) / delta
            );
        }

        private double nextT() {
            return Math.min(
                    tMaxX,
                    Math.min(
                            tMaxY,
                            tMaxZ
                    )
            );
        }

        private void advance() {
            double nextT =
                    nextT();

            boolean crossedX =
                    Math.abs(
                            tMaxX - nextT
                    ) < RAY_EPSILON;

            boolean crossedY =
                    Math.abs(
                            tMaxY - nextT
                    ) < RAY_EPSILON;

            boolean crossedZ =
                    Math.abs(
                            tMaxZ - nextT
                    ) < RAY_EPSILON;

            if (crossedX) {
                blockX += stepX;
                tMaxX += tDeltaX;
            }

            if (crossedY) {
                blockY += stepY;
                tMaxY += tDeltaY;
            }

            if (crossedZ) {
                blockZ += stepZ;
                tMaxZ += tDeltaZ;
            }

            currentT = nextT;
        }

        private BlockPos currentPos() {
            return new BlockPos(
                    blockX,
                    blockY,
                    blockZ
            );
        }

        private boolean reached(
                BlockPos target
        ) {
            return blockX == target.getX()
                    && blockY == target.getY()
                    && blockZ == target.getZ();
        }

        private double currentT() {
            return currentT;
        }

        private boolean finished() {
            return currentT >= 1.0D;
        }
    }

    private record RaySegment(
            Vec3 start,
            Vec3 end
    ) {

        private boolean isTooShort() {
            return start.distanceToSqr(
                    end
            ) <= RAY_EPSILON * RAY_EPSILON;
        }
    }

    /**
     * Public visibility query used by other AntiESP systems.
     *
     * The Level comes from the authoritative interaction event.
     *
     * Sable/Aeronautics containers are outside ordinary AntiESP
     * container visibility rules when they belong to the player's
     * current Sable context.
     */
    public boolean isBarrelVisible(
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
         * Sable/Aeronautics interaction is outside ordinary AntiESP
         * container visibility rules.
         */
        if (SableOreIntegration.isInPlayerSableContext(
                player,
                level,
                pos
        )) {
            return true;
        }

        /*
         * Ordinary container tracking belongs to the player's
         * actual ServerLevel.
         */
        if (level != player.serverLevel()) {
            return false;
        }

        return isBarrelVisible(
                player,
                pos
        );
    }

    /**
     * Compatibility/public visibility query used by existing
     * AntiESP systems.
     */
    public boolean isBarrelVisible(
            ServerPlayer player,
            BlockPos pos
    ) {
        if (player == null
                || pos == null) {
            return false;
        }

        ServerLevel level =
                player.serverLevel();

        /*
         * Full AntiESP bypass for a block which is actually located
         * inside a Sable/Aeronautics sub-level.
         */
        if (SableOreIntegration.isInSubLevel(
                level,
                pos
        )) {
            return true;
        }

        BlockState containerState =
                ProtectedBlockSanitizer.getLoadedBlockState(level, pos);
        if (containerState == null) {
            return false;
        }

        BlockEntity containerEntity =
                ProtectedBlockSanitizer.getLoadedBlockEntity(level, pos);

        if (!ProtectedContainerRegistry.isProtectedContainer(
                containerState,
                containerEntity
        )) {
            return false;
        }

        /*
         * Физическая близость имеет приоритет над направлением взгляда
         * и LOS. Используется только серверный AABB игрока.
         */
        if (isWithinPhysicalProximity(
                player,
                new AABB(pos)
        )) {
            return true;
        }

        double centerX =
                pos.getX() + 0.5D;

        double centerY =
                pos.getY() + 0.5D;

        double centerZ =
                pos.getZ() + 0.5D;

        if (player.distanceToSqr(
                centerX,
                centerY,
                centerZ
        ) > MAX_DISTANCE * MAX_DISTANCE) {
            return false;
        }

        Vec3 eyePosition =
                player.getEyePosition(
                        1.0F
                );

        Vec3 viewVector =
                player.getViewVector(
                        1.0F
                );

        double cosLimit =
                Math.cos(
                        Math.toRadians(
                                MAX_VIEW_ANGLE_DEGREES / 2.0D
                        )
                );

        double centerXMin =
                pos.getX() + 0.08D;

        double centerXMax =
                pos.getX() + 0.92D;

        double centerYMin =
                pos.getY() + 0.08D;

        double centerYMax =
                pos.getY() + 0.92D;

        double centerZMin =
                pos.getZ() + 0.08D;

        double centerZMax =
                pos.getZ() + 0.92D;

        double[][] samplePoints = {
                {
                        centerX,
                        centerY,
                        centerZ
                },
                {
                        centerXMin,
                        centerYMin,
                        centerZMin
                },
                {
                        centerXMin,
                        centerYMin,
                        centerZMax
                },
                {
                        centerXMax,
                        centerYMin,
                        centerZMin
                },
                {
                        centerXMax,
                        centerYMin,
                        centerZMax
                },
                {
                        centerXMin,
                        centerYMax,
                        centerZMin
                },
                {
                        centerXMin,
                        centerYMax,
                        centerZMax
                },
                {
                        centerXMax,
                        centerYMax,
                        centerZMin
                },
                {
                        centerXMax,
                        centerYMax,
                        centerZMax
                }
        };

        for (double[] sample :
                samplePoints) {

            Vec3 target =
                    new Vec3(
                            sample[0],
                            sample[1],
                            sample[2]
                    );

            if (isSampleVisible(
                    player,
                    level,
                    eyePosition,
                    viewVector,
                    cosLimit,
                    target,
                    pos
            )) {
                return true;
            }
        }

        return false;
    }

    /**
     * Регистрирует контейнер, который Sable только что восстановил
     * обратно в parent ServerLevel.
     *
     * Важно:
     *
     * - на момент HEAD-инъекции BlockState/BlockEntity ещё может
     *   находиться в переходном состоянии;
     * - поэтому здесь мы не отправляем пакет немедленно;
     * - контейнер добавляется только игрокам, которые уже реально
     *   watch'ят соответствующий chunk;
     * - контейнер помечается dirty;
     * - ближайший PlayerTick/update fallback увидит уже фактический
     *   state и выполнит обычный reveal/hide pipeline;
     * - если контейнер должен быть видимым, revealContainer()
     *   отправит и BlockState, и BlockEntity.
     *
     * Это устраняет состояние "сундук невидим до ПКМ" без создания
     * fake tracking для unwatched chunks.
     */
    public void markSableRestoredContainer(
            ServerLevel level,
            BlockPos pos,
            BlockState restoredState
    ) {
        if (level == null
                || pos == null
                || restoredState == null) {
            return;
        }

        if (!ProtectedContainerRegistry.isProtectedContainer(
                restoredState,
                null
        )) {
            return;
        }

        /*
         * На всякий случай не регистрируем настоящий sub-level.
         */
        if (SableOreIntegration.isInSubLevel(
                level,
                pos
        )) {
            return;
        }

        BlockPos immutablePos =
                pos.immutable();

        ChunkPos chunkPos =
                new ChunkPos(
                        immutablePos
                );

        TrackingChunkKey trackingKey =
                new TrackingChunkKey(
                        level,
                        chunkPos
                );

        for (ServerPlayer player :
                level.players()) {

            if (player == null
                    || player.serverLevel() != level) {
                continue;
            }

            UUID playerId =
                    player.getUUID();

            /*
             * IMPORTANT:
             *
             * Do NOT create a new tracking chunk here.
             * Sable restore is allowed to reinsert the container only
             * for a chunk which is already tracked for this player.
             */
            Map<TrackingChunkKey, Set<BlockPos>> playerChunks =
                    containersByPlayer.get(
                            playerId
                    );

            if (playerChunks == null) {
                continue;
            }

            Set<BlockPos> containers =
                    playerChunks.get(
                            trackingKey
                    );

            if (containers == null) {
                continue;
            }

            containers.add(
                    immutablePos
            );

            /*
             * Принудительно считаем восстановленный контейнер
             * "требующим новой проверки".
             *
             * Поэтому даже если старое состояние было visible,
             * на следующем updatePlayer() получим полноценный
             * authoritative BlockState + BlockEntity.
             */
            Set<ContainerKey> visible =
                    visibleContainersByPlayer.computeIfAbsent(
                            playerId,
                            ignored -> new HashSet<>()
                    );

            visible.remove(
                    new ContainerKey(
                            level,
                            immutablePos
                    )
            );

            markPlayerDirty(
                    playerId
            );
        }
    }

    /**
     * Marks one player dirty without performing visibility work
     * immediately.
     *
     * All actual world reads and visibility calculations remain on
     * the normal server thread.
     */
    private void markPlayerDirty(
            UUID playerId
    ) {
        if (playerId == null) {
            return;
        }

        PlayerUpdateState state =
                playerUpdateStates.computeIfAbsent(
                        playerId,
                        ignored -> new PlayerUpdateState()
                );

        state.markDirty();
    }

    /**
     * Обрабатывает один player tick.
     *
     * PlayerTickEvent.Post вызывается и на client, и на server,
     * поэтому здесь отбираем только ServerPlayer.
     *
     * Движение/rotation не запускают full scan немедленно:
     * dirty-состояние коалесцируется и обрабатывается не чаще,
     * чем раз в DIRTY_UPDATE_INTERVAL_TICKS.
     */
    @SubscribeEvent
    public void onPlayerTick(
            TickEvent.PlayerTickEvent event
    ) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        if (!(event.player instanceof ServerPlayer player)) {
            return;
        }

        UUID playerId =
                player.getUUID();

        PlayerUpdateState state =
                playerUpdateStates.computeIfAbsent(
                        playerId,
                        ignored -> new PlayerUpdateState()
                );

        state.observePose(
                player
        );

        state.tickSinceLastUpdate();

        if (!state.isDirtyAndReady()) {
            return;
        }

        updatePlayer(
                player
        );

        state.resetAfterProcessing();
    }

    /**
     * Проверяет физическую близость ServerPlayer к контейнеру.
     *
     * Расстояние считается между AABB игрока и полным 1x1x1
     * AABB блока. Это не зависит от yaw/pitch и client camera.
     */
    private boolean isWithinPhysicalProximity(
            ServerPlayer player,
            AABB containerBox
    ) {
        AABB playerBox =
                player.getBoundingBox();

        double dx =
                distanceBetweenIntervals(
                        playerBox.minX,
                        playerBox.maxX,
                        containerBox.minX,
                        containerBox.maxX
                );

        double dy =
                distanceBetweenIntervals(
                        playerBox.minY,
                        playerBox.maxY,
                        containerBox.minY,
                        containerBox.maxY
                );

        double dz =
                distanceBetweenIntervals(
                        playerBox.minZ,
                        playerBox.maxZ,
                        containerBox.minZ,
                        containerBox.maxZ
                );

        return dx * dx
                + dy * dy
                + dz * dz
                <= PHYSICAL_REVEAL_DISTANCE_SQR;
    }

    private static double distanceBetweenIntervals(
            double firstMin,
            double firstMax,
            double secondMin,
            double secondMax
    ) {
        if (firstMax < secondMin) {
            return secondMin - firstMax;
        }

        if (secondMax < firstMin) {
            return firstMin - secondMax;
        }

        return 0.0D;
    }

    private boolean isSampleVisible(
            ServerPlayer player,
            Level level,
            Vec3 eyePosition,
            Vec3 viewVector,
            double cosLimit,
            Vec3 target,
            BlockPos targetPos
    ) {
        Vec3 direction =
                target.subtract(
                        eyePosition
                );

        double length =
                direction.length();

        if (length <= 0.0001D) {
            return true;
        }

        Vec3 normalized =
                direction.scale(
                        1.0D / length
                );

        double dot =
                viewVector.dot(
                        normalized
                );

        if (dot < cosLimit) {
            return false;
        }

        return canSeeThroughToContainer(
                player,
                level,
                eyePosition,
                target,
                targetPos
        );
    }

    private boolean canSeeThroughToContainer(
            ServerPlayer player,
            Level level,
            Vec3 start,
            Vec3 target,
            BlockPos targetPos
    ) {
        Vec3 direction =
                target.subtract(
                        start
                );

        if (isRayZeroLength(
                direction
        )) {
            return true;
        }

        RayTraversal ray =
                new RayTraversal(
                        start,
                        direction
                );

        CollisionContext collisionContext =
                CollisionContext.of(
                        player
                );

        final int maxSteps = 256;

        for (int step = 0;
                step < maxSteps;
                step++) {

            if (ray.reached(
                    targetPos
            )) {
                return true;
            }

            BlockPos currentPos =
                    ray.currentPos();

            BlockState state =
                    ProtectedBlockSanitizer.getLoadedBlockState(level, currentPos);
            if (state == null) {
                // An unloaded voxel is a hard LOS blocker, not a reason
                // to synchronously load a chunk while tracing visibility.
                return false;
            }

            double nextT =
                    ray.nextT();

            RaySegment segment =
                    createRaySegment(
                            start,
                            direction,
                            ray.currentT(),
                            nextT
                    );

            if (isVoxelBlockingRay(
                    level,
                    currentPos,
                    state,
                    collisionContext,
                    segment
            )) {
                return false;
            }

            ray.advance();

            if (ray.finished()) {
                return true;
            }
        }

        return false;
    }

    private static boolean isRayZeroLength(
            Vec3 direction
    ) {
        return Math.abs(direction.x) < RAY_EPSILON
                && Math.abs(direction.y) < RAY_EPSILON
                && Math.abs(direction.z) < RAY_EPSILON;
    }

    private boolean isVoxelBlockingRay(
            Level level,
            BlockPos currentPos,
            BlockState state,
            CollisionContext collisionContext,
            RaySegment segment
    ) {
        if (isTransparentForVisibility(
                state
        )) {
            return false;
        }

        if (segment.isTooShort()) {
            return false;
        }

        VoxelShape visualShape =
                state.getVisualShape(
                        level,
                        currentPos,
                        collisionContext
                );

        if (visualShape.isEmpty()) {
            return false;
        }

        BlockHitResult shapeHit =
                visualShape.clip(
                        segment.start(),
                        segment.end(),
                        currentPos
                );

        return shapeHit != null;
    }

    private static RaySegment createRaySegment(
            Vec3 start,
            Vec3 direction,
            double currentT,
            double nextT
    ) {
        double segmentStartT =
                Mth.clamp(
                        currentT,
                        0.0D,
                        1.0D
                );

        double segmentEndT =
                Mth.clamp(
                        nextT,
                        0.0D,
                        1.0D
                );

        Vec3 segmentStart =
                interpolate(
                        start,
                        direction,
                        segmentStartT + RAY_EPSILON
                );

        Vec3 segmentEnd =
                interpolate(
                        start,
                        direction,
                        segmentEndT - RAY_EPSILON
                );

        return new RaySegment(
                segmentStart,
                segmentEnd
        );
    }

    private static Vec3 interpolate(
            Vec3 start,
            Vec3 direction,
            double t
    ) {
        double clampedT =
                Mth.clamp(
                        t,
                        0.0D,
                        1.0D
                );

        return new Vec3(
                start.x + direction.x * clampedT,
                start.y + direction.y * clampedT,
                start.z + direction.z * clampedT
        );
    }

    private boolean isTransparentForVisibility(
            BlockState state
    ) {
        if (state.isAir()) {
            return true;
        }

        if (isGlassBlock(
                state
        )) {
            return true;
        }

        if (isPassThroughArchitecturalBlock(
                state
        )) {
            return true;
        }

        return !state.canOcclude();
    }

    /**
     * Blocks that should not hide a container for the purposes
     * of visual visibility testing.
     */
    private boolean isPassThroughArchitecturalBlock(
            BlockState state
    ) {
        if (state.getBlock() instanceof DoorBlock
                || state.getBlock() instanceof TrapDoorBlock
                || state.getBlock() instanceof FenceGateBlock) {
            return state.getValue(BlockStateProperties.OPEN);
        }
        return state.is(Blocks.BELL);
    }

    private boolean isGlassBlock(
            BlockState state
    ) {
        return state.is(Blocks.GLASS)
                || state.is(Blocks.GLASS_PANE)

                || state.is(Blocks.WHITE_STAINED_GLASS)
                || state.is(Blocks.ORANGE_STAINED_GLASS)
                || state.is(Blocks.MAGENTA_STAINED_GLASS)
                || state.is(Blocks.LIGHT_BLUE_STAINED_GLASS)
                || state.is(Blocks.YELLOW_STAINED_GLASS)
                || state.is(Blocks.LIME_STAINED_GLASS)
                || state.is(Blocks.PINK_STAINED_GLASS)
                || state.is(Blocks.GRAY_STAINED_GLASS)
                || state.is(Blocks.LIGHT_GRAY_STAINED_GLASS)
                || state.is(Blocks.CYAN_STAINED_GLASS)
                || state.is(Blocks.PURPLE_STAINED_GLASS)
                || state.is(Blocks.BLUE_STAINED_GLASS)
                || state.is(Blocks.BROWN_STAINED_GLASS)
                || state.is(Blocks.GREEN_STAINED_GLASS)
                || state.is(Blocks.RED_STAINED_GLASS)
                || state.is(Blocks.BLACK_STAINED_GLASS)

                || state.is(Blocks.WHITE_STAINED_GLASS_PANE)
                || state.is(Blocks.ORANGE_STAINED_GLASS_PANE)
                || state.is(Blocks.MAGENTA_STAINED_GLASS_PANE)
                || state.is(Blocks.LIGHT_BLUE_STAINED_GLASS_PANE)
                || state.is(Blocks.YELLOW_STAINED_GLASS_PANE)
                || state.is(Blocks.LIME_STAINED_GLASS_PANE)
                || state.is(Blocks.PINK_STAINED_GLASS_PANE)
                || state.is(Blocks.GRAY_STAINED_GLASS_PANE)
                || state.is(Blocks.LIGHT_GRAY_STAINED_GLASS_PANE)
                || state.is(Blocks.CYAN_STAINED_GLASS_PANE)
                || state.is(Blocks.PURPLE_STAINED_GLASS_PANE)
                || state.is(Blocks.BLUE_STAINED_GLASS_PANE)
                || state.is(Blocks.BROWN_STAINED_GLASS_PANE)
                || state.is(Blocks.GREEN_STAINED_GLASS_PANE)
                || state.is(Blocks.RED_STAINED_GLASS_PANE)
                || state.is(Blocks.BLACK_STAINED_GLASS_PANE);
    }

    @SubscribeEvent
    public void onChunkSent(
            ChunkWatchEvent.Watch event
    ) {
        ServerPlayer player =
                event.getPlayer();

        LevelChunk chunk =
                event.getChunk();

        /*
         * Full Sable/Aeronautics bypass.
         *
         * Sable chunks are not inserted into the ordinary
         * AntiESP container tracking structure.
         */
        if (SableOreIntegration.isSableSubLevelChunk(
                chunk
        )) {
            return;
        }

        UUID playerId =
                player.getUUID();

        Level level =
                chunk.getLevel();

        levelByPlayer.put(
                playerId,
                player.serverLevel()
        );

        Map<TrackingChunkKey, Set<BlockPos>> playerChunks =
                containersByPlayer.computeIfAbsent(
                        playerId,
                        ignored -> new HashMap<>()
                );

        Set<BlockPos> containers =
                new HashSet<>();

        for (Map.Entry<BlockPos, BlockEntity> entry :
                chunk.getBlockEntities().entrySet()) {

            BlockPos pos =
                    entry.getKey();

            BlockEntity blockEntity =
                    entry.getValue();

            BlockState state =
                    chunk.getBlockState(
                            pos
                    );

            if (ProtectedContainerRegistry.isProtectedContainer(
                    state,
                    blockEntity
            )) {
                containers.add(
                        pos
                );
            }
        }

        playerChunks.put(
                new TrackingChunkKey(
                        level,
                        chunk.getPos()
                ),
                containers
        );

        Set<ContainerKey> visible =
                visibleContainersByPlayer.computeIfAbsent(
                        playerId,
                        ignored -> new HashSet<>()
                );

        for (BlockPos pos :
                containers) {

            updateInitialVisibility(
                    player,
                    visible,
                    level,
                    pos
            );
        }

        /*
         * The chunk was just registered and its containers were
         * initialized above. Marking the player dirty ensures any
         * subsequent state change is picked up by the normal
         * PlayerTick/Post pipeline without introducing another
         * immediate full visibility pass here.
         */
        markPlayerDirty(
                playerId
        );
    }

    private void updateInitialVisibility(
            ServerPlayer player,
            Set<ContainerKey> visible,
            Level level,
            BlockPos pos
    ) {
        /*
         * Defensive Sable bypass.
         */
        if (SableOreIntegration.isInSubLevel(
                level,
                pos
        )) {
            return;
        }

        ContainerKey key =
                new ContainerKey(
                        level,
                        pos.immutable()
                );

        if (isContainerVisible(
                player,
                level,
                pos
        )) {
            visible.add(key);
        } else {
            visible.remove(key);
        }
    }

    private boolean isContainerVisible(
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
         * Full Sable/Aeronautics bypass.
         */
        if (SableOreIntegration.isInSubLevel(
                level,
                pos
        )) {
            return true;
        }

        BlockState state =
                ProtectedBlockSanitizer.getLoadedBlockState(level, pos);
        if (state == null) {
            return false;
        }

        BlockEntity blockEntity =
                ProtectedBlockSanitizer.getLoadedBlockEntity(level, pos);

        if (!ProtectedContainerRegistry.isProtectedContainer(
                state,
                blockEntity
        )) {
            return false;
        }

        /*
         * Физическая близость имеет приоритет над направлением взгляда
         * и LOS.
         */
        if (isWithinPhysicalProximity(
                player,
                new AABB(pos)
        )) {
            return true;
        }

        double centerX =
                pos.getX() + 0.5D;

        double centerY =
                pos.getY() + 0.5D;

        double centerZ =
                pos.getZ() + 0.5D;

        if (player.position().distanceToSqr(
                centerX,
                centerY,
                centerZ
        ) > MAX_DISTANCE * MAX_DISTANCE) {
            return false;
        }

        Vec3 eyePosition =
                player.getEyePosition(
                        1.0F
                );

        Vec3 viewVector =
                player.getViewVector(
                        1.0F
                );

        double cosLimit =
                Math.cos(
                        Math.toRadians(
                                MAX_VIEW_ANGLE_DEGREES / 2.0D
                        )
                );

        double centerXMin =
                pos.getX() + 0.08D;

        double centerXMax =
                pos.getX() + 0.92D;

        double centerYMin =
                pos.getY() + 0.08D;

        double centerYMax =
                pos.getY() + 0.92D;

        double centerZMin =
                pos.getZ() + 0.08D;

        double centerZMax =
                pos.getZ() + 0.92D;

        double[][] samplePoints = {
                {
                        centerX,
                        centerY,
                        centerZ
                },
                {
                        centerXMin,
                        centerYMin,
                        centerZMin
                },
                {
                        centerXMin,
                        centerYMin,
                        centerZMax
                },
                {
                        centerXMax,
                        centerYMin,
                        centerZMin
                },
                {
                        centerXMax,
                        centerYMin,
                        centerZMax
                },
                {
                        centerXMin,
                        centerYMax,
                        centerZMin
                },
                {
                        centerXMin,
                        centerYMax,
                        centerZMax
                },
                {
                        centerXMax,
                        centerYMax,
                        centerZMin
                },
                {
                        centerXMax,
                        centerYMax,
                        centerZMax
                }
        };

        for (double[] sample :
                samplePoints) {

            Vec3 target =
                    new Vec3(
                            sample[0],
                            sample[1],
                            sample[2]
                    );

            if (isSampleVisible(
                    player,
                    level,
                    eyePosition,
                    viewVector,
                    cosLimit,
                    target,
                    pos
            )) {
                return true;
            }
        }

        return false;
    }

    @SubscribeEvent
    public void onChunkUnWatch(
            ChunkWatchEvent.UnWatch event
    ) {
        ServerPlayer player =
                event.getPlayer();

        UUID playerId =
                player.getUUID();

        Map<TrackingChunkKey, Set<BlockPos>> playerChunks =
                containersByPlayer.get(
                        playerId
                );

        if (playerChunks == null) {
            return;
        }

        ChunkPos unwatchedChunk =
                event.getPos();

        ServerLevel unwatchedLevel =
                event.getLevel();

        Set<ContainerKey> visible =
                visibleContainersByPlayer.get(
                        playerId
                );

        Iterator<Map.Entry<TrackingChunkKey, Set<BlockPos>>> iterator =
                playerChunks.entrySet().iterator();

        while (iterator.hasNext()) {
            Map.Entry<TrackingChunkKey, Set<BlockPos>> entry =
                    iterator.next();

            TrackingChunkKey key =
                    entry.getKey();

            /*
             * IMPORTANT:
             *
             * ChunkPos alone is not enough during dimension transitions.
             * The level containing the watched chunk is part of the key.
             */
            if (!key.chunkPos().equals(
                    unwatchedChunk
            )) {
                continue;
            }

            if (key.level() != unwatchedLevel) {
                continue;
            }

            if (visible != null) {
                for (BlockPos pos :
                        entry.getValue()) {

                    visible.remove(
                            new ContainerKey(
                                    key.level(),
                                    pos
                            )
                    );
                }
            }

            iterator.remove();
        }

        if (playerChunks.isEmpty()) {
            containersByPlayer.remove(
                    playerId
            );

            visibleContainersByPlayer.remove(
                    playerId
            );

            levelByPlayer.remove(
                    playerId
            );

            playerUpdateStates.remove(
                    playerId
            );
        }
    }

    @SubscribeEvent
    public void onBlockPlaced(
            BlockEvent.EntityPlaceEvent event
    ) {
        Level level =
                event.getLevel() instanceof Level resolvedLevel
                        ? resolvedLevel
                        : null;

        if (level == null) {
            return;
        }

        BlockPos pos =
                event.getPos().immutable();

        /*
         * Never add Sable/Aeronautics containers to AntiESP tracking.
         */
        if (SableOreIntegration.isInSubLevel(
                level,
                pos
        )) {
            return;
        }

        BlockState state =
                event.getPlacedBlock();

        BlockEntity blockEntity =
                level.getBlockEntity(pos);

        if (!ProtectedContainerRegistry.isProtectedContainer(
                state,
                blockEntity
        )) {
            return;
        }

        ChunkPos chunkPos =
                new ChunkPos(pos);

        TrackingChunkKey trackingKey =
                new TrackingChunkKey(
                        level,
                        chunkPos
                );

        for (Map.Entry<UUID, Map<TrackingChunkKey, Set<BlockPos>>> entry :
                containersByPlayer.entrySet()) {

            Set<BlockPos> containers =
                    entry.getValue().get(
                            trackingKey
                    );

            if (containers != null) {
                containers.add(pos);

                /*
                 * The world changed for a player who actually watches
                 * this chunk, so schedule an authoritative recheck.
                 */
                markPlayerDirty(
                        entry.getKey()
                );
            }
        }
    }

    @SubscribeEvent
    public void onBlockBreak(
            BlockEvent.BreakEvent event
    ) {
        Level level =
                event.getLevel() instanceof Level resolvedLevel
                        ? resolvedLevel
                        : null;

        if (level == null) {
            return;
        }

        BlockPos pos =
                event.getPos().immutable();

        /*
         * Sable/Aeronautics is completely outside AntiESP tracking.
         */
        if (SableOreIntegration.isInSubLevel(
                level,
                pos
        )) {
            return;
        }

        ChunkPos chunkPos =
                new ChunkPos(pos);

        TrackingChunkKey trackingKey =
                new TrackingChunkKey(
                        level,
                        chunkPos
                );

        for (Map.Entry<UUID, Map<TrackingChunkKey, Set<BlockPos>>> entry :
                containersByPlayer.entrySet()) {

            Set<BlockPos> containers =
                    entry.getValue().get(
                            trackingKey
                    );

            if (containers != null) {
                containers.remove(pos);

                /*
                 * Vanilla will normally send the resulting block update,
                 * but the AntiESP tracking state is also invalidated here.
                 */
                markPlayerDirty(
                        entry.getKey()
                );
            }
        }

        for (Set<ContainerKey> visible :
                visibleContainersByPlayer.values()) {

            visible.removeIf(
                    key -> key.level() == level
                            && key.pos().equals(pos)
            );
        }
    }

    @SubscribeEvent
    public void onPlayerLogout(
            PlayerEvent.PlayerLoggedOutEvent event
    ) {
        UUID playerId =
                event.getEntity()
                        .getUUID();

        containersByPlayer.remove(
                playerId
        );

        visibleContainersByPlayer.remove(
                playerId
        );

        levelByPlayer.remove(
                playerId
        );

        playerUpdateStates.remove(
                playerId
        );
    }

    /**
     * Bounded consistency fallback.
     *
     * This no longer performs:
     *
     *     all players -> all containers every 2 ticks
     *
     * Instead, a small number of players are visited in round-robin
     * order every server tick, and a full update is only performed
     * when that player has not been processed for FALLBACK_INTERVAL_TICKS.
     */
    @SubscribeEvent
    public void onServerTick(
            TickEvent.ServerTickEvent event
    ) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        var players =
                event.getServer()
                        .getPlayerList()
                        .getPlayers();

        if (players.isEmpty()) {
            fallbackPlayerCursor = 0;
            return;
        }

        if (fallbackPlayerCursor >= players.size()) {
            fallbackPlayerCursor = 0;
        }

        int checks =
                Math.min(
                        FALLBACK_PLAYERS_PER_TICK,
                        players.size()
                );

        for (int i = 0;
                i < checks;
                i++) {

            if (fallbackPlayerCursor >= players.size()) {
                fallbackPlayerCursor = 0;
            }

            ServerPlayer player =
                    players.get(
                            fallbackPlayerCursor
                    );

            fallbackPlayerCursor++;

            UUID playerId =
                    player.getUUID();

            PlayerUpdateState state =
                    playerUpdateStates.get(
                            playerId
                    );

            if (state == null
                    || !state.isFallbackReady()) {
                continue;
            }

            updatePlayer(
                    player
            );

            state.resetAfterProcessing();
        }
    }

    private void updatePlayer(
            ServerPlayer player
    ) {
        UUID playerId =
                player.getUUID();

        ServerLevel trackedLevel =
                levelByPlayer.get(
                        playerId
                );

        if (hasPlayerChangedDimension(
                player,
                trackedLevel
        )) {

            clearPlayerTracking(
                    playerId
            );

            return;
        }

        Map<TrackingChunkKey, Set<BlockPos>> playerChunks =
                containersByPlayer.get(
                        playerId
                );

        /*
         * Do not create empty tracking maps for players who currently
         * have no watched chunks. This is important for event-driven
         * scheduling because idle players can stay completely absent
         * from the container tracking path.
         */
        if (playerChunks == null
                || playerChunks.isEmpty()) {
            return;
        }

        Set<ContainerKey> visible =
                visibleContainersByPlayer.computeIfAbsent(
                        playerId,
                        ignored -> new HashSet<>()
                );

        for (Map.Entry<TrackingChunkKey, Set<BlockPos>> chunkEntry :
                playerChunks.entrySet()) {

            TrackingChunkKey trackingKey =
                    chunkEntry.getKey();

            Level level =
                    trackingKey.level();

            Iterator<BlockPos> containerIterator =
                    chunkEntry.getValue().iterator();

            while (containerIterator.hasNext()) {
                BlockPos pos =
                        containerIterator.next();

                /*
                 * Defensive cleanup for any stale Sable entry
                 * that might have been inserted before this bypass.
                 */
                if (SableOreIntegration.isInSubLevel(
                        level,
                        pos
                )) {
                    visible.remove(
                            new ContainerKey(
                                    level,
                                    pos
                            )
                    );

                    containerIterator.remove();
                    continue;
                }

                BlockState state =
                        ProtectedBlockSanitizer.getLoadedBlockState(level, pos);
                if (state == null) {
                    visible.remove(new ContainerKey(level, pos));
                    containerIterator.remove();
                    continue;
                }

                BlockEntity blockEntity =
                        ProtectedBlockSanitizer.getLoadedBlockEntity(level, pos);

                if (!ProtectedContainerRegistry.isProtectedContainer(
                        state,
                        blockEntity
                )) {
                    visible.remove(
                            new ContainerKey(
                                    level,
                                    pos
                            )
                    );

                    containerIterator.remove();
                    continue;
                }

                updateTrackedContainer(
                        player,
                        level,
                        visible,
                        pos
                );
            }
        }
    }

    private boolean hasPlayerChangedDimension(
            ServerPlayer player,
            ServerLevel trackedLevel
    ) {
        return trackedLevel != null
                && trackedLevel != player.serverLevel();
    }

    private void clearPlayerTracking(
            UUID playerId
    ) {
        containersByPlayer.remove(
                playerId
        );

        visibleContainersByPlayer.remove(
                playerId
        );

        levelByPlayer.remove(
                playerId
        );

        playerUpdateStates.remove(
                playerId
        );
    }

    private void updateTrackedContainer(
            ServerPlayer player,
            Level level,
            Set<ContainerKey> visible,
            BlockPos pos
    ) {
        /*
         * Defensive Sable bypass.
         */
        if (SableOreIntegration.isInSubLevel(
                level,
                pos
        )) {
            visible.remove(
                    new ContainerKey(
                            level,
                            pos
                    )
            );

            return;
        }

        boolean shouldBeVisible =
                isContainerVisible(
                        player,
                        level,
                        pos
                );

        ContainerKey key =
                new ContainerKey(
                        level,
                        pos
                );

        boolean currentlyVisible =
                visible.contains(key);

        synchronizeVisibility(
                player,
                level,
                pos,
                visible,
                shouldBeVisible,
                currentlyVisible
        );
    }

    private void synchronizeVisibility(
            ServerPlayer player,
            Level level,
            BlockPos pos,
            Set<ContainerKey> visible,
            boolean shouldBeVisible,
            boolean currentlyVisible
    ) {
        if (shouldBeVisible
                && !currentlyVisible) {

            revealContainer(
                    player,
                    level,
                    pos
            );

            visible.add(
                    new ContainerKey(
                            level,
                            pos
                    )
            );

            return;
        }

        if (!shouldBeVisible
                && currentlyVisible) {

            hideContainer(
                    player,
                    level,
                    pos
            );

            visible.remove(
                    new ContainerKey(
                            level,
                            pos
                    )
            );
        }
    }

    private void revealContainer(
            ServerPlayer player,
            Level level,
            BlockPos pos
    ) {
        /*
         * Never send AntiESP reveal packets for Sable/Aeronautics.
         */
        if (SableOreIntegration.isInSubLevel(
                level,
                pos
        )) {
            return;
        }

        BlockState state =
                ProtectedBlockSanitizer.getLoadedBlockState(level, pos);
        if (state == null) {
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

        player.connection.send(
                new ClientboundBlockUpdatePacket(
                        pos,
                        state
                )
        );

        /*
         * Очень важно для восстановленного контейнера:
         *
         * BlockState недостаточно.
         *
         * BlockEntity должен также попасть клиенту,
         * чтобы клиентское состояние сундука было полностью
         * синхронизировано до взаимодействия.
         */
        if (blockEntity != null) {
            player.connection.send(
                    ClientboundBlockEntityDataPacket.create(
                            blockEntity
                    )
            );
        }
    }

    private void hideContainer(
            ServerPlayer player,
            Level level,
            BlockPos pos
    ) {
        /*
         * Never replace a Sable/Aeronautics container with AIR.
         */
        if (SableOreIntegration.isInSubLevel(
                level,
                pos
        )) {
            return;
        }

        player.connection.send(
                new ClientboundBlockUpdatePacket(
                        pos,
                        Blocks.AIR.defaultBlockState()
                )
        );
    }
}