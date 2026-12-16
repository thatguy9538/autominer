package com.example.ghostbot.v5;

import com.example.ghostbot.GhostBotClient;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.Entity;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;

/**
 * V5's camera, ported to Java.
 *
 * <p>Two parts, both from V5 (https://github.com/V5-Client/V5, GPL-3.0, by the V5 contributors):
 * <ul>
 *   <li>{@code utils/player/RotationGCD.js}: every rotation is rounded to whole steps of your mouse
 *       sensitivity ({@code (s·0.6+0.2)³·1.2} degrees), like real mouse movement, re-synced to the
 *       actual camera if something else moved it;</li>
 *   <li>{@code utils/player/Rotations.js} ({@code RotationController}): tracks an entity every frame.
 *       Each frame turns {@code (speed·√(min(dist/60, 1))·warmup + 10)·dt} degrees toward the aim
 *       point, where warmup ramps 0→1 over the first quarter second; "non-linear" mode adds a
 *       sideways arc of {@code 0.18·startDistance·sin(πp)·(1−p)} in a random direction, so turns
 *       curve like a hand rather than running straight. Aim point: middle of the hitbox, 85% up
 *       (50% for mobs taller than 2.5 blocks).</li>
 * </ul>
 * Speed is Ghost Bot's turn speed (V5's default is also 400°/s).
 */
public final class V5Camera {

    private V5Camera() {
    }

    // ---- RotationGCD.js

    private static float lastYaw, lastPitch;
    private static boolean initialized = false;
    private static long lastApplyAt = 0;

    public static float gcd() {
        double s = MinecraftClient.getInstance().options.getMouseSensitivity().getValue();
        double scaled = s * 0.6 + 0.2;
        return (float) (scaled * scaled * scaled * 1.2);
    }

    static float angleDiff(float a, float b) {
        return MathHelper.wrapDegrees(a - b);
    }

    public static void syncFromPlayer(ClientPlayerEntity p) {
        lastYaw = p.getYaw();
        lastPitch = MathHelper.clamp(p.getPitch(), -90, 90);
        initialized = true;
    }

    private static void resyncIfDrifted(ClientPlayerEntity p, float gcd) {
        float y = p.getYaw(), pi = p.getPitch();
        if (Math.abs(angleDiff(lastYaw, y)) > gcd * 2 || Math.abs(y - lastYaw) > 180 || Math.abs(pi - lastPitch) > gcd * 2) {
            lastYaw = y;
            lastPitch = pi;
        }
    }

    /** Current rotation as V5 tracks it. */
    public static float[] current(ClientPlayerEntity p) {
        if (initialized) resyncIfDrifted(p, gcd());
        return new float[]{initialized ? lastYaw : p.getYaw(), initialized ? lastPitch : p.getPitch()};
    }

    private static float applyGcd(float delta, float previous, float gcd, Float min, Float max) {
        if (!Float.isFinite(delta) || gcd <= 0) return previous;
        float r = previous + Math.round(delta / gcd) * gcd;
        if (max != null && r > max) r -= gcd;
        if (min != null && r < min) r += gcd;
        return r;
    }

    /** Turns the camera to (yaw, pitch), rounded to sensitivity steps. */
    public static void apply(ClientPlayerEntity p, float yaw, float pitch) {
        if (!Float.isFinite(yaw) || !Float.isFinite(pitch)) return;
        long now = System.currentTimeMillis();
        float gcd = gcd();
        if (!initialized) syncFromPlayer(p);
        else if (now - lastApplyAt > 120) resyncIfDrifted(p, gcd);
        float beforeYaw = p.getYaw(), beforePitch = p.getPitch();
        lastYaw = applyGcd(angleDiff(yaw, lastYaw), lastYaw, gcd, null, null);
        lastPitch = applyGcd(MathHelper.clamp(pitch, -90, 90) - lastPitch, lastPitch, gcd, -90f, 90f);
        lastApplyAt = now;
        // through the mouse-look path (like Glide), so the frame-to-frame camera interpolation stays smooth
        float dYaw = lastYaw - beforeYaw, dPitch = lastPitch - beforePitch;
        p.changeLookDirection(dYaw / 0.15, dPitch / 0.15);
        GhostBotClient.botTurned(p.getYaw() - beforeYaw, p.getPitch() - beforePitch);
        com.example.macrohub.Failsafe.botTurned(p.getYaw() - beforeYaw, p.getPitch() - beforePitch);
    }

    // ---- Rotations.js (RotationController), entity tracking only

    private static final float ENTITY_PRECISION = 0.5f;
    private static final float DAMPING_DIST = 60f;

    private static Entity tracked = null;
    private static long lastTime = 0, startTime = 0, lastTrackCall = 0;
    private static float initialDistance = 0;
    private static double curveSeed = 0;
    /** "Non-linear (recommended)" in V5; false = "Linear". */
    public static boolean curved = true;

    // ---- angles mode (V5's lookAtAngles + onComplete), used by Macro Hub's farming/foraging
    private static float[] angleTarget = null;
    private static Runnable onDone = null;
    private static float speedMul = 1f;

