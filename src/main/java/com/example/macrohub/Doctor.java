package com.example.macrohub;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.network.PlayerListEntry;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.text.ClickEvent;
import net.minecraft.text.HoverEvent;
import net.minecraft.text.MutableText;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.Vec3d;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Macro Doctor: finds out why a macro isn't working. While a macro runs it watches for stalls (no
 * progress), getting stuck walking, attacking blocks that never break, menus or an unfocused window
 * blocking input, missing tools, the wrong area, high ping, server error messages, failsafe stops and
 * crashes, then says in chat what's wrong and how to fix it - with a [Fix it] button when it can fix it
 * itself. /macrohub doctor prints a full check-up (also saved to config/macrohub-doctor.txt).
 */
public final class Doctor extends Macro {

    public static final Doctor INSTANCE = new Doctor();

    /** One finding. fix == null means it can only explain (you have to fix it). */
    public static final class Finding {
        public final int id;
        public final String key, macro, problem, advice;
        public final Runnable fix;
        public final long at = System.currentTimeMillis();

        Finding(int id, String key, String macro, String problem, String advice, Runnable fix) {
            this.id = id;
            this.key = key;
            this.macro = macro;
            this.problem = problem;
            this.advice = advice;
            this.fix = fix;
        }
    }

    private static final Map<String, Map<String, Integer>> STATS = new HashMap<>();
    private static final List<Finding> FINDINGS = new ArrayList<>();
    private static final Map<String, Long> SAID = new HashMap<>();
    private static final ArrayDeque<String> SERVER_ERRORS = new ArrayDeque<>();
    private static final Map<String, String> LAST_STOP = new HashMap<>();
    private static int nextId = 1;

    public static boolean enabled = true, chat = true, autoFix = false;

    // per-run watch state
    private static Macro watching = null;
    private static long startedAt, progressAt, statusAt, attackSince, stuckSince, menuSince, lastCheck;
    private static String lastStatus = "";
    private static Vec3d progressPos, stuckPos;
    private static int lastMined;

    private Doctor() {
        super("doctor", "Macro Doctor", "Other",
                "Finds out why your macros aren't working and tells you how to fix it (/macrohub doctor for a full check-up)");
    }

    // ---------------------------------------------------------------- events from the macros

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

    private static int n(Macro m, String k) {
        Map<String, Integer> s = STATS.get(m.id);
        return s == null ? 0 : s.getOrDefault(k, 0);
    }

    /** The failsafe stopped a macro. */
    public static void failsafe(Macro m, String why) {
        if (!enabled || m == null) return;
        String kind = why.contains("camera") ? "fs_camera" : why.contains("teleported") ? "fs_teleport" : why.contains("died") ? "fs_died" : "fs_other";
        STATS.computeIfAbsent(m.id, k -> new HashMap<>()).merge(kind, 1, Integer::sum);
        MinecraftClient.getInstance().send(() -> explainFailsafe(m, kind, why));
    }

    /** A MacroBase macro quit on its own (with the reason it gave). */
    public static void stopped(Macro m, String why) {
        if (m == null) return;
        LAST_STOP.put(m.id, why);
        if (!enabled) return;
        String w = why.toLowerCase(Locale.ROOT);
        if (w.contains("not in") || w.contains("wrong island") || w.contains("go to")) {
            report(m, "area", "It stopped: " + why,
                    "It thinks you're in \"" + MH.area() + "\". Go to the right island first. If you are there, run /macrohub debug and send the log so the area name can be added.", null);
        } else if (w.contains("no ") && (w.contains("drill") || w.contains("pickaxe") || w.contains("rod") || w.contains("weapon") || w.contains("aotv") || w.contains("item"))) {
            report(m, "item", "It stopped: " + why, "Put that item in your hotbar and start it again.", null);
        }
    }

    /** A macro threw an exception (a bug). */
    public static void crashed(Macro m, Throwable ex) {
        if (m == null) return;
        StringWriter sw = new StringWriter();
        ex.printStackTrace(new PrintWriter(sw));
        com.example.ghostbot.GhostBotClient.LOG.error("[Macro Doctor] {} crashed:\n{}", m.name, sw);
        LAST_STOP.put(m.id, "crashed: " + ex);
        if (enabled) {
            report(m, "crash", "It crashed (" + ex.getClass().getSimpleName() + (ex.getMessage() == null ? "" : ": " + ex.getMessage()) + ").",
                    "That's a bug in the macro, not your setup. The full error is in latest.log - send it to get it fixed.", null);
        }
    }

