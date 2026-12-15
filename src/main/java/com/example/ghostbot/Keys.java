package com.example.ghostbot;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.option.GameOptions;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.util.math.MathHelper;

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Random;

/**
 * All of the bot's movement keys go through here (1.3.0).
 *
 * <p><b>Moving in a direction, not just forward.</b> {@link #move} takes the direction you want to
 * go in the world and presses the W/A/S/D combination that goes closest to it for where the camera
 * points right now, like a player who strafes towards something while still turning to it. W+A
 * goes 45° left of the camera, A alone 90° left, and so on. Sprint only works with W held and
 * pointing near the way you're going. 1.3.2: no walking sideways-backwards (it waits for the camera
 * instead), S only for straight back, and 12° of hysteresis so keys don't flicker while turning.
 *
 * <p><b>Human key timing.</b> A person doesn't press or let go of a key the instant they decide to:
 * each change of a key waits 0, 1 or 2 ticks (mostly 0–1, presses a bit slower than releases), and
 * a key that was just pressed is held at least 2 ticks, so there's no frame-perfect flicker.
 * {@link #releaseAll} (stopping the bot, failsafes) lets go of everything at once.
 */
public final class Keys {

    private Keys() {
    }

    private static final Random RNG = new Random();

    private static final class State {
        boolean want, applied;
        int changeAt;            // tick when `want` gets applied
        int pressedAt;           // tick it was last pressed (for the minimum hold)
    }

    private static final Map<KeyBinding, State> STATES = new IdentityHashMap<>();
    /** The direction keys chosen last time (for the hysteresis in {@link #move}). */
    private static boolean forward, left, right, wasMoving;
    private static int now = 0;

    /** Applies key changes whose delay is up. Called once per tick before the bot decides anything. */
    public static void tick(MinecraftClient client) {
        now++;
        for (Map.Entry<KeyBinding, State> e : STATES.entrySet()) apply(e.getKey(), e.getValue());
    }

    /** Wants this key down (true) or up (false); it changes after a short human delay. */
    public static void set(KeyBinding key, boolean down) {
        State s = STATES.computeIfAbsent(key, k -> new State());
        if (s.want != down) {
            s.want = down;
            s.changeAt = now + delay(down);
        }
        apply(key, s);
    }

    private static void apply(KeyBinding key, State s) {
        if (s.want == s.applied) return;
        if (now < s.changeAt) return;
        if (!s.want && now - s.pressedAt < 2) return;          // hold a fresh press at least 2 ticks
        s.applied = s.want;
        if (s.want) s.pressedAt = now;
        key.setPressed(s.want);
    }

    /** 0, 1 or 2 ticks: presses ~45/40/15 %, releases ~60/35/5 %. */
    private static int delay(boolean press) {
        double r = RNG.nextDouble();
        if (press) return r < 0.45 ? 0 : r < 0.85 ? 1 : 2;
        return r < 0.60 ? 0 : r < 0.95 ? 1 : 2;
    }

    /**
     * Moves toward world direction {@code yaw} (Minecraft yaw, degrees) with whichever of
     * W/A/S/D goes closest for the current camera; {@code Float.NaN} stands still.
     * Sprint is only pressed when it would really help (going forward, within 25° of the camera).
     */
    public static void move(MinecraftClient client, ClientPlayerEntity p, float yaw, boolean sprint, boolean jump) {
        GameOptions o = client.options;
        boolean f = false, b = false, l = false, r = false;
        float rel = 0;
        if (!Float.isNaN(yaw)) {
            rel = MathHelper.wrapDegrees(yaw - p.getYaw());           // 0 ahead, -90 left, +90 right
            float a = Math.abs(rel);
            // 1.3.2: never walk backwards or sideways-backwards toward something: when it's more
            // than ~100° away, stand and let the camera come round first
            if (a < (wasMoving ? 105f : 95f)) {
                // hysteresis: a key stays as it is until the angle is 12° past its boundary, so a
                // camera that's still turning doesn't make W/A/D flicker every tick
                float h = 12f;
                f = a < (forward ? 67.5f + h : 67.5f - h) || a < 45f;
                l = rel < (left ? -22.5f + h : -22.5f - h);
                r = rel > (right ? 22.5f - h : 22.5f + h);
                if (!f && !l && !r) f = true;
            } else if (a > 150f) {
                b = true;                                    // straight back (stepping away from a ghost you face)
            }
        }
        forward = f;
        left = l;
        right = r;
        wasMoving = f || l || r || b;
        set(o.forwardKey, f);
        set(o.backKey, b);
        set(o.leftKey, l);
        set(o.rightKey, r);
        set(o.sprintKey, sprint && f && Math.abs(rel) < 25f);
        set(o.jumpKey, jump);
    }

    /** Stop walking (with the usual small delays). */
    public static void stopMoving(MinecraftClient client) {
        move(client, client.player, Float.NaN, false, false);
    }

    /** Lets go of every movement key right now (bot stopped, failsafe, menu). */
    public static void releaseAll(MinecraftClient client) {
        GameOptions o = client.options;
        for (KeyBinding k : new KeyBinding[]{o.forwardKey, o.backKey, o.leftKey, o.rightKey, o.sprintKey, o.jumpKey}) {
            State s = STATES.computeIfAbsent(k, x -> new State());
            s.want = s.applied = false;
            k.setPressed(false);
        }
        KeyBinding.updatePressedStates();
    }

    /** Is the bot currently holding any movement key? */
    public static boolean anyDown() {
        for (State s : STATES.values()) if (s.applied) return true;
        return false;
    }
}
