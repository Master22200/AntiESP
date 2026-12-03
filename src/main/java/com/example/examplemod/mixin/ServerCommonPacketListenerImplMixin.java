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
import com.example.examplemod.SubLevelCompatibility;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleOptions;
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
import net.minecraft.server.network.ServerCommonPacketListenerImpl;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = ServerCommonPacketListenerImpl.class, remap = false)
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
            at = @At(value = "HEAD", remap = false),
            cancellable = true,
            remap = false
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
        List<Packet<? super ClientGamePacketListener>> sanitizedPackets =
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
    private Packet<? super ClientGamePacketListener> castClientPacket(
            Packet<?> packet
    ) {
        return (Packet<? super ClientGamePacketListener>) packet;
    }

    /**
     * Returns true when AntiESP must completely ignore this
     * block position because optional sub-level integration owns it.
     *
     * The check intentionally covers both:
     *
     * 1. an actual non-vanilla sub-level position;
     * 2. the player's current special sub-level context.
     *
     * The second case is important for the physical representation
     * of a moving assembly where the packet position can already be
     * expressed in the parent world's visible coordinate space.
     */
    private boolean isSpecialSubLevelContext(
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
                ((net.minecraft.server.level.ServerLevel) packetListener.player.level());

        return SubLevelCompatibility.isInSubLevel(
                level,
                pos
        ) || SubLevelCompatibility.isInPlayerSpecialSubLevelContext(
                packetListener.player,
                level,
                pos
        );
    }

    /**
     * Checks the packet target using ServerChunkCache.getChunkNow().
     * This method NEVER forces a chunk load.
     *
     * It is intentionally used at the packet boundary before any
     * ProtectedBlockSanitizer/visibility call that may inspect server
     * block state.
     */
    private boolean isTargetChunkLoaded(
            ServerLevel level,
            BlockPos pos
    ) {
        if (level == null || pos == null) {
            return false;
        }

        return level.getChunkSource().getChunkNow(
                pos.getX() >> 4,
                pos.getZ() >> 4
        ) != null;
    }

    /**
     * Conservative packet-only fallback for a BlockUpdatePacket when
     * the target chunk is already leaving the loaded set.
     *
     * We deliberately do not call any visibility manager here because
     * those managers are allowed to consult authoritative world state,
     * and that state must not be obtained by a synchronous chunk load.
     */
    private BlockState sanitizePacketStateWithoutChunk(
            ServerLevel level,
            BlockState packetState
    ) {
        return ProtectedBlockSanitizer.sanitizeWithoutServerState(
                level,
                packetState
        );
    }

    private Packet<?> sanitizeBlockUpdatePacket(
            ServerGamePacketListenerImpl listener,
            ClientboundBlockUpdatePacket packet
    ) {
        BlockPos pos =
                packet.getPos();

        /*
         * optional sub-level / Physical Form owns this block update.
         *
         * Never pass the packet through ProtectedBlockSanitizer.
         *
         * This is the primary fix for:
         *
         *     ore -> stone/deepslate
         *
         * while the structure is in Physical Form.
         */
        if (isSpecialSubLevelContext(
                listener,
                pos
        )) {
            return packet;
        }

        ServerLevel level =
                ((net.minecraft.server.level.ServerLevel) listener.player.level());

        BlockState packetState =
                packet.getBlockState();

        if (!isTargetChunkLoaded(
                level,
                pos
        )) {
            BlockState replacement =
                    sanitizePacketStateWithoutChunk(
                            level,
                            packetState
                    );

            if (replacement == null) {
                return packet;
            }

            return new ClientboundBlockUpdatePacket(
                    pos,
                    replacement
            );
        }

        BlockState replacement =
                ProtectedBlockSanitizer.sanitize(
                        listener.player,
                        pos,
                        packetState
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
     * Sanitizes a SectionBlocksUpdatePacket without invoking its private
     * wire codec constructor.
     *
     * NeoForge exposes the decode constructor and write method
     * as private, so reconstructing this packet through FriendlyByteBuf is
     * not valid from ordinary mod code. When a replacement is required,
     * convert the section update into a Bundle of ordinary BlockUpdate
     * packets. When no replacement is required, preserve the original
     * SectionBlocksUpdatePacket unchanged.
     */
    private Packet<?> sanitizeSectionBlocksUpdatePacket(
            ServerGamePacketListenerImpl listener,
            ClientboundSectionBlocksUpdatePacket packet
    ) {
        List<BlockPos> updatePositions =
                new ArrayList<>();

        List<BlockState> updateStates =
                new ArrayList<>();

        boolean[] changed =
                new boolean[] { false };

        ServerLevel level =
                ((net.minecraft.server.level.ServerLevel) listener.player.level());

        packet.runUpdates((updatePos, originalState) -> {
            BlockPos immutablePos =
                    updatePos.immutable();

            BlockState replacement =
                    originalState;

            /*
             * optional sub-level / Physical Form owns these block updates.
             * Preserve them exactly as emitted by the optional sub-level subsystem.
             */
            if (!isSpecialSubLevelContext(
                    listener,
                    immutablePos
            )) {

                if (isTargetChunkLoaded(
                        level,
                        immutablePos
                )) {
                    BlockState sanitized =
                            ProtectedBlockSanitizer.sanitize(
                                    listener.player,
                                    immutablePos,
                                    originalState
                            );

                    if (sanitized != null) {
                        replacement = sanitized;
                    }
                } else {
                    /*
                     * Target chunk may be in the middle of unload.
                     * Use only packet-contained state; never request
                     * an authoritative chunk synchronously.
                     */
                    BlockState sanitized =
                            sanitizePacketStateWithoutChunk(
                                    level,
                                    originalState
                            );

                    if (sanitized != null) {
                        replacement = sanitized;
                    }
                }
            }

            if (replacement != originalState) {
                changed[0] = true;
            }

            updatePositions.add(
                    immutablePos
            );

            updateStates.add(
                    replacement
            );
        });

        /*
         * Most SectionBlocksUpdatePacket instances contain no protected
         * state for this player. Keep the compact original packet.
         */
        if (!changed[0]) {
            return packet;
        }

        /*
         * Build a semantically equivalent packet as a bundle of ordinary
         * BlockUpdate packets. This is intentionally done only when a
         * protected state actually needs replacement.
         */
        List<Packet<? super ClientGamePacketListener>> rebuiltPackets =
                new ArrayList<>(
                        updatePositions.size()
                );

        for (int index = 0;
                index < updatePositions.size();
                index++) {

            rebuiltPackets.add(
                    new ClientboundBlockUpdatePacket(
                            updatePositions.get(index),
                            updateStates.get(index)
                    )
            );
        }

        return new ClientboundBundlePacket(
                rebuiltPackets
        );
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
         * the optional sub-level subsystem owns its physical block-destruction effects.
         */
        if (isSpecialSubLevelContext(
                listener,
                pos
        )) {
            return packet;
        }

        /*
         * Other mods can emit destroyBlockProgress() while a BlockEntity is
         * being invalidated during chunk unload. Never turn that packet
         * into a blocking getChunk()/getBlockState() operation.
         *
         * A destruction-progress packet has no state payload, so when the
         * chunk is no longer loaded the secure fallback is to suppress the
         * purely visual animation. This is preferable to stalling the
         * server thread.
         */
        if (!isTargetChunkLoaded(
                ((net.minecraft.server.level.ServerLevel) listener.player.level()),
                pos
        )) {
            return null;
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
                ((net.minecraft.server.level.ServerLevel) listener.player.level());

        /*
         * Defensive guard: this method is only allowed to read state from
         * an already-loaded target chunk.
         */
        if (!isTargetChunkLoaded(
                level,
                pos
        )) {
            return true;
        }

        BlockState serverState =
                level.getBlockState(
                        pos
                );

        BlockEntity blockEntity =
                level.getBlockEntity(
                        pos
                );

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
         * the optional sub-level subsystem owns the BlockEntity synchronization of its
         * Physical Form / sub-level.
         */
        if (isSpecialSubLevelContext(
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
         * packet during an optional sub-level transition, the chest can open
         * while its sound is missing.
         */
        if (isSpecialSubLevelContext(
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
         * Block events generated for an optional sub-level structure
         * must remain native sub-level packets.
         */
        if (isSpecialSubLevelContext(
                listener,
                pos
        )) {
            return packet;
        }

        /*
         * Ore protection.
         */
        if (ProtectedBlockSanitizer.shouldSuppressLevelEvent(
                listener.player,
                packet.getType(),
                packet.getPos(),
                packet.getData()
        )) {
            return null;
        }

        /*
         * Protected container block-break effects.
         */
        if (shouldSuppressContainerLevelEvent(
                listener,
                packet
        )) {
            return null;
        }

        return packet;
    }

    /**
     * Protects hidden containers from LevelEvent 2001
     * (block break effect).
     */
    private boolean shouldSuppressContainerLevelEvent(
            ServerGamePacketListenerImpl listener,
            ClientboundLevelEventPacket packet
    ) {
        /*
         * 2001 is the vanilla block break effect.
         */
        if (packet.getType() != 2001) {
            return false;
        }

        BlockPos pos =
                packet.getPos();

        if (pos == null) {
            return false;
        }

        ServerLevel level =
                ((net.minecraft.server.level.ServerLevel) listener.player.level());

        if (!isTargetChunkLoaded(
                level,
                pos
        )) {
            return true;
        }

        BlockState serverState =
                level.getBlockState(
                        pos
                );

        BlockEntity blockEntity =
                level.getBlockEntity(
                        pos
                );

        if (!ProtectedContainerRegistry.isProtectedContainer(
                serverState,
                blockEntity
        )) {
            return false;
        }

        BarrelVisibilityManager manager =
                ContainerGuard.getBarrelVisibilityManager();

        return manager == null
                || !manager.isBarrelVisible(
                listener.player,
                level,
                pos
        );
    }

    private Packet<?> sanitizeLevelParticlesPacket(
            ServerGamePacketListenerImpl listener,
            ClientboundLevelParticlesPacket packet
    ) {
        /*
         * Particle position is continuous, therefore use the block
         * containing the emitted particle for optional sub-level context detection.
         */
        BlockPos particlePos =
                BlockPos.containing(
                        packet.getX(),
                        packet.getY(),
                        packet.getZ()
                );

        /*
         * the optional sub-level subsystem owns particle synchronization in its Physical Form.
         */
        if (isSpecialSubLevelContext(
                listener,
                particlePos
        )) {
            return packet;
        }

        /*
         * Packet-side particle sanitizers may inspect authoritative block
         * state. During chunk unload that would be unsafe, so fail closed
         * for this purely visual packet instead of allowing a synchronous
         * chunk request from inside send().
         */
        if (!isTargetChunkLoaded(
                ((net.minecraft.server.level.ServerLevel) listener.player.level()),
                particlePos
        )) {
            return null;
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
                original.alwaysShow(),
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
         * SoundSanitizer itself performs the authoritative optional sub-level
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
        BlockPos pos =
                packet.getPos();

        if (isSpecialSubLevelContext(
                listener,
                pos
        )) {
            return false;
        }

        ServerLevel level =
                ((net.minecraft.server.level.ServerLevel) listener.player.level());

        if (!isTargetChunkLoaded(
                level,
                pos
        )) {
            return true;
        }

        BlockState serverState =
                level.getBlockState(
                        pos
                );

        BlockEntity blockEntity =
                level.getBlockEntity(
                        pos
                );

        if (!ProtectedContainerRegistry.isProtectedContainer(
                serverState,
                blockEntity
        )) {
            return false;
        }

        BarrelVisibilityManager manager =
                ContainerGuard.getBarrelVisibilityManager();

        return manager == null
                || !manager.isBarrelVisible(
                listener.player,
                level,
                pos
        );
    }

    /**
     * Protects hidden container BlockEntityData packets.
     */
    private boolean shouldSuppressBlockEntityData(
            ServerGamePacketListenerImpl listener,
            ClientboundBlockEntityDataPacket packet
    ) {
        /*
         * Delegate the complete decision to the no-load sanitizer.
         *
         * BlockEntityData packets are especially dangerous during chunk
         * unload because the BlockEntity may already have been removed
         * while the packet is still in flight. The sanitizer first checks
         * getChunkNow() and only reads state from an already-loaded chunk.
         */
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
