package com.example.macrohub;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

/**
 * Shared failsafes for Macro Hub's own macros (the merged bots keep their own): stop if you're
 * teleported 8+ blocks without the macro warping, if the camera is turned by something other than
 * the macro, or if you die. The macro tells it when it warps on purpose.
 */
public final class Failsafe {

    private Failsafe() {
    }

    private static Vec3d lastPos = null;
    private static float lastYaw = Float.NaN, lastPitch;
    private static float botYaw = 0, botPitch = 0;
    private static long warpGraceUntil = 0;

    public static void reset() {
        lastPos = null;
        lastYaw = Float.NaN;
        botYaw = botPitch = 0;
    }

    /** The macro is about to warp/teleport: don't count the jump for a few seconds. */
    public static void expectTeleport(long millis) {
        warpGraceUntil = System.currentTimeMillis() + millis;
    }

    /** The macro turned the camera itself (V5 camera reports here too). */
    public static void botTurned(float dYaw, float dPitch) {
        botYaw += dYaw;
        botPitch += dPitch;
    }

    /** Returns a reason to stop, or null. Call once per tick while a Hub macro runs. */
    public static String check(ClientPlayerEntity p) {
        Vec3d pos = new Vec3d(p.getX(), p.getY(), p.getZ());
        String why = null;
        if (p.isDead() || p.getHealth() <= 0) why = "you died";
        else if (lastPos != null && pos.distanceTo(lastPos) > 8 && System.currentTimeMillis() > warpGraceUntil) {
            why = "you were teleported " + Math.round(pos.distanceTo(lastPos)) + " blocks";
        } else if (Hub.cameraFailsafe && !Float.isNaN(lastYaw) && (Math.abs(MathHelper.wrapDegrees(p.getYaw() - lastYaw - botYaw)) > 60
                || Math.abs(p.getPitch() - lastPitch - botPitch) > 45)) {
            why = "your camera was turned by something else";
        }
        lastPos = pos;
        lastYaw = p.getYaw();
        lastPitch = p.getPitch();
        botYaw = botPitch = 0;
        if (why != null) p.playSound(SoundEvents.BLOCK_ANVIL_LAND, 1f, 1f);
        return why;
    }

    public static MinecraftClient mc() {
        return MinecraftClient.getInstance();
    }
}
