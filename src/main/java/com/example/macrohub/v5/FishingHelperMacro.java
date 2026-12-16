package com.example.macrohub.v5;

import com.example.macrohub.MH;
import com.example.macrohub.MacroBase;
import com.example.macrohub.Setting;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;

import java.util.List;

/** V5 "Fishing Helper": reels in when the "!!!" shows, recasts, and can swap pet after each recast. */
public class FishingHelperMacro extends MacroBase {

    private int step = 20, delay = 0, caught = 0;
    private long castAt = 0;

    public FishingHelperMacro() {
        super("v5fishhelper", "Fishing Helper", "Fishing", "V5's fishing helper: hold your rod and start - it reels in on the "
                + "\"!!!\", recasts, and optionally swaps pet after each recast. Kill sea creatures yourself.");
    }

    @Override
    protected void addSettings(List<Setting> s) {
        s.add(toggle("pet", "Pet swap after recast", "", false));
        s.add(number("petSlot", "Pet slot (recast)", "Slot in the /pets menu", 10, 43, 1, "", 10));
        s.add(toggle("slug", "Slugfish mode", "Wait before reeling (for Slugfish)", false));
        s.add(number("slugWait", "Slugfish wait", "", 0, 30, 1, " s", 0));
    }

    @Override
    protected boolean usesKeys() {
        return false;
    }

    @Override
    protected boolean pauseInMenus() {
        return false;
    }

    @Override
    protected void onStart(MinecraftClient c) {
        step = 20;
        delay = 2;
        caught = 0;
        MH.hold(c.player, "Rod");
    }

    @Override
    protected void onTick(MinecraftClient c, ClientPlayerEntity p, ClientWorld w) {
        status = "Caught " + caught;
        if (delay > 0) {
            delay--;
            return;
        }
        switch (step) {
            case 0 -> {
                if (c.currentScreen != null) return;
                if (b("slug") && nowMs - castAt < i("slugWait") * 1000L) return;
                if (!Fishing.bite(w, p)) return;
                MH.useItem(c);
                caught++;
                step = 20;
                delay = Fishing.rnd(1, 4);
            }
            case 20 -> {
                if (c.currentScreen != null) return;
                MH.hold(p, "Rod");
                MH.useItem(c);
                castAt = nowMs;
                if (b("pet")) {
                    step = 30;
                    delay = Fishing.rnd(2, 5);
                } else {
                    step = 0;
                    delay = Fishing.rnd(1, 4);
                }
            }
            case 30 -> {
                MH.command("pets");
                step = 31;
                delay = Fishing.rnd(5, 9);
            }
            case 31 -> {
                if (MH.menuTitle().contains("Pets")) MH.click(i("petSlot"));
                step = 32;
                delay = 3;
            }
            case 32 -> {
                MH.closeMenu();
                step = 0;
                delay = Fishing.rnd(1, 4);
            }
            default -> step = 0;
        }
    }
}
