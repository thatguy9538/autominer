package com.example.macrohub.v5;

import com.example.ghostbot.Keys;
import com.example.macrohub.Failsafe;
import com.example.macrohub.MH;
import com.example.macrohub.MacroBase;
import com.example.macrohub.Setting;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.LivingEntity;
import net.minecraft.util.math.BlockPos;

import java.util.List;

/**
 * V5 "Scatha Macro": in the Crystal Hollows, digs a long straight tunnel at y 31 toward the far side
 * of the Hollows (sneak off, W + left click, pitch 35) and kills Worms / Scathas when they spawn,
 * then goes back to digging. Start it standing in the tunnel at the height you want to dig.
 */
public class ScathaMacro extends MacroBase {

    private float yaw;
    private int kills = 0;
    private long lastHit = 0;

    public ScathaMacro() {
        super("v5scatha", "Scatha Macro", "Mining", "V5's Scatha macro: digs a straight tunnel through the Crystal Hollows "
                + "(start at about y 31 in the Magma Fields) and kills Worms and Scathas that spawn, swapping to your weapon.");
    }

    @Override
    protected void addSettings(List<Setting> s) {
        s.add(choice("weapon", "Weapon", "Hotbar item to kill worms with (name contains)", List.of("Sword", "Bow", "Juju", "Terminator", "Hyperion", "Midas"), "Sword"));
        s.add(number("cps", "Click delay", "Between hits", 50, 1000, 50, " ms", 150));
        s.add(toggle("warp", "Warp to the Hollows", "Use /warp ch if you're not there", true));
    }

    @Override
    protected void onStart(MinecraftClient c) {
        // dig toward whichever side of the Hollows (x 202 .. 823) is further away
        double x = c.player.getX();
        yaw = Math.abs(x - 823) > Math.abs(x - 202) ? -90 : 90;
        kills = 0;
    }

    @Override
    protected void onTick(MinecraftClient c, ClientPlayerEntity p, ClientWorld w) {
        if (b("warp") && !MH.area().isEmpty() && !MH.area().equals("Crystal Hollows")) {
            if (ticks % 200 == 1) {
                Failsafe.expectTeleport(10000);
                MH.command("warp ch");
            }
            status = "Warping to the Crystal Hollows";
            return;
        }
        List<LivingEntity> worms = MH.mobs(w, p, 7, null, "Worm", "Scatha");
        if (!worms.isEmpty()) {
            LivingEntity e = worms.get(0);
            Keys.stopMoving(c);
            holdAttack(c, false);
            MH.hold(p, s("weapon"));
            MH.aim(p, e.getBoundingBox().getCenter(), 2.2f);
            if (MH.lookingAt(e) && nowMs - lastHit > i("cps")) {
                MH.attack(c, e);
                lastHit = nowMs;
            }
            status = "Killing " + MH.label(e) + " (" + kills + " killed)";
            if (!e.isAlive()) kills++;
            return;
        }
        MH.hold(p, "Drill", "Pickaxe", "Gauntlet");
        BlockPos at = p.getBlockPos();
        boolean inPane = MH.blockId(w.getBlockState(at)).contains("glass");
        MH.aimAngles(p, yaw, inPane ? 60 : 35, 1.5f);
        BlockPos look = MH.crosshairBlock();
        boolean bedrock = look != null && MH.blockId(w.getBlockState(look)).contains("bedrock");
        holdAttack(c, !bedrock);
        Keys.move(c, p, yaw, false, false);
        if (bedrock) yaw = -yaw;
        status = "Digging (" + kills + " worms)";
    }
}
