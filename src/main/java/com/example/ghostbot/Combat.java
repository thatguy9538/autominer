package com.example.ghostbot;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.option.GameOptions;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.decoration.ArmorStandEntity;
import net.minecraft.entity.mob.CreeperEntity;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.util.Formatting;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.EntityHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fighting: pick a target, turn to it smoothly, walk or path-find to it, and attack at the set
 * clicks per second with a little random jitter.
 *
 * Adapted from V5's CombatBot (https://github.com/V5-Client/V5, modules/combat/CombatBot.js),
 * GPL-3.0: target scoring (distance + turn), the 4-block reach, switching to path-finding past a
 * threshold, re-pathing when the target moves 7+ blocks, blacklisting targets the path can't
 * reach for 5 s, and the 0.82-1.18 attack jitter.
 */
public final class Combat {

    private Combat() {
    }

    // from V5 CombatBot
    static final double ATTACK_REACH = 4.0;
    static final double REPATH_DISTANCE = 7.0;
    static final long REPATH_DELAY_MS = 1200;
    static final long PATH_FAIL_BLACKLIST_MS = 5000;
    static final double NAMETAG_RANGE = 2.5;

    public enum State { IDLE, PATHING, FIGHTING }

    public static State state = State.IDLE;
    public static Entity target = null;
    /** How many targets the last scan found (for the HUD). */
    public static int found = 0;
    /** Ghosts killed since the bot was started. */
    public static int kills = 0;
    private static long lastHitAt = 0;
    private static final Map<Entity, Integer> levels = new HashMap<>();
    private static final Pattern LEVEL = Pattern.compile("lv\\.?\\s*(\\d+)");
    private static int idleTicks = 0;
    private static Vec3d roamGoal = null;

    // ---- 1.3.0 movement state
    /** Smoothed velocity (blocks/tick) of each ghost, from how it moved between ticks. */
    private static final Map<Entity, Vec3d[]> motion = new java.util.WeakHashMap<>();
    /** Ticks left of letting knockback play out, and the hurt time seen last tick. */
    private static int knockbackTicks = 0, lastHurtTime = 0;
    /** Side-step direction while fighting (-1 left, +1 right, 0 none) and when to reconsider it. */
    private static int strafeSide = 0;
    private static long strafeUntil = 0;
    /** Ideal distance band to a ghost while attacking. */
    static final double HOLD_FAR = 3.2, HOLD_NEAR = 2.0;

    private static Walker walker = null;
    private static Vec3d pathTarget = null;
    private static long pathStartedAt = 0, nextAttackAt = 0;
    private static final Map<UUID, Long> blacklist = new HashMap<>();
    /** The yaw / pitch we last set, so the failsafe can tell our turning from someone else's. */
    public static float setYaw = Float.NaN, setPitch = Float.NaN;