    // ---------------------------------------------------------------- explaining stops

    private static void explainFailsafe(Macro m, String kind, String why) {
        switch (kind) {
            case "fs_camera" -> {
                if (Hub.cameraSpeed > 50) {
                    int to = Math.max(30, Hub.cameraSpeed - 25);
                    report(m, "fsCam", "The camera failsafe stopped it (" + why + ").",
                            "Usually the macro's own fast turns, or you moved the mouse. Lower Camera speed " + Hub.cameraSpeed + "% -> " + to + "%.", () -> {
                                Hub.cameraSpeed = to;
                                HubConfig.save();
                            });
                } else {
                    report(m, "fsCamOff", "The camera failsafe stopped it again, even at " + Hub.cameraSpeed + "% camera speed.",
                            "Don't touch the mouse while it runs, or turn the camera failsafe off.", () -> {
                                Hub.cameraFailsafe = false;
                                HubConfig.save();
                            });
                }
            }
            case "fs_teleport" -> report(m, "fsTp", "It stopped because you were teleported (" + why + ").",
                    n(m, "fs_teleport") >= 2 ? "This keeps happening: probably server lag-backs or the server moving you (a staff check looks the same - look around before restarting)."
                            : "If that was a lag-back or your own warp it's safe to start it again. If you didn't expect it, look around first - it can be a staff check.", null);
            case "fs_died" -> report(m, "fsDied", "It stopped because you died.",
                    "Something is killing you while it runs - check your armor/health, or turn on the Combat Bot alongside it.", null);
            default -> report(m, "fs", "The failsafe stopped it (" + why + ").", "Start it again once the reason is gone.", null);
        }
    }

    // ---------------------------------------------------------------- live watching

    private static void watch(MinecraftClient c) {
        ClientPlayerEntity p = c.player;
        Macro m = current();
        long now = System.currentTimeMillis();
        if (m != watching) {
            watching = m;
            startedAt = progressAt = statusAt = lastCheck = now;
            attackSince = stuckSince = menuSince = 0;
            lastStatus = m == null ? "" : m.status();
            progressPos = stuckPos = p.getEntityPos();
            lastMined = m == null ? 0 : n(m, "mined");
            if (m != null) startChecks(c, p, m);
        }
        if (m == null) return;
        Vec3d pos = p.getEntityPos();
        String st = m.status();

        // progress = status text changed, moved, or mined something
        if (!st.equals(lastStatus)) {
            lastStatus = st;
            statusAt = now;
            progressAt = now;
        }
        if (pos.distanceTo(progressPos) > 1.5) {
            progressPos = pos;
            progressAt = now;
        }
        if (n(m, "mined") != lastMined) {
            lastMined = n(m, "mined");
            progressAt = now;
        }

        // a menu / the pause screen is open: most macros pause in menus
        if (c.currentScreen != null) {
            if (menuSince == 0) menuSince = now;
            if (now - menuSince > 6000) {
                boolean pause = c.currentScreen instanceof net.minecraft.client.gui.screen.GameMenuScreen;
                if (pause && !c.isWindowFocused()) {
                    report(m, "unfocused", "Minecraft opened the pause menu because the window lost focus, so the macro is paused.",
                            "Turn off Pause on Lost Focus (F3+P) so it keeps running in the background.", () -> {
                                c.options.pauseOnLostFocus = false;
                                c.options.write();
                                c.setScreen(null);
                            });
                } else {
                    report(m, "menu", "A menu is open (" + c.currentScreen.getTitle().getString() + "), and macros pause while a menu is open.",
                            "Close it (or let the macro close it).", () -> c.setScreen(null));
                }
                menuSince = now;
            }
            progressAt = now;    // don't also call it a stall
            return;
        }
        menuSince = 0;

        // walking into something
        boolean moving = c.options.forwardKey.isPressed() || c.options.backKey.isPressed() || c.options.leftKey.isPressed() || c.options.rightKey.isPressed();
        if (moving && pos.distanceTo(stuckPos) < 0.25) {
            if (stuckSince == 0) stuckSince = now;
            if (now - stuckSince > 4000) {
                report(m, "stuck", "It's trying to walk but hasn't moved for " + (now - stuckSince) / 1000 + " s (stuck at "
                                + p.getBlockPos().toShortString() + ").",
                        "Something is in the way (a block, slab, fence or another player). Move it a few blocks or clear the path; if it happens at the same spot, re-record that waypoint.", null);
                stuckSince = now;
            }
        } else {
            stuckSince = 0;
            stuckPos = pos;
        }

        // attacking, but nothing breaks
        HitResult hit = c.crosshairTarget;
        if (c.options.attackKey.isPressed() && hit instanceof BlockHitResult bh && hit.getType() == HitResult.Type.BLOCK) {
            if (attackSince == 0) attackSince = now;
            if (now - attackSince > 10000 && n(m, "mined") == lastMinedAtAttack) {
                String held = MH.name(p.getMainHandStack());
                String block = MH.blockId(c.world.getBlockState(bh.getBlockPos())).replace('_', ' ');
                boolean tool = held.contains("Drill") || held.contains("Pickaxe") || held.contains("Gauntlet") || held.contains("Pick");
                if (!tool) {
                    report(m, "notool", "It's been hitting " + block + " for 10 s, but you're holding " + (held.isEmpty() ? "nothing" : held) + ".",
                            "Hold a drill or pickaxe (it uses the tool in your hand).", toolFix(p));
                } else {
                    report(m, "nobreak", "It's been hitting " + block + " for 10 s with your " + held + ", but nothing broke.",
                            "Your mining speed or breaking power may be too low for that block, the drill may be out of fuel, or it's a ghost block (/macrohub debug shows it). Try mining it yourself.", null);
                }
                attackSince = now;
            }
        } else {
            attackSince = 0;
            lastMinedAtAttack = n(m, "mined");
        }

        // stalled: nothing changed for a while
        if (now - progressAt > 45000) {
            diagnoseStall(c, p, m, st, (now - progressAt) / 1000);
            progressAt = now;
        }

        // every 30 s: things that show up in the numbers
        if (now - lastCheck > 30000) {
            lastCheck = now;
            numberChecks(c, p, m);
        }
    }

