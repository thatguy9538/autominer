package freelook.freelook.mixin;

import freelook.freelook.Zoom;
import net.minecraft.client.MouseHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** While freelooking, the scroll wheel zooms instead of switching hotbar slots. */
@Mixin(MouseHandler.class)
public abstract class MouseHandlerMixin {
    @Inject(method = "onScroll", at = @At("HEAD"), cancellable = true)
    private void freelook$scrollZoom(long window, double xOffset, double yOffset, CallbackInfo ci) {
        if (!Zoom.active()) return;
        Zoom.scroll(yOffset);
        ci.cancel();
    }
}
