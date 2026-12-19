package com.example.macrohub;

import com.example.ghostbot.v5.V5Camera;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;

/**
 * One Etherwarp (Aspect of the Void + sneak + right-click): hold the AOTV, sneak, turn to the top of
 * the block, use it, wait to land. Based on V5's {@code utils/Etherwarp.js} (GPL-3.0).
 */
public class Ether {

    public enum Result { WORKING, DONE, FAILED }

    public static final double RANGE = 57;

    private enum Phase { PREP, AIM, WAIT }

    public final BlockPos target;
    private Phase phase = Phase.PREP;
    private long since = System.currentTimeMillis();
    private int tries = 0, prevSlot = -1;
    public String why = "";

    public Ether(BlockPos target) {
        this.target = target.toImmutable();
    }

    public static boolean hasAotv(ClientPlayerEntity p) {
        return MH.hotbar(p, "Aspect of the Void", "ASPECT_OF_THE_VOID", "Etherwarp Conduit") >= 0;
    }

    /**
     * A point on the block you can see from your sneaking eyes (top first, then the sides - like V5,
     * etherwarp lands on top of whatever face you hit), if the two blocks above it are free.
     */
    public static Vec3d aimPoint(ClientWorld w, ClientPlayerEntity p, BlockPos b) {
        Vec3d eye = new Vec3d(p.getX(), p.getY() + 1.62 - 0.08, p.getZ());
        if (w.getBlockState(b).getCollisionShape(w, b).isEmpty()) return null;
        if (!w.getBlockState(b.up()).getCollisionShape(w, b.up()).isEmpty()) return null;
        if (!w.getBlockState(b.up(2)).getCollisionShape(w, b.up(2)).isEmpty()) return null;
        if (eye.distanceTo(Vec3d.ofCenter(b)) > RANGE) return null;
        double[] o = {0.5, 0.2, 0.8};
        java.util.List<Vec3d> pts = new java.util.ArrayList<>();
        for (double a : o) for (double c : o) pts.add(new Vec3d(b.getX() + a, b.getY() + 0.999, b.getZ() + c));   // top
        for (double a : o) for (double c : o) {
            pts.add(new Vec3d(b.getX() + 0.001, b.getY() + c, b.getZ() + a));
            pts.add(new Vec3d(b.getX() + 0.999, b.getY() + c, b.getZ() + a));
            pts.add(new Vec3d(b.getX() + a, b.getY() + c, b.getZ() + 0.001));
            pts.add(new Vec3d(b.getX() + a, b.getY() + c, b.getZ() + 0.999));
        }
        for (Vec3d pt : pts) {
            if (eye.distanceTo(pt) > RANGE) continue;
            BlockHitResult hit = w.raycast(new RaycastContext(eye, pt.add(pt.subtract(eye).normalize().multiply(0.05)), RaycastContext.ShapeType.OUTLINE, RaycastContext.FluidHandling.NONE, p));
            if (hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(b)) return pt;
        }
        return null;
    }

    /** True when the camera points at the target block (up to etherwarp range). */
    private boolean lookingAtTop(ClientPlayerEntity p) {
        HitResult h = p.raycast(RANGE + 4, 1f, false);
        return h instanceof BlockHitResult bh && h.getType() == HitResult.Type.BLOCK && bh.getBlockPos().equals(target);
    }

    public boolean landed(ClientPlayerEntity p) {
        return Math.abs(p.getX() - (target.getX() + 0.5)) < 1.2 && Math.abs(p.getZ() - (target.getZ() + 0.5)) < 1.2 && Math.abs(p.getY() - (target.getY() + 1)) < 1.5;
    }

    public Result tick(MinecraftClient c) {
        ClientPlayerEntity p = c.player;
        ClientWorld w = c.world;
        if (p == null || w == null) return Result.FAILED;
        long now = System.currentTimeMillis();
        switch (phase) {
            case PREP -> {
                if (prevSlot < 0) prevSlot = p.getInventory().getSelectedSlot();
                if (!MH.hold(p, "Aspect of the Void", "ASPECT_OF_THE_VOID", "Etherwarp Conduit")) {
                    why = "no Aspect of the Void in your hotbar";
                    return Result.FAILED;
                }
                c.options.sneakKey.setPressed(true);
                if (now - since > 120) {
                    phase = Phase.AIM;
                    since = now;
                }
            }
            case AIM -> {
                c.options.sneakKey.setPressed(true);
                Vec3d pt = aimPoint(w, p, target);
                if (pt == null) {
                    why = "can't see where to land";
                    return finish(c, Result.FAILED);
                }
                MH.aim(p, pt, 2.2f);
                // the crosshair only reaches 4.5 blocks, so check what a long ray along the view hits
                if (!V5Camera.turning() && lookingAtTop(p) && now - since > 80) {
                    Failsafe.expectTeleport(3000);
                    MH.useItem(c);
                    phase = Phase.WAIT;
                    since = now;
                } else if (now - since > 2500) {
                    why = "couldn't aim at the block";
                    return finish(c, Result.FAILED);
                }
            }
            case WAIT -> {
                if (landed(p)) return finish(c, Result.DONE);
                if (now - since > 1400) {
                    if (++tries >= 3) {
                        why = "etherwarp didn't go through";
                        return finish(c, Result.FAILED);
                    }
                    phase = Phase.AIM;
                    since = now;
                }
            }
        }
        return Result.WORKING;
    }

    private Result finish(MinecraftClient c, Result r) {
        c.options.sneakKey.setPressed(false);
        return r;
    }

    public void cancel(MinecraftClient c) {
        c.options.sneakKey.setPressed(false);
    }
}
