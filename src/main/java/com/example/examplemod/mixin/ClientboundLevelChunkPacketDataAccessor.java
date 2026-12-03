package com.example.examplemod.mixin;

import java.util.List;

import net.minecraft.network.protocol.game.ClientboundLevelChunkPacketData;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(ClientboundLevelChunkPacketData.class)
public interface ClientboundLevelChunkPacketDataAccessor {

    @Mutable
    @Accessor("buffer")
    void setBuffer(byte[] buffer);

    @Accessor("blockEntitiesData")
    List<Object> getBlockEntitiesData();
}