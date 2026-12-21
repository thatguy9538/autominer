package com.example.macrohub;

import com.example.ghostbot.Keys;
import com.example.ghostbot.v5.V5Camera;
import net.minecraft.block.BlockState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Predicate;

/**
 * V5's block miner ({@code modules/mining/MiningBot.js}, GPL-3.0), ported: scans the blocks in reach
 * that you can see, picks the cheapest (block cost, then distance and how far to turn), holds left
 * click on it, and moves to the next as soon as it breaks. Optionally walks toward visible blocks a
 * bit out of reach, sneaks while mining, and uses the pickaxe ability when it's ready. Shared by
 * the Mining Bot and the macros that mine (Gemstone, Ore, Powder, Tunnels, Glacite, Scatha...).
 */
public class BlockMiner {

    /** SkyBlock block strengths (V5 MiningUtils BLOCK_HARDNESS_DATA). */
    public static final Map<String, Integer> HARDNESS = new HashMap<>();

    static {
        HARDNESS.put("polished_diorite", 2000);
        HARDNESS.put("light_blue_wool", 1500);
        for (String s : new String[]{"prismarine", "prismarine_bricks", "dark_prismarine"}) HARDNESS.put(s, 800);
        HARDNESS.put("cyan_terracotta", 500);
        HARDNESS.put("gray_wool", 500);
        HARDNESS.put("packed_ice", 6000);
        for (String s : new String[]{"clay", "infested_cobblestone", "brown_terracotta", "smooth_red_sandstone", "terracotta"}) HARDNESS.put(s, 5600);
        String[][] gems = {{"blue", "5200"}, {"brown", "5200"}, {"lime", "3000"}, {"black", "5200"}, {"pink", "4800"}, {"yellow", "3800"},
                {"orange", "3000"}, {"purple", "3000"}, {"green", "5200"}, {"light_blue", "3000"}, {"red", "2300"}};
        for (String[] g : gems) {
            HARDNESS.put(g[0] + "_stained_glass", Integer.parseInt(g[1]));
            HARDNESS.put(g[0] + "_stained_glass_pane", Integer.parseInt(g[1]));
        }
        for (String s : new String[]{"coal_block", "gold_block", "iron_block", "redstone_block", "diamond_block", "emerald_block", "lapis_block", "quartz_block"}) HARDNESS.put(s, 600);
        for (String s : new String[]{"stone", "cobblestone", "andesite", "granite", "diorite", "tuff", "deepslate"}) HARDNESS.put(s, 50);
    }

    public static Map<String, Integer> mithril(boolean titanium, boolean gray) {
        Map<String, Integer> m = new HashMap<>();
        m.put("polished_diorite", titanium ? 1 : 30);
        m.put("light_blue_wool", gray ? 20 : 3);
        for (String s : new String[]{"prismarine", "prismarine_bricks", "dark_prismarine"}) m.put(s, 10);
        m.put("gray_wool", gray ? 1 : 20);
        m.put("cyan_terracotta", gray ? 1 : 20);
        return m;
    }

    public static Map<String, Integer> gemstones(String... colors) {
        Map<String, Integer> m = new HashMap<>();
        String[] all = colors.length == 0 ? new String[]{"orange", "purple", "lime", "magenta", "red", "light_blue", "yellow"} : colors;
        for (String c : all) {
            m.put(c + "_stained_glass", 4);
            m.put(c + "_stained_glass_pane", 4);
        }
        return m;
    }

    public static Map<String, Integer> ores() {
        Map<String, Integer> m = new HashMap<>();
        for (String s : new String[]{"coal_block", "quartz_block", "iron_block", "redstone_block", "gold_block", "diamond_block", "emerald_block", "lapis_block"}) m.put(s, 4);
        return m;
    }

    public static Map<String, Integer> tunnels(String ore) {
        Map<String, Integer> m = new HashMap<>();
        String[] ids = switch (ore.toLowerCase()) {
            case "glacite" -> new String[]{"packed_ice"};
            case "umber" -> new String[]{"smooth_red_sandstone", "terracotta", "brown_terracotta"};
            case "tungsten" -> new String[]{"clay", "infested_cobblestone"};
            case "aquamarine" -> new String[]{"blue_stained_glass", "blue_stained_glass_pane"};
            case "peridot" -> new String[]{"green_stained_glass", "green_stained_glass_pane"};
            case "onyx" -> new String[]{"black_stained_glass", "black_stained_glass_pane"};
            case "citrine" -> new String[]{"brown_stained_glass", "brown_stained_glass_pane"};
            default -> new String[]{"packed_ice", "smooth_red_sandstone", "terracotta", "brown_terracotta", "clay", "infested_cobblestone",
                    "blue_stained_glass", "blue_stained_glass_pane", "green_stained_glass", "green_stained_glass_pane", "black_stained_glass",
                    "black_stained_glass_pane", "brown_stained_glass", "brown_stained_glass_pane"};
        };
        for (String s : ids) m.put(s, 4);
        return m;
    }