    private static int lastMinedAtAttack = 0;

    private static Runnable toolFix(ClientPlayerEntity p) {
        int slot = MH.hotbar(p, "Drill", "Pickaxe", "Gauntlet");
        return slot < 0 ? null : () -> p.getInventory().setSelectedSlot(slot);
    }

    /** What the status line says while stalled, in plain words. */
    private static void diagnoseStall(MinecraftClient c, ClientPlayerEntity p, Macro m, String st, long secs) {
        String s = st.toLowerCase(Locale.ROOT);
        String head = "No progress for " + secs + " s (status: \"" + st + "\").";
        if (s.contains("nothing to mine") || s.contains("nothing in reach") || s.contains("no blocks")) {
            Setting.Toggle move = tog(m, "Movement", "Move in the vein");
            Setting.Toggle roam = tog(m, "Roam (no spots)");
            if (move != null && !move.get.getAsBoolean())
                report(m, "stallMove", head, "There's nothing it wants within reach and Movement is off. Turn Movement on so it walks to more blocks.", setTog(m, move, true));
            else if (roam != null && !roam.get.getAsBoolean())
                report(m, "stallRoam", head, "Nothing it wants is nearby. Turn on Roam, or add spots.", setTog(m, roam, true));
            else
                report(m, "stallEmpty", head, "Nothing it's set to mine is nearby. Stand next to the ore, check which blocks it's set to mine, or wait for the area to regenerate.", null);
        } else if (s.contains("not in")) {
            report(m, "stallArea", head, "It thinks you're in \"" + MH.area() + "\". Go to the right island; if you're already there run /macrohub debug and send the log.", null);
        } else if (s.contains("commission")) {
            report(m, "stallComm", head, "It can't read your commissions. Make sure the Commissions widget is turned on in the tab list (/tab or /widgets), and that you're in the Dwarven Mines.", null);
        } else if (s.contains("waiting for mobs") || s.contains("no mobs") || s.contains("looking for")) {
            report(m, "stallMobs", head, "No matching mobs found near you. Mobs within 20 blocks: " + nearbyMobs(c, p)
                    + ". If the mob you want is listed under another name, send /macrohub debug.", null);
        } else if (s.contains("couldn't") || s.contains("no path") || s.contains("can't reach")) {
            report(m, "stallPath", head, "It can't find a way to its next point. Clear the path or re-record that waypoint.", null);
        } else if (s.contains("waiting")) {
            report(m, "stallWait", head, "It's waiting on the server. If your ping is high (" + ping(c, p) + " ms) this can take long; otherwise try /macrohub debug.", null);
        } else {
            report(m, "stall", head, "It's running but nothing is happening. Run /macrohub doctor for a full check-up, or /macrohub debug and send the log.", null);
        }
    }

