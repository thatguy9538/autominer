package com.example.macrohub.macros;

import com.example.autominer.CommissionBot;
import com.example.autominer.CommissionScreen;
import com.example.macrohub.Macro;
import com.example.macrohub.Setting;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.Screen;

import java.util.List;

/** Auto Miner's Commission Bot. */
public class CommissionMacro extends Macro {
    public CommissionMacro() {
        super("commissions", "Commission Bot", "Mining", "Does Dwarven Mines commissions: reads them, travels to the area "
                + "(walking or etherwarp), mines or fights, and claims. Areas can be moved in its own screen.");
    }

    @Override
    public boolean running() {
        return CommissionBot.running;
    }

    @Override
    public void start(MinecraftClient c) {
        CommissionBot.setRunning(c, true);
    }

    @Override
    public void stop(MinecraftClient c) {
        CommissionBot.setRunning(c, false);
    }

    @Override
    public String status() {
        return CommissionBot.status;
    }

    @Override
    public void save() {
        CommissionBot.save();
    }

    @Override
    public Screen ownScreen(Screen parent) {
        return new CommissionScreen(parent);
    }

    @Override
    protected void addSettings(List<Setting> s) {
        s.add(new Setting.Toggle("Use etherwarp", "Etherwarp between areas when you have an AOTV", () -> CommissionBot.useEtherwarp, v -> CommissionBot.useEtherwarp = v));
        s.add(new Setting.Toggle("Built-in area spots", "Use the default spot for areas you haven't set", () -> CommissionBot.useDefaults, v -> CommissionBot.useDefaults = v));
        s.add(new Setting.Info(() -> {
            var list = CommissionBot.currentCommissions();
            if (list.isEmpty()) return "Commissions: (open the tab list in the Mines)";
            StringBuilder b = new StringBuilder("Commissions: ");
            for (var cm : list) b.append(cm.name()).append(" ").append(cm.done() ? "DONE" : cm.progress()).append("  ");
            return b.toString();
        }));
    }
}
