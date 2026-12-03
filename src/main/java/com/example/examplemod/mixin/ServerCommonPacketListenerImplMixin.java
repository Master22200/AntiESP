package com.example.examplemod.mixin;

import java.util.ArrayList;
import java.util.List;

import com.example.examplemod.BarrelVisibilityManager;
import com.example.examplemod.ContainerGuard;
import com.example.examplemod.OreVisibilityManager;
import com.example.examplemod.ParticleSanitizer;
import com.example.examplemod.ProtectedBlockSanitizer;
import com.example.examplemod.ProtectedContainerRegistry;
import com.example.examplemod.SoundSanitizer;
import com.example.examplemod.SableOreIntegration;

import io.netty.buffer.Unpooled;

import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockDestructionPacket;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundBlockEventPacket;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.network.protocol.game.ClientboundLevelEventPacket;
import net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket;
import net.minecraft.network.protocol.game.ClientboundSectionBlocksUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerGamePacketListenerImpl.class)
public class ServerCommonPacketListenerImplMixin {

    /*
     * Used only when AntiESP sends a packet that has already been
     * sanitized and must pass through the same send() hook again.
     *
     * The bypass is local to the current thread and is always removed
     * in the finally block.
     */
    private static final ThreadLocal<Boolean> ANTIESP_BYPASS =
            ThreadLocal.withInitial(
                    () -> false
            );

    @Inject(
            method = "send(Lnet/minecraft/network/protocol/Packet;)V",
            at = @At("HEAD"),
            cancellable = true
    )
    @SuppressWarnings("java:S1905")
    private void filterProtectedPacket(
            Packet<?> packet,
            CallbackInfo ci
    ) {
        if (Boolean.TRUE.equals(
                ANTIESP_BYPASS.get()
        )) {
            return;
        }

        if (!((Object) this
                instanceof ServerGamePacketListenerImpl listener)) {
            return;
        }

        Packet<?> sanitized =
                sanitizePacket(
                        listener,
                        packet
                );

        if (sanitized == null) {
            ci.cancel();
            return;
        }

        /*
         * A different packet instance means the original packet
         * must not continue through the normal send path.
         */
        if (sanitized != packet) {
            ci.cancel();

            sendReplacementPacket(
                    listener,
                    sanitized
            );
        }
    }

    /**
     * Central outgoing packet sanitizer.
     *
     * Ordinary packets are returned unchanged.
     * Protected packet types are processed explicitly.
     */
    private Packet<?> sanitizePacket(
            ServerGamePacketListenerImpl listener,
            Packet<?> packet
    ) {
        if (packet == null) {
            return null;
        }

        if (packet instanceof ClientboundBundlePacket bundlePacket) {
            return sanitizeBundle(
                    listener,
                    bundlePacket
            );
        }

        if (packet instanceof ClientboundBlockUpdatePacket blockPacket) {
            return sanitizeBlockUpdatePacket(
                    listener,
                    blockPacket
            );
        }

        if (packet instanceof ClientboundSectionBlocksUpdatePacket sectionPacket) {
            return sanitizeSectionBlocksUpdatePacket(
                    listener,
                    sectionPacket
            );
        }

        if (packet instanceof ClientboundBlockDestructionPacket destructionPacket) {
            return sanitizeBlockDestructionPacket(
                    listener,
                    destructionPacket
            );
        }

        if (packet instanceof ClientboundBlockEntityDataPacket blockEntityPacket) {
            return sanitizeBlockEntityDataPacket(
                    listener,
                    blockEntityPacket
            );
        }

        if (packet instanceof ClientboundBlockEventPacket blockEventPacket) {
            return sanitizeBlockEventPacket(
                    listener,
                    blockEventPacket
            );
        }

        if (packet instanceof ClientboundLevelEventPacket levelEventPacket) {
            return sanitizeLevelEventPacket(
                    listener,
                    levelEventPacket
            );
        }

        if (packet instanceof ClientboundLevelParticlesPacket particlePacket) {
            return sanitizeLevelParticlesPacket(
                    listener,
                    particlePacket
            );
        }

        if (packet instanceof ClientboundSoundPacket soundPacket) {
            return sanitizeSoundPacket(
                    listener,
                    soundPacket
            );
        }

        return packet;
    }

