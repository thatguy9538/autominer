package com.example.ghostbot;

import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.Entity;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * The kill queue: which ghosts to kill next, in which order, worked out ahead of time so the bot
 * never stops to think after a kill.
 *
 * <p>Every few ticks it takes the ghosts that are quickest to reach (up to {@link #MAX_PLANNED})
 * and tries every order of them. An order's cost is the sum of the times at which each ghost
 * would be reached ("most kills soonest"): an order that kills three close ghosts and then walks
 * to a far one beats one that walks to the far one first. Time to reach a ghost is the walk
 * (sprint speed, minus attack reach), plus the camera turn at the bot's turn speed, plus about
 * how long a kill takes. Planning starts from where the current fight ends (the current target),
 * facing the way you'd be facing then. Ghosts move slowly, so a plan stays good for the quarter
 * second until the next one.
 */
public final class KillPlan {

    private KillPlan() {
    }

    /** At most this many ghosts are ordered exactly (7! = 5040 orders, a fraction of a millisecond). */
    static final int MAX_PLANNED = 7;
    /** Re-plan every this many ticks. */
    static final int REPLAN_TICKS = 5;
    /** Blocks per second while sprinting. */
    static final double SPEED = 5.6;
    /** Seconds a ghost takes to kill once you're on it (rough; only shifts all costs). */
    static final double KILL_TIME = 0.6;

    private static final List<Entity> queue = new ArrayList<>();
    private static int ticks = 0;

    /** The planned order (not including the current target). */
    public static List<Entity> queue() {
        return Collections.unmodifiableList(queue);
    }

    public static void clear() {
        queue.clear();
        ticks = 0;
    }

    /** Re-plans every few ticks, or right away when asked. */
    static void update(ClientPlayerEntity p, Entity current, List<Entity> ghosts, Set<UUID> skip, boolean force) {
        if (!force && ++ticks < REPLAN_TICKS && queueStillValid(ghosts)) return;
        ticks = 0;
        plan(p, current, ghosts, skip);
    }

    /** The next ghost to go for: the head of the queue if it's still there, else null. */
    static Entity next(List<Entity> ghosts, Set<UUID> skip) {
        while (!queue.isEmpty()) {
            Entity e = queue.remove(0);
            if (ghosts.contains(e) && !skip.contains(e.getUuid())) return e;
        }
        return null;
    }

    private static boolean queueStillValid(List<Entity> ghosts) {
        for (Entity e : queue) if (!ghosts.contains(e)) return false;
        return true;
    }

    private static void plan(ClientPlayerEntity p, Entity current, List<Entity> ghosts, Set<UUID> skip) {
        queue.clear();
        // where and facing which way the next leg starts
        Vec3d start = current != null ? Combat.pos(current) : new Vec3d(p.getX(), p.getY(), p.getZ());
        float startYaw = current != null ? yawTo(new Vec3d(p.getX(), p.getY(), p.getZ()), start, p.getYaw()) : p.getYaw();
        double turnSpeed = Math.max(60, GhostBotClient.turnSpeed);

        List<Entity> candidates = new ArrayList<>();
        for (Entity e : ghosts) if (e != current && !skip.contains(e.getUuid())) candidates.add(e);
        if (candidates.isEmpty()) return;
        // keep the ones quickest to reach from the start
        candidates.sort(Comparator.comparingDouble(e -> legTime(start, startYaw, Combat.pos(e), turnSpeed)));
        if (candidates.size() > MAX_PLANNED) candidates = new ArrayList<>(candidates.subList(0, MAX_PLANNED));

        int n = candidates.size();
        Vec3d[] pos = new Vec3d[n];
        for (int i = 0; i < n; i++) pos[i] = Combat.pos(candidates.get(i));

        int[] order = new int[n], best = new int[n];
        for (int i = 0; i < n; i++) order[i] = best[i] = i;
        double[] bestCost = {Double.MAX_VALUE};
        boolean[] used = new boolean[n];
        search(order, used, 0, start, startYaw, 0, 0, pos, turnSpeed, best, bestCost);
        for (int i : best) queue.add(candidates.get(i));
    }

    /** Depth-first over all orders, cutting branches that are already worse than the best. */
    private static void search(int[] order, boolean[] used, int depth, Vec3d at, float yaw, double time, double cost,
                               Vec3d[] pos, double turnSpeed, int[] best, double[] bestCost) {
        if (cost >= bestCost[0]) return;
        int n = pos.length;
        if (depth == n) {
            bestCost[0] = cost;
            System.arraycopy(order, 0, best, 0, n);
            return;
        }
        for (int i = 0; i < n; i++) {
            if (used[i]) continue;
            double t = time + legTime(at, yaw, pos[i], turnSpeed) + KILL_TIME;
            used[i] = true;
            order[depth] = i;
            search(order, used, depth + 1, pos[i], yawTo(at, pos[i], yaw), t, cost + t, pos, turnSpeed, best, bestCost);
            used[i] = false;
        }
    }

    /** Seconds to get from {@code from} (facing {@code yaw}) into reach of a ghost at {@code to}. */
    static double legTime(Vec3d from, float yaw, Vec3d to, double turnSpeed) {
        double dx = to.x - from.x, dz = to.z - from.z, dy = to.y - from.y;
        double flat = Math.sqrt(dx * dx + dz * dz);
        double walk = Math.max(0, flat - Combat.ATTACK_REACH + 0.5) / SPEED + Math.abs(dy) * 0.25;
        float turn = Math.abs(MathHelper.wrapDegrees(yawTo(from, to, yaw) - yaw));
        return walk + turn / turnSpeed;
    }

    private static float yawTo(Vec3d from, Vec3d to, float fallback) {
        double dx = to.x - from.x, dz = to.z - from.z;
        if (dx * dx + dz * dz < 1e-4) return fallback;
        return (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0);
    }
}
