package com.example.examplemod;

import com.simibubi.create.content.contraptions.Contraption;
import com.simibubi.create.content.contraptions.StructureTransform;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo;

public final class CreateContraptionIntegration {

    private CreateContraptionIntegration() {
    }

    /**
     * Вызывается после полного завершения
     * Create Contraption.addBlocksToWorld().
     *
     * Обрабатывается только обычный ServerLevel.
     * Aeronautics/Sable здесь пока не участвуют.
     */
    public static void onDisassembled(
            Contraption contraption,
            Level level,
            StructureTransform transform
    ) {
        if (contraption == null
                || level == null
                || transform == null) {
            return;
        }

        if (!(level instanceof ServerLevel serverLevel)) {
            return;
        }

        OreVisibilityManager manager =
                ContainerGuard.getOreVisibilityManager();

        if (manager == null) {
            return;
        }

        for (StructureBlockInfo block :
                contraption.getBlocks().values()) {

            processRestoredBlock(
                    manager,
                    serverLevel,
                    transform,
                    block
            );
        }
    }

    private static void processRestoredBlock(
            OreVisibilityManager manager,
            ServerLevel level,
            StructureTransform transform,
            StructureBlockInfo block
    ) {
        if (block == null) {
            return;
        }

        BlockState originalState =
                block.state();

        if (!ProtectedBlockSanitizer.isOre(
                originalState
        )) {
            return;
        }

        BlockPos targetPos =
                transform.apply(
                        block.pos()
                );

        if (targetPos == null) {
            return;
        }

        /*
         * Create уже завершил восстановление блока.
         * Проверяем фактическое server-side состояние.
         */
        BlockState restoredState =
                level.getBlockState(
                        targetPos
                );

        if (!ProtectedBlockSanitizer.isOre(
                restoredState
        )) {
            return;
        }

        manager.onCreateOreRestored(
                level,
                targetPos,
                restoredState
        );
    }
}