    private static String nearbyMobs(MinecraftClient c, ClientPlayerEntity p) {
        List<String> names = new ArrayList<>();
        for (Entity e : c.world.getEntities()) {
            if (e == p || !(e instanceof LivingEntity) || e.distanceTo(p) > 20) continue;
            String nm = MH.fullLabel(e).replace("\uE000", "").replaceFirst("^ \\| ", "").trim();
            if (nm.isBlank()) nm = "(no name " + e.getType().getName().getString() + ")";
            if (!names.contains(nm)) names.add(nm);
            if (names.size() >= 6) break;
        }
        return names.isEmpty() ? "none" : String.join(", ", names);
    }

    private static int ping(MinecraftClient c, ClientPlayerEntity p) {
        PlayerListEntry e = c.getNetworkHandler() == null ? null : c.getNetworkHandler().getPlayerListEntry(p.getUuid());
        return e == null ? -1 : e.getLatency();
    }

    /** Checks done when a macro starts: things that will stop it working. */
    private static void startChecks(MinecraftClient c, ClientPlayerEntity p, Macro m) {
        if (c.options.pauseOnLostFocus) {
            // only worth saying once per game
            report(m, "pof", "Pause on Lost Focus is on: if you click out of Minecraft, the pause menu opens and the macro stops doing anything.",
                    "Turn it off so it keeps running in the background.", () -> {
                        c.options.pauseOnLostFocus = false;
                        c.options.write();
                    });
        }
        boolean mining = m.category.equals("Mining");
        if (mining && MH.hotbar(p, "Drill", "Pickaxe", "Gauntlet") < 0) {
            report(m, "noDrill", "No drill or pickaxe in your hotbar.", "Put your drill/pickaxe in the hotbar - mining macros only use hotbar items.", null);
        }
        Setting.Toggle ether = tog(m, "Etherwarp between spots", "Etherwarp");
        if (ether != null && ether.get.getAsBoolean() && MH.hotbar(p, "Aspect of the Void", "Aspect of the End", "AOTV") < 0) {
            report(m, "noAotv", "Etherwarp is on but there's no Aspect of the Void in your hotbar.", "Put an AOTV in your hotbar, or turn etherwarp off so it walks.", setTog(m, ether, false));
        }
        int ping = ping(c, p);
        if (ping > 300) {
            Setting.Number lw = num(m, "Lag-back wait");
            report(m, "ping", "Your ping is " + ping + " ms - blocks and clicks will lag back a lot.",
                    lw != null ? "Raise Lag-back wait to " + Math.min(lw.max, 800) + " ms so it doesn't move on before the server catches up." : "Expect it to be slower; a better connection helps.",
                    lw == null ? null : setNum(m, lw, Math.max(lw.get.getAsInt(), 800)));
        }
    }

