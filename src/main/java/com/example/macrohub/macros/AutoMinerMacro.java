package com.example.macrohub.macros;

import com.example.autominer.AutoMinerClient;
import com.example.autominer.AutoMinerScreen;
import com.example.macrohub.Macro;
import com.example.macrohub.Setting;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.Screen;

import java.util.List;

/** Auto Miner (block miner). */
public class AutoMinerMacro extends Macro {
    public AutoMinerMacro() {
        super("autominer", "Auto Miner", "Mining", "Mines the block types you picked (gemstones, mithril, ores...) around you, "
                + "walking to the next ones. Pick blocks in its own screen (Add looked-at).");
    }

    @Override
    public boolean running() {
        return AutoMinerClient.enabled;
    }

    @Override
    public void start(MinecraftClient c) {
        AutoMinerClient.setEnabled(c, true);
    }

    @Override
    public void stop(MinecraftClient c) {
        AutoMinerClient.setEnabled(c, false);
    }

    @Override
    public String status() {
        return AutoMinerClient.isIdle() ? "Looking for blocks" : "Mining";
    }

    @Override
    public void save() {
        AutoMinerClient.settingsChanged(MinecraftClient.getInstance());
    }

    @Override
    public Screen ownScreen(Screen parent) {
        return new AutoMinerScreen();
    }

    @Override
    protected void addSettings(List<Setting> s) {
        s.add(new Setting.Info(() -> "Blocks picked: " + AutoMinerClient.targets.size()));
        s.add(new Setting.Toggle("Hold-click mode", "Hold left click (off: classic clicking)", () -> AutoMinerClient.holdMode,
                v -> AutoMinerClient.setHoldMode(MinecraftClient.getInstance(), v)));
        s.add(new Setting.Number("Turn amount", "How much of the way it turns per tick", 5, 60, 5, "%",
                () -> Math.round(AutoMinerClient.turnFraction * 100), v -> AutoMinerClient.turnFraction = v / 100f));
        s.add(new Setting.Number("Pause between blocks", "", 0, 40, 1, " ticks", () -> AutoMinerClient.pauseSetting, v -> AutoMinerClient.pauseSetting = v));
        s.add(new Setting.Number("Walk up to", "Longest walk to the next block", 1, 40, 1, " blocks", () -> AutoMinerClient.maxPath, v -> AutoMinerClient.maxPath = v));
        s.add(new Setting.Action("Add the block you're looking at", "", () -> AutoMinerClient.toggleLookedAt(MinecraftClient.getInstance())));
    }
}
