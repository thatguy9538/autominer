package freelook.freelook.mixin;

import freelook.freelook.Zoom;
import net.minecraft.client.Camera;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Third person: scale how far the camera sits behind (or in front of) you, optionally through blocks. */
@Mixin(Camera.class)
public abstract class CameraZoomMixin {
    @ModifyArg(method = "setup", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Camera;getMaxZoom(F)F"), index = 0)
    private float freelook$zoomDistance(float distance) {
        return distance * Zoom.distanceMultiplier();
    }

    /** "Through blocks": skip the check that pulls the camera in front of walls. */
    @Inject(method = "getMaxZoom", at = @At("HEAD"), cancellable = true)
    private void freelook$throughBlocks(float distance, CallbackInfoReturnable<Float> cir) {
        if (Zoom.throughBlocks()) cir.setReturnValue(distance);
    }
}
