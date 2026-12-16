package com.example.macrohub.macros;

import com.example.macrohub.Hub;
import com.example.macrohub.Macro;
import com.example.macrohub.Setting;
import com.example.slayerbot.Ability;
import com.example.slayerbot.Quest;
import com.example.slayerbot.SlayerBotClient;
import net.minecraft.client.MinecraftClient;

import java.util.Arrays;
import java.util.List;

/** Slayer Bot. */
public class SlayerMacro extends Macro {
    public SlayerMacro() {
        super("slayer", "Slayer Bot", "Combat", "Runs slayer quests: kills the slayer's mobs until the boss spawns, kills your boss, "
                + "starts the next quest. Fighting from V5's CombatBot.");
    }

    @Override
    public boolean running() {
        return SlayerBotClient.running;
    }

    @Override
    public void start(MinecraftClient c) {
        SlayerBotClient.start(c);
    }

    @Override
    public void stop(MinecraftClient c) {
        SlayerBotClient.stop(c, "Stopped.");
    }

    @Override
    public String status() {
        return SlayerBotClient.status;
    }

    @Override
    public void save() {
        SlayerBotClient.save();
    }

    @Override
    protected void addSettings(List<Setting> s) {
        s.add(new Setting.Choice("Slayer", "", Arrays.stream(Quest.Type.values()).map(Enum::name).toList(),
                () -> SlayerBotClient.type.name(), v -> SlayerBotClient.type = Quest.Type.valueOf(v)));
        s.add(new Setting.Number("Tier", "", 1, 5, 1, "", () -> SlayerBotClient.tier, v -> SlayerBotClient.tier = v));
        s.add(new Setting.Toggle("Start next quest", "Start a new quest after each boss", () -> SlayerBotClient.autoRestart, v -> SlayerBotClient.autoRestart = v));
        s.add(new Setting.Number("Clicks per second", "", 5, 15, 1, " CPS", () -> SlayerBotClient.cps, v -> SlayerBotClient.cps = v));
        s.add(new Setting.Number("Camera speed", "", 100, 800, 25, "°/s", () -> SlayerBotClient.turnSpeed, v -> SlayerBotClient.turnSpeed = v));
        s.add(new Setting.Number("Leash", "Blocks from the start spot", 10, 80, 5, " blocks", () -> SlayerBotClient.leash, v -> SlayerBotClient.leash = v));
        s.add(new Setting.Number("Path-find beyond", "", 5, 30, 1, " blocks", () -> SlayerBotClient.pathThreshold, v -> SlayerBotClient.pathThreshold = v));
        s.add(new Setting.Toggle("Right-click attack", "", () -> SlayerBotClient.rightClick, v -> SlayerBotClient.rightClick = v));
        s.add(new Setting.Info(() -> "Ability item: " + (Ability.item.isEmpty() ? "none" : Ability.item)));
        s.add(new Setting.Action("Use held item as ability item", "Hold the item, then click", () -> {
            MinecraftClient c = MinecraftClient.getInstance();
            String n = c.player == null ? null : Ability.setFromHand(c.player);
            Hub.say(c, n == null ? "Hold the item first." : "Ability item: " + n);
            SlayerBotClient.save();
        }));
        s.add(new Setting.Action("Clear ability item", "", () -> {
            Ability.item = "";
            SlayerBotClient.save();
        }));
        s.add(new Setting.Choice("Use ability", "", Arrays.stream(Ability.When.values()).map(Enum::name).toList(),
                () -> Ability.when.name(), v -> Ability.when = Ability.When.valueOf(v)));
        s.add(new Setting.Number("Ability cooldown", "", 500, 30000, 500, " ms", () -> Ability.cooldownMs, v -> Ability.cooldownMs = v));
        s.add(new Setting.Number("Low HP at", "", 10, 90, 5, "%", () -> Ability.hpPercent, v -> Ability.hpPercent = v));
        s.add(new Setting.Number("Group size", "", 2, 10, 1, " mobs", () -> Ability.group, v -> Ability.group = v));
        s.add(new Setting.Toggle("Slayer Bot HUD", "", () -> SlayerBotClient.hud, v -> SlayerBotClient.hud = v));
    }
}
