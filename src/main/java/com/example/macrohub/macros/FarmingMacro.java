package com.example.macrohub.macros;

import com.example.ghostbot.Keys;
import com.example.ghostbot.v5.V5Camera;
import com.example.macrohub.Failsafe;
import com.example.macrohub.Hub;
import com.example.macrohub.HubConfig;
import com.example.macrohub.Macro;
import com.example.macrohub.Setting;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.option.GameOptions;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.util.math.MathHelper;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * V5's farming macros, ported to Java.
 *
 * <p>From V5 (https://github.com/V5-Client/V5, GPL-3.0, by the V5 contributors): {@code modules/farming/
 * FarmingMacro.js} (the base: hold left click and the lane keys, notice you've stopped moving for 2
 * ticks = end of a lane, switch lanes after a random 100–300 ms, keep one yaw for the whole farm,
 * rewarp from an end point back to a start point with /warp garden), {@code SShapeCropMacro.js},
 * {@code WSRowMacros.js} (the A/D and W/S megafarm presets, SDS mushroom, 45° cane),
 * {@code ADRotatingMelonMacro.js}, {@code CocoaBeansMacro.js} and {@code rewarp/RewarpHandler.js}.
 * Not ported in this version: pest killer, sprayonator, visitors, Philip, auto-sell, mousemat.
 */
public class FarmingMacro extends Macro {

    /** A W/S or A/D cycle preset from V5's WSRowMacros.js. */
    private record Preset(String name, float yaw, float pitch, String[][] moves, String laneKey,
                          int initialDelay, Object stationaryDelay, Object switchDelay) {
    }

    private static final String LANE = "lane";
    private static final String[][] WS = {{"Forward", "w"}, {"Backward", "s"}};
    private static final String[][] AD = {{"Forward", "a"}, {"Backward", "d"}};
    private static final List<Preset> PRESETS = List.of(
            new Preset("A/D Cactus", -68.19f, -17.4f, AD, null, 20, LANE, 5),
            new Preset("A/D Cocoa", -166.4f, -79f, AD, null, 20, LANE, 5),
            new Preset("A/D Crop", 33.96f, 0f, AD, null, 20, LANE, 5),
            new Preset("W/S Crop", -26.6f, 0f, WS, null, 20, LANE, 5),
            new Preset("W/S Flower", -106.88f, 0f, WS, null, 20, LANE, 5),
            new Preset("W/S Melon", -119.99f, 25f, WS, null, 20, LANE, 5),
            new Preset("W/S Mushroom", -116.57f, 0f, WS, null, 20, LANE, 5),
            new Preset("W/S Sugar Cane", -123.61f, 0f, WS, null, 20, LANE, 5),
            new Preset("Vertical Crop", 0f, 0f, AD, null, 20, LANE, 5),
            new Preset("SDS Staircase Mushroom", -16f, 6.7f, new String[][]{{"Left", "a"}, {"Right", "sd"}}, "s", 20, 2, 2),
            new Preset("S-Shape Sugar Cane 45°", 45f, 0f, new String[][]{{"Left", "a"}, {"Backward", "s"}}, null, 5, 2, LANE));
    private static final List<String> PATTERNS = new ArrayList<>();

    static {
        PATTERNS.add("S-Shape Crop");
        for (Preset p : PRESETS) PATTERNS.add(p.name);
        PATTERNS.add("A/D Rotating Melon");
        PATTERNS.add("Forward S-Shape Cocoa");
    }

    private final Random rng = new Random();

    // settings
    private String pattern = HubConfig.str("farm.pattern", "S-Shape Crop");
    private int laneDelayMin = HubConfig.integer("farm.laneMin", 100), laneDelayMax = HubConfig.integer("farm.laneMax", 300);
    private int pitch = HubConfig.integer("farm.pitch", 0);
    private int yawOffset = HubConfig.integer("farm.yawOffset", 999);          // 999 = the preset's own
    private boolean laneBackward = HubConfig.bool("farm.laneBackward", false);
    private boolean alwaysHoldLaneKey = HubConfig.bool("farm.alwaysHoldLane", false);
    private boolean cocoaLeft = HubConfig.bool("farm.cocoaLeft", true);
    private boolean melonStartD = HubConfig.bool("farm.melonStartD", false);
    private boolean rewarp = HubConfig.bool("farm.rewarp", false);
    private int triggerRadius = HubConfig.integer("farm.trigger", 2);
    private double[] rewarpStart = point("farm.start"), rewarpEnd = point("farm.end");

