package com.example.examplemod.mixin;

import net.minecraft.core.SectionPos;
import net.minecraft.network.protocol.game.ClientboundSectionBlocksUpdatePacket;
import net.minecraft.world.level.block.state.BlockState;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(ClientboundSectionBlocksUpdatePacket.class)
@SuppressWarnings("java:S100")
public interface ClientboundSectionBlocksUpdatePacketAccessor {

    @Accessor("sectionPos")
    SectionPos containerguard$getSectionPos();

    @Accessor("positions")
    short[] containerguard$getPositions();

    @Accessor("states")
    BlockState[] containerguard$getStates();
}