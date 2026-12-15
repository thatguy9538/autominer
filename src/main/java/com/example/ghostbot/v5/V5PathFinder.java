package com.example.ghostbot.v5;

import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.function.Predicate;

/**
 * V5's "Swift" walking pathfinder, ported to Java.
 *
 * <p>Ported from V5Loader's native pathfinder ({@code NativeSrc/src/pathfinder.cpp},
 * {@code pathfinder_runtime_common.inl}, {@code pathfinder_runtime_walk.inl}, {@code common.hpp};
 * https://github.com/V5-Client/V5Loader, GPL-3.0, by the V5 contributors):
 * <ul>
 *   <li>weighted A* (heuristic weight 1.05) over 16 moves: 4 straight, 4 diagonal (no corner
 *       cutting), 4 one-block climbs and 4 drops of up to 20 blocks;</li>
 *   <li>costs are in ticks: sprinting a block takes 1/0.2806 ticks, a diagonal √2 of that,
 *       a jump up 28 + 6 (momentum lost) + one block, a slab/stair step 1.1 blocks, a drop its
 *       real falling time under Minecraft gravity + 2 ticks to recover, extra for drops over 3;</li>
 *   <li>every step also pays for being near a ledge (up to 24) or a wall (up to 17), measured
 *       out to 6 blocks along 8 directions, so routes keep to the middle of open ground;
 *       standing in liquid costs 20 more;</li>
 *   <li>"avoid zones": temporary extra cost around a spot (used after getting stuck).</li>
 * </ul>
 * Changes for Ghost Bot: the goal can be any spot matching a test (with a target point for the
 * heuristic), the search runs a few milliseconds per tick instead of on a native thread, and if
 * the goal isn't reached it returns the path to the explored spot closest to the target.
 */
public final class V5PathFinder {

    // ---- ActionCosts (common.hpp)
    static final float INF_COST = 1e6f;
    static final float SPRINT_ONE_BLOCK_TIME = 1.0f / 0.2806f;
    static final float SPRINT_DIAGONAL_TIME = SPRINT_ONE_BLOCK_TIME * 1.41421356f;
    static final float MOMENTUM_LOSS_PENALTY = 6.0f;
    static final float SLAB_ASCENT_TIME = SPRINT_ONE_BLOCK_TIME * 1.1f;
    static final float WALK_OFF_EDGE_TIME = SPRINT_ONE_BLOCK_TIME * 0.5f;
    static final float LAND_RECOVERY_TIME = 2.0f;
    static final float JUMP_UP_ONE_BLOCK_TIME = 28.0f + MOMENTUM_LOSS_PENALTY + SPRINT_ONE_BLOCK_TIME;
    private static final float[] FALL_TIMES = new float[257];

    static {
        float dist = 0, vel = 0;
        int tick = 0;
        for (int target = 1; target <= 256; target++) {
            while (dist < target) {
                vel = (vel - 0.08f) * 0.98f;
                dist -= vel;
                tick++;
            }
            FALL_TIMES[target] = tick;
        }
    }

    static float fallTime(int blocks) {
        if (blocks <= 0) return 0;
        if (blocks >= FALL_TIMES.length) return INF_COST;
        return FALL_TIMES[blocks] + LAND_RECOVERY_TIME;
    }

    // ---- pathfinder_runtime.hpp
    private static final int MAX_DIST = 6;
    private static final float[] EDGE_PENALTIES = {24.0f, 19.5f, 16.0f, 11.5f, 5.5f, 3.7f, 0.5f};
    private static final float[] WALL_PENALTIES = {17.0f, 13.5f, 11.0f, 6.5f, 3.0f, 1.5f, 0.2f};
    private static final int[] DX = {0, 0, 1, -1, 1, -1, 1, -1};
    private static final int[] DZ = {-1, 1, 0, 0, -1, -1, 1, 1};
    private static final int[][] WALK_MOVES = {
            {0, 0, -1}, {0, 0, 1}, {1, 0, 0}, {-1, 0, 0},
            {1, 0, -1}, {-1, 0, -1}, {1, 0, 1}, {-1, 0, 1},
            {0, 1, -1}, {0, 1, 1}, {1, 1, 0}, {-1, 1, 0},
            {0, -1, -1}, {0, -1, 1}, {1, -1, 0}, {-1, -1, 0},
    };
    private static final float HEURISTIC_WEIGHT = 1.05f;

