package com.example.examplemod.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(
        targets =
                "net.minecraft.network.protocol.game.ClientboundLevelChunkPacketData$BlockEntityInfo",
        remap = false
)
@SuppressWarnings("java:S100")
public interface ClientboundLevelChunkPacketDataBlockEntityInfoAccessor {

    @Accessor(value = "packedXZ", remap = false)
    int containerguard$getPackedXZ();

    @Accessor(value = "y", remap = false)
    int containerguard$getY();
}