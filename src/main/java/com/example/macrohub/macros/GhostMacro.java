package com.example.macrohub.macros;

import com.example.ghostbot.Ability;
import com.example.ghostbot.Combat;
import com.example.ghostbot.GhostBotClient;
import com.example.macrohub.Hub;
import com.example.macrohub.Macro;
import com.example.macrohub.Setting;
import net.minecraft.client.MinecraftClient;

import java.util.Arrays;
import java.util.List;

/** Ghost Bot (Dwarven Mines, The Mist). */
public class GhostMacro extends Macro {
    public GhostMacro() {
        super("ghost", "Ghost Bot", "Combat", "Kills Ghosts in The Mist with V5's pathfinding and camera, a kill queue, "
                + "an ability item and failsafes. Stand in The Mist and start.");
    }

    @Override
    public boolean running() {
        return GhostBotClient.running;
    }

    @Override
    public void start(MinecraftClient c) {
        GhostBotClient.start(c);
    }

    @Override
    public void stop(MinecraftClient c) {
        GhostBotClient.stop(c, "Stopped.");
    }

    @Override
    public String status() {
        return GhostBotClient.status + " (" + Combat.kills + " kills)";
    }

    @Override
    public void save() {
        GhostBotClient.save();
    }

    @Override
    protected void addSettings(List<Setting> s) {
        s.add(new Setting.Toggle("Whole Mist area", "Fight anywhere in The Mist (off: only within the leash of the start spot)",
                () -> GhostBotClient.mistArea, v -> GhostBotClient.mistArea = v));
        s.add(new Setting.Toggle("V5 pathfinding", "V5's pathfinder and walker (off: Ghost Bot's own)", () -> GhostBotClient.v5Path, v -> GhostBotClient.v5Path = v));
        s.add(new Setting.Toggle("V5 fight camera", "V5's rotations (off: Ghost Bot's HumanAim)", () -> GhostBotClient.v5Camera, v -> GhostBotClient.v5Camera = v));
        s.add(new Setting.Number("Clicks per second", "Attack speed", 5, 15, 1, " CPS", () -> GhostBotClient.cps, v -> GhostBotClient.cps = v));
        s.add(new Setting.Number("Camera speed", "Degrees per second", 100, 800, 25, "°/s", () -> GhostBotClient.turnSpeed, v -> GhostBotClient.turnSpeed = v));
        s.add(new Setting.Number("Leash", "Blocks from the start spot (when not using the whole Mist)", 10, 80, 5, " blocks", () -> GhostBotClient.leash, v -> GhostBotClient.leash = v));
        s.add(new Setting.Number("Path-find beyond", "Walk straight to closer ghosts, path-find further ones", 5, 30, 1, " blocks", () -> GhostBotClient.pathThreshold, v -> GhostBotClient.pathThreshold = v));
        s.add(new Setting.Toggle("Right-click attack", "For ability weapons that attack with right click", () -> GhostBotClient.rightClick, v -> GhostBotClient.rightClick = v));
        addAbility(s);
        s.add(new Setting.Toggle("Ghost Bot HUD", "Its kill / drop counter", () -> GhostBotClient.hud, v -> GhostBotClient.hud = v));
    }

    private void addAbility(List<Setting> s) {
        s.add(new Setting.Info(() -> "Ability item: " + (Ability.item.isEmpty() ? "none" : Ability.item)));
        s.add(new Setting.Action("Use held item as ability item", "Hold the item, then click", () -> {
            MinecraftClient c = MinecraftClient.getInstance();
            String n = c.player == null ? null : Ability.setFromHand(c.player);
            Hub.say(c, n == null ? "Hold the item first." : "Ability item: " + n);
            GhostBotClient.save();
        }));
        s.add(new Setting.Action("Clear ability item", "", () -> {
            Ability.item = "";
            GhostBotClient.save();
        }));
        s.add(new Setting.Choice("Use ability", "Always / below an HP % / when a group of ghosts is close",
                Arrays.stream(Ability.When.values()).map(Enum::name).toList(),
                () -> Ability.when.name(), v -> Ability.when = Ability.When.valueOf(v)));
        s.add(new Setting.Number("Ability cooldown", "", 500, 30000, 500, " ms", () -> Ability.cooldownMs, v -> Ability.cooldownMs = v));
        s.add(new Setting.Number("Low HP at", "", 10, 90, 5, "%", () -> Ability.hpPercent, v -> Ability.hpPercent = v));
        s.add(new Setting.Number("Group size", "", 2, 10, 1, " ghosts", () -> Ability.group, v -> Ability.group = v));
        s.add(new Setting.Number("Group range", "", 2, 20, 1, " blocks", () -> Ability.range, v -> Ability.range = v));
    }
}
