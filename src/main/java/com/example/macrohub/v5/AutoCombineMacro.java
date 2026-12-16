package com.example.macrohub.v5;

import com.example.macrohub.MH;
import com.example.macrohub.MacroBase;
import com.example.macrohub.Setting;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.item.ItemStack;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * V5's Auto Combine: opens /anvil and combines every pair of matching enchanted books in your
 * inventory, lowest level first. Ported from V5 (https://github.com/V5-Client/V5, GPL-3.0):
 * {@code modules/other/AutoCombine.js}.
 */
public class AutoCombineMacro extends MacroBase {

    private static final List<String> BASE = List.of("I", "II", "III", "IV");
    private static final List<String> EXT = List.of("I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX", "X");

    private String st = "open";
    private int first = -1, second = -1, flags = 0, combined = 0;

    public AutoCombineMacro() {
        super("v5combine", "Auto Combine", "Other", "V5's Auto Combine: combines matching enchanted books in your inventory with /anvil.");
    }

    @Override
    protected void addSettings(List<Setting> s) {
        s.add(toggle("ten", "Support level 10 books", "Combine up to level 10 (leave off for normal books)", false));
    }

    @Override
    protected boolean pauseInMenus() {
        return false;
    }

    @Override
    protected boolean useFailsafe() {
        return false;
    }

    @Override
    protected boolean usesKeys() {
        return false;
    }

    @Override
    protected void onStart(MinecraftClient c) {
        reset(false);
        combined = 0;
    }

    private void reset(boolean close) {
        first = second = -1;
        set("open");
        if (close) MH.closeMenu();
    }

    private void set(String s) {
        st = s;
        flags = 0;
    }

    private void timeout(MinecraftClient c) {
        if (++flags > 4) {
            com.example.macrohub.Hub.say(c, "Auto Combine looks stuck - resetting.");
            reset(true);
        }
    }

    private boolean anvil() {
        return MH.menuTitle().equals("Anvil");
    }

    @Override
    protected void onTick(MinecraftClient c, ClientPlayerEntity p, ClientWorld w) {
        status = "Combined " + combined + " - " + st;
        if (ticks % 5 != 1) return;
        switch (st) {
            case "open" -> {
                if (!anvil()) MH.command("anvil");
                set("search");
            }
            case "search" -> {
                if (MH.menu() == null) {
                    timeout(c);
                    return;
                }
                if (!anvil()) {
                    set("open");
                    return;
                }
                int[] pair = findPair();
                if (pair == null) {
                    MH.closeMenu();
                    quit(c, "no more books to combine (" + combined + " combined).");
                    return;
                }
                first = pair[0];
                second = pair[1];
                set("first");
            }
            case "first", "second" -> {
                if (!anvil() || !MH.loreText(MH.slot(22)).contains("left and right")) {
                    timeout(c);
                    return;
                }
                MH.shiftClick(st.equals("first") ? first : second);
                set(st.equals("first") ? "second" : "combine");
            }
            case "combine" -> {
                if (!anvil() || !MH.loreText(MH.slot(22)).contains("Cost")) {
                    timeout(c);
                    return;
                }
                MH.click(22);
                set("extract");
            }
            case "extract" -> {
                if (!anvil() || MH.slot(13).isEmpty() || !MH.loreText(MH.slot(22)).contains("Claim the result")) {
                    timeout(c);
                    return;
                }
                MH.shiftClick(13);
                combined++;
                reset(false);
            }
            default -> set("open");
        }
    }

    private int[] findPair() {
        List<String> levels = b("ten") ? EXT : BASE;
        Pattern re = Pattern.compile("^(.*)\\s(" + String.join("|", levels) + ")$");
        Map<String, List<Integer>> groups = new LinkedHashMap<>();
        Map<String, Integer> lvl = new LinkedHashMap<>();
        int size = MH.menu().getScreenHandler().slots.size();
        for (int s = 30; s < size; s++) {
            ItemStack it = MH.slot(s);
            if (!MH.name(it).contains("Enchanted Book")) continue;
            for (String line : MH.lore(it)) {
                Matcher m = re.matcher(line.trim());
                if (!m.find() || m.group(1).trim().isEmpty()) continue;
                String key = m.group(1).trim() + "|" + (levels.indexOf(m.group(2)) + 1);
                groups.computeIfAbsent(key, k -> new ArrayList<>()).add(s);
                lvl.put(key, levels.indexOf(m.group(2)) + 1);
                break;
            }
        }
        int maxPair = b("ten") ? 9 : 4;
        return groups.entrySet().stream()
                .filter(e -> lvl.get(e.getKey()) <= maxPair && e.getValue().size() >= 2)
                .sorted(Comparator.<Map.Entry<String, List<Integer>>>comparingInt(e -> lvl.get(e.getKey())).thenComparing(Map.Entry::getKey))
                .map(e -> new int[]{e.getValue().get(0), e.getValue().get(1)})
                .findFirst().orElse(null);
    }
}
