package com.example.stickykeys.mixin;

import com.example.stickykeys.Sticky;
import net.minecraft.client.MinecraftClient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * When you click into another app, Minecraft opens the pause menu ("pause on lost focus"), and an
 * open menu lets go of every key. While sticky keys are latched, skip that pause so they keep
 * working in the background. Pressing Esc yourself still opens the menu (the window is focused then).
 */
@Mixin(MinecraftClient.class)
public abstract class FocusPauseMixin {
    @Inject(method = "openGameMenu", at = @At("HEAD"), cancellable = true)
    private void stickykeys$noFocusPause(boolean pauseOnly, CallbackInfo ci) {
        if (Sticky.blockFocusPause()) ci.cancel();
    }
}
