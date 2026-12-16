package com.example.macrohub.v5;

import com.example.macrohub.MH;
import com.example.macrohub.MacroBase;
import com.example.macrohub.Setting;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.decoration.ArmorStandEntity;

import java.util.List;

/**
 * V5 "Voidgloom Helper": uses your katana's Soulcry whenever it's ready and places a Power Orb /
 * Flare when your Voidgloom boss spawns, then switches back to what you were holding.
 */
public class VoidgloomHelper extends MacroBase {

    private long lastSoulcry = 0, lastOwnStand = 0;
    private boolean bossActive = false, pendingDeploy = false;
    private int phase = 0, backSlot = -1;

    public VoidgloomHelper() {
        super("v5voidgloom", "Voidgloom Helper", "Combat", "V5's Voidgloom helper: auto Soulcry with your katana and a deployable "
                + "(Power Orb / Flare) when your Enderman Slayer boss spawns. Runs alongside other macros.");
    }

    @Override
    protected void addSettings(List<Setting> s) {
        s.add(toggle("soulcry", "Auto Soulcry", "", true));
        s.add(toggle("bossOnly", "Boss-only Soulcry", "", false));
        s.add(toggle("deploy", "Auto deployable", "Power Orb / Flare on boss spawn", true));
    }

    @Override
    public boolean exclusive() {
        return false;
    }

    @Override
    protected void onTick(MinecraftClient c, ClientPlayerEntity p, ClientWorld w) {
        if (ticks % 20 == 0) {
            String me = p.getName().getString().toLowerCase();
            boolean seen = false;
            for (ArmorStandEntity a : MH.stands(w, p, 30, "Spawned by")) if (MH.label(a).toLowerCase().endsWith(me)) seen = true;
            if (seen) {
                lastOwnStand = nowMs;
                if (!bossActive) {
                    bossActive = true;
                    pendingDeploy = b("deploy");
                }
            } else if (bossActive && nowMs - lastOwnStand > 5000) bossActive = false;
        }
        status = bossActive ? "Boss up" : "Waiting";
        if (MH.holding(p, "ragnarock")) return;
        switch (phase) {
            case 0 -> {
                if (pendingDeploy) {
                    int s = MH.hotbar(p, "Power Orb", "Flare", "Overflux", "Mana Flux", "Radiant");
                    pendingDeploy = false;
                    if (s >= 0) begin(p, s, 10);
                } else if (b("soulcry") && (!b("bossOnly") || bossActive) && nowMs - lastSoulcry > 4200) {
                    int s = MH.hotbar(p, "Katana", "Atomsplit", "Vorpal");
                    if (s >= 0) {
                        begin(p, s, 20);
                        lastSoulcry = nowMs;
                    }
                }
            }
            case 10, 20 -> {
                MH.useItem(c);
                phase++;
            }
            case 11, 21 -> {
                if (backSlot >= 0) p.getInventory().setSelectedSlot(backSlot);
                phase = 0;
            }
            default -> phase = 0;
        }
    }

    private void begin(ClientPlayerEntity p, int slot, int ph) {
        backSlot = p.getInventory().getSelectedSlot();
        p.getInventory().setSelectedSlot(slot);
        phase = ph;
    }
}
