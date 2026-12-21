package com.example.macrohub;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.text.ClickEvent;
import net.minecraft.text.HoverEvent;
import net.minecraft.text.MutableText;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Macro Advisor: watches how the macros you run actually do (blocks mined, lag-backs, blocks given up
 * on, time spent with nothing to mine, precision particles used, failsafe stops, mobs given up on,
 * failed trips, failed refuels) and suggests setting changes. A suggestion can be applied from chat
 * ([Apply]) or the Advisor's panel in the hub; with Auto-apply on, it changes them itself.
 */
public final class Advisor extends Macro {

    public static final Advisor INSTANCE = new Advisor();

    /** One suggestion. apply == null means it's advice only (nothing to change automatically). */
    public static final class Tip {
        public final int id;
        public final String key, macro, text;
        public final Runnable apply;

        Tip(int id, String key, String macro, String text, Runnable apply) {
            this.id = id;
            this.key = key;
            this.macro = macro;
            this.text = text;
            this.apply = apply;
        }
    }

    private static final Map<String, Map<String, Integer>> STATS = new HashMap<>();
    private static final List<Tip> TIPS = new ArrayList<>();
    private static final Set<String> DISMISSED = new HashSet<>();
    private static final Set<String> APPLIED = new HashSet<>();
    private static int nextId = 1;
    private static long nextCheck = 0;
    private static String lastMacro = null;

    public static boolean enabled = true, autoApply = false, chat = true;

    private Advisor() {
        super("advisor", "Macro Advisor", "Other",
                "Watches the macros you use and suggests better settings (one-click apply, or auto-apply)");
    }

    // ---------------------------------------------------------------- telemetry

    /** The top-level macro that is running right now (the one events are counted for). */
    private static Macro current() {
        for (Macro m : Hub.MACROS) if (m.running() && m.exclusive() && m.managedBy == null) return m;
        return null;
    }

    public static void event(String kind) {
        if (!enabled) return;
        Macro m = current();
        if (m == null) return;
        STATS.computeIfAbsent(m.id, k -> new HashMap<>()).merge(kind, 1, Integer::sum);
    }

    /** A macro was stopped by the failsafe. */
    public static void failsafe(Macro m, String why) {
        if (!enabled || m == null) return;
        String kind = why.contains("camera") ? "fs_camera" : why.contains("teleported") ? "fs_teleport" : "fs_other";
        STATS.computeIfAbsent(m.id, k -> new HashMap<>()).merge(kind, 1, Integer::sum);
        MinecraftClient.getInstance().send(() -> evaluate(m));
    }

    private static int n(Map<String, Integer> s, String k) {
        return s.getOrDefault(k, 0);
    }

    // ---------------------------------------------------------------- settings by display name

    private static Setting find(Macro m, String... names) {
        for (Setting s : m.settings()) for (String n : names) if (s.name.equalsIgnoreCase(n)) return s;
        return null;
    }

    private static Setting.Number num(Macro m, String... names) {
        return find(m, names) instanceof Setting.Number x ? x : null;
    }

    private static Setting.Toggle tog(Macro m, String... names) {
        return find(m, names) instanceof Setting.Toggle x ? x : null;
    }

    private static Runnable setNum(Macro m, Setting.Number s, int v) {
        return () -> {
            s.set.accept(Math.max(s.min, Math.min(s.max, v)));
            m.save();
        };
    }

    private static Runnable setTog(Macro m, Setting.Toggle s, boolean v) {
        return () -> {
            s.set.accept(v);
            m.save();
        };
    }

    // ---------------------------------------------------------------- rules

