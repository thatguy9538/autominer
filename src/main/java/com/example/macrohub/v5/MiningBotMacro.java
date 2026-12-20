package com.example.macrohub.v5;

import com.example.macrohub.BlockMiner;
import com.example.macrohub.Hub;
import com.example.macrohub.HubConfig;
import com.example.macrohub.Travel;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import java.util.ArrayList;
import com.example.macrohub.MacroBase;
import com.example.macrohub.Setting;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;

import java.util.List;
import java.util.Map;

/** V5 "Mining Bot" (modules/mining/MiningBot.js): mines the chosen block type around you. */
public class MiningBotMacro extends MacroBase {

    static final List<String> TYPES = List.of("Mithril", "Gemstone", "Ore", "Tunnel", "Hardstone");
    static final List<String> TUNNEL = List.of("All", "Glacite", "Umber", "Tungsten", "Aquamarine", "Peridot", "Onyx", "Citrine");
    final BlockMiner miner = new BlockMiner();
    private final List<BlockPos> spots = new ArrayList<>();
    private int spotIndex = -1, idleTicks = 0;
    private Travel travel = null;
    private boolean roaming = false;

    private void loadSpots() {
        spots.clear();
        for (String t : HubConfig.str("v5miningbot.spots", "").split(";")) {
            String[] x = t.split(",");
            if (x.length == 3) spots.add(new BlockPos(Integer.parseInt(x[0].trim()), Integer.parseInt(x[1].trim()), Integer.parseInt(x[2].trim())));
        }
    }

    private void saveSpots() {
        StringBuilder b = new StringBuilder();
        for (BlockPos p : spots) b.append(b.length() == 0 ? "" : ";").append(p.getX()).append(',').append(p.getY()).append(',').append(p.getZ());
        HubConfig.put("v5miningbot.spots", b.toString());
        HubConfig.save();
    }

    public MiningBotMacro() {
        super("v5miningbot", "Mining Bot", "Mining", "V5's block miner: mines Mithril, Gemstones, Ores, Glacite Tunnel ores or hardstone "
                + "around you - cheapest block in sight first, walks to ore a bit out of reach, uses your pickaxe ability.");
    }

    @Override
    protected void addSettings(List<Setting> s) {
        s.add(choice("type", "Block type", "What to mine", TYPES, "Mithril"));
        s.add(choice("tunnel", "Tunnel ore", "For type Tunnel", TUNNEL, "All"));
        s.add(toggle("titanium", "Prioritise Titanium", "Titanium in reach is mined first", false));
        s.add(toggle("gray", "Prioritise gray Mithril", "", false));
        s.add(toggle("move", "Movement", "Walk toward ore that's just out of reach", true));
        s.add(number("reach", "Block reach (movement)", "How far it looks for ore to walk to", 3, 10, 1, " blocks", 8));
        s.add(toggle("sneak", "Sneak while mining", "", true));
        s.add(toggle("ability", "Use pickaxe ability", "Right-click when it's available", true));
        s.add(number("turn", "Turn speed", "", 5, 40, 1, "", 16));
        s.add(number("patch", "Patch size", "Walk (crouched) to a nearby patch with at least this many blocks close together", 1, 8, 1, " blocks", 2));
        s.add(number("lagwait", "Lag-back wait", "After a block breaks, keep mining that spot this long in case the server puts it back", 0, 1500, 50, " ms", 400));
        s.add(toggle("precision", "Precision Mining", "Aim at the HOTM Precision Mining particle on the block (+30% mining speed)", true));
        s.add(new Setting.Info(() -> "-- Moving between spots --"));
        s.add(new Setting.Action("Add this spot", "Stand where you want to mine and press this", () -> {
            MinecraftClient c = MinecraftClient.getInstance();
            if (c.player == null) return;
            if (spots.isEmpty()) loadSpots();
            BlockPos under = c.player.getBlockPos().down();
            spots.add(under);
            saveSpots();
            Hub.say(c, "Mining Bot: spot " + spots.size() + " saved at " + under.toShortString() + ".");
        }));
        s.add(new Setting.Action("Remove last spot", "", () -> {
            if (spots.isEmpty()) loadSpots();
            if (!spots.isEmpty()) spots.remove(spots.size() - 1);
            saveSpots();
        }));
        s.add(new Setting.Action("Clear spots", "", () -> {
            spots.clear();
            saveSpots();
        }));
        s.add(new Setting.Action("Import spots from Waypointer", "Copy the Waypointer route nearest to you (replaces your spots)", () -> {
            if (spots.isEmpty()) loadSpots();
            String msg = com.example.macrohub.WaypointerBridge.importInto(spots, true);
            saveSpots();
            Hub.say(MinecraftClient.getInstance(), msg);
        }));
        s.add(new Setting.Action("Show spots in Waypointer", "Draw your spots with Waypointer", () -> {
            if (spots.isEmpty()) loadSpots();
            Hub.say(MinecraftClient.getInstance(), com.example.macrohub.WaypointerBridge.show("Mining Bot spots", spots));
        }));
        s.add(new Setting.Info(() -> {
            if (spots.isEmpty()) loadSpots();
            return "Spots: " + spots.size() + (spots.isEmpty() ? " (add some, or turn on Roam)" : "");
        }));
        s.add(toggle("ether", "Etherwarp between spots", "Etherwarp when the next spot is visible (needs an AOTV), else walk", true));
        s.add(number("idle", "Move on after", "Go to the next spot when nothing's left to mine for this long", 1, 20, 1, " s", 3));
        s.add(toggle("roam", "Roam (no spots)", "With no spots saved, walk to the nearest wanted block up to 30 blocks away", true));
    }