    // state
    private boolean running = false;
    private String mode = "Farming", state = "", lastDirection = "";
    private Float farmYaw = null;
    private float leftYaw;
    private boolean laneChanging = false, rotating = false;
    private int ignoreTicks = 0, startDelay = 0, stationaryTicks = 0, stationaryDelayTicks = 0, guiGrace = 0;
    private double prevX = Double.NaN, prevZ;
    private Preset preset = null;
    private String nextState;
    private int rewarpAttempts = 0;
    private long nextActionAt = 0;

    public FarmingMacro() {
        super("farming", "Farming Macro", "Farming", "V5's crop macros: hold left click and walk the lanes of your farm, "
                + "switching lanes when you stop. Face along your farm, pick the pattern for your layout, start. "
                + "With Rewarp on, set a start point (where /warp garden puts you) and an end point (the farm's end).");
        net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.END_CLIENT_TICK.register(this::tick);
    }

    private static double[] point(String k) {
        String v = HubConfig.str(k, "");
        if (v.isEmpty()) return null;
        try {
            String[] p = v.split(",");
            return new double[]{Double.parseDouble(p[0]), Double.parseDouble(p[1]), Double.parseDouble(p[2])};
        } catch (Exception e) {
            return null;
        }
    }

    @Override
    public void save() {
        HubConfig.put("farm.pattern", pattern);
        HubConfig.put("farm.laneMin", laneDelayMin);
        HubConfig.put("farm.laneMax", laneDelayMax);
        HubConfig.put("farm.pitch", pitch);
        HubConfig.put("farm.yawOffset", yawOffset);
        HubConfig.put("farm.laneBackward", laneBackward);
        HubConfig.put("farm.alwaysHoldLane", alwaysHoldLaneKey);
        HubConfig.put("farm.cocoaLeft", cocoaLeft);
        HubConfig.put("farm.melonStartD", melonStartD);
        HubConfig.put("farm.rewarp", rewarp);
        HubConfig.put("farm.trigger", triggerRadius);
        HubConfig.put("farm.start", rewarpStart == null ? "" : rewarpStart[0] + "," + rewarpStart[1] + "," + rewarpStart[2]);
        HubConfig.put("farm.end", rewarpEnd == null ? "" : rewarpEnd[0] + "," + rewarpEnd[1] + "," + rewarpEnd[2]);
        com.example.macrohub.v5.GardenTasks.save();
        HubConfig.save();
    }

    @Override
    protected void addSettings(List<Setting> s) {
        s.add(new Setting.Choice("Pattern", "Your farm's layout (V5's macros)", PATTERNS, () -> pattern, v -> pattern = v));
        s.add(new Setting.Number("Lane switch delay (min)", "Random wait before the next lane", 0, 600, 25, " ms", () -> laneDelayMin,
                v -> laneDelayMin = Math.min(v, laneDelayMax)));
        s.add(new Setting.Number("Lane switch delay (max)", "", 0, 600, 25, " ms", () -> laneDelayMax, v -> laneDelayMax = Math.max(v, laneDelayMin)));
        s.add(new Setting.Number("Pitch", "S-Shape: up/down angle (presets use their own unless changed)", -90, 90, 1, "°", () -> pitch, v -> pitch = v));
        s.add(new Setting.Number("Yaw offset", "Presets: angle from the side of the farm (999 = preset's own)", -45, 999, 1, "°",
                () -> yawOffset, v -> yawOffset = v > 45 && v < 999 ? 999 : v));
        s.add(new Setting.Toggle("S-Shape: lane change backward", "Use S (off: W) to move to the next lane", () -> laneBackward, v -> laneBackward = v));
        s.add(new Setting.Toggle("S-Shape: always hold lane key", "", () -> alwaysHoldLaneKey, v -> alwaysHoldLaneKey = v));
        s.add(new Setting.Toggle("Cocoa: change lanes with A", "Off: D", () -> cocoaLeft, v -> cocoaLeft = v));
        s.add(new Setting.Toggle("Rotating melon: start with D", "Off: A", () -> melonStartD, v -> melonStartD = v));
        s.add(new Setting.Toggle("Rewarp", "At the end point, /warp garden back to the start point (off: the farm loops)", () -> rewarp, v -> rewarp = v));
        s.add(new Setting.Number("Rewarp trigger radius", "", 1, 5, 1, " blocks", () -> triggerRadius, v -> triggerRadius = v));
        s.add(new Setting.Info(() -> "Rewarp start: " + fmt(rewarpStart) + "   end: " + fmt(rewarpEnd)));
        s.add(new Setting.Action("Set rewarp start here", "Stand where /warp garden puts you", () -> rewarpStart = here()));
        s.add(new Setting.Action("Set rewarp end here", "Stand at the end of the farm", () -> rewarpEnd = here()));
        com.example.macrohub.v5.GardenTasks.addSettings(s);
    }

