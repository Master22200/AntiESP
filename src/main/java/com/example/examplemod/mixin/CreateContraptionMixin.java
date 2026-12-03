package com.example.examplemod.mixin;

import com.example.examplemod.CreateContraptionIntegration;
import com.simibubi.create.content.contraptions.Contraption;
import com.simibubi.create.content.contraptions.StructureTransform;

import net.minecraft.world.level.Level;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(
        value = Contraption.class,
        remap = false
)
public abstract class CreateContraptionMixin {

    @Inject(
            method = "addBlocksToWorld",
            at = @At(value = "TAIL", remap = false),
            require = 1,
            remap = false
    )
    private void antiespOnCreateDisassembled(
            Level level,
            StructureTransform transform,
            CallbackInfo ci
    ) {
        CreateContraptionIntegration.onDisassembled(
                (Contraption) (Object) this,
                level,
                transform
        );
    }
}