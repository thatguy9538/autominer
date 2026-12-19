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
        // Precision Mining's marker: one (or a few) particles with little or no spread
        if (packet.getCount() <= 3 && Math.abs(packet.getOffsetX()) <= 0.15f && Math.abs(packet.getOffsetY()) <= 0.15f && Math.abs(packet.getOffsetZ()) <= 0.15f) {
            PacketHooks.pointParticle(packet.getParameters(), packet.getX(), packet.getY(), packet.getZ());
        }
    }
}