    private static String fmt(double[] p) {
        return p == null ? "not set" : String.format("%.0f %.0f %.0f", p[0], p[1], p[2]);
    }

    private double[] here() {
        ClientPlayerEntity p = MinecraftClient.getInstance().player;
        if (p == null) return null;
        Hub.say(MinecraftClient.getInstance(), "Point saved.");
        double[] r = {p.getX(), p.getY(), p.getZ()};
        MinecraftClient.getInstance().execute(this::save);
        return r;
    }

    @Override
    public boolean running() {
        return running;
    }

    @Override
    public String status() {
        if ("Tasks".equals(mode)) return "Garden jobs: " + (task != null ? task.getClass().getSimpleName() + " " + task.state : taskPhase);
        return "Rewarping".equals(mode) ? "Rewarping" : pattern + ": " + (rotating ? "turning" : state);
    }

    @Override
    public void start(MinecraftClient c) {
        if (c.player == null) return;
        if (rewarp && (rewarpStart == null || rewarpEnd == null)) {
            Hub.say(c, "Set both rewarp points first (or turn Rewarp off).");
            return;
        }
        if (rewarp && dist(rewarpStart, rewarpEnd) <= triggerRadius * 2) {
            Hub.say(c, "The rewarp start and end points are too close together.");
            return;
        }
        running = true;
        farmYaw = null;
        mode = "Farming";
        preset = PRESETS.stream().filter(p -> p.name.equals(pattern)).findFirst().orElse(null);
        startDelay = 1;
        startFarming(c.player);
    }

    @Override
    public void stop(MinecraftClient c) {
        running = false;
        if (task != null) task.stop(c);
        task = null;
        tasks.clear();
        V5Camera.stop();
        rotating = false;
        Keys.releaseAll(c);
        c.options.attackKey.setPressed(false);
        c.options.sneakKey.setPressed(false);
    }

    private static double dist(double[] a, double[] b) {
        return Math.sqrt((a[0] - b[0]) * (a[0] - b[0]) + (a[1] - b[1]) * (a[1] - b[1]) + (a[2] - b[2]) * (a[2] - b[2]));
    }

    private boolean atPoint(ClientPlayerEntity p, double[] pt) {
        return pt != null && dist(new double[]{p.getX(), p.getY(), p.getZ()}, pt) <= triggerRadius;
    }

    // ================= FarmingMacro.js base =================

    private void tick(MinecraftClient c) {
        if (!running) return;
        ClientPlayerEntity p = c.player;
        if (p == null) {
            stop(c);
            return;
        }
        Keys.tick(c);
        String why = Failsafe.check(p);
        if (why != null) {
            stop(c);
            Hub.say(c, "Farming stopped: " + why + ".");
            return;
        }
        if (startDelay > 0) {
            startDelay--;
            return;
        }
        if ("Tasks".equals(mode)) {
            tickTasks(c, p);
            return;
        }
        if (c.currentScreen != null && !"Rewarping".equals(mode)) {
            stationaryTicks = 0;
            guiGrace = Math.max(guiGrace, 5);
            return;
        }
        if ("Rewarping".equals(mode)) {
            tickRewarp(c, p);
            return;
        }
        if (rewarp && (atPoint(p, rewarpEnd) || com.example.macrohub.v5.GardenTasks.wantPests())) {
            beginTasks(c, p);
            return;
        }
        if (V5Camera.turning()) {
            hold(c, "");
            return;
        }
        if (p.getAbilities().flying) {
            hold(c, "shift");
            return;
        }
        if (guiGrace > 0) {
            guiGrace--;
            updatePosition(p);
        } else {
            updateFarmState(p);
        }
        invokeFarmState(c);
    }

