package com.example.examplemod.mixin;

import com.example.examplemod.BarrelVisibilityManager;
import com.example.examplemod.ContainerGuard;
import com.example.examplemod.OreVisibilityManager;
import com.example.examplemod.ProtectedBlockSanitizer;
import com.example.examplemod.ProtectedContainerRegistry;
import com.example.examplemod.SableOreIntegration;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(
        targets = "dev.ryanhcode.sable.api.SubLevelAssemblyHelper",
        remap = false
)
public abstract class SableSubLevelAssemblyHelperMixin {

    private SableSubLevelAssemblyHelperMixin() {
    }

    @SuppressWarnings("java:S107")
    @Inject(
            method = "markAndNotifyBlock",
            at = @At(value = "HEAD", remap = false),
            remap = false
    )
    private static void markRestoredBlock(
            Level level,
            BlockPos pos,
            LevelChunk levelChunk,
            BlockState oldState,
            BlockState newState,
            int flags,
            int recursionLeft,
            CallbackInfo callbackInfo
    ) {
        if (!(level instanceof ServerLevel serverLevel)) {
            return;
        }

        /*
         * Настоящий Sable sub-level полностью принадлежит Sable.
         *
         * AntiESP здесь ничего не отслеживает и ничего не
         * восстанавливает самостоятельно.
         */
        if (SableOreIntegration.isInSubLevel(
                serverLevel,
                pos
        )) {
            return;
        }

        /*
         * Sable disassembly restored an ore into the parent world.
         */
        if (ProtectedBlockSanitizer.isOre(
                newState
        )) {
            OreVisibilityManager oreManager =
                    ContainerGuard.getOreVisibilityManager();

            if (oreManager != null) {
                oreManager.markSableRestoredOre(
                        serverLevel,
                        pos,
                        newState
                );
            }
        }

        /*
         * Sable disassembly restored a protected container
         * into the parent world.
         *
         * We do not send the packet here because this injection
         * runs at HEAD and the BlockEntity may not yet exist.
         * The manager re-registers the container and performs
         * the authoritative BlockState + BlockEntity sync
         * from the next server tick.
         */
        if (ProtectedContainerRegistry.isProtectedContainer(
                newState,
                null
        )) {
            BarrelVisibilityManager barrelManager =
                    ContainerGuard.getBarrelVisibilityManager();

            if (barrelManager != null) {
                barrelManager.markSableRestoredContainer(
                        serverLevel,
                        pos,
                        newState
                );
            }
        }
    }
}