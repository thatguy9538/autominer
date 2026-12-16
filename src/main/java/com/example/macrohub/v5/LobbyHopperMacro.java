package com.example.macrohub.v5;

import com.example.macrohub.Failsafe;
import com.example.macrohub.Hub;
import com.example.macrohub.MH;
import com.example.macrohub.MacroBase;
import com.example.macrohub.Setting;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;

import java.util.List;

/** V5 "Lobby Hopper": hops Crystal Hollows lobbies (/is, /warp ch) until it finds one at or under the max lobby day. */
public class LobbyHopperMacro extends MacroBase {

    private long last = 0;
    private int hops = 0;

    public LobbyHopperMacro() {
        super("v5lobbyhopper", "Lobby Hopper", "Mining", "V5's lobby hopper: warps between Crystal Hollows lobbies until it "
                + "finds a fresh one (lobby day at or under the max).");
    }

    @Override
    protected void addSettings(List<Setting> s) {
        s.add(number("day", "Max lobby day", "", 0, 18, 1, "", 5));
    }

    @Override
    protected boolean useFailsafe() {
        return false;
    }

    @Override
    protected boolean usesKeys() {
        return false;
    }

    @Override
    protected void onStart(MinecraftClient c) {
        last = 0;
        hops = 0;
    }

    @Override
    protected void onTick(MinecraftClient c, ClientPlayerEntity p, ClientWorld w) {
        long day = w.getTimeOfDay() / 24000L;
        status = "Day " + day + ", " + hops + " hops";
        if (nowMs - last < 3500) return;
        last = nowMs;
        Failsafe.expectTeleport(10000);
        if (!MH.area().equals("Crystal Hollows")) {
            MH.command("warp ch");
            hops++;
        } else if (day > i("day")) {
            MH.command("is");
        } else {
            quit(c, "found a day " + day + " lobby.");
        }
    }
}
