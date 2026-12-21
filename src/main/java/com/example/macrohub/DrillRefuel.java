package com.example.macrohub;

import com.example.ghostbot.Keys;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.screen.slot.SlotActionType;

/**
 * V5's drill refueler (utils/MiningUtils.js RefuelService, GPL-3.0): when the drill runs dry
 * ("is empty! Refuel it" / "too little fuel to keep mining") while a mining macro is running, it
 * calls Jotraeline Greatforge on your Abiphone, puts the drill and fuel (Volta, Oil Barrel, Biofuel,
 * Sunflower Oil, Goblin Egg) in the Drill Anvil, refuels, takes the drill back and lets the macro
 * carry on. An Abiphone in the main inventory is swapped into the hotbar for the call and back after.
 */
public final class DrillRefuel {

    private DrillRefuel() {
    }

    private static final String[] FUELS = {"Volta", "Oil Barrel", "Biofuel", "Sunflower Oil", "Goblin Egg"};

    private enum St { IDLE, SWAP_IN, OPEN, CONTACT, ANVIL, PUT_DRILL, PUT_FUEL, CONFIRM, TAKE, CLOSE, SWAP_BACK }

    private static St st = St.IDLE;
    private static long next = 0, deadline = 0;
    private static int invSlot = -1, hotbarSlot = -1, prevSelected = -1;
    private static boolean ok = false;
    /** Set by miners every tick they run, so a dry drill only triggers a refuel while mining. */
    static long minerActiveAt = 0;

    public static boolean busy() {
        return st != St.IDLE;
    }

    public static void init() {
        ClientReceiveMessageEvents.GAME.register((msg, overlay) -> {
            String s = MH.strip(msg.getString());
            if (!Hub.autoRefuel || busy()) return;
            if (!s.contains("is empty! Refuel it") && !s.contains("too little fuel to keep mining")) return;
            if (System.currentTimeMillis() - minerActiveAt > 3000) return;
            MinecraftClient.getInstance().send(DrillRefuel::start);
        });
        ClientTickEvents.END_CLIENT_TICK.register(DrillRefuel::tick);
    }

    public static void start() {
        MinecraftClient c = MinecraftClient.getInstance();
        ClientPlayerEntity p = c.player;
        if (p == null || busy()) return;
        Hub.say(c, "Drill empty! Refueling with your Abiphone...");
        Keys.releaseAll(c);
        c.options.attackKey.setPressed(false);
        c.options.sneakKey.setPressed(false);
        prevSelected = p.getInventory().getSelectedSlot();
        invSlot = hotbarSlot = -1;
        int hb = MH.hotbar(p, "Abiphone");
        if (hb >= 0) {
            p.getInventory().setSelectedSlot(hb);
            go(St.OPEN, 250, 0);
            return;
        }
        for (int i = 9; i < 36; i++) {
            if (MH.name(p.getInventory().getStack(i)).contains("Abiphone")) invSlot = i;
        }
        if (invSlot < 0) {
            fail("no Abiphone in your inventory.");
            return;
        }
        int drill = MH.hotbar(p, "Drill");
        for (int i = 0; i < 9 && hotbarSlot < 0; i++) if (i != drill && p.getInventory().getStack(i).isEmpty()) hotbarSlot = i;
        for (int i = 0; i < 9 && hotbarSlot < 0; i++) {
            String n = MH.name(p.getInventory().getStack(i));
            boolean fuel = false;
            for (String f : FUELS) fuel |= n.contains(f);
            if (i != drill && !fuel) hotbarSlot = i;
        }
        if (hotbarSlot < 0) {
            fail("no free hotbar slot for the Abiphone.");
            return;
        }
        go(St.SWAP_IN, 150, 0);
    }

    private static void go(St s, long wait, long timeout) {
        st = s;
        next = System.currentTimeMillis() + wait;
        deadline = timeout > 0 ? next + timeout : 0;
    }

    /** Swaps a main-inventory slot with a hotbar slot without opening the inventory. */
    private static void swap(ClientPlayerEntity p, int inv, int hotbar) {
        MinecraftClient c = MinecraftClient.getInstance();
        c.interactionManager.clickSlot(p.playerScreenHandler.syncId, inv, hotbar, SlotActionType.SWAP, p);
    }

