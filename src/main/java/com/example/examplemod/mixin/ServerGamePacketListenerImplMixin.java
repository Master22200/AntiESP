package com.example.examplemod.mixin;

import com.example.examplemod.HiddenContainerMiningGuard;

import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.server.network.ServerGamePacketListenerImpl;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = ServerGamePacketListenerImpl.class, remap = false)
public class ServerGamePacketListenerImplMixin {

    @Inject(
            method =
                    "handlePlayerAction(Lnet/minecraft/network/protocol/game/ServerboundPlayerActionPacket;)V",
            at = @At(value = "HEAD", remap = false),
            cancellable = true,
            remap = false
    )
    private void antiespBlockHiddenContainerMining(
            ServerboundPlayerActionPacket packet,
            CallbackInfo ci
    ) {
        ServerGamePacketListenerImpl listener =
                (ServerGamePacketListenerImpl) (Object) this;

        if (!isMiningAction(
                packet.getAction()
        )) {
            return;
        }

        if (!HiddenContainerMiningGuard.isHiddenContainer(
                listener.player,
                packet.getPos()
        )) {
            return;
        }

        /*
         * Block direct mining packets against a hidden container.
         *
         * This protects against clients that manually send
         * ServerboundPlayerActionPacket instead of relying on the
         * normal client interaction flow.
         */
        ci.cancel();
    }

    private static boolean isMiningAction(
            ServerboundPlayerActionPacket.Action action
    ) {
        return action
                == ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK
                || action
                == ServerboundPlayerActionPacket.Action.STOP_DESTROY_BLOCK
                || action
                == ServerboundPlayerActionPacket.Action.ABORT_DESTROY_BLOCK;
    }
}