package com.example.ghostbot.v5;

import com.example.ghostbot.Keys;
import com.example.ghostbot.Mover;
import com.example.ghostbot.Walker;
import net.minecraft.block.BlockState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.Entity;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * V5's path walker, ported to Java: walk with W + sprint held and steer only with the camera.
 *
 * <p>Ported from V5 (https://github.com/V5-Client/V5, GPL-3.0, by the V5 contributors):
 * <ul>
 *   <li>{@code utils/pathfinder/PathSpline.js}: the path is resampled every 0.4 blocks and turned
 *       into "look points" at eye height, spaced 0.25–4.5 blocks apart (closer in bends), pushed
 *       outward on bends so corners are taken wide, and pulled back out of blocks;</li>
 *   <li>{@code PathWalker/PathRotations.js}: every frame the camera aims at a look point 1.1–3.5
 *       blocks ahead along the path (shorter on bends or when off the path), skipping points that
 *       aren't visible, would make it look steeply up, or turn more than 50° from the way ahead. The
 *       target angle moves with a dead zone and smoothing, and the camera follows it with a damped
 *       spring (PD control, velocity and acceleration limits), with a turn boost at the start;
 *       progress along the path uses where the player will be ({@code PathPrediction.js});</li>
 *   <li>{@code PathWalker/PathJumps.js}: jumps up steps just before reaching them, jumps small gaps,
 *       jumps blocks in the way that aren't stairs/slabs, never under a low ceiling, and swims up
 *       in water;</li>
 *   <li>{@code PathWalker/PathRecovery.js} + {@code PathFinder.js}: stuck for 10 ticks → jump,
 *       22 → look much closer, 44 → back up 15 ticks and plan again with "avoid zones" in front of
 *       where it got stuck; no progress along the path for 35 ticks → plan again.</li>
 * </ul>
 * Path search: {@link V5PathFinder}. Keys go through Ghost Bot's {@link Keys} (human key timing).
 */
public class V5PathWalker implements Mover {

    // ---- PathRotations constants
    private static final double MIN_LOOKAHEAD = 1.1, MAX_LOOKAHEAD = 3.5, RECOVERY_MIN_LOOKAHEAD = 0.1;
    private static final double PROXIMITY_THRESHOLD = 4.0, COMPLETION_RADIUS = 1.9;
    private static final double BASE_KP = 0.05, KD = 0.55, MAX_VELOCITY = 8.0, ACCEL_LIMIT = 1.2;
    private static final double SETTLE_THRESHOLD = 0.15, PITCH_DEADZONE = 1.8, YAW_DEADZONE = 1.2, SMOOTH_FACTOR = 0.1;
    private static final double MAX_LOOK_DISTANCE = 0.8, LOOKAHEAD_STEP = 0.4, RECOVERY_LOOKAHEAD_STEP = 0.15;
    private static final double MAX_DIRECTION_DIVERGENCE = 50.0, MAX_UPWARD_PITCH = -45.0;
    private static final int PREDICTION_TICKS = 10;
    private static final double PREDICTION_MIN_SPEED_XZ = 0.05, PREDICTION_MAX_ADVANCE_GROUND = 0.9, PREDICTION_MAX_ADVANCE_AIR = 2.4;
    private static final double ENTITY_TRACK_DISTANCE = 8, ENTITY_BLEND_RATE = 0.08, MIN_HORIZONTAL_LOOK = 1.2, MAX_AIR_TURN = 90;
    private static final double EYE = 1.62;

    private static final int MAX_RECALCULATE = 6;
    private static final int MAX_ITERATIONS = 80_000;
    private static final double SEARCH_MS_PER_TICK = 4.0;

    private static V5PathWalker active = null;

    /** Is a V5 walker steering the camera right now? */
    public static boolean steering() {
        V5PathWalker w = active;
        return w != null && w.rotationActive;
    }

    /** Once per frame (FrameMixin). */
    public static void frameAll() {
        V5PathWalker w = active;
        if (w != null) w.frame();
    }

    private final Predicate<BlockPos> goal;
    private final BlockPos toward;
    private V5PathFinder search;
    private List<BlockPos> path;               // feet positions
    private boolean partial;
    private List<double[]> look;               // look points
    private final List<V5PathFinder.AvoidZone> avoid = new ArrayList<>();
    private int avoidTtl = 0;
    private int recalcs = 0;
    private Entity entityTarget;

    // rotations state
    private boolean rotationActive = false, complete = false;
    private double pathPos = 0, smoothedLookahead = MAX_LOOKAHEAD, curvature = 0;
    private Double lookaheadOverride = null;
    private int lookaheadOverrideTicks = 0;
    private double yawVel = 0, pitchVel = 0, rawYaw, rawPitch, curYaw, curPitch;
    private double initialTurnBoostTicks = 0;
    private long lastFrame = 0, unseenSince = 0;
    private double unseenStartPos = 0, entityBlend = 0;
    private double[] lastEntityPoint = null;

    // movement / recovery
    private int forceJumpTicks = 0, backupTicks = 0, jumpSuppressTicks = 0;
    private double lastX = Double.NaN, lastZ;
    private int stuckTicks = 0, recoveryLevel = 0;
    private Double bestPathPos = null;
    private int nonChangeTicks = 0;
    private int nearestIndex = -1;

    public V5PathWalker(Predicate<BlockPos> goal, BlockPos toward) {
        this.goal = goal;
        this.toward = toward;
    }

    public static V5PathWalker to(BlockPos target, double radius) {
        double r2 = radius * radius;
        return new V5PathWalker(p -> p.getSquaredDistance(target) <= r2, target);
    }

    /** Look at this entity near the end of the path (V5's entity blend). */
    public V5PathWalker lookingAt(Entity e) {
        this.entityTarget = e;
        return this;
    }

    @Override
    public Walker.Result tick(MinecraftClient client) {
        ClientPlayerEntity p = client.player;
        ClientWorld world = client.world;
        if (p == null || world == null) return Walker.Result.FAILED;
        active = this;
        if (lookaheadOverrideTicks > 0 && --lookaheadOverrideTicks == 0) lookaheadOverride = null;

        BlockPos feet = Walker.feet(p);
        if (goal.test(feet) && p.isOnGround()) {
            stop(client);
            return Walker.Result.ARRIVED;
        }

        // backing up (recovery level 3), then plan again
        if (backupTicks > 0) {
            Keys.move(client, p, p.getYaw() + 180f, false, false);
            if (--backupTicks == 0) {
                Keys.stopMoving(client);
                if (!recalculate(client)) return Walker.Result.FAILED;
            }
            return Walker.Result.WALKING;
        }

        // searching (a few ms per tick)
        if (path == null && search == null) search = newSearch(world, feet);
        if (search != null) {
            if (!search.step(SEARCH_MS_PER_TICK)) {
                Keys.stopMoving(client);
                return Walker.Result.WALKING;
            }
            List<BlockPos> found = search.result();
            partial = !search.reachedGoal();
            search = null;
            if (found == null || found.size() < 2) {
                stop(client);
                return Walker.Result.FAILED;
            }
            begin(p, found);
        }

        // path walked to its end
        if (complete) {
            if (goal.test(feet)) {
                stop(client);
                return Walker.Result.ARRIVED;
            }
            if (!recalculate(client)) return Walker.Result.FAILED;
            return Walker.Result.WALKING;
        }

        // sidestepping around whatever we got stuck on (recovery)
        if (sidestepTicks > 0) {
            sidestepTicks--;
            Keys.move(client, p, p.getYaw() + sidestepYaw, false, sidestepTicks % 6 == 0);
            if (sidestepTicks == 0) Keys.stopMoving(client);
            return Walker.Result.WALKING;
        }

        // keys: W + sprint (V5 beginMovement), jumps from PathJumps
        boolean jump = detectJump(p, world);
        if (forceJumpTicks > 0) {
            forceJumpTicks--;
            jump = true;
        }
        Keys.move(client, p, p.getYaw(), true, jump);

        // stuck recovery
        String action = trackStuck(p);
        if (action != null) {
            switch (action) {
                case "JUMP" -> forceJumpTicks = 4;
                case "CLOSE_LOOK" -> {
                    setTemporaryLookahead(RECOVERY_MIN_LOOKAHEAD, 40);
                    // also step sideways toward the open side, to get round a corner or a post
                    sidestepYaw = openSide(p, world);
                    sidestepTicks = 8;
                }
                case "BACKUP_RECALC" -> {
                    addAvoidAtPlayer(p, 2, 42);
                    backupTicks = 15;
                }
            }
        } else if (recoveryLevel == 0 && trackNonChange()) {
            if (!recalculate(client)) return Walker.Result.FAILED;
        }
        return Walker.Result.WALKING;
    }

    private V5PathFinder newSearch(ClientWorld world, BlockPos feet) {
        List<V5PathFinder.AvoidZone> zones = avoidTtl > 0 ? new ArrayList<>(avoid) : List.of();
        if (avoidTtl > 0 && --avoidTtl == 0) avoid.clear();
        return new V5PathFinder(world, startNode(world, feet), goal, toward, MAX_ITERATIONS, zones);
    }

    /**
     * The block the search starts from. Walker.feet() lands inside the slab/stair/path block you stand on
     * (your feet are half a block up), and in a spot you can't "stand" in the search can't go anywhere at
     * all - so use the space above it, or the nearest spot next to you that you can stand in.
     */
    private static BlockPos startNode(ClientWorld w, BlockPos feet) {
        BlockPos.Mutable m = new BlockPos.Mutable();
        if (standable(w, m, feet)) return feet;
        if (standable(w, m, feet.up())) return feet.up();
        if (standable(w, m, feet.down())) return feet.down();
        for (int dy : new int[]{0, 1, -1}) {
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    BlockPos b = feet.add(dx, dy, dz);
                    if (standable(w, m, b)) return b;
                }
            }
        }
        return feet;
    }

    private static boolean standable(ClientWorld w, BlockPos.Mutable m, BlockPos b) {
        int below = V5Blocks.at(w, m, b.getX(), b.getY() - 1, b.getZ());
        return V5Blocks.has(below, V5Blocks.SOLID) && V5Blocks.passable(V5Blocks.at(w, m, b.getX(), b.getY(), b.getZ()))
                && V5Blocks.passable(V5Blocks.at(w, m, b.getX(), b.getY() + 1, b.getZ()));
    }

    private int sidestepTicks = 0;
    private float sidestepYaw = 0;

    /** Which side is more open: +90 (right) or -90 (left) of where you face. */
    private static float openSide(ClientPlayerEntity p, ClientWorld w) {
        BlockPos.Mutable m = new BlockPos.Mutable();
        int free[] = new int[2];
        for (int i = 0; i < 2; i++) {
            double yaw = Math.toRadians(p.getYaw() + (i == 0 ? 90 : -90));
            for (int s = 1; s <= 3; s++) {
                int x = MathHelper.floor(p.getX() - Math.sin(yaw) * s), z = MathHelper.floor(p.getZ() + Math.cos(yaw) * s), y = MathHelper.floor(p.getY() + 0.2);
                if (!V5Blocks.passable(V5Blocks.at(w, m, x, y, z)) || !V5Blocks.passable(V5Blocks.at(w, m, x, y + 1, z))) break;
                free[i]++;
            }
        }
        return free[0] >= free[1] ? 90f : -90f;
    }

    private boolean recalculate(MinecraftClient client) {
        if (++recalcs > MAX_RECALCULATE) {
            stop(client);
            return false;
        }
        ClientPlayerEntity p = client.player;
        if (!partial || recoveryLevel > 0) addAvoidAtPlayer(p, 2 + (recalcs > 2 ? 1 : 0), 34 + recalcs * 8);
        resetPath();
        return true;
    }

    /** V5's addTransientAvoidAtPlayer: extra cost at and in front of where we got stuck. */
    private void addAvoidAtPlayer(ClientPlayerEntity p, int radius, float penalty) {
        int x = MathHelper.floor(p.getX()), y = MathHelper.floor(p.getY()), z = MathHelper.floor(p.getZ());
        avoid.add(new V5PathFinder.AvoidZone(x, y, z, 1, 2, Math.max(8, penalty * 0.45f)));
        double yawRad = Math.toRadians(p.getYaw() + 90);
        int fx = (int) Math.round(Math.cos(yawRad)), fz = (int) Math.round(Math.sin(yawRad));
        if (fx == 0 && fz == 0) fx = 1;
        avoid.add(new V5PathFinder.AvoidZone(x + fx, y, z + fz, radius * radius, 2, penalty));
        avoid.add(new V5PathFinder.AvoidZone(x + fx * 2, y, z + fz * 2, radius * radius, 2, penalty * 1.15f));
        int r2 = Math.max(1, radius - 1);
        avoid.add(new V5PathFinder.AvoidZone(x + fz, y, z - fx, r2 * r2, 2, penalty * 0.7f));
        avoid.add(new V5PathFinder.AvoidZone(x - fz, y, z + fx, r2 * r2, 2, penalty * 0.7f));
        avoidTtl = 2;
    }

    private void resetPath() {
        path = null;
        look = null;
        search = null;
        rotationActive = false;
        complete = false;
        stuckTicks = 0;
        recoveryLevel = 0;
        bestPathPos = null;
        nonChangeTicks = 0;
        nearestIndex = -1;
    }

    private void begin(ClientPlayerEntity p, List<BlockPos> found) {
        path = found;
        look = createLookPoints(generateSpline(found), 0.25, 4.5);
        complete = false;
        pathPos = 0;
        smoothedLookahead = MAX_LOOKAHEAD;
        curYaw = MathHelper.wrapDegrees(p.getYaw());
        curPitch = p.getPitch();
        rawYaw = curYaw;
        rawPitch = curPitch;
        yawVel = pitchVel = 0;
        initialTurnBoostTicks = 10;
        lastFrame = 0;
        entityBlend = 0;
        lastEntityPoint = null;
        rotationActive = look.size() >= 2;
        V5Camera.syncFromPlayer(p);
    }

    @Override
    public void stop(MinecraftClient client) {
        resetPath();
        forceJumpTicks = backupTicks = 0;
        Keys.stopMoving(client);
        if (active == this) active = null;
    }

    // ================= PathSpline.js =================

    /** generateSpline(nodes, 1): keep points more than 1 block apart, resample every 0.4 blocks. */
    private static List<double[]> generateSpline(List<BlockPos> nodes) {
        List<double[]> raw = new ArrayList<>();
        for (BlockPos n : nodes) raw.add(new double[]{n.getX() + 0.5, n.getY(), n.getZ() + 0.5});
        List<double[]> simple = new ArrayList<>();
        simple.add(raw.get(0));
        for (int i = 1; i < raw.size() - 1; i++) {
            double[] prev = simple.get(simple.size() - 1), pt = raw.get(i);
            if (Math.sqrt(sq(pt[0] - prev[0]) + sq(pt[1] - prev[1]) + sq(pt[2] - prev[2])) > 1) simple.add(pt);
        }
        simple.add(raw.get(raw.size() - 1));
        List<double[]> out = new ArrayList<>();
        for (int i = 0; i < simple.size() - 1; i++) {
            double[] s = simple.get(i), e = simple.get(i + 1);
            double dx = e[0] - s[0], dy = e[1] - s[1], dz = e[2] - s[2];
            int steps = (int) Math.ceil(Math.sqrt(dx * dx + dy * dy + dz * dz) / 0.4);
            for (int k = 0; k < steps; k++) out.add(new double[]{s[0] + dx * k / steps, s[1] + dy * k / steps, s[2] + dz * k / steps});
        }
        out.add(simple.get(simple.size() - 1));
        return out;
    }

    private boolean insideBlock(double x, double y, double z) {
        ClientWorld w = MinecraftClient.getInstance().world;
        if (w == null) return false;
        BlockPos pos = BlockPos.ofFloored(x, y, z);
        BlockState s = w.getBlockState(pos);
        return !s.getCollisionShape(w, pos).isEmpty();
    }

    private double[] adjustLookPoint(double[] point, double[] node) {
        if (!insideBlock(point[0], point[1], point[2])) return point;
        double[] unoffset = {node[0], point[1], node[2]};
        if (!insideBlock(unoffset[0], unoffset[1], unoffset[2])) return unoffset;
        double[] lowered = {node[0], point[1] - 0.5, node[2]};
        return insideBlock(lowered[0], lowered[1], lowered[2]) ? unoffset : lowered;
    }

    private static void appendLookPoint(List<double[]> pts, double[] p) {
        if (pts.isEmpty()) {
            pts.add(p);
            return;
        }
        double[] last = pts.get(pts.size() - 1);
        if (sq(p[0] - last[0]) + sq(p[2] - last[2]) < 0.8 * 0.8) pts.set(pts.size() - 1, p);
        else pts.add(p);
    }

    private List<double[]> createLookPoints(List<double[]> path, double minInterval, double maxInterval) {
        List<double[]> pts = new ArrayList<>();
        if (path.size() < 2) return pts;
        pts.add(new double[]{path.get(0)[0], path.get(0)[1] + EYE, path.get(0)[2]});
        double[] lastPlaced = path.get(0);
        double[] lastDir = null;
        for (int i = 1; i < path.size() - 1; i++) {
            double[] cur = path.get(i);
            double distance = Math.sqrt(sq(cur[0] - lastPlaced[0]) + sq(cur[1] - lastPlaced[1]) + sq(cur[2] - lastPlaced[2]));
            double[] prev = path.get(Math.max(0, i - 4)), next = path.get(Math.min(path.size() - 1, i + 4));
            double bx = cur[0] - prev[0], bz = cur[2] - prev[2], ax = next[0] - cur[0], az = next[2] - cur[2];
            double bl = Math.hypot(bx, bz), al = Math.hypot(ax, az);
            double curv = 0, ox = 0, oz = 0;
            if (bl > 0.05 && al > 0.05) {
                double dot = (bx * ax + bz * az) / (bl * al);
                curv = Math.min(Math.acos(Math.max(-1, Math.min(1, dot))) / (Math.PI / 2.5), 1);
                int dir = bx * az - bz * ax > 0 ? 1 : -1;
                double fx = bx / bl + ax / al, fz = bz / bl + az / al, fl = Math.hypot(fx, fz);
                if (fl > 0.01) {
                    ox = -(fz / fl) * dir * curv * 1.2;
                    oz = (fx / fl) * dir * curv * 1.2;
                }
            }
            if (distance < maxInterval - curv * (maxInterval - minInterval)) continue;
            double fx = cur[0] - lastPlaced[0], fz = cur[2] - lastPlaced[2], fl = Math.hypot(fx, fz);
            if (lastDir != null && fl > 0.1 && distance < 12) {
                double dot = (fx * lastDir[0] + fz * lastDir[1]) / fl;
                if (dot < 0.4) continue;
            }
            appendLookPoint(pts, adjustLookPoint(new double[]{cur[0] + ox, cur[1] + EYE, cur[2] + oz}, cur));
            lastPlaced = cur;
            if (fl > 0.1) lastDir = new double[]{fx / fl, fz / fl};
        }
        double[] end = path.get(path.size() - 1);
        appendLookPoint(pts, new double[]{end[0], end[1] + EYE, end[2]});
        return pts;
    }

    // ================= PathRotations.js =================

    private void frame() {
        if (!rotationActive || look == null || look.size() < 2) return;
        ClientPlayerEntity p = MinecraftClient.getInstance().player;
        if (p == null) {
            rotationActive = false;
            return;
        }
        long now = System.currentTimeMillis();
        double timeScale = lastFrame != 0 ? Math.min(2, (now - lastFrame) / (1000.0 / 120)) : 1;
        lastFrame = now;
        updateLookPoint(p, timeScale);
        applyHumanizedPhysics(timeScale);
        V5Camera.apply(p, (float) curYaw, (float) curPitch);
    }

    private void setTemporaryLookahead(double distance, int ticks) {
        lookaheadOverride = distance;
        lookaheadOverrideTicks = ticks;
        smoothedLookahead = distance;
    }

    private boolean inRecovery() {
        return lookaheadOverride != null && lookaheadOverrideTicks > 0;
    }

    private double[] point(double t) {
        double s = Double.isFinite(t) ? Math.max(0, Math.min(t, look.size() - 1)) : 0;
        int i = (int) Math.floor(s);
        double f = s - i;
        double[] a = look.get(i), b = look.get(Math.min(i + 1, look.size() - 1));
        if (f <= 0) return a;
        return new double[]{a[0] + (b[0] - a[0]) * f, a[1] + (b[1] - a[1]) * f, a[2] + (b[2] - a[2]) * f};
    }

    private boolean visible(ClientPlayerEntity p, Vec3d eyes, double[] t, boolean allowEndpoint) {
        Vec3d to = new Vec3d(t[0], t[1], t[2]);
        double dist = eyes.distanceTo(to);
        if (dist < 0.2) return true;
        BlockHitResult hit = MinecraftClient.getInstance().world.raycast(new RaycastContext(eyes, to, RaycastContext.ShapeType.COLLIDER, RaycastContext.FluidHandling.NONE, p));
        if (hit.getType() == HitResult.Type.MISS) return true;
        if (!allowEndpoint) return false;
        return Vec3d.ofCenter(hit.getBlockPos()).distanceTo(eyes) >= dist - 0.5;
    }

    private static double angleBetween(double[] a, double[] b) {
        double m1 = Math.sqrt(a[0] * a[0] + a[1] * a[1] + a[2] * a[2]), m2 = Math.sqrt(b[0] * b[0] + b[1] * b[1] + b[2] * b[2]);
        if (m1 < 0.001 || m2 < 0.001) return 0;
        double v = Math.max(-1, Math.min(1, (a[0] * b[0] + a[1] * b[1] + a[2] * b[2]) / (m1 * m2)));
        return Math.toDegrees(Math.acos(v));
    }

    private Object[] findVisibleLookahead(ClientPlayerEntity p, Vec3d eyes, double ideal) {
        double[] imm = point(Math.min(look.size() - 1, pathPos + 0.5));
        double[] vImm = {imm[0] - eyes.x, imm[1] - eyes.y, imm[2] - eyes.z};
        boolean rec = inRecovery();
        double effMin = rec ? RECOVERY_MIN_LOOKAHEAD : MIN_LOOKAHEAD;
        double la = rec ? ideal : Math.max(ideal, MIN_LOOKAHEAD);
        while (la >= effMin) {
            double[] pt = point(Math.min(look.size() - 1, pathPos + la));
            double dx = pt[0] - eyes.x, dy = pt[1] - eyes.y, dz = pt[2] - eyes.z, hd = Math.hypot(dx, dz);
            if (la >= MIN_LOOKAHEAD) {
                if (dy > 1.8 && hd < 0.8) {
                    la -= LOOKAHEAD_STEP;
                    continue;
                }
                double pitch = -Math.toDegrees(Math.atan2(dy, hd));
                if (pitch < MAX_UPWARD_PITCH && hd < 1.5) {
                    la -= LOOKAHEAD_STEP;
                    continue;
                }
                if (angleBetween(vImm, new double[]{dx, dy, dz}) > MAX_DIRECTION_DIVERGENCE) {
                    la -= LOOKAHEAD_STEP;
                    continue;
                }
            }
            if (visible(p, eyes, pt, true)) return new Object[]{pt, la};
            la -= la < MIN_LOOKAHEAD ? RECOVERY_LOOKAHEAD_STEP : LOOKAHEAD_STEP;
        }
        double close = Math.max(RECOVERY_MIN_LOOKAHEAD, MIN_LOOKAHEAD - 0.2);
        while (close >= RECOVERY_MIN_LOOKAHEAD) {
            double[] pt = point(Math.min(look.size() - 1, pathPos + close));
            if (visible(p, eyes, pt, true)) return new Object[]{pt, close};
            close -= RECOVERY_LOOKAHEAD_STEP;
        }
        return new Object[]{point(Math.min(look.size() - 1, pathPos + effMin)), effMin};
    }

    private double adaptiveLookahead(ClientPlayerEntity p, Vec3d eyes, double timeScale) {
        if (inRecovery()) return lookaheadOverride;
        int ti = (int) Math.floor(pathPos);
        if (ti + 3 >= look.size()) return smoothedLookahead;
        double[] pp = point(pathPos);
        double dev = Math.hypot(eyes.x - pp[0], eyes.z - pp[2]);
        double devFactor = Math.min(1, Math.max(0, (dev - 1.6) / 2.0));
        double[] s = look.get(ti), e = look.get(Math.min(ti + 2, look.size() - 1));
        double[] sd = {e[0] - s[0], e[1] - s[1], e[2] - s[2]};
        double sm = Math.sqrt(sd[0] * sd[0] + sd[1] * sd[1] + sd[2] * sd[2]);
        double maxAngle = 0;
        for (int la = 4; la <= 8; la += 2) {
            int fi = Math.min(ti + la, look.size() - 3);
            if (fi <= ti + 2) continue;
            double[] fa = look.get(fi), fb = look.get(Math.min(fi + 2, look.size() - 1));
            double[] fd = {fb[0] - fa[0], fb[1] - fa[1], fb[2] - fa[2]};
            double fm = Math.sqrt(fd[0] * fd[0] + fd[1] * fd[1] + fd[2] * fd[2]);
            if (sm > 0.8 && fm > 0.8) {
                double dot = (sd[0] * fd[0] + sd[1] * fd[1] + sd[2] * fd[2]) / (sm * fm);
                maxAngle = Math.max(maxAngle, Math.acos(Math.max(-1, Math.min(1, dot))));
            }
        }
        curvature = maxAngle;
        if (p.getVelocity().y < -0.1) maxAngle *= 0.5;
        double curveFactor = Math.min(1, Math.max(0, (maxAngle - 0.61) / 0.7));
        double adjust = Math.max(devFactor, curveFactor);
        double target = MAX_LOOKAHEAD - (MAX_LOOKAHEAD - MIN_LOOKAHEAD) * adjust;
        double lerp = target > smoothedLookahead ? 0.1 : 0.05;
        lerp = 1 - Math.pow(1 - lerp, timeScale);
        smoothedLookahead += (target - smoothedLookahead) * lerp;
        return smoothedLookahead;
    }

    private boolean pathDropping() {
        if (pathPos >= look.size() - 2) return false;
        return point(pathPos)[1] - point(Math.min(look.size() - 1, pathPos + 2))[1] > 0.8;
    }

    private static double closestOnSegment(Vec3d p, double[] a, double[] b, boolean horizontal) {
        double dx = b[0] - a[0], dy = horizontal ? 0 : b[1] - a[1], dz = b[2] - a[2];
        double d2 = dx * dx + dy * dy + dz * dz;
        if (d2 == 0) return 0;
        double py = horizontal ? 0 : (p.y - a[1]) * dy;
        return Math.max(0, Math.min(1, ((p.x - a[0]) * dx + py + (p.z - a[2]) * dz) / d2));
    }

    private double projectHorizontal(double x, double z, double hint) {
        int lastSeg = look.size() - 2;
        int base = Math.max(0, Math.min(lastSeg, (int) Math.floor(hint)));
        int s = Math.max(0, base - 8), e = Math.min(lastSeg, base + 28);
        double bestT = Math.max(0, Math.min(look.size() - 1, hint)), best = Double.MAX_VALUE;
        for (int i = s; i <= e; i++) {
            double[] a = look.get(i), b = look.get(i + 1);
            double abx = b[0] - a[0], abz = b[2] - a[2], l2 = abx * abx + abz * abz;
            double t = l2 <= 1e-8 ? 0 : Math.max(0, Math.min(1, ((x - a[0]) * abx + (z - a[2]) * abz) / l2));
            double d = sq(x - (a[0] + abx * t)) + sq(z - (a[2] + abz * t));
            if (d < best) {
                best = d;
                bestT = i + t;
            }
        }
        return bestT;
    }

    private void applyPredictedProgress(ClientPlayerEntity p) {
        Vec3d v = p.getVelocity();
        double speed = Math.hypot(v.x, v.z);
        boolean ground = p.isOnGround();
        if (ground && speed < PREDICTION_MIN_SPEED_XZ) return;
        double px = p.getX(), pz = p.getZ();
        if (!ground) {                                          // PathPrediction.predictXZ
            double vx = v.x, vy = v.y, vz = v.z;
            for (int i = 0; i < PREDICTION_TICKS; i++) {
                px += vx;
                pz += vz;
                vy = (vy - 0.08) * 0.98;
                vx *= 0.91;
                vz *= 0.91;
                if (Math.abs(vx) < 0.002 && Math.abs(vz) < 0.002 && Math.abs(vy) < 0.002) break;
            }
        }
        double proj = projectHorizontal(px, pz, pathPos);
        if (!Double.isFinite(proj) || proj <= pathPos) return;
        pathPos = Math.min(pathPos + (ground ? PREDICTION_MAX_ADVANCE_GROUND : PREDICTION_MAX_ADVANCE_AIR), proj);
    }

    private double[] entityLookPoint(ClientPlayerEntity p, Vec3d eyes) {
        if (entityTarget == null || pathPos < look.size() - 3) return null;
        if (entityTarget.isRemoved() || !entityTarget.isAlive()) return null;
        double[] a = V5Camera.aimPoint(entityTarget);
        if (Math.sqrt(sq(eyes.x - a[0]) + sq(eyes.y - a[1]) + sq(eyes.z - a[2])) > ENTITY_TRACK_DISTANCE) return null;
        return visible(p, eyes, a, false) ? a : null;
    }

    private double[] findHorizontallyDistantPoint(Vec3d eyes) {
        int last = look.size() - 1;
        double start = Math.max(pathPos, projectHorizontal(eyes.x, eyes.z, pathPos));
        double[] anchor = point(start);
        for (double t = start; t <= Math.min(last, start + 10); t += 0.5) {
            double[] pt = point(t);
            double dx = pt[0] - eyes.x, dz = pt[2] - eyes.z;
            if (Math.hypot(dx, dz) < MIN_HORIZONTAL_LOOK + 0.3) continue;
            if (dx * (pt[0] - anchor[0]) + dz * (pt[2] - anchor[2]) > 0) return pt;
        }
        return null;
    }

    private void updateLookPoint(ClientPlayerEntity p, double timeScale) {
        Vec3d eyes = p.getEyePos();
        double motionY = p.getVelocity().y;
        boolean falling = motionY < -0.4;
        boolean dropping = pathDropping();
        double[] anchor = point(pathPos);
        boolean jumpingHigh = motionY > 0.1 || p.getY() + EYE - anchor[1] > 2.0;

        double bestT = pathPos, minD = Double.MAX_VALUE;
        int window = falling ? 4 : jumpingHigh ? 12 : 8;
        int startIdx = falling ? (int) Math.floor(pathPos) : Math.max(0, (int) Math.floor(pathPos) - 2);
        int endIdx = Math.min(look.size() - 2, startIdx + window);
        for (int i = startIdx; i <= endIdx; i++) {
            double[] a = look.get(i), b = look.get(i + 1);
            double prog = closestOnSegment(eyes, a, b, falling || jumpingHigh);
            double t = i + prog;
            if (falling && t < pathPos) continue;
            double[] q = point(t);
            double d = falling ? sq(eyes.x - q[0]) + sq(eyes.z - q[2]) : sq(eyes.x - q[0]) + sq(eyes.y - q[1]) + sq(eyes.z - q[2]);
            if (d < minD) {
                minD = d;
                bestT = t;
            }
        }
        double threshold = falling ? 5.0 : jumpingHigh ? PROXIMITY_THRESHOLD * 2 : PROXIMITY_THRESHOLD;
        if (minD < threshold * threshold) pathPos = Math.min(pathPos + (falling ? 0.5 : 2.0), bestT);
        if (!dropping) applyPredictedProgress(p);

        double adaptive = adaptiveLookahead(p, eyes, timeScale);
        Object[] res = findVisibleLookahead(p, eyes, adaptive);
        double[] resPt = (double[]) res[0];
        double resLa = (double) res[1];
        double effMin = inRecovery() ? RECOVERY_MIN_LOOKAHEAD : MIN_LOOKAHEAD;
        boolean seen = visible(p, eyes, resPt, true);
        long now = System.currentTimeMillis();
        if (resLa <= effMin + 0.001 && !seen) {
            if (unseenSince == 0) {
                unseenSince = now;
                unseenStartPos = pathPos;
            }
            if (now - unseenSince >= 600 && p.isOnGround()) {
                double minPos = Math.max(0, unseenStartPos - 8);
                for (int k = 0; pathPos > minPos && k < 8; k++) {
                    pathPos = Math.max(minPos, pathPos - 1);
                    if (visible(p, eyes, point(Math.min(look.size() - 1, pathPos + effMin)), true)) {
                        unseenSince = 0;
                        unseenStartPos = pathPos;
                        res = findVisibleLookahead(p, eyes, adaptive);
                        resPt = (double[]) res[0];
                        resLa = (double) res[1];
                        break;
                    }
                }
            }
        } else {
            unseenSince = 0;
            unseenStartPos = pathPos;
        }

        // blend toward the entity near the end of the path
        double[] ent = entityLookPoint(p, eyes);
        if (ent != null) lastEntityPoint = ent;
        double rate = 1 - Math.pow(1 - ENTITY_BLEND_RATE, timeScale);
        entityBlend += ((ent != null ? 1 : 0) - entityBlend) * rate;
        double[] target = resPt;
        if (lastEntityPoint != null && entityBlend >= 0.001) {
            target = new double[]{resPt[0] + (lastEntityPoint[0] - resPt[0]) * entityBlend,
                    resPt[1] + (lastEntityPoint[1] - resPt[1]) * entityBlend,
                    resPt[2] + (lastEntityPoint[2] - resPt[2]) * entityBlend};
        } else if (ent == null) {
            lastEntityPoint = null;
        }
        if (resLa < smoothedLookahead) smoothedLookahead = smoothedLookahead * 0.9 + resLa * 0.1;

        double rdx = target[0] - eyes.x, rdy = target[1] - eyes.y, rdz = target[2] - eyes.z, rh = Math.hypot(rdx, rdz);
        double rawP = -Math.toDegrees(Math.atan2(rdy, rh));
        if (rawP < -50 && rh < 1.0) target = new double[]{target[0], eyes.y + rh * Math.tan(Math.toRadians(30)), target[2]};

        boolean holdYaw = false;
        if ((!p.isOnGround() || falling || dropping) && rh < MIN_HORIZONTAL_LOOK) {
            double[] far = findHorizontallyDistantPoint(eyes);
            if (far != null) target = far;
            else holdYaw = true;
        }
        double dx = target[0] - eyes.x, dy = target[1] - eyes.y, dz = target[2] - eyes.z;
        double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (dist > MAX_LOOK_DISTANCE) {
            double s = MAX_LOOK_DISTANCE / dist;
            dx *= s;
            dy *= s;
            dz *= s;
        }
        double tYaw = MathHelper.wrapDegrees(Math.toDegrees(Math.atan2(-dx, dz)));
        double tPitch = Math.toDegrees(Math.atan2(-dy, Math.hypot(dx, dz)));
        double yawDelta = MathHelper.wrapDegrees(tYaw - rawYaw);
        boolean blockAirTurn = !p.isOnGround() && Math.abs(yawDelta) > MAX_AIR_TURN;

        int lastIndex = look.size() - 1;
        double remaining = lastIndex - pathPos;
        double pathFinish = remaining < 3.0 ? Math.max(0.1, remaining / 3.0) : 1.0;
        double finish = entityBlend > 0 ? Math.max(0.5, pathFinish) : pathFinish;
        boolean straight = curvature < 0.15;
        double boost = initialTurnBoostTicks > 0 && Math.abs(yawDelta) >= Math.max(35.0, YAW_DEADZONE * 4) ? 2.0 : 1.0;
        double smoothBase = (straight ? SMOOTH_FACTOR * 0.5 : SMOOTH_FACTOR) / finish;
        double smooth = 1 - Math.pow(1 - Math.min(1.0, smoothBase * boost), timeScale);
        double yawDead = (straight ? YAW_DEADZONE * 1.5 : YAW_DEADZONE) * finish;
        if (!holdYaw && !blockAirTurn && Math.abs(yawDelta) > yawDead) rawYaw = MathHelper.wrapDegrees(rawYaw + yawDelta * Math.min(1.0, smooth));
        double pitchDelta = tPitch - rawPitch;
        if (!holdYaw && Math.abs(pitchDelta) > PITCH_DEADZONE * finish) rawPitch += pitchDelta * Math.min(1.0, smooth);

        if (initialTurnBoostTicks > 0) {
            if (Math.abs(MathHelper.wrapDegrees(rawYaw - curYaw)) <= Math.max(10.0, YAW_DEADZONE * 2)) initialTurnBoostTicks = 0;
            else initialTurnBoostTicks -= timeScale;
        }

        double[] lp = look.get(lastIndex);
        double endD2 = sq(eyes.x - lp[0]) + sq(eyes.y - lp[1]) + sq(eyes.z - lp[2]);
        if ((endD2 <= COMPLETION_RADIUS * COMPLETION_RADIUS && pathPos >= lastIndex - 2.0) || pathPos >= lastIndex - 0.25) {
            pathPos = lastIndex;
            complete = true;
            rotationActive = false;
        }
    }

    private void applyHumanizedPhysics(double timeScale) {
        curYaw = MathHelper.wrapDegrees(curYaw);
        double yawErr = MathHelper.wrapDegrees(rawYaw - curYaw);
        double pitchErr = rawPitch - curPitch;
        double absYaw = Math.abs(yawErr);
        boolean straight = curvature < 0.2;
        double boost = initialTurnBoostTicks > 0 && absYaw >= Math.max(35.0, YAW_DEADZONE * 4) ? 2.0 : 1.0;
        double errMul = Math.min(1.5, Math.max(0.6, absYaw / 10));
        double kp = BASE_KP * errMul * boost, kd = straight ? KD * 1.3 : KD;
        double accel = ACCEL_LIMIT * boost, maxVel = MAX_VELOCITY * boost;

        if (absYaw < SETTLE_THRESHOLD && Math.abs(yawVel) < 0.02) {
            curYaw = rawYaw;
            yawVel = 0;
        } else {
            double a = (yawErr * kp - yawVel * kd) * timeScale;
            a = Math.max(-accel * timeScale, Math.min(accel * timeScale, a));
            yawVel = Math.max(-maxVel, Math.min(maxVel, (yawVel + a) * Math.pow(0.92, timeScale)));
            curYaw += yawVel * timeScale;
        }
        if (Math.abs(pitchErr) < SETTLE_THRESHOLD && Math.abs(pitchVel) < 0.02) {
            curPitch = rawPitch;
            pitchVel = 0;
        } else {
            double a = (pitchErr * kp - pitchVel * kd) * timeScale;
            a = Math.max(-accel * timeScale, Math.min(accel * timeScale, a));
            pitchVel = Math.max(-maxVel, Math.min(maxVel, (pitchVel + a) * Math.pow(0.92, timeScale)));
            curPitch += pitchVel * timeScale;
        }
        curPitch = Math.max(-90, Math.min(90, curPitch));
    }

    // ================= PathJumps.js =================

    private boolean solidAt(ClientWorld w, int x, int y, int z) {
        BlockPos pos = new BlockPos(x, y, z);
        BlockState s = w.getBlockState(pos);
        return !s.isAir() && !s.getCollisionShape(w, pos).isEmpty();
    }

    private int nearestNode(ClientPlayerEntity p) {
        int best = -1;
        double bestD = Double.MAX_VALUE;
        int s = nearestIndex >= 0 ? Math.max(0, nearestIndex - 16) : 0;
        int e = nearestIndex >= 0 ? Math.min(path.size(), nearestIndex + 17) : path.size();
        for (int i = s; i < e; i++) {
            BlockPos n = path.get(i);
            // V5's nodes are floor blocks (feet - 1), measured to their centre
            double d = sq(p.getX() - (n.getX() + 0.5)) + sq(p.getY() - (n.getY() - 0.5)) + sq(p.getZ() - (n.getZ() + 0.5));
            if (d < bestD) {
                bestD = d;
                best = i;
            }
        }
        nearestIndex = best;
        return best;
    }

    private boolean detectJump(ClientPlayerEntity p, ClientWorld w) {
        if (path == null) return false;
        if (jumpSuppressTicks > 0) {
            jumpSuppressTicks--;
            return false;
        }
        int ci = nearestNode(p);
        if (ci < 0) return false;

        // low headroom on the next node: don't jump
        if (ci + 1 < path.size()) {
            BlockPos nx = path.get(ci + 1);
            if (solidAt(w, nx.getX(), nx.getY() + 2, nx.getZ())) {
                jumpSuppressTicks = 4;
                return false;
            }
        }
        if (p.isTouchingWater() || p.isInLava()) return true;            // swim up
        if (!p.isOnGround()) return false;

        int fx = MathHelper.floor(p.getX()), fz = MathHelper.floor(p.getZ());
        int floorY = MathHelper.floor(p.getY() - 0.001);
        if (solidAt(w, fx, floorY + 2, fz) || solidAt(w, fx, floorY + 3, fz)) return false;   // low ceiling

        // predictive climb: next node one or two up and within 1.65 blocks
        if (ci + 1 < path.size()) {
            BlockPos cur = path.get(ci), nx = path.get(ci + 1);
            if (nx.getY() > cur.getY()) {
                double d2 = sq(nx.getX() + 0.5 - p.getX()) + sq(nx.getZ() + 0.5 - p.getZ());
                int rise = nx.getY() - 1 - MathHelper.floor(p.getY() - 0.001);
                if (d2 <= 1.65 * 1.65 && rise >= 1 && rise <= 2) return true;
            }
        }
        // gap jump: the path drops and comes back up within ~4.5 blocks
        if (ci + 3 <= path.size()) {
            int baseY = path.get(ci).getY();
            if (Math.abs(p.getY() - baseY) <= 1.8) {
                int drop = -1, recover = -1;
                boolean climbsFirst = false;
                for (int i = ci + 1; i < Math.min(path.size(), ci + 7); i++) {
                    int y = path.get(i).getY();
                    if (y < baseY) {
                        if (drop == -1) drop = i;
                    } else if (drop != -1) {
                        recover = i;
                        break;
                    } else if (y > baseY) {
                        climbsFirst = true;
                        break;
                    }
                }
                if (!climbsFirst && drop != -1 && recover != -1) {
                    BlockPos ds = path.get(drop - 1), rn = path.get(recover);
                    double gap = sq(rn.getX() - ds.getX()) + sq(rn.getZ() - ds.getZ());
                    double edge = sq(p.getX() - (ds.getX() + 0.5)) + sq(p.getZ() - (ds.getZ() + 0.5));
                    if (gap > 0 && gap <= 20 && edge <= 1.35 * 1.35) return true;
                }
            }
        }
        // obstacle: one of the next 3 nodes' floor is higher than a step (stairs/slabs can be walked)
        BlockPos under = BlockPos.ofFloored(p.getX(), floorY, p.getZ());
        String underName = w.getBlockState(under).getBlock().getTranslationKey();
        double climb = underName.contains("stair") || underName.contains("slab") ? 1.05 : 0.6;
        boolean need = false, walk = false;
        for (int i = ci + 1; i < Math.min(path.size(), ci + 4); i++) {
            BlockPos n = path.get(i);
            int fy = n.getY() - 1;
            if (!solidAt(w, n.getX(), fy, n.getZ())) continue;
            String name = w.getBlockState(new BlockPos(n.getX(), fy, n.getZ())).getBlock().getTranslationKey();
            if (name.contains("snow")) continue;
            if (fy - floorY > climb) need = true;
            if (name.contains("slab") || name.contains("stair")) walk = true;
        }
        return need && !walk;
    }

    // ================= PathRecovery.js =================

    private String trackStuck(ClientPlayerEntity p) {
        if (p.isTouchingWater() || p.isInLava()) {
            stuckTicks = 0;
            recoveryLevel = 0;
            return null;
        }
        double x = p.getX(), z = p.getZ();
        double moved = Double.isNaN(lastX) ? 1.0 : sq(x - lastX) + sq(z - lastZ);
        lastX = x;
        lastZ = z;
        if (moved > 0.12 * 0.12) {
            stuckTicks = 0;
            recoveryLevel = 0;
            return null;
        }
        if (!p.isOnGround()) return null;
        stuckTicks++;
        if (stuckTicks >= 44 && recoveryLevel < 3) {
            recoveryLevel = 3;
            return "BACKUP_RECALC";
        }
        if (stuckTicks >= 22 && recoveryLevel < 2) {
            recoveryLevel = 2;
            return "CLOSE_LOOK";
        }
        if (stuckTicks >= 10 && recoveryLevel < 1) {
            recoveryLevel = 1;
            return "JUMP";
        }
        return null;
    }

    private boolean trackNonChange() {
        if (look == null) return false;
        if (bestPathPos == null) {
            bestPathPos = pathPos;
            nonChangeTicks = 0;
            return false;
        }
        if (pathPos > bestPathPos + 0.45) {
            bestPathPos = pathPos;
            nonChangeTicks = 0;
            return false;
        }
        if (++nonChangeTicks >= 35) {
            bestPathPos = null;
            nonChangeTicks = 0;
            return true;
        }
        return false;
    }

    private static double sq(double v) {
        return v * v;
    }
}
