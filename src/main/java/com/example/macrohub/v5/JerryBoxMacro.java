package com.example.macrohub.v5;

import com.example.macrohub.MH;
import com.example.macrohub.MacroBase;
import com.example.macrohub.Setting;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;

import java.util.List;

/** V5 "Jerry Box Macro": opens every Jerry Box in your hotbar, one after another. */
public class JerryBoxMacro extends MacroBase {

    private int state = 0, cooldown = 0, wait = 0, opened = 0;

    public JerryBoxMacro() {
        super("v5jerrybox", "Jerry Box Opener", "Other", "V5's Jerry Box macro: opens all the Jerry Boxes in your hotbar.");
    }

    @Override
    protected void addSettings(List<Setting> s) {
        s.add(number("delay", "Delay", "Ticks between actions", 0, 10, 1, " ticks", 3));
    }

    @Override
    protected boolean pauseInMenus() {
        return false;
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
        state = 1;
        cooldown = 0;
        opened = 0;
    }

    private void go(int s) {
        state = s;
        cooldown = i("delay");
    }

    @Override
    protected void onTick(MinecraftClient c, ClientPlayerEntity p, ClientWorld w) {
        status = "Opened " + opened;
        if (cooldown > 0) {
            cooldown--;
            return;
        }
        switch (state) {
            case 1 -> {
                if (!MH.holding(p, "Jerry Box")) {
                    if (!MH.hold(p, "Jerry Box")) {
                        quit(c, "no more Jerry Boxes (" + opened + " opened).");
                        return;
                    }
                    go(1);
                    return;
                }
                if (c.currentScreen != null) {
                    if (MH.menuTitle().contains("Open a Jerry Box")) {
                        wait = 10;
                        go(2);
                        return;
                    }
                    MH.closeMenu();
                    go(1);
                    return;
                }
                MH.useItem(c);
                wait = 10;
                go(2);
            }
            case 2 -> {
                if (!MH.menuTitle().contains("Open a Jerry Box") || MH.slot(22).isEmpty()) {
                    if (wait-- <= 0) go(1);
                    return;
                }
                MH.middleClick(22);
                opened++;
                go(3);
            }
            case 3 -> {
                MH.closeMenu();
                go(1);
            }
            default -> go(1);
        }
    }
}
