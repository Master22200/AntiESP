package com.example.examplemod.mixin;

import com.example.examplemod.PersonalizedChunkSerializer;

import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * Minecraft 1.20.1 initial chunk personalization bridge.
 *
 * Exact vanilla path:
 *
 *     ChunkMap.playerLoadedChunk(...)
 *          -> ServerPlayer.trackChunk(ChunkPos, Packet)
 *          -> ServerGamePacketListenerImpl.send(Packet)
 *
 * Instead of redirecting an invocation inside ChunkMap, we intercept
 * ServerPlayer.trackChunk() directly.
 *
 * This guarantees that the packet is personalized immediately before
 * it reaches the player's connection.
 *
 * IMPORTANT:
 * The packet passed to trackChunk() may be shared/reused by ChunkMap.
 * Therefore it is NEVER modified in place.
 *
 * For an initial chunk packet we construct a fresh
 * ClientboundLevelChunkWithLightPacket from the authoritative LevelChunk,
 * personalize that packet for this specific player, cancel vanilla
 * trackChunk(), and send only the personalized packet.
 */
@Mixin(ServerPlayer.class)
public class PlayerChunkSenderMixin {

    private static final Logger LOGGER =
            LogManager.getLogger("AntiESP");

    /**
     * Temporary diagnostic counter.
     *
     * Only the first few initial chunk interceptions are logged, so
     * the log is not flooded when a player receives many chunks.
     */
    private static final AtomicInteger DEBUG_LOG_COUNT =
            new AtomicInteger();

    private PlayerChunkSenderMixin() {
    }

    @Inject(
            method =
                    "trackChunk("
                            + "Lnet/minecraft/world/level/ChunkPos;"
                            + "Lnet/minecraft/network/protocol/Packet;"
                            + ")V",
            at = @At("HEAD"),
            cancellable = true,
            require = 1
    )
    private void antiesp$trackChunk(
            ChunkPos chunkPos,
            Packet<?> packet,
            CallbackInfo ci
    ) {
        /*
         * Only initial full chunk packets are personalized here.
         * All other packets retain vanilla behavior.
         */
        if (!(packet instanceof ClientboundLevelChunkWithLightPacket)) {
            return;
        }

        ServerPlayer player =
                (ServerPlayer) (Object) this;

        ServerLevel level =
                player.serverLevel();

        /*
         * The chunk should already be loaded because trackChunk() is
         * called by ChunkMap after the chunk is available.
         */
        LevelChunk chunk =
                level.getChunk(
                        chunkPos.x,
                        chunkPos.z
                );

        /*
         * Diagnostic logging.
         *
         * This is deliberately limited to the first five intercepted
         * chunk packets. It lets us prove that this bridge is actually
         * executing in the running game.
         */
        int debugIndex =
                DEBUG_LOG_COUNT.getAndIncrement();

        if (debugIndex < 5) {
            LOGGER.info(
                    "[AntiESP] initial chunk bridge ACTIVE: player={}, chunk=({}, {})",
                    player.getGameProfile().getName(),
                    chunkPos.x,
                    chunkPos.z
            );
        }

        /*
         * Recreate the packet from the authoritative server chunk.
         *
         * This matches the 1.20.1 vanilla construction used by
         * ChunkMap.playerLoadedChunk():
         *
         * new ClientboundLevelChunkWithLightPacket(
         *     chunk,
         *     level.getLightEngine(),
         *     null,
         *     null
         * )
         */
        ClientboundLevelChunkWithLightPacket personalizedPacket =
                new ClientboundLevelChunkWithLightPacket(
                        chunk,
                        level.getLightEngine(),
                        null,
                        null
                );

        /*
         * Personalize ONLY this player's copy.
         *
         * The authoritative server LevelChunk is not modified.
         */
        PersonalizedChunkSerializer.personalize(
                player,
                chunk,
                personalizedPacket
        );

        /*
         * Cancel the original vanilla trackChunk().
         *
         * Without this, vanilla would also send the original packet,
         * defeating the whole purpose of the bridge.
         */
        ci.cancel();

        /*
         * Send only the personalized packet.
         */
        player.connection.send(
                personalizedPacket
        );
    }
}