    /** A temporary cost bump around a spot (V5's AvoidZone). */
    public record AvoidZone(int x, int y, int z, int radiusSq, int maxYDiff, float penalty) {
    }

    private static final class Node {
        final int x, y, z;
        float g = Float.POSITIVE_INFINITY, h;
        Node parent;

        Node(int x, int y, int z) {
            this.x = x;
            this.y = y;
            this.z = z;
        }
    }

    private record Open(Node node, float f) {
    }

    private final World world;
    private final Predicate<BlockPos> goal;
    private final int tx, ty, tz;
    private final int maxIterations;
    private final List<AvoidZone> avoid;
    private final BlockPos.Mutable m = new BlockPos.Mutable();
    private final Map<Long, Integer> flagCache = new HashMap<>();
    private final Map<Long, Float> penaltyCache = new HashMap<>();
    private final Map<Long, Node> nodes = new HashMap<>();
    private final PriorityQueue<Open> open = new PriorityQueue<>((a, b) -> Float.compare(a.f, b.f));
    private Node start, found, closest;
    private float closestH = Float.POSITIVE_INFINITY;
    private int iterations = 0;
    private boolean done = false;

    /**
     * @param start  feet position to start from
     * @param goal   which feet positions count as arrived
     * @param target where the goal is (for the heuristic and for a partial path)
     */
    public V5PathFinder(World world, BlockPos start, Predicate<BlockPos> goal, BlockPos target,
                        int maxIterations, List<AvoidZone> avoid) {
        this.world = world;
        this.goal = goal;
        this.tx = target.getX();
        this.ty = target.getY();
        this.tz = target.getZ();
        this.maxIterations = maxIterations;
        this.avoid = avoid == null ? List.of() : avoid;
        Node s = node(start.getX(), start.getY(), start.getZ());
        s.g = 0;
        this.start = s;
        closest = s;
        closestH = s.h;
        open.add(new Open(s, s.h));
    }

    public boolean done() {
        return done;
    }

    public int iterations() {
        return iterations;
    }

    /** Searches for up to {@code millis} ms; true once finished. */
    public boolean step(double millis) {
        long end = System.nanoTime() + (long) (millis * 1e6);
        int n = 0;
        while (!done) {
            if ((++n & 63) == 0 && System.nanoTime() > end) break;
            if (open.isEmpty() || iterations >= maxIterations) {
                done = true;
                break;
            }
            Open o = open.poll();
            Node cur = o.node;
            if (o.f > cur.g + cur.h + 1e-3f) continue;              // stale entry
            iterations++;
            if (goal.test(new BlockPos(cur.x, cur.y, cur.z))) {
                found = cur;
                done = true;
                break;
            }
            if (cur.h < closestH) {
                closestH = cur.h;
                closest = cur;
            }
            for (int[] mv : WALK_MOVES) {
                float[] cost = new float[1];
                int[] to = move(cur, mv[0], mv[1], mv[2], cost);
                if (to == null || cost[0] >= INF_COST) continue;
                Node nb = node(to[0], to[1], to[2]);
                float g = cur.g + cost[0] + avoidPenalty(nb.x, nb.y, nb.z);
                if (g < nb.g) {
                    nb.g = g;
                    nb.parent = cur;
                    open.add(new Open(nb, g + nb.h));
                }
            }
        }
        return done;
    }

    /** Feet positions from start to goal (or to the closest spot reached); null if none. */
    public List<BlockPos> result() {
        Node end = found != null ? found : (closest != start ? closest : null);
        if (end == null) return null;
        List<BlockPos> out = new ArrayList<>();
        for (Node n = end; n != null; n = n.parent) out.add(new BlockPos(n.x, n.y, n.z));
        Collections.reverse(out);
        return out;
    }

    public boolean reachedGoal() {
        return found != null;
    }

    private Node node(int x, int y, int z) {
        long k = BlockPos.asLong(x, y, z);
        Node n = nodes.get(k);
        if (n == null) {
            n = new Node(x, y, z);
            n.h = heuristic(x, y, z) * HEURISTIC_WEIGHT;
            nodes.put(k, n);
        }
        return n;
    }

    // ---- moves (pathfinder_runtime_walk.inl)

    private int[] move(Node c, int dx, int dy, int dz, float[] cost) {
        if (dy == 0) return dx == 0 || dz == 0 ? traverse(c, dx, dz, cost) : diagonal(c, dx, dz, cost);
        return dy > 0 ? ascend(c, dx, dz, cost) : descend(c, dx, dz, cost);
    }

