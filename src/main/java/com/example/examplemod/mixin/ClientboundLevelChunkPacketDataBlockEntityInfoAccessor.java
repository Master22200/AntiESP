package com.example.examplemod.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(
        targets =
                "net.minecraft.network.protocol.game.ClientboundLevelChunkPacketData$BlockEntityInfo"
)
@SuppressWarnings("java:S100")
public interface ClientboundLevelChunkPacketDataBlockEntityInfoAccessor {

    @Accessor("packedXZ")
    int containerguard$getPackedXZ();

    @Accessor("y")
    int containerguard$getY();
}