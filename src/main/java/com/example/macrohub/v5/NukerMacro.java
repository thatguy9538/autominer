package com.example.macrohub.v5;

import com.example.macrohub.Hub;
import com.example.macrohub.HubConfig;
import com.example.macrohub.MH;
import com.example.macrohub.MacroBase;
import com.example.macrohub.Nuke;
import com.example.macrohub.Setting;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * V5 "Nuker": breaks the blocks on your list around you without looking at them. Add blocks by
 * looking at one and pressing "Add looked-at block". Hypixel mode sends one break packet per block
 * (needs enough mining speed to insta-mine); Vanilla mode breaks one block at a time normally.
 */
public class NukerMacro extends MacroBase {

    private final Set<String> list = new LinkedHashSet<>();
    private final Map<BlockPos, Integer> recent = new HashMap<>();
    private final Random rng = new Random();
    private int last = 0;
    private BlockPos vanillaTarget = null;
    private boolean abilityReady = false;
    private int count = 0;

    public NukerMacro() {
        super("v5nuker", "Nuker", "Mining", "V5's nuker: breaks the blocks on your list around you without looking at them. "
                + "Look at a block and press \"Add looked-at block\" to add it.");
        for (String s : HubConfig.str("v5nuker.blocks", "").split(",")) if (!s.isBlank()) list.add(s.trim());
    }

    private void saveList() {
        HubConfig.put("v5nuker.blocks", String.join(",", list));
        HubConfig.save();
    }

    @Override
    protected void addSettings(List<Setting> s) {
        s.add(new Setting.Action("Add looked-at block", "", () -> {
            BlockPos b = MH.crosshairBlock();
            MinecraftClient c = MinecraftClient.getInstance();
            if (b == null || c.world == null) {
                Hub.say(c, "Look at a block first.");
                return;
            }
            String id = MH.blockId(c.world.getBlockState(b));
            list.add(id);
            saveList();
            Hub.say(c, "Nuker: added " + id + ".");
        }));
        s.add(new Setting.Action("Clear block list", "", () -> {
            list.clear();
            saveList();
        }));
        s.add(new Setting.Info(() -> "Blocks: " + (list.isEmpty() ? "none" : String.join(", ", list))));
        s.add(choice("mode", "Target mode", "", List.of("Random", "Closest", "Lowest", "Highest"), "Closest"));
        s.add(choice("break", "Break mode", "Hypixel = packet per block, Vanilla = normal breaking", List.of("Hypixel", "Vanilla"), "Hypixel"));
        s.add(number("reach", "Reach", "", 30, 60, 1, " /10", 45));
        s.add(number("groundDelay", "On ground delay", "Ticks between blocks", 1, 20, 1, " ticks", 1));
        s.add(number("airDelay", "Off ground delay", "", 1, 20, 1, " ticks", 1));
        s.add(toggle("below", "Don't nuke below", "Never break blocks under your feet", true));
        s.add(toggle("ground", "On ground only", "", false));
        s.add(toggle("ability", "Use pickaxe ability", "", false));
    }

    @Override
    protected void onStart(MinecraftClient c) {
        if (list.isEmpty()) {
            quit(c, "add blocks first (look at one, then \"Add looked-at block\").");
            return;
        }
        recent.clear();
        count = 0;
        vanillaTarget = null;
    }

    @Override
    protected void onChat(MinecraftClient c, String msg) {
        if (msg.contains("is now available!")) abilityReady = true;
    }

    @Override
    protected boolean usesKeys() {
        return false;
    }

    @Override
    protected void onTick(MinecraftClient c, ClientPlayerEntity p, ClientWorld w) {
        status = "Nuked " + count;
        if (c.options.attackKey.isPressed()) {               // you're mining yourself
            status = "Paused while you hold left click (nuked " + count + ")";
            return;
        }
        if (b("ground") && !p.isOnGround()) {
            status = "Paused in the air (On ground only) - nuked " + count;
            return;
        }
        if (b("ability") && abilityReady) {
            abilityReady = false;
            MH.useItem(c);
            return;
        }
        if (s("break").equals("Vanilla")) {
            if (vanillaTarget != null && Nuke.vanilla(c, vanillaTarget)) return;
            if (vanillaTarget != null) count++;
            vanillaTarget = pick(p, w);
            return;
        }
        int delay = p.isOnGround() ? i("groundDelay") : i("airDelay");
        if (ticks - last < delay) return;
        recent.values().removeIf(t -> ticks - t > 20);
        BlockPos b = pick(p, w);
        if (b == null) {
            BlockPos look = MH.crosshairBlock();
            String id = look == null ? "nothing" : MH.blockId(w.getBlockState(look));
            status = "No listed blocks in reach (looking at " + id + (list.contains(id) ? ", which is listed but too far" : ", not on your list") + ") - nuked " + count;
            return;
        }
        last = ticks;
        Nuke.packet(c, b);
        count++;
        recent.put(b, ticks);
        if (!s("mode").equals("Closest")) for (BlockPos n : BlockPos.iterate(b.add(-1, -1, -1), b.add(1, 1, 1))) recent.put(n.toImmutable(), ticks);
    }

    private BlockPos pick(ClientPlayerEntity p, ClientWorld w) {
        double reach = i("reach") / 10.0;
        Vec3d e = p.getEyePos();
        List<BlockPos> c = new ArrayList<>();
        BlockPos base = BlockPos.ofFloored(e);
        int r = (int) Math.ceil(reach);
        for (BlockPos b : BlockPos.iterate(base.add(-r, -r, -r), base.add(r, r, r))) {
            if (recent.containsKey(b)) continue;
            if (b("below") && b.getY() < p.getBlockY()) continue;
            if (e.distanceTo(Vec3d.ofCenter(b)) > reach) continue;
            if (!list.contains(MH.blockId(w.getBlockState(b)))) continue;
            c.add(b.toImmutable());
        }
        if (c.isEmpty()) return null;
        return switch (s("mode")) {
            case "Random" -> c.get(rng.nextInt(c.size()));
            case "Lowest" -> c.stream().min((a, b) -> Integer.compare(a.getY(), b.getY())).get();
            case "Highest" -> c.stream().max((a, b) -> Integer.compare(a.getY(), b.getY())).get();
            default -> c.stream().min((a, b) -> Double.compare(e.squaredDistanceTo(Vec3d.ofCenter(a)), e.squaredDistanceTo(Vec3d.ofCenter(b)))).get();
        };
    }

    @Override
    public boolean exclusive() {
        return false;
    }

    @Override
    protected boolean useFailsafe() {
        return false;
    }
}
