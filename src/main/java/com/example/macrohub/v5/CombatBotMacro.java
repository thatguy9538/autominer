package com.example.macrohub.v5;

import com.example.ghostbot.Keys;
import com.example.macrohub.MH;
import com.example.macrohub.MacroBase;
import com.example.macrohub.Setting;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.mob.CreeperEntity;
import net.minecraft.entity.mob.EndermanEntity;
import net.minecraft.entity.mob.ZombieEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * V5 "Combat Bot" (modules/combat/CombatBot.js): hunts mobs matching the presets / names you give,
 * walks (pathfinds when far) to the closest, turns to it and attacks at your CPS.
 */
public class CombatBotMacro extends MacroBase {

    private LivingEntity target = null;
    private long nextAttack = 0, targetSince = 0;
    private final Map<UUID, Long> blacklist = new HashMap<>();
    private int kills = 0;

    public CombatBotMacro() {
        super("v5combat", "Combat Bot", "Combat", "V5's Combat Bot: hunts mobs by preset (Graveyard zombies, Endermen, Ghosts, "
                + "Goblins, Ice Walkers) or by the names you type, walks to the closest and attacks it.");
    }

    @Override
    protected void addSettings(List<Setting> s) {
        s.add(toggle("pGraveyard", "Preset: Graveyard zombies", "", true));
        s.add(toggle("pEnder", "Preset: Endermen", "", false));
        s.add(toggle("pGhost", "Preset: Ghosts", "", false));
        s.add(toggle("pGoblin", "Preset: Goblins", "", false));
        s.add(toggle("pIce", "Preset: Ice Walkers", "", false));
        s.add(text("names", "Target names", "Name tag text, comma separated (partial match)", ""));
        s.add(text("blacklist", "Name blacklist", "Names to skip, comma separated", ""));
        s.add(number("range", "Search range", "", 8, 64, 4, " blocks", 32));
        s.add(number("path", "Pathfinding threshold", "Further than this, use the pathfinder", 4, 40, 1, " blocks", 15));
        s.add(number("cps", "Attack CPS", "", 1, 20, 1, "", 10));
        s.add(choice("button", "Attack button", "", List.of("Left Click", "Right Click"), "Left Click"));
        s.add(number("turn", "Turn speed", "", 5, 40, 1, "", 20));
    }

    @Override
    protected void onStart(MinecraftClient c) {
        target = null;
        kills = 0;
        blacklist.clear();
    }

    private BlockPos walkGoal = null;
    private long walkStarted = 0, pathUntil = 0, straightSince = 0;
    private Vec3d straightFrom = null;

    /** True if you can walk straight to the mob: you can see it, and along the line there's no wall, no step over 1 block and no drop over 3. */
    private static boolean straightLineClear(ClientWorld w, ClientPlayerEntity p, LivingEntity t) {
        if (!p.canSee(t)) return false;
        Vec3d a = p.getEntityPos(), b = t.getEntityPos();
        double len = Math.sqrt((b.x - a.x) * (b.x - a.x) + (b.z - a.z) * (b.z - a.z));
        int y = net.minecraft.util.math.MathHelper.floor(a.y + 0.2);
        BlockPos.Mutable m = new BlockPos.Mutable();
        for (double s = 0.5; s < len; s += 0.5) {
            int x = net.minecraft.util.math.MathHelper.floor(a.x + (b.x - a.x) * s / len), z = net.minecraft.util.math.MathHelper.floor(a.z + (b.z - a.z) * s / len);
            int feet = com.example.ghostbot.v5.V5Blocks.at(w, m, x, y, z), head = com.example.ghostbot.v5.V5Blocks.at(w, m, x, y + 1, z);
            if (!com.example.ghostbot.v5.V5Blocks.passable(head)) return false;                    // wall at head height
            if (!com.example.ghostbot.v5.V5Blocks.passable(feet)) {
                // a step up: fine if it's one block (or a slab/stair) with room above
                if (com.example.ghostbot.v5.V5Blocks.has(feet, com.example.ghostbot.v5.V5Blocks.FENCE_LIKE)) return false;
                if (!com.example.ghostbot.v5.V5Blocks.passable(com.example.ghostbot.v5.V5Blocks.at(w, m, x, y + 2, z))) return false;
                y++;
                continue;
            }
            // ground below? allow drops of up to 3
            int drop = 0;
            while (drop <= 3 && com.example.ghostbot.v5.V5Blocks.passable(com.example.ghostbot.v5.V5Blocks.at(w, m, x, y - 1 - drop, z))) drop++;
            if (drop > 3) return false;
            y -= drop;
        }
        return true;
    }

