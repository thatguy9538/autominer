package com.example.macrohub.macros;

import com.example.ghostbot.Keys;
import com.example.ghostbot.Walker;
import com.example.ghostbot.v5.V5Camera;
import com.example.ghostbot.v5.V5PathWalker;
import com.example.macrohub.Failsafe;
import com.example.macrohub.Hub;
import com.example.macrohub.HubConfig;
import com.example.macrohub.Macro;
import com.example.macrohub.Setting;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.block.BlockState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.registry.Registries;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Tree chopper for The Park (written for Macro Hub; V5's own Foraging Bot is an unfinished
 * developer test with one hard-coded route, so it wasn't ported). Chops the logs it can reach —
 * lowest first, like V5's ForagingBot scoring (lowest, then least turning, then closest) — and walks
 * with V5's pathfinder to the next tree when nothing's in reach. Works with Treecapitator.
 */
public class ForagingMacro extends Macro {

    private static final List<String> TYPES = List.of("Any", "Oak", "Birch", "Spruce", "Dark Oak", "Acacia", "Jungle");

    private String type = HubConfig.str("forage.type", "Any");
    private int searchRadius = HubConfig.integer("forage.radius", 24);

    private boolean running = false;
    private String status = "";
    private BlockPos target = null;
    private long targetSince = 0, waitUntil = 0;
    private V5PathWalker walker = null;
    private final Map<BlockPos, Long> blacklist = new HashMap<>();
    private int chopped = 0;

    public ForagingMacro() {
        super("foraging", "Tree Chopper", "Foraging", "Chops the trees around you (The Park), lowest logs first, and walks to the "
                + "next tree with V5's pathfinder. Hold your axe (Treecapitator works) and start next to the trees.");
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
    }

    @Override
    public void save() {
        HubConfig.put("forage.type", type);
        HubConfig.put("forage.radius", searchRadius);
        HubConfig.save();
    }

    @Override
    protected void addSettings(List<Setting> s) {
        s.add(new Setting.Choice("Wood", "Which logs to chop", TYPES, () -> type, v -> type = v));
        s.add(new Setting.Number("Search radius", "How far it looks for the next tree", 8, 48, 4, " blocks", () -> searchRadius, v -> searchRadius = v));
        s.add(new Setting.Info(() -> "Logs chopped this run: " + chopped));
    }

    @Override
    public boolean running() {
        return running;
    }

    @Override
    public String status() {
        return status + " (" + chopped + " logs)";
    }

    @Override
    public void start(MinecraftClient c) {
        running = true;
        target = null;
        walker = null;
        chopped = 0;
        blacklist.clear();
        status = "Looking for trees";
    }

    @Override
    public void stop(MinecraftClient c) {
        running = false;
        if (walker != null) walker.stop(c);
        walker = null;
        V5Camera.stop();
        Keys.releaseAll(c);
        c.options.attackKey.setPressed(false);
    }

    private boolean isWanted(BlockState s) {
        if (!s.isIn(BlockTags.LOGS)) return false;
        if (type.equals("Any")) return true;
        String id = Registries.BLOCK.getId(s.getBlock()).getPath();
        return id.contains(type.toLowerCase().replace(' ', '_'));
    }

    private void tick(MinecraftClient c) {
        if (!running) return;
        ClientPlayerEntity p = c.player;
        ClientWorld w = c.world;
        if (p == null || w == null) {
            stop(c);
            return;
        }
        Keys.tick(c);
        String why = Failsafe.check(p);
        if (why != null) {
            stop(c);
            Hub.say(c, "Tree Chopper stopped: " + why + ".");
            return;
        }
        if (c.currentScreen != null) {
            c.options.attackKey.setPressed(false);
            return;
        }
        long now = System.currentTimeMillis();
        blacklist.values().removeIf(t -> t < now);

        // walking to the next tree
        if (walker != null) {
            c.options.attackKey.setPressed(false);
            Walker.Result r = walker.tick(c);
            if (r == Walker.Result.WALKING && reachable(p, w) == null) return;
            walker.stop(c);
            walker = null;
        }

        // chopping
        if (target != null) {
            BlockState s = w.getBlockState(target);
            if (!isWanted(s)) {
                chopped++;
                target = null;
                c.options.attackKey.setPressed(false);
            } else if (now - targetSince > 4000 || eyes(p).distanceTo(Vec3d.ofCenter(target)) > 5.2) {
                blacklist.put(target, now + 10_000);
                target = null;
                c.options.attackKey.setPressed(false);
            } else {
                boolean onIt = c.crosshairTarget instanceof BlockHitResult bh && bh.getType() == HitResult.Type.BLOCK && bh.getBlockPos().equals(target);
                c.options.attackKey.setPressed(onIt && !V5Camera.turning());
                if (!onIt && !V5Camera.turning()) aimAt(p, target);
                status = "Chopping";
                return;
            }
        }

        BlockPos next = reachable(p, w);
        if (next != null) {
            target = next;
            targetSince = now;
            aimAt(p, next);
            status = "Turning to a log";
            return;
        }
        if (now < waitUntil) return;
        BlockPos far = nearestTree(p, w);
        if (far == null) {
            status = "No trees nearby - waiting for them to grow back";
            waitUntil = now + 2000;
            return;
        }
        status = "Walking to the next tree";
        walker = V5PathWalker.to(far, 2.5);
    }

    private static Vec3d eyes(ClientPlayerEntity p) {
        return p.getEyePos();
    }

    private void aimAt(ClientPlayerEntity p, BlockPos b) {
        Vec3d e = eyes(p);
        Vec3d to = Vec3d.ofCenter(b);
        double dx = to.x - e.x, dy = to.y - e.y, dz = to.z - e.z;
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        float pitch = (float) Math.toDegrees(Math.atan2(-dy, Math.hypot(dx, dz)));
        V5Camera.lookAtAngles(p, p.getYaw() + MathHelper.wrapDegrees(yaw - p.getYaw()), pitch, 2f, null);
    }

    /** A log in reach that you can see: lowest first, then least turning, then closest. */
    private BlockPos reachable(ClientPlayerEntity p, ClientWorld w) {
        Vec3d e = eyes(p);
        BlockPos base = BlockPos.ofFloored(e);
        BlockPos best = null;
        double bestScore = Double.MAX_VALUE;
        for (BlockPos b : BlockPos.iterate(base.add(-5, -5, -5), base.add(5, 5, 5))) {
            if (blacklist.containsKey(b) || !isWanted(w.getBlockState(b))) continue;
            Vec3d c = Vec3d.ofCenter(b);
            if (e.distanceTo(c) > 4.5) continue;
            BlockHitResult hit = w.raycast(new RaycastContext(e, c, RaycastContext.ShapeType.OUTLINE, RaycastContext.FluidHandling.NONE, p));
            if (hit.getType() == HitResult.Type.BLOCK && !hit.getBlockPos().equals(b)) continue;
            double dx = c.x - e.x, dz = c.z - e.z;
            float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
            double turn = Math.abs(MathHelper.wrapDegrees(yaw - p.getYaw()));
            double score = b.getY() * 1000 + turn + e.distanceTo(c);
            if (score < bestScore) {
                bestScore = score;
                best = b.toImmutable();
            }
        }
        return best;
    }

    /** The bottom log of the nearest tree within the search radius. */
    private BlockPos nearestTree(ClientPlayerEntity p, ClientWorld w) {
        BlockPos base = p.getBlockPos();
        BlockPos best = null;
        double bestD = Double.MAX_VALUE;
        int r = searchRadius;
        for (BlockPos b : BlockPos.iterate(base.add(-r, -6, -r), base.add(r, 12, r))) {
            if (blacklist.containsKey(b) || !isWanted(w.getBlockState(b))) continue;
            if (isWanted(w.getBlockState(b.down()))) continue;            // only the bottom of a trunk
            double d = b.getSquaredDistance(base);
            if (d < bestD) {
                bestD = d;
                best = b.toImmutable();
            }
        }
        return best;
    }
}
