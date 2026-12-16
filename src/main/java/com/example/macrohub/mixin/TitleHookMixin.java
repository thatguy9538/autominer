package com.example.macrohub.mixin;

import com.example.macrohub.MH;
import com.example.macrohub.PacketHooks;
import net.minecraft.client.network.ClientPlayNetworkHandler;
import net.minecraft.network.packet.s2c.play.SubtitleS2CPacket;
import net.minecraft.network.packet.s2c.play.TitleS2CPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientPlayNetworkHandler.class)
public abstract class TitleHookMixin {
    @Inject(method = "onSubtitle", at = @At("TAIL"))
    private void macrohub$subtitle(SubtitleS2CPacket packet, CallbackInfo ci) {
        PacketHooks.title(MH.strip(packet.text().getString()));
    }

    @Inject(method = "onTitle", at = @At("TAIL"))
    private void macrohub$title(TitleS2CPacket packet, CallbackInfo ci) {
        PacketHooks.title(MH.strip(packet.text().getString()));
    }
}