    private static void evaluate(Macro m) {
        Map<String, Integer> s = STATS.get(m.id);
        if (s == null) return;
        int mined = n(s, "mined"), lag = n(s, "lagback"), skip = n(s, "skip"), ticks = n(s, "tick"), idle = n(s, "idle");
        int mineT = n(s, "mineTick"), precT = n(s, "precisionTick");

        // 1. lag-backs: blocks the server put back after we thought they broke
        Setting.Number lw = num(m, "Lag-back wait");
        if (lw != null && mined + lag >= 20) {
            double rate = lag / (double) (mined + lag);
            int v = lw.get.getAsInt();
            if (rate > 0.12 && v < lw.max) {
                int to = Math.min(lw.max, v + 200);
                tip(m, "lagUp" + to, String.format(Locale.ROOT, "%d%% of blocks lagged back after breaking. Raise Lag-back wait %d -> %d ms?",
                        Math.round(rate * 100), v, to), setNum(m, lw, to));
            } else if (lag == 0 && mined >= 60 && v > 200) {
                int to = Math.max(100, v - 150);
                tip(m, "lagDown" + to, "No lag-backs in " + mined + " blocks. Lower Lag-back wait " + v + " -> " + to + " ms to mine faster?",
                        setNum(m, lw, to));
            }
        }

        // 2. blocks given up on (took too long to break): usually the aim is too slow
        Setting.Number turn = num(m, "Turn speed");
        if (turn != null && mined + skip >= 15 && skip / (double) (mined + skip) > 0.2 && turn.get.getAsInt() < 32) {
            int v = turn.get.getAsInt(), to = Math.min(turn.max, v + 4);
            tip(m, "turnUp" + to, "Gave up on " + skip + " of " + (mined + skip) + " blocks (aim too slow?). Raise Turn speed " + v + " -> " + to + "?",
                    setNum(m, turn, to));
        }

        // 3. precision mining
        Setting.Toggle prec = tog(m, "Precision Mining");
        if (prec != null && mined >= 20) {
            if (!prec.get.getAsBoolean()) {
                tip(m, "precOn", "Precision Mining is off. Turn it on for up to +30% mining speed (needs the HOTM perk)?", setTog(m, prec, true));
            } else if (mineT >= 400 && precT == 0) {
                tip(m, "precOff", "No Precision Mining particles seen in " + mined + " blocks. Unlock the perk in HOTM, or turn the setting off?",
                        setTog(m, prec, false));
            }
        }

        // 4. standing around with nothing to mine
        if (ticks >= 600 && idle / (double) ticks > 0.4) {
            Setting.Toggle move = tog(m, "Movement", "Move in the vein");
            Setting.Number patch = num(m, "Patch size");
            Setting.Toggle roam = tog(m, "Roam (no spots)");
            Setting.Number idleS = num(m, "Move on after");
            String pct = Math.round(100.0 * idle / ticks) + "%";
            if (move != null && !move.get.getAsBoolean()) {
                tip(m, "moveOn", "Nothing to mine " + pct + " of the time. Turn on " + move.name + " so it walks to more blocks?", setTog(m, move, true));
            } else if (patch != null && patch.get.getAsInt() > 1) {
                int v = patch.get.getAsInt();
                tip(m, "patch" + (v - 1), "Nothing to mine " + pct + " of the time. Lower Patch size " + v + " -> " + (v - 1) + " so it walks to smaller patches?",
                        setNum(m, patch, v - 1));
            } else if (roam != null && !roam.get.getAsBoolean()) {
                tip(m, "roamOn", "Nothing to mine " + pct + " of the time. Turn on Roam so it looks further away?", setTog(m, roam, true));
            } else if (idleS != null && idleS.get.getAsInt() > 2) {
                int v = idleS.get.getAsInt();
                tip(m, "idle" + (v - 1), "Nothing to mine " + pct + " of the time. Move on to the next spot sooner (" + v + " -> " + (v - 1) + " s)?",
                        setNum(m, idleS, v - 1));
            } else {
                tip(m, "idleInfo", "Nothing to mine " + pct + " of the time. Add more spots (or a longer route) for this macro.", null);
            }
        }

        // 5. failsafe stops from the camera check (usually the macro's own fast turns)
        if (n(s, "fs_camera") >= 2) {
            if (Hub.cameraSpeed > 50) {
                int to = Math.max(30, Hub.cameraSpeed - 25);
                tip(m, "cam" + to, "Stopped " + n(s, "fs_camera") + "x by the camera failsafe. Lower Camera speed " + Hub.cameraSpeed + "% -> " + to + "%?", () -> {
                    Hub.cameraSpeed = to;
                    HubConfig.save();
                });
            } else if (Hub.cameraFailsafe) {
                tip(m, "camOff", "Still stopped by the camera failsafe at a low camera speed. Turn the camera failsafe off?", () -> {
                    Hub.cameraFailsafe = false;
                    HubConfig.save();
                });
            }
        }
        if (n(s, "fs_teleport") >= 2) {
            tip(m, "tpInfo", "Stopped " + n(s, "fs_teleport") + "x for being teleported. If that was a lag-back or your own warp, it's safe to restart.", null);
        }

        // 6. travel / etherwarp failures
        Setting.Toggle ether = tog(m, "Etherwarp between spots");
        if (n(s, "travelfail") >= 3) {
            if (ether != null && ether.get.getAsBoolean()) {
                tip(m, "etherOff", "Couldn't reach the next spot " + n(s, "travelfail") + "x. Turn off Etherwarp between spots and walk instead?", setTog(m, ether, false));
            } else {
                tip(m, "travelInfo", "Couldn't reach a spot " + n(s, "travelfail") + "x. Re-record that spot somewhere with a clear path.", null);
            }
        }

        // 7. mobs it gave up on, refuel problems
        if (n(s, "giveup") >= 4) {
            tip(m, "mobInfo", "Gave up on " + n(s, "giveup") + " mobs it couldn't reach. Stand closer to where they spawn, or clear the path.", null);
        }
        if (n(s, "refuelfail") >= 1) {
            tip(m, "fuelInfo", "Auto refuel failed. Keep an Abiphone (with Jotraeline Greatforge) and drill fuel in your inventory.", null);
        }
    }

