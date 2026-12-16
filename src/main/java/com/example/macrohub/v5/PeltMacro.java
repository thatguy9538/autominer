package com.example.macrohub.v5;

import com.example.ghostbot.Keys;
import com.example.ghostbot.v5.V5Camera;
import com.example.macrohub.Failsafe;
import com.example.macrohub.MH;
import com.example.macrohub.MacroBase;
import com.example.macrohub.Setting;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.text.ClickEvent;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.hit.HitResult;
import net.minecraft.world.RaycastContext;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * V5's Pelt Macro + Pelt QOL: calls Trevor, accepts the hunt, walks to the area Trevor names, finds
 * the hunt animal and shoots it with your weapon, then calls Trevor again. Ported from V5
 * (https://github.com/V5-Client/V5, GPL-3.0): {@code modules/other/PeltMacro.js} and {@code PeltQOL.js}
 * (walking only - V5's AOTE packet routes and etherwarp pathfinder aren't included).
 */
public class PeltMacro extends MacroBase {

    private static final Map<String, int[][]> TARGETS = new HashMap<>();

    static {
        TARGETS.put("desert settlement", new int[][]{{164, 76, -375}, {196, 76, -369}});
        TARGETS.put("desert mountain", new int[][]{{241, 96, -411}, {259, 95, -533}});
        TARGETS.put("mushroom desert", new int[][]{{193, 66, -468}, {332, 101, -447}});
        TARGETS.put("mushroom gorge", new int[][]{{308, 52, -454}, {272, 55, -523}});
        TARGETS.put("glowing mushroom cave", new int[][]{{215, 42, -443}, {221, 40, -560}});
        TARGETS.put("oasis", new int[][]{{127, 64, -427}, {121, 75, -505}});
        TARGETS.put("overgrown mushroom cave", new int[][]{{242, 56, -401}, {284, 54, -379}});
    }

    private static final Set<String> NAMES = Set.of("Cow", "Pig", "Sheep", "Chicken", "Rabbit", "Horse", "Mooshroom", "Dinnerbone");
    private static final Set<Integer> HP = Set.of(100, 200, 500, 1000, 2000, 5000, 10000, 1024, 20000, 30000, 60000);

    private final List<int[]> goals = new ArrayList<>();
    private int pelts = 0, shots = 0, repositions = 0;
    private long lastShot = 0, mobSince = 0, repositionUntil = 0, callAt = 0, restartAt = 0, lastMobPath = 0;
    private int restartStep = 0;
    private Entity mob = null;
    private String phase = "call";

    public PeltMacro() {
        super("v5pelt", "Pelt Macro", "Foraging", "V5's Pelt Macro: does Trevor's hunts on the Farming Islands - calls Trevor, walks to the area, shoots the animal, repeats.");
        ClientReceiveMessageEvents.GAME.register((msg, overlay) -> {
            if (!on || overlay) return;
            String start = findStart(msg);
            if (start != null) MinecraftClient.getInstance().send(() -> MH.command(start));
        });
    }

    @Override
    protected void addSettings(List<Setting> s) {
        s.add(number("slot", "Weapon slot", "Hotbar slot to shoot with", 1, 9, 1, "", 1));
        s.add(number("timeout", "Mob kill timeout", "Restart the hunt after this long", 15, 40, 1, " s", 30));
        s.add(choice("call", "Call mode", "", List.of("/call", "Abiphone"), "/call"));
        s.add(toggle("rezar", "Rezar Abicase", "Shorter recall delay", false));
    }

    private static String findStart(Text t) {
        if (t.getStyle() != null && t.getStyle().getClickEvent() instanceof ClickEvent.RunCommand rc && rc.command().matches("(?i)^\\s*/chatprompt\\b.*\\byes\\s*$")) return rc.command();
        for (Text s : t.getSiblings()) {
            String f = findStart(s);
            if (f != null) return f;
        }
        return null;
    }

    @Override
    protected void onStart(MinecraftClient c) {
        goals.clear();
        mob = null;
        mobSince = 0;
        restartStep = 0;
        callTrevor(0);
    }

    private void callTrevor(long delayMs) {
        callAt = nowMs + delayMs;
        phase = "call";
    }

    @Override
    protected void onChat(MinecraftClient c, String msg) {
        String low = msg.toLowerCase(Locale.ROOT).trim();
        Matcher m = Pattern.compile("(?i)\\[npc\\]\\s*trevor:.*?near the (.+?)\\.\\s*$").matcher(msg.trim());
        if (m.find()) {
            int[][] g = TARGETS.get(m.group(1).trim().toLowerCase(Locale.ROOT));
            if (g != null) {
                goals.clear();
                for (int[] x : g) goals.add(x);
                phase = "hunt";
                mobSince = nowMs;
                stopWalking(c);
            }
        }
        Matcher pm = Pattern.compile("(?i)Killing the animal rewarded you ([\\d,]+) pelts?\\.").matcher(msg);
        if (pm.find()) pelts += (int) MH.num(pm.group(1));
        if (low.contains("killing the animal rewarded you") || low.contains("your mob died randomly, you are rewarded")) {
            resetMob(c);
            goals.clear();
            callTrevor(0);
            return;
        }
        if (low.contains("[npc] trevor: i couldn't locate any animals") || low.contains("[npc] trevor: i'm currently hunting! don't call again!")) {
            callTrevor(1000);
            return;
        }
        Matcher cd = Pattern.compile("\\[npc\\] trevor: try coming back in.*?(\\d+)\\s*s\\b").matcher(low);
        if (cd.find()) {
            long ticks = Math.max(Integer.parseInt(cd.group(1)) * 20L - 80, 0);
            if (b("rezar")) ticks = Math.max(0, ticks - 40);
            callTrevor(ticks * 50);
        }
    }

    private void resetMob(MinecraftClient c) {
        stopWalking(c);
        V5Camera.stop();
        Keys.stopMoving(c);
        c.options.jumpKey.setPressed(false);
        mob = null;
        shots = repositions = 0;
        repositionUntil = 0;
        mobSince = 0;
    }

    private LivingEntity findMob(ClientWorld w) {
        for (Entity e : w.getEntities()) {
            if (!(e instanceof LivingEntity le) || !le.isAlive()) continue;
            if (!NAMES.contains(MH.strip(e.getName().getString()).trim())) continue;
            int max = Math.round(le.getMaxHealth());
            if (HP.contains(max) || (max % 2 == 0 && HP.contains(max / 2))) return le;
        }
        return null;
    }

    private boolean canSee(ClientPlayerEntity p, ClientWorld w, Entity e) {
        Box b = e.getBoundingBox().expand(0.25);
        double[] off = {0, 0.5, 1};
        for (double ox : off) for (double oy : off) for (double oz : off) {
            Vec3d pt = new Vec3d(b.minX + (b.maxX - b.minX) * ox, b.minY + (b.maxY - b.minY) * oy, b.minZ + (b.maxZ - b.minZ) * oz);
            HitResult hit = w.raycast(new RaycastContext(p.getEyePos(), pt, RaycastContext.ShapeType.COLLIDER, RaycastContext.FluidHandling.NONE, p));
            if (hit.getType() == HitResult.Type.MISS) return true;
        }
        return false;
    }

    private void restart(MinecraftClient c) {
        resetMob(c);
        goals.clear();
        phase = "restart";
        restartStep = 0;
        restartAt = nowMs + 6000;
    }

    @Override
    protected void onTick(MinecraftClient c, ClientPlayerEntity p, ClientWorld w) {
        status = phase + " - " + pelts + " pelts";
        switch (phase) {
            case "call" -> {
                if (nowMs < callAt) return;
                if (s("call").equals("Abiphone")) {
                    if (!MH.hold(p, "Abiphone")) {
                        MH.command("call trevor");
                        phase = "wait";
                        return;
                    }
                    MH.useItem(c);
                    phase = "abiphone";
                    callAt = nowMs + 500;
                } else {
                    MH.command("call trevor");
                    phase = "wait";
                }
            }
            case "abiphone" -> {
                if (nowMs < callAt) return;
                int s = MH.findSlot("Trevor", false);
                if (MH.menuTitle().contains("Abiphone") && s >= 0) {
                    MH.click(s);
                    phase = "wait";
                } else if (nowMs - callAt > 3000) phase = "wait";
            }
            case "wait" -> {
                LivingEntity m = findMob(w);
                if (m != null) {
                    phase = "hunt";
                    mobSince = nowMs;
                }
            }
            case "hunt" -> hunt(c, p, w);
            case "restart" -> {
                if (nowMs < restartAt) return;
                if (restartStep == 0) {
                    Failsafe.expectTeleport(10000);
                    MH.command(MH.area().isEmpty() ? "play skyblock" : "warp trapper");
                    restartStep = MH.area().isEmpty() ? 1 : 2;
                    restartAt = nowMs + (restartStep == 1 ? 6000 : 1500);
                } else if (restartStep == 1) {
                    Failsafe.expectTeleport(10000);
                    MH.command("warp trapper");
                    restartStep = 2;
                    restartAt = nowMs + 1500;
                } else callTrevor(0);
            }
            default -> phase = "call";
        }
    }

    private void hunt(MinecraftClient c, ClientPlayerEntity p, ClientWorld w) {
        if (!MH.area().contains("Farming Islands") && !MH.area().contains("Mushroom Desert")) {
            restart(c);
            return;
        }
        if (mobSince > 0 && nowMs - mobSince > i("timeout") * 1000L) {
            Failsafe.expectTeleport(10000);
            MH.command("warp hub");
            restart(c);
            return;
        }
        LivingEntity m = findMob(w);
        c.options.jumpKey.setPressed(m != null && repositions >= 5);
        if (m == null) {
            if (goals.isEmpty()) return;
            if (walker == null) {
                int[] g = goals.get(0);
                double bd = Double.MAX_VALUE;
                for (int[] x : goals) {
                    double d = p.getEntityPos().distanceTo(new Vec3d(x[0], x[1], x[2]));
                    if (d < bd) {
                        bd = d;
                        g = x;
                    }
                }
                status = "Walking to " + g[0] + " " + g[1] + " " + g[2];
                walkTo(new BlockPos(g[0], g[1], g[2]), 3);
            }
            if (!walking(c)) {
                int[] reached = null;
                double bd = Double.MAX_VALUE;
                for (int[] x : goals) {
                    double d = p.getEntityPos().distanceTo(new Vec3d(x[0], x[1], x[2]));
                    if (d < bd) {
                        bd = d;
                        reached = x;
                    }
                }
                goals.remove(reached);
            }
            return;
        }
        if (mob != m) {
            mob = m;
            shots = repositions = 0;
            repositionUntil = 0;
            stopWalking(c);
        }
        boolean repositioning = repositionUntil > nowMs;
        if (!repositioning && repositionUntil != 0) {
            repositionUntil = 0;
            shots = 0;
            stopWalking(c);
        }
        if (!repositioning && canSee(p, w, m)) {
            stopWalking(c);
            p.getInventory().setSelectedSlot(i("slot") - 1);
            Vec3d aim = m.getBoundingBox().getCenter();
            if (!V5Camera.tracking()) V5Camera.track(p, m);
            if (nowMs - lastShot >= 250 && MH.angleTo(p, aim) <= 5) {
                MH.useItem(c);
                lastShot = nowMs;
                if (++shots >= 3) {
                    repositions++;
                    repositionUntil = nowMs + 1000;
                    V5Camera.stop();
                    walkTo(m.getBlockPos(), 5);
                }
            }
            status = "Shooting " + MH.strip(m.getName().getString());
            return;
        }
        if (p.distanceTo(m) <= 5) return;
        if (walker == null && nowMs - lastMobPath > 100) {
            lastMobPath = nowMs;
            V5Camera.stop();
            walkTo(m.getBlockPos(), 5);
        }
        walking(c);
    }
}
