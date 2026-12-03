package com.example.examplemod;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

import com.example.examplemod.mixin.ClientboundLevelChunkPacketDataAccessor;
import com.example.examplemod.mixin.ClientboundLevelChunkPacketDataBlockEntityInfoAccessor;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;

import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.game.ClientboundLevelChunkPacketData;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;

import net.minecraftforge.common.Tags;

public final class PersonalizedChunkSerializer {

    private PersonalizedChunkSerializer() {
    }

    /*
     * Chunk serialization repeatedly checks the Forge ore tag while copying
     * section palettes. Tags can change after a datapack reload, so this map
     * is cleared by TagsUpdatedEvent. ConcurrentHashMap is used because the
     * integrated-server tag update may arrive on the client thread.
     */
    private static final Map<Block, Boolean> ORE_CLASSIFICATION_CACHE =
            new ConcurrentHashMap<>();

    public static void clearOreClassificationCache() {
        ORE_CLASSIFICATION_CACHE.clear();
    }

    private record BlockEntityEntry(
            BlockPos pos,
            BlockEntity blockEntity,
            BlockState state
    ) {
    }

    private record SectionMaskContext(
            ServerPlayer player,
            LevelChunk chunk,
            LevelChunkSection section,
            int sectionY,
            int minX,
            int minZ,
            List<BlockEntityEntry> blockEntities,
            Map<BlockPos, Boolean> containerVisibilityByPos
    ) {
    }

    public static void personalize(
            ServerPlayer player,
            LevelChunk chunk,
            ClientboundLevelChunkWithLightPacket packet
    ) {
        /*
         * Sable/Aeronautics владеет sub-level chunk-space.
         *
         * AntiESP не должен клонировать, маскировать или
         * пересобирать эти chunk sections.
         */
        if (SableOreIntegration.isSableSubLevelChunk(chunk)) {
            return;
        }

        ClientboundLevelChunkPacketData chunkData =
                packet.getChunkData();

        ClientboundLevelChunkPacketDataAccessor accessor =
                (ClientboundLevelChunkPacketDataAccessor) chunkData;

        Map<Integer, List<BlockEntityEntry>> blockEntitiesBySection =
                indexBlockEntitiesBySection(
                        chunk
                );

        Map<BlockPos, Boolean> containerVisibilityByPos =
                new HashMap<>();

        OreVisibilityManager oreManager =
                ContainerGuard.getOreVisibilityManager();

        if (oreManager != null) {
            oreManager.beginRevealedSnapshotBatch(
                    player
            );
        }

        try {
            List<LevelChunkSection> sections =
                    personalizeSections(
                            player,
                            chunk,
                            blockEntitiesBySection,
                            containerVisibilityByPos
                    );

            accessor.setBuffer(
                    serializeSections(
                            sections
                    )
            );

            filterHiddenContainerBlockEntities(
                    player,
                    chunk,
                    accessor.getBlockEntitiesData(),
                    containerVisibilityByPos
            );
        } finally {
            if (oreManager != null) {
                oreManager.endRevealedSnapshotBatch(
                        player
                );
            }
        }
    }

    private static Map<Integer, List<BlockEntityEntry>>
    indexBlockEntitiesBySection(
            LevelChunk chunk
    ) {
        Map<Integer, List<BlockEntityEntry>> result =
                new HashMap<>();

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

            int sectionY =
                    pos.getY() >> 4;

            result.computeIfAbsent(
                    sectionY,
                    ignored -> new ArrayList<>()
            ).add(
                    new BlockEntityEntry(
                            pos,
                            blockEntity,
                            state
                    )
            );
        }

