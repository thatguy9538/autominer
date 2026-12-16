package com.example.macrohub.v5;

import com.example.ghostbot.Keys;
import com.example.ghostbot.v5.V5Camera;
import com.example.macrohub.Failsafe;
import com.example.macrohub.Hub;
import com.example.macrohub.MH;
import com.example.macrohub.MacroBase;
import com.example.macrohub.Nuke;
import com.example.macrohub.Setting;
import com.example.macrohub.Travel;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.registry.Registries;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * V5's Galatea foraging macros (https://github.com/V5-Client/V5, GPL-3.0, modules/foraging):
 * Mudworm Etherwarp Nuker, Lushlilac Etherwarp Nuker and Sea Lumie. V5's multi-hop FastEtherwarp
 * is replaced by Macro Hub's etherwarp-if-visible-else-walk travel.
 */
public final class GalateaMacros {

    private GalateaMacros() {
    }

    /** Shared: warp hub → warp galatea/torrhus (5 s apart), mana from the action bar. */
    abstract static class EtherNuker extends MacroBase {
        protected Travel travel = null;
        protected int mana = -1;
        protected long rewarpAt = 0, lastGalateaWarp = 0;
        protected int rewarpStep = 0;
        protected String dest = "galatea";

        EtherNuker(String id, String name, String desc) {
            super(id, name, "Foraging", desc);
        }

        @Override
        protected void onActionBar(String msg) {
            Matcher m = Pattern.compile("([\\d,]+)/([\\d,]+)[\\u270E\\uE003]").matcher(msg);
            if (m.find()) mana = (int) MH.num(m.group(1));
            if (msg.contains("NOT ENOUGH MANA") && rewarpStep == 0) rewarp(MinecraftClient.getInstance(), "Not enough mana.");
        }

        protected void cancelTravel(MinecraftClient c) {
            if (travel != null) travel.cancel(c);
            travel = null;
        }

        protected void rewarp(MinecraftClient c, String why) {
            if (dest == null) return;
            cancelTravel(c);
            Hub.say(c, why + " Rewarping...");
            rewarpStep = 1;
            rewarpAt = Math.max(nowMs, lastGalateaWarp + 5000);
        }

        /** True while rewarping. */
        protected boolean tickRewarp(MinecraftClient c) {
            if (rewarpStep == 0) return false;
            if (nowMs < rewarpAt) return true;
            if (rewarpStep == 1) {
                Failsafe.expectTeleport(15000);
                MH.command("warp hub");
                rewarpStep = 2;
                rewarpAt = nowMs + 5000;
            } else if (rewarpStep == 2) {
                Failsafe.expectTeleport(15000);
                MH.command("warp " + dest);
                lastGalateaWarp = nowMs;
                rewarpStep = 3;
                rewarpAt = nowMs + 6000;
            } else {
                rewarpStep = 0;
                mana = -1;
            }
            return true;
        }

        @Override
        protected void onStop(MinecraftClient c) {
            cancelTravel(c);
            rewarpStep = 0;
        }
    }

    // ================================================================== Mudworm

    public static class Mudworm extends EtherNuker {
        private final Set<BlockPos> processed = new HashSet<>();
        private BlockPos current = null;
        private long startedAt = 0, fallbackWait = 0;
        private boolean fallbackChecked = false, clicking = false;
        private int grass = 0, shards = 0;

        public Mudworm() {
            super("v5mudworm", "Mudworm Nuker", "V5's Mudworm Etherwarp Nuker: etherwarps onto each Mudworm grass spot in Galatea and clicks it. Needs an AOTV.");
        }

        @Override
        protected void addSettings(List<Setting> s) {
            s.add(choice("rewarp", "Auto rewarp", "When out of mana or targets", List.of("Warp Galatea", "Warp Torrhus", "Disabled"), "Warp Galatea"));
        }

        @Override
        protected void onStart(MinecraftClient c) {
            processed.clear();
            current = null;
            fallbackChecked = false;
            clicking = false;
            String r = s("rewarp");
            dest = r.equals("Disabled") ? null : r.equals("Warp Torrhus") ? "torrhus" : "galatea";
        }

        @Override
        protected void onChat(MinecraftClient c, String msg) {
            if (!msg.contains("Mudworm Shard")) return;
            Matcher m = Pattern.compile("(?i)\\bx(\\d+)\\b").matcher(msg);
            shards += m.find() ? Integer.parseInt(m.group(1)) : 1;
        }

        private Map<BlockPos, Entity> targets(ClientWorld w) {
            Map<BlockPos, Entity> out = new HashMap<>();
            for (Entity e : w.getEntities()) {
                if (e.getType() != EntityType.ITEM_DISPLAY || e.getY() < 80) continue;
                out.put(BlockPos.ofFloored(e.getX(), e.getY(), e.getZ()), e);
            }
            return out;
        }

