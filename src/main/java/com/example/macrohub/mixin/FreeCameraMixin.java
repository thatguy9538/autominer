package com.example.macrohub.mixin;

import com.example.macrohub.v5.FreeCamera;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.Camera;
import net.minecraft.entity.Entity;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.BlockView;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** V5 Freelook / Freecam: the camera uses its own angles (and position for Freecam). */
@Mixin(Camera.class)
public abstract class FreeCameraMixin {
    @Shadow
    protected abstract void setRotation(float yaw, float pitch);

    @Shadow
    protected abstract void setPos(double x, double y, double z);

    @Shadow
    protected abstract void moveBy(float f, float g, float h);

    @Shadow
    protected abstract float clipToSpace(float f);

    @Inject(method = "update", at = @At("TAIL"))
    private void macrohub$free(BlockView area, Entity focused, boolean thirdPerson, boolean inverseView, float tickDelta, CallbackInfo ci) {
        if (FreeCamera.freecam) {
            Vec3d p = FreeCamera.framePos(MinecraftClient.getInstance(), tickDelta);
            setRotation(FreeCamera.camYaw, FreeCamera.camPitch);
            setPos(p.x, p.y, p.z);
        } else if (FreeCamera.freelook && focused != null) {
            Vec3d eye = focused.getCameraPosVec(tickDelta);
            setRotation(FreeCamera.camYaw, FreeCamera.camPitch);
            setPos(eye.x, eye.y, eye.z);
            moveBy(-clipToSpace(4.0f), 0, 0);
        }
    }
}
