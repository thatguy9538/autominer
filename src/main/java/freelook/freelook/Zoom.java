package freelook.freelook;

import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;

/**
 * Scroll-to-zoom while freelooking (added for this build).
 *
 * <p>Third person: scrolling changes how far the camera sits from you (1 to 30 blocks, normally 4).
 * First person: scrolling changes the field of view (zoom in like a spyglass, or out a little).
 * The scroll goes to the zoom instead of switching hotbar slots. The zoom eases towards its new
 * value so it glides instead of jumping, and resets every time you start freelooking.
 */
public final class Zoom {

    private Zoom() {
    }

    public static final float DEFAULT_DISTANCE = 4.0f;
    private static final float MIN_DISTANCE = 1.0f, MAX_DISTANCE = 30.0f;
    private static final float MIN_FOV_SCALE = 0.1f, MAX_FOV_SCALE = 1.3f;

    /** Camera distance multiplier (x the normal 4 blocks), target and eased value. */
    private static float distanceTarget = 1f, distance = 1f;
    /** Field of view multiplier, target and eased value. */
    private static float fovTarget = 1f, fov = 1f;
    private static long lastFrame = 0;

    /** Freelook just started: back to normal. */
    public static void reset() {
        distanceTarget = distance = 1f;
        fovTarget = fov = 1f;
    }

    /** Is the scroll wheel zooming right now (so it shouldn't change hotbar slots)? */
    public static boolean active() {
        Minecraft mc = Minecraft.getInstance();
        return FreeLookMod.isFreeLooking && FreeLookMod.config.isScrollZoom() && mc.screen == null && mc.player != null;
    }

    /** One scroll: positive = wheel up = zoom in. */
    public static void scroll(double amount) {
        if (amount == 0) return;
        float step = (float) Math.pow(0.88, amount);           // ~12% per notch, works with trackpads too
        if (Minecraft.getInstance().options.getCameraType() == CameraType.FIRST_PERSON) {
            fovTarget = Mth.clamp(fovTarget * step, MIN_FOV_SCALE, MAX_FOV_SCALE);
        } else {
            distanceTarget = Mth.clamp(distanceTarget * step,
                    MIN_DISTANCE / DEFAULT_DISTANCE, MAX_DISTANCE / DEFAULT_DISTANCE);
        }
    }

    private static void ease() {
        long now = System.nanoTime();
        float dt = lastFrame == 0 ? 0.016f : Math.min(0.1f, (now - lastFrame) / 1e9f);
        lastFrame = now;
        float k = 1f - (float) Math.exp(-dt * 14.0);           // reaches the target in ~0.2 s
        distance += (distanceTarget - distance) * k;
        fov += (fovTarget - fov) * k;
    }

    /** Multiplier for the third-person camera distance (called once per frame by the camera). */
    public static float distanceMultiplier() {
        ease();
        return FreeLookMod.isFreeLooking ? distance : 1f;
    }

    /** Should the freelook camera ignore blocks between it and you? */
    public static boolean throughBlocks() {
        return FreeLookMod.isFreeLooking && FreeLookMod.config.isThroughBlocks();
    }

    /** Multiplier for the field of view in first person. */
    public static float fovMultiplier() {
        return FreeLookMod.isFreeLooking && Minecraft.getInstance().options.getCameraType() == CameraType.FIRST_PERSON ? fov : 1f;
    }
}
