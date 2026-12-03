package com.example.examplemod.mixin;

import com.example.examplemod.HiddenContainerMiningGuard;
import com.example.examplemod.HiddenOreMiningGuard;

import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.server.network.ServerGamePacketListenerImpl;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerGamePacketListenerImpl.class)
public class ServerGamePacketListenerImplMixin {

    @Inject(
            method =
                    "handlePlayerAction(Lnet/minecraft/network/protocol/game/ServerboundPlayerActionPacket;)V",
            at = @At("HEAD"),
            cancellable = true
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

        if (HiddenContainerMiningGuard.isHiddenContainer(
                listener.player,
                packet.getPos()
        )) {
            // Hidden containers are never mined through direct action packets.
            ci.cancel();
            return;
        }

        if (HiddenOreMiningGuard.isHiddenOre(
                listener.player,
                packet.getPos()
        )) {
            // The client may call the masked ore a stone/deepslate block,
            // but the authoritative server state is still the real ore.
            ci.cancel();
            HiddenOreMiningGuard.resendPersonalizedState(
                    listener.player,
                    packet.getPos()
            );
        }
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