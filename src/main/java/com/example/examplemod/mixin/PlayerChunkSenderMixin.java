package com.example.examplemod.mixin;

import com.example.examplemod.PersonalizedChunkSerializer;

import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.PlayerChunkSender;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.level.chunk.LevelChunk;

import net.neoforged.neoforge.event.EventHooks;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Replaces vanilla chunk sending with a player-specific
 * personalized chunk packet.
 *
 * The actual server-side chunk is never modified.
 */
@Mixin(value = PlayerChunkSender.class, remap = false)
public class PlayerChunkSenderMixin {

    private PlayerChunkSenderMixin() {
    }

    /**
     * Redirect the vanilla chunk-send operation so that
     * ContainerGuard can personalize the packet for the
     * specific player receiving it.
     *
     * Important:
     *
     * NeoForge's vanilla path does not send the raw
     * ClientboundLevelChunkWithLightPacket directly.
     *
     * It first passes the packet through the chunk's
     * AuxiliaryLightManager, which wraps the chunk packet
     * together with AuxiliaryLightDataPayload when auxiliary
     * light entries exist.
     *
     * We must preserve that behavior or mods using
     * AuxiliaryLightManager will lose their auxiliary-light
     * synchronization on initial chunk load.
     */
    @Redirect(
            method = "sendNextChunks(Lnet/minecraft/server/level/ServerPlayer;)V",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/server/network/PlayerChunkSender;sendChunk(Lnet/minecraft/server/network/ServerGamePacketListenerImpl;Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/level/chunk/LevelChunk;)V",
                    remap = false
            ),
            remap = false
    )
    private static void containerguardSendPersonalizedChunk(
            ServerGamePacketListenerImpl packetListener,
            ServerLevel level,
            LevelChunk chunk
    ) {
        ServerPlayer player =
                packetListener.player;

        /*
         * Create the normal vanilla chunk + vanilla light packet.
         *
         * At this stage both:
         *
         *     chunkData
         *     lightData
         *
         * still represent the authoritative server state.
         */
        ClientboundLevelChunkWithLightPacket packet =
                new ClientboundLevelChunkWithLightPacket(
                        chunk,
                        level.getLightEngine(),
                        null,
                        null
                );

        /*
         * Personalize only the block/chunk data intended for
         * this particular player.
         *
         * The actual server-side chunk is never modified.
         *
         * Future player-specific vanilla light personalization
         * will also happen here, before the NeoForge auxiliary
         * light wrapper is applied.
         */
        PersonalizedChunkSerializer.personalize(
                player,
                chunk,
                packet
        );

        /*
         * IMPORTANT:
         *
         * Preserve the exact NeoForge auxiliary-light path used
         * by vanilla PlayerChunkSender.
         *
         * LevelChunkAuxiliaryLightManager.sendLightDataTo(...)
         * does not mutate the chunk packet. It returns either
         * a bundle containing:
         *
         *     1. ClientboundLevelChunkWithLightPacket
         *     2. AuxiliaryLightDataPayload
         *
         * or the corresponding packet structure for the chunk.
         *
         * Skipping this call would silently remove NeoForge
         * auxiliary-light synchronization for the receiving client.
         */
        Packet<?> finalPacket =
                chunk.getAuxLightManager(
                        chunk.getPos()
                ).sendLightDataTo(
                        packet
                );

        /*
         * Send the final player-specific packet.
         *
         * This deliberately sends the result of sendLightDataTo()
         * instead of the raw chunk packet.
         */
        packetListener.send(
                finalPacket
        );

        /*
         * Preserve the NeoForge chunk-sent event.
         *
         * This is required by our container tracking system.
         */
        EventHooks.fireChunkSent(
                player,
                chunk,
                level
        );
    }
}