        private void finish() {
            if (current != null) processed.add(current);
            current = null;
            clicking = false;
            cancelTravel(MinecraftClient.getInstance());
        }

        @Override
        protected void onTick(MinecraftClient c, ClientPlayerEntity p, ClientWorld w) {
            status = (rewarpStep > 0 ? "Rewarping" : current != null ? "Working" : "Scanning") + " - " + grass + " grass, " + shards + " shards";
            if (tickRewarp(c)) return;
            if (clicking) {
                if (!V5Camera.turning()) {
                    MH.leftClick(c);
                    grass++;
                    finish();
                }
                return;
            }
            if (current != null && nowMs - startedAt >= 2000) {
                finish();
                return;
            }
            if (travel != null) {
                Travel.Result r = travel.tick(c);
                if (r == Travel.Result.WORKING) return;
                travel = null;
                if (current == null) {
                    fallbackChecked = true;
                    fallbackWait = nowMs + 1000;
                    if (r == Travel.Result.FAILED && dest != null) rewarp(c, "Fallback etherwarp failed.");
                    return;
                }
                if (r == Travel.Result.DONE) {
                    clicking = true;
                    V5Camera.lookAtAngles(p, p.getYaw(), 90, 8f, null);
                } else finish();
                return;
            }
            Map<BlockPos, Entity> t = targets(w);
            processed.retainAll(t.keySet());
            BlockPos best = null;
            double bd = Double.MAX_VALUE;
            for (BlockPos b : t.keySet()) {
                if (processed.contains(b)) continue;
                double d = b.getSquaredDistance(p.getEntityPos());
                if (d < bd) {
                    bd = d;
                    best = b;
                }
            }
            if (best == null) {
                if (!fallbackChecked) {
                    BlockPos fb = "torrhus".equals(dest) ? new BlockPos(-608, 104, 248) : new BlockPos(-648, 124, 5);
                    travel = new Travel(fb.down(), true);
                    return;
                }
                if (nowMs < fallbackWait) return;
                if (dest != null) rewarp(c, "No Mudworm targets.");
                return;
            }
            current = best;
            startedAt = nowMs;
            fallbackChecked = false;
            travel = new Travel(best.down(), true);
        }
    }

    // ================================================================== Lush Lilac

    public static class LushLilac extends EtherNuker {
        private final Map<BlockPos, Long> blacklist = new HashMap<>();
        private List<BlockPos> targets = new ArrayList<>();
        private long lastScan = 0;
        private BlockPos travelTarget = null;
        private int nuked = 0;

        public LushLilac() {
            super("v5lushlilac", "Lushlilac Nuker", "V5's Lushlilac Etherwarp Nuker: etherwarps between flowering azaleas in Galatea and breaks them. Needs an AOTV.");
        }

        @Override
        protected void addSettings(List<Setting> s) {
        }

        @Override
        protected void onStart(MinecraftClient c) {
            blacklist.clear();
            targets.clear();
            lastScan = 0;
            dest = "galatea";
        }

        private void scan(ClientWorld w) {
            if (nowMs - lastScan < 500) return;
            lastScan = nowMs;
            List<BlockPos> out = new ArrayList<>();
            ClientPlayerEntity p = MinecraftClient.getInstance().player;
            BlockPos me = p.getBlockPos();
            int r = 48;
            for (BlockPos b : BlockPos.iterate(Math.max(-760, me.getX() - r), 80, Math.max(-90, me.getZ() - r), Math.min(-535, me.getX() + r), 150, Math.min(110, me.getZ() + r))) {
                if (w.getBlockState(b).isOf(Blocks.FLOWERING_AZALEA)) out.add(b.toImmutable());
            }
            targets = out;
        }

        private BlockPos closest(ClientPlayerEntity p, List<BlockPos> l) {
            BlockPos best = null;
            double bd = Double.MAX_VALUE;
            for (BlockPos b : l) {
                double d = Vec3d.ofCenter(b).squaredDistanceTo(p.getEntityPos());
                if (d < bd) {
                    bd = d;
                    best = b;
                }
            }
            return best;
        }