        return result;
    }

    private static List<LevelChunkSection> personalizeSections(
            ServerPlayer player,
            LevelChunk chunk,
            Map<Integer, List<BlockEntityEntry>> blockEntitiesBySection,
            Map<BlockPos, Boolean> containerVisibilityByPos
    ) {
        LevelChunkSection[] sections =
                chunk.getSections();

        List<LevelChunkSection> result =
                new ArrayList<>(
                        sections.length
                );

        for (int sectionIndex = 0;
                sectionIndex < sections.length;
                sectionIndex++) {

            int sectionY =
                    chunk.getSectionYFromSectionIndex(
                            sectionIndex
                    );

            List<BlockEntityEntry> blockEntities =
                    blockEntitiesBySection.get(
                            sectionY
                    );

            result.add(
                    personalizeSection(
                            player,
                            chunk,
                            sections[sectionIndex],
                            sectionY,
                            blockEntities,
                            containerVisibilityByPos
                    )
            );
        }

        return result;
    }

    private static LevelChunkSection personalizeSection(
            ServerPlayer player,
            LevelChunk chunk,
            LevelChunkSection originalSection,
            int sectionY,
            List<BlockEntityEntry> blockEntities,
            Map<BlockPos, Boolean> containerVisibilityByPos
    ) {
        boolean hasOreStates = originalSection.maybeHas(ORE_BLOCK_PREDICATE);
        if (!hasOreStates && !sectionNeedsPersonalization(
                originalSection,
                blockEntities
        )) {
            return originalSection;
        }

        PalettedContainer<BlockState> originalStates =
                originalSection.getStates();

        /*
         * Build a complete, independently resizable copy of the original
         * palette/storage before changing any block state. recreate() alone
         * does not copy positional storage; the packet-format round trip in
         * copyPalettedContainerForMutation() copies palette entries and all
         * 4096 packed positions while binding resize callbacks to the copy.
         */
        PalettedContainer<BlockState> copiedStates =
                copyPalettedContainerForMutation(originalStates);

        LevelChunkSection copy =
                new LevelChunkSection(
                        copiedStates,
                        originalSection.getBiomes()
                );

        SectionMaskContext context =
                new SectionMaskContext(
                        player,
                        chunk,
                        copy,
                        sectionY,
                        chunk.getPos().getMinBlockX(),
                        chunk.getPos().getMinBlockZ(),
                        blockEntities,
                        containerVisibilityByPos
                );

        OreVisibilityManager oreManager =
                ContainerGuard.getOreVisibilityManager();

        /*
         * A section may need a personalized copy only because it contains a
         * protected container. In that case skip the 4096-position ore scan
         * when the original palette contains no ore state.
         */
        if (hasOreStates) {
            copyAndMaskOreBlockStates(
                    context,
                    originalStates,
                    oreManager
            );
        }

        maskContainerBlockEntities(
                context
        );

        /*
         * После персонализации counts должны соответствовать
         * финальному состоянию section.
         */
        copy.recalcBlockCounts();

        return copy;
    }

    private static boolean sectionNeedsPersonalization(
            LevelChunkSection section,
            List<BlockEntityEntry> blockEntities
    ) {
        if (section.maybeHas(CONTAINER_BLOCK_PREDICATE)) {
            return true;
        }

        return containsProtectedContainerBlockEntity(blockEntities);
    }

    private static boolean containsProtectedContainerBlockEntity(
            List<BlockEntityEntry> blockEntities
    ) {
        if (blockEntities == null
                || blockEntities.isEmpty()) {
            return false;
        }

        for (BlockEntityEntry entry :
                blockEntities) {

            if (ProtectedContainerRegistry.isProtectedContainer(
                    entry.state(),
                    entry.blockEntity()
            )) {
                return true;
            }
        }

        return false;
    }

    private static final Predicate<BlockState> ORE_BLOCK_PREDICATE =
            PersonalizedChunkSerializer::isOreCached;

    private static final Predicate<BlockState> CONTAINER_BLOCK_PREDICATE =
            ProtectedContainerRegistry::isProtectedContainer;

    private static boolean isOreCached(
            BlockState state
    ) {
        if (state == null) {
            return false;
        }

        Block block =
                state.getBlock();

        Boolean cached =
                ORE_CLASSIFICATION_CACHE.get(
                        block
                );

        if (cached != null) {
            return cached;
        }

        boolean result =
                ProtectedBlockSanitizer.isOre(
                        state
                );

        ORE_CLASSIFICATION_CACHE.put(
                block,
                result
        );

        return result;
    }

    /**
     * Scan the source section once to collect ore positions, register them in
     * one batch, and evaluate their per-player visibility from one snapshot.
     * The destination palette is already a complete independent copy, so
     * only hidden ore positions need to be written back.
     */
    private static void copyAndMaskOreBlockStates(
            SectionMaskContext context,
            PalettedContainer<BlockState> originalStates,
            OreVisibilityManager oreManager
    ) {
        List<BlockPos> orePositions = new ArrayList<>();
        List<BlockState> oreStates = new ArrayList<>();

        for (int localY = 0; localY < 16; localY++) {
            for (int localZ = 0; localZ < 16; localZ++) {
                for (int localX = 0; localX < 16; localX++) {
                    BlockState sourceState = originalStates.get(localX, localY, localZ);
                    if (isOreCached(sourceState)) {
                        orePositions.add(new BlockPos(
                                context.minX() + localX,
                                (context.sectionY() << 4) + localY,
                                context.minZ() + localZ
                        ));
                        oreStates.add(sourceState);
                    }
                }
            }
        }

        if (orePositions.isEmpty()) {
            return;
        }

        boolean[] visibleOres;
        if (oreManager != null) {
            oreManager.trackOres(context.player(), orePositions);
            visibleOres = oreManager.isOreVisibleBatch(
                    context.player(), orePositions, oreStates);
        } else {
            visibleOres = new boolean[orePositions.size()];
        }

        PalettedContainer<BlockState> destinationStates =
                context.section().getStates();
        for (int index = 0; index < orePositions.size(); index++) {
            if (index < visibleOres.length && visibleOres[index]) {
                continue;
            }

            BlockPos worldPos = orePositions.get(index);
            int localX = worldPos.getX() - context.minX();
            int localY = worldPos.getY() - (context.sectionY() << 4);
            int localZ = worldPos.getZ() - context.minZ();
            BlockState sourceState = oreStates.get(index);
            BlockState replacement = getOreReplacementState(context.chunk(), sourceState);

            if (!replacement.equals(sourceState)) {
                destinationStates.set(localX, localY, localZ, replacement);
            }
        }
    }

    /**
     * Make a complete independently-resizable palette copy. In 1.20.1,
     * recreate() alone creates a fresh container without copying the packed
     * positional storage. A write/read round trip preserves all palette and
     * storage data and binds future palette resizes to the new container.
     */
    private static PalettedContainer<BlockState> copyPalettedContainerForMutation(
            PalettedContainer<BlockState> source
    ) {
        PalettedContainer<BlockState> copy = source.recreate();
        FriendlyByteBuf buffer = new FriendlyByteBuf(
                Unpooled.buffer(Math.max(source.getSerializedSize(), 1))
        );

        try {
            source.write(buffer);
            copy.read(buffer);

            if (buffer.isReadable()) {
                throw new IllegalStateException(
                        "AntiESP palette copy left " + buffer.readableBytes()
                                + " unread bytes"
                );
            }

            return copy;
        } finally {
            buffer.release();
        }
    }

    private static void maskContainerBlockEntities(
            SectionMaskContext context
    ) {
        List<BlockEntityEntry> blockEntities =
                context.blockEntities();

        if (blockEntities == null
                || blockEntities.isEmpty()) {
            return;
        }

        for (BlockEntityEntry entry :
                blockEntities) {

            maskContainerIfHidden(
                    context,
                    entry
            );
        }
    }

    private static void maskContainerIfHidden(
            SectionMaskContext context,
            BlockEntityEntry entry
    ) {
        BlockPos worldPos =
                entry.pos();

        BlockEntity blockEntity =
                entry.blockEntity();

        BlockState state =
                entry.state();

        if (!ProtectedContainerRegistry.isProtectedContainer(
                state,
                blockEntity
        )) {
            return;
        }

        if (isContainerVisibleCached(
                context.player(),
                worldPos,
                context.containerVisibilityByPos()
        )) {
            return;
        }

        setLocalBlockState(
                context,
                worldPos,
                Blocks.AIR.defaultBlockState()
        );
    }

    private static BlockState getOreReplacementState(
            LevelChunk chunk,
            BlockState oreState
    ) {
        if (oreState.is(
                Tags.Blocks.ORES_IN_GROUND_DEEPSLATE
        )) {
            return Blocks.DEEPSLATE.defaultBlockState();
        }

        if (oreState.is(
                Tags.Blocks.ORES_IN_GROUND_NETHERRACK
        )) {
            return Blocks.NETHERRACK.defaultBlockState();
        }

        if (oreState.is(
                Tags.Blocks.ORES_IN_GROUND_STONE
        )) {
            return Blocks.STONE.defaultBlockState();
        }

        return getDimensionFallbackReplacement(
                chunk
        );
    }

    private static BlockState getDimensionFallbackReplacement(
            LevelChunk chunk
    ) {
        Level level =
                chunk.getLevel();

        if (level.dimension()
                == Level.NETHER) {
            return Blocks.NETHERRACK.defaultBlockState();
        }

        return Blocks.STONE.defaultBlockState();
    }

    private static void setLocalBlockState(
            SectionMaskContext context,
            BlockPos worldPos,
            BlockState replacement
    ) {
        int localX =
                worldPos.getX()
                        - context.minX();

        int localY =
                worldPos.getY()
                        - (context.sectionY() << 4);

        int localZ =
                worldPos.getZ()
                        - context.minZ();

        if (!isValidSectionCoordinate(
                localX,
                localY,
                localZ
        )) {
            return;
        }

        context.section()
                .getStates()
                .set(
                        localX,
                        localY,
                        localZ,
                        replacement
                );
    }

    private static boolean isValidSectionCoordinate(
            int localX,
            int localY,
            int localZ
    ) {
        return localX >= 0
                && localX < 16
                && localY >= 0
                && localY < 16
                && localZ >= 0
                && localZ < 16;
    }

    private static boolean isContainerVisibleCached(
            ServerPlayer player,
            BlockPos pos,
            Map<BlockPos, Boolean> cache
    ) {
        Boolean cached =
                cache.get(
                        pos
                );

        if (cached != null) {
            return cached;
        }

        boolean visible =
                isContainerVisible(
                        player,
                        pos
                );

        cache.put(
                pos,
                visible
        );

        return visible;
    }

    private static boolean isContainerVisible(
            ServerPlayer player,
            BlockPos pos
    ) {
        BarrelVisibilityManager manager =
                ContainerGuard.getBarrelVisibilityManager();

        return manager != null
                && manager.isBarrelVisible(
                player,
                pos
        );
    }

    /**
     * Сериализует персонализированные sections.
     *
     * getSerializedSize() здесь используется ТОЛЬКО как initial
     * capacity estimate.
     *
     * После изменения palette/storage фактический размер может
     * отличаться от оценки.
     *
     * Поэтому maxCapacity не фиксируется на estimatedSize, а
     * фактический размер берётся из writerIndex().
     */
    private static byte[] serializeSections(
            List<LevelChunkSection> sections
    ) {
        int estimatedSize =
                calculateSerializedSize(
                        sections
                );

        /*
         * Не ограничиваем maxCapacity estimatedSize.
         *
         * FriendlyByteBuf / Netty должен иметь возможность расширить
         * буфер, если реальный serialized size окажется больше оценки.
         */
        ByteBuf byteBuf =
                Unpooled.buffer(
                        Math.max(
                                estimatedSize,
                                1
                        )
                );

        FriendlyByteBuf buffer =
                new FriendlyByteBuf(
                        byteBuf
                );

        try {
            writeSections(
                    sections,
                    buffer
            );

            /*
             * КРИТИЧНО:
             * используем реальный объём записанных данных.
             *
             * Никаких expected-size assumptions здесь быть не должно.
             */
            int actualSize =
                    buffer.writerIndex();

            return copyBytes(
                    buffer,
                    actualSize
            );
        } finally {
            buffer.release();
        }
    }

    private static int calculateSerializedSize(
            List<LevelChunkSection> sections
    ) {
        int totalSize =
                0;

        for (LevelChunkSection section :
                sections) {

            totalSize +=
                    section.getSerializedSize();
        }

        return totalSize;
    }

    private static void writeSections(
            List<LevelChunkSection> sections,
            FriendlyByteBuf buffer
    ) {
        for (LevelChunkSection section :
                sections) {

            section.write(
                    buffer
            );
        }
    }

    private static byte[] copyBytes(
            FriendlyByteBuf buffer,
            int size
    ) {
        byte[] result =
                new byte[size];

        buffer.getBytes(
                0,
                result
        );

        return result;
    }

    /**
     * Удаляет BlockEntityInfo скрытых защищённых контейнеров.
     *
     * Скрытый контейнер на клиенте должен быть:
     *
     *     block state = AIR
     *     block entity = отсутствует
     */
    private static void filterHiddenContainerBlockEntities(
            ServerPlayer player,
            LevelChunk chunk,
            List<Object> blockEntitiesData,
            Map<BlockPos, Boolean> containerVisibilityByPos
    ) {
        Iterator<Object> iterator =
                blockEntitiesData.iterator();

        while (iterator.hasNext()) {

            Object info =
                    iterator.next();

            if (shouldRemoveBlockEntity(
                    player,
                    chunk,
                    info,
                    containerVisibilityByPos
            )) {
                iterator.remove();
            }
        }
    }

    private static boolean shouldRemoveBlockEntity(
            ServerPlayer player,
            LevelChunk chunk,
            Object info,
            Map<BlockPos, Boolean> containerVisibilityByPos
    ) {
        if (!(info instanceof
                ClientboundLevelChunkPacketDataBlockEntityInfoAccessor accessor)) {
            return false;
        }

        BlockPos pos =
                getBlockEntityWorldPosition(
                        chunk,
                        accessor
                );

        BlockState state =
                chunk.getBlockState(
                        pos
                );

        BlockEntity blockEntity =
                chunk.getBlockEntity(
                        pos
                );

        if (!ProtectedContainerRegistry.isProtectedContainer(
                state,
                blockEntity
        )) {
            return false;
        }

        return !isContainerVisibleCached(
                player,
                pos,
                containerVisibilityByPos
        );
    }

    private static BlockPos getBlockEntityWorldPosition(
            LevelChunk chunk,
            ClientboundLevelChunkPacketDataBlockEntityInfoAccessor accessor
    ) {
        int packedXZ =
                accessor.containerguard$getPackedXZ();

        int localX =
                (packedXZ >> 4) & 0xF;

        int localZ =
                packedXZ & 0xF;

        int worldX =
                chunk.getPos().getMinBlockX()
                        + localX;

        int worldZ =
                chunk.getPos().getMinBlockZ()
                        + localZ;

        int worldY =
                accessor.containerguard$getY();

        return new BlockPos(
                worldX,
                worldY,
                worldZ
        );
    }
}