    static Map<String, Integer> costsFor(String type, String tunnel, boolean ti, boolean gray) {
        return switch (type) {
            case "Gemstone" -> BlockMiner.gemstones();
            case "Ore" -> BlockMiner.ores();
            case "Tunnel" -> BlockMiner.tunnels(tunnel);
            case "Hardstone" -> BlockMiner.hardstone();
            default -> BlockMiner.mithril(ti, gray);
        };
    }

    void configure(BlockMiner m) {
        m.costs = costsFor(s("type"), s("tunnel"), b("titanium"), b("gray"));
        m.movement = b("move");
        m.approachReach = i("reach");
        m.sneakWhileMining = b("sneak");
        m.useAbility = b("ability");
        m.turnSpeed = i("turn") / 10f;
        m.precisionMining = b("precision");
        m.lagWaitMs = i("lagwait");
        m.minCluster = i("patch");
    }

    @Override
    protected void onStart(MinecraftClient c) {
        configure(miner);
        miner.reset(c);
        miner.mined = 0;
        loadSpots();
        spotIndex = -1;
        idleTicks = 0;
        travel = null;
        roaming = false;
    }

    @Override
    protected void onStop(MinecraftClient c) {
        miner.reset(c);
        if (travel != null) travel.cancel(c);
        travel = null;
    }

    @Override
    protected void onChat(MinecraftClient c, String msg) {
        if (msg.contains("is now available!")) miner.abilityAvailable();
    }

    @Override
    protected void onTick(MinecraftClient c, ClientPlayerEntity p, ClientWorld w) {
        // travelling to the next spot
        if (travel != null) {
            Travel.Result r = travel.tick(c);
            status = "Going to spot " + (spotIndex + 1) + "/" + spots.size();
            if (r == Travel.Result.WORKING) return;
            travel = null;
            idleTicks = 0;
            if (r == Travel.Result.FAILED) Hub.say(c, "Mining Bot: couldn't reach spot " + (spotIndex + 1) + ", trying the next one.");
            return;
        }
        if (roaming) {
            status = "Roaming to ore";
            if (walking(c)) return;
            roaming = false;
            idleTicks = 0;
        }
        if (miner.tick(c, p, w)) {
            idleTicks = 0;
            status = miner.status;
            return;
        }
        status = miner.status;
        if (++idleTicks < i("idle") * 20) return;
        idleTicks = 0;
        if (!spots.isEmpty()) {
            // next spot, skipping the one we're standing on
            for (int k = 0; k < spots.size(); k++) {
                spotIndex = (spotIndex + 1) % spots.size();
                if (p.getEntityPos().distanceTo(Vec3d.ofCenter(spots.get(spotIndex).up())) > 3) break;
            }
            travel = new Travel(spots.get(spotIndex), b("ether"));
            return;
        }
        if (b("roam")) {
            BlockPos best = null;
            double bd = Double.MAX_VALUE;
            BlockPos me = p.getBlockPos();
            for (BlockPos b : BlockPos.iterate(me.add(-30, -8, -30), me.add(30, 8, 30))) {
                if (!miner.wanted(w, b)) continue;
                double d = b.getSquaredDistance(me);
                if (d < bd && d > 16) {
                    bd = d;
                    best = b.toImmutable();
                }
            }
            if (best != null) {
                walkTo(best, 3.5);
                roaming = true;
            } else status = "Nothing to mine within 30 blocks";
        }
    }
}
