package com.example.macrohub.v5;

import com.example.macrohub.Hub;
import com.example.macrohub.MacroBase;
import com.example.macrohub.Setting;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.option.Perspective;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import org.lwjgl.glfw.GLFW;

import java.util.List;
import java.util.Optional;

/**
 * V5's Freelook and Freecam (https://github.com/V5-Client/V5, GPL-3.0, modules/other/Freelook.js and
 * Freecam.js). The camera state lives here; the camera, mouse and movement mixins read it.
 */
public final class FreeCamera {

    private FreeCamera() {
    }

    public static boolean freelook = false, freecam = false;
    public static float camYaw, camPitch;
    public static Vec3d camPos = null;
    static double speed = 0.4;
    private static Vec3d vel = Vec3d.ZERO;
    private static long lastFrame = 0;
    private static Perspective saved = null;
    static PlayerEntity possessed = null;

    /** Mouse movement while active turns the camera, not the player. */
    public static boolean active() {
        return freelook || freecam;
    }

    public static void mouse(double dx, double dy) {
        if (possessed != null) return;
        camYaw += (float) dx * 0.15f;
        camPitch = MathHelper.clamp(camPitch + (float) dy * 0.15f, -90, 90);
    }

    static void begin(MinecraftClient c) {
        ClientPlayerEntity p = c.player;
        camYaw = MathHelper.wrapDegrees(p.getYaw());
        camPitch = p.getPitch();
        if (saved == null) saved = c.options.getPerspective();
        c.options.setPerspective(Perspective.THIRD_PERSON_BACK);
    }

    static void end(MinecraftClient c) {
        if (saved != null) c.options.setPerspective(saved);
        saved = null;
        camPos = null;
        possessed = null;
        vel = Vec3d.ZERO;
    }

    private static boolean down(MinecraftClient c, KeyBinding k) {
        if (c.currentScreen != null) return false;
        int code = KeyBindingHelper.getBoundKeyOf(k).getCode();
        return code > 0 && GLFW.glfwGetKey(c.getWindow().getHandle(), code) == GLFW.GLFW_PRESS;
    }

    /** Freecam position for this frame (called from the camera mixin). */
    public static Vec3d framePos(MinecraftClient c, float tickDelta) {
        if (possessed != null) {
            if (possessed.isRemoved()) {
                possessed = null;
                Hub.say(c, "That player is no longer loaded.");
            } else {
                camYaw = possessed.getYaw(tickDelta);
                camPitch = possessed.getPitch(tickDelta);
                camPos = possessed.getCameraPosVec(tickDelta);
                return camPos;
            }
        }
        if (camPos == null) {
            Vec3d eye = c.player.getCameraPosVec(tickDelta);
            camPos = eye.subtract(dir(camYaw, camPitch).multiply(4.0));
            lastFrame = System.currentTimeMillis();
        }
        double yaw = Math.toRadians(camYaw), sin = Math.sin(yaw), cos = Math.cos(yaw);
        double mx = 0, my = 0, mz = 0;
        if (down(c, c.options.forwardKey)) {
            mx -= sin;
            mz += cos;
        }
        if (down(c, c.options.backKey)) {
            mx += sin;
            mz -= cos;
        }
        if (down(c, c.options.leftKey)) {
            mx += cos;
            mz += sin;
        }
        if (down(c, c.options.rightKey)) {
            mx -= cos;
            mz -= sin;
        }
        if (down(c, c.options.jumpKey)) my += 1;
        if (down(c, c.options.sneakKey)) my -= 1;
        double mag = Math.sqrt(mx * mx + my * my + mz * mz);
        boolean input = mag > 0;
        if (mag == 0) mag = 1;
        Vec3d target = input ? new Vec3d(mx / mag * speed, my / mag * speed, mz / mag * speed) : Vec3d.ZERO;
        long now = System.currentTimeMillis();
        double frames = Math.min(5, Math.max(0.1, (now - lastFrame) / 10.0));
        lastFrame = now;
        double smooth = 1 - Math.pow(input ? 0.65 : 0.88, frames);
        vel = vel.add(target.subtract(vel).multiply(smooth));
        if (vel.length() < 0.0005) vel = Vec3d.ZERO;
        camPos = camPos.add(vel.multiply(frames));
        return camPos;
    }