    private boolean presetMatch(LivingEntity e) {
        double x = e.getX(), y = e.getY(), z = e.getZ();
        String n = MH.fullLabel(e).toLowerCase(Locale.ROOT);    // the mob's name is often only on the floating tag
        if (b("pGraveyard") && e instanceof ZombieEntity && y >= 60 && y <= 100 && x <= -72) return true;
        if (b("pEnder") && e instanceof EndermanEntity) return true;
        if (b("pGhost") && e instanceof CreeperEntity cr && cr.isCharged()) return true;
        if (b("pGoblin") && y > 127 && (n.contains("goblin") || n.contains("weakling") || n.contains("knifethrower") || n.contains("fireslinger"))) return true;
        if (b("pIce") && (n.contains("ice walker") || n.contains("glacite walker"))) return true;
        return false;
    }

    /** Set by another macro (V5's setExternalTargets): only these names, presets ignored. */
    List<String> forceNames = null;
    private int forceRange = 0;

    /** Stops Combat Bot's walking (for Sun Gecko). */
    void halt(MinecraftClient c) {
        stopWalking(c);
    }

    /** Runs one tick of combat for another macro (Sun Gecko), without turning Combat Bot on. */
    void driveExternally(MinecraftClient c, ClientPlayerEntity p, ClientWorld w, List<String> names) {
        driveExternally(c, p, w, names, 0);
    }

    /** Same, searching this far for targets (0 = Combat Bot's own search range). */
    void driveExternally(MinecraftClient c, ClientPlayerEntity p, ClientWorld w, List<String> names, int range) {
        forceRange = range;
        settings();
        nowMs = System.currentTimeMillis();
        ticks++;
        forceNames = names;
        try {
            onTick(c, p, w);
        } finally {
            forceNames = null;
            forceRange = 0;
        }
    }

    private List<LivingEntity> candidates(ClientPlayerEntity p, ClientWorld w) {
        if (forceNames != null) {
            List<LivingEntity> out = new ArrayList<>(MH.mobs(w, p, forceRange > 0 ? forceRange : i("range"), x -> !MH.realPlayer(x) && x.getHealth() > 0, forceNames.toArray(new String[0])));
            out.removeIf(e -> blacklist.containsKey(e.getUuid()));
            return out;
        }
        List<String> names = list("names"), black = list("blacklist");
        List<LivingEntity> out = new ArrayList<>();
        for (LivingEntity e : MH.mobs(w, p, i("range"), x -> !MH.realPlayer(x) && x.getHealth() > 0)) {
            if (blacklist.containsKey(e.getUuid())) continue;
            boolean ok = presetMatch(e);
            if (!ok && !names.isEmpty()) ok = !MH.mobs(w, p, i("range"), x -> x == e, names.toArray(new String[0])).isEmpty();
            if (!ok) continue;
            String n = MH.fullLabel(e).toLowerCase(Locale.ROOT);
            if (black.stream().anyMatch(n::contains)) continue;
            out.add(e);
        }
        return out;
    }

