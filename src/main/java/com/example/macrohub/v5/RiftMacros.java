package com.example.macrohub.v5;

import com.example.ghostbot.Keys;
import com.example.ghostbot.v5.V5Camera;
import com.example.macrohub.MH;
import com.example.macrohub.MacroBase;
import com.example.macrohub.Nuke;
import com.example.macrohub.PacketHooks;
import com.example.macrohub.Setting;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.registry.Registries;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** V5's Rift macros (https://github.com/V5-Client/V5, GPL-3.0, modules/rift). */
public final class RiftMacros {

    private RiftMacros() {
    }

    // ================================================================== Mirrorverse dance room

    public static class Mirrorverse extends MacroBase {
        private static final int MIN_X = -267, MAX_X = -260, MIN_Z = -110, MAX_Z = -102, MIN_Y = 32, MAX_Y = 40;
        private String instruction = "";
        private boolean shift, acted, jumpHeld, punch, exiting;
        private Integer floorY;
        private long lastScan;
        private Vec3d target;

        public Mirrorverse() {
            super("v5mirrorverse", "Mirrorverse Dance", "Rift", "V5's Mirrorverse Dance Macro: does the Rift dance room. Start inside the room, next to the green glass.");
            PacketHooks.TITLES.add(text -> {
                if (!on || exiting || !inRoom()) return;
                String a = text.trim().toLowerCase().replace('’', '\'');
                if (a.isEmpty() || !(a.contains("move") || a.contains("stand") || a.contains("sneak") || a.contains("jump") || a.contains("punch"))) return;
                instruction = a;
                punch = a.equals("punch!");
                if (!a.contains("sneak")) shift = false;
                MinecraftClient.getInstance().options.sneakKey.setPressed(shift);
                acted = false;
            });
        }

        @Override
        protected void addSettings(List<Setting> s) {
        }

        private boolean inRoom() {
            ClientPlayerEntity p = MinecraftClient.getInstance().player;
            if (p == null) return false;
            return p.getX() >= MIN_X && p.getX() <= MAX_X + 1 && p.getZ() >= MIN_Z && p.getZ() <= MAX_Z + 1 && p.getY() >= MIN_Y && p.getY() <= MAX_Y;
        }

        @Override
        protected void onStart(MinecraftClient c) {
            if (!inRoom()) {
                quit(c, "start inside the Mirrorverse dance room.");
                return;
            }
            floorY = null;
            lastScan = 0;
            exiting = false;
            instruction = "";
            shift = acted = jumpHeld = punch = false;
            target = null;
        }

        @Override
        protected void onChat(MinecraftClient c, String msg) {
            if (!exiting && msg.contains("You completed the FULL dance! Amazing!")) {
                exiting = true;
                Keys.releaseAll(c);
            }
        }

        private Vec3d glass(ClientWorld w, ClientPlayerEntity p) {
            int floor = (int) Math.floor(p.getY()) - 1;
            int minY = floorY != null ? floorY : MIN_Y - 2, maxY = floorY != null ? floorY : MAX_Y;
            int[] best = null;
            for (int y = minY; y <= maxY; y++) {
                for (int x = MIN_X; x <= MAX_X; x++) {
                    for (int z = MIN_Z; z <= MAX_Z; z++) {
                        String id = Registries.BLOCK.getId(w.getBlockState(new BlockPos(x, y, z)).getBlock()).getPath();
                        if (!id.endsWith("_stained_glass")) continue;
                        if (floorY != null) return new Vec3d(x + 0.5, y, z + 0.5);
                        if (best == null || Math.abs(y - floor) < Math.abs(best[1] - floor)) best = new int[]{x, y, z};
                    }
                }
            }
            if (best == null) return null;
            floorY = best[1];
            return new Vec3d(best[0] + 0.5, best[1], best[2] + 0.5);
        }

        private double moveTo(MinecraftClient c, ClientPlayerEntity p, double x, double z, double thr) {
            double dx = x - p.getX(), dz = z - p.getZ(), d = Math.hypot(dx, dz);
            Vec3d v = p.getVelocity();
            double toward = d == 0 ? 0 : (dx * v.x + dz * v.z) / d;
            if (d > thr + Math.max(0, toward) * 2.2) MH.walkStraight(c, p, new Vec3d(x, p.getY(), z), false);
            else Keys.stopMoving(c);
            return d;
        }

        @Override
        protected void onTick(MinecraftClient c, ClientPlayerEntity p, ClientWorld w) {
            status = exiting ? "Done - leaving" : instruction.isEmpty() ? "Waiting" : instruction;
            if (jumpHeld) {
                c.options.jumpKey.setPressed(false);
                jumpHeld = false;
            }
            if (!inRoom()) {
                quit(c, "left the dance room.");
                return;
            }
            if (exiting) {
                moveTo(c, p, -263.5, -106.5, 0.15);
                return;
            }
            if (punch) {
                MH.leftClick(c);
                punch = false;
            }
            if (floorY == null && nowMs - lastScan < 200) return;
            lastScan = nowMs;
            Vec3d t = glass(w, p);
            if (t == null) {
                if (target != null) Keys.stopMoving(c);
                target = null;
                return;
            }
            target = t;
            double d = moveTo(c, p, t.x, t.z, 0.5);
            if (instruction.contains("sneak") && d <= 0.5) shift = true;
            c.options.sneakKey.setPressed(shift);
            if (d > 0.5 || instruction.isEmpty()) return;
            if (!acted) {
                if (instruction.contains("jump") && !instruction.contains("don't jump")) {
                    if (Math.hypot(p.getVelocity().x, p.getVelocity().z) > 0.03 || !p.isOnGround()) return;
                    c.options.jumpKey.setPressed(true);
                    jumpHeld = true;
                }
                acted = true;
            }
        }
    }