    /** Turn to fixed angles (V5 rotation curve), then run {@code done} (may be null). */
    public static void lookAtAngles(ClientPlayerEntity p, float yaw, float pitch, float speedMultiplier, Runnable done) {
        tracked = null;
        angleTarget = new float[]{yaw, MathHelper.clamp(pitch, -90, 90)};
        onDone = done;
        speedMul = speedMultiplier;
        syncFromPlayer(p);
        resetTiming(0, 0);
        lastTrackCall = System.currentTimeMillis();
    }

    /** Is a turn to fixed angles still going? */
    public static boolean turning() {
        return angleTarget != null;
    }

    /** Keep looking at this entity (call every tick while fighting it). */
    public static void track(ClientPlayerEntity p, Entity e) {
        lastTrackCall = System.currentTimeMillis();
        if (e == tracked) return;
        angleTarget = null;
        onDone = null;
        speedMul = 1f;
        tracked = e;
        syncFromPlayer(p);
        resetTiming(0, 0);
    }

    public static boolean tracking() {
        return tracked != null;
    }

    public static void stop() {
        tracked = null;
        angleTarget = null;
        onDone = null;
        speedMul = 1f;
        lastTime = startTime = 0;
        initialDistance = 0;
    }

    private static void resetTiming(long now, float distance) {
        lastTime = now;
        startTime = now;
        initialDistance = distance;
        curveSeed = Math.random() * Math.PI * 2;
    }

    public static double[] aimPoint(Entity e) {
        Box b = e.getBoundingBox();
        double h = b.maxY - b.minY;
        double mult = h >= 2.5 ? 0.5 : 0.85;
        return new double[]{(b.minX + b.maxX) / 2, b.minY + h * mult, (b.minZ + b.maxZ) / 2};
    }

    /** Once per frame. Does nothing while the path walker steers the camera. */
    public static void frame() {
        if (tracked == null && angleTarget == null) return;
        MinecraftClient mc = MinecraftClient.getInstance();
        ClientPlayerEntity p = mc.player;
        long now = System.currentTimeMillis();
        if (p == null || (tracked != null && (tracked.isRemoved() || !tracked.isAlive() || now - lastTrackCall > 150))) {
            stop();
            return;
        }
        if (V5PathWalker.steering()) {
            lastTime = 0;
            return;
        }
        float tYaw, tPitch;
        if (tracked != null) {
            double[] a = aimPoint(tracked);
            double dx = a[0] - p.getX(), dy = a[1] - p.getEyeY(), dz = a[2] - p.getZ();
            tYaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
            tPitch = MathHelper.clamp((float) Math.toDegrees(Math.atan2(-dy, Math.hypot(dx, dz))), -90, 90);
        } else {
            tYaw = angleTarget[0];
            tPitch = angleTarget[1];
        }

        float[] cur = current(p);
        float targetYaw = cur[0] + angleDiff(tYaw, cur[0]);
        float deltaYaw = targetYaw - cur[0], deltaPitch = tPitch - cur[1];
        float distance = (float) Math.hypot(deltaYaw, deltaPitch);
        float precision = Math.max(tracked != null ? ENTITY_PRECISION : 0.1f, gcd() / (float) Math.sqrt(2));
        if (distance <= precision) {
            lastTime = now;
            if (tracked == null) {                       // angles reached: complete
                Runnable r = onDone;
                angleTarget = null;
                onDone = null;
                speedMul = 1f;
                if (r != null) r.run();
            }
            return;
        }
        if (lastTime == 0) {
            resetTiming(now, distance);
            return;
        }
        if (distance > initialDistance) initialDistance = distance;
        float dt = Math.max(0, (now - lastTime) / 1000f);
        lastTime = now;

        float timeAlive = startTime > 0 ? (now - startTime) / 1000f : 0;
        float warmup = tracked == null ? 1 : Math.min(timeAlive * 4, 1);
        float damping = Math.min(distance / DAMPING_DIST, 1);
        float speed = GhostBotClient.turnSpeed * speedMul * (com.example.macrohub.Hub.cameraSpeed / 100f) * (float) Math.sqrt(damping);
        float step = (speed * warmup + 10) * dt;
        float ratio = Math.min(distance, step) / distance;

        float cx = 0, cy = 0;
        if (curved) {
            float progress = initialDistance <= 0 ? 1 : MathHelper.clamp(1 - distance / initialDistance, 0, 1);
            float strength = (float) (initialDistance * 0.18 * Math.sin(progress * Math.PI) * (1 - progress));
            cx = (float) Math.cos(curveSeed) * strength;
            cy = (float) Math.sin(curveSeed) * strength;
        }
        float nextYaw = cur[0] + deltaYaw * ratio + cx * ratio;
        float nextPitch = MathHelper.clamp(cur[1] + deltaPitch * ratio + cy * ratio, -90, 90);
        apply(p, nextYaw, nextPitch);
    }
}
