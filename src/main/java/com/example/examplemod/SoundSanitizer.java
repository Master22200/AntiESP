package com.example.examplemod;

import java.util.Locale;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;

public final class SoundSanitizer {

    private SoundSanitizer() {
    }

    /**
     * Returns true when a positional sound must be suppressed
     * because it is associated with a protected container that
     * is hidden from this player.
     *
     * optional sub-level integration is outside ordinary AntiESP sound
     * filtering. This is required because optional sub-level can move the
     * physical representation of a container between coordinate
     * spaces while packets are still being emitted.
     */
    public static boolean shouldSuppress(
            ServerPlayer player,
            ClientboundSoundPacket packet
    ) {
        if (player == null || packet == null) {
            return false;
        }

        if (!isProtectedContainerSound(
                packet
        )) {
            return false;
        }

        BlockPos pos =
                BlockPos.containing(
                        packet.getX(),
                        packet.getY(),
                        packet.getZ()
                );

        /*
         * Full optional sub-level integration bypass.
         *
         * Never suppress a container sound belonging to:
         *
         * - an actual non-vanilla sub-level;
         * - the player's current optional sub-level tracking / vehicle context.
         *
         * optional sub-level owns synchronization of these sounds.
         */
        if (SubLevelCompatibility.isInSubLevel(
                ((net.minecraft.server.level.ServerLevel) player.level()),
                pos
        ) || SubLevelCompatibility.isInPlayerSpecialSubLevelContext(
                player,
                ((net.minecraft.server.level.ServerLevel) player.level()),
                pos
        )) {
            return false;
        }

        ServerLevel level =
                ((net.minecraft.server.level.ServerLevel) player.level());

        /*
         * Sound packet filtering runs from the outgoing send() boundary.
         * Never turn this check into a synchronous chunk load while the
         * chunk is being unloaded by C2ME/vanilla.
         */
        LevelChunk loadedChunk =
                level.getChunkSource().getChunkNow(
                        pos.getX() >> 4,
                        pos.getZ() >> 4
                );

        if (loadedChunk == null) {
            return true;
        }

        BlockState serverState =
                loadedChunk.getBlockState(
                        pos
                );

        BlockEntity blockEntity =
                loadedChunk.getBlockEntity(
                        pos
                );

        boolean serverIsProtectedContainer =
                ProtectedContainerRegistry.isProtectedContainer(
                        serverState,
                        blockEntity
                );

        /*
         * If the server still has a protected container at this
         * position, apply the normal visibility policy.
         */
        if (serverIsProtectedContainer) {
            BarrelVisibilityManager manager =
                    ContainerGuard.getBarrelVisibilityManager();

            /*
             * A container that is currently visible to this player
             * must not have its sound suppressed.
             */
            if (manager != null
                    && manager.isBarrelVisible(
                    player,
                    level,
                    pos
            )) {
                return false;
            }

            /*
             * The player may have just opened this chest before the
             * visibility tracker has caught up. In that case the
             * server already has an active ChestMenu backed by the
             * same BlockEntity. The interaction itself has therefore
             * already passed the normal AntiESP interaction guard.
             *
             * Allow the corresponding open/close sound only for the
             * player who actually has this chest open. This does not
             * create a sound side-channel for other players.
             */
            if (isCurrentlyOpenedByPlayer(
                    player,
                    pos
            )) {
                return false;
            }

            /*
             * Fail closed:
             *
             * if the visibility manager is unavailable, or the
             * container is not currently visible, do not allow the
             * protected-container sound to leak.
             */
            return true;
        }

        /*
         * The server no longer has a protected container at this
         * position, but the outgoing packet still contains a
         * container-specific sound.
         *
         * Treat it as stale container audio.
         */
        return true;
    }

    /**
     * Returns true when the player currently has a vanilla chest
     * menu whose backing container is the BlockEntity at the
     * specified position.
     *
     * This is intentionally limited to the active player/container
     * relationship so it cannot expose the sound of another hidden
     * container to nearby players.
     */
    private static boolean isCurrentlyOpenedByPlayer(
            ServerPlayer player,
            BlockPos pos
    ) {
        if (player == null
                || pos == null
                || player.containerMenu == player.inventoryMenu) {
            return false;
        }

        if (!(player.containerMenu instanceof ChestMenu chestMenu)) {
            return false;
        }

        if (!(chestMenu.getContainer() instanceof BlockEntity blockEntity)) {
            return false;
        }

        return blockEntity.getBlockPos().equals(
                pos
        );
    }

    /**
     * Detects positional sounds associated with protected container
     * families.
     *
     * Registry-path matching is deliberately used instead of
     * hard-coding only a small vanilla sound list, because modded
     * container sound events may use their own registered IDs.
     *
     * Currently covered families:
     *
     *     chest
     *     barrel
     *     shulker
     *     vault
     *
     * "ender_chest" is covered by the "chest" token.
     */
    private static boolean isProtectedContainerSound(
            ClientboundSoundPacket packet
    ) {
        if (packet.getSound() == null) {
            return false;
        }

        SoundEvent sound =
                packet.getSound()
                        .value();

        if (sound == null) {
            return false;
        }

        Identifier soundId =
                BuiltInRegistries.SOUND_EVENT.getKey(
                        sound
                );

        if (soundId == null) {
            return false;
        }

        String path =
                soundId.getPath()
                        .toLowerCase(
                                Locale.ROOT
                        );

        /*
         * Chest:
         *
         * minecraft:block.chest.open
         * minecraft:block.chest.close
         * minecraft:block.chest.locked
         *
         * Ender chest:
         *
         * minecraft:block.ender_chest.open
         * minecraft:block.ender_chest.close
         *
         * Modded chest sounds whose registry path contains
         * "chest" are covered as well.
         */
        if (path.contains("chest")) {
            return true;
        }

        /*
         * Barrel:
         *
         * minecraft:block.barrel.open
         * minecraft:block.barrel.close
         *
         * Modded barrel sounds are covered by the same heuristic.
         */
        if (path.contains("barrel")) {
            return true;
        }

        /*
         * Shulker:
         *
         * minecraft:block.shulker_box.open
         * minecraft:block.shulker_box.close
         *
         * The "shulker" token also covers compatible modded
         * shulker-container sound IDs.
         */
        if (path.contains("shulker")) {
            return true;
        }

        /*
         * Vault:
         *
         * Covers the vanilla vault sound family, including
         * open/close/activation/reward/rejection related sounds.
         */
        return path.contains("vault");
    }
}