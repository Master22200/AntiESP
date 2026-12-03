package com.example.examplemod;

import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Prevents a client from mining an ore that AntiESP currently represents
 * as an ordinary host block in that player's personalized chunk view.
 *
 * The server world is never changed. When a hidden ore mining packet is
 * rejected, the player's personalized replacement state is resent so the
 * local crack animation cannot leave a false empty block behind.
 */
public final class HiddenOreMiningGuard {

    private HiddenOreMiningGuard() {
    }

    public static boolean isHiddenOre(ServerPlayer player, BlockPos pos) {
        if (player == null || pos == null) {
            return false;
        }

        BlockState serverState =
                ProtectedBlockSanitizer.getLoadedBlockState(player.serverLevel(), pos);

        // The container guard already rejects actions into unloaded chunks.
        if (serverState == null) {
            return true;
        }
        if (!ProtectedBlockSanitizer.isOre(serverState)) {
            return false;
        }

        OreVisibilityManager manager = ContainerGuard.getOreVisibilityManager();
        return manager == null || !manager.isOreVisible(player, pos);
    }

    public static void resendPersonalizedState(ServerPlayer player, BlockPos pos) {
        if (player == null || pos == null) {
            return;
        }

        BlockState serverState =
                ProtectedBlockSanitizer.getLoadedBlockState(player.serverLevel(), pos);
        if (!ProtectedBlockSanitizer.isOre(serverState)) {
            return;
        }

        BlockState replacement =
                ProtectedBlockSanitizer.getOreReplacementState(player.serverLevel(), serverState);
        player.connection.send(new ClientboundBlockUpdatePacket(pos, replacement));
    }
}
