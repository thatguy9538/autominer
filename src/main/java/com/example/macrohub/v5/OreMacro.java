package com.example.macrohub.v5;

import com.example.macrohub.Setting;

import java.util.List;
import java.util.Map;

/** V5 "Ore Macro": a Tp/Walk route; at each waypoint it mines the chosen block type (V5's "Type Mine"). */
public class OreMacro extends RouteMinerMacro {

    public OreMacro() {
        super("v5ore", "Ore Macro", "V5's ore route macro: record waypoints, choose what to mine (Mithril, Gemstone, Ore, Tunnel "
                + "or hardstone). It Etherwarps (Tp) or walks between waypoints and mines everything of that type at each.");
    }

    @Override
    protected void addSettings(List<Setting> s) {
        s.add(choice("type", "Type Mine type", "", MiningBotMacro.TYPES, "Ore"));
        s.add(choice("tunnel", "Tunnel ore", "For type Tunnel", MiningBotMacro.TUNNEL, "All"));
        s.add(choice("travel", "Travel", "Tp = Etherwarp when possible", List.of("Tp", "Walk"), "Tp"));
        s.add(toggle("titanium", "Prioritise Titanium", "", false));
        addRouteSettings(s);
    }

    @Override
    protected boolean etherwarp() {
        return s("travel").equals("Tp");
    }

    @Override
    protected Map<String, Integer> costs() {
        return MiningBotMacro.costsFor(s("type"), s("tunnel"), b("titanium"), false);
    }
}
