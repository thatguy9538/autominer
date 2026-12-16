package com.example.macrohub.v5;

import com.example.ghostbot.Keys;
import com.example.macrohub.MH;
import com.example.macrohub.MacroBase;
import com.example.macrohub.Route;
import com.example.macrohub.Setting;
import com.example.macrohub.Travel;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

import java.util.List;

/**
 * V5 "Route Walker": loops through your waypoints - walks in a straight line (sprinting) to each,
 * or Etherwarps if set - optionally holding left click and sneaking, with an optional fixed pitch.
 */
public class RouteWalkerMacro extends MacroBase {

    private final Route route = new Route("v5routewalker.route");
    private int index = 0, stuck = 0;
    private Travel ether = null;
    private Vec3d last = null;

    public RouteWalkerMacro() {
        super("v5routewalker", "Route Walker", "Other", "V5's route walker: walks (or Etherwarps) around a loop of waypoints, "
                + "optionally holding left click and sneaking - e.g. for farming mobs or blocks along a path.");
    }

    @Override
    protected void addSettings(List<Setting> s) {
        route.addSettings(s, "waypoint");
        s.add(choice("move", "Movement", "", List.of("Walk", "Etherwarp", "Pathfind"), "Walk"));
        s.add(toggle("left", "Left click", "Hold left click while walking", false));
        s.add(number("leftSlot", "Left click slot", "Hotbar slot to hold (0 = don't change)", 0, 9, 1, "", 0));
        s.add(toggle("sneak", "Sneak", "", false));
        s.add(toggle("lockPitch", "Lock pitch", "", false));
        s.add(number("pitch", "Pitch", "", -90, 90, 5, "°", 0));
    }

    @Override
    protected void onStart(MinecraftClient c) {
        if (route.isEmpty()) {
            quit(c, "add some waypoints first (settings).");
            return;
        }
        index = route.nearest(c.player.getBlockPos());
        ether = null;
        stuck = 0;
    }

    @Override
    protected void onTick(MinecraftClient c, ClientPlayerEntity p, ClientWorld w) {
        BlockPos pt = route.get(index);
        status = "Waypoint " + (index + 1) + "/" + route.size();
        if (i("leftSlot") > 0) p.getInventory().setSelectedSlot(i("leftSlot") - 1);
        String mode = s("move");
        if (!mode.equals("Walk")) {
            if (ether == null) ether = new Travel(pt, mode.equals("Etherwarp"));
            holdAttack(c, b("left") && mode.equals("Pathfind"));
            Travel.Result r = ether.tick(c);
            if (r == Travel.Result.WORKING) return;
            ether = null;
            index = (index + 1) % route.size();
            return;
        }
        Vec3d to = new Vec3d(pt.getX() + 0.5, pt.getY() + 1, pt.getZ() + 0.5);
        double flat = Math.hypot(to.x - p.getX(), to.z - p.getZ());
        if (flat < 0.8) {
            index = (index + 1) % route.size();
            return;
        }
        float[] a = MH.angles(p.getEyePos(), to.add(0, 1, 0));
        MH.aimAngles(p, a[0], b("lockPitch") ? i("pitch") : p.getPitch(), 1.0f);
        Keys.move(c, p, a[0], !b("sneak"), MH.needJump(p));
        sneak(c, b("sneak"));
        holdAttack(c, b("left"));
        Vec3d pos = MH.pos(p);
        stuck = last != null && pos.squaredDistanceTo(last) < 0.0005 ? stuck + 1 : 0;
        last = pos;
        if (stuck > 80) {
            stuck = 0;
            index = (index + 1) % route.size();
        }
    }
}