    private void startFarming(ClientPlayerEntity p) {
        stationaryTicks = 0;
        updatePosition(p);
        onFarmStart(p);
    }

    private void rotateTo(ClientPlayerEntity p, float yaw, float pitch, Runnable done) {
        if (done == null) {
            if (farmYaw == null) farmYaw = yaw;
            yaw = farmYaw;
        }
        rotating = true;
        V5Camera.lookAtAngles(p, yaw, pitch, 1f, () -> {
            rotating = false;
            if (done != null) done.run();
        });
    }

    /** Hold left click plus these movement keys ("a", "d", "w", "s", "shift"). */
    private void hold(MinecraftClient c, String keys) {
        GameOptions o = c.options;
        Keys.set(o.leftKey, keys.contains("a"));
        Keys.set(o.rightKey, keys.contains("d"));
        Keys.set(o.forwardKey, keys.contains("w"));
        Keys.set(o.backKey, keys.contains("s"));
        Keys.set(o.sneakKey, keys.contains("shift"));
        Keys.set(o.sprintKey, false);
        o.attackKey.setPressed(true);
    }

    private int laneSwitchDelayTicks() {
        int ms = laneDelayMin + (laneDelayMax > laneDelayMin ? rng.nextInt(laneDelayMax - laneDelayMin + 1) : 0);
        return Math.round(ms / 50f);
    }

    private float snapYaw(float startYaw, float macroYaw) {
        if (farmYaw != null) return farmYaw;
        return Math.round((startYaw - macroYaw) / 90f) * 90f + macroYaw;
    }

    private void updatePosition(ClientPlayerEntity p) {
        prevX = p.getX();
        prevZ = p.getZ();
    }

    private boolean consumeIgnoreTicks(ClientPlayerEntity p) {
        if (ignoreTicks <= 0) return false;
        ignoreTicks--;
        updatePosition(p);
        return true;
    }

    private boolean stationaryFor(ClientPlayerEntity p, int ticks) {
        boolean still = p.getX() == prevX && p.getZ() == prevZ;
        updatePosition(p);
        stationaryTicks = still ? stationaryTicks + 1 : 0;
        if (!still || stationaryTicks < ticks) return false;
        stationaryTicks = 0;
        return true;
    }

    // ================= the patterns =================

    private void onFarmStart(ClientPlayerEntity p) {
        if (pattern.equals("S-Shape Crop")) {
            if (lastDirection.isEmpty()) lastDirection = "Left";
            state = lastDirection;
            ignoreTicks = 10;
            rotateTo(p, snapYaw(p.getYaw(), 0), pitch, null);
        } else if (pattern.equals("A/D Rotating Melon")) {
            state = melonStartD ? "Right" : "Left";
            ignoreTicks = 5;
            leftYaw = snapYaw(p.getYaw(), 45) - ("Right".equals(state) ? 90 : 0);
            rotateTo(p, "Left".equals(state) ? leftYaw : leftYaw + 90, 42, null);
        } else if (pattern.equals("Forward S-Shape Cocoa")) {
            state = "Forward";
            lastDirection = "Forward";
            rotateTo(p, snapYaw(p.getYaw(), 0), -45, null);
        } else if (preset != null) {
            laneChanging = false;
            state = preset.moves[0][0];
            ignoreTicks = preset.initialDelay;
            float base = ((((preset.yaw + 45) % 90) + 90) % 90) - 45;
            float yaw = yawOffset != 999 ? yawOffset : base;
            float pt = pitch != 0 ? pitch : preset.pitch;
            rotateTo(p, snapYaw(p.getYaw(), yaw), pt, null);
        }
    }

