package com.example.macrohub.v5;

import com.example.ghostbot.Keys;
import com.example.ghostbot.v5.V5Camera;
import com.example.macrohub.Failsafe;
import com.example.macrohub.MH;
import com.example.macrohub.MacroBase;
import com.example.macrohub.Setting;
import com.example.macrohub.Travel;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.Entity;
import net.minecraft.entity.mob.ZombieEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * V5's Rat Macro (marked experimental in V5): finds Hub rats (tiny zombies), etherwarps or walks
 * near each one, shoots it with your weapon, and swaps lobby (/is then /warp hub) when none are left.
 * Ported from V5 (https://github.com/V5-Client/V5, GPL-3.0): {@code modules/other/RatMacro.js} and
 * {@code modules/visuals/RatESP.js} (island swap only, not the VIP hub selector).
 */
public class RatMacro extends MacroBase {

    private final Map<UUID, Long> dead = new HashMap<>();
    private final List<Vec3d> killZones = new ArrayList<>();
    private Entity target = null;
    private Travel travel = null;
    private long aimSince = 0, swapUntil = 0, nextTarget = 0;
    private int cleared = 0, swapStep = 0, attempts = 0;

    public RatMacro() {
        super("v5rat", "Rat Macro", "Combat", "V5's Rat Macro (experimental in V5): hunts Hub rats and shoots them with your weapon, changing lobby when they're all gone.");
    }

    @Override
    protected void addSettings(List<Setting> s) {
        s.add(number("slot", "Weapon slot", "Hotbar slot to shoot with", 1, 9, 1, "", 1));
    }

    @Override
    protected void onStart(MinecraftClient c) {
        dead.clear();
        killZones.clear();
        target = null;
        travel = null;
        swapStep = 0;
    }

    @Override
    protected void onStop(MinecraftClient c) {
        if (travel != null) travel.cancel(c);
        travel = null;
    }

    private static boolean rat(Entity e) {
        return e instanceof ZombieEntity && e.isAlive() && Math.abs(e.getWidth() - 0.49) <= 0.01 && Math.abs(e.getHeight() - 0.99) <= 0.01;
    }

    private List<Entity> rats(ClientWorld w, ClientPlayerEntity p) {
        List<Entity> out = new ArrayList<>();
        for (Entity e : w.getEntities()) {
            if (!rat(e) || dead.getOrDefault(e.getUuid(), 0L) > nowMs) continue;
            boolean nearKill = false;
            for (Vec3d k : killZones) if (k.squaredDistanceTo(e.getEntityPos()) < 49) nearKill = true;
            if (!nearKill) out.add(e);
        }
        out.sort((a, b) -> Double.compare(a.squaredDistanceTo(p), b.squaredDistanceTo(p)));
        return out;
    }

    @Override
    protected void onTick(MinecraftClient c, ClientPlayerEntity p, ClientWorld w) {
        status = (swapStep > 0 ? "Changing lobby" : target != null ? "Hunting" : "Waiting") + " - " + cleared + " rats";
        dead.values().removeIf(t -> t < nowMs - 60_000);
        if (swapStep > 0) {
            swap(c);
            return;
        }
        if (!MH.area().equals("Hub")) {
            Keys.stopMoving(c);
            return;
        }
        if (target != null && (!target.isAlive() || target.isRemoved())) {
            cleared++;
            killZones.add(target.getEntityPos());
            target = null;
            nextTarget = nowMs + 200;
        }
        if (target == null) {
            if (nowMs < nextTarget) return;
            List<Entity> r = rats(w, p);
            if (r.isEmpty()) {
                swapStep = 1;
                swapUntil = nowMs;
                return;
            }
            target = r.get(0);
            attempts = 0;
            aimSince = 0;
            if (travel != null) travel.cancel(c);
            travel = null;
        }
        double d = p.distanceTo(target);
        boolean see = MH.canSee(p, target.getBoundingBox().getCenter());
        if (d > 5 || !see) {
            if (travel == null) {
                if (++attempts > 2) {
                    dead.put(target.getUuid(), nowMs + 30_000);
                    target = null;
                    return;
                }
                travel = new Travel(target.getBlockPos().down(), true);
            }
            Travel.Result tr = travel.tick(c);
            if (tr != Travel.Result.WORKING) travel = null;
            return;
        }
        if (travel != null) {
            travel.cancel(c);
            travel = null;
        }
        Keys.stopMoving(c);
        p.getInventory().setSelectedSlot(i("slot") - 1);
        Vec3d aim = target.getBoundingBox().getCenter();
        float[] a = MH.angles(p.getEyePos(), aim);
        if (MH.angleTo(p, aim) > 4) {
            if (!V5Camera.turning()) V5Camera.lookAtAngles(p, a[0], a[1], 2.5f, null);
            if (aimSince == 0) aimSince = nowMs;
            if (nowMs - aimSince < 1500) return;
        }
        MH.useItem(c);
        dead.put(target.getUuid(), nowMs + 1500);
        aimSince = 0;
    }

    private void swap(MinecraftClient c) {
        if (nowMs < swapUntil) return;
        if (swapStep == 1) {
            Failsafe.expectTeleport(15000);
            MH.command("is");
            swapStep = 2;
            swapUntil = nowMs + 4000;
        } else if (swapStep == 2) {
            Failsafe.expectTeleport(15000);
            MH.command("warp hub");
            swapStep = 3;
            swapUntil = nowMs + 4000;
        } else {
            swapStep = 0;
            killZones.clear();
        }
    }
}