    @Override
    protected void onTick(MinecraftClient c, ClientPlayerEntity p, ClientWorld w) {
        blacklist.values().removeIf(t -> t < nowMs);
        if (target != null && (!target.isAlive() || target.isRemoved() || target.getHealth() <= 0)) {
            kills++;
            target = null;
        }
        if (target != null && nowMs - targetSince > 25000) {
            blacklist.put(target.getUuid(), nowMs + 30000);
            com.example.macrohub.Doctor.event("giveup");
            target = null;
        }
        if (target == null) {
            List<LivingEntity> l = candidates(p, w);
            if (l.isEmpty()) {
                stopWalking(c);
                Keys.stopMoving(c);
                status = "No targets (" + kills + " kills)";
                return;
            }
            target = l.get(0);
            targetSince = nowMs;
            stopWalking(c);
        }
        double d = p.distanceTo(target);
        status = "Fighting " + MH.label(target) + " (" + kills + " kills)";
        // walk straight only when nothing is in the way; otherwise (or when straight walking got stuck) use the pathfinder
        boolean usePath = d > i("path") || nowMs < pathUntil || (d > 3.5 && !straightLineClear(w, p, target));
        if (usePath) {
            status = "Walking to " + MH.label(target) + " (" + kills + " kills)";
            // the mob moved away from where we're walking to: plan again
            if (walker != null && walkGoal != null && target.getBlockPos().getSquaredDistance(walkGoal) > 9 && nowMs - walkStarted > 1500) stopWalking(c);
            if (walker == null) {
                walkGoal = target.getBlockPos();
                walkStarted = nowMs;
                walkTo(walkGoal, 2.5);
            }
            if (!walking(c) && lastWalk == com.example.ghostbot.Walker.Result.FAILED) {
                blacklist.put(target.getUuid(), nowMs + 15000);
                com.example.macrohub.Doctor.event("giveup");
                target = null;
            }
            return;
        }
        stopWalking(c);
        walkGoal = null;
        Vec3d aim = target.getBoundingBox().getCenter();
        MH.aim(p, aim, i("turn") / 10f);
        // melee reach is measured from your eyes to the mob's hitbox (3 blocks); get well inside it
        boolean ranged = s("button").equals("Right Click");
        net.minecraft.util.math.Box bb = target.getBoundingBox();
        Vec3d eye = p.getEyePos();
        double rx = Math.max(Math.max(bb.minX - eye.x, 0), eye.x - bb.maxX), ry = Math.max(Math.max(bb.minY - eye.y, 0), eye.y - bb.maxY),
                rz = Math.max(Math.max(bb.minZ - eye.z, 0), eye.z - bb.maxZ);
        double reach = Math.sqrt(rx * rx + ry * ry + rz * rz);
        if (ranged ? d > 4.5 : reach > 2.6) {
            Keys.move(c, p, MH.angles(p.getEyePos(), aim)[0], true, MH.needJump(p));
            // walking straight but not getting anywhere (a wall, a ledge, a fence): let the pathfinder take over for a while
            Vec3d pos = p.getEntityPos();
            if (straightFrom == null || pos.distanceTo(straightFrom) > 0.6) {
                straightFrom = pos;
                straightSince = nowMs;
            } else if (nowMs - straightSince > 1200) {
                pathUntil = nowMs + 6000;
                straightFrom = null;
            }
        } else {
            Keys.stopMoving(c);
            straightFrom = null;
        }
        boolean inRange = ranged ? d < 6 : reach <= 2.95;
        if (inRange && MH.angleTo(p, aim) < 30 && nowMs >= nextAttack) {
            if (ranged) MH.useItem(c);
            else {
                // hit the mob itself even if the crosshair is on its name tag or a mob in front of it
                Entity hit = c.crosshairTarget instanceof net.minecraft.util.hit.EntityHitResult eh ? eh.getEntity() : null;
                MH.attack(c, hit instanceof LivingEntity le && !(hit instanceof net.minecraft.entity.decoration.ArmorStandEntity)
                        && candidates(p, w).contains(le) ? hit : target);
            }
            nextAttack = nowMs + 1000 / Math.max(1, i("cps")) + (long) (Math.random() * 30);
        }
    }
}