    /**
     * One tick of fighting. In the boss stage only your own boss is a target; otherwise the
     * ghosts inside the leash.
     */
    public static void tick(MinecraftClient client, boolean bossStage) {
        ClientPlayerEntity p = client.player;
        long now = System.currentTimeMillis();
        blacklist.values().removeIf(t -> t < now);
        Keys.tick(client);

        // knockback (1.3.0): a fresh hit -> let go of the movement keys for a few ticks instead of
        // fighting the push, then plan again from wherever we landed
        if (p.hurtTime > lastHurtTime && p.hurtTime > 0) {
            knockbackTicks = 4 + (int) (Math.random() * 3);
            Keys.stopMoving(client);
        }
        lastHurtTime = p.hurtTime;

        if (GhostBotClient.mistArea && Area.left && roamGoal != Area.lastMistPos()) {
            setTarget(client, null);
            if (walker != null) walker.stop(client);
            walker = null;
            roamGoal = null;
            idleTicks = 30;
        }
        List<Entity> targets = (GhostBotClient.mistArea && Area.left) ? new ArrayList<>()
                : bossStage ? ownBoss(client) : xpMobs(client);
        found = targets.size();
        trackMotion(targets);
        if (knockbackTicks > 0) {
            knockbackTicks--;
            if (knockbackTicks == 0 && walker != null) walker.replan();
            if (target != null && usable(client, target) && targets.contains(target)) {
                // keep aiming and hitting while being pushed
                HumanAim.lookAt(p, target, GhostBotClient.turnSpeed);
                attack(client, p, p.getEyePos().distanceTo(aimPoint(target)), now);
            }
            return;
        }
        if (!targets.isEmpty()) idleTicks = 0;
        boolean lostTarget = false;
        if (target != null && (!usable(client, target) || !targets.contains(target))) {
            boolean died = target instanceof LivingEntity le && (le.isDead() || le.getHealth() <= 0);
            if (died || (target.isRemoved() && now - lastHitAt < 1500)) kills++;
            setTarget(client, null);
            lostTarget = true;
        }
        // the kill queue: the next ghosts are already ordered before this one dies
        if (!bossStage) KillPlan.update(p, target, targets, blacklist.keySet(), lostTarget || target == null);
        if (target == null) {
            Entity next = bossStage ? null : KillPlan.next(targets, blacklist.keySet());
            setTarget(client, next != null ? next : best(p, targets, bossStage));
            if (target == null) {
                if (bossStage) {
                    // the boss may not be in range yet: walk to your "Spawned by" tag if you can see it
                    Entity tag = ownTag(client);
                    if (tag != null && p.distanceTo(tag) > 6) startPath(client, pos(tag));
                    else stopMoving(client);
                } else {
                    roam(client);                       // nothing in range: go look for spawns instead of waiting
                }
                return;
            }
            roamGoal = null;
        }

        Vec3d pos = pos(target);
        double dist = p.getEyePos().distanceTo(aimPoint(target));
        double flat = Math.sqrt(sq(pos.x - p.getX()) + sq(pos.z - p.getZ()));

        if (state == State.PATHING && walker != null) {
            // follow the path; re-plan if the target ran 7+ blocks from where we were heading
            if (now - pathStartedAt >= REPATH_DELAY_MS && pathTarget != null && flatDist(pos, pathTarget) >= REPATH_DISTANCE) {
                startPath(client, lead(target, flat));
                return;
            }
            Walker.Result r = walker.tick(client);
            if (r == Walker.Result.FAILED) {
                blacklist.put(target.getUuid(), now + PATH_FAIL_BLACKLIST_MS);
                setTarget(client, null);
                return;
            }
            if (r == Walker.Result.ARRIVED || (dist <= ATTACK_REACH + 1.5 && p.canSee(target))) {
                walker.stop(client);
                walker = null;
                state = State.FIGHTING;
            } else {
                return;
            }
        }

        int threshold = GhostBotClient.pathThreshold + (state == State.FIGHTING ? 2 : 0);
        if (flat > threshold || (dist > ATTACK_REACH && !p.canSee(target))) {
            startPath(client, lead(target, flat));            // path to where it's heading
            return;
        }
        engage(client, p, pos, dist, flat, now);
    }

    private static void engage(MinecraftClient client, ClientPlayerEntity p, Vec3d pos, double dist, double flat, long now) {
        state = State.FIGHTING;
        HumanAim.lookAt(p, target, GhostBotClient.turnSpeed);
        Vec3d me = new Vec3d(p.getX(), p.getY(), p.getZ());
        boolean jump = p.isOnGround() && (pos.y - p.getY() > 1.5 || p.horizontalCollision);

        float moveYaw = Float.NaN;
        boolean sprint = false;
        if (flat > HOLD_FAR) {
            // head it off (1.3.0): walk to where the ghost will be when we get there, not where it is
            double lead = Math.min(1.5, flat / KillPlan.SPEED) * 20.0;          // ticks
            Vec3d go = pos.add(velocity(target).multiply(lead));
            moveYaw = yawTo(me, go);
            sprint = flat > 4.5;
        } else if (flat < HOLD_NEAR) {
            moveYaw = yawTo(pos, me);                                        // a little too close: back off
        } else {
            // in the band: first drift toward the next ghost in the queue if we can without
            // leaving reach of this one, else side-step now and then so knockback and its moving
            // don't push it out of reach
            Entity next = KillPlan.queue().isEmpty() ? null : KillPlan.queue().get(0);
            if (next != null) {
                Vec3d np = pos(next);
                float toNext = yawTo(me, np);
                double rad = Math.toRadians(toNext);
                Vec3d step = me.add(-Math.sin(rad) * 0.6, 0, Math.cos(rad) * 0.6);
                if (flatDist(step, pos) <= ATTACK_REACH - 0.6 && safeGround(client, step)) moveYaw = toNext;
            }
            if (Float.isNaN(moveYaw)) {
                if (now > strafeUntil) {
                    double r = Math.random();
                    strafeSide = r < 0.35 ? -1 : r < 0.70 ? 1 : 0;
                    strafeUntil = now + 700 + (long) (Math.random() * 1100);
                }
                if (strafeSide != 0) {
                    float side = yawTo(me, pos) + 90f * strafeSide;
                    double rad = Math.toRadians(side);
                    Vec3d step = me.add(-Math.sin(rad) * 0.8, 0, Math.cos(rad) * 0.8);
                    if (safeGround(client, step)) moveYaw = side;
                    else strafeSide = -strafeSide;
                }
            }
        }
        Keys.move(client, p, moveYaw, sprint, jump);
        attack(client, p, dist, now);
    }

