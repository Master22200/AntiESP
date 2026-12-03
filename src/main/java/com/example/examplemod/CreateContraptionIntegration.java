package com.example.examplemod;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Optional Create 6.0.8 integration.
 *
 * AntiESP deliberately does not rewrite Create contraption spawn data or
 * ContraptionBlockChangedPacket payloads. While a contraption is assembled
 * and moving, every observing client receives Create's real block states,
 * including ore states.
 *
 * The only active Create hook runs after Create restores a contraption to the
 * world. It then informs the normal AntiESP ore visibility manager about the
 * restored server-side ore positions so ordinary per-player rules resume.
 *
 * Create types are accessed reflectively so AntiESP can still load when
 * Create is absent.
 */
public final class CreateContraptionIntegration {

    private static final AtomicBoolean REFLECTION_WARNING_LOGGED =
            new AtomicBoolean(false);

    private CreateContraptionIntegration() {
    }

    /**
     * Called at the tail of Create Contraption.addBlocksToWorld(). At this
     * point Create has restored the blocks into the authoritative server world.
     */
    public static void onDisassembled(
            Object contraption,
            Level level,
            Object transform
    ) {
        if (contraption == null || level == null || transform == null
                || !(level instanceof ServerLevel serverLevel)) {
            return;
        }

        OreVisibilityManager manager =
                ContainerGuard.getOreVisibilityManager();

        if (manager == null) {
            return;
        }

        try {
            Method getBlocksMethod =
                    contraption.getClass().getMethod("getBlocks");
            Method transformApplyMethod =
                    transform.getClass().getMethod("apply", BlockPos.class);

            Object rawBlocks = getBlocksMethod.invoke(contraption);
            if (!(rawBlocks instanceof Map<?, ?> blocks)) {
                return;
            }

            for (Object block : blocks.values()) {
                if (block == null) {
                    continue;
                }

                Method getStateMethod = block.getClass().getMethod("state");
                Method getPosMethod = block.getClass().getMethod("pos");

                Object rawState = getStateMethod.invoke(block);
                Object rawPos = getPosMethod.invoke(block);

                if (!(rawState instanceof BlockState originalState)
                        || !(rawPos instanceof BlockPos localPos)
                        || !ProtectedBlockSanitizer.isOre(originalState)) {
                    continue;
                }

                Object rawTarget = transformApplyMethod.invoke(
                        transform,
                        localPos
                );
                if (!(rawTarget instanceof BlockPos targetPos)) {
                    continue;
                }

                // Trust the actual state after Create has restored the block.
                BlockState restoredState =
                        ProtectedBlockSanitizer.getLoadedBlockState(serverLevel, targetPos);

                if (restoredState == null || !ProtectedBlockSanitizer.isOre(restoredState)) {
                    continue;
                }

                manager.onCreateOreRestored(
                        serverLevel,
                        targetPos,
                        restoredState
                );
            }
        } catch (ReflectiveOperationException exception) {
            if (REFLECTION_WARNING_LOGGED.compareAndSet(false, true)) {
                ContainerGuard.LOGGER.error(
                        "AntiESP Create integration could not inspect a disassembled contraption. "
                                + "Ore tracking for this disassembly was skipped.",
                        unwrapInvocationException(exception)
                );
            }
        }
    }

    private static Throwable unwrapInvocationException(
            ReflectiveOperationException exception
    ) {
        if (exception instanceof InvocationTargetException invocation
                && invocation.getCause() != null) {
            return invocation.getCause();
        }
        return exception;
    }
}
