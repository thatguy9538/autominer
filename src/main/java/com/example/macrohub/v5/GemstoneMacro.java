package com.example.macrohub.v5;

import com.example.macrohub.BlockMiner;
import com.example.macrohub.Setting;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** V5 "Gemstone Macro": Etherwarp route around the Crystal Hollows, mining the chosen gemstones at each stop. */
public class GemstoneMacro extends RouteMinerMacro {

    private static final String[][] GEMS = {{"Ruby", "red"}, {"Sapphire", "light_blue"}, {"Amethyst", "purple"}, {"Topaz", "yellow"},
            {"Jade", "lime"}, {"Jasper", "magenta"}, {"Amber", "orange"}};

    public GemstoneMacro() {
        super("v5gemstone", "Gemstone Macro", "V5's gemstone route macro: add Etherwarp waypoints by gemstone veins, pick the gem "
                + "types, and it warps around the loop mining every gem in reach at each stop. Needs an Aspect of the Void.");
    }

    @Override
    protected void addSettings(List<Setting> s) {
        for (String[] g : GEMS) s.add(toggle("gem_" + g[0].toLowerCase(), g[0], "Mine " + g[0], g[0].equals("Ruby")));
        addRouteSettings(s);
    }

    @Override
    protected Map<String, Integer> costs() {
        List<String> colors = new ArrayList<>();
        for (String[] g : GEMS) if (b("gem_" + g[0].toLowerCase())) colors.add(g[1]);
        if (colors.isEmpty()) colors.add("red");
        return BlockMiner.gemstones(colors.toArray(new String[0]));
    }
}