    /** Hit the target if it's in reach and the click is due (not while the ability item is out). */
    private static void attack(MinecraftClient client, ClientPlayerEntity p, double dist, long now) {
        if (Ability.busy() || dist > ATTACK_REACH + 0.35 || now < nextAttackAt) return;
        boolean onTarget = client.crosshairTarget instanceof EntityHitResult eh && eh.getEntity() == target;
        if (GhostBotClient.rightClick) {
            if (angleTo(p, aimPoint(target)) > 12) return;
            client.interactionManager.interactItem(p, Hand.MAIN_HAND);
        } else {
            if (!onTarget) return;
            client.interactionManager.attackEntity(p, target);
        }
        p.swingHand(Hand.MAIN_HAND);
        lastHitAt = now;
        double jitter = 0.82 + Math.random() * 0.36;
        nextAttackAt = now + Math.round(1000.0 / GhostBotClient.cps * jitter);
    }

    /** Smoothed per-tick velocity of every ghost in sight. */
    private static void trackMotion(List<Entity> ghosts) {
        for (Entity e : ghosts) {
            Vec3d now = pos(e);
            Vec3d[] m = motion.get(e);
            if (m == null) {
                motion.put(e, new Vec3d[]{now, Vec3d.ZERO});
            } else {
                Vec3d v = now.subtract(m[0]);
                if (v.lengthSquared() > 1.0) v = Vec3d.ZERO;                 // teleported/respawned
                m[1] = m[1].multiply(0.6).add(v.multiply(0.4));
                m[0] = now;
            }
        }
    }

    /** Where a ghost will be by the time we've walked to it (at most 2 s ahead). */
    static Vec3d lead(Entity e, double flat) {
        double ticks = Math.min(2.0, flat / KillPlan.SPEED) * 20.0;
        return pos(e).add(velocity(e).multiply(ticks));
    }

    static Vec3d velocity(Entity e) {
        Vec3d[] m = motion.get(e);
        return m == null ? Vec3d.ZERO : new Vec3d(m[1].x, 0, m[1].z);
    }

    private static float yawTo(Vec3d from, Vec3d to) {
        return (float) (Math.toDegrees(Math.atan2(to.z - from.z, to.x - from.x)) - 90.0);
    }

    /** Is there floor under this spot (no stepping off a ledge while side-stepping)? */
    private static boolean safeGround(MinecraftClient client, Vec3d at) {
        PathSearch.World w = Walker.worldView(client.world);
        int x = MathHelper.floor(at.x), y = MathHelper.floor(at.y + 0.2), z = MathHelper.floor(at.z);
        return PathSearch.walkable(w, new PathSearch.Pos(x, y, z));
    }

    private static void startPath(MinecraftClient client, Vec3d pos) {
        if (walker != null) walker.stop(client);
        stopKeys(client);
        walker = Walker.to(BlockPos.ofFloored(pos), 2.5);
        pathTarget = pos;
        pathStartedAt = System.currentTimeMillis();
        state = State.PATHING;
    }

    static void setTarget(MinecraftClient client, Entity t) {
        if (t == target) return;
        if (walker != null) walker.stop(client);
        walker = null;
        pathTarget = null;
        target = t;
        nextAttackAt = 0;
        state = State.IDLE;
    }

