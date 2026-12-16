package com.example.macrohub.v5;

import com.example.ghostbot.Keys;
import com.example.ghostbot.v5.V5Camera;
import com.example.macrohub.Failsafe;
import com.example.macrohub.MH;
import com.example.macrohub.MacroBase;
import com.example.macrohub.Setting;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.Entity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * V5's Sun Gecko macro: from Rift spawn, walks to the Eye teleporter, goes up the mountain to Oruo,
 * enters the Sun Gecko fight and kills it with Combat Bot (using Holy Ice when the arena fills with
 * terracotta); warps back to the Wizard Tower when Rift time is too low. Ported from V5
 * (https://github.com/V5-Client/V5, GPL-3.0): {@code modules/rift/SunGeckoMacro.js}.
 */
public class SunGeckoMacro extends MacroBase {

    private static final Object[][] POINTS = {{"Rift Spawn", -45, 121, 69}, {"Rift Spawn Exit", -45, 110, 69}, {"Eye Teleporter", -50, 104, 71},
            {"Mountain Top", 48, 168, 38}, {"Boss Path", 39, 86, 4}, {"Boss Enter", 38, 88, 23}, {"Boss Combat", -188, 17, 181.7}, {"Hub Tower", 44, 118, 93}};
    private static final Vec3d EYE = new Vec3d(-50, 104, 71), ORUO = new Vec3d(38.5, 89.02, 18.5), COMBAT = new Vec3d(-188, 17, 181.7);
    private static final Vec3d LADDER = new Vec3d(-43.5, 121, 72.5), EXIT = new Vec3d(-45, 110, 69);

    private final CombatBotMacro combat;
    private String st = "determine";
    private long waitUntil = 0, cooldown = 0, terracottaCd = 0;
    private boolean pathing = false;
    private int kills = 0;
    private long essence = 0;

    public SunGeckoMacro(CombatBotMacro combat) {
        super("v5sungecko", "Sun Gecko", "Rift", "V5's Sun Gecko macro: runs from Rift spawn to the Sun Gecko boss and kills it again and again (uses Combat Bot's settings). "
                + "Keep Holy Ice in your hotbar.");
        this.combat = combat;
    }

    @Override
    protected void addSettings(List<Setting> s) {
        s.add(number("minTime", "Minimum Rift time", "Warp to the Wizard Tower below this many seconds (your XP level)", 240, 600, 10, " s", 300));
    }

    @Override
    protected boolean pauseInMenus() {
        return false;
    }

    @Override
    protected void onStart(MinecraftClient c) {
        st = "determine";
        pathing = false;
        cooldown = terracottaCd = 0;
    }

    @Override
    protected void onStop(MinecraftClient c) {
        combat.stopWalking(c);
    }

    @Override
    protected void onChat(MinecraftClient c, String msg) {
        if (msg.contains("SUN GECKO DOWN!")) kills++;
        Matcher m = Pattern.compile("(?i)\\+([\\d,]+)\\s+Sun Gecko Essence").matcher(msg);
        if (m.find()) essence += (long) MH.num(m.group(1));
    }

    private void later(String next, int ticks) {
        st = "wait:" + next;
        waitUntil = nowMs + ticks * 50L;
    }

    private void path(Vec3d to) {
        if (pathing) return;
        walkTo(BlockPos.ofFloored(to), 2.0);
        pathing = true;
        st = "path";
    }

    @Override
    protected void onTick(MinecraftClient c, ClientPlayerEntity p, ClientWorld w) {
        status = st.replace("wait:", "") + " - " + kills + " kills, " + essence + " essence";
        if (st.startsWith("wait:")) {
            if (nowMs >= waitUntil) st = st.substring(5);
            return;
        }
        switch (st) {
            case "path" -> {
                if (walking(c)) return;
                pathing = false;
                later("determine", 5);
            }
            case "determine" -> determine(c, p, w);
            case "combat" -> fight(c, p, w);
            default -> st = "determine";
        }
    }

    private String nearest(ClientPlayerEntity p) {
        String best = null;
        double bd = Double.MAX_VALUE;
        for (Object[] pt : POINTS) {
            double d = p.getEntityPos().distanceTo(new Vec3d(((Number) pt[1]).doubleValue(), ((Number) pt[2]).doubleValue(), ((Number) pt[3]).doubleValue()));
            if (d < bd) {
                bd = d;
                best = (String) pt[0];
            }
        }
        return best;
    }

    private boolean clickMenu(String item) {
        if (MH.menu() == null) return false;
        int s = MH.findSlot(item, false);
        if (s < 0) return false;
        MH.click(s);
        cooldown = nowMs + 500;
        later("determine", 10);
        return true;
    }

    private Entity entityNear(ClientWorld w, String name, Vec3d at) {
        Entity best = null;
        double bd = 6;
        for (Entity e : w.getEntities()) {
            if (!MH.label(e).equals(name) && !MH.strip(e.getName().getString()).trim().equals(name)) continue;
            double d = e.getEntityPos().distanceTo(at);
            if (d < bd) {
                bd = d;
                best = e;
            }
        }
        return best;
    }

    private void interact(MinecraftClient c, ClientPlayerEntity p, ClientWorld w, String name, Vec3d at, boolean left) {
        if (V5Camera.turning() || nowMs < cooldown) return;
        Entity e = entityNear(w, name, at);
        Vec3d aim = e != null ? e.getBoundingBox().getCenter() : at.add(0, 1, 0);
        float[] a = MH.angles(p.getEyePos(), aim);
        cooldown = nowMs + 3000;
        V5Camera.lookAtAngles(p, a[0], a[1], 1f, () -> {
            if (!on || !st.equals("determine")) return;
            if (left) MH.leftClick(c);
            else MH.rightClick(c);
            cooldown = System.currentTimeMillis() + 500;
            later("determine", 10);
        });
    }

    private void determine(MinecraftClient c, ClientPlayerEntity p, ClientWorld w) {
        switch (nearest(p)) {
            case "Rift Spawn" -> {
                if (p.getY() < 112) {
                    spawnExit(c, p);
                    return;
                }
                double d = Math.hypot(p.getX() - LADDER.x, p.getZ() - LADDER.z);
                if (d > 0.25) {
                    sneak(c, true);
                    c.options.sprintKey.setPressed(false);
                    MH.walkStraight(c, p, LADDER, false);
                    return;
                }
                Keys.stopMoving(c);
                sneak(c, false);
            }
            case "Rift Spawn Exit" -> spawnExit(c, p);
            case "Eye Teleporter" -> {
                if (MH.menu() != null) {
                    clickMenu("The 7th Sin");
                    return;
                }
                interact(c, p, w, "Zombie", EYE, true);
            }
            case "Mountain Top" -> path(new Vec3d(39, 86, 4));
            case "Boss Path" -> path(new Vec3d(38, 88, 19));
            case "Boss Enter" -> {
                if (p.experienceLevel < i("minTime")) {
                    if (nowMs < cooldown) return;
                    Failsafe.expectTeleport(5000);
                    MH.command("warp wizard");
                    cooldown = nowMs + 2000;
                    later("determine", 40);
                    return;
                }
                if (MH.menu() != null) {
                    if (clickMenu("Enter...")) Failsafe.expectTeleport(5000);
                    return;
                }
                interact(c, p, w, "Oruo The Almighty", ORUO, false);
            }
            case "Boss Combat" -> {
                st = "combat";
                c.options.forwardKey.setPressed(true);
            }
            case "Hub Tower" -> path(new Vec3d(44, 118, 97));
            default -> {
            }
        }
    }

    private void spawnExit(MinecraftClient c, ClientPlayerEntity p) {
        V5Camera.stop();
        if (p.getEntityPos().distanceTo(EXIT) > 1) {
            sneak(c, false);
            c.options.sprintKey.setPressed(false);
            MH.walkStraight(c, p, EXIT, false);
            return;
        }
        Keys.releaseAll(c);
        path(EYE);
    }

    private void fight(MinecraftClient c, ClientPlayerEntity p, ClientWorld w) {
        if (p.getEntityPos().distanceTo(COMBAT) > 100) {
            combat.stopWalking(c);
            Keys.releaseAll(c);
            st = "determine";
            return;
        }
        int terracotta = 0;
        for (BlockPos b : BlockPos.iterate(p.getBlockPos().add(-5, -5, -5), p.getBlockPos().add(5, 5, 5))) {
            if (w.getBlockState(b).isOf(Blocks.RED_TERRACOTTA)) terracotta++;
        }
        if (terracotta > 10 && nowMs >= terracottaCd) {
            MH.hold(p, "Holy Ice");
            MH.useItem(c);
            terracottaCd = nowMs + 5000;
        }
        combat.driveExternally(c, p, w, List.of("Sun Gecko"));
    }
}
