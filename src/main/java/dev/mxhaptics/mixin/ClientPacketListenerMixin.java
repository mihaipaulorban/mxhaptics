package dev.mxhaptics.mixin;

import dev.mxhaptics.events.TickObservers;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientPacketListener.class)
public abstract class ClientPacketListenerMixin {

    @Inject(method = "handleSoundEvent", at = @At("TAIL"))
    private void mxhaptics$afterSound(ClientboundSoundPacket packet, CallbackInfo ci) {
        TickObservers.onSound(packet);
    }
}