    public static void stopMoving(MinecraftClient client) {
        if (walker != null) walker.stop(client);
        walker = null;
        Keys.releaseAll(client);                 // paused / idle: let go now (the bot's tick may not run)
        state = State.IDLE;
    }

    public static void reset(MinecraftClient client) {
        stopMoving(client);
        target = null;
        roamGoal = null;
        idleTicks = 0;
        blacklist.clear();
        KillPlan.clear();
        motion.clear();
        knockbackTicks = 0;
        strafeSide = 0;
        Keys.releaseAll(client);
        HumanAim.reset();
        setYaw = setPitch = Float.NaN;
    }

    private static void stopKeys(MinecraftClient client) {
        Keys.stopMoving(client);
    }

    // ------------------------------------------------------------------ choosing targets

    /**
     * V5's score (distance plus a little for every degree you'd have to turn), and for XP mobs a
     * bonus for standing in a group (more kills per trip) and for a higher level (more XP per kill).
     */
    private static Entity best(ClientPlayerEntity p, List<Entity> list, boolean bossStage) {
        Entity best = null;
        double bestScore = Double.MAX_VALUE;
        for (Entity e : list) {
            if (blacklist.containsKey(e.getUuid())) continue;
            double score = p.distanceTo(e) + angleTo(p, aimPoint(e)) * 0.025;
            if (!bossStage) {
                int group = 0;
                for (Entity o : list) if (o != e && o.squaredDistanceTo(e) < 16) group++;
                score -= 1.0 * Math.min(group, 6);
                Integer lvl = levels.get(e);
                if (lvl != null && lvl > 0) score -= 0.6 * (Math.log(lvl + 1) / Math.log(2));
            }
            if (score < bestScore) {
                bestScore = score;
                best = e;
            }
        }
        return best;
    }

    /** Ghosts inside the leash, not ones another player is standing on. */
    private static List<Entity> xpMobs(MinecraftClient client) {
        List<Vec3d> foreign = new ArrayList<>();
        String me = client.player.getGameProfile().name().toLowerCase(Locale.ROOT);
        for (Entity e : client.world.getEntities()) {
            String tag = tagOf(e);
            if (tag.startsWith("spawned by") && !tag.contains(me)) foreign.add(pos(e));
        }
        // levels from the nametags floating above mobs ("[Lv12] Spider 160/160")
        levels.clear();
        List<Entity> tags = new ArrayList<>();
        for (Entity e : client.world.getEntities()) {
            if (e instanceof ArmorStandEntity && e.getCustomName() != null && tagOf(e).contains("lv")) tags.add(e);
        }
        List<Entity> out = new ArrayList<>();
        for (Entity e : client.world.getEntities()) {
            if (!isGhost(e) || !usable(client, e)) continue;
            if (!GhostBotClient.inArea(pos(e))) continue;
            if (Math.abs(e.getY() - client.player.getY()) > 10) continue;
            boolean theirs = false;
            for (Vec3d f : foreign) if (f.squaredDistanceTo(pos(e)) < 16) theirs = true;
            if (theirs) continue;
            out.add(e);
            for (Entity t : tags) {
                double fx = t.getX() - e.getX(), fz = t.getZ() - e.getZ(), dy = t.getY() - e.getY();
                if (fx * fx + fz * fz < 1.5 * 1.5 && dy > -0.5 && dy < 3.5) {
                    Matcher m = LEVEL.matcher(tagOf(t));
                    if (m.find()) levels.put(e, Integer.parseInt(m.group(1)));
                    break;
                }
            }
        }
        Area.saw(out);
        return out;
    }

    /** Your boss: the slayer mob standing under the "Spawned by: <you>" nametag. */
    private static List<Entity> ownBoss(MinecraftClient client) {
        List<Entity> out = new ArrayList<>();
        Entity tag = ownTag(client);
        if (tag == null) return out;
        Entity best = null;
        double bestD = Double.MAX_VALUE;
        for (Entity e : client.world.getEntities()) {
            if (!(e instanceof MobEntity) || !usable(client, e) || !isGhost(e)) continue;
            double flat = Math.sqrt(sq(e.getX() - tag.getX()) + sq(e.getZ() - tag.getZ()));
            double dy = tag.getY() - e.getY();
            if (flat > NAMETAG_RANGE || dy < -1 || dy > 5) continue;
            if (flat < bestD) {
                bestD = flat;
                best = e;
            }
        }
        if (best != null) out.add(best);
        return out;
    }