    public static Map<String, Integer> hardstone() {
        Map<String, Integer> m = new HashMap<>();
        m.put("stone", 4);
        return m;
    }

    // ------------------------------------------------------------ settings

    public Map<String, Integer> costs = new HashMap<>();
    public double reach = 4.5, approachReach = 8;
    public boolean movement = true, sneakWhileMining = false, useAbility = true;
    /** Only walk to a patch with at least this many wanted blocks together. */
    public int minCluster = 2;
    private BlockPos approachGoal = null;
    private long approachKeep = 0;
    public float turnSpeed = 1.6f;
    /** HOTM Precision Mining: aim at the particle on the block you're mining (V5's "Precision Miner"). */
    public boolean precisionMining = true;
    /**
     * Server lag: after a block breaks, keep looking at it (and keep mining) this long. If the server
     * puts it back (it "lags back"), it's mined again instead of being left behind.
     */
    public int lagWaitMs = 400;
    private long brokenAt = 0;
    /** Extra filter (e.g. stay inside a vein / route). */
    public Predicate<BlockPos> allow = b -> true;
    /** Tool to hold ("" = whatever you hold). */
    public String[] tool = {"Drill", "Pickaxe", "Gauntlet", "Pickonimbus"};

    // ------------------------------------------------------------ state

    private BlockPos target = null;
    private Vec3d aim = null;
    private Vec3d precisionAim = null;
    private BlockPos precisionBlock = null;
    private long precisionUntil = 0;
    private boolean precisionBoosted = false;
    private final PacketHooks.ParticleListener precisionListener = this::onPointParticle;
    private boolean listening = false;
    public static int precisionSeen = 0;

    /** V5 onPrecisionMinerParticle: crit = the spot to look at, happy villager = you're on it (+30% speed). */
    private void onPointParticle(net.minecraft.particle.ParticleEffect type, double x, double y, double z) {
        if (!precisionMining || target == null) return;
        var pt = type.getType();
        boolean happy = pt == net.minecraft.particle.ParticleTypes.HAPPY_VILLAGER;
        // Hypixel uses crit; other servers may use another small particle - take anything that isn't block/item debris
        if (type instanceof net.minecraft.particle.BlockStateParticleEffect || type instanceof net.minecraft.particle.ItemStackParticleEffect
                || type instanceof net.minecraft.particle.DustParticleEffect || pt == net.minecraft.particle.ParticleTypes.LAVA
                || pt == net.minecraft.particle.ParticleTypes.SMOKE || pt == net.minecraft.particle.ParticleTypes.DRIPPING_LAVA
                || pt == net.minecraft.particle.ParticleTypes.FALLING_LAVA || pt == net.minecraft.particle.ParticleTypes.EXPLOSION) return;
        // only once we've started mining this block
        if (System.currentTimeMillis() - since < 50) return;
        BlockPos t = target;
        // the particle sits on the surface of the block being mined (or the block under the crosshair)
        BlockPos look = MH.crosshairBlock();
        if (look != null && !look.equals(t) && x >= look.getX() - 0.6 && x <= look.getX() + 1.6 && y >= look.getY() - 0.6 && y <= look.getY() + 1.6
                && z >= look.getZ() - 0.6 && z <= look.getZ() + 1.6 && costs.containsKey(MH.blockId(MinecraftClient.getInstance().world.getBlockState(look)))) {
            target = look;
            since = System.currentTimeMillis();
            t = look;
        }
        if (x < t.getX() - 0.6 || x > t.getX() + 1.6 || y < t.getY() - 0.6 || y > t.getY() + 1.6 || z < t.getZ() - 0.6 || z > t.getZ() + 1.6) return;
        precisionAim = new Vec3d(x, y, z);
        precisionBlock = t;
        precisionBoosted = happy;
        // Fakepixel doesn't resend it every tick: keep aiming at it while we mine this block
        precisionUntil = System.currentTimeMillis() + 3000;
        precisionSeen++;
    }

    /** The particle point if it's fresh, on the current block, in reach and the ray to it hits that block. */
    private Vec3d precision(ClientPlayerEntity p, ClientWorld w) {
        if (!precisionMining || precisionAim == null || target == null || !target.equals(precisionBlock) || System.currentTimeMillis() > precisionUntil) return null;
        Vec3d eye = p.getEyePos();
        Vec3d d = precisionAim.subtract(eye);
        double len = d.length();
        if (len == 0 || len > reach + 0.3) return null;
        Vec3d end = eye.add(d.multiply((len + 0.25) / len));
        net.minecraft.util.hit.BlockHitResult hit = w.raycast(new net.minecraft.world.RaycastContext(eye, end,
                net.minecraft.world.RaycastContext.ShapeType.OUTLINE, net.minecraft.world.RaycastContext.FluidHandling.NONE, p));
        if (hit.getType() != net.minecraft.util.hit.HitResult.Type.BLOCK || !hit.getBlockPos().equals(target)) return null;
        return precisionAim;
    }
    private long since = 0, abilityReadyAt = 0;
    private boolean abilityReady = false, approaching = false;
    private final Map<BlockPos, Long> skip = new HashMap<>();
    public int mined = 0;
    public String status = "";