    /**
     * Sanitizes every packet inside a Bundle.
     *
     * The original bundle is returned when no child packet changes.
     * Otherwise a new bundle is created containing only the
     * surviving/sanitized child packets.
     */
    private Packet<?> sanitizeBundle(
            ServerGamePacketListenerImpl listener,
            ClientboundBundlePacket bundlePacket
    ) {
        List<Packet<ClientGamePacketListener>> sanitizedPackets =
                new ArrayList<>();

        boolean changed =
                false;

        for (Packet<? super ClientGamePacketListener> subPacket :
                bundlePacket.subPackets()) {

            Packet<?> sanitized =
                    sanitizePacket(
                            listener,
                            subPacket
                    );

            if (sanitized == null) {
                changed = true;
                continue;
            }

            if (sanitized != subPacket) {
                changed = true;
            }

            sanitizedPackets.add(
                    castClientPacket(
                            sanitized
                    )
            );
        }

        if (!changed) {
            return bundlePacket;
        }

        return new ClientboundBundlePacket(
                sanitizedPackets
        );
    }

    @SuppressWarnings("unchecked")
    private Packet<ClientGamePacketListener> castClientPacket(
            Packet<?> packet
    ) {
        return (Packet<ClientGamePacketListener>) packet;
    }

    /**
     * Returns true when AntiESP must completely ignore this
     * block position because Sable/Aeronautics owns it.
     *
     * The check intentionally covers both:
     *
     * 1. an actual Sable sub-level position;
     * 2. the player's current tracking/vehicle Sable context.
     *
     * The second case is important for the physical representation
     * of a moving assembly where the packet position can already be
     * expressed in the parent world's visible coordinate space.
     */
    private boolean isSableContext(
            ServerGamePacketListenerImpl listener,
            BlockPos pos
    ) {
        if (listener == null
                || listener.player == null
                || pos == null) {
            return false;
        }

        ServerGamePacketListenerImpl packetListener =
                listener;

        ServerLevel level =
                packetListener.player.serverLevel();

        return SableOreIntegration.isInSubLevel(
                level,
                pos
        ) || SableOreIntegration.isInPlayerSableContext(
                packetListener.player,
                level,
                pos
        );
    }

    private Packet<?> sanitizeBlockUpdatePacket(
            ServerGamePacketListenerImpl listener,
            ClientboundBlockUpdatePacket packet
    ) {
        BlockPos pos =
                packet.getPos();

        /*
         * Sable / Physical Form owns this block update.
         *
         * Never pass the packet through ProtectedBlockSanitizer.
         *
         * This is the primary fix for:
         *
         *     ore -> stone/deepslate
         *
         * while the structure is in Physical Form.
         */
        if (isSableContext(
                listener,
                pos
        )) {
            return packet;
        }

        BlockState replacement =
                ProtectedBlockSanitizer.sanitize(
                        listener.player,
                        pos,
                        packet.getBlockState()
                );

        if (replacement == null) {
            return packet;
        }

        return new ClientboundBlockUpdatePacket(
                pos,
                replacement
        );
    }

    /**
     * Sanitizes SectionBlocksUpdatePacket using copy-on-write.
     *
     * The original packet is NEVER modified.
     *
     * Sable positions remain completely untouched.
     */
    private Packet<?> sanitizeSectionBlocksUpdatePacket(
            ServerGamePacketListenerImpl listener,
            ClientboundSectionBlocksUpdatePacket packet
    ) {
        ClientboundSectionBlocksUpdatePacketAccessor accessor =
                (ClientboundSectionBlocksUpdatePacketAccessor) packet;

        SectionPos sectionPos =
                accessor.containerguard$getSectionPos();

        short[] positions =
                accessor.containerguard$getPositions();

        BlockState[] originalStates =
                accessor.containerguard$getStates();

        int count =
                Math.min(
                        positions.length,
                        originalStates.length
                );

        ClientboundSectionBlocksUpdatePacket sanitizedPacket =
                null;

        BlockState[] sanitizedStates =
                null;

        for (int index = 0;
                index < count;
                index++) {

            BlockPos pos =
                    sectionPos.relativeToBlockPos(
                            positions[index]
                    );

            /*
             * Sable / Physical Form block updates are authoritative
             * and must not enter the ordinary AntiESP sanitizer.
             */
            if (isSableContext(
                    listener,
                    pos
            )) {
                continue;
            }

            BlockState replacement =
                    ProtectedBlockSanitizer.sanitize(
                            listener.player,
                            pos,
                            originalStates[index]
                    );

            if (replacement == null) {
                continue;
            }

            /*
             * Copy only when the first replacement is actually
             * required.
             */
            if (sanitizedPacket == null) {
                sanitizedPacket =
                        copySectionPacket(
                                packet
                        );

                /*
                 * Security-first failure behavior:
                 *
                 * If a private copy cannot be created, do not send
                 * the unmodified packet to the player.
                 */
                if (sanitizedPacket == null) {
                    return null;
                }

                sanitizedStates =
                        ((ClientboundSectionBlocksUpdatePacketAccessor)
                                sanitizedPacket)
                                .containerguard$getStates();
            }

            sanitizedStates[index] =
                    replacement;
        }

        /*
         * No protected replacement was required.
         * Preserve the original packet object.
         */
        if (sanitizedPacket == null) {
            return packet;
        }

        return sanitizedPacket;
    }