    private int[] traverse(Node c, int dx, int dz, float[] cost) {
        int x = c.x + dx, z = c.z + dz;
        if (!isSafe(x, c.y, z)) return null;
        cost[0] = SPRINT_ONE_BLOCK_TIME + pathPenalty(x, c.y, z);
        return new int[]{x, c.y, z};
    }

    private int[] diagonal(Node c, int dx, int dz, float[] cost) {
        int x = c.x + dx, z = c.z + dz;
        if (!passable(x, c.y, c.z) || !passable(c.x, c.y, z)) return null;
        if (!passable(x, c.y + 1, c.z) || !passable(c.x, c.y + 1, z)) return null;
        if (!isSafe(x, c.y, z)) return null;
        cost[0] = SPRINT_DIAGONAL_TIME + pathPenalty(x, c.y, z);
        return new int[]{x, c.y, z};
    }

    private int[] ascend(Node c, int dx, int dz, float[] cost) {
        int x = c.x + dx, z = c.z + dz;
        if (!V5Blocks.passable(flags(c.x, c.y + 2, c.z))) return null;
        int destSupport = flags(x, c.y, z);
        if (!V5Blocks.has(destSupport, V5Blocks.SOLID) || V5Blocks.has(destSupport, V5Blocks.FENCE_LIKE)) return null;
        if (!V5Blocks.passable(flags(x, c.y + 1, z)) || !V5Blocks.passable(flags(x, c.y + 2, z))) return null;
        int srcSupport = flags(c.x, c.y - 1, c.z);
        boolean srcBottom = V5Blocks.has(srcSupport, V5Blocks.SLAB_BOTTOM);
        boolean destBottom = V5Blocks.has(destSupport, V5Blocks.SLAB_BOTTOM);
        if (srcBottom && !destBottom) return null;
        boolean stair = V5Blocks.has(srcSupport, V5Blocks.STAIRS_BOTTOM) || V5Blocks.has(destSupport, V5Blocks.STAIRS_BOTTOM);
        float base = destBottom || stair ? SLAB_ASCENT_TIME : JUMP_UP_ONE_BLOCK_TIME;
        cost[0] = base + pathPenalty(x, c.y + 1, z);
        return new int[]{x, c.y + 1, z};
    }

    private int[] descend(Node c, int dx, int dz, float[] cost) {
        int x = c.x + dx, z = c.z + dz;
        if (!passable(x, c.y + 1, z) || !passable(x, c.y, z) || !passable(x, c.y - 1, z)) return null;
        for (int drop = 1; drop <= 20; drop++) {
            int floorY = c.y - drop - 1;
            int ff = flags(x, floorY, z);
            if (V5Blocks.passable(ff)) continue;
            if (!V5Blocks.has(ff, V5Blocks.SOLID)) return null;
            int destY = floorY + 1;
            float total = WALK_OFF_EDGE_TIME + fallTime(drop);
            if (drop > 3) total += (drop - 3) * (drop - 3) * 2.0f;
            cost[0] = total + pathPenalty(x, destY, z);
            return new int[]{x, destY, z};
        }
        return null;
    }

    // ---- world checks and penalties (pathfinder_runtime_common.inl)

    int flags(int x, int y, int z) {
        long k = BlockPos.asLong(x, y, z);
        Integer f = flagCache.get(k);
        if (f == null) {
            f = V5Blocks.at(world, m, x, y, z);
            flagCache.put(k, f);
        }
        return f;
    }

    private boolean passable(int x, int y, int z) {
        return V5Blocks.passable(flags(x, y, z));
    }

    boolean isSafe(int x, int y, int z) {
        return V5Blocks.has(flags(x, y - 1, z), V5Blocks.SOLID) && passable(x, y, z) && passable(x, y + 1, z);
    }

    private float heuristic(int x, int y, int z) {
        float sprint = SPRINT_ONE_BLOCK_TIME, diag = SPRINT_DIAGONAL_TIME;
        float fallPerBlock = fallTime(2) * 0.5f, jumpPerBlock = JUMP_UP_ONE_BLOCK_TIME;
        float reluctance = sprint * 0.35f;
        long dx = Math.abs((long) x - tx), dz = Math.abs((long) z - tz), dy = (long) y - ty;
        long mn = Math.min(dx, dz), mx = Math.max(dx, dz);
        float h = mn * diag + (mx - mn) * sprint;
        if (dy != 0) {
            float ady = Math.abs(dy);
            h += dy > 0 ? dy * fallPerBlock : ady * jumpPerBlock;
            h += ady * reluctance;
        }
        return h;
    }

