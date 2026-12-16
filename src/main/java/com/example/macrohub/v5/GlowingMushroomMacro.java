package com.example.macrohub.v5;

import com.example.macrohub.Failsafe;
import com.example.macrohub.MH;
import com.example.macrohub.MacroBase;
import com.example.macrohub.Nuke;
import com.example.macrohub.PacketHooks;
import com.example.macrohub.Setting;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * V5 "Glowing Mushroom Macro": glowing mushrooms in the Glowing Mushroom Cave give off potion-swirl
 * particles; it remembers those mushrooms (15 s), walks to the nearest and harvests every glowing one in
 * reach (Click: turn + left click; Nuker: break packets).
 */
public class GlowingMushroomMacro extends MacroBase {

    private final Map<BlockPos, Long> glowing = new HashMap<>();
    private final Map<BlockPos, Long> blacklist = new HashMap<>();
    private BlockPos target = null, goal = null;
    private long since = 0;
    private int harvested = 0;

    public GlowingMushroomMacro() {
        super("v5glowshroom", "Glowing Mushrooms", "Farming", "V5's Glowing Mushroom macro: spots glowing mushrooms in the "
                + "Glowing Mushroom Cave by their particles, walks to them and harvests every one in reach.");
        PacketHooks.PARTICLES.add((type, x, y, z) -> {
            if (type.getType() != ParticleTypes.ENTITY_EFFECT) return;
            MinecraftClient c = MinecraftClient.getInstance();
            if (c.world == null) return;
            BlockPos b = BlockPos.ofFloored(x, y, z);
            String id = MH.blockId(c.world.getBlockState(b));
            if (id.equals("red_mushroom") || id.equals("brown_mushroom")) glowing.put(b, System.currentTimeMillis() + 15000);
        });
    }

    @Override
    protected void addSettings(List<Setting> s) {
        s.add(choice("mode", "Harvest mode", "Click = turn and left click, Nuker = break packets", List.of("Click", "Nuker"), "Click"));
        s.add(new Setting.Info(() -> "Tracked: " + glowing.size() + ", harvested: " + harvested));
    }

    @Override
    protected void onStart(MinecraftClient c) {
        harvested = 0;
        target = goal = null;
        blacklist.clear();
    }

    private boolean isShroom(ClientWorld w, BlockPos b) {
        String id = MH.blockId(w.getBlockState(b));
        return id.equals("red_mushroom") || id.equals("brown_mushroom");
    }

    @Override
    protected void onTick(MinecraftClient c, ClientPlayerEntity p, ClientWorld w) {
        if (!MH.area().isEmpty() && !MH.area().contains("Farming Islands")) {
            if (ticks % 200 == 1) {
                Failsafe.expectTeleport(10000);
                MH.command("warp glowing_mushroom_cave");
            }
            status = "Warping to the Glowing Mushroom Cave";
            return;
        }
        glowing.entrySet().removeIf(e -> e.getValue() < nowMs || !isShroom(w, e.getKey()));
        blacklist.values().removeIf(t -> t < nowMs);
        Vec3d eye = p.getEyePos();
        BlockPos inReach = null;
        double bd = Double.MAX_VALUE;
        for (BlockPos b : glowing.keySet()) {
            if (blacklist.containsKey(b)) continue;
            double d = eye.distanceTo(Vec3d.ofCenter(b));
            if (d <= 4.5 && d < bd) {
                bd = d;
                inReach = b;
            }
        }
        if (inReach != null) {
            stopWalking(c);
            if (s("mode").equals("Nuker")) {
                Nuke.packet(c, inReach);
                glowing.remove(inReach);
                harvested++;
            } else {
                if (!inReach.equals(target)) {
                    target = inReach;
                    since = nowMs;
                }
                MH.aim(p, new Vec3d(inReach.getX() + 0.5, inReach.getY() + 0.25, inReach.getZ() + 0.5), 2.4f);
                if (MH.lookingAt(inReach)) {
                    MH.leftClick(c);
                    glowing.remove(inReach);
                    harvested++;
                } else if (nowMs - since > 3000) blacklist.put(inReach, nowMs + 3000);
            }
            status = "Harvesting (" + harvested + ")";
            return;
        }
        if (walking(c)) {
            status = "Walking to a glowing mushroom";
            if (goal != null && !glowing.containsKey(goal)) stopWalking(c);
            return;
        }
        if (lastWalk == com.example.ghostbot.Walker.Result.FAILED && goal != null) blacklist.put(goal, nowMs + 10000);
        lastWalk = null;
        BlockPos nearest = null;
        bd = Double.MAX_VALUE;
        for (BlockPos b : glowing.keySet()) {
            if (blacklist.containsKey(b)) continue;
            double d = b.getSquaredDistance(p.getBlockPos());
            if (d < bd) {
                bd = d;
                nearest = b;
            }
        }
        if (nearest == null) {
            status = "Waiting for glowing mushrooms";
            return;
        }
        goal = nearest;
        walkTo(nearest, 3.0);
    }
}
