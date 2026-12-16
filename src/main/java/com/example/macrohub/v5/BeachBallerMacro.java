package com.example.macrohub.v5;

import com.example.ghostbot.Keys;
import com.example.macrohub.MH;
import com.example.macrohub.MacroBase;
import com.example.macrohub.Setting;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.decoration.ArmorStandEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.Vec3d;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * V5's Beachballer: throws a Bouncy Beach Ball, keeps under it (sneaking) for 40 bounces, walks back
 * to where you started and throws the next one. Ported from V5 (https://github.com/V5-Client/V5,
 * GPL-3.0): {@code modules/other/BeachBaller.js} (without the trajectory drawing).
 */
public class BeachBallerMacro extends MacroBase {

    private static final String SMALL = "ewogICJ0aW1lc3RhbXAiIDogMTczNjQyNzQ4ODAwNCwKICAicHJvZmlsZUlkIiA6ICIzN2JhNjRkYzkxOTg0OGI4YjZhNDdiYTg0ZDgwNDM3MCIs";
    private static final String LARGE = "eyJ0aW1lc3RhbXAiOjE1ODY2NjcxNjgzNzksInByb2ZpbGVJZCI6ImJlY2RkYjI4YTJjODQ5YjRhOWIwOTIyYTU4MDUxNDIwIiwicHJvZmlsZU5hbWUiOiJTdFR2Iiwi";
    private static final String SMALL_HASH = "2adf9d71367cd6e505fb48caaa5acdcdff2a09f66c488daf04d045ee0bf528e1";
    private static final String LARGE_HASH = "299ea120bd83d0c81a3c4627f5bce1b12fb03bcb57779c63dcc77e3f4ae8a793";

    private String st = "place";
    private Entity ball = null;
    private Vec3d lastBall = null;
    private Vec3d start;
    private int bounces = 0, counter = 0, done = 0;
    private long bounceAt = 0;
    private boolean activeRun = false;

    public BeachBallerMacro() {
        super("v5beachball", "Beachballer", "Other", "V5's Beachballer: bounces Bouncy Beach Balls 40 times each, then throws the next. Stand where you want to throw from.");
    }

    @Override
    protected void addSettings(List<Setting> s) {
        s.add(toggle("shift", "Hold Shift", "Sneak while bouncing", true));
    }

    @Override
    protected void onStart(MinecraftClient c) {
        start = c.player.getEntityPos();
        set("place");
        ball = null;
        bounces = 0;
    }

    private void set(String s) {
        st = s;
        counter = 0;
        if (!s.equals("bounce")) activeRun = false;
        if (s.equals("return")) ball = null;
        lastBall = null;
    }

    @Override
    protected void onActionBar(String msg) {
        Matcher m = Pattern.compile("Bounces: (\\d{1,3})").matcher(msg);
        if (m.find()) {
            bounces = Integer.parseInt(m.group(1));
            bounceAt = System.currentTimeMillis();
        }
        if (System.currentTimeMillis() - bounceAt > 2000) bounces = 0;
    }

    @Override
    protected void onTick(MinecraftClient c, ClientPlayerEntity p, ClientWorld w) {
        status = st + " - " + bounces + "/40 - " + done + " done";
        switch (st) {
            case "bounce" -> {
                boolean has = ball != null && ball.isAlive();
                if (has && bounces > 0 && bounces <= 40) activeRun = true;
                if (bounces >= 40) {
                    if (has && activeRun && nowMs - bounceAt < 1500) {
                        done++;
                        set("return");
                    }
                    bounces = 0;
                    activeRun = false;
                    ball = null;
                    return;
                }
                if (has) {
                    counter = 0;
                    Vec3d now = ball.getEntityPos(), prev = lastBall == null ? now : lastBall;
                    lastBall = now;
                    double dx = now.x + (now.x - prev.x) * 3, dz = now.z + (now.z - prev.z) * 3;
                    sneak(c, b("shift"));
                    double flat = Math.hypot(dx - p.getX(), dz - p.getZ());
                    if (flat > 0.5) MH.walkStraight(c, p, new Vec3d(dx, p.getY(), dz), false);
                    if (flat < 0.2) Keys.stopMoving(c);
                } else if (++counter > 10) {
                    set("return");
                }
            }
            case "return" -> {
                sneak(c, false);
                if (p.getEntityPos().distanceTo(start) < 2) {
                    Keys.stopMoving(c);
                    MH.useItem(c);
                    set("place");
                    return;
                }
                MH.walkStraight(c, p, start, false);
            }
            case "place" -> {
                if (ball == null || !ball.isAlive()) {
                    ball = find(w, p);
                    if (ball != null) {
                        bounces = 0;
                        activeRun = false;
                        set("bounce");
                        return;
                    }
                }
                if (!MH.hold(p, "Bouncy Beach Ball")) {
                    quit(c, "no Bouncy Beach Balls in your hotbar.");
                    return;
                }
                if (++counter % 10 == 0) MH.useItem(c);
            }
            default -> set("place");
        }
    }

    private Entity find(ClientWorld w, ClientPlayerEntity p) {
        for (Entity e : w.getEntities()) {
            if (!(e instanceof ArmorStandEntity as) || e.distanceTo(p) > 10) continue;
            ItemStack head = as.getEquippedStack(EquipmentSlot.HEAD);
            if (head.isEmpty()) continue;
            Object prof = head.get(DataComponentTypes.PROFILE);
            String d = String.valueOf(prof);
            if (d.contains(SMALL) || d.contains(LARGE) || d.contains(SMALL_HASH) || d.contains(LARGE_HASH)) return e;
        }
        return null;
    }
}
