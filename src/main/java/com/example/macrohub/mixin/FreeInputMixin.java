package com.example.macrohub.mixin;

import com.example.macrohub.v5.FreeCamera;
import net.minecraft.client.input.Input;
import net.minecraft.client.input.KeyboardInput;
import net.minecraft.util.PlayerInput;
import net.minecraft.util.math.Vec2f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** V5 Freecam: WASD moves the camera, so the player doesn't walk. */
@Mixin(KeyboardInput.class)
public abstract class FreeInputMixin extends Input {
    @Inject(method = "tick", at = @At("TAIL"))
    private void macrohub$freeze(CallbackInfo ci) {
        if (FreeCamera.freecam) {
            this.playerInput = PlayerInput.DEFAULT;
            this.movementVector = Vec2f.ZERO;
        }
    }
}