    private void updateFarmState(ClientPlayerEntity p) {
        switch (pattern) {
            case "S-Shape Crop" -> {
                if ("Switching lane".equals(state)) {
                    if (!stationaryFor(p, 2)) return;
                    state = "Right".equals(lastDirection) ? "Left" : "Right";
                    lastDirection = state;
                    ignoreTicks = laneSwitchDelayTicks();
                    return;
                }
                if (consumeIgnoreTicks(p)) return;
                if (!stationaryFor(p, 2)) return;
                if (alwaysHoldLaneKey) {
                    state = "Right".equals(lastDirection) ? "Left" : "Right";
                    lastDirection = state;
                    return;
                }
                state = "Switching lane";
            }
            case "A/D Rotating Melon" -> {
                if (rotating || consumeIgnoreTicks(p)) return;
                if (!stationaryFor(p, 2)) return;
                nextState = "Left".equals(state) ? "Right" : "Left";
                state = "Rotating";
                rotateTo(p, "Left".equals(nextState) ? leftYaw : leftYaw + 90, 42, () -> {
                    if (!running) return;
                    state = nextState;
                    ignoreTicks = laneSwitchDelayTicks();
                });
            }
            case "Forward S-Shape Cocoa" -> {
                if (!stationaryFor(p, 2)) return;
                if ("Switching lane".equals(state)) {
                    state = "Forward".equals(lastDirection) ? "Backward" : "Forward";
                    return;
                }
                lastDirection = state;
                state = "Switching lane";
            }
            default -> {
                if (preset == null || consumeIgnoreTicks(p)) return;
                if (preset.laneKey != null && state.equals(preset.moves[0][0]) && movingInLaneDirection(p)) laneChanging = true;
                if (stationaryTicks == 0) {
                    stationaryDelayTicks = LANE.equals(preset.stationaryDelay) ? laneSwitchDelayTicks() : (Integer) preset.stationaryDelay;
                }
                if (!stationaryFor(p, stationaryDelayTicks)) return;
                int i = 0;
                for (int k = 0; k < preset.moves.length; k++) if (preset.moves[k][0].equals(state)) i = k;
                state = preset.moves[(i + 1) % preset.moves.length][0];
                laneChanging = false;
                ignoreTicks = LANE.equals(preset.switchDelay) ? laneSwitchDelayTicks() : (Integer) preset.switchDelay;
            }
        }
    }

    private boolean movingInLaneDirection(ClientPlayerEntity p) {
        double yaw = Math.toRadians(farmYaw != null ? farmYaw : p.getYaw());
        int dir = "s".equals(preset.laneKey) ? 1 : -1;
        return ((p.getX() - prevX) * Math.sin(yaw) - (p.getZ() - prevZ) * Math.cos(yaw)) * dir > 0.01;
    }

    private void invokeFarmState(MinecraftClient c) {
        switch (pattern) {
            case "S-Shape Crop" -> {
                String lane = laneBackward ? "s" : "w";
                if ("Left".equals(state)) hold(c, "a" + (alwaysHoldLaneKey ? lane : ""));
                else if ("Right".equals(state)) hold(c, "d" + (alwaysHoldLaneKey ? lane : ""));
                else hold(c, lane);
            }
            case "A/D Rotating Melon" -> hold(c, "Rotating".equals(state) ? "" : "Left".equals(state) ? "a" : "d");
            case "Forward S-Shape Cocoa" -> hold(c, "Forward".equals(state) ? "w" : "Backward".equals(state) ? "s" : cocoaLeft ? "a" : "d");
            default -> {
                if (preset == null) return;
                String move = "";
                for (String[] m : preset.moves) if (m[0].equals(state)) move = m[1];
                hold(c, laneChanging ? move + preset.laneKey : move);
            }
        }
    }

    // ================= RewarpHandler.js (warp part) =================

    private void beginRewarp(MinecraftClient c) {
        Keys.stopMoving(c);
        c.options.attackKey.setPressed(false);
        mode = "Rewarping";
        rewarpAttempts = 0;
        nextActionAt = System.currentTimeMillis() + 500 + rng.nextInt(251);
    }

    private void tickRewarp(MinecraftClient c, ClientPlayerEntity p) {
        Keys.stopMoving(c);
        c.options.attackKey.setPressed(false);
        if (rewarpAttempts > 0 && atPoint(p, rewarpStart)) {
            mode = "Farming";
            startFarming(p);
            return;
        }
        if (System.currentTimeMillis() < nextActionAt) return;
        if (rewarpAttempts >= 3) {
            Hub.say(c, "Rewarp failed.");
            stop(c);
            return;
        }
        Failsafe.expectTeleport(8000);
        p.networkHandler.sendChatCommand("warp garden");
        rewarpAttempts++;
        nextActionAt = System.currentTimeMillis() + 10_000;
    }

