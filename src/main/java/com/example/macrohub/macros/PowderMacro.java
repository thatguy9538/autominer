package com.example.macrohub.macros;

import com.example.macrohub.Macro;
import com.example.macrohub.Setting;
import com.example.powderassist.PowderAssistClient;
import com.example.powderassist.PowderScreen;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.Screen;

import java.util.List;

/** Powder Assist (Crystal Hollows powder grinding). */
public class PowderMacro extends Macro {
    public PowderMacro() {
        super("powder", "Powder Assist", "Mining", "Crystal Hollows powder grinding: auto-mines hardstone/gemstones/ores, "
                + "solves treasure chests, chest ESP and tracers, powder HUD.");
    }

    @Override
    public boolean running() {
        return PowderAssistClient.autoMine;
    }

    @Override
    public void start(MinecraftClient c) {
        PowderAssistClient.setAutoMine(c, true);
    }

    @Override
    public void stop(MinecraftClient c) {
        PowderAssistClient.setAutoMine(c, false);
    }

    @Override
    public String status() {
        return "Auto-mining";
    }

    @Override
    public void save() {
        PowderAssistClient.save();
    }

    @Override
    public Screen ownScreen(Screen parent) {
        return new PowderScreen();
    }

    @Override
    protected void addSettings(List<Setting> s) {
        s.add(new Setting.Toggle("Mine hardstone", "", () -> PowderAssistClient.mineHardstone, v -> PowderAssistClient.mineHardstone = v));
        s.add(new Setting.Toggle("Mine gemstones", "", () -> PowderAssistClient.mineGemstones, v -> PowderAssistClient.mineGemstones = v));
        s.add(new Setting.Toggle("Mine ores", "", () -> PowderAssistClient.mineOres, v -> PowderAssistClient.mineOres = v));
        s.add(new Setting.Number("Turn speed", "", 1, 20, 1, "", () -> PowderAssistClient.turnSpeed, v -> PowderAssistClient.turnSpeed = v));
        s.add(new Setting.Toggle("Chest solver", "Shows where to click on treasure chests", () -> PowderAssistClient.solver, v -> PowderAssistClient.solver = v));
        s.add(new Setting.Toggle("Solver auto-click", "", () -> PowderAssistClient.solverAutoClick, v -> PowderAssistClient.solverAutoClick = v));
        s.add(new Setting.Toggle("Chest ESP", "", () -> PowderAssistClient.esp, v -> PowderAssistClient.esp = v));
        s.add(new Setting.Toggle("Tracers", "", () -> PowderAssistClient.tracers, v -> PowderAssistClient.tracers = v));
        s.add(new Setting.Toggle("Powder HUD", "", () -> PowderAssistClient.hud, v -> PowderAssistClient.hud = v));
    }
}
