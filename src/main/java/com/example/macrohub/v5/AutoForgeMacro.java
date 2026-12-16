package com.example.macrohub.v5;

import com.example.ghostbot.v5.V5Camera;
import com.example.ghostbot.Walker;
import com.example.macrohub.Hub;
import com.example.macrohub.MH;
import com.example.macrohub.MacroBase;
import com.example.macrohub.Setting;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * V5's Auto Forge: walks to the Dwarven Forge, starts your chosen item in every free slot, then
 * watches the tab list's Forge widget and claims (and restarts) each slot when it's ready.
 * Ported from V5 (https://github.com/V5-Client/V5, GPL-3.0): {@code modules/other/AutoForge.js}.
 */
public class AutoForgeMacro extends MacroBase {

    private static final int[] FORGE_SLOTS = {10, 11, 12, 13, 14, 15, 16};
    private static final int[][] FORGE_NPCS = {{-23, 150, -50}, {23, 150, -58}, {-23, 150, -80}, {23, 150, -88}, {-4, 148, -109}};
    private static final Map<String, String[]> PROCESSES = new LinkedHashMap<>();

    static {
        PROCESSES.put("Refining", new String[]{"Refined Diamond", "Refined Mithril", "Refined Titanium", "Refined Tungsten", "Refined Umber"});
        PROCESSES.put("Forging", new String[]{"Bejeweled Handle", "Drill Motor", "Fuel Canister", "Gemstone Mixture", "Glacite Amalgamation", "Golden Plate",
                "Mithril Plate", "Tungsten Plate", "Umber Plate", "Perfect Plate"});
        PROCESSES.put("Tools", new String[]{"Mithril Drill SX-R226", "Mithril Drill SX-R326", "Ruby Drill TX-15", "Gemstone Drill LT-522", "Topaz Drill KGR-12",
                "Jasper Drill X", "Topaz Rod", "Titanium Drill DR-X355", "Titanium Drill DR-X455", "Titanium Drill DR-X555", "Titanium Drill DR-X655",
                "Divan's Drill", "Reinforced Chisel", "Glacite-Plated Chisel", "Perfect Chisel"});
        PROCESSES.put("Gear", new String[]{"Mithril Necklace", "Mithril Cloak", "Mithril Belt", "Mithril Gauntlet", "Titanium Necklace", "Titanium Cloak",
                "Titanium Belt", "Titanium Gauntlet", "Titanium Talisman", "Titanium Ring", "Titanium Artifact", "Titanium Relic", "Divan's Powder Coating",
                "Helmet of Divan", "Chestplate of Divan", "Leggings of Divan", "Boots of Divan", "Amber Necklace", "Sapphire Cloak", "Jade Belt",
                "Amethyst Gauntlet", "Gemstone Chamber", "Dwarven Handwarmers", "Dwarven Metal Talisman", "Pendant of Divan", "Relic of Power"});
        PROCESSES.put("Reforge Stones", new String[]{"Diamonite", "Pocket Iceberg", "Petrified Starfall", "Pure Mithril", "Dwarven Geode", "Titanium Tesseract",
                "Gleaming Crystal", "Scorched Topaz", "Amber Material", "Frigid Husk"});
        PROCESSES.put("Drill Parts", new String[]{"Starfall Seasoning", "Goblin Omelette", "Blue Cheese Goblin Omelette", "Pesto Goblin Omelette",
                "Spicy Goblin Omelette", "Sunny Side Goblin Omelette", "Tungsten Regulator", "Mithril-Plated Drill Engine", "Titanium-Plated Drill Engine",
                "Ruby-Polished Drill Engine", "Sapphire-Polished Drill Engine", "Amber-Polished Drill Engine", "Mithril-Infused Fuel Tank",
                "Titanium-Infused Fuel Tank", "Gemstone Fuel Tank", "Perfectly-Cut Fuel Tank"});
        PROCESSES.put("Perfect Gemstones", new String[]{"Perfect Amber Gemstone", "Perfect Amethyst Gemstone", "Perfect Jade Gemstone", "Perfect Jasper Gemstone",
                "Perfect Opal Gemstone", "Perfect Ruby Gemstone", "Perfect Sapphire Gemstone", "Perfect Topaz Gemstone", "Perfect Aquamarine Gemstone",
                "Perfect Citrine Gemstone", "Perfect Onyx Gemstone", "Perfect Peridot Gemstone"});
        PROCESSES.put("Pets", new String[]{"Bejeweled Collar", "[Lvl 1] Mole", "[Lvl 1] Ammonite", "Penguin", "T-Rex", "Spinosaurus", "Goblin", "Ankylosaurus", "Mammoth"});
        PROCESSES.put("Other", new String[]{"Beacon II", "Beacon III", "Beacon IV", "Beacon V", "Travel Scroll to the Dwarven Forge",
                "Travel Scroll to the Dwarven Base Camp", "Secret Railroad Pass", "Mithril Lantern", "Titanium Lantern", "Glacite Lantern", "Will-o'-wisp",
                "Power Crystal", "Tungsten Key", "Umber Key", "Skeleton Key", "Portable Campfire"});
    }

    private static final int GUI_TIMEOUT_TICKS = 120;

    private String act = "wait", openTarget = "free";
    private String item, process;
    private int[] npc;
    private long nextAt = 0, idleUntil = 0;
    private int waitTicks = 0;

    public AutoForgeMacro() {
        super("v5forge", "Auto Forge", "Mining", "V5's Auto Forge: fills the Forge with your item, then claims and restarts each slot when the tab list says it's ready. "
                + "Needs the Forge widget (all 7 slots) in your tab list.");
    }

    @Override
    protected void addSettings(List<Setting> s) {
        s.add(text("item", "Forge item", "The exact item name to forge", "Tungsten Key"));
        s.add(number("minDelay", "Click delay min", "", 50, 2000, 50, " ms", 250));
        s.add(number("maxDelay", "Click delay max", "", 50, 2000, 50, " ms", 500));
        s.add(toggle("waitAll", "Wait for all slots", "Claim only when all 7 are ready", false));
    }

    @Override
    protected boolean pauseInMenus() {
        return false;
    }

    @Override
    protected boolean useFailsafe() {
        return !act.equals("wait");
    }

    private static String norm(String v) {
        return MH.strip(v).replaceAll("[\\u200B-\\u200D\\uFEFF]", "").replaceAll("\\s+", " ").trim().toLowerCase(Locale.ROOT);
    }

    @Override
    protected void onStart(MinecraftClient c) {
        item = null;
        String want = norm(s("item"));
        for (Map.Entry<String, String[]> e : PROCESSES.entrySet()) {
            for (String n : e.getValue()) {
                if (norm(n).equals(want)) {
                    item = n;
                    process = e.getKey();
                }
            }
        }
        if (item == null) {
            Hub.say(c, "Unknown Forge item: " + s("item") + ". Valid items:");
            for (Map.Entry<String, String[]> e : PROCESSES.entrySet()) Hub.say(c, e.getKey() + ": " + String.join(", ", e.getValue()));
            on = false;
            return;
        }
        List<String> lines = tabLines();
        if (lines == null || lines.size() != FORGE_SLOTS.length) {
            Hub.say(c, "The Forge widget must show all 7 slots in the tab list (enable it / move it to the top).");
            on = false;
            return;
        }
        idleUntil = 0;
        startOpening(c.player, "free");
    }

    private List<String> tabLines() {
        List<String> t = MH.tab();
        int header = -1;
        for (int i = 0; i < t.size(); i++) if (t.get(i).trim().matches("(?i)^forges?:?$")) {
            header = i;
            break;
        }
        if (header < 0) return null;
        List<String> slots = new ArrayList<>();
        for (int i = header + 1; i < t.size(); i++) {
            String l = t.get(i).trim();
            if (l.isEmpty()) continue;
            Matcher m = Pattern.compile("^(\\d+)\\)").matcher(l);
            if (!m.find() || Integer.parseInt(m.group(1)) != slots.size() + 1) break;
            slots.add(l);
            if (slots.size() == FORGE_SLOTS.length) break;
        }
        return slots.isEmpty() ? null : slots;
    }

    private int readyCount() {
        List<String> l = tabLines();
        if (l == null) return 0;
        int n = 0;
        for (String x : l) if (x.replaceAll("^\\d+\\)\\s*", "").toLowerCase(Locale.ROOT).contains("ready")) n++;
        return n;
    }

    private int[] closestNpc(ClientPlayerEntity p) {
        int[] best = FORGE_NPCS[0];
        for (int[] n : FORGE_NPCS) if (dist(p, n) < dist(p, best)) best = n;
        return best;
    }

    private static double dist(ClientPlayerEntity p, int[] n) {
        return p.getEntityPos().distanceTo(new Vec3d(n[0] + 0.5, n[1], n[2] + 0.5));
    }

    private void startOpening(ClientPlayerEntity p, String target) {
        openTarget = target;
        npc = closestNpc(p);
        if (dist(p, npc) <= 4) set("rotate", true);
        else {
            walkTo(new BlockPos(npc[0], npc[1], npc[2]), 3.0);
            set("path", true);
        }
    }

    private void set(String a, boolean delayed) {
        act = a;
        waitTicks = 0;
        if (delayed) delay();
    }

    private void delay() {
        int lo = i("minDelay"), hi = Math.max(lo, i("maxDelay"));
        nextAt = nowMs + lo + (long) (Math.random() * (hi - lo));
    }

    private boolean canAct() {
        return nowMs >= nextAt;
    }

    private void timeout(MinecraftClient c) {
        if (++waitTicks > GUI_TIMEOUT_TICKS) finish(c, null);
    }

    private void finish(MinecraftClient c, String msg) {
        if (msg != null) Hub.say(c, msg);
        MH.closeMenu();
        set("wait", false);
        idleUntil = nowMs + 2000;
    }

    private boolean mainForge() {
        return MH.menu() != null && norm(MH.menuTitle()).contains("forge");
    }

    private boolean menuOpen(MinecraftClient c, boolean wait) {
        if (MH.menu() != null) return true;
        if (wait && ++waitTicks <= GUI_TIMEOUT_TICKS) return false;
        quit(c, "the menu was closed - stopping.");
        return false;
    }

    private int findSlot(Predicate<ItemStack> m, int[] slots) {
        int n = slots != null ? slots.length : MH.menuSize();
        for (int k = 0; k < n; k++) {
            int s = slots != null ? slots[k] : k;
            if (m.test(MH.slot(s))) return s;
        }
        return -1;
    }

    private int forgeSlot(String regex) {
        Pattern pt = Pattern.compile(regex, Pattern.CASE_INSENSITIVE);
        return findSlot(st -> MH.lore(st).stream().anyMatch(l -> pt.matcher(l.trim()).find()), FORGE_SLOTS);
    }

    private int named(String search, boolean exact) {
        String t = norm(search);
        return findSlot(st -> exact ? norm(MH.name(st)).equals(t) : norm(MH.name(st)).contains(t), null);
    }

    private void click(int slot, String next) {
        MH.click(slot);
        if (next != null) set(next, true);
        else delay();
    }

    @Override
    protected void onTick(MinecraftClient c, ClientPlayerEntity p, ClientWorld w) {
        status = item == null ? "" : item + " - " + act + " (" + readyCount() + " ready)";
        switch (act) {
            case "wait" -> {
                if (nowMs < idleUntil) return;
                if (mainForge()) {
                    set("free", true);
                    return;
                }
                int ready = readyCount();
                if (ready > 0 && (!b("waitAll") || ready == FORGE_SLOTS.length)) {
                    Hub.say(c, ready + " slot" + (ready == 1 ? "" : "s") + " ready, claiming!");
                    startOpening(p, b("waitAll") ? "claimAll" : "claim");
                }
            }
            case "path" -> {
                if (walking(c)) return;
                if (lastWalk != Walker.Result.ARRIVED && dist(p, closestNpc(p)) > 4) {
                    quit(c, "couldn't walk to a Forge NPC.");
                    return;
                }
                npc = closestNpc(p);
                set("rotate", true);
            }
            case "rotate" -> {
                if (V5Camera.turning() || !canAct()) return;
                float[] a = MH.angles(p.getEyePos(), new Vec3d(npc[0] + 0.5, npc[1] + 1.8, npc[2] + 0.5));
                act = "turning";
                V5Camera.lookAtAngles(p, a[0], a[1], 1f, () -> {
                    if (on && act.equals("turning")) set("open", false);
                });
            }
            case "turning" -> {
            }
            case "open" -> {
                if (!canAct()) return;
                MH.rightClick(c);
                set("gui", false);
            }
            case "gui" -> {
                if (mainForge()) set(openTarget, true);
                else timeout(c);
            }
            case "claim", "claimAll" -> {
                if (!menuOpen(c, false) || !canAct()) return;
                boolean all = act.equals("claimAll");
                int s = all ? named("claim all", false) : forgeSlot("completed|click to claim");
                if (s >= 0) {
                    click(s, all ? "afterClaim" : null);
                    return;
                }
                if (all) timeout(c);
                else set("free", true);
            }
            case "afterClaim" -> {
                if (readyCount() == 0 || ++waitTicks > GUI_TIMEOUT_TICKS * 2) set("free", true);
            }
            case "free" -> {
                if (!menuOpen(c, true) || !canAct()) return;
                if (!mainForge()) {
                    timeout(c);
                    return;
                }
                int s = forgeSlot("click to select");
                if (s < 0) {
                    finish(c, "All slots busy - watching the tab list.");
                    return;
                }
                click(s, "category");
            }
            case "category" -> {
                if (!menuOpen(c, false) || !canAct()) return;
                int s = named(process, true);
                if (s >= 0) click(s, "item");
                else timeout(c);
            }
            case "item" -> {
                if (!menuOpen(c, true) || !canAct()) return;
                if (mainForge()) {
                    timeout(c);
                    return;
                }
                int s = named(item, false);
                if (s >= 0) click(s, "confirm");
                else timeout(c);
            }
            case "confirm" -> {
                if (!menuOpen(c, true) || !canAct()) return;
                int s = named("confirm", true);
                if (s < 0) {
                    timeout(c);
                    return;
                }
                ItemStack st = MH.slot(s);
                String id = Registries.ITEM.getId(st.getItem()).getPath();
                String n = norm(MH.name(st));
                if (id.contains("red_terracotta") || id.contains("red_stained_glass") || n.matches(".*(cancel|not enough|insufficient).*")) {
                    MH.closeMenu();
                    quit(c, "not enough materials!");
                    return;
                }
                click(s, "free");
            }
            default -> set("wait", false);
        }
    }
}