    /** Problems that only show in the counts. */
    private static void numberChecks(MinecraftClient c, ClientPlayerEntity p, Macro m) {
        int mined = n(m, "mined"), lag = n(m, "lagback"), skip = n(m, "skip");
        Setting.Number lw = num(m, "Lag-back wait");
        if (lw != null && mined + lag >= 20 && lag / (double) (mined + lag) > 0.15 && lw.get.getAsInt() < lw.max) {
            int to = Math.min(lw.max, lw.get.getAsInt() + 200);
            report(m, "lag" + to, Math.round(100.0 * lag / (mined + lag)) + "% of blocks came back after breaking (server lag-back).",
                    "Raise Lag-back wait to " + to + " ms so it stays on a block until the server agrees.", setNum(m, lw, to));
        }
        Setting.Number turn = num(m, "Turn speed");
        if (mined + skip >= 15 && skip / (double) (mined + skip) > 0.25) {
            report(m, "skip", "It gave up on " + skip + " of " + (mined + skip) + " blocks because they took too long.",
                    turn != null && turn.get.getAsInt() < 32 ? "Its aim is probably too slow to stay on the block - raise Turn speed to " + Math.min(turn.max, turn.get.getAsInt() + 5) + "."
                            : "Those blocks may be too hard for your mining speed, or out of line of sight.",
                    turn != null && turn.get.getAsInt() < 32 ? setNum(m, turn, turn.get.getAsInt() + 5) : null);
        }
        Setting.Toggle prec = tog(m, "Precision Mining");
        if (prec != null && prec.get.getAsBoolean() && n(m, "mineTick") > 600 && n(m, "precisionTick") == 0) {
            report(m, "prec", "Precision Mining is on, but no precision particles have shown up in " + mined + " blocks.",
                    "You probably don't have the Precision Mining perk unlocked in HOTM. Unlock it, or turn the setting off.", setTog(m, prec, false));
        }
        if (n(m, "travelfail") >= 3) {
            Setting.Toggle ether = tog(m, "Etherwarp between spots");
            report(m, "travel", "It failed to reach the next spot " + n(m, "travelfail") + " times.",
                    ether != null && ether.get.getAsBoolean() ? "There may be no clear line to etherwarp. Turn etherwarp off so it walks, or re-record the spot." : "The path is blocked. Re-record that spot somewhere with a clear path.",
                    ether != null && ether.get.getAsBoolean() ? setTog(m, ether, false) : null);
        }
        if (n(m, "giveup") >= 4) {
            report(m, "mobs", "It gave up on " + n(m, "giveup") + " mobs because it couldn't reach them.",
                    "They're behind walls or on ledges. Stand closer to where they spawn.", null);
        }
        if (n(m, "refuelfail") >= 1) {
            report(m, "fuel", "Auto refuel failed, so the drill can't mine.",
                    "Keep an Abiphone (with Jotraeline Greatforge as a contact) and drill fuel in your inventory.", null);
        }
    }

    // ---------------------------------------------------------------- settings helpers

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

    // ---------------------------------------------------------------- reporting

    private static void report(Macro m, String rule, String problem, String advice, Runnable fix) {
        String key = m.id + ":" + rule;
        long now = System.currentTimeMillis();
        Long last = SAID.get(key);
        if (last != null && now - last < (rule.equals("pof") ? Long.MAX_VALUE / 2 : 180000)) return;   // don't repeat for 3 min
        SAID.put(key, now);
        Finding f = new Finding(nextId++, key, m.name, problem, advice, fix);
        MinecraftClient c = MinecraftClient.getInstance();
        if (autoFix && fix != null) {
            fix.run();
            Hub.say(c, "Doctor (" + m.name + "): " + problem + " Fixed: " + advice);
            return;
        }
        FINDINGS.removeIf(x -> x.key.equals(key));
        FINDINGS.add(0, f);
        if (FINDINGS.size() > 12) FINDINGS.remove(FINDINGS.size() - 1);
        if (chat && c.player != null) {
            MutableText line = Text.literal("[Doctor] ").formatted(Formatting.LIGHT_PURPLE)
                    .append(Text.literal(m.name + ": ").formatted(Formatting.WHITE))
                    .append(Text.literal(problem + " ").formatted(Formatting.RED))
                    .append(Text.literal(advice + " ").formatted(Formatting.GRAY));
            if (fix != null) line.append(button("[Fix it]", Formatting.GREEN, "/macrohub doctor fix " + f.id, "Let the Doctor fix this now")).append(Text.literal(" "));
            line.append(button("[Ignore]", Formatting.DARK_GRAY, "/macrohub doctor ignore " + f.id, "Hide this"));
            c.player.sendMessage(line, false);
        }
    }

    private static MutableText button(String label, Formatting color, String command, String hover) {
        return Text.literal(label).styled(st -> st.withColor(color)
                .withClickEvent(new ClickEvent.RunCommand(command))
                .withHoverEvent(new HoverEvent.ShowText(Text.literal(hover))));
    }

