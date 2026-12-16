package com.example.macrohub.v5;

import com.example.ghostbot.v5.V5Camera;
import com.example.macrohub.MH;
import com.example.macrohub.MacroBase;
import com.example.macrohub.Setting;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * V5's Foraging Bot (V5 marks it "unfinished" / developer-only): walks a fixed Galatea route; at each
 * point it scans the connected tree, then right-clicks (throws at) the lowest visible target blocks one
 * after another before moving on. Ported from V5 (https://github.com/V5-Client/V5, GPL-3.0):
 * {@code modules/foraging/ForagingBot.js}.
 */
public class ForagingBotV5 extends MacroBase {

    private static final int[][] ROUTE = {{-622, 117, 57}, {-672, 119, 59}, {-693, 119, 25}, {-721, 120, 21}, {-691, 120, -9}, {-683, 117, -41},
            {-696, 115, -65}, {-641, 115, -42}, {-577, 113, -28}, {-562, 115, -39}, {-559, 113, 27}, {-550, 112, 44}, {-548, 110, 60}, {-567, 111, 49}, {-588, 114, 41}};

    private int index = 0;
    private String st = "path";
    private List<BlockPos> blocks = new ArrayList<>();
    private BlockPos lastClicked = null;
    private long busyUntil = 0;
    private boolean pathing = false;

    public ForagingBotV5() {
        super("v5foragingbot", "Foraging Bot", "Foraging", "V5's Foraging Bot (unfinished in V5): walks V5's Galatea route, scans each tree and throws at its target blocks. "
                + "Expect it to need fixing on Fakepixel.");
    }

    @Override
    protected void addSettings(List<Setting> s) {
        s.add(new Setting.Info(() -> "Route point " + (index + 1) + "/" + ROUTE.length + ", blocks found: " + blocks.size()));
    }

    @Override
    protected void onStart(MinecraftClient c) {
        reset(0);
    }

    private void reset(int i) {
        index = i;
        st = "path";
        blocks = new ArrayList<>();
        lastClicked = null;
        pathing = false;
    }

    private void advance(MinecraftClient c) {
        reset((index + 1) % ROUTE.length);
        stopWalking(c);
    }

    @Override
    protected void onTick(MinecraftClient c, ClientPlayerEntity p, ClientWorld w) {
        status = st + " - point " + (index + 1) + "/" + ROUTE.length;
        int[] r = ROUTE[index];
        BlockPos point = new BlockPos(r[0], r[1], r[2]);
        switch (st) {
            case "path" -> {
                if (!pathing) {
                    walkTo(point.up(), 1.5);
                    pathing = true;
                    return;
                }
                if (walking(c)) return;
                pathing = false;
                if (lastWalk == com.example.ghostbot.Walker.Result.ARRIVED) st = "scan";
                else advance(c);
            }
            case "scan" -> {
                Block target = w.getBlockState(point).getBlock();
                if (w.getBlockState(point).isAir()) {
                    advance(c);
                    return;
                }
                Set<BlockPos> seen = new HashSet<>();
                ArrayDeque<BlockPos> q = new ArrayDeque<>();
                q.add(point);
                seen.add(point);
                List<BlockPos> found = new ArrayList<>();
                while (!q.isEmpty() && found.size() < 500) {
                    BlockPos b = q.poll();
                    if (w.getBlockState(b).getBlock() != target) continue;
                    found.add(b);
                    for (BlockPos n : BlockPos.iterate(b.add(-1, -1, -1), b.add(1, 1, 1))) {
                        BlockPos im = n.toImmutable();
                        if (seen.add(im) && w.getBlockState(im).getBlock() == target) q.add(im);
                    }
                }
                blocks = found;
                st = "throw";
            }
            case "throw" -> {
                if (V5Camera.turning() || nowMs < busyUntil) return;
                BlockPos best = null;
                Vec3d bestPt = null;
                double bestAngle = 0;
                for (BlockPos b : blocks) {
                    if (lastClicked != null && Math.abs(b.getX() - lastClicked.getX()) <= 1 && Math.abs(b.getY() - lastClicked.getY()) <= 1
                            && Math.abs(b.getZ() - lastClicked.getZ()) <= 1) continue;
                    if (!w.getBlockState(b).isOf(Blocks.SNOW_BLOCK)) continue;
                    Vec3d pt = MH.visiblePoint(w, p, b, 30);
                    if (pt == null) continue;
                    double ang = MH.angleTo(p, pt);
                    if (best == null || b.getY() < best.getY() || (b.getY() == best.getY() && ang < bestAngle)) {
                        best = b;
                        bestPt = pt;
                        bestAngle = ang;
                    }
                }
                if (best == null) {
                    advance(c);
                    return;
                }
                BlockPos t = best;
                float[] a = MH.angles(p.getEyePos(), bestPt);
                busyUntil = nowMs + 5000;
                V5Camera.lookAtAngles(p, a[0], a[1], 2f, () -> {
                    MH.useItem(c);
                    lastClicked = t;
                    blocks.removeIf(b -> Math.abs(b.getX() - t.getX()) <= 1 && Math.abs(b.getY() - t.getY()) <= 1 && Math.abs(b.getZ() - t.getZ()) <= 1);
                    busyUntil = System.currentTimeMillis() + 17 * 50;
                });
            }
            default -> st = "path";
        }
    }
}