    private static void tip(Macro m, String rule, String text, Runnable apply) {
        String key = m.id + ":" + rule;
        if (DISMISSED.contains(key) || APPLIED.contains(key)) return;
        for (Tip t : TIPS) if (t.key.equals(key)) return;
        TIPS.removeIf(t -> t.key.startsWith(m.id + ":" + rule.replaceAll("[0-9]+$", "")));  // replace an older step of the same rule
        Tip t = new Tip(nextId++, key, m.name, text, apply);
        MinecraftClient c = MinecraftClient.getInstance();
        if (autoApply && apply != null) {
            applyDirect(t);
            Hub.say(c, "Advisor (" + m.name + "): applied - " + text.replace("?", "."));
            return;
        }
        TIPS.add(t);
        if (TIPS.size() > 12) TIPS.remove(0);
        if (chat && c.player != null) {
            MutableText line = Text.literal("[Advisor] ").formatted(Formatting.LIGHT_PURPLE)
                    .append(Text.literal(m.name + ": ").formatted(Formatting.WHITE))
                    .append(Text.literal(text + " ").formatted(Formatting.GRAY));
            if (apply != null) line.append(button("[Apply]", Formatting.GREEN, "/macrohub advisor apply " + t.id, "Change the setting now"));
            line.append(Text.literal(" "));
            line.append(button("[Dismiss]", Formatting.DARK_GRAY, "/macrohub advisor dismiss " + t.id, "Don't suggest this again"));
            c.player.sendMessage(line, false);
        }
    }

    private static MutableText button(String label, Formatting color, String command, String hover) {
        return Text.literal(label).styled(st -> st.withColor(color)
                .withClickEvent(new ClickEvent.RunCommand(command))
                .withHoverEvent(new HoverEvent.ShowText(Text.literal(hover))));
    }

    public static void apply(int id) {
        for (Tip t : new ArrayList<>(TIPS)) {
            if (t.id != id) continue;
            TIPS.remove(t);
            if (t.apply != null) {
                t.apply.run();
                APPLIED.add(t.key);
                // start counting fresh so the next suggestion is based on the new setting
                STATS.remove(t.key.substring(0, t.key.indexOf(':')));
                Hub.say(MinecraftClient.getInstance(), "Advisor: applied.");
            }
            return;
        }
    }

    /** Applies a tip that was made while auto-apply is on (it never joined the list). */
    private static void applyDirect(Tip t) {
        t.apply.run();
        APPLIED.add(t.key);
        STATS.remove(t.key.substring(0, t.key.indexOf(':')));
    }