    /**
     * Creates an independent SectionBlocksUpdatePacket through
     * the packet's official codec.
     */
    private ClientboundSectionBlocksUpdatePacket copySectionPacket(
            ClientboundSectionBlocksUpdatePacket original
    ) {
        FriendlyByteBuf buffer =
                new FriendlyByteBuf(
                        Unpooled.buffer()
                );

        try {
            original.write(buffer);

            return new ClientboundSectionBlocksUpdatePacket(buffer);
        } catch (RuntimeException exception) {
            return null;
        } finally {
            buffer.release();
        }
    }

    /**
     * BlockDestructionPacket contains:
     *
     * - breaking animation id;
     * - BlockPos;
     * - progress.
     */
    private Packet<?> sanitizeBlockDestructionPacket(
            ServerGamePacketListenerImpl listener,
            ClientboundBlockDestructionPacket packet
    ) {
        BlockPos pos =
                packet.getPos();

        /*
         * Sable owns its physical block-destruction effects.
         */
        if (isSableContext(
                listener,
                pos
        )) {
            return packet;
        }

        if (shouldSuppressBlockDestruction(
                listener,
                pos
        )) {
            return null;
        }

        return packet;
    }

    /**
     * Suppresses block-destruction progress when it belongs to a
     * protected object that is hidden from this player.
     */
    private boolean shouldSuppressBlockDestruction(
            ServerGamePacketListenerImpl listener,
            BlockPos pos
    ) {
        if (pos == null) {
            return false;
        }

        ServerLevel level =
                listener.player.serverLevel();

        BlockState serverState =
                ProtectedBlockSanitizer.getLoadedBlockState(level, pos);

        // A stale destruction packet must not force-load its chunk.
        if (serverState == null) {
            return true;
        }

        BlockEntity blockEntity =
                ProtectedBlockSanitizer.getLoadedBlockEntity(level, pos);

        /*
         * Hidden protected container.
         */
        if (ProtectedContainerRegistry.isProtectedContainer(
                serverState,
                blockEntity
        )) {
            BarrelVisibilityManager manager =
                    ContainerGuard.getBarrelVisibilityManager();

            return manager == null
                    || !manager.isBarrelVisible(
                    listener.player,
                    level,
                    pos
            );
        }

        /*
         * Hidden ore.
         */
        if (ProtectedBlockSanitizer.isOre(
                serverState
        )) {
            OreVisibilityManager oreManager =
                    ContainerGuard.getOreVisibilityManager();

            return oreManager == null
                    || !oreManager.isOreVisible(
                    listener.player,
                    pos
            );
        }

        return false;
    }

    private Packet<?> sanitizeBlockEntityDataPacket(
            ServerGamePacketListenerImpl listener,
            ClientboundBlockEntityDataPacket packet
    ) {
        BlockPos pos =
                packet.getPos();

        /*
         * Sable owns the BlockEntity synchronization of its
         * Physical Form / sub-level.
         */
        if (isSableContext(
                listener,
                pos
        )) {
            return packet;
        }

        if (shouldSuppressBlockEntityData(
                listener,
                packet
        )) {
            return null;
        }

        return packet;
    }

