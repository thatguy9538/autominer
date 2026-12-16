package com.example.macrohub.macros;

import com.example.macrohub.Macro;
import com.example.macrohub.Setting;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.option.KeybindsScreen;

import java.util.List;

/** Wardrobe Keys (a tool: hotkeys, nothing to start). */
public class WardrobeTool extends Macro {
    public WardrobeTool() {
        super("wardrobe", "Wardrobe Keys", "Other", "Hotkeys that switch to a wardrobe slot (opens /wardrobe, clicks the slot, closes). "
                + "Set the keys in Controls > Key Binds > Wardrobe Keys.");
    }

    @Override
    public boolean running() {
        return false;
    }

    @Override
    public boolean startable() {
        return false;
    }

    @Override
    public boolean exclusive() {
        return false;
    }

    @Override
    public void start(MinecraftClient c) {
    }

    @Override
    public void stop(MinecraftClient c) {
    }

    @Override
    protected void addSettings(List<Setting> s) {
        s.add(new Setting.Action("Open Key Binds", "", () -> {
            MinecraftClient c = MinecraftClient.getInstance();
            c.setScreen(new KeybindsScreen(c.currentScreen, c.options));
        }));
    }
}
