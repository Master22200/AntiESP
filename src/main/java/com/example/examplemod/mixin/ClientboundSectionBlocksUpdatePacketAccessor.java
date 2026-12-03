package com.example.examplemod.mixin;

import net.minecraft.core.SectionPos;
import net.minecraft.network.protocol.game.ClientboundSectionBlocksUpdatePacket;
import net.minecraft.world.level.block.state.BlockState;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value = ClientboundSectionBlocksUpdatePacket.class, remap = false)
@SuppressWarnings("java:S100")
public interface ClientboundSectionBlocksUpdatePacketAccessor {

    @Accessor(value = "sectionPos", remap = false)
    SectionPos containerguard$getSectionPos();

    @Accessor(value = "positions", remap = false)
    short[] containerguard$getPositions();

    @Accessor(value = "states", remap = false)
    BlockState[] containerguard$getStates();
}