    static Entity ownTag(MinecraftClient client) {
        String me = client.player.getGameProfile().name().toLowerCase(Locale.ROOT);
        for (Entity e : client.world.getEntities()) {
            String tag = tagOf(e);
            if (tag.startsWith("spawned by") && tag.contains(me)) return e;
        }
        return null;
    }

    // ------------------------------------------------------------------ roaming

    /** Nothing in range: after a moment, walk to random spots inside the leash to find spawns. */
    private static void roam(MinecraftClient client) {
        idleTicks++;
        if (idleTicks < (GhostBotClient.mistArea && Area.left ? 0 : 30) || GhostBotClient.leashCenter() == null) {   // give spawns 1.5 s first
            stopMoving(client);
            return;
        }
        if (roamGoal != null && walker != null) {
            Walker.Result r = walker.tick(client);
            if (r == Walker.Result.WALKING) return;
            walker.stop(client);
            walker = null;
            roamGoal = null;
            if (r == Walker.Result.FAILED) {
                idleTicks = 10;                         // try another spot shortly
                return;
            }
        }
        if (GhostBotClient.mistArea) {
            roamGoal = Area.nextGoal(client);
            if (roamGoal == null) {
                idleTicks = 20;                         // nowhere good right now: look again in half a second
                stopMoving(client);
                return;
            }
        } else {
            Vec3d c = GhostBotClient.leashCenter();
            double ang = Math.random() * Math.PI * 2, rad = GhostBotClient.leash * (0.3 + Math.random() * 0.55);
            roamGoal = new Vec3d(c.x + Math.cos(ang) * rad, c.y, c.z + Math.sin(ang) * rad);
        }
        if (walker != null) walker.stop(client);
        stopKeys(client);
        walker = Walker.to(BlockPos.ofFloored(roamGoal), 3.0);
        state = State.PATHING;
    }

    /** How many of ghosts are within this many blocks of you (for the ability's group mode). */
    public static int nearby(MinecraftClient client, double range) {
        int n = 0;
        for (Entity e : client.world.getEntities()) {
            if (isGhost(e) && usable(client, e) && client.player.distanceTo(e) <= range) n++;
        }
        return n;
    }

    private static String tagOf(Entity e) {
        if (!(e instanceof ArmorStandEntity) || e.getCustomName() == null) return "";
        String s = Formatting.strip(e.getCustomName().getString());
        return s == null ? "" : s.toLowerCase(Locale.ROOT).trim();
    }

    /** Ghosts are (invisible, charged) creepers in The Mist. */
    public static boolean isGhost(Entity e) {
        return e instanceof CreeperEntity;
    }

    private static boolean usable(MinecraftClient client, Entity e) {
        if (e == null || e.isRemoved() || e == client.player) return false;
        if (e instanceof LivingEntity le && (le.isDead() || le.getHealth() <= 0)) return false;
        return !e.isSpectator();
    }

    // ------------------------------------------------------------------ aiming

    private static Vec3d aimPoint(Entity e) {
        var b = e.getBoundingBox();
        return new Vec3d((b.minX + b.maxX) / 2, b.minY + (b.maxY - b.minY) * 0.65, (b.minZ + b.maxZ) / 2);
    }

    static float angleTo(ClientPlayerEntity p, Vec3d point) {
        Vec3d to = point.subtract(p.getEyePos()).normalize();
        double dot = MathHelper.clamp(p.getRotationVec(1f).dotProduct(to), -1.0, 1.0);
        return (float) Math.toDegrees(Math.acos(dot));
    }

    static Vec3d pos(Entity e) {
        return new Vec3d(e.getX(), e.getY(), e.getZ());
    }

    private static double flatDist(Vec3d a, Vec3d b) {
        return Math.sqrt(sq(a.x - b.x) + sq(a.z - b.z));
    }

    private static double sq(double v) {
        return v * v;
    }

    public static String describe(MinecraftClient client) {
        if (target == null) return "none";
        String n = target.getName().getString();
        return n + String.format(" %.1fm", client.player.distanceTo(target));
    }
}
