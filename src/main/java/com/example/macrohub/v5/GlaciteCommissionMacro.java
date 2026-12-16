package com.example.macrohub.v5;

import com.example.macrohub.Hub;
import com.example.macrohub.MH;
import com.example.macrohub.MacroBase;
import com.example.macrohub.Setting;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;

import java.util.List;
import java.util.Locale;

/**
 * V5 "Glacite Commission Macro": reads your Glacite commissions from the tab list, mines the matching
 * ore with the Tunnels Miner, and claims finished commissions with a Royal Pigeon (or /commissions).
 */
public class GlaciteCommissionMacro extends MacroBase {

    private final TunnelsMinerMacro tunnels;
    private String current = null;
    private int claimStep = 0;
    private long claimAt = 0;

    public GlaciteCommissionMacro(TunnelsMinerMacro tunnels) {
        super("v5glacitecomm", "Glacite Commissions", "Mining", "V5's Glacite commission macro: reads your Glacite Tunnels "
                + "commissions (Glacite / Umber / Tungsten / gemstone collectors), mines the right ore with the Tunnels Miner, "
                + "and claims them with a Royal Pigeon.");
        this.tunnels = tunnels;
    }

    @Override
    protected void addSettings(List<Setting> s) {
        s.add(number("cold", "Cold warp threshold", "", 10, 90, 5, "", 20));
        s.add(new Setting.Info(() -> "Current: " + (current == null ? "-" : current)));
    }

    /** First unfinished commission the tunnels miner can do, as an ore name. */
    static String pickCommission() {
        boolean in = false;
        for (String l : MH.tab()) {
            if (l.replaceAll("[^A-Za-z]", "").equalsIgnoreCase("commissions")) {
                in = true;
                continue;
            }
            if (!in) continue;
            if (l.isBlank() || !l.contains(":")) break;
            if (l.contains("DONE")) continue;
            String low = l.toLowerCase(Locale.ROOT);
            for (String ore : TunnelsMinerMacro.ORES) if (low.startsWith(ore.toLowerCase(Locale.ROOT))) return ore;
        }
        return null;
    }

    static boolean anyDone() {
        for (String l : MH.tab()) if (l.contains("DONE")) return true;
        return false;
    }

    @Override
    protected void onStart(MinecraftClient c) {
        current = null;
        claimStep = 0;
        tunnels.managedBy = this;
    }

    @Override
    protected void onStop(MinecraftClient c) {
        if (tunnels.running()) tunnels.stop(c);
        tunnels.managedBy = null;
    }

    @Override
    protected boolean pauseInMenus() {
        return false;
    }

    @Override
    protected void onChat(MinecraftClient c, String msg) {
        if (msg.contains("Commission Complete!") || msg.toUpperCase().contains("COMMISSION COMPLETE")) claimStep = 1;
    }

    @Override
    protected void onTick(MinecraftClient c, ClientPlayerEntity p, ClientWorld w) {
        if (claimStep > 0 || (anyDone() && c.currentScreen == null && claimStep == 0 && ticks % 100 == 0)) {
            claim(c, p);
            return;
        }
        if (c.currentScreen != null) return;
        String ore = pickCommission();
        if (ore == null) {
            status = "No Glacite mining commission";
            if (tunnels.running()) tunnels.stop(c);
            return;
        }
        if (!ore.equals(current) || !tunnels.running()) {
            current = ore;
            tunnels.oreOverride = ore;
            if (!tunnels.running()) tunnels.start(c);
            tunnels.oreOverride = ore;
        }
        status = "Commission: " + ore + " - " + tunnels.status();
    }

    private void claim(MinecraftClient c, ClientPlayerEntity p) {
        if (claimStep == 0) claimStep = 1;
        if (tunnels.running()) tunnels.stop(c);
        if (nowMs < claimAt) return;
        status = "Claiming commissions";
        switch (claimStep) {
            case 1 -> {
                if (MH.hold(p, "Royal Pigeon")) MH.useItem(c);
                else MH.command("commissions");
                claimStep = 2;
                claimAt = nowMs + 700;
            }
            case 2 -> {
                if (!MH.menuTitle().contains("Commissions")) {
                    if (nowMs - claimAt > 4000) {
                        claimStep = 0;
                        Hub.say(c, name + ": couldn't open the commissions menu.");
                    }
                    return;
                }
                for (int i = 0; i < MH.menuSize(); i++) {
                    if (MH.loreText(MH.slot(i)).contains("COMPLETED")) {
                        MH.click(i);
                        claimAt = nowMs + 400;
                        return;
                    }
                }
                MH.closeMenu();
                claimStep = 0;
                claimAt = nowMs + 500;
                if (MH.hotbar(p, "Drill", "Pickaxe", "Gauntlet") >= 0) MH.hold(p, "Drill", "Pickaxe", "Gauntlet");
            }
            default -> claimStep = 0;
        }
    }

    @Override
    public boolean exclusive() {
        return true;
    }

    @Override
    protected boolean usesKeys() {
        return false;
    }

    @Override
    protected boolean useFailsafe() {
        return false;
    }
}