    // ================================================================== Living Metal nuker

    public static class LivingMetal extends MacroBase {
        private static final double REACH = 4.5;
        private BlockPos target = null;
        private Set<BlockPos> known = new HashSet<>();
        private long chainEnd = 0, moveRetry = 0;
        private boolean pathing = false;

        public LivingMetal() {
            super("v5livingmetal", "Living Metal Nuker", "Rift", "V5's Living Metal Nuker: mines a chain of Living Metal (lapis ore) with normal block breaking.");
        }

        @Override
        protected void addSettings(List<Setting> s) {
            s.add(toggle("rot", "Rotations", "Look at the block while mining", true));
            s.add(toggle("move", "Movement", "Walk toward ores that are out of reach", false));
        }

        @Override
        protected void onStart(MinecraftClient c) {
            target = null;
            known.clear();
            chainEnd = moveRetry = 0;
            pathing = false;
        }

        private static boolean lapis(ClientWorld w, BlockPos b) {
            return w.getBlockState(b).isOf(Blocks.LAPIS_ORE);
        }

        private Set<BlockPos> near(ClientWorld w, BlockPos b) {
            Set<BlockPos> s = new HashSet<>();
            for (BlockPos q : BlockPos.iterate(b.add(-1, -1, -1), b.add(1, 1, 1))) if (lapis(w, q)) s.add(q.toImmutable());
            return s;
        }

        private static double gap(ClientPlayerEntity p, BlockPos b) {
            Vec3d e = p.getEyePos();
            double dx = Math.max(Math.max(b.getX() - e.x, 0), e.x - b.getX() - 1);
            double dy = Math.max(Math.max(b.getY() - e.y, 0), e.y - b.getY() - 1);
            double dz = Math.max(Math.max(b.getZ() - e.z, 0), e.z - b.getZ() - 1);
            return Math.sqrt(dx * dx + dy * dy + dz * dz);
        }

        private BlockPos find(ClientWorld w, ClientPlayerEntity p) {
            boolean move = b("move");
            int r = (int) Math.ceil(move ? 10 : REACH), ry = (int) Math.ceil(REACH + (move ? 2 : 0) + 2);
            BlockPos me = p.getBlockPos(), best = null;
            double closest = move ? 10 : REACH;
            for (BlockPos b : BlockPos.iterate(me.add(-r, -ry, -r), me.add(r, ry, r))) {
                if (!lapis(w, b)) continue;
                double d = gap(p, b);
                if (d < closest) {
                    closest = d;
                    best = b.toImmutable();
                }
            }
            return best;
        }

        @Override
        protected void onTick(MinecraftClient c, ClientPlayerEntity p, ClientWorld w) {
            if (target != null) {
                Set<BlockPos> ores = near(w, target);
                if (!ores.contains(target)) {
                    BlockPos next = null;
                    for (BlockPos o : ores) {
                        if (known.contains(o)) continue;
                        if (gap(p, o) <= REACH) {
                            next = o;
                            break;
                        }
                        if (next == null && b("move")) next = o;
                    }
                    if (next == null) {
                        stopWalking(c);
                        pathing = false;
                        if (chainEnd == 0) chainEnd = nowMs + 250;
                        if (nowMs < chainEnd) return;
                        target = null;
                        known.clear();
                        chainEnd = 0;
                        V5Camera.stop();
                    } else {
                        target = next;
                        known = near(w, next);
                        moveRetry = 0;
                    }
                }
                if (target != null) chainEnd = 0;
            }
            if (target == null) {
                target = find(w, p);
                status = target == null ? "No Living Metal nearby" : "Mining";
                if (target == null) {
                    stopWalking(c);
                    pathing = false;
                    return;
                }
                known = near(w, target);
                moveRetry = 0;
            }
            boolean reach = gap(p, target) <= REACH;
            if (b("move") && !reach) {
                if (pathing) {
                    if (walking(c)) return;
                    pathing = false;
                    moveRetry = nowMs + 250;
                    return;
                }
                if (nowMs >= moveRetry) {
                    walkTo(target, 3.5);
                    pathing = true;
                }
                return;
            }
            if (pathing) {
                stopWalking(c);
                pathing = false;
            }
            if (!reach) return;
            if (b("rot") && !V5Camera.turning()) {
                Vec3d pt = MH.visiblePoint(w, p, target, REACH);
                if (pt == null) pt = Vec3d.ofCenter(target);
                if (MH.angleTo(p, pt) > 3) {
                    float[] a = MH.angles(p.getEyePos(), pt);
                    V5Camera.lookAtAngles(p, a[0], a[1], 2f, null);
                }
            }
            Nuke.vanilla(c, target);
        }
    }
}
