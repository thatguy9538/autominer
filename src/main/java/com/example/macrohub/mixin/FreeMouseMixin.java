package com.example.macrohub.mixin;

import com.example.macrohub.v5.FreeCamera;
import net.minecraft.client.Mouse;
import net.minecraft.client.network.ClientPlayerEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** V5 Freelook / Freecam: your mouse turns the camera instead of the player (macros still turn the player). */
@Mixin(Mouse.class)
public abstract class FreeMouseMixin {
    @Redirect(method = "updateMouse", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/network/ClientPlayerEntity;changeLookDirection(DD)V"))
    private void macrohub$look(ClientPlayerEntity player, double dx, double dy) {
        if (FreeCamera.active()) FreeCamera.mouse(dx, dy);
        else player.changeLookDirection(dx, dy);
    }
}
