package com.example.examplemod.mixin;

import java.util.List;

import net.minecraft.network.protocol.game.ClientboundLevelChunkPacketData;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value = ClientboundLevelChunkPacketData.class, remap = false)
public interface ClientboundLevelChunkPacketDataAccessor {

    @Mutable
    @Accessor(value = "buffer", remap = false)
    void setBuffer(byte[] buffer);

    @Accessor(value = "blockEntitiesData", remap = false)
    List<Object> getBlockEntitiesData();
}