    public static void apply(int id) {
        for (Finding f : new ArrayList<>(FINDINGS)) {
            if (f.id != id) continue;
            FINDINGS.remove(f);
            if (f.fix != null) {
                f.fix.run();
                STATS.remove(f.key.substring(0, f.key.indexOf(':')));
                Hub.say(MinecraftClient.getInstance(), "Doctor: fixed.");
            }
            return;
        }
    }

    public static void dismiss(int id) {
        FINDINGS.removeIf(f -> f.id == id);
    }

    // ---------------------------------------------------------------- full check-up

    /** /macrohub doctor: everything it can check, in chat and config/macrohub-doctor.txt. */
    public static void checkup(MinecraftClient c) {
        ClientPlayerEntity p = c.player;
        if (p == null) return;
        List<String> out = new ArrayList<>();
        Macro m = current();
        out.add("== Macro Doctor check-up ==");
        out.add("Area: " + MH.area() + "   ping: " + ping(c, p) + " ms   window focused: " + c.isWindowFocused()
                + "   pause on lost focus: " + c.options.pauseOnLostFocus);
        out.add("Holding: " + (MH.name(p.getMainHandStack()).isEmpty() ? "nothing" : MH.name(p.getMainHandStack()))
                + "   drill/pickaxe in hotbar: " + (MH.hotbar(p, "Drill", "Pickaxe", "Gauntlet") >= 0)
                + "   AOTV in hotbar: " + (MH.hotbar(p, "Aspect of the Void", "Aspect of the End") >= 0)
                + "   Abiphone: " + (MH.hotbar(p, "Abiphone") >= 0 || hasInv(p, "Abiphone")));
        out.add("Camera failsafe: " + Hub.cameraFailsafe + "   camera speed: " + Hub.cameraSpeed + "%   auto refuel: " + Hub.autoRefuel
                + "   open menu: " + (c.currentScreen == null ? "none" : c.currentScreen.getTitle().getString()));
        if (m != null) {
            out.add("Running: " + m.name + " - \"" + m.status() + "\" for " + (System.currentTimeMillis() - statusAt) / 1000 + " s");
            out.add("Counts: mined " + n(m, "mined") + ", lag-backs " + n(m, "lagback") + ", given up " + n(m, "skip") + ", idle "
                    + (n(m, "tick") == 0 ? 0 : Math.round(100.0 * n(m, "idle") / n(m, "tick"))) + "%, precision used "
                    + (n(m, "mineTick") == 0 ? 0 : Math.round(100.0 * n(m, "precisionTick") / n(m, "mineTick"))) + "%, failed trips " + n(m, "travelfail")
                    + ", mobs given up " + n(m, "giveup"));
            startChecks(c, p, m);
            numberChecks(c, p, m);
        } else {
            out.add("No macro is running.");
        }
        if (!LAST_STOP.isEmpty()) {
            out.add("Last stop reasons:");
            LAST_STOP.forEach((id, why) -> out.add("  " + id + ": " + why));
        }
        if (!SERVER_ERRORS.isEmpty()) {
            out.add("Server messages while macros ran:");
            for (String s : SERVER_ERRORS) out.add("  " + s);
        }
        out.add("Mobs within 20 blocks: " + nearbyMobs(c, p));
        if (FINDINGS.isEmpty()) out.add("No problems found.");
        else {
            out.add("Problems found:");
            for (Finding f : FINDINGS) out.add("  [" + f.macro + "] " + f.problem + " -> " + f.advice);
        }
        for (String s : out) p.sendMessage(Text.literal(s).formatted(s.startsWith("==") ? Formatting.LIGHT_PURPLE : Formatting.GRAY), false);
        try {
            Path f = FabricLoader.getInstance().getConfigDir().resolve("macrohub-doctor.txt");
            Files.writeString(f, String.join("\n", out) + "\n");
            p.sendMessage(Text.literal("Saved to config/macrohub-doctor.txt").formatted(Formatting.DARK_GRAY), false);
        } catch (Exception ignored) {
        }
    }

    private static boolean hasInv(ClientPlayerEntity p, String part) {
        for (int i = 0; i < 36; i++) if (MH.name(p.getInventory().getStack(i)).contains(part)) return true;
        return false;
    }