    private static int playerSlot(String... names) {
        if (MH.menu() == null) return -1;
        int total = MH.menu().getScreenHandler().slots.size();
        for (int i = MH.menuSize(); i < total; i++) {
            String n = MH.name(MH.slot(i));
            for (String x : names) if (n.contains(x)) return i;
        }
        return -1;
    }

    private static void tick(MinecraftClient c) {
        if (st == St.IDLE) return;
        ClientPlayerEntity p = c.player;
        if (p == null) {
            st = St.IDLE;
            return;
        }
        long now = System.currentTimeMillis();
        if (deadline > 0 && now > deadline) {
            fail(st == St.CONTACT ? "the Abiphone menu never opened." : st == St.ANVIL ? "the Drill Anvil never opened (is Jotraeline Greatforge in your contacts?)." : "it took too long.");
            return;
        }
        if (now < next) return;
        switch (st) {
            case SWAP_IN -> {
                swap(p, invSlot, hotbarSlot);
                p.getInventory().setSelectedSlot(hotbarSlot);
                go(St.OPEN, 400, 0);
            }
            case OPEN -> {
                if (!MH.holding(p, "Abiphone")) {
                    fail("couldn't hold the Abiphone.");
                    return;
                }
                MH.useItem(c);
                go(St.CONTACT, 300, 3000);
            }
            case CONTACT -> {
                if (!MH.menuTitle().contains("Abiphone")) return;
                int s = MH.findSlot("Jotraeline Greatforge", false);
                if (s < 0) {
                    fail("Jotraeline Greatforge isn't in your Abiphone contacts.");
                    return;
                }
                MH.click(s);
                go(St.ANVIL, 300, 10000);
            }
            case ANVIL -> {
                if (MH.menuTitle().equals("Drill Anvil")) go(St.PUT_DRILL, 800, 0);
            }
            case PUT_DRILL -> {
                int s = playerSlot("Drill");
                if (s < 0) {
                    fail("no drill found.");
                    return;
                }
                MH.shiftClick(s);
                go(St.PUT_FUEL, 500, 0);
            }
            case PUT_FUEL -> {
                int s = playerSlot(FUELS);
                if (s < 0) {
                    MH.shiftClick(13);   // drill back out
                    fail("no fuel in your inventory (Volta, Oil Barrel, Biofuel, Sunflower Oil or Goblin Egg).");
                    return;
                }
                MH.shiftClick(s);
                go(St.CONFIRM, 500, 0);
            }
            case CONFIRM -> {
                MH.click(22);
                go(St.TAKE, 500, 0);
            }
            case TAKE -> {
                MH.shiftClick(13);
                ok = true;
                go(St.CLOSE, 500, 0);
            }
            case CLOSE -> {
                MH.closeMenu();
                if (invSlot >= 0) go(St.SWAP_BACK, 400, 0);
                else done(c);
            }
            case SWAP_BACK -> {
                swap(p, invSlot, hotbarSlot);
                done(c);
            }
            default -> st = St.IDLE;
        }
    }

    private static void done(MinecraftClient c) {
        st = St.IDLE;
        if (c.player != null && prevSelected >= 0) c.player.getInventory().setSelectedSlot(prevSelected);
        int drill = c.player == null ? -1 : MH.hotbar(c.player, "Drill");
        if (drill >= 0) c.player.getInventory().setSelectedSlot(drill);
        Hub.say(c, ok ? "Refueled! Back to mining." : "Refueling didn't finish.");
        ok = false;
    }

    private static void fail(String why) {
        MinecraftClient c = MinecraftClient.getInstance();
        Hub.say(c, "Refueling failed: " + why);
        Advisor.event("refuelfail");
        MH.closeMenu();
        if (invSlot >= 0 && c.player != null) {
            st = St.SWAP_BACK;
            next = System.currentTimeMillis() + 400;
            deadline = 0;
            ok = false;
            return;
        }
        st = St.IDLE;
        ok = false;
        // stop the mining macros, like V5
        for (Macro m : Hub.MACROS) if (m.running() && m.exclusive()) m.stop(c);
    }
}
