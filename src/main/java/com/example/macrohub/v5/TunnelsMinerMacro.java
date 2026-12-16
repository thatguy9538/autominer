package com.example.macrohub.v5;

import com.example.macrohub.BlockMiner;
import com.example.macrohub.Failsafe;
import com.example.macrohub.MH;
import com.example.macrohub.MacroBase;
import com.example.macrohub.Setting;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.util.math.BlockPos;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * V5 "Tunnels Miner": finds the nearest vein of the chosen Glacite Tunnels ore, walks to it and mines
 * it out (Mining Bot), then the next one. When Cold passes the threshold it warps to camp and waits for
 * Cold to reset. V5 uses recorded vein maps; this finds veins by scanning the loaded tunnels.
 */
public class TunnelsMinerMacro extends MacroBase {

    static final List<String> ORES = List.of("Glacite", "Umber", "Tungsten", "Aquamarine", "Peridot", "Onyx", "Citrine");
    final BlockMiner miner = new BlockMiner();
    private final Map<BlockPos, Long> done = new HashMap<>();
    private BlockPos vein = null;
    private boolean waitingCold = false;
    private long warpedAt = 0;
    private int idle = 0;
    /** Set by the Glacite Commission macro. */
    public String oreOverride = null;

    public TunnelsMinerMacro() {
        super("v5tunnels", "Tunnels Miner", "Mining", "V5's Glacite Tunnels miner: finds the nearest vein of the chosen ore, walks "
                + "to it and mines it out, then the next. Warps to camp when Cold gets too high.");
    }

    @Override
    protected void addSettings(List<Setting> s) {
        s.add(choice("ore", "Ore type", "", ORES, "Glacite"));
        s.add(number("cold", "Cold warp threshold", "Warp to camp at this much Cold", 10, 90, 5, "", 20));
        s.add(number("radius", "Search radius", "", 16, 64, 8, " blocks", 48));
        s.add(toggle("sneak", "Sneak while mining", "", true));
        s.add(toggle("ability", "Use pickaxe ability", "", true));
    }

    public static int cold() {
        for (String l : MH.sidebar()) {
            if (l.startsWith("Cold:")) {
                double v = MH.num(l.replaceAll("[^0-9.]", ""));
                return Double.isNaN(v) ? 0 : (int) v;
            }
        }
        return 0;
    }

    String ore() {
        return oreOverride != null ? oreOverride : s("ore");
    }

    @Override
    protected void onStart(MinecraftClient c) {
        miner.reset(c);
        miner.mined = 0;
        miner.costs = BlockMiner.tunnels(ore());
        miner.movement = true;
        miner.approachReach = 6;
        miner.sneakWhileMining = b("sneak");
        miner.useAbility = b("ability");
        miner.turnSpeed = 1.8f;
        done.clear();
        vein = null;
        waitingCold = false;
    }

    @Override
    protected void onStop(MinecraftClient c) {
        miner.reset(c);
        oreOverride = null;
    }

    @Override
    protected void onChat(MinecraftClient c, String msg) {
        if (msg.contains("is now available!")) miner.abilityAvailable();
    }

    @Override
    protected void onTick(MinecraftClient c, ClientPlayerEntity p, ClientWorld w) {
        miner.costs = BlockMiner.tunnels(ore());
        int cold = cold();
        if (waitingCold) {
            status = "Waiting for Cold to reset (" + cold + ")";
            if (cold == 0 && nowMs - warpedAt > 5000) {
                waitingCold = false;
                vein = null;
            }
            return;
        }
        if (cold >= i("cold")) {
            miner.reset(c);
            stopWalking(c);
            Failsafe.expectTeleport(8000);
            MH.command("warp camp");
            waitingCold = true;
            warpedAt = nowMs;
            return;
        }
        if (walking(c)) {
            status = "Walking to a " + ore() + " vein";
            if (vein != null && p.getEyePos().distanceTo(vein.toCenterPos()) < 4.2) stopWalking(c);
            return;
        }
        if (miner.tick(c, p, w)) {
            idle = 0;
            status = miner.status;
            return;
        }
        if (++idle < 8) return;
        idle = 0;
        if (vein != null) done.put(vein, nowMs + 120_000);
        done.values().removeIf(t -> t < nowMs);
        vein = findVein(p, w);
        if (vein == null) {
            status = "No " + ore() + " veins nearby";
            return;
        }
        walkTo(vein, 3.5);
    }

    private BlockPos findVein(ClientPlayerEntity p, ClientWorld w) {
        int r = i("radius");
        BlockPos base = p.getBlockPos();
        BlockPos best = null;
        double bd = Double.MAX_VALUE;
        for (BlockPos b : BlockPos.iterate(base.add(-r, -12, -r), base.add(r, 12, r))) {
            if (!miner.wanted(w, b)) continue;
            boolean near = false;
            for (BlockPos d : done.keySet()) if (d.getSquaredDistance(b) < 36) near = true;
            if (near) continue;
            double dist = b.getSquaredDistance(base);
            if (dist < bd) {
                bd = dist;
                best = b.toImmutable();
            }
        }
        return best;
    }
}
