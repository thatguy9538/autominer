package com.example.macrohub.macros;

import com.example.macrohub.Hub;
import com.example.macrohub.HubConfig;
import com.example.macrohub.Macro;
import com.example.macrohub.Setting;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.LoreComponent;
import net.minecraft.component.type.NbtComponent;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * V5's Auto Experiments, ported to Java: solves Chronomatron, Ultrasequencer and Superpairs at the
 * Experimentation Table, picks the highest stake you've unlocked, claims, reopens, and buys XP
 * bottles with bits when Superpairs needs more levels.
 *
 * <p>From V5 (https://github.com/V5-Client/V5, GPL-3.0, by the V5 contributors):
 * {@code modules/skills/AutoExperiments.js}. Clicks use the same slots and middle-click as V5.
 * It runs alongside other macros (it only acts while an experiment menu is open).
 */
public class ExperimentsMacro extends Macro {

    private static final int CHRONOMATRON = 29, ULTRASEQUENCER = 33, SUPERPAIRS = 22, RENEW = 31, CONTROL = 49,
            BOTTLE_MENU = 50, GRAND_BOTTLE = 12, TITANIC_BOTTLE = 14;

    private enum State { WAITING, DECIDING, ULTRASEQUENCER, CHRONOMATRON, SUPERPAIRS, EXPERIMENT_OVER, REOPENING, BUYING_XP, SUPERPAIRS_REWARDS }

    // settings
    private int actionDelay = HubConfig.integer("exp.delay", 250);
    private int serums = HubConfig.integer("exp.serums", 0);
    private boolean maxXp = HubConfig.bool("exp.maxXp", false);
    private boolean superpairs = HubConfig.bool("exp.superpairs", true);
    private boolean ignoreEnchXp = HubConfig.bool("exp.ignoreEnchXp", false);

    private boolean enabled = false;
    private State state = State.WAITING;
    private final Map<Integer, Integer> ultraOrder = new HashMap<>();
    private final List<Integer> chronoOrder = new ArrayList<>();
    private boolean ultraCaptured = false, reopenStarted = false, boughtXp = false, maxEnchanting = false, rewardsClaimed = false;
    private int clicks = 0, buyXpTarget = 0;
    private String lastControl = null;
    private long lastClick = 0;
    private final Map<Integer, String> cards = new HashMap<>();
    private Integer pendingSlot = null;
    private String currentKey = null;

    public ExperimentsMacro() {
        super("experiments", "Auto Experiments", "Other", "V5's experiment solver: open the Experimentation Table and it plays "
                + "Chronomatron, Ultrasequencer and Superpairs, claims, and reopens. Runs alongside other macros.");
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
    }

    @Override
    public boolean exclusive() {
        return false;
    }

    @Override
    public boolean running() {
        return enabled;
    }

    @Override
    public void start(MinecraftClient c) {
        enabled = true;
        reset();
        Hub.say(c, "Auto Experiments on: open the Experimentation Table.");
    }

    @Override
    public void stop(MinecraftClient c) {
        enabled = false;
        reset();
    }

    @Override
    public String status() {
        return state == State.WAITING ? "Waiting for the table" : state.name().toLowerCase().replace('_', ' ');
    }

    @Override
    public void save() {
        HubConfig.put("exp.delay", actionDelay);
        HubConfig.put("exp.serums", serums);
        HubConfig.put("exp.maxXp", maxXp);
        HubConfig.put("exp.superpairs", superpairs);
        HubConfig.put("exp.ignoreEnchXp", ignoreEnchXp);
        HubConfig.save();
    }

    @Override
    protected void addSettings(List<Setting> s) {
        s.add(new Setting.Number("Action delay", "Between clicks and reopen steps", 50, 500, 25, " ms", () -> actionDelay, v -> actionDelay = v));
        s.add(new Setting.Number("Metaphysical Serums used", "", 0, 3, 1, "", () -> serums, v -> serums = v));
        s.add(new Setting.Toggle("Get max XP", "Chronomatron to 15 and Ultrasequencer to 20", () -> maxXp, v -> maxXp = v));
        s.add(new Setting.Toggle("Automatic Superpairs", "Play and claim Superpairs too", () -> superpairs, v -> superpairs = v));
        s.add(new Setting.Toggle("Ignore Enchanting XP cards", "Superpairs: don't go for Enchanting Exp pairs", () -> ignoreEnchXp, v -> ignoreEnchXp = v));
    }

    private void reset() {
        ultraOrder.clear();
        chronoOrder.clear();
        ultraCaptured = false;
        clicks = 0;
        lastControl = null;
        lastClick = System.currentTimeMillis();
        buyXpTarget = 0;
        boughtXp = false;
        state = State.WAITING;
        maxEnchanting = false;
        rewardsClaimed = false;
        cards.clear();
        pendingSlot = null;
        currentKey = null;
    }

    // ---- item helpers

    private static String name(ItemStack s) {
        return s == null || s.isEmpty() ? "" : Formatting.strip(s.getName().getString());
    }

    private static List<String> lore(ItemStack s) {
        List<String> out = new ArrayList<>();
        if (s == null || s.isEmpty()) return out;
        LoreComponent l = s.get(DataComponentTypes.LORE);
        if (l != null) for (Text t : l.lines()) out.add(Formatting.strip(t.getString()));
        return out;
    }

    private static String loreJoined(ItemStack s) {
        return String.join(" ", lore(s));
    }

    private ItemStack[] items(ScreenHandler h) {
        int n = h.slots.size();
        ItemStack[] out = new ItemStack[Math.max(n, 54)];
        for (int i = 0; i < n; i++) out[i] = h.getSlot(i).getStack();
        for (int i = n; i < out.length; i++) out[i] = ItemStack.EMPTY;
        return out;
    }

    private boolean canClick() {
        return System.currentTimeMillis() - lastClick >= actionDelay;
    }

    private boolean click(int slot, boolean middle) {
        MinecraftClient c = MinecraftClient.getInstance();
        if (!(c.currentScreen instanceof HandledScreen<?> hs) || c.player == null || c.interactionManager == null) return false;
        ScreenHandler h = hs.getScreenHandler();
        if (slot < 0 || slot >= h.slots.size()) return false;
        c.interactionManager.clickSlot(h.syncId, slot, middle ? 2 : 0, middle ? SlotActionType.CLONE : SlotActionType.PICKUP, c.player);
        lastClick = System.currentTimeMillis();
        return true;
    }

    private static void close() {
        ClientPlayerEntity p = MinecraftClient.getInstance().player;
        if (p != null) p.closeHandledScreen();
    }

    // ---- main loop

    private void tick(MinecraftClient c) {
        if (!enabled || c.player == null) return;
        if (state == State.REOPENING) {
            reopen(c);
            return;
        }
        if (!(c.currentScreen instanceof HandledScreen<?> hs)) {
            if (state != State.WAITING && state != State.REOPENING) state = State.WAITING;
            return;
        }
        String title = Formatting.strip(hs.getTitle().getString());
        detectState(title);
        if (state == State.WAITING) return;
        ItemStack[] it = items(hs.getScreenHandler());
        switch (state) {
            case EXPERIMENT_OVER -> {
                Hub.say(c, "Experiment completed! Claiming...");
                startReopen();
            }
            case DECIDING -> deciding(it, title);
            case ULTRASEQUENCER -> ultrasequencer(it);
            case CHRONOMATRON -> chronomatron(it);
            case BUYING_XP -> buyingXp(it);
            case SUPERPAIRS -> {
                if (superpairs) superpairs(it);
            }
            case SUPERPAIRS_REWARDS -> {
                if (superpairs) superpairsRewards(it);
            }
            default -> {
            }
        }
    }

    private void detectState(String name) {
        State ns = State.WAITING;
        if (name.equals("Experiment Over")) ns = State.EXPERIMENT_OVER;
        else if (name.startsWith("Chronomatron (")) ns = State.CHRONOMATRON;
        else if (name.startsWith("Ultrasequencer (")) ns = State.ULTRASEQUENCER;
        else if (name.startsWith("Superpairs (")) ns = State.SUPERPAIRS;
        else if (name.equals("Superpairs Rewards")) ns = State.SUPERPAIRS_REWARDS;
        else if (name.equals("Bottles of Enchanting")) ns = State.BUYING_XP;
        else if (name.equals("Experimentation Table") || name.endsWith("Stakes")) ns = State.DECIDING;
        if (ns == state) return;
        state = ns;
        lastClick = System.currentTimeMillis();
        switch (ns) {
            case CHRONOMATRON -> {
                chronoOrder.clear();
                clicks = 0;
            }
            case ULTRASEQUENCER -> {
                ultraCaptured = false;
                ultraOrder.clear();
                clicks = 0;
                lastControl = null;
            }
            case SUPERPAIRS -> {
                cards.clear();
                pendingSlot = null;
                currentKey = null;
            }
            case DECIDING -> lastControl = null;
            default -> {
            }
        }
    }

    private void deciding(ItemStack[] it, String title) {
        if (!canClick()) return;
        if (name(it[RENEW]).contains("Renew Experiments")) {
            renew(it);
            return;
        }
        if (buyXpTarget > 0) {
            click(BOTTLE_MENU, true);
            return;
        }
        if (loreJoined(it[SUPERPAIRS]).contains("Experiments on cooldown!")) {
            close();
            reset();
            Hub.say(MinecraftClient.getInstance(), "Experiments complete.");
            return;
        }
        if (title.contains("Chronomatron") && title.contains("Stakes")) {
            highestStake(it, new int[]{24, 23, 22, 21, 20});
            return;
        }
        if (title.contains("Ultrasequencer") && title.contains("Stakes")) {
            highestStake(it, new int[]{23, 22, 21});
            return;
        }
        if (title.contains("Superpairs") && title.contains("Stakes")) {
            if (superpairs) superpairsStake(it);
            return;
        }
        if (!completed(it[21])) {
            click(CHRONOMATRON, true);
            return;
        }
        if (!completed(it[23])) {
            click(ULTRASEQUENCER, true);
            return;
        }
        if (superpairs) click(SUPERPAIRS, true);
    }

    private int maxDepth(int normal, int maxEnch, int maxXpDepth) {
        if (maxXp) return maxXpDepth;
        return (maxEnchanting ? maxEnch : normal) - serums;
    }

    private void ultrasequencer(ItemStack[] it) {
        int depth = maxDepth(7, 9, 20);
        String ctrl = name(it[CONTROL]);
        if (ctrl.isEmpty()) return;
        boolean glow = ctrl.equals("Remember the pattern!"), clock = ctrl.startsWith("Timer:");
        boolean wasClock = lastControl != null && lastControl.startsWith("Timer:");
        if (glow && !ultraCaptured && !it[44].isEmpty()) {
            ultraOrder.clear();
            for (int i = 9; i <= 44; i++) {
                String n = name(it[i]);
                if (!n.isEmpty() && n.matches("^\\d+$")) ultraOrder.put(it[i].getCount() - 1, i);
            }
            ultraCaptured = true;
            clicks = 0;
            if (ultraOrder.size() > depth) close();
        }
        if (clock && ultraCaptured && canClick() && ultraOrder.containsKey(clicks)) {
            if (click(ultraOrder.get(clicks), true)) clicks++;
        }
        if (glow && wasClock) ultraCaptured = false;
        lastControl = ctrl;
    }

    private void chronomatron(ItemStack[] it) {
        int depth = maxDepth(9, 12, 15);
        String ctrl = name(it[CONTROL]);
        if (ctrl.isEmpty()) return;
        boolean glow = ctrl.equals("Remember the pattern!"), clock = ctrl.startsWith("Timer:");
        Integer round = null;
        Matcher m = Pattern.compile("Round:\\s*(\\d+)", Pattern.CASE_INSENSITIVE).matcher(name(it[4]));
        if (m.find()) round = Integer.parseInt(m.group(1));
        int expected = Math.min(depth, round != null ? round : chronoOrder.size() + 1);
        if (round != null && round - 1 == depth) close();
        if (clock && chronoOrder.size() < expected) {
            clicks = 0;
            for (int i = 9; i <= 44; i++) {
                if (!it[i].isEmpty() && it[i].hasGlint()) {
                    chronoOrder.add(i);
                    break;
                }
            }
        } else if (clock && chronoOrder.size() > clicks && canClick()) {
            if (click(chronoOrder.get(clicks), false)) clicks++;
        }
        if (glow && clicks >= chronoOrder.size() && !chronoOrder.isEmpty()) clicks = 0;
        lastControl = ctrl;
    }

    private boolean hidden(ItemStack s) {
        String n = name(s);
        return n.equals("?") || n.equals("Click any button!") || n.equals("Click a second button!") || n.equals("Next button is instantly rewarded!");
    }

    private String cardKey(ItemStack s) {
        NbtComponent cd = s.get(DataComponentTypes.CUSTOM_DATA);
        String custom = cd == null ? "" : cd.copyNbt().toString();
        Matcher m = Pattern.compile("\\bid\\s*[:=]\\s*\"?([^\",}\\s]+)", Pattern.CASE_INSENSITIVE).matcher(custom);
        String id = m.find() ? m.group(1) : name(s);
        return Registries.ITEM.getId(s.getItem()) + "|" + s.getCount() + "|" + id;
    }

    private void superpairs(ItemStack[] it) {
        if (name(it[4]).equals("Remaining Clicks: 0")) {
            close();
            return;
        }
        int proceed = -1;
        for (int i = 9; i <= 44; i++) {
            for (String l : lore(it[i])) if (l.contains("Click any to proceed!")) proceed = i;
        }
        if (proceed != -1) {
            if (System.currentTimeMillis() - lastClick >= Math.max(actionDelay, 1000)) click(proceed, true);
            return;
        }
        if (pendingSlot != null) {
            ItemStack s = it[pendingSlot];
            if (s.isEmpty() || hidden(s)) {
                if (!s.isEmpty() && !name(s).equals("?") && System.currentTimeMillis() - lastClick >= Math.max(actionDelay, 1000)) click(pendingSlot, true);
                return;
            }
            boolean powerup = lore(s).stream().anyMatch(l -> l.toLowerCase().contains("powerup"));
            boolean ignored = powerup || (ignoreEnchXp && name(s).contains("Enchanting Exp"));
            String key = ignored ? null : cardKey(s);
            if (!powerup) currentKey = key;
            cards.put(pendingSlot, key);
            pendingSlot = null;
        }
        if (!canClick()) return;
        for (int i = 9; i <= 44; i++) if (name(it[i]).equals("?")) return;

        List<Integer> hiddenSlots = new ArrayList<>();
        Map<String, Integer> knownByKey = new HashMap<>();
        Integer knownPair = null;
        for (int i = 9; i <= 44; i++) {
            if (!hidden(it[i])) continue;
            hiddenSlots.add(i);
            String key = cards.get(i);
            if (key == null) continue;
            if (knownByKey.containsKey(key) && knownPair == null) knownPair = i;
            else knownByKey.put(key, i);
        }
        boolean second = hiddenSlots.stream().anyMatch(i -> name(it[i]).equals("Click a second button!"));
        Integer next = second ? null : knownPair;
        if (second && currentKey != null && knownByKey.containsKey(currentKey)) next = knownByKey.get(currentKey);
        if (next == null) next = hiddenSlots.stream().filter(i -> !cards.containsKey(i)).findFirst().orElse(null);
        if (next == null && !hiddenSlots.isEmpty()) next = hiddenSlots.get(0);
        if (next != null && click(next, true)) pendingSlot = next;
    }

    private void superpairsRewards(ItemStack[] it) {
        if (rewardsClaimed) {
            rewardsClaimed = false;
            startReopen();
            return;
        }
        if (canClick() && loreJoined(it[13]).contains("Click to claim rewards")) {
            Hub.say(MinecraftClient.getInstance(), "Superpairs: claiming rewards...");
            click(13, false);
            rewardsClaimed = true;
        }
    }

    private void buyingXp(ItemStack[] it) {
        if (buyXpTarget == 0) return;
        int level = 0;
        for (String l : lore(it[GRAND_BOTTLE])) {
            Matcher m = Pattern.compile("Your\\s+Exp\\s+Level:\\s*(\\d+)", Pattern.CASE_INSENSITIVE).matcher(l);
            if (m.find()) level = Integer.parseInt(m.group(1));
        }
        if (level >= buyXpTarget) {
            buyXpTarget = 0;
            if (boughtXp) {
                boughtXp = false;
                startReopen();
                return;
            }
            close();
            Hub.say(MinecraftClient.getInstance(), "Not enough bits!");
            return;
        }
        int slot = buyXpTarget <= 100 ? GRAND_BOTTLE : TITANIC_BOTTLE;
        if (!it[slot].isEmpty() && canClick() && click(slot, true)) {
            boughtXp = true;
            lastClick = System.currentTimeMillis() + 1000;
        }
    }

    private void startReopen() {
        reopenStarted = false;
        lastClick = System.currentTimeMillis();
        state = State.REOPENING;
    }

    private void reopen(MinecraftClient c) {
        if (!canClick()) return;
        if (!reopenStarted) {
            close();
            reopenStarted = true;
            lastClick = System.currentTimeMillis();
            return;
        }
        if (c.crosshairTarget instanceof BlockHitResult bh && c.interactionManager != null && c.player != null) {
            Hub.say(c, "Reopening the Experimentation Table...");
            c.interactionManager.interactBlock(c.player, Hand.MAIN_HAND, bh);
        } else {
            Hub.say(c, "Look at the Experimentation Table to reopen it.");
        }
        ultraOrder.clear();
        chronoOrder.clear();
        ultraCaptured = false;
        clicks = 0;
        lastControl = null;
        cards.clear();
        pendingSlot = null;
        currentKey = null;
        lastClick = System.currentTimeMillis();
        state = State.WAITING;
    }

    private void highestStake(ItemStack[] it, int[] slots) {
        for (int s : slots) {
            if (!it[s].isEmpty() && !locked(it[s])) {
                if (s == 24) maxEnchanting = true;
                click(s, true);
                return;
            }
        }
    }

    private void superpairsStake(ItemStack[] it) {
        for (int s : new int[]{32, 31, 30, 23, 22, 21}) {
            if (it[s].isEmpty() || locked(it[s])) continue;
            List<String> l = lore(it[s]);
            String last = l.isEmpty() ? "" : l.get(l.size() - 1);
            if (last.contains("Click to play!")) {
                click(s, true);
                return;
            }
            if (last.contains("Not enough experience!")) {
                for (String line : l) {
                    Matcher m = Pattern.compile("Starting\\s+cost:\\s*(\\d+)\\s*XP\\s*Levels?", Pattern.CASE_INSENSITIVE).matcher(line);
                    if (m.find()) {
                        buyXpTarget = Integer.parseInt(m.group(1));
                        Hub.say(MinecraftClient.getInstance(), "Need more XP for Superpairs. Reopening to buy bottles...");
                        startReopen();
                        return;
                    }
                }
            }
        }
    }

    private void renew(ItemStack[] it) {
        for (String line : lore(it[RENEW])) {
            String low = line.toLowerCase();
            if (low.contains("click to purchase")) {
                click(RENEW, true);
                return;
            }
            if (low.contains("cannot afford this!")) {
                for (String l2 : lore(it[RENEW])) {
                    Matcher m = Pattern.compile("(\\d+)\\s*XP\\s*Levels?", Pattern.CASE_INSENSITIVE).matcher(l2);
                    if (m.find()) buyXpTarget = Integer.parseInt(m.group(1));
                }
                click(BOTTLE_MENU, true);
                return;
            }
        }
    }

    private static boolean locked(ItemStack s) {
        if (s.isEmpty()) return true;
        return loreJoined(s).contains("Enchanting level too low!");
    }

    private static boolean completed(ItemStack s) {
        if (s.isEmpty()) return true;
        String l = loreJoined(s);
        return l.contains("Experiment completed") || l.contains("Add-on locked!");
    }
}
