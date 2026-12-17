package com.example.macrohub.mixin;

import com.example.macrohub.PacketHooks;
import net.minecraft.client.network.ClientPlayNetworkHandler;
import net.minecraft.network.packet.s2c.play.ParticleS2CPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientPlayNetworkHandler.class)
public abstract class ParticleHookMixin {
    @Inject(method = "onParticle", at = @At("TAIL"))
    private void macrohub$onParticle(ParticleS2CPacket packet, CallbackInfo ci) {
        PacketHooks.particle(packet.getParameters(), packet.getX(), packet.getY(), packet.getZ());
        if (packet.getCount() == 1 && packet.getOffsetX() == 0 && packet.getOffsetY() == 0 && packet.getOffsetZ() == 0 && packet.getSpeed() == 0) {
            PacketHooks.pointParticle(packet.getParameters(), packet.getX(), packet.getY(), packet.getZ());
        }
    }
}
