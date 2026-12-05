package freelook.freelook.mixin;

import freelook.freelook.Zoom;
import net.minecraft.client.Camera;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** Third person: scale how far the camera sits behind (or in front of) you. */
@Mixin(Camera.class)
public abstract class CameraZoomMixin {
    @ModifyArg(method = "setup", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Camera;getMaxZoom(F)F"), index = 0)
    private float freelook$zoomDistance(float distance) {
        return distance * Zoom.distanceMultiplier();
    }
}