    private static final String[] ERROR_HINTS = {"can't", "cannot", "you don't have", "unknown command", "too fast", "not allowed",
            "on cooldown", "no permission", "you need", "isn't", "is empty", "full inventory", "inventory is full", "failed"};

    public static void init() {
        enabled = HubConfig.bool("doctor.enabled", true);
        autoFix = HubConfig.bool("doctor.auto", false);
        chat = HubConfig.bool("doctor.chat", true);
        ClientTickEvents.END_CLIENT_TICK.register(c -> {
            if (!enabled || c.player == null || c.world == null) return;
            try {
                watch(c);
            } catch (Exception ex) {
                com.example.ghostbot.GhostBotClient.LOG.warn("[Macro Doctor] watch failed", ex);
            }
        });
        ClientReceiveMessageEvents.GAME.register((msg, overlay) -> {
            if (overlay || current() == null) return;
            String s = MH.strip(msg.getString());
            String l = s.toLowerCase(Locale.ROOT);
            for (String h : ERROR_HINTS) {
                if (l.contains(h)) {
                    SERVER_ERRORS.addLast(current().name + ": " + s);
                    while (SERVER_ERRORS.size() > 8) SERVER_ERRORS.removeFirst();
                    if (l.contains("inventory is full") || l.contains("full inventory")) {
                        MinecraftClient.getInstance().send(() -> report(current(), "invFull", "Your inventory is full, so mined items can't be picked up.",
                                "Empty your inventory or sack the items (a sell/stash macro helps).", null));
                    } else if (l.contains("unknown command") || l.contains("too fast") || l.contains("no permission")) {
                        MinecraftClient.getInstance().send(() -> report(current(), "cmd", "The server rejected a command: \"" + s + "\"",
                                "Fakepixel may not have that command, or it was sent too fast. Send /macrohub debug if it keeps happening.", null));
                    }
                    break;
                }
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
        return enabled ? (FINDINGS.isEmpty() ? "Watching - no problems" : FINDINGS.size() + " problem" + (FINDINGS.size() == 1 ? "" : "s") + " found") : "Off";
    }

    @Override
    public void save() {
        HubConfig.put("doctor.enabled", enabled);
        HubConfig.put("doctor.auto", autoFix);
        HubConfig.put("doctor.chat", chat);
        HubConfig.save();
    }

    private static Finding at(int i) {
        return i < FINDINGS.size() ? FINDINGS.get(i) : null;
    }

    @Override
    protected void addSettings(List<Setting> out) {
        out.add(new Setting.Toggle("Enabled", "Watch running macros for problems", () -> enabled, v -> {
            enabled = v;
            save();
        }));
        out.add(new Setting.Toggle("Chat messages", "Post each problem in chat with [Fix it] / [Ignore]", () -> chat, v -> {
            chat = v;
            save();
        }));
        out.add(new Setting.Toggle("Auto-fix", "Apply fixes itself when it can (it says what it changed)", () -> autoFix, v -> {
            autoFix = v;
            save();
        }));
        out.add(new Setting.Action("Run check-up", "Check everything now (same as /macrohub doctor)", () -> checkup(MinecraftClient.getInstance())));
        out.add(new Setting.Info(() -> FINDINGS.isEmpty() ? "No problems found yet." : "-- Latest problems --"));
        for (int i = 0; i < 5; i++) {
            final int k = i;
            out.add(new Setting.Info(() -> {
                Finding f = at(k);
                return f == null ? "" : (k + 1) + ". " + f.macro + ": " + f.problem + " -> " + f.advice + (f.fix != null ? " [fixable]" : "");
            }));
        }
        out.add(new Setting.Action("Fix #1", "Apply the fix for the newest problem", () -> {
            Finding f = at(0);
            if (f != null) apply(f.id);
        }));
        out.add(new Setting.Action("Fix all", "Apply every fix it can", () -> {
            for (Finding f : new ArrayList<>(FINDINGS)) if (f.fix != null) apply(f.id);
        }));
        out.add(new Setting.Action("Clear", "Forget the problems and counts", () -> {
            FINDINGS.clear();
            STATS.clear();
            SAID.clear();
            SERVER_ERRORS.clear();
            LAST_STOP.clear();
        }));
    }
}
