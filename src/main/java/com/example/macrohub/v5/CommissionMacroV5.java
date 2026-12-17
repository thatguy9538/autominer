package com.example.macrohub.v5;

import com.example.ghostbot.Keys;
import com.example.ghostbot.v5.V5Camera;
import com.example.macrohub.BlockMiner;
import com.example.macrohub.Failsafe;
import com.example.macrohub.Hub;
import com.example.macrohub.MH;
import com.example.macrohub.MacroBase;
import com.example.macrohub.Setting;
import com.example.macrohub.Travel;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * V5's Commission Macro: reads your Dwarven Mines commissions from the tab list, picks the cheapest
 * one it can do, travels to a vein for it (avoiding other players), mines with the Mining Bot or fights
 * with Combat Bot, sells junk at /trades when the inventory fills, and claims finished commissions
 * at an Emissary (or with a Royal Pigeon). Ported from V5 (https://github.com/V5-Client/V5, GPL-3.0):
 * {@code modules/mining/CommissionMacro.js} and {@code CommissionData.js}.
 */
public class CommissionMacroV5 extends MacroBase {

    private record Task(String[] names, String type, int cost, int[][] waypoints) {
    }

    private static final int[][] EMISSARIES = {{129, 194, 194}, {42, 134, 22}, {171, 149, 31}, {-73, 152, -11}, {-133, 173, -51}, {-38, 199, -132}, {58, 197, -9}};
    private static final String[] TRASH = {"Mithril", "Titanium", "Rune", "Glacite", "Goblin", "Cobblestone", "Stone"};
    private static final List<Task> DATA = new ArrayList<>();

    static {
        DATA.add(new Task(new String[]{"Royal Mines Titanium", "Royal Mines Mithril"}, "MINING", 5, new int[][]{{141, 151, 24}, {173, 149, 70}, {166, 148, 90}}));
        DATA.add(new Task(new String[]{"Cliffside Veins Mithril", "Cliffside Veins Titanium"}, "MINING", 10, new int[][]{{46, 134, 11}, {25, 128, 27}, {10, 127, 37}}));
        DATA.add(new Task(new String[]{"Upper Mines Titanium", "Upper Mines Mithril"}, "MINING", 15, new int[][]{{-113, 166, -75}, {-125, 170, -76}, {-78, 187, -74}}));
        DATA.add(new Task(new String[]{"Rampart's Quarry Titanium", "Rampart's Quarry Mithril"}, "MINING", 15, new int[][]{{-87, 146, -14}, {-118, 149, -31}, {-116, 149, -25}}));
        DATA.add(new Task(new String[]{"Lava Springs Mithril", "Lava Springs Titanium"}, "MINING", 20, new int[][]{{50, 197, -26}, {42, 197, -20}}));
        DATA.add(new Task(new String[]{"Titanium Miner", "Mithril Miner"}, "MINING", 12, null));
        DATA.add(new Task(new String[]{"Goblin Slayer"}, "SLAYER", 30, new int[][]{{-130, 145, 147}}));
        DATA.add(new Task(new String[]{"Glacite Walker Slayer", "Mines Slayer"}, "SLAYER", 25, new int[][]{{0, 127, 157}}));
        DATA.add(new Task(new String[]{"Treasure Hoarder Puncher"}, "SLAYER", 25, new int[][]{{-117, 204, -56}}));
    }

    private final MiningBotMacro miningBot;
    private final CombatBotMacro combat;
    private final BlockMiner miner = new BlockMiner();
    private String st = "choose", current = null, savedSt = null;
    private Task task = null;
    private Travel travel = null;
    private long pauseUntil = 0, areaCheck = 0, claimAt = 0;
    private int claimStep = 0, done = 0;
    private boolean emissaries = true;
    private int busyTries = 0;

    public CommissionMacroV5(MiningBotMacro miningBot, CombatBotMacro combat) {
        super("v5commissions", "Commission Macro", "Mining", "V5's Commission Macro: does Dwarven Mines commissions - mining (Mithril/Titanium), "
                + "Goblin / Glacite Walker / Treasure Hoarder slayers - and claims them at an Emissary or with a Royal Pigeon.");
        this.miningBot = miningBot;
        this.combat = combat;
    }

    @Override
    protected void addSettings(List<Setting> s) {
        s.add(number("weapon", "Goblin weapon slot", "Hotbar slot of your weapon (Goblin commissions skipped if it's empty)", 1, 9, 1, "", 1));
        s.add(number("avoid", "Player avoidance radius", "Skip veins with another player this close (0 = off)", 0, 30, 1, " blocks", 10));
        s.add(toggle("ether", "Use etherwarp", "Etherwarp to veins when you can see them (needs an AOTV)", true));
        s.add(new Setting.Info(() -> "Current: " + (current == null ? "-" : current) + "   done: " + done));
    }

    @Override
    protected boolean pauseInMenus() {
        return false;
    }

    @Override
    protected void onStart(MinecraftClient c) {
        if (MH.hotbar(c.player, "Drill", "Pickaxe", "Gauntlet") < 0) {
            quit(c, "no drill or pickaxe in your hotbar!");
            return;
        }
        emissaries = true;
        reset(c);
    }

    @Override
    protected void onStop(MinecraftClient c) {
        reset(c);
    }

    private void reset(MinecraftClient c) {
        st = "choose";
        task = null;
        current = null;
        savedSt = null;
        claimStep = 0;
        if (travel != null) travel.cancel(c);
        travel = null;
        miner.reset(c);
        combat.halt(c);
        c.options.attackKey.setPressed(false);
    }

    @Override
    protected void onChat(MinecraftClient c, String msg) {
        String up = msg.toUpperCase(Locale.ROOT);
        if (up.contains("COMMISSION COMPLETE") && !st.equals("claim")) {
            done++;
            miner.reset(c);
            combat.halt(c);
            if (travel != null) travel.cancel(c);
            travel = null;
            st = "claim";
            claimStep = 0;
        }
        if (msg.contains("Your inventory is full") || msg.contains("inventory is full")) {
            savedSt = st;
            st = "sell";
            miner.reset(c);
        }
    }

    // ---------------------------------------------------------------- commissions from tab

    private record Comm(String name, double progress) {
    }

    private List<Comm> read() {
        List<Comm> out = new ArrayList<>();
        boolean in = false;
        for (String l : MH.tab()) {
            String letters = l.replaceAll("[^A-Za-z]", "").toLowerCase(Locale.ROOT);
            if (letters.equals("commissions")) {
                in = true;
                continue;
            }
            if (!in) continue;
            if (l.isBlank() || !l.contains(":")) {
                if (out.isEmpty() && !l.isBlank()) continue;
                break;
            }
            int i = l.lastIndexOf(':');
            String n = l.substring(0, i).trim(), v = l.substring(i + 1).trim();
            double prog = 0;
            if (v.contains("DONE")) prog = 1;
            else {
                Matcher m = Pattern.compile("([\\d.]+)%").matcher(v);
                if (m.find()) prog = Double.parseDouble(m.group(1)) / 100.0;
            }
            out.add(new Comm(n, prog));
        }
        return out;
    }

    private boolean anyDone() {
        for (Comm cm : read()) if (cm.progress >= 1 && data(cm.name) != null) return true;
        return false;
    }

    private static Task data(String name) {
        for (Task t : DATA) for (String n : t.names) if (n.equals(name)) return t;
        return null;
    }

    private static int[][] waypoints(Task t) {
        if (t.waypoints != null) return t.waypoints;
        List<int[]> all = new ArrayList<>();
        for (Task d : DATA) if (d.type.equals("MINING") && d.waypoints != null) for (int[] w : d.waypoints) all.add(w);
        return all.toArray(new int[0][]);
    }

    private boolean hasWeapon(ClientPlayerEntity p) {
        String n = MH.name(p.getInventory().getStack(i("weapon") - 1));
        return !n.isEmpty() && !n.contains("Mithril") && !n.contains("Titanium");
    }

    private List<int[]> safe(ClientWorld w, ClientPlayerEntity p, int[][] wps) {
        List<int[]> out = new ArrayList<>();
        int r = i("avoid");
        for (int[] wp : wps) {
            boolean bad = false;
            if (r > 0) {
                for (Entity e : w.getEntities()) {
                    if (e == p) continue;
                    boolean player = e instanceof PlayerEntity && MH.realPlayer(e);
                    if (!player && !MH.label(e).contains("Crystal Sentry")) continue;
                    if (e.getEntityPos().distanceTo(new Vec3d(wp[0], wp[1], wp[2])) < r) bad = true;
                }
            }
            if (!bad) out.add(wp);
        }
        return out;
    }

    // ---------------------------------------------------------------- loop

    @Override
    protected void onTick(MinecraftClient c, ClientPlayerEntity p, ClientWorld w) {
        status = st + (current != null ? " - " + current : "") + " (" + done + " done)";
        if (nowMs < pauseUntil) return;
        if ((st.equals("mining") || st.equals("slayer") || st.equals("travel")) && ticks % 20 == 0 && anyDone()) {
            Hub.say(c, "Commission done - turning it in.");
            miner.reset(c);
            combat.halt(c);
            c.options.attackKey.setPressed(false);
            if (travel != null) travel.cancel(c);
            travel = null;
            done++;
            st = "claim";
            claimStep = 0;
            return;
        }
        switch (st) {
            case "choose" -> choose(c, p, w);
            case "travel" -> {
                if (travel == null) {
                    st = "choose";
                    return;
                }
                Travel.Result r = travel.tick(c);
                if (r == Travel.Result.WORKING) return;
                travel = null;
                if (r == Travel.Result.FAILED) {
                    Hub.say(c, "Couldn't reach " + current + ", retrying...");
                    st = "choose";
                    return;
                }
                if (task.type.equals("MINING")) startMining(c, p);
                else st = "slayer";
            }
            case "mining" -> {
                if (c.currentScreen != null) return;
                MH.hold(p, "Drill", "Pickaxe", "Gauntlet");
                if (!miner.tick(c, p, w)) {
                    // vein empty: move to another waypoint of the same commission
                    st = "choose";
                    pause(20);
                }
            }
            case "slayer" -> {
                String n = current;
                List<String> mobs = n.equals("Goblin Slayer") ? List.of("Goblin", "Weakling", "Knifethrower", "Fireslinger")
                        : n.equals("Treasure Hoarder Puncher") ? List.of("Treasure Hunter", "Treasure Hoarder") : List.of("Walker");
                if (n.equals("Goblin Slayer")) p.getInventory().setSelectedSlot(i("weapon") - 1);
                else MH.hold(p, "Drill", "Pickaxe", "Gauntlet");
                boolean any = !MH.mobs(w, p, 48, x -> !MH.realPlayer(x) && x.getHealth() > 0, mobs.toArray(new String[0])).isEmpty();
                if (!any) {
                    // no mobs here yet: go to the spawn area and wait there
                    combat.halt(c);
                    int[] wp = task.waypoints[0];
                    Vec3d spot = new Vec3d(wp[0] + 0.5, wp[1], wp[2] + 0.5);
                    if (p.getEntityPos().distanceTo(spot) > 8) {
                        if (walker == null) walkTo(new BlockPos(wp[0], wp[1], wp[2]), 4);
                        if (!walking(c) && lastWalk == com.example.ghostbot.Walker.Result.FAILED) pause(20);
                        status = "Walking to " + current + " spawns";
                    } else {
                        stopWalking(c);
                        Keys.stopMoving(c);
                        status = "Waiting for " + String.join("/", mobs) + " to spawn";
                    }
                    return;
                }
                stopWalking(c);
                combat.driveExternally(c, p, w, mobs, 48);
                status = "Slayer: " + combat.status();
            }
            case "sell" -> sell(c);
            case "claim" -> claim(c, p, w);
            default -> st = "choose";
        }
    }

    private void pause(int ticks) {
        pauseUntil = nowMs + ticks * 50L;
    }

    private void choose(MinecraftClient c, ClientPlayerEntity p, ClientWorld w) {
        if (!MH.inArea("Dwarven Mines") && read().isEmpty()) {
            status = "Waiting - go to the Dwarven Mines";
            if (nowMs - areaCheck > 30000) {
                Hub.say(c, "Not in the Dwarven Mines (it reads \"" + MH.area() + "\") - go there and it will start.");
                areaCheck = nowMs;
            }
            return;
        }
        List<Comm> comms = read();
        for (Comm cm : comms) {
            if (cm.progress >= 1 && data(cm.name) != null) {
                st = "claim";
                claimStep = 0;
                return;
            }
        }
        List<Task> tasks = new ArrayList<>();
        List<String> names = new ArrayList<>();
        for (Comm cm : comms) {
            if (cm.progress >= 1) continue;
            Task t = data(cm.name);
            if (t == null) continue;
            if (cm.name.contains("Goblin") && !hasWeapon(p)) continue;
            tasks.add(t);
            names.add(cm.name);
        }
        if (comms.isEmpty()) {
            quit(c, "no commissions in the tab list (turn the Commissions widget on in /tab).");
            return;
        }
        if (tasks.isEmpty()) {
            quit(c, "no supported commissions right now.");
            return;
        }
        int best = -1;
        for (int k = 0; k < tasks.size(); k++) if (best < 0 || tasks.get(k).cost < tasks.get(best).cost) best = k;
        // cheapest first, but skip ones whose veins are all taken
        List<Integer> order = new ArrayList<>();
        for (int k = 0; k < tasks.size(); k++) order.add(k);
        order.sort((a, b) -> tasks.get(a).cost - tasks.get(b).cost);
        boolean ignoreAvoid = busyTries >= 3;
        for (int k : order) {
            List<int[]> wps = ignoreAvoid ? new ArrayList<>(List.of(waypoints(tasks.get(k)))) : safe(w, p, waypoints(tasks.get(k)));
            if (wps.isEmpty()) continue;
            task = tasks.get(k);
            current = names.get(k);
            int[] near = wps.get(0);
            for (int[] x : wps) if (p.getEntityPos().distanceTo(new Vec3d(x[0], x[1], x[2])) < p.getEntityPos().distanceTo(new Vec3d(near[0], near[1], near[2]))) near = x;
            Hub.say(c, "Starting " + current + ".");
            busyTries = 0;
            if (task.type.equals("SLAYER")) {
                st = "slayer";
                return;
            }
            travel = new Travel(new BlockPos(near[0], near[1], near[2]), b("ether"));
            st = "travel";
            busyTries = 0;
            return;
        }
        busyTries++;
        Hub.say(c, busyTries >= 3 ? "All veins still taken - going anyway." : "No free veins, waiting a few seconds...");
        pause(100);
    }

    private void startMining(MinecraftClient c, ClientPlayerEntity p) {
        if (c.currentScreen != null) {
            pause(10);
            return;
        }
        miner.reset(c);
        miner.costs = BlockMiner.mithril(current.contains("Titanium"), true);
        miningBot.configure(miner);
        miner.costs = BlockMiner.mithril(current.contains("Titanium"), true);
        MH.hold(p, "Drill", "Pickaxe", "Gauntlet");
        st = "mining";
    }

    private void sell(MinecraftClient c) {
        if (!MH.menuTitle().equals("Trades")) {
            MH.command("trades");
            pause(10);
            return;
        }
        int total = MH.menu().getScreenHandler().slots.size();
        for (int i = MH.menuSize(); i < total; i++) {
            String n = MH.name(MH.slot(i));
            if (n.isEmpty() || n.contains("Drill") || n.contains("Pickaxe") || n.contains("Minecart") || n.contains("Tasty")) continue;
            for (String t : TRASH) {
                if (n.contains(t)) {
                    MH.click(i);
                    pause(4);
                    return;
                }
            }
        }
        MH.closeMenu();
        st = savedSt == null || savedSt.equals("sell") ? "choose" : savedSt;
        if (st.equals("mining")) st = "choose";
        savedSt = null;
    }

    private Entity emissary(ClientWorld w, ClientPlayerEntity p) {
        Entity best = null;
        double bd = 8;
        for (Entity e : w.getEntities()) {
            if (e == p) continue;
            String n = MH.label(e);
            if (!n.contains("Emissary") && !n.contains("King")) continue;
            double d = e.distanceTo(p);
            if (d < bd) {
                bd = d;
                best = e;
            }
        }
        if (best == null) return null;
        // the clickable body under the name tag
        for (Entity o : w.getOtherEntities(best, best.getBoundingBox().expand(0.6, 3, 0.6))) {
            if (!(o instanceof net.minecraft.entity.decoration.ArmorStandEntity) && o != p) return o;
        }
        return best;
    }

    private Entity claimTarget = null;

    /** Right-click the Emissary itself (not whatever the crosshair happens to be on). */
    private void clickNpc(MinecraftClient c, ClientPlayerEntity p) {
        if (c.crosshairTarget instanceof net.minecraft.util.hit.EntityHitResult eh) {
            c.interactionManager.interactEntity(p, eh.getEntity(), net.minecraft.util.Hand.MAIN_HAND);
        } else if (claimTarget != null) {
            c.interactionManager.interactEntity(p, claimTarget, net.minecraft.util.Hand.MAIN_HAND);
        }
        p.swingHand(net.minecraft.util.Hand.MAIN_HAND);
        claimStep = 3;
        claimAt = System.currentTimeMillis() + 300;
        clickedNpcAt = System.currentTimeMillis();
        menuSeenAt = 0;
    }

    private long clickedNpcAt = 0, menuSeenAt = 0;

    private void claim(MinecraftClient c, ClientPlayerEntity p, ClientWorld w) {
        if (nowMs < claimAt) return;
        switch (claimStep) {
            case 0 -> {
                MH.closeMenu();
                if (MH.hold(p, "Royal Pigeon")) {
                    MH.useItem(c);
                    claimStep = 3;
                    claimAt = nowMs + 700;
                    return;
                }
                int[] best = null;
                int[][] list = emissaries ? EMISSARIES : new int[][]{EMISSARIES[0]};
                for (int[] e : list) if (best == null || p.getEntityPos().distanceTo(new Vec3d(e[0], e[1], e[2])) < p.getEntityPos().distanceTo(new Vec3d(best[0], best[1], best[2]))) best = e;
                if (p.getEntityPos().distanceTo(new Vec3d(best[0], best[1], best[2])) > 4) {
                    travel = new Travel(new BlockPos(best[0], best[1] - 1, best[2]), b("ether"));
                    claimStep = 1;
                } else claimStep = 2;
            }
            case 1 -> {
                if (travel == null) {
                    claimStep = 2;
                    return;
                }
                Travel.Result r = travel.tick(c);
                if (r == Travel.Result.WORKING) return;
                travel = null;
                claimStep = 2;
            }
            case 2 -> {
                Entity e = emissary(w, p);
                if (e == null) {
                    if (emissaries) {
                        emissaries = false;
                        Hub.say(c, "Emissary not found - using the King.");
                    }
                    claimStep = 0;
                    return;
                }
                if (e.distanceTo(p) > 3.2) {
                    walkTo(e.getBlockPos(), 2.0);
                    claimStep = 4;
                    return;
                }
                stopWalking(c);
                Keys.stopMoving(c);
                MH.hold(p, "Drill", "Pickaxe", "Gauntlet");
                Vec3d aim = new Vec3d(e.getX(), e.getY() + e.getHeight() * 0.6, e.getZ());
                float[] a = MH.angles(p.getEyePos(), aim);
                claimStep = 9;
                claimAt = nowMs + 3000;
                claimTarget = e;
                V5Camera.lookAtAngles(p, a[0], a[1], 2.5f, () -> {
                    if (!on || claimStep != 9) return;
                    // let the aim settle before clicking, so the server registers it
                    claimStep = 10;
                    claimAt = System.currentTimeMillis() + 450 + (long) (Math.random() * 300);
                });
            }
            case 4 -> {
                if (walking(c)) return;
                claimStep = 2;
            }
            case 9 -> {
                // the camera never finished turning: click anyway
                V5Camera.stop();
                claimStep = 10;
                claimAt = nowMs + 400;
            }
            case 10 -> clickNpc(c, p);
            case 3 -> {
                if (!MH.menuTitle().contains("Commission")) {
                    // give the server time to open the menu before clicking the NPC again
                    if (nowMs - clickedNpcAt > 4000) claimStep = 2;
                    return;
                }
                if (menuSeenAt == 0) {
                    menuSeenAt = nowMs;
                    claimAt = nowMs + 600;
                    return;
                }
                for (int i = 0; i < MH.menuSize(); i++) {
                    String lore = MH.loreText(MH.slot(i));
                    if (lore.contains("COMPLETED") || lore.toLowerCase().contains("click to claim")) {
                        MH.click(i);
                        claimAt = nowMs + 700 + (long) (Math.random() * 300);
                        return;
                    }
                }
                MH.closeMenu();
                claimStep = 0;
                st = "choose";
                pause(10);
            }
            default -> {
            }
        }
    }
}
