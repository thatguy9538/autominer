package com.example.macrohub.v5;

import com.example.ghostbot.Keys;
import com.example.ghostbot.Walker;
import com.example.ghostbot.v5.V5Camera;
import com.example.ghostbot.v5.V5PathWalker;
import com.example.macrohub.Failsafe;
import com.example.macrohub.Hub;
import com.example.macrohub.HubConfig;
import com.example.macrohub.MH;
import com.example.macrohub.PacketHooks;
import com.example.macrohub.Setting;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.decoration.ArmorStandEntity;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * V5's garden side-jobs, run by the Farming Macro at the end of a row before it rewarps: Auto Sell,
 * Visitor Macro (buys what visitors want on the Bazaar and gives it), Auto Philip Bonus, Pest Killer
 * and loadout switching. Ported from V5 (https://github.com/V5-Client/V5, GPL-3.0):
 * {@code modules/farming/rewarp/*.js}, {@code LoadoutHandler.js}, {@code utils/BazaarUtil.js}.
 */
public final class GardenTasks {

    private GardenTasks() {
    }

    static final Random RNG = new Random();

    static int rand(int min, int max) {
        return min + RNG.nextInt(Math.max(1, max - min + 1));
    }

    // ================================================================== settings

    public static boolean runVisitors = HubConfig.bool("garden.visitors", false);
    public static int minVisitors = HubConfig.integer("garden.minVisitors", 1);
    public static int maxVisitorPriceK = HubConfig.integer("garden.maxPriceK", 500);
    public static boolean declineFailed = HubConfig.bool("garden.declineFailed", false);
    public static boolean autoPhilip = HubConfig.bool("garden.philip", false);
    public static String philipMethod = HubConfig.str("garden.philipMethod", "/call");
    public static boolean pestKiller = HubConfig.bool("garden.pestKiller", false);
    public static int pestThreshold = HubConfig.integer("garden.pestThreshold", 5);
    public static boolean autoSell = HubConfig.bool("garden.autoSell", true);
    public static int farmLoadout = HubConfig.integer("garden.loadoutFarm", 1);
    public static int pestLoadout = HubConfig.integer("garden.loadoutPest", 1);
    public static int visitorLoadout = HubConfig.integer("garden.loadoutVisitor", 1);

    public static void save() {
        HubConfig.put("garden.visitors", runVisitors);
        HubConfig.put("garden.minVisitors", minVisitors);
        HubConfig.put("garden.maxPriceK", maxVisitorPriceK);
        HubConfig.put("garden.declineFailed", declineFailed);
        HubConfig.put("garden.philip", autoPhilip);
        HubConfig.put("garden.philipMethod", philipMethod);
        HubConfig.put("garden.pestKiller", pestKiller);
        HubConfig.put("garden.pestThreshold", pestThreshold);
        HubConfig.put("garden.autoSell", autoSell);
        HubConfig.put("garden.loadoutFarm", farmLoadout);
        HubConfig.put("garden.loadoutPest", pestLoadout);
        HubConfig.put("garden.loadoutVisitor", visitorLoadout);
    }

    public static void addSettings(List<Setting> s) {
        s.add(new Setting.Info(() -> "-- Garden jobs (V5 rewarp tasks, need Rewarp on) --"));
        s.add(new Setting.Toggle("Visitor Macro", "At the barn, buy what visitors want on the Bazaar and give it", () -> runVisitors, v -> runVisitors = v));
        s.add(new Setting.Number("Minimum visitors", "", 1, 5, 1, "", () -> minVisitors, v -> minVisitors = v));
        s.add(new Setting.Number("Max visitor price", "Skip a Bazaar buy above this", 0, 5000, 50, "k", () -> maxVisitorPriceK, v -> maxVisitorPriceK = v));
        s.add(new Setting.Toggle("Decline failed purchases", "Refuse the visitor when a buy fails", () -> declineFailed, v -> declineFailed = v));
        s.add(new Setting.Toggle("Auto Philip Bonus", "Empty the vacuum bag at Philip when Buzzing Bonus is inactive (40+ pests)", () -> autoPhilip, v -> autoPhilip = v));
        s.add(new Setting.Choice("Philip contact", "", List.of("/call", "Abiphone", "Pathfind"), () -> philipMethod, v -> philipMethod = v));
        s.add(new Setting.Toggle("Pest Killer", "Stop farming to clear pests with your Vacuum when there are enough", () -> pestKiller, v -> pestKiller = v));
        s.add(new Setting.Number("Pest threshold", "", 1, 8, 1, " pests", () -> pestThreshold, v -> pestThreshold = v));
        s.add(new Setting.Toggle("Auto Sell", "Sell pest/visitor junk at /trades and the Bazaar when the inventory fills", () -> autoSell, v -> autoSell = v));
        s.add(new Setting.Number("Farming loadout", "/loadouts slot (all 1 = don't switch)", 1, 12, 1, "", () -> farmLoadout, v -> farmLoadout = v));
        s.add(new Setting.Number("Pest killing loadout", "", 1, 12, 1, "", () -> pestLoadout, v -> pestLoadout = v));
        s.add(new Setting.Number("Visitor loadout", "", 1, 12, 1, "", () -> visitorLoadout, v -> visitorLoadout = v));
    }

    // ================================================================== garden info

    public static List<String> visitors() {
        List<String> out = new ArrayList<>();
        for (String x : MH.tabSection("Visitors:", 8)) {
            if (x.contains("Next Visitor")) break;
            String n = x.replaceAll("(?i)\\s*NEW!$", "").trim();
            if (!n.isEmpty() && out.size() < 5) out.add(n);
        }
        java.util.Collections.reverse(out);
        return out;
    }

    /** Plots with pests from the tab list. */
    public static List<Integer> infestedPlots() {
        List<Integer> out = new ArrayList<>();
        for (String x : MH.tabSection("Pests:", 10)) {
            if (x.contains("Pest Traps:")) break;
            Matcher m = Pattern.compile("^Plots:\\s*(.*)").matcher(x);
            if (m.find()) {
                Matcher d = Pattern.compile("\\d+").matcher(m.group(1));
                while (d.find()) out.add(Integer.parseInt(d.group()));
            }
        }
        return out;
    }

    /** {garden pests, current plot, pests in current plot} from the sidebar (-1 = unknown). */
    public static int[] pestStatus() {
        int garden = -1, plot = -1, plotPests = -1;
        for (String t : MH.sidebar()) {
            if (t.contains("The Garden")) {
                Matcher m = Pattern.compile("\\bx\\s*(\\d+)\\s*$").matcher(t);
                garden = m.find() ? Integer.parseInt(m.group(1)) : 0;
            }
            Matcher pm = Pattern.compile("\\bPlot\\s*-\\s*(\\d+)\\b(?:.*?\\bx\\s*(\\d+))?").matcher(t);
            if (pm.find()) {
                plot = Integer.parseInt(pm.group(1));
                plotPests = pm.group(2) == null ? 0 : Integer.parseInt(pm.group(2));
            }
        }
        return new int[]{garden, plot, plotPests};
    }

    public static boolean wantVisitors() {
        return runVisitors && visitors().size() >= minVisitors;
    }

    public static boolean wantPhilip(ClientPlayerEntity p) {
        if (!autoPhilip || MH.tab().stream().noneMatch(t -> t.contains("Bonus: INACTIVE"))) return false;
        for (int i = 0; i < 36; i++) {
            if (!MH.name(p.getInventory().getStack(i)).contains("Vacuum")) continue;
            for (String l : MH.lore(p.getInventory().getStack(i))) {
                if (l.contains("Vacuum Bag:")) {
                    String digits = l.replaceAll("[^\\d]", "");
                    return !digits.isEmpty() && Long.parseLong(digits) >= 40;
                }
            }
        }
        return false;
    }

    public static boolean wantPests() {
        return pestKiller && pestStatus()[0] >= pestThreshold;
    }

    static boolean selectVacuum(ClientPlayerEntity p) {
        return MH.hold(p, "Vacuum");
    }

    static List<LivingEntity> pests() {
        List<LivingEntity> out = new ArrayList<>();
        MinecraftClient c = MinecraftClient.getInstance();
        if (c.world == null) return out;
        for (Entity e : c.world.getEntities()) {
            if (!(e instanceof LivingEntity le) || !le.isAlive()) continue;
            String n = e.getType().getName().getString();
            if (n.contains("Silverfish") || n.contains("Bat")) out.add(le);
        }
        return out;
    }

    // ================================================================== task base

    /** One garden job; tick() returns true when done. */
    public abstract static class Task {
        protected boolean running = false;
        protected long next = 0;
        protected V5PathWalker walker = null;
        public String state = "";

        public abstract boolean start(MinecraftClient c);

        public abstract boolean tick(MinecraftClient c, ClientPlayerEntity p);

        public void stop(MinecraftClient c) {
            running = false;
            stopWalk(c);
            V5Camera.stop();
            Keys.releaseAll(c);
            c.options.useKey.setPressed(false);
        }

        protected void walk(BlockPos to, double r) {
            stopWalk(MinecraftClient.getInstance());
            walker = V5PathWalker.to(to, r);
        }

        /** Null while walking; the result when it ends. */
        protected Walker.Result walking(MinecraftClient c) {
            if (walker == null) return Walker.Result.FAILED;
            Walker.Result r = walker.tick(c);
            if (r == Walker.Result.WALKING) return null;
            stopWalk(c);
            return r;
        }

        protected void stopWalk(MinecraftClient c) {
            if (walker != null) walker.stop(c);
            walker = null;
        }

        protected void go(String s, long delay) {
            state = s;
            next = System.currentTimeMillis() + delay;
        }
    }

    // ================================================================== loadouts

    public static final class Loadouts {
        private static final int[] SLOTS = {14, 15, 16, 23, 24, 25, 32, 33, 34, 41, 42, 43};
        private static int current = -1, target = -1;
        private static long busyUntil = 0, opened = 0, closeAt = 0;

        /** True once the loadout is selected (call every tick until true). */
        public static boolean select(int slot) {
            if (farmLoadout == 1 && pestLoadout == 1 && visitorLoadout == 1) return true;
            long now = System.currentTimeMillis();
            if (closeAt > 0 && now >= closeAt) {
                closeAt = 0;
                if (MH.menuTitle().contains("Loadouts")) MH.closeMenu();
            }
            if (now < busyUntil) return false;
            if (slot == current && target < 0) return true;
            if (target != slot || now - opened > 3000) {
                target = slot;
                opened = now;
                if (!MH.menuTitle().contains("Loadouts")) MH.command("loadouts");
                return false;
            }
            if (!MH.menuTitle().contains("Loadouts")) return false;
            if (!MH.click(SLOTS[slot - 1])) return false;
            current = target;
            target = -1;
            busyUntil = now + 600;
            closeAt = now + 250;
            return false;
        }

        public static void reset() {
            target = -1;
        }
    }

    // ================================================================== bazaar buyer (BazaarUtil.js)

    public static final class Bazaar {
        private static String st = "idle", item, amount;
        private static double maxPrice;
        private static Consumer<Boolean> done;
        private static long deadline, waitUntil;
        private static int confirmSlot = -1;

        public static boolean busy() {
            return !st.equals("idle");
        }

        public static boolean buy(String itemName, int count, double max, Consumer<Boolean> callback) {
            if (busy()) {
                callback.accept(false);
                return false;
            }
            item = itemName.trim();
            amount = String.valueOf(count);
            maxPrice = max;
            done = callback;
            MH.command("bz " + item);
            set("bazaar");
            return true;
        }

        public static void cancel() {
            if (busy()) finish(false);
        }

        private static void set(String s) {
            st = s;
            deadline = System.currentTimeMillis() + 10_000;
            waitUntil = System.currentTimeMillis() + rand(250, 450);
        }

        private static int find(String name, int from, int to) {
            int n = Math.min(to, MH.menuSize() - 1);
            for (int i = from; i <= n; i++) if (MH.name(MH.slot(i)).equalsIgnoreCase(name)) return i;
            return -1;
        }

        public static void tick() {
            if (!busy() || System.currentTimeMillis() < waitUntil) return;
            if (System.currentTimeMillis() >= deadline) {
                finish(false);
                return;
            }
            switch (st) {
                case "bazaar" -> {
                    if (!MH.menuTitle().toLowerCase().contains("bazaar")) return;
                    int s = find(item, 10, 42);
                    if (s < 0) return;
                    if (!MH.click(s)) finish(false);
                    else set("buy");
                }
                case "buy" -> {
                    int s = find("Buy Instantly", 0, 99);
                    if (s >= 0 && MH.click(s)) set("custom");
                }
                case "custom" -> {
                    int s = find("Custom Amount", 0, 99);
                    if (s >= 0 && MH.click(s)) set("sign");
                }
                case "sign" -> {
                    if (MH.writeSign(0, amount)) set("confirm");
                }
                case "confirm" -> {
                    int s = find("Custom Amount", 0, 99);
                    if (s < 0) return;
                    double price = Double.NaN;
                    for (String l : MH.lore(MH.slot(s))) {
                        Matcher m = Pattern.compile("(?i)^price:\\s*([\\d,.]+)").matcher(l.trim());
                        if (m.find()) price = MH.num(m.group(1));
                    }
                    if (Double.isNaN(price)) return;
                    if (price > maxPrice) {
                        finish(false);
                        return;
                    }
                    confirmSlot = s;
                    if (!MH.click(s)) finish(false);
                    else {
                        set("warning");
                        waitUntil = System.currentTimeMillis() + 500;
                    }
                }
                case "warning" -> {
                    if (MH.name(MH.slot(confirmSlot)).equals("Warning")) {
                        set("warnchange");
                        return;
                    }
                    MH.closeMenu();
                    finish(true);
                }
                case "warnchange" -> {
                    if (MH.name(MH.slot(confirmSlot)).equals("Warning")) return;
                    finish(MH.click(confirmSlot));
                }
                default -> {
                }
            }
        }

        private static void finish(boolean ok) {
            Consumer<Boolean> cb = done;
            st = "idle";
            done = null;
            confirmSlot = -1;
            MH.closeMenu();
            if (cb != null) cb.accept(ok);
        }
    }

    // ================================================================== Auto Sell

    public static final class AutoSell extends Task {
        private static final String[] TARGETS = {"Atmospheric Filter", "Squeaky Toy", "Beady Eyes", "Clipped Wings", "Overclocker", "Mantid Claw",
                "Flowering Bouquet", "Bookworm", "Chirping Stereo", "Firefly", "Capsule", "Vinyl", "Wriggling Larva", "Quickdraw", "Rarefinder", "Chum", "Rune"};
        private long startedAt;

        public static boolean should(ClientPlayerEntity p) {
            return autoSell && MH.freeSlots(p) < 14;
        }

        @Override
        public boolean start(MinecraftClient c) {
            running = true;
            startedAt = System.currentTimeMillis();
            go("trades", 0);
            return true;
        }

        @Override
        public boolean tick(MinecraftClient c, ClientPlayerEntity p) {
            if (!running) return true;
            long now = System.currentTimeMillis();
            if (now - startedAt > 10_000) return finish();
            if (now < next) return false;
            switch (state) {
                case "trades" -> {
                    if (!MH.menuTitle().equals("Trades")) {
                        MH.command("trades");
                        go("trades", 1000);
                        return false;
                    }
                    int total = MH.menu().getScreenHandler().slots.size();
                    for (int i = MH.menuSize(); i < total; i++) {
                        String n = MH.name(MH.slot(i));
                        for (String t : TARGETS) {
                            if (n.contains(t)) {
                                MH.click(i);
                                go("trades", rand(150, 300));
                                return false;
                            }
                        }
                    }
                    if (should(p)) {
                        MH.closeMenu();
                        go("bazaar", 1000);
                        return false;
                    }
                    return finish();
                }
                case "bazaar" -> {
                    if (!MH.menuTitle().toLowerCase().contains("bazaar")) {
                        MH.command("bz");
                        go("bazaar", 1000);
                        return false;
                    }
                    int s = MH.findSlot("Sell Inventory Now", false);
                    if (s >= 0 && MH.click(s)) go("confirm", rand(250, 450));
                }
                case "confirm" -> {
                    int s = MH.findSlot("Selling whole inventory", false);
                    if (s >= 0 && MH.click(s)) go("close", 500);
                }
                case "close" -> {
                    return finish();
                }
                default -> {
                }
            }
            return false;
        }

        private boolean finish() {
            running = false;
            MH.closeMenu();
            return true;
        }
    }

    // ================================================================== Visitor Macro

    public static final class Visitors extends Task {
        private static final Set<String> BLACKLIST = Set.of("Vinyl Collector", "Gold Forger", "Rhys");
        private final List<String> list = new ArrayList<>();
        private int index;
        private boolean decline, firstClick;
        private long visitorStarted;
        private final List<Object[]> needed = new ArrayList<>();

        @Override
        public boolean start(MinecraftClient c) {
            list.clear();
            list.addAll(visitors());
            if (list.isEmpty()) {
                Hub.say(c, "No visitors found.");
                return false;
            }
            Hub.say(c, "Found " + list.size() + " visitors.");
            running = true;
            index = 0;
            decline = false;
            firstClick = true;
            visitorStarted = System.currentTimeMillis();
            go("seek", 0);
            return true;
        }

        @Override
        public void stop(MinecraftClient c) {
            super.stop(c);
            Bazaar.cancel();
        }

        @Override
        public boolean tick(MinecraftClient c, ClientPlayerEntity p) {
            if (!running) return true;
            Bazaar.tick();
            long now = System.currentTimeMillis();
            if (now - visitorStarted > 15_000 && !state.equals("advance")) {
                stopWalk(c);
                Bazaar.cancel();
                MH.closeMenu();
                Hub.say(c, "Visitor timed out, skipping.");
                go("advance", rand(300, 600));
                return false;
            }
            if (state.equals("walk")) {
                if (walking(c) == null) return false;
                go("seek", rand(200, 400));
                return false;
            }
            if (state.equals("opening")) {
                if (MH.menu() != null) go("offer", 0);
                else if (now >= next) go("seek", rand(200, 400));
                return false;
            }
            if (now < next || state.equals("buying")) return false;
            switch (state) {
                case "seek" -> seek(c, p);
                case "offer" -> offer(c, p);
                case "advance" -> {
                    MH.closeMenu();
                    index++;
                    for (String v : visitors()) if (!list.contains(v)) list.add(v);
                    firstClick = true;
                    decline = false;
                    visitorStarted = now;
                    if (index >= list.size()) {
                        Hub.say(c, "All visitors done.");
                        running = false;
                        return true;
                    }
                    go("seek", 0);
                }
                default -> {
                }
            }
            return false;
        }

        private Entity find(MinecraftClient c, String name) {
            ArmorStandEntity tag = null;
            double best = Double.MAX_VALUE;
            for (Entity e : c.world.getEntities()) {
                if (e instanceof ArmorStandEntity as && MH.label(e).equalsIgnoreCase(name)) {
                    double d = e.squaredDistanceTo(c.player);
                    if (d < best) {
                        best = d;
                        tag = as;
                    }
                }
            }
            if (tag == null) return null;
            Entity out = null;
            best = Double.MAX_VALUE;
            for (Entity e : c.world.getEntities()) {
                if (e instanceof ArmorStandEntity || !e.isAlive() || e == c.player) continue;
                double dx = e.getX() - tag.getX(), dz = e.getZ() - tag.getZ();
                if (dx * dx + dz * dz >= 0.25 || Math.abs(e.getY() - tag.getY()) >= 5) continue;
                double d = e.squaredDistanceTo(tag);
                if (d < best) {
                    best = d;
                    out = e;
                }
            }
            return out;
        }

        private void seek(MinecraftClient c, ClientPlayerEntity p) {
            if (index >= list.size()) {
                running = false;
                return;
            }
            Entity e = find(c, list.get(index));
            if (e == null) return;
            double d2 = e.squaredDistanceTo(p);
            if (d2 > 15 * 15) return;
            if (d2 > 9) {
                walk(e.getBlockPos(), 2.5);
                go("walk", 0);
                return;
            }
            if (V5Camera.turning()) return;
            go("opening", 1000);
            Vec3d aim = new Vec3d(e.getX(), e.getY() + e.getHeight() * 0.8, e.getZ());
            float[] a = MH.angles(p.getEyePos(), aim);
            V5Camera.lookAtAngles(p, a[0], a[1], 2f, () -> {
                if (!running || !state.equals("opening")) return;
                MH.attack(c, e);
                if (firstClick) {
                    firstClick = false;
                    MH.attack(c, e);
                }
            });
        }

        private void offer(MinecraftClient c, ClientPlayerEntity p) {
            if (MH.menu() == null) {
                go("seek", rand(200, 400));
                return;
            }
            if (decline || BLACKLIST.contains(list.get(index))) {
                int s = MH.findSlot("Refuse Offer", false);
                if (s < 0 || !MH.click(s)) {
                    go("seek", rand(200, 400));
                    return;
                }
                go("advance", rand(300, 600));
                return;
            }
            int s = MH.findSlot("Accept Offer", false);
            if (s < 0) return;
            List<String> lore = MH.lore(MH.slot(s));
            if (lore.stream().anyMatch(l -> l.contains("Click to give!"))) {
                MH.click(s);
                go("advance", rand(300, 600));
                return;
            }
            needed.clear();
            int start = -1;
            for (int i = 0; i < lore.size(); i++) if (lore.get(i).trim().equals("Items Required:")) start = i;
            if (start >= 0) {
                for (int i = start + 1; i < lore.size(); i++) {
                    String t = lore.get(i).trim();
                    if (t.equals("Rewards:") || t.isEmpty()) break;
                    Matcher m = Pattern.compile("^(.*?)\\s+x([\\d,]+)$").matcher(t);
                    String name = m.find() ? m.group(1).trim() : t;
                    int count = m.matches() ? (int) MH.num(m.group(2)) : 1;
                    if (count > 0) needed.add(new Object[]{name, count});
                }
            }
            if (needed.isEmpty()) {
                go("seek", rand(200, 400));
                return;
            }
            int slots = 0;
            for (Object[] n : needed) slots += (int) Math.ceil((Integer) n[1] / 64.0);
            if (MH.freeSlots(p) < slots) {
                failed();
                return;
            }
            buyNext();
        }

        private void buyNext() {
            if (needed.isEmpty()) {
                go("seek", rand(200, 400));
                return;
            }
            Object[] n = needed.remove(0);
            state = "buying";
            int who = index;
            Bazaar.buy((String) n[0], (Integer) n[1], maxVisitorPriceK * 1000.0, ok -> {
                if (!running || index != who || !state.equals("buying")) return;
                if (!ok) failed();
                else buyNext();
            });
        }

        private void failed() {
            if (declineFailed) {
                decline = true;
                go("seek", rand(200, 400));
            } else {
                go("advance", rand(300, 600));
            }
        }
    }

    // ================================================================== Philip (Buzzing Bonus)

    public static final class Philip extends Task {
        private long startedAt;

        @Override
        public boolean start(MinecraftClient c) {
            running = true;
            startedAt = System.currentTimeMillis();
            contact(c);
            return true;
        }

        private void contact(MinecraftClient c) {
            if (philipMethod.equals("Pathfind")) {
                go("seek", 0);
            } else if (philipMethod.equals("Abiphone")) {
                if (!MH.hold(c.player, "Abiphone")) {
                    Hub.say(c, "Abiphone not found in hotbar!");
                    running = false;
                    return;
                }
                go("abiphone", 250);
            } else {
                MH.command("call Philip");
                go("open", 2500);
            }
        }

        private Entity philip(MinecraftClient c) {
            for (Entity e : c.world.getEntities()) {
                if (e instanceof ArmorStandEntity && MH.label(e).equals("Philip")) {
                    for (Entity o : c.world.getOtherEntities(e, e.getBoundingBox().expand(0.6, 3, 0.6))) {
                        if (!(o instanceof ArmorStandEntity) && o != c.player) return o;
                    }
                }
            }
            return null;
        }

        @Override
        public boolean tick(MinecraftClient c, ClientPlayerEntity p) {
            if (!running) return true;
            long now = System.currentTimeMillis();
            if (now - startedAt > 30_000) {
                stop(c);
                return true;
            }
            if (state.equals("open")) {
                int s = MH.findSlot("Empty Vacuum Bag", false);
                if (MH.menu() != null && s >= 0 && MH.click(s)) {
                    go("done", 200);
                } else if (now >= next) {
                    MH.closeMenu();
                    contact(c);
                }
                return false;
            }
            if (state.equals("walk")) {
                if (walking(c) == null) return false;
                go("seek", 300);
                return false;
            }
            if (now < next) return false;
            switch (state) {
                case "done" -> {
                    MH.closeMenu();
                    stop(c);
                    return true;
                }
                case "abiphone" -> {
                    MH.useItem(c);
                    go("select", 2500);
                }
                case "select" -> {
                    int s = MH.findSlot("Philip", false);
                    if (MH.menuTitle().contains("Abiphone") && s >= 0 && MH.click(s)) go("open", 2500);
                    else if (now >= next) contact(c);
                }
                case "seek" -> {
                    Entity ph = philip(c);
                    if (ph == null) {
                        walk(new BlockPos(-27, 70, -12), 6);
                        go("walk", 0);
                        return false;
                    }
                    if (ph.distanceTo(p) > 2.5) {
                        walk(ph.getBlockPos(), 2.0);
                        go("walk", 0);
                        return false;
                    }
                    float[] a = MH.angles(p.getEyePos(), ph.getEyePos());
                    go("open", 2500);
                    V5Camera.lookAtAngles(p, a[0], a[1], 2f, () -> {
                        if (running && state.equals("open")) MH.attack(c, ph);
                    });
                }
                default -> {
                }
            }
            return false;
        }
    }

    // ================================================================== Pest Killer

    public static final class PestKiller extends Task {
        private Integer plot = null;
        private boolean teleported = false;
        private final Set<Integer> visited = new HashSet<>();
        private long plotTimeout, particleEnds, grace;
        private Vec3d firstParticle, lastParticle;
        private int originalSlot = -1;
        private double lastX = Double.NaN, lastZ;

        private final PacketHooks.ParticleListener listener = (type, x, y, z) -> {
            if (running && state.equals("particles") && type.getType() == ParticleTypes.ANGRY_VILLAGER) {
                Vec3d v = new Vec3d(x, y, z);
                if (firstParticle == null) firstParticle = v;
                else lastParticle = v;
            }
        };

        @Override
        public boolean start(MinecraftClient c) {
            running = true;
            PacketHooks.PARTICLES.add(listener);
            plot = null;
            teleported = false;
            visited.clear();
            originalSlot = c.player.getInventory().getSelectedSlot();
            go("search", 0);
            return true;
        }

        @Override
        public void stop(MinecraftClient c) {
            if (running && originalSlot >= 0 && c.player != null) c.player.getInventory().setSelectedSlot(originalSlot);
            PacketHooks.PARTICLES.remove(listener);
            super.stop(c);
        }

        @Override
        public boolean tick(MinecraftClient c, ClientPlayerEntity p) {
            if (!running) return true;
            int[] st = pestStatus();
            if (st[0] <= 0) {
                stop(c);
                return true;
            }
            // detect /tptoplot arriving: a jump in position
            if (!Double.isNaN(lastX) && Math.hypot(p.getX() - lastX, p.getZ() - lastZ) > 8) teleported = true;
            lastX = p.getX();
            lastZ = p.getZ();
            if (plot != null && st[1] == plot && st[2] == 0) {
                donePlot(c);
                return false;
            }
            if (state.equals("waitplot")) {
                if (teleported) go("forward", 0);
                return false;
            }
            if (plot == null) {
                newPlot(c);
                return false;
            }
            if (System.currentTimeMillis() >= plotTimeout) {
                donePlot(c);
                return false;
            }
            List<LivingEntity> ps = pests();
            LivingEntity near = null;
            for (LivingEntity e : ps) if (e.squaredDistanceTo(p) <= 12.5 * 12.5) near = e;
            if (state.equals("kill") && near == null) {
                c.options.useKey.setPressed(false);
                V5Camera.stop();
                go("search", 0);
            }
            if (!ps.isEmpty()) {
                grace = System.currentTimeMillis() + 1000;
                if (near != null) {
                    kill(c, p, near);
                    return false;
                }
                if (!state.equals("walkpests") || walking(c) != null) {
                    if (!state.equals("walkpests")) {
                        LivingEntity t = ps.get(0);
                        walk(new BlockPos((int) Math.floor(t.getX()), (int) Math.floor(t.getY()), (int) Math.floor(t.getZ())), 6);
                        go("walkpests", 0);
                    }
                    return false;
                }
                go("search", 0);
                return false;
            }
            switch (state) {
                case "walkpests" -> {
                    stopWalk(c);
                    startParticles(c, p);
                }
                case "search" -> startParticles(c, p);
                case "forward" -> {
                    if (walker == null) {
                        double yaw = Math.toRadians(p.getYaw());
                        walk(new BlockPos((int) (p.getX() - Math.sin(yaw) * 64), 72, (int) (p.getZ() + Math.cos(yaw) * 64)), 6);
                    } else if (walking(c) != null) go("search", 0);
                }
                case "particles" -> {
                    if (System.currentTimeMillis() >= particleEnds) finishParticles();
                }
                case "walkparticles" -> {
                    if (walking(c) != null) go("search", 0);
                }
                default -> {
                }
            }
            return false;
        }

        private void newPlot(MinecraftClient c) {
            List<Integer> plots = infestedPlots();
            Integer pick = null;
            for (Integer x : plots) if (!visited.contains(x)) {
                pick = x;
                break;
            }
            if (pick == null && !plots.isEmpty()) {
                visited.clear();
                pick = plots.get(0);
            }
            if (pick == null) return;
            plot = pick;
            teleported = false;
            visited.add(pick);
            Failsafe.expectTeleport(5000);
            MH.command("tptoplot " + pick);
            plotTimeout = System.currentTimeMillis() + 30_000;
            go("waitplot", 0);
        }

        private void kill(MinecraftClient c, ClientPlayerEntity p, LivingEntity pest) {
            stopWalk(c);
            state = "kill";
            Keys.stopMoving(c);
            if (!selectVacuum(p)) return;
            if (MH.angleTo(p, pest.getEyePos()) >= 45 && !V5Camera.turning()) {
                float[] a = MH.angles(p.getEyePos(), pest.getEyePos());
                V5Camera.lookAtAngles(p, a[0], a[1], 1.5f, null);
            }
            c.options.useKey.setPressed(true);
        }

        private void donePlot(MinecraftClient c) {
            stopWalk(c);
            c.options.useKey.setPressed(false);
            plot = null;
            teleported = false;
            go("search", 0);
        }

        private void startParticles(MinecraftClient c, ClientPlayerEntity p) {
            if (grace >= System.currentTimeMillis()) return;
            if (!selectVacuum(p)) return;
            firstParticle = lastParticle = null;
            go("particles", 0);
            grace = System.currentTimeMillis() + 3000;
            particleEnds = System.currentTimeMillis() + 1000;
            MH.leftClick(c);
        }

        private void finishParticles() {
            if (lastParticle == null || firstParticle == null) {
                go("search", 0);
                return;
            }
            Vec3d d = lastParticle.subtract(firstParticle);
            double len = d.length();
            if (len == 0) {
                go("search", 0);
                return;
            }
            Vec3d t = lastParticle.add(d.multiply(40 / len));
            walk(new BlockPos((int) Math.floor(t.x), 72, (int) Math.floor(t.z)), 8);
            go("walkparticles", 0);
        }
    }
}
