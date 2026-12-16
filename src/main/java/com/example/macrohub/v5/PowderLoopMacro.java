package com.example.macrohub.v5;

import com.example.ghostbot.v5.V5Camera;
import com.example.macrohub.MH;
import com.example.macrohub.MacroBase;
import com.example.macrohub.Setting;
import net.minecraft.block.BlockState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

import java.util.List;

/**
 * V5 "Powder Macro": stand still, sneak and hold left click while the camera sweeps an oval loop
 * (hardstone around you breaks instantly with enough mining speed). When a treasure chest spawns
 * it turns to it, opens it, then returns to the loop.
 */
public class PowderLoopMacro extends MacroBase {

    private enum State { MINING, CHEST, RETURNING }

    private State state = State.MINING;
    private float pivotYaw, pivotPitch, savedYaw, savedPitch;
    private long start;
    private BlockPos chest = null;
    private long chestSince = 0;
    private int opened = 0;

    public PowderLoopMacro() {
        super("v5powderloop", "Powder Loop", "Mining", "V5's Powder Macro: stand in a hardstone spot, it sneaks and holds left "
                + "click while sweeping the camera in an oval loop, and opens treasure chests as they spawn.");
    }

    @Override
    protected void addSettings(List<Setting> s) {
        s.add(number("height", "Height (pitch)", "Vertical size of the loop", 1, 30, 1, "°", 8));
        s.add(number("width", "Width (yaw)", "Horizontal size of the loop", 1, 30, 1, "°", 12));
        s.add(number("speed", "Speed", "", 1, 20, 1, "", 4));
        s.add(number("compress", "Top compression", "How much flatter the top half is", 1, 10, 1, " /10", 4));
        s.add(number("maxPitch", "Max pitch", "Don't look further down than this (keeps the floor)", 45, 90, 1, "°", 75));
    }

    @Override
    protected void onStart(MinecraftClient c) {
        pivotYaw = c.player.getYaw();
        pivotPitch = c.player.getPitch();
        start = System.currentTimeMillis();
        state = State.MINING;
        opened = 0;
    }

    @Override
    protected void onChat(MinecraftClient c, String msg) {
        if (msg.contains("You uncovered a treasure") && state != State.CHEST && c.player != null) {
            savedYaw = c.player.getYaw();
            savedPitch = c.player.getPitch();
            chest = null;
            chestSince = nowMs;
            state = State.CHEST;
        }
        if (msg.contains("CHEST LOCKPICKED") || msg.contains("You have successfully picked")) {
            opened++;
            state = State.RETURNING;
        }
    }

    @Override
    protected void onTick(MinecraftClient c, ClientPlayerEntity p, ClientWorld w) {
        status = state.name().charAt(0) + state.name().substring(1).toLowerCase() + " (" + opened + " chests)";
        switch (state) {
            case MINING -> {
                holdAttack(c, true);
                sneak(c, true);
                double ang = (System.currentTimeMillis() - start) / 1000.0 * i("speed");
                double dp = Math.sin(ang) * i("height");
                if (dp < 0) dp *= i("compress") / 10.0;
                float yaw = (float) (pivotYaw + Math.cos(ang) * i("width"));
                float pitch = (float) Math.min(pivotPitch + dp, i("maxPitch"));
                V5Camera.lookAtAngles(p, yaw, pitch, 4f, null);
            }
            case CHEST -> {
                holdAttack(c, false);
                sneak(c, false);
                if (chest == null || !isChest(w.getBlockState(chest))) chest = findChest(p, w);
                if (chest == null) {
                    if (nowMs - chestSince > 4000) state = State.RETURNING;
                    return;
                }
                MH.aim(p, Vec3d.ofCenter(chest), 2f);
                if (MH.lookingAt(chest) && ticks % 4 == 0) MH.rightClick(c);
                if (nowMs - chestSince > 12000) state = State.RETURNING;
            }
            case RETURNING -> {
                float dy = MathHelper.wrapDegrees(savedYaw - p.getYaw()), dp = savedPitch - p.getPitch();
                V5Camera.lookAtAngles(p, p.getYaw() + dy, savedPitch, 2f, null);
                if (Math.hypot(dy, dp) < 2) {
                    // continue the loop from where we are
                    double ny = (p.getYaw() - pivotYaw) / Math.max(1, i("width")), np = (p.getPitch() - pivotPitch) / Math.max(1, i("height"));
                    start = System.currentTimeMillis() - (long) (Math.atan2(np, ny) / i("speed") * 1000);
                    state = State.MINING;
                }
            }
        }
    }

    private static boolean isChest(BlockState s) {
        return MH.blockId(s).contains("chest");
    }

    private static BlockPos findChest(ClientPlayerEntity p, ClientWorld w) {
        List<BlockPos> l = MH.blocks(w, p.getBlockPos(), 5, 4, PowderLoopMacro::isChest);
        return l.isEmpty() ? null : l.get(0);
    }
}
