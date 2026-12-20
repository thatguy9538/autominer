package com.example.macrohub.v5;

import com.example.macrohub.BlockMiner;
import com.example.macrohub.Hub;
import com.example.macrohub.MacroBase;
import com.example.macrohub.Route;
import com.example.macrohub.Setting;
import com.example.macrohub.Travel;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;

import java.util.List;
import java.util.Map;

/**
 * Shared by V5's Gemstone Macro and Ore Macro: a loop of waypoints; at each, mine everything of the
 * chosen kind in reach, then Etherwarp (or walk) to the next waypoint.
 */
public abstract class RouteMinerMacro extends MacroBase {

    protected final Route route;
    protected final BlockMiner miner = new BlockMiner();
    private int index = 0, idle = 0;
    private Travel travel;
    private boolean mining = false;

    protected RouteMinerMacro(String id, String name, String desc) {
        super(id, name, "Mining", desc);
        route = new Route(id + ".route");
    }

    protected abstract Map<String, Integer> costs();

    protected boolean etherwarp() {
        return true;
    }

    protected void addRouteSettings(List<Setting> s) {
        route.addSettings(s, "waypoint");
        s.add(toggle("sneak", "Sneak while mining", "Crouch while mining and while moving in the vein (no falling off edges)", true));
        s.add(toggle("move", "Move in the vein", "Walk (crouched if Sneak is on) to gems just out of reach before warping on", true));
        s.add(number("patch", "Patch size", "Only walk to a patch with at least this many blocks close together", 1, 8, 1, " blocks", 2));
        s.add(number("moveRange", "Move range", "How far it walks from the waypoint to reach more of the vein", 5, 12, 1, " blocks", 7));
        s.add(toggle("ability", "Use pickaxe ability", "", true));
        s.add(number("turn", "Turn speed", "", 5, 40, 1, "", 18));
        s.add(number("lagwait", "Lag-back wait", "After a block breaks, keep mining that spot this long in case the server puts it back", 0, 1500, 50, " ms", 400));
    }

    @Override
    protected void onStart(MinecraftClient c) {
        if (route.isEmpty()) {
            quit(c, "add some waypoints first (settings).");
            return;
        }
        miner.reset(c);
        miner.mined = 0;
        miner.costs = costs();
        miner.movement = b("move");
        miner.approachReach = i("moveRange");
        miner.minCluster = i("patch");
        miner.sneakWhileMining = b("sneak");
        miner.useAbility = b("ability");
        miner.turnSpeed = i("turn") / 10f;
        miner.lagWaitMs = i("lagwait");
        index = route.nearest(c.player.getBlockPos());
        mining = Travel.at(c.player, route.get(index));
        travel = null;
        idle = 0;
    }

    @Override
    protected void onStop(MinecraftClient c) {
        if (travel != null) travel.cancel(c);
        miner.reset(c);
    }

    @Override
    protected void onChat(MinecraftClient c, String msg) {
        if (msg.contains("is now available!")) miner.abilityAvailable();
    }

    @Override
    protected void onTick(MinecraftClient c, ClientPlayerEntity p, ClientWorld w) {
        if (mining) {
            if (miner.tick(c, p, w)) {
                idle = 0;
                status = "Waypoint " + (index + 1) + "/" + route.size() + ": " + miner.status;
                return;
            }
            if (++idle < 6) return;
            mining = false;
            index = (index + 1) % route.size();
            travel = new Travel(route.get(index), etherwarp());
        }
        if (travel == null) travel = new Travel(route.get(index), etherwarp());
        status = "Going to waypoint " + (index + 1) + "/" + route.size();
        Travel.Result r = travel.tick(c);
        if (r == Travel.Result.WORKING) return;
        if (r == Travel.Result.FAILED) {
            Hub.say(c, name + ": " + travel.why + ", skipping it.");
            index = (index + 1) % route.size();
            travel = null;
            return;
        }
        travel = null;
        mining = true;
        idle = 0;
    }
}
