package com.example.examplemod.mixin;

import com.example.examplemod.CreateContraptionIntegration;

import net.minecraft.world.level.Level;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(
        targets = "com.simibubi.create.content.contraptions.Contraption",
        remap = false
)
public abstract class CreateContraptionMixin {

    @Inject(
            method = "addBlocksToWorld",
            at = @At("TAIL"),
            require = 1,
            remap = false
    )
    private void antiespOnCreateDisassembled(
            Level level,
            @Coerce Object transform,
            CallbackInfo ci
    ) {
        CreateContraptionIntegration.onDisassembled(
                this,
                level,
                transform
        );
    }
}
