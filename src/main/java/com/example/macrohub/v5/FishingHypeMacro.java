package com.example.macrohub.v5;

import com.example.macrohub.MH;
import com.example.macrohub.MacroBase;
import com.example.macrohub.Setting;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;

import java.util.List;

/**
 * V5 "Fishing Macro" (general hype): reel in, swap to your Hyperion and click it (more for Thunder),
 * place a deployable every few minutes, swap back to the rod and recast; optional pet swap.
 */
public class FishingHypeMacro extends MacroBase {

    private int step = -2, delay = 0, clicksLeft = 0, caught = 0;
    private boolean thunder = false, eel = false;
    private long deployAt = 0;

    public FishingHypeMacro() {
        super("v5fishhype", "Fishing Macro (Hype)", "Fishing", "V5's fishing macro: reels in on the \"!!!\", kills the sea "
                + "creature with your Hyperion (wither impact), places a deployable now and then, and recasts.");
    }

    @Override
    protected void addSettings(List<Setting> s) {
        s.add(number("rod", "Rod slot", "Hotbar slot", 1, 9, 1, "", 1));
        s.add(number("hype", "Hyperion slot", "", 1, 9, 1, "", 2));
        s.add(number("clicks", "Hyperion clicks", "", 0, 10, 1, "", 1));
        s.add(number("clicksThunder", "Hyperion clicks (Thunder)", "", 0, 20, 1, "", 4));
        s.add(number("cd", "Tick cooldown", "Ticks between steps", 1, 20, 1, "", 5));
        s.add(number("rnd", "Random extra ticks", "", 0, 10, 1, "", 2));
        s.add(toggle("deploy", "Use deployable", "", false));
        s.add(number("deploySlot", "Deployable slot", "", 1, 9, 1, "", 3));
        s.add(number("deployCd", "Deployable cooldown", "", 30, 600, 10, " s", 180));
        s.add(toggle("pet", "Pet swap", "Swap pet after recasting", false));
        s.add(number("petSlot", "Pet slot", "Slot in /pets", 10, 43, 1, "", 10));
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
        step = -2;
        delay = 0;
        caught = 0;
        thunder = eel = false;
    }

    @Override
    protected void onChat(MinecraftClient c, String msg) {
        if (msg.toLowerCase().contains("thunder")) thunder = true;
        if (msg.toLowerCase().contains("fire eel")) eel = true;
    }

    private void slot(ClientPlayerEntity p, int oneBased) {
        p.getInventory().setSelectedSlot(Math.max(0, Math.min(8, oneBased - 1)));
    }

    @Override
    protected void onTick(MinecraftClient c, ClientPlayerEntity p, ClientWorld w) {
        status = "Caught " + caught;
        if (delay > 0) {
            delay--;
            return;
        }
        delay = i("cd") + Fishing.rnd(0, i("rnd"));
        if (c.currentScreen != null && step < 7) return;
        switch (step) {
            case -2 -> {
                slot(p, i("rod"));
                step++;
            }
            case -1 -> {
                MH.useItem(c);
                step++;
            }
            case 0 -> {
                delay = 0;
                if (!Fishing.bite(w, p)) return;
                MH.useItem(c);
                caught++;
                step++;
            }
            case 1 -> {
                slot(p, i("hype"));
                clicksLeft = i("clicks");
                step++;
            }
            case 2 -> {
                if (clicksLeft > 0) {
                    MH.useItem(c);
                    clicksLeft--;
                } else if (thunder) {
                    thunder = false;
                    clicksLeft = i("clicksThunder");
                } else {
                    step = b("deploy") && nowMs - deployAt > i("deployCd") * 1000L ? 3 : 5;
                }
            }
            case 3 -> {
                slot(p, i("deploySlot"));
                step++;
            }
            case 4 -> {
                MH.useItem(c);
                deployAt = nowMs;
                step++;
            }
            case 5 -> {
                slot(p, i("rod"));
                step++;
            }
            case 6 -> {
                if (eel) {
                    eel = false;
                    return;
                }
                MH.useItem(c);
                step = b("pet") ? 7 : 0;
            }
            case 7 -> {
                MH.command("pets");
                delay *= 2;
                step++;
            }
            case 8 -> {
                if (MH.menuTitle().contains("Pets")) MH.click(i("petSlot"));
                step++;
            }
            case 9 -> {
                MH.closeMenu();
                step = 0;
            }
            default -> step = 0;
        }
    }
}