    private float avoidPenalty(int x, int y, int z) {
        float p = 0;
        for (AvoidZone a : avoid) {
            if (Math.abs(y - a.y) > a.maxYDiff) continue;
            long dx = x - a.x, dz = z - a.z, d2 = dx * dx + dz * dz;
            if (d2 > a.radiusSq) continue;
            float norm = a.radiusSq <= 1 ? 0 : (float) d2 / a.radiusSq;
            p += a.penalty * Math.max(0.2f, 1 - norm);
        }
        return p;
    }

    private boolean isStepDirection(int x, int y, int z, int dx, int dz) {
        int nx = x + dx, nz = z + dz;
        int upper = flags(nx, y, nz);
        if ((V5Blocks.has(upper, V5Blocks.STAIRS_BOTTOM) || V5Blocks.has(upper, V5Blocks.SLAB_BOTTOM))
                && V5Blocks.has(upper, V5Blocks.SOLID) && passable(nx, y + 1, nz) && passable(nx, y + 2, nz)) {
            return true;
        }
        int lower = flags(nx, y - 2, nz);
        return (V5Blocks.has(lower, V5Blocks.STAIRS_BOTTOM) || V5Blocks.has(lower, V5Blocks.SLAB_BOTTOM))
                && V5Blocks.has(lower, V5Blocks.SOLID) && passable(nx, y - 1, nz) && V5Blocks.passable(upper);
    }

    private int directionMask(int x, int y, int z) {
        int mask = 0;
        for (int d = 0; d < 8; d++) if (!isStepDirection(x, y, z, DX[d], DZ[d])) mask |= 1 << d;
        return mask == 0 ? 0xFF : mask;
    }

    private boolean isEdge(int x, int y, int z) {
        return !V5Blocks.has(flags(x, y, z), V5Blocks.SOLID) && !V5Blocks.has(flags(x, y - 1, z), V5Blocks.SOLID)
                && !V5Blocks.has(flags(x, y - 2, z), V5Blocks.SOLID);
    }

    private boolean isWall(int x, int y, int z) {
        int head = flags(x, y + 1, z);
        boolean wall = V5Blocks.has(head, V5Blocks.BLOCKING_WALL);
        if (!wall && V5Blocks.has(head, V5Blocks.SOLID)) {
            int feet = flags(x, y, z);
            wall = V5Blocks.has(head, V5Blocks.SLAB_TOP)
                    || (!V5Blocks.has(feet, V5Blocks.SLAB_BOTTOM) && !V5Blocks.has(feet, V5Blocks.STAIRS_BOTTOM));
        } else if (!wall) {
            wall = V5Blocks.has(flags(x, y, z), V5Blocks.BLOCKING_WALL);
        }
        return wall;
    }

    float pathPenalty(int x, int y, int z) {
        long k = BlockPos.asLong(x, y, z);
        Float cached = penaltyCache.get(k);
        if (cached != null) return cached;
        int mask = directionMask(x, y, z);
        int edgeDist = MAX_DIST, wallDist = MAX_DIST;
        for (int d = 0; d < 8; d++) {
            if ((mask & (1 << d)) == 0) continue;
            int rayEdge = MAX_DIST, rayWall = MAX_DIST, cx = x, cz = z;
            for (int s = 1; s <= MAX_DIST && (rayEdge == MAX_DIST || rayWall == MAX_DIST); s++) {
                cx += DX[d];
                cz += DZ[d];
                if (rayEdge == MAX_DIST && isEdge(cx, y, cz)) rayEdge = s - 1;
                if (rayWall == MAX_DIST && isWall(cx, y, cz)) rayWall = s - 1;
            }
            edgeDist = Math.min(edgeDist, rayEdge);
            wallDist = Math.min(wallDist, rayWall);
            if (edgeDist == 0 && wallDist == 0) break;
        }
        float v = EDGE_PENALTIES[Math.min(Math.max(edgeDist, 0), MAX_DIST)] + WALL_PENALTIES[Math.min(Math.max(wallDist, 0), MAX_DIST)];
        if (V5Blocks.has(flags(x, y, z), V5Blocks.FLUID)) v += 20;
        if (V5Blocks.has(flags(x, y + 1, z), V5Blocks.FLUID)) v += 20;
        penaltyCache.put(k, v);
        return v;
    }
}
