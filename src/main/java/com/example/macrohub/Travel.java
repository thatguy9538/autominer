package com.example.macrohub;

import com.example.ghostbot.Walker;
import com.example.ghostbot.v5.V5PathWalker;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.util.math.BlockPos;

/** Gets you onto a waypoint block: Etherwarp if you can see it and have an AOTV, otherwise V5 pathfinding. */
public class Travel {

    public enum Result { WORKING, DONE, FAILED }

    private final BlockPos target;
    private final boolean etherwarp;
    private Ether ether;
    private V5PathWalker walker;
    private boolean triedEther = false;
    public String why = "";

    public Travel(BlockPos standOn, boolean etherwarp) {
        this.target = standOn.toImmutable();
        this.etherwarp = etherwarp;
    }

    public static boolean at(ClientPlayerEntity p, BlockPos standOn) {
        return Math.abs(p.getX() - (standOn.getX() + 0.5)) < 1.3 && Math.abs(p.getZ() - (standOn.getZ() + 0.5)) < 1.3
                && Math.abs(p.getY() - (standOn.getY() + 1)) < 1.6;
    }

    public Result tick(MinecraftClient c) {
        ClientPlayerEntity p = c.player;
        if (p == null || c.world == null) return Result.FAILED;
        if (walker == null && ether == null && at(p, target)) return Result.DONE;
        if (ether == null && walker == null && etherwarp && !triedEther && Ether.hasAotv(p) && Ether.aimPoint(c.world, p, target) != null) {
            ether = new Ether(target);
            triedEther = true;
        }
        if (ether != null) {
            Ether.Result r = ether.tick(c);
            if (r == Ether.Result.WORKING) return Result.WORKING;
            ether = null;
            if (r == Ether.Result.DONE) return Result.DONE;
        }
        if (walker == null) walker = V5PathWalker.to(target.up(), 1.2);
        Walker.Result r = walker.tick(c);
        if (r == Walker.Result.WALKING) return Result.WORKING;
        walker.stop(c);
        walker = null;
        if (r == Walker.Result.FAILED && !at(p, target)) {
            why = "couldn't find a way to " + target.toShortString();
            Advisor.event("travelfail");
            return Result.FAILED;
        }
        return Result.DONE;
    }

    public void cancel(MinecraftClient c) {
        if (walker != null) walker.stop(c);
        if (ether != null) ether.cancel(c);
        walker = null;
        ether = null;
    }
}