    public void abilityAvailable() {
        abilityReady = true;
    }

    public BlockPos target() {
        return target;
    }

    public void reset(MinecraftClient c) {
        brokenAt = 0;
        target = null;
        aim = null;
        approaching = false;
        skip.clear();
        c.options.attackKey.setPressed(false);
        c.options.sneakKey.setPressed(false);
        precisionAim = null;
    }

    private int cost(BlockState s) {
        Integer c = costs.get(MH.blockId(s));
        return c == null ? -1 : c;
    }

    public boolean wanted(ClientWorld w, BlockPos b) {
        return cost(w.getBlockState(b)) >= 0 && allow.test(b) && !skip.containsKey(b);
    }

    public static int miningSpeed() {
        for (String l : MH.tab()) {
            if (l.contains("Mining Speed")) {
                String n = l.replaceAll("[^0-9,.]", "");
                double v = MH.num(n);
                if (!Double.isNaN(v) && v > 0) return (int) v;
            }
        }
        return 1200;
    }

    /** Expected ticks to break it (SkyBlock: 30 * strength / speed, at least 1). */
    public static int breakTicks(BlockState s) {
        Integer h = HARDNESS.get(MH.blockId(s));
        if (h == null) return 20;
        return Math.max(1, Math.round(30f * h / Math.max(1, miningSpeed())));
    }

    /**
     * One tick. Returns true while it has something to mine (or walk to), false when nothing in
     * range matches (the caller then moves on / waits).
     */
    public boolean tick(MinecraftClient c, ClientPlayerEntity p, ClientWorld w) {
        DrillRefuel.minerActiveAt = System.currentTimeMillis();
        Advisor.event("tick");
        if (DrillRefuel.busy()) {
            c.options.attackKey.setPressed(false);
            status = "Refueling the drill (Abiphone)";
            return true;
        }
        long now = System.currentTimeMillis();
        if (!listening) {
            PacketHooks.POINT_PARTICLES.add(precisionListener);
            listening = true;
        }
        skip.values().removeIf(t -> t < now);
        if (tool.length > 0 && !MH.holding(p, tool) && !MH.hold(p, tool)) {
            status = "No mining tool in your hotbar";
        }

        // pickaxe ability
        if (useAbility && (abilityReady || isAbilityAvailableTab()) && now > abilityReadyAt) {
            c.options.attackKey.setPressed(false);
            MH.useItem(c);
            abilityReady = false;
            abilityReadyAt = now + 5000;
            return true;
        }

        // current target still good?
        if (target != null) {
            BlockState s = w.getBlockState(target);
            if (cost(s) < 0) {
                // broken on our side - wait for the server to agree before moving on
                if (brokenAt == 0) brokenAt = now;
                if (now - brokenAt < lagWaitMs) {
                    MH.aim(p, aim, turnSpeed);
                    c.options.attackKey.setPressed(true);
                    status = "Mining (" + mined + ") - waiting for the server";
                    return true;
                }
                brokenAt = 0;
                mined++;
                Advisor.event("mined");
                target = null;
            } else if (brokenAt != 0) {
                // it came back: the server lagged it back - mine it again, with a fresh timer
                brokenAt = 0;
                since = now;
                Advisor.event("lagback");
            } else if (now - since > Math.max(2500, (long) (breakTicks(s) * (precisionBoosted ? 0.77 : 1) * 100L) + 1500)) {
                skip.put(target, now + 8000);
                Advisor.event("skip");
                target = null;
            } else {
                Vec3d pt = MH.visiblePoint(w, p, target, reach + 0.3);
                if (pt == null) {
                    target = null;
                } else {
                    aim = pt;
                }
            }
        }
        if (target == null) pick(p, w, now);

        if (target == null) {
            c.options.attackKey.setPressed(false);
            c.options.sneakKey.setPressed(false);
            // walk toward a block a little out of reach
            if (movement) {
                BlockPos far = approachTarget(p, w);
                if (far != null) {
                    approaching = true;
                    status = "Moving to a patch of " + clusterSize(w, far) + " (crouched)";
                    // carefully: always crouched (can't walk off edges), never sprinting, no jumping into gaps
                    c.options.sneakKey.setPressed(true);
                    c.options.sprintKey.setPressed(false);
                    Vec3d to = Vec3d.ofCenter(far);
                    MH.aim(p, to, turnSpeed);
                    float yaw = MH.angles(p.getEyePos(), to)[0];
                    boolean jump = MH.needJump(p) && far.getY() >= p.getBlockY();
                    Keys.move(c, p, yaw, false, jump);
                    return true;
                }
            }
            if (approaching) {
                Keys.stopMoving(c);
                approaching = false;
                approachGoal = null;
            }
            status = "Nothing to mine in range";
            Advisor.event("idle");
            return false;
        }
        if (approaching) {
            Keys.stopMoving(c);
            approaching = false;
        }
        Vec3d pm = precision(p, w);
        if (pm != null) aim = pm;
        Advisor.event("mineTick");
        if (pm != null) Advisor.event("precisionTick");
        MH.aim(p, aim, turnSpeed);
        boolean onIt = MH.lookingAt(target);
        c.options.attackKey.setPressed(onIt || (MH.angleTo(p, aim) < 6 && !V5Camera.turning()));
        c.options.sneakKey.setPressed(sneakWhileMining);
        status = "Mining " + MH.blockId(w.getBlockState(target)).replace('_', ' ') + " (" + mined + ")"
                + (pm != null ? (precisionBoosted ? " - precision +30%" : " - precision") : "");
        return true;
    }