    private Packet<?> sanitizeBlockEventPacket(
            ServerGamePacketListenerImpl listener,
            ClientboundBlockEventPacket packet
    ) {
        BlockPos pos =
                packet.getPos();

        /*
         * This is especially important for chest opening.
         *
         * Chest opening uses a block event for its client-side
         * open animation/audio state. If AntiESP suppresses this
         * packet during a Sable transition, the chest can open
         * while its sound is missing.
         */
        if (isSableContext(
                listener,
                pos
        )) {
            return packet;
        }

        if (shouldSuppressBlockEvent(
                listener,
                packet
        )) {
            return null;
        }

        return packet;
    }

    private Packet<?> sanitizeLevelEventPacket(
            ServerGamePacketListenerImpl listener,
            ClientboundLevelEventPacket packet
    ) {
        BlockPos pos =
                packet.getPos();

        /*
         * Block events generated for a Sable physical structure
         * must remain native Sable packets.
         */
        if (isSableContext(
                listener,
                pos
        )) {
            return packet;
        }

        // This single server-state-aware sanitizer covers both ore and
        // protected-container break effects (event 2001) and does not force-load chunks.
        if (ProtectedBlockSanitizer.shouldSuppressLevelEvent(
                listener.player,
                packet.getType(),
                packet.getPos(),
                packet.getData()
        )) {
            return null;
        }

        return packet;
    }

    private Packet<?> sanitizeLevelParticlesPacket(
            ServerGamePacketListenerImpl listener,
            ClientboundLevelParticlesPacket packet
    ) {
        /*
         * Particle position is continuous, therefore use the block
         * containing the emitted particle for Sable context detection.
         */
        BlockPos particlePos =
                BlockPos.containing(
                        packet.getX(),
                        packet.getY(),
                        packet.getZ()
                );

        /*
         * Sable owns particle synchronization in its Physical Form.
         */
        if (isSableContext(
                listener,
                particlePos
        )) {
            return packet;
        }

        /*
         * Container particle suppression.
         */
        if (ParticleSanitizer.shouldSuppressContainerParticle(
                listener.player,
                packet.getX(),
                packet.getY(),
                packet.getZ(),
                packet.getParticle()
        )) {
            return null;
        }

        /*
         * Ore particle sanitization.
         */
        ParticleOptions sanitized =
                ParticleSanitizer.sanitize(
                        listener.player,
                        packet.getX(),
                        packet.getY(),
                        packet.getZ(),
                        packet.getParticle()
                );

        if (sanitized == null) {
            return packet;
        }

        return createSanitizedParticlePacket(
                packet,
                sanitized
        );
    }

    private ClientboundLevelParticlesPacket createSanitizedParticlePacket(
            ClientboundLevelParticlesPacket original,
            ParticleOptions sanitized
    ) {
        return new ClientboundLevelParticlesPacket(
                sanitized,
                original.isOverrideLimiter(),
                original.getX(),
                original.getY(),
                original.getZ(),
                original.getXDist(),
                original.getYDist(),
                original.getZDist(),
                original.getMaxSpeed(),
                original.getCount()
        );
    }

    private Packet<?> sanitizeSoundPacket(
            ServerGamePacketListenerImpl listener,
            ClientboundSoundPacket packet
    ) {
        /*
         * SoundSanitizer itself performs the authoritative Sable
         * bypass before ordinary container filtering.
         */
        if (SoundSanitizer.shouldSuppress(
                listener.player,
                packet
        )) {
            return null;
        }

        return packet;
    }

    /**
     * Protects hidden containers from block events.
     */
    private boolean shouldSuppressBlockEvent(
            ServerGamePacketListenerImpl listener,
            ClientboundBlockEventPacket packet
    ) {
        return ProtectedBlockSanitizer.shouldSuppressBlockEvent(
                listener.player,
                packet.getPos()
        );
    }

    /**
     * Protects hidden container BlockEntityData packets.
     */
    private boolean shouldSuppressBlockEntityData(
            ServerGamePacketListenerImpl listener,
            ClientboundBlockEntityDataPacket packet
    ) {
        return ProtectedBlockSanitizer.shouldSuppressBlockEntityData(
                listener.player,
                packet
        );
    }

    /**
     * Sends an already sanitized replacement packet through the
     * normal listener while preventing recursive AntiESP processing.
     */
    private void sendReplacementPacket(
            ServerGamePacketListenerImpl listener,
            Packet<?> packet
    ) {
        ANTIESP_BYPASS.set(
                true
        );

        try {
            listener.send(
                    packet
            );
        } finally {
            ANTIESP_BYPASS.remove();
        }
    }
}