        @Override
        protected void onTick(MinecraftClient c, ClientPlayerEntity p, ClientWorld w) {
            status = (rewarpStep > 0 ? "Rewarping" : travel != null ? "Travelling" : "Scanning") + " - " + targets.size() + " targets, " + nuked * 100 + " whispers";
            if (tickRewarp(c)) return;
            if (mana >= 0 && mana < 100) {
                rewarp(c, "Low mana.");
                return;
            }
            scan(w);
            if (travel != null) {
                Travel.Result r = travel.tick(c);
                if (r == Travel.Result.WORKING) return;
                if (r == Travel.Result.FAILED && travelTarget != null) blacklist.put(travelTarget, nowMs + 5000);
                travel = null;
                return;
            }
            List<BlockPos> ok = new ArrayList<>();
            for (BlockPos b : targets) if (blacklist.getOrDefault(b, 0L) <= nowMs && w.getBlockState(b).isOf(Blocks.FLOWERING_AZALEA)) ok.add(b);
            List<BlockPos> reach = new ArrayList<>();
            for (BlockPos b : ok) if (p.getEyePos().distanceTo(Vec3d.ofCenter(b)) <= 4.5) reach.add(b);
            if (!reach.isEmpty()) {
                BlockPos t = closest(p, reach);
                Nuke.packet(c, t);
                nuked++;
                blacklist.put(t, nowMs + 5000);
                ok.remove(t);
            }
            BlockPos next = closest(p, ok);
            if (next == null) return;
            if (p.getEyePos().distanceTo(Vec3d.ofCenter(next)) <= 4.5) return;
            travelTarget = next;
            travel = new Travel(next, true);
        }
    }

    // ================================================================== Sea Lumie

    public static class SeaLumie extends MacroBase {
        private BlockPos pickle = null;
        private String st = "scan";
        private int mined = 0;

        public SeaLumie() {
            super("v5sealumie", "Sea Lumie", "Foraging", "V5's Sea Lumie macro (unfinished in V5, completed here): finds the nearest sea pickle under water, swims to it and breaks it, resurfacing for air.");
        }

        @Override
        protected void addSettings(List<Setting> s) {
        }

        @Override
        protected void onStart(MinecraftClient c) {
            pickle = null;
            st = "scan";
        }

        private BlockPos bfs(ClientWorld w, ClientPlayerEntity p) {
            BlockPos start = p.getBlockPos();
            ArrayDeque<BlockPos> q = new ArrayDeque<>();
            Set<BlockPos> seen = new HashSet<>();
            q.add(start);
            seen.add(start);
            int count = 0;
            while (!q.isEmpty() && count++ < 200_000) {
                BlockPos b = q.poll();
                if (b.getSquaredDistance(start) > 64 * 64) continue;
                String id = Registries.BLOCK.getId(w.getBlockState(b).getBlock()).getPath();
                if (id.contains("pickle") && Registries.BLOCK.getId(w.getBlockState(b.up()).getBlock()).getPath().contains("water")) return b;
                for (BlockPos n : new BlockPos[]{b.east(), b.west(), b.up(), b.down(), b.north(), b.south()}) {
                    if (seen.contains(n)) continue;
                    String nid = Registries.BLOCK.getId(w.getBlockState(n).getBlock()).getPath();
                    if (nid.contains("water") || nid.contains("air") || nid.contains("pickle")) {
                        seen.add(n);
                        q.add(n);
                    }
                }
            }
            return null;
        }

        @Override
        protected void onTick(MinecraftClient c, ClientPlayerEntity p, ClientWorld w) {
            status = st + " - " + mined + " mined";
            switch (st) {
                case "scan" -> {
                    pickle = bfs(w, p);
                    if (pickle == null) {
                        status = "No sea pickle in reach of water";
                        return;
                    }
                    st = "go";
                }
                case "go" -> {
                    if (p.getAir() <= 20) {
                        st = "surface";
                        holdAttack(c, false);
                        return;
                    }
                    if (!Registries.BLOCK.getId(w.getBlockState(pickle).getBlock()).getPath().contains("pickle")) {
                        holdAttack(c, false);
                        mined++;
                        st = "scan";
                        return;
                    }
                    Vec3d at = Vec3d.ofCenter(pickle);
                    float[] a = MH.angles(p.getEyePos(), at);
                    MH.aimAngles(p, a[0], a[1], 2f);
                    double d = p.getEyePos().distanceTo(at);
                    c.options.forwardKey.setPressed(d > 3.5);
                    c.options.jumpKey.setPressed(d > 3.5 && at.y > p.getEyeY());
                    c.options.sneakKey.setPressed(d > 3.5 && at.y < p.getY() - 1);
                    holdAttack(c, d <= 4.5 && MH.lookingAt(pickle));
                }
                case "surface" -> {
                    Keys.stopMoving(c);
                    c.options.jumpKey.setPressed(true);
                    if (p.getAir() >= p.getMaxAir()) {
                        c.options.jumpKey.setPressed(false);
                        st = "scan";
                    }
                }
                default -> st = "scan";
            }
        }
    }
}