    static Vec3d dir(float yawDeg, float pitchDeg) {
        double y = Math.toRadians(yawDeg), p = Math.toRadians(pitchDeg), cp = Math.cos(p);
        return new Vec3d(-Math.sin(y) * cp, -Math.sin(p), Math.cos(y) * cp);
    }

    // ================================================================== macros (toggles in the hub)

    public static class Freelook extends MacroBase {
        public Freelook() {
            super("v5freelook", "Freelook", "Other", "V5's Freelook: look around with the mouse while your player keeps facing the same way (third person).");
        }

        @Override
        public boolean exclusive() {
            return false;
        }

        @Override
        protected boolean pauseInMenus() {
            return false;
        }

        @Override
        protected void addSettings(List<Setting> s) {
        }

        @Override
        protected void onStart(MinecraftClient c) {
            for (com.example.macrohub.Macro m : Hub.MACROS) if (m instanceof Freecam && m.running()) m.stop(c);
            begin(c);
            freelook = true;
        }

        @Override
        protected void onStop(MinecraftClient c) {
            freelook = false;
            end(c);
        }

        @Override
        protected void onTick(MinecraftClient c, ClientPlayerEntity p, ClientWorld w) {
            if (c.options.getPerspective() != Perspective.THIRD_PERSON_BACK) c.options.setPerspective(Perspective.THIRD_PERSON_BACK);
        }
    }

    public static class Freecam extends MacroBase {
        private boolean wasRight = false;

        public Freecam() {
            super("v5freecam", "Freecam", "Other", "V5's Freecam: fly the camera around (WASD, space, shift) while your player stays still. "
                    + "Right-click a player to spectate them, right-click again to let go.");
        }

        @Override
        public boolean exclusive() {
            return false;
        }

        @Override
        protected boolean pauseInMenus() {
            return false;
        }

        @Override
        protected void addSettings(List<Setting> s) {
            s.add(number("speed", "Move speed", "", 5, 30, 1, "", 10));
        }

        @Override
        protected void onStart(MinecraftClient c) {
            for (com.example.macrohub.Macro m : Hub.MACROS) if (m instanceof Freelook && m.running()) m.stop(c);
            begin(c);
            camPos = null;
            freecam = true;
            Hub.say(c, "Freecam on (right-click a player to spectate).");
        }

        @Override
        protected void onStop(MinecraftClient c) {
            freecam = false;
            end(c);
        }

        @Override
        protected void onTick(MinecraftClient c, ClientPlayerEntity p, ClientWorld w) {
            speed = i("speed") / 25.0;
            if (c.options.getPerspective() != Perspective.THIRD_PERSON_BACK && possessed == null) c.options.setPerspective(Perspective.THIRD_PERSON_BACK);
            boolean right = c.currentScreen == null && GLFW.glfwGetMouseButton(c.getWindow().getHandle(), GLFW.GLFW_MOUSE_BUTTON_RIGHT) == GLFW.GLFW_PRESS;
            if (right && !wasRight) {
                if (possessed != null) {
                    camPos = possessed.getEyePos();
                    possessed = null;
                    c.options.setPerspective(Perspective.THIRD_PERSON_BACK);
                    Hub.say(c, "Released spectating.");
                } else if (camPos != null) {
                    PlayerEntity t = underCrosshair(c, w, p);
                    if (t != null) {
                        possessed = t;
                        c.options.setPerspective(Perspective.FIRST_PERSON);
                        Hub.say(c, "Spectating " + t.getName().getString() + " (right-click to release).");
                    }
                }
            }
            wasRight = right;
        }

        private PlayerEntity underCrosshair(MinecraftClient c, ClientWorld w, ClientPlayerEntity self) {
            Vec3d end = camPos.add(dir(camYaw, camPitch).multiply(128));
            PlayerEntity best = null;
            double bd = Double.MAX_VALUE;
            for (PlayerEntity pl : w.getPlayers()) {
                if (pl == self) continue;
                Box b = pl.getBoundingBox().expand(0.15);
                Optional<Vec3d> hit = b.raycast(camPos, end);
                if (hit.isEmpty()) continue;
                double d = camPos.squaredDistanceTo(hit.get());
                if (d < bd) {
                    bd = d;
                    best = pl;
                }
            }
            return best;
        }
    }
}
