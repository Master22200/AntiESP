package com.example.examplemod;

import java.util.Locale;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ShulkerBoxBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.EnderChestBlockEntity;
import net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity;
import net.minecraft.world.level.block.entity.ShulkerBoxBlockEntity;
import net.minecraft.world.level.block.entity.vault.VaultBlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Central registry for containers protected from XRay / ESP.
 *
 * Detection intentionally does not depend directly on third-party
 * mods such as Lootr, Iron Chests or Sophisticated Storage.
 *
 * Detection works through:
 *
 * 1. ChestBlockEntity hierarchy
 * 2. EnderChestBlockEntity
 * 3. RandomizableContainerBlockEntity hierarchy
 * 4. Vanilla barrel
 * 5. Vanilla shulker box
 * 6. Vanilla vault
 * 7. Registry names containing:
 *      chest
 *      barrel
 *      shulker
 *      vault
 *
 * This allows protection of many modded containers without
 * compile-time dependencies on those mods.
 */
public final class ProtectedContainerRegistry {

    private ProtectedContainerRegistry() {
    }

    /**
     * Main container detection method.
     *
     * Both BlockState and BlockEntity are considered.
     *
     * BlockEntity hierarchy checks are deliberately performed
     * before registry-name checks because a third-party container
     * can have a completely neutral registry ID.
     */
    public static boolean isProtectedContainer(
            BlockState state,
            BlockEntity blockEntity
    ) {
        if (state == null) {
            return false;
        }

        /*
         * ============================================================
         * 1. CHEST HIERARCHY
         * ============================================================
         *
         * Lootr chests based on ChestBlockEntity are also detected.
         */
        if (blockEntity instanceof ChestBlockEntity) {
            return true;
        }

        /*
         * ============================================================
         * 2. ENDER CHEST
         * ============================================================
         *
         * EnderChestBlockEntity is not a ChestBlockEntity.
         */
        if (blockEntity instanceof EnderChestBlockEntity) {
            return true;
        }

        /*
         * ============================================================
         * 3. GENERIC RANDOMIZABLE CONTAINER
         * ============================================================
         *
         * Many vanilla/modded loot-capable containers derive from
         * RandomizableContainerBlockEntity.
         *
         * This check intentionally uses the BlockEntity hierarchy
         * instead of registry-name heuristics.
         */
        if (blockEntity instanceof RandomizableContainerBlockEntity) {
            return true;
        }

        /*
         * ============================================================
         * 4. SHULKER BOX
         * ============================================================
         *
         * ShulkerBoxBlockEntity is not a ChestBlockEntity and is
         * explicitly recognized here.
         */
        if (blockEntity instanceof ShulkerBoxBlockEntity) {
            return true;
        }

        /*
         * ============================================================
         * 5. VAULT
         * ============================================================
         *
         * VaultBlockEntity is a standalone BlockEntity hierarchy and
         * therefore must be explicitly recognized.
         */
        if (blockEntity instanceof VaultBlockEntity) {
            return true;
        }

        /*
         * ============================================================
         * 6. KNOWN BLOCK TYPES
         * ============================================================
         *
         * These checks also cover cases where the BlockEntity is not
         * currently available, for example during an early packet/
         * serialization lookup.
         */
        if (state.is(Blocks.BARREL)
                || state.is(Blocks.CHEST)
                || state.is(Blocks.TRAPPED_CHEST)
                || state.is(Blocks.ENDER_CHEST)
                || state.is(Blocks.VAULT)
                || state.getBlock() instanceof ShulkerBoxBlock) {
            return true;
        }

        /*
         * ============================================================
         * 7. REGISTRY NAME DETECTION
         * ============================================================
         *
         * Handles many third-party containers without introducing
         * compile-time dependencies on their mods.
         */
        return hasContainerRegistryName(
                state,
                blockEntity
        );
    }

    /**
     * BlockState-only compatibility overload.
     *
     * Used when the BlockEntity is not available.
     *
     * IMPORTANT:
     *
     * This method deliberately remains conservative. It cannot know
     * about an arbitrary BlockEntity-only container because the
     * BlockEntity is not available here.
     */
    public static boolean isProtectedContainer(
            BlockState state
    ) {
        if (state == null) {
            return false;
        }

        /*
         * ------------------------------------------------------------
         * Known vanilla containers
         * ------------------------------------------------------------
         */
        if (state.is(Blocks.CHEST)
                || state.is(Blocks.TRAPPED_CHEST)
                || state.is(Blocks.BARREL)
                || state.is(Blocks.ENDER_CHEST)
                || state.is(Blocks.VAULT)
                || state.getBlock() instanceof ShulkerBoxBlock) {

            return true;
        }

        /*
         * ------------------------------------------------------------
         * Generic registry-name detection
         * ------------------------------------------------------------
         */
        ResourceLocation blockId =
                BuiltInRegistries.BLOCK.getKey(
                        state.getBlock()
                );

        return isContainerRegistryName(
                blockId
        );
    }

    /**
     * Compatibility API used by existing code.
     */
    public static boolean isContainer(
            BlockState state,
            BlockEntity blockEntity
    ) {
        return isProtectedContainer(
                state,
                blockEntity
        );
    }

    /**
     * Checks registry IDs of:
     *
     * - the block
     * - the BlockEntityType
     */
    private static boolean hasContainerRegistryName(
            BlockState state,
            BlockEntity blockEntity
    ) {
        /*
         * ------------------------------------------------------------
         * Block registry ID
         * ------------------------------------------------------------
         *
         * Examples:
         *
         * minecraft:chest
         * minecraft:trapped_chest
         * minecraft:ender_chest
         * minecraft:barrel
         * minecraft:shulker_box
         * minecraft:vault
         *
         * ironchest:iron_chest
         * ironchest:gold_chest
         */
        ResourceLocation blockId =
                BuiltInRegistries.BLOCK.getKey(
                        state.getBlock()
                );

        if (isContainerRegistryName(
                blockId
        )) {
            return true;
        }

        /*
         * ------------------------------------------------------------
         * BlockEntityType registry ID
         * ------------------------------------------------------------
         *
         * This catches unusual block IDs whose BE type clearly
         * identifies the object as a protected container.
         */
        if (blockEntity != null) {

            ResourceLocation blockEntityId =
                    BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(
                            blockEntity.getType()
                    );

            if (isContainerRegistryName(
                    blockEntityId
            )) {
                return true;
            }
        }

        return false;
    }

    /**
     * Determines whether a registry ID identifies a protected
     * container-like object.
     *
     * Locale.ROOT is used deliberately because registry IDs are
     * protocol identifiers and must not depend on the host locale.
     */
    private static boolean isContainerRegistryName(
            ResourceLocation id
    ) {
        if (id == null) {
            return false;
        }

        String path =
                id.getPath()
                        .toLowerCase(
                                Locale.ROOT
                        );

        return path.contains("chest")
                || path.contains("barrel")
                || path.contains("shulker")
                || path.contains("vault");
    }
}