    public static void dismiss(int id) {
        TIPS.removeIf(t -> {
            if (t.id != id) return false;
            DISMISSED.add(t.key);
            return true;
        });
    }

    public static void init() {
        enabled = HubConfig.bool("advisor.enabled", true);
        autoApply = HubConfig.bool("advisor.auto", false);
        chat = HubConfig.bool("advisor.chat", true);
        ClientTickEvents.END_CLIENT_TICK.register(c -> {
            if (!enabled || c.player == null) return;
            Macro m = current();
            long now = System.currentTimeMillis();
            if (m != null && !m.id.equals(lastMacro)) nextCheck = now + 60000;   // give a new run a minute first
            lastMacro = m == null ? null : m.id;
            if (m != null && now > nextCheck) {
                nextCheck = now + 60000;
                evaluate(m);
            }
        });
    }

    // ---------------------------------------------------------------- hub entry

    @Override
    public boolean running() {
        return enabled;
    }

    @Override
    public boolean exclusive() {
        return false;
    }

    @Override
    public boolean startable() {
        return false;
    }

    @Override
    public void start(MinecraftClient client) {
        enabled = true;
        save();
    }

    @Override
    public void stop(MinecraftClient client) {
        enabled = false;
        save();
    }

    @Override
    public String status() {
        return enabled ? (TIPS.isEmpty() ? "Watching" : TIPS.size() + " suggestion" + (TIPS.size() == 1 ? "" : "s")) : "Off";
    }

    @Override
    public void save() {
        HubConfig.put("advisor.enabled", enabled);
        HubConfig.put("advisor.auto", autoApply);
        HubConfig.put("advisor.chat", chat);
        HubConfig.save();
    }

    private static Tip at(int i) {
        return i < TIPS.size() ? TIPS.get(i) : null;
    }

    @Override
    protected void addSettings(List<Setting> out) {
        out.add(new Setting.Toggle("Enabled", "Watch your macros and suggest better settings", () -> enabled, v -> {
            enabled = v;
            save();
        }));
        out.add(new Setting.Toggle("Auto-apply", "Change settings itself instead of asking (it says what it changed in chat)", () -> autoApply, v -> {
            autoApply = v;
            save();
        }));
        out.add(new Setting.Toggle("Chat messages", "Post each suggestion in chat with [Apply] / [Dismiss]", () -> chat, v -> {
            chat = v;
            save();
        }));
        out.add(new Setting.Info(() -> TIPS.isEmpty() ? "No suggestions yet - run a macro for a minute or two." : "-- Suggestions --"));
        for (int i = 0; i < 5; i++) {
            final int k = i;
            out.add(new Setting.Info(() -> {
                Tip t = at(k);
                return t == null ? "" : (k + 1) + ". " + t.macro + ": " + t.text;
            }));
        }
        out.add(new Setting.Action("Apply all", "Apply every suggestion that changes a setting", () -> {
            for (Tip t : new ArrayList<>(TIPS)) if (t.apply != null) apply(t.id);
        }));
        out.add(new Setting.Action("Apply #1", "Apply the first suggestion", () -> {
            Tip t = at(0);
            if (t != null) apply(t.id);
        }));
        out.add(new Setting.Action("Dismiss #1", "Don't suggest the first one again", () -> {
            Tip t = at(0);
            if (t != null) dismiss(t.id);
        }));
        out.add(new Setting.Action("Check now", "Look at the running macro's stats right away", () -> {
            Macro m = current();
            if (m != null) evaluate(m);
        }));
        out.add(new Setting.Action("Reset", "Forget the stats and dismissed suggestions", () -> {
            STATS.clear();
            TIPS.clear();
            DISMISSED.clear();
            APPLIED.clear();
        }));
        out.add(new Setting.Info(() -> {
            Macro m = current();
            Map<String, Integer> s = m == null ? null : STATS.get(m.id);
            if (s == null) return "";
            int mined = n(s, "mined");
            return m.name + ": " + mined + " mined, " + n(s, "lagback") + " lag-backs, " + n(s, "skip") + " given up, "
                    + (n(s, "tick") == 0 ? 0 : Math.round(100.0 * n(s, "idle") / n(s, "tick"))) + "% idle";
        }));
    }
}