    private static boolean isAbilityAvailableTab() {
        for (String l : MH.tab()) if (l.toLowerCase().contains("pickaxe ability") && l.contains("Available")) return true;
        return false;
    }

    private void pick(ClientPlayerEntity p, ClientWorld w, long now) {
        Vec3d e = p.getEyePos();
        BlockPos base = BlockPos.ofFloored(e);
        int r = (int) Math.ceil(reach);
        BlockPos best = null;
        Vec3d bestPt = null;
        double bestScore = Double.MAX_VALUE;
        for (BlockPos b : BlockPos.iterate(base.add(-r, -r, -r), base.add(r, r, r))) {
            BlockState s = w.getBlockState(b);
            int c = cost(s);
            if (c < 0 || !allow.test(b) || skip.containsKey(b)) continue;
            if (e.squaredDistanceTo(Vec3d.ofCenter(b)) > (reach + 0.8) * (reach + 0.8)) continue;
            Vec3d pt = MH.visiblePoint(w, p, b, reach);
            if (pt == null) continue;
            float[] a = MH.angles(e, pt);
            double turn = Math.abs(MathHelper.wrapDegrees(a[0] - p.getYaw())) + Math.abs(a[1] - p.getPitch());
            double score = c * 10 + e.distanceTo(pt) * 2 + turn / 12.0;
            if (score < bestScore) {
                bestScore = score;
                best = b.toImmutable();
                bestPt = pt;
            }
        }
        target = best;
        aim = bestPt;
        since = now;
        brokenAt = 0;
    }

    /** Wanted blocks within 2.5 blocks of this one (the size of the patch it's part of). */
    private int clusterSize(ClientWorld w, BlockPos b) {
        int n = 0;
        for (BlockPos q : BlockPos.iterate(b.add(-2, -2, -2), b.add(2, 2, 2))) {
            if (q.getSquaredDistance(b) <= 6.25 && wanted(w, q)) n++;
        }
        return n;
    }

    /**
     * The patch worth walking to: out-of-reach wanted blocks you can see, scored by how many more
     * wanted blocks are around them (bigger patch first), then by distance. Keeps the same patch for
     * a few seconds so it doesn't zig-zag.
     */
    private BlockPos approachTarget(ClientPlayerEntity p, ClientWorld w) {
        long now = System.currentTimeMillis();
        if (approachGoal != null && now < approachKeep && wanted(w, approachGoal)
                && p.getEyePos().squaredDistanceTo(Vec3d.ofCenter(approachGoal)) > reach * reach) return approachGoal;
        BlockPos base = p.getBlockPos();
        int r = (int) Math.ceil(approachReach);
        BlockPos best = null;
        double bestScore = Double.MAX_VALUE;
        for (BlockPos b : BlockPos.iterate(base.add(-r, -3, -r), base.add(r, 4, r))) {
            if (!wanted(w, b)) continue;
            double d = p.getEyePos().distanceTo(Vec3d.ofCenter(b));
            if (d > approachReach || d <= reach) continue;
            int cluster = clusterSize(w, b);
            if (cluster < minCluster) continue;
            double score = d - cluster * 1.2;
            if (score >= bestScore) continue;
            if (!MH.canSee(p, Vec3d.ofCenter(b)) && MH.visiblePoint(w, p, b, approachReach) == null) continue;
            bestScore = score;
            best = b.toImmutable();
        }
        approachGoal = best;
        approachKeep = now + 3000;
        return best;
    }
}
