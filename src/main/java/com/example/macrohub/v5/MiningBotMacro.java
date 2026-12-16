package com.example.macrohub.v5;

import com.example.macrohub.BlockMiner;
import com.example.macrohub.MacroBase;
import com.example.macrohub.Setting;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;

import java.util.List;
import java.util.Map;

/** V5 "Mining Bot" (modules/mining/MiningBot.js): mines the chosen block type around you. */
public class MiningBotMacro extends MacroBase {

    static final List<String> TYPES = List.of("Mithril", "Gemstone", "Ore", "Tunnel", "Hardstone");
    static final List<String> TUNNEL = List.of("All", "Glacite", "Umber", "Tungsten", "Aquamarine", "Peridot", "Onyx", "Citrine");
    final BlockMiner miner = new BlockMiner();

    public MiningBotMacro() {
        super("v5miningbot", "Mining Bot", "Mining", "V5's block miner: mines Mithril, Gemstones, Ores, Glacite Tunnel ores or hardstone "
                + "around you - cheapest block in sight first, walks to ore a bit out of reach, uses your pickaxe ability.");
    }

    @Override
    protected void addSettings(List<Setting> s) {
        s.add(choice("type", "Block type", "What to mine", TYPES, "Mithril"));
        s.add(choice("tunnel", "Tunnel ore", "For type Tunnel", TUNNEL, "All"));
        s.add(toggle("titanium", "Prioritise Titanium", "Titanium in reach is mined first", false));
        s.add(toggle("gray", "Prioritise gray Mithril", "", false));
        s.add(toggle("move", "Movement", "Walk toward ore that's just out of reach", true));
        s.add(number("reach", "Block reach (movement)", "How far it looks for ore to walk to", 3, 10, 1, " blocks", 8));
        s.add(toggle("sneak", "Sneak while mining", "", true));
        s.add(toggle("ability", "Use pickaxe ability", "Right-click when it's available", true));
        s.add(number("turn", "Turn speed", "", 5, 40, 1, "", 16));
    }

    static Map<String, Integer> costsFor(String type, String tunnel, boolean ti, boolean gray) {
        return switch (type) {
            case "Gemstone" -> BlockMiner.gemstones();
            case "Ore" -> BlockMiner.ores();
            case "Tunnel" -> BlockMiner.tunnels(tunnel);
            case "Hardstone" -> BlockMiner.hardstone();
            default -> BlockMiner.mithril(ti, gray);
        };
    }

    void configure(BlockMiner m) {
        m.costs = costsFor(s("type"), s("tunnel"), b("titanium"), b("gray"));
        m.movement = b("move");
        m.approachReach = i("reach");
        m.sneakWhileMining = b("sneak");
        m.useAbility = b("ability");
        m.turnSpeed = i("turn") / 10f;
    }

    @Override
    protected void onStart(MinecraftClient c) {
        configure(miner);
        miner.reset(c);
        miner.mined = 0;
    }

    @Override
    protected void onStop(MinecraftClient c) {
        miner.reset(c);
    }

    @Override
    protected void onChat(MinecraftClient c, String msg) {
        if (msg.contains("is now available!")) miner.abilityAvailable();
    }

    @Override
    protected void onTick(MinecraftClient c, ClientPlayerEntity p, ClientWorld w) {
        miner.tick(c, p, w);
        status = miner.status;
    }
}
