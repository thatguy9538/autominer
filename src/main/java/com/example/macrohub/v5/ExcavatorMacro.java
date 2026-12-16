package com.example.macrohub.v5;

import com.example.macrohub.Failsafe;
import com.example.macrohub.Hub;
import com.example.macrohub.HubConfig;
import com.example.macrohub.MH;
import com.example.macrohub.MacroBase;
import com.example.macrohub.Setting;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.util.hit.EntityHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * V5 "Excavator Macro": uses Suspicious Scrap at the Fossil Excavator for Glacite Powder: opens it,
 * presses Start Excavator, clicks lime then random brown panes, and reopens when the run ends.
 */
public class ExcavatorMacro extends MacroBase {

    private enum State { OPENING, SETUP, EXCAVATING }

    private State state = State.OPENING;
    private final Map<Integer, Integer> blocked = new HashMap<>();
    private final Random rng = new Random();
    private int wait = 0, runs = 0;
    private long warpedAt = 0;
    private BlockPos npc;

    public ExcavatorMacro() {
        super("v5excavator", "Excavator Macro", "Mining", "V5's Fossil Excavator macro: turns Suspicious Scrap into Glacite "
                + "Powder. Stand by the Fossil Excavator (or set its spot) and start.");
        npc = parse(HubConfig.str("v5excavator.npc", "19,121,227"));
    }

    private static BlockPos parse(String s) {
        String[] a = s.split(",");
        try {
            return new BlockPos(Integer.parseInt(a[0].trim()), Integer.parseInt(a[1].trim()), Integer.parseInt(a[2].trim()));
        } catch (Exception e) {
            return new BlockPos(19, 121, 227);
        }
    }

    @Override
    protected void addSettings(List<Setting> s) {
        s.add(toggle("nodelay", "No delay", "Click as fast as possible", false));
        s.add(number("delay", "Tick delay", "Ticks between clicks", 1, 10, 1, " ticks", 5));
        s.add(new Setting.Action("Set excavator spot: what you look at", "", () -> {
            MinecraftClient c = MinecraftClient.getInstance();
            BlockPos b = c.crosshairTarget instanceof EntityHitResult eh ? eh.getEntity().getBlockPos().up() : MH.crosshairBlock();
            if (b == null) return;
            npc = b;
            HubConfig.put("v5excavator.npc", b.getX() + "," + b.getY() + "," + b.getZ());
            HubConfig.save();
            Hub.say(c, "Excavator spot set to " + b.toShortString() + ".");
        }));
        s.add(new Setting.Info(() -> "Excavator spot: " + npc.toShortString() + ", runs: " + runs));
    }

    @Override
    protected boolean pauseInMenus() {
        return false;
    }

    @Override
    protected boolean useFailsafe() {
        return false;
    }

    @Override
    protected void onStart(MinecraftClient c) {
        state = State.OPENING;
        blocked.clear();
        runs = 0;
    }

    private boolean delay() {
        if (b("nodelay")) return true;
        if (wait > 0) {
            wait--;
            return false;
        }
        wait = i("delay");
        return true;
    }

    private static String id(ItemStack s) {
        return Registries.ITEM.getId(s.getItem()).getPath();
    }

    @Override
    protected void onTick(MinecraftClient c, ClientPlayerEntity p, ClientWorld w) {
        blocked.replaceAll((k, v) -> v - 1);
        blocked.values().removeIf(v -> v <= 0);
        String title = MH.menuTitle();
        if (c.currentScreen == null && !MH.area().isEmpty() && !MH.area().equals("Dwarven Mines")) {
            if (nowMs - warpedAt > 4000) {
                Failsafe.expectTeleport(8000);
                MH.command("warp camp");
                warpedAt = nowMs;
            }
            status = "Warping to camp";
            return;
        }
        if (c.currentScreen == null && p.getEyePos().distanceTo(Vec3d.ofCenter(npc)) > 4) {
            if (!walking(c)) walkTo(npc, 2.5);
            status = "Walking to the Fossil Excavator";
            return;
        }
        status = state.name().toLowerCase() + " (" + runs + " runs)";
        switch (state) {
            case OPENING -> {
                if (title.equals("Fossil Excavator")) {
                    state = State.SETUP;
                    return;
                }
                if (c.currentScreen != null) return;
                MH.aim(p, Vec3d.ofCenter(npc), 2f);
                if (c.crosshairTarget instanceof EntityHitResult && ticks % 5 == 0) {
                    MH.rightClick(c);
                    state = State.SETUP;
                }
            }
            case SETUP -> {
                if (!title.equals("Fossil Excavator")) {
                    if (c.currentScreen == null && ticks % 40 == 0) state = State.OPENING;
                    return;
                }
                if (!delay()) return;
                int start = MH.findSlot("Start Excavator", false);
                if (start >= 0) {
                    MH.middleClick(start);
                    runs++;
                    state = State.EXCAVATING;
                }
            }
            case EXCAVATING -> {
                if (!title.equals("Fossil Excavator")) {
                    state = State.OPENING;
                    return;
                }
                List<Integer> brown = new ArrayList<>();
                for (int i = 0; i < Math.min(54, MH.menuSize()); i++) {
                    if (blocked.containsKey(i)) continue;
                    String id = id(MH.slot(i));
                    if (id.contains("black_stained")) {
                        state = State.SETUP;
                        return;
                    }
                    if (id.contains("yellow_stained")) {
                        MH.closeMenu();
                        state = State.OPENING;
                        return;
                    }
                    if (id.contains("lime_stained")) {
                        if (!delay()) return;
                        MH.click(i);
                        blocked.put(i, 10);
                        return;
                    }
                    if (id.contains("brown_stained")) brown.add(i);
                }
                if (!brown.isEmpty() && delay()) {
                    int s = brown.get(rng.nextInt(brown.size()));
                    MH.click(s);
                    blocked.put(s, 10);
                }
            }
        }
    }
}
