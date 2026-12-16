package com.example.macrohub.v5;

import com.example.macrohub.MH;
import com.example.macrohub.MacroBase;
import com.example.macrohub.Setting;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.screen.slot.SlotActionType;

import java.util.List;

/** V5 "Chocolate Factory": while the Chocolate Factory menu is open, clicks the cookie and claims stray rabbits. */
public class ChocolateFactoryMacro extends MacroBase {

    private long last = 0;
    private int clicks = 0, strays = 0;

    public ChocolateFactoryMacro() {
        super("v5chocolate", "Chocolate Factory", "Other", "V5's Chocolate Factory helper: open /cf and it clicks the cookie and "
                + "claims stray rabbits (CLICK ME! / Golden Rabbit). Runs alongside other macros.");
    }

    @Override
    protected void addSettings(List<Setting> s) {
        s.add(toggle("click", "Auto click", "Click the chocolate cookie", true));
        s.add(toggle("strays", "Auto claim strays", "", true));
        s.add(number("delay", "Action delay", "", 20, 1000, 10, " ms", 50));
    }

    @Override
    public boolean exclusive() {
        return false;
    }

    @Override
    protected boolean pauseInMenus() {
        return false;
    }

    @Override
    protected void onTick(MinecraftClient c, ClientPlayerEntity p, ClientWorld w) {
        status = clicks + " clicks, " + strays + " strays";
        if (!MH.menuTitle().equals("Chocolate Factory") || nowMs - last < i("delay")) return;
        last = nowMs;
        if (b("strays")) {
            for (int s = 0; s < MH.menuSize(); s++) {
                String n = MH.name(MH.slot(s));
                if (n.contains("CLICK ME!") || n.contains("Golden Rabbit")) {
                    MH.click(s);
                    strays++;
                    return;
                }
            }
        }
        if (b("click")) {
            MH.click(13, 1, SlotActionType.PICKUP);
            clicks++;
        }
    }
}