    // ================= RewarpHandler.js (barn / pest jobs) =================

    private final java.util.List<com.example.macrohub.v5.GardenTasks.Task> tasks = new java.util.ArrayList<>();
    private com.example.macrohub.v5.GardenTasks.Task task = null;
    private String taskPhase = "";
    private boolean needBarn = false, sellAfter = false;
    private int pendingLoadout = 1;

    private void beginTasks(MinecraftClient c, ClientPlayerEntity p) {
        Keys.stopMoving(c);
        c.options.attackKey.setPressed(false);
        tasks.clear();
        task = null;
        boolean visitors = com.example.macrohub.v5.GardenTasks.wantVisitors();
        boolean philip = com.example.macrohub.v5.GardenTasks.wantPhilip(p);
        boolean pests = com.example.macrohub.v5.GardenTasks.wantPests();
        if (visitors) {
            tasks.add(new com.example.macrohub.v5.GardenTasks.AutoSell());
            tasks.add(new com.example.macrohub.v5.GardenTasks.Visitors());
        }
        if (philip) tasks.add(new com.example.macrohub.v5.GardenTasks.Philip());
        if (pests) {
            tasks.add(new com.example.macrohub.v5.GardenTasks.PestKiller());
            tasks.add(new com.example.macrohub.v5.GardenTasks.AutoSell());
        }
        needBarn = visitors || (philip && com.example.macrohub.v5.GardenTasks.philipMethod.equals("Pathfind"));
        if (tasks.isEmpty()) {
            beginRewarp(c);
            return;
        }
        mode = "Tasks";
        pendingLoadout = visitors ? com.example.macrohub.v5.GardenTasks.visitorLoadout : 0;
        taskPhase = needBarn ? "barn" : "next";
        nextActionAt = System.currentTimeMillis() + 300 + rng.nextInt(300);
    }

    private void tickTasks(MinecraftClient c, ClientPlayerEntity p) {
        long now = System.currentTimeMillis();
        switch (taskPhase) {
            case "barn" -> {
                if (now < nextActionAt) return;
                if (pendingLoadout > 0 && !com.example.macrohub.v5.GardenTasks.Loadouts.select(pendingLoadout)) return;
                Failsafe.expectTeleport(6000);
                p.networkHandler.sendChatCommand("tptoplot barn");
                taskPhase = "landing";
                nextActionAt = now + 1500;
            }
            case "landing" -> {
                c.options.sneakKey.setPressed(!p.isOnGround());
                if (!p.isOnGround()) nextActionAt = Math.max(nextActionAt, now + 250);
                else if (now >= nextActionAt) {
                    c.options.sneakKey.setPressed(false);
                    taskPhase = "next";
                }
            }
            case "next" -> {
                while (!tasks.isEmpty()) {
                    com.example.macrohub.v5.GardenTasks.Task t = tasks.get(0);
                    if (t instanceof com.example.macrohub.v5.GardenTasks.AutoSell && !com.example.macrohub.v5.GardenTasks.AutoSell.should(p)) {
                        tasks.remove(0);
                        continue;
                    }
                    if (t instanceof com.example.macrohub.v5.GardenTasks.PestKiller
                            && !com.example.macrohub.v5.GardenTasks.Loadouts.select(com.example.macrohub.v5.GardenTasks.pestLoadout)) return;
                    tasks.remove(0);
                    if (t.start(c)) {
                        task = t;
                        taskPhase = "run";
                        return;
                    }
                }
                taskPhase = "loadout";
            }
            case "run" -> {
                if (task.tick(c, p)) {
                    task.stop(c);
                    task = null;
                    taskPhase = "next";
                }
            }
            case "loadout" -> {
                if (!com.example.macrohub.v5.GardenTasks.Loadouts.select(com.example.macrohub.v5.GardenTasks.farmLoadout)) return;
                beginRewarp(c);
            }
            default -> beginRewarp(c);
        }
    }
}
