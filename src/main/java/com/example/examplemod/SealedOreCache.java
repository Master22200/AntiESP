package com.example.examplemod;

import java.util.HashMap;
import java.util.Map;
import java.util.WeakHashMap;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Кэш локально полностью запечатанной руды.
 *
 * sealed-состояние не вычисляется каждый тик. Кэш зависит только от
 * ServerLevel + BlockPos и инвалидируется при изменении блока вокруг руды.
 *
 * Важный принцип AntiESP:
 * sealed никогда сам по себе не делает reveal/hide и не отменяет
 * physical-proximity. Он только позволяет scheduler пропустить дорогие
 * priority/LOS проверки для руды, которая локально полностью закрыта.
 */
public final class SealedOreCache {

    private static final Map<ServerLevel, Map<BlockPos, Boolean>> CACHE_BY_LEVEL =
            new WeakHashMap<>();

    private SealedOreCache() {
        throw new UnsupportedOperationException(
                "Utility class"
        );
    }

    /**
     * Совместимый API для вызывающих мест, где уже есть ServerPlayer.
     */
    public static boolean isSealed(
            ServerPlayer player,
            BlockPos orePos
    ) {
        if (player == null) {
            return false;
        }

        return isSealed(
                player.serverLevel(),
                orePos
        );
    }

    /**
     * Основной быстрый API.
     *
     * На cache hit нет getBlockState() и нет tag lookup: возвращается уже
     * вычисленный результат для данной позиции.
     */
    public static boolean isSealed(
            ServerLevel level,
            BlockPos orePos
    ) {
        if (level == null || orePos == null) {
            return false;
        }

        BlockPos immutablePos =
                orePos.immutable();

        Map<BlockPos, Boolean> levelCache =
                getLevelCache(level);

        Boolean cached =
                levelCache.get(immutablePos);

        if (cached != null) {
            return cached;
        }

        BlockState oreState =
                ProtectedBlockSanitizer.getLoadedBlockState(level, immutablePos);

        // Sealed-cache probes run from per-tick candidate processing. Never
        // request a synchronous chunk load when a tracked chunk is unloading.
        if (oreState == null || !ProtectedBlockSanitizer.isOre(oreState)) {
            return false;
        }

        boolean sealed =
                calculateSealed(
                        level,
                        immutablePos
                );

        levelCache.put(
                immutablePos,
                sealed
        );

        return sealed;
    }

    /**
     * Явно пересчитать и закэшировать состояние.
     */
    public static boolean refresh(
            ServerLevel level,
            BlockPos orePos
    ) {
        if (level == null || orePos == null) {
            return false;
        }

        BlockPos immutablePos =
                orePos.immutable();

        Map<BlockPos, Boolean> levelCache =
                getLevelCache(level);

        BlockState state =
                ProtectedBlockSanitizer.getLoadedBlockState(level, immutablePos);

        if (state == null || !ProtectedBlockSanitizer.isOre(state)) {
            levelCache.remove(
                    immutablePos
            );

            return false;
        }

        boolean sealed =
                calculateSealed(
                        level,
                        immutablePos
                );

        levelCache.put(
                immutablePos,
                sealed
        );

        return sealed;
    }

    /**
     * Инвалидирует только изменённый блок и шесть его face-соседей.
     */
    public static void invalidateAround(
            ServerLevel level,
            BlockPos changedPos
    ) {
        if (level == null || changedPos == null) {
            return;
        }

        Map<BlockPos, Boolean> levelCache =
                CACHE_BY_LEVEL.get(
                        level
                );

        if (levelCache == null
                || levelCache.isEmpty()) {
            return;
        }

        BlockPos immutablePos =
                changedPos.immutable();

        levelCache.remove(
                immutablePos
        );

        for (Direction direction :
                Direction.values()) {

            levelCache.remove(
                    immutablePos.relative(
                            direction
                    )
            );
        }
    }

    /**
     * Удаляет одну запись.
     */
    public static void remove(
            ServerLevel level,
            BlockPos pos
    ) {
        if (level == null || pos == null) {
            return;
        }

        Map<BlockPos, Boolean> levelCache =
                CACHE_BY_LEVEL.get(
                        level
                );

        if (levelCache != null) {
            levelCache.remove(
                    pos.immutable()
            );
        }
    }


    /**
     * Полностью очистить cache конкретного мира.
     */
    public static void clearLevel(
            ServerLevel level
    ) {
        if (level != null) {
            CACHE_BY_LEVEL.remove(
                    level
            );
        }
    }

    private static Map<BlockPos, Boolean> getLevelCache(
            ServerLevel level
    ) {
        return CACHE_BY_LEVEL.computeIfAbsent(
                level,
                ignored -> new HashMap<>()
        );
    }

    private static boolean calculateSealed(
            ServerLevel level,
            BlockPos orePos
    ) {
        for (Direction direction :
                Direction.values()) {

            BlockPos neighborPos =
                    orePos.relative(
                            direction
                    );

            BlockState neighborState =
                    ProtectedBlockSanitizer.getLoadedBlockState(level, neighborPos);

            // An unloaded neighbor cannot prove that an ore is sealed.
            // Treat it as unsealed and avoid forcing the adjacent chunk in.
            if (neighborState == null || !isFullVisualOccluder(
                    level,
                    neighborPos,
                    neighborState
            )) {
                return false;
            }
        }

        return true;
    }

    /**
     * Консервативный тест: сосед должен реально закрывать весь voxel,
     * а не просто иметь canOcclude()==true.
     */
    private static boolean isFullVisualOccluder(
            ServerLevel level,
            BlockPos pos,
            BlockState state
    ) {
        if (state == null
                || state.isAir()
                || !state.canOcclude()) {
            return false;
        }

        VoxelShape visualShape =
                state.getVisualShape(
                        level,
                        pos,
                        CollisionContext.empty()
                );

        if (visualShape.isEmpty()) {
            return false;
        }

        return !Shapes.joinIsNotEmpty(
                Shapes.block(),
                visualShape,
                BooleanOp.ONLY_FIRST
        );
    }
}