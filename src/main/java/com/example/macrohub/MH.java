package com.example.macrohub;

import com.example.ghostbot.v5.V5Camera;
import net.minecraft.block.BlockState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.network.PlayerListEntry;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.LoreComponent;
import net.minecraft.component.type.NbtComponent;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.decoration.ArmorStandEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.scoreboard.Scoreboard;
import net.minecraft.scoreboard.ScoreboardDisplaySlot;
import net.minecraft.scoreboard.ScoreboardEntry;
import net.minecraft.scoreboard.ScoreboardObjective;
import net.minecraft.scoreboard.Team;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.EntityHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.function.Predicate;

/** Small shared helpers for the ported V5 macros (aiming, blocks, entities, menus, tab/sidebar). */
public final class MH {

    private MH() {
    }

    public static MinecraftClient mc() {
        return MinecraftClient.getInstance();
    }

    // ---------------------------------------------------------------- text

    public static Vec3d pos(Entity e) {
        return new Vec3d(e.getX(), e.getY(), e.getZ());
    }

    public static String strip(String s) {
        return s == null ? "" : Formatting.strip(s);
    }

    public static String name(ItemStack s) {
        return s == null || s.isEmpty() ? "" : strip(s.getName().getString());
    }

    public static List<String> lore(ItemStack s) {
        List<String> out = new ArrayList<>();
        if (s == null || s.isEmpty()) return out;
        LoreComponent l = s.get(DataComponentTypes.LORE);
        if (l != null) for (Text t : l.lines()) out.add(strip(t.getString()));
        return out;
    }

    public static String loreText(ItemStack s) {
        return String.join("\n", lore(s));
    }

    /** The SkyBlock item id (ExtraAttributes "id"), or "". */
    public static String sbId(ItemStack s) {
        if (s == null || s.isEmpty()) return "";
        NbtComponent cd = s.get(DataComponentTypes.CUSTOM_DATA);
        if (cd == null) return "";
        var nbt = cd.copyNbt();
        if (nbt.contains("id")) return nbt.getString("id").orElse("");
        if (nbt.contains("ExtraAttributes")) return nbt.getCompound("ExtraAttributes").flatMap(e -> e.getString("id")).orElse("");
        return "";
    }

    public static boolean nameHas(ItemStack s, String... parts) {
        String n = name(s).toLowerCase(Locale.ROOT), id = sbId(s).toLowerCase(Locale.ROOT);
        for (String p : parts) {
            String q = p.toLowerCase(Locale.ROOT);
            if (n.contains(q) || id.contains(q.replace(' ', '_'))) return true;
        }
        return false;
    }

    // ---------------------------------------------------------------- tab list / sidebar / area

    public static List<String> tab() {
        List<String> out = new ArrayList<>();
        MinecraftClient c = mc();
        if (c.getNetworkHandler() == null) return out;
        List<PlayerListEntry> entries;
        try {
            // same order the game draws the tab list in (list order, team, then name)
            entries = ((com.example.macrohub.mixin.PlayerListAccessor) c.inGameHud.getPlayerListHud()).macrohub$entries();
        } catch (Throwable t) {
            entries = new ArrayList<>(c.getNetworkHandler().getPlayerList());
        }
        for (PlayerListEntry e : entries) {
            Text d = e.getDisplayName();
            if (d != null) out.add(strip(d.getString()).trim());
        }
        return out;
    }

    public static List<String> sidebar() {
        List<String> out = new ArrayList<>();
        MinecraftClient c = mc();
        if (c.world == null) return out;
        Scoreboard sb = c.world.getScoreboard();
        ScoreboardObjective obj = sb.getObjectiveForSlot(ScoreboardDisplaySlot.SIDEBAR);
        if (obj == null) return out;
        for (ScoreboardEntry e : sb.getScoreboardEntries(obj)) {
            if (e.hidden()) continue;
            Team t = sb.getScoreHolderTeam(e.owner());
            String line = t != null ? t.getPrefix().getString() + e.owner() + t.getSuffix().getString() : e.owner();
            out.add(strip(line).trim());
        }
        return out;
    }

    /** "Area: X" from the tab list (falls back to the sidebar's ⏣ line). */
    public static String area() {
        for (String l : tab()) {
            String t = l.trim();
            for (String key : new String[]{"Area:", "Island:", "Dungeon:"}) {
                int i = t.indexOf(key);
                if (i >= 0 && i < 4) return islandOf(normIsland(t.substring(i + key.length()).trim()));
            }
        }
        // no Area line in the tab list (Fakepixel can hide it): work it out from the sidebar's location
        String loc = location();
        return loc.isEmpty() ? "" : islandOf(loc);
    }

    private static String normIsland(String a) {
        String l = a.toLowerCase(Locale.ROOT);
        if (l.contains("dwarven")) return "Dwarven Mines";
        if (l.contains("crystal hollows")) return "Crystal Hollows";
        if (l.contains("private island") || l.equals("your island")) return "Private Island";
        if (l.contains("farming island") || l.contains("barn")) return "The Farming Islands";
        if (l.contains("garden")) return "Garden";
        if (l.contains("rift")) return "The Rift";
        if (l.equals("hub") || l.contains("hub")) return "Hub";
        return a;
    }

    private static final String[] MINES = {"royal mines", "cliffside veins", "upper mines", "rampart", "lava springs", "the forge", "forge basin",
            "palace bridge", "royal palace", "divan's gateway", "far reserve", "goblin burrows", "great ice wall", "aristocrat passage", "hanging court",
            "the lift", "the mist", "gateway", "barracks of heroes", "dwarven village", "grand library", "royal quarters", "miner's guild", "dwarven tavern",
            "dwarven base camp", "glacite", "fossil research", "dwarven mines"};
    private static final String[] HOLLOWS = {"jungle", "mithril deposits", "precursor remnants", "goblin holdout", "crystal nucleus", "magma fields",
            "fairy grotto", "khazad", "mines of divan", "lost precursor city", "goblin queen", "dragon's lair", "crystal hollows"};
    private static final String[] FARMING = {"mushroom desert", "oasis", "desert settlement", "desert mountain", "mushroom gorge", "glowing mushroom cave",
            "overgrown mushroom cave", "trapper", "jake's house", "shepherd's keep", "treasure hunter", "the barn", "farming islands"};
    private static final String[] HUB = {"village", "mountain", "forest", "coal mine", "graveyard", "wilderness", "bazaar alley", "auction house", "bank",
            "colosseum", "farm", "ruins", "high level", "fashion shop", "library", "community center", "blacksmith", "fisherman's hut", "flower house",
            "canvas room", "unincorporated", "wizard tower", "tavern", "museum", "hub"};

    /** Island of a sidebar location (subarea). */
    public static String islandOf(String loc) {
        String l = loc.toLowerCase(Locale.ROOT);
        if (l.contains("your island") || l.contains("private island")) return "Private Island";
        if (l.contains("garden") || l.startsWith("plot")) return "Garden";
        if (l.contains("rift") || l.contains("wizard tower") && l.contains("rift")) return "The Rift";
        for (String x : HOLLOWS) if (l.contains(x)) return "Crystal Hollows";
        for (String x : MINES) if (l.contains(x)) return "Dwarven Mines";
        for (String x : FARMING) if (l.contains(x)) return "The Farming Islands";
        for (String x : HUB) if (l.contains(x)) return "Hub";
        return loc;
    }

    /**
     * True when you're on that island - or when the island can't be read at all (so a server that
     * shows things differently never blocks a macro).
     */
    public static boolean inArea(String island) {
        String a = area();
        if (a.isEmpty()) return true;
        String want = normIsland(island);
        return a.equalsIgnoreCase(want) || a.toLowerCase(Locale.ROOT).contains(want.toLowerCase(Locale.ROOT));
    }

    public static String location() {
        for (String l : sidebar()) if (l.contains("⏣") || l.contains("ф")) return l.replace("⏣", "").replace("ф", "").trim();
        return "";
    }

    public static boolean sidebarHas(String s) {
        for (String l : sidebar()) if (l.contains(s)) return true;
        return false;
    }

    // ---------------------------------------------------------------- aiming

    public static float[] angles(Vec3d from, Vec3d to) {
        double dx = to.x - from.x, dy = to.y - from.y, dz = to.z - from.z;
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        float pitch = (float) Math.toDegrees(Math.atan2(-dy, Math.hypot(dx, dz)));
        return new float[]{yaw, MathHelper.clamp(pitch, -90, 90)};
    }

    /** Smoothly turns (V5 camera) to look at a point. */
    public static void aim(ClientPlayerEntity p, Vec3d point, float speed) {
        float[] a = angles(p.getEyePos(), point);
        V5Camera.lookAtAngles(p, p.getYaw() + MathHelper.wrapDegrees(a[0] - p.getYaw()), a[1], speed, null);
    }

    public static void aimAngles(ClientPlayerEntity p, float yaw, float pitch, float speed) {
        V5Camera.lookAtAngles(p, p.getYaw() + MathHelper.wrapDegrees(yaw - p.getYaw()), pitch, speed, null);
    }

    /** How far (degrees) the crosshair is from a point. */
    public static float angleTo(ClientPlayerEntity p, Vec3d point) {
        float[] a = angles(p.getEyePos(), point);
        return Math.abs(MathHelper.wrapDegrees(a[0] - p.getYaw())) + Math.abs(a[1] - p.getPitch());
    }

    public static boolean lookingAt(BlockPos b) {
        return mc().crosshairTarget instanceof BlockHitResult bh && bh.getType() == HitResult.Type.BLOCK && bh.getBlockPos().equals(b);
    }

    public static boolean lookingAt(Entity e) {
        return mc().crosshairTarget instanceof EntityHitResult eh && eh.getEntity() == e;
    }

    public static BlockPos crosshairBlock() {
        return mc().crosshairTarget instanceof BlockHitResult bh && bh.getType() == HitResult.Type.BLOCK ? bh.getBlockPos() : null;
    }

    // ---------------------------------------------------------------- blocks

    public static String blockId(BlockState s) {
        return Registries.BLOCK.getId(s.getBlock()).getPath();
    }

    /** A point on the block you can see from your eyes within reach, or null. */
    public static Vec3d visiblePoint(ClientWorld w, ClientPlayerEntity p, BlockPos b, double reach) {
        Vec3d e = p.getEyePos();
        List<Vec3d> pts = new ArrayList<>();
        pts.add(Vec3d.ofCenter(b));
        for (Direction d : Direction.values()) pts.add(Vec3d.ofCenter(b).add(d.getOffsetX() * 0.45, d.getOffsetY() * 0.45, d.getOffsetZ() * 0.45));
        pts.sort(Comparator.comparingDouble(e::squaredDistanceTo));
        for (Vec3d pt : pts) {
            if (e.distanceTo(pt) > reach) continue;
            BlockHitResult hit = w.raycast(new RaycastContext(e, pt, RaycastContext.ShapeType.OUTLINE, RaycastContext.FluidHandling.NONE, p));
            if (hit.getType() != HitResult.Type.BLOCK || hit.getBlockPos().equals(b)) return pt;
        }
        return null;
    }

    public static List<BlockPos> blocks(ClientWorld w, BlockPos center, int r, int ry, Predicate<BlockState> want) {
        List<BlockPos> out = new ArrayList<>();
        for (BlockPos b : BlockPos.iterate(center.add(-r, -ry, -r), center.add(r, ry, r))) {
            if (want.test(w.getBlockState(b))) out.add(b.toImmutable());
        }
        out.sort(Comparator.comparingDouble(b -> b.getSquaredDistance(center)));
        return out;
    }

    // ---------------------------------------------------------------- entities

    /** The name shown above an entity: its own custom name, or a name tag armor stand just above it. */
    public static String label(Entity e) {
        if (e.hasCustomName() && e.getCustomName() != null) return strip(e.getCustomName().getString());
        return strip(e.getName().getString());
    }

    /** The entity's own name plus the floating name tags (armor stands) above it, e.g. "[Lv70] Glacite Walker 888/888". */
    public static String fullLabel(Entity e) {
        StringBuilder sb = new StringBuilder(label(e));
        ClientWorld w = mc().world;
        if (w != null && !(e instanceof ArmorStandEntity)) {
            for (ArmorStandEntity a : w.getEntitiesByClass(ArmorStandEntity.class, e.getBoundingBox().expand(1, 3, 1), x -> x.hasCustomName())) {
                if (Math.abs(a.getX() - e.getX()) < 1.0 && Math.abs(a.getZ() - e.getZ()) < 1.0 && a.getY() >= e.getY() && a.getY() - e.getY() < e.getHeight() + 2.2) {
                    sb.append(" | ").append(label(a));
                }
            }
        }
        return sb.toString();
    }

    /** Living entities (not you, not armor stands) whose own or floating name contains any of the parts. */
    public static List<LivingEntity> mobs(ClientWorld w, ClientPlayerEntity p, double range, Predicate<LivingEntity> extra, String... names) {
        List<LivingEntity> out = new ArrayList<>();
        Box box = p.getBoundingBox().expand(range);
        List<ArmorStandEntity> tags = w.getEntitiesByClass(ArmorStandEntity.class, box.expand(0, 3, 0), a -> a.hasCustomName());
        for (LivingEntity e : w.getEntitiesByClass(LivingEntity.class, box, x -> x != p && !(x instanceof ArmorStandEntity) && x.isAlive())) {
            if (extra != null && !extra.test(e)) continue;
            if (names.length == 0) {
                out.add(e);
                continue;
            }
            String own = label(e).toLowerCase(Locale.ROOT);
            boolean ok = matches(own, names);
            if (!ok) {
                for (ArmorStandEntity a : tags) {
                    if (Math.abs(a.getX() - e.getX()) < 1.0 && Math.abs(a.getZ() - e.getZ()) < 1.0 && a.getY() >= e.getY() && a.getY() - e.getY() < e.getHeight() + 2.2
                            && matches(label(a).toLowerCase(Locale.ROOT), names)) {
                        ok = true;
                        break;
                    }
                }
            }
            if (ok) out.add(e);
        }
        out.sort(Comparator.comparingDouble(p::squaredDistanceTo));
        return out;
    }

    private static boolean matches(String s, String... names) {
        for (String n : names) if (!n.isBlank() && s.contains(n.toLowerCase(Locale.ROOT).trim())) return true;
        return false;
    }

    public static List<ArmorStandEntity> stands(ClientWorld w, ClientPlayerEntity p, double range, String... names) {
        List<ArmorStandEntity> out = new ArrayList<>();
        for (ArmorStandEntity a : w.getEntitiesByClass(ArmorStandEntity.class, p.getBoundingBox().expand(range), a -> true)) {
            if (names.length == 0 || matches(label(a).toLowerCase(Locale.ROOT), names)) out.add(a);
        }
        out.sort(Comparator.comparingDouble(p::squaredDistanceTo));
        return out;
    }

    public static boolean canSee(ClientPlayerEntity p, Vec3d pt) {
        BlockHitResult hit = mc().world.raycast(new RaycastContext(p.getEyePos(), pt, RaycastContext.ShapeType.COLLIDER, RaycastContext.FluidHandling.NONE, p));
        return hit.getType() == HitResult.Type.MISS || hit.getPos().squaredDistanceTo(pt) < 0.3;
    }

    /** A one-block step right in front of the feet (jump over it). */
    public static boolean needJump(ClientPlayerEntity p) {
        ClientWorld w = mc().world;
        if (w == null || !p.isOnGround()) return false;
        Vec3d look = Vec3d.fromPolar(0, p.getYaw());
        BlockPos front = BlockPos.ofFloored(p.getX() + look.x * 0.8, p.getY() + 0.5, p.getZ() + look.z * 0.8);
        return !w.getBlockState(front).getCollisionShape(w, front).isEmpty()
                && w.getBlockState(front.up()).getCollisionShape(w, front.up()).isEmpty()
                && w.getBlockState(front.up(2)).getCollisionShape(w, front.up(2)).isEmpty();
    }

    /** Walk toward a point with WASD (no pathfinding) and turn smoothly toward it. */
    public static void walkStraight(MinecraftClient c, ClientPlayerEntity p, Vec3d to, boolean sprint) {
        float yaw = angles(p.getEyePos(), to)[0];
        com.example.ghostbot.Keys.move(c, p, yaw, sprint, needJump(p));
    }

    // ---------------------------------------------------------------- hotbar / clicks

    /** Hotbar slot (0-8) of an item whose name or id contains any part, or -1. */
    public static int hotbar(ClientPlayerEntity p, String... parts) {
        for (int i = 0; i < 9; i++) if (nameHas(p.getInventory().getStack(i), parts)) return i;
        return -1;
    }

    /** Selects the item if it's in the hotbar; true if it's now held. */
    public static boolean hold(ClientPlayerEntity p, String... parts) {
        int s = hotbar(p, parts);
        if (s < 0) return false;
        if (p.getInventory().getSelectedSlot() != s) p.getInventory().setSelectedSlot(s);
        return true;
    }

    public static boolean holding(ClientPlayerEntity p, String... parts) {
        return nameHas(p.getMainHandStack(), parts);
    }

    public static void rightClick(MinecraftClient c) {
        if (c.player == null || c.interactionManager == null) return;
        if (c.crosshairTarget instanceof EntityHitResult eh) {
            c.interactionManager.interactEntity(c.player, eh.getEntity(), Hand.MAIN_HAND);
        } else if (c.crosshairTarget instanceof BlockHitResult bh && bh.getType() == HitResult.Type.BLOCK) {
            if (!c.interactionManager.interactBlock(c.player, Hand.MAIN_HAND, bh).isAccepted()) c.interactionManager.interactItem(c.player, Hand.MAIN_HAND);
        } else {
            c.interactionManager.interactItem(c.player, Hand.MAIN_HAND);
        }
        c.player.swingHand(Hand.MAIN_HAND);
    }

    /** Uses the held item without interacting with what you're looking at (abilities, rods). */
    public static void useItem(MinecraftClient c) {
        if (c.player == null || c.interactionManager == null) return;
        c.interactionManager.interactItem(c.player, Hand.MAIN_HAND);
        c.player.swingHand(Hand.MAIN_HAND);
    }

    public static void leftClick(MinecraftClient c) {
        if (c.player == null || c.interactionManager == null) return;
        if (c.crosshairTarget instanceof EntityHitResult eh) c.interactionManager.attackEntity(c.player, eh.getEntity());
        else if (c.crosshairTarget instanceof BlockHitResult bh && bh.getType() == HitResult.Type.BLOCK) c.interactionManager.attackBlock(bh.getBlockPos(), bh.getSide());
        c.player.swingHand(Hand.MAIN_HAND);
    }

    public static void attack(MinecraftClient c, Entity e) {
        if (c.player == null || c.interactionManager == null) return;
        c.interactionManager.attackEntity(c.player, e);
        c.player.swingHand(Hand.MAIN_HAND);
    }

    public static void command(String cmd) {
        ClientPlayerEntity p = mc().player;
        if (p != null) p.networkHandler.sendChatCommand(cmd.startsWith("/") ? cmd.substring(1) : cmd);
    }

    public static void chat(String msg) {
        ClientPlayerEntity p = mc().player;
        if (p != null) p.networkHandler.sendChatMessage(msg);
    }

    // ---------------------------------------------------------------- menus

    public static HandledScreen<?> menu() {
        return mc().currentScreen instanceof HandledScreen<?> hs ? hs : null;
    }

    public static String menuTitle() {
        HandledScreen<?> hs = menu();
        return hs == null ? "" : strip(hs.getTitle().getString());
    }

    /** The menu's own slots (not your inventory). */
    public static int menuSize() {
        HandledScreen<?> hs = menu();
        if (hs == null) return 0;
        return Math.max(0, hs.getScreenHandler().slots.size() - 36);
    }

    public static ItemStack slot(int i) {
        HandledScreen<?> hs = menu();
        if (hs == null) return ItemStack.EMPTY;
        ScreenHandler h = hs.getScreenHandler();
        return i >= 0 && i < h.slots.size() ? h.getSlot(i).getStack() : ItemStack.EMPTY;
    }

    /** First slot (menu part only unless all) whose item name contains the text, or -1. */
    public static int findSlot(String namepart, boolean all) {
        HandledScreen<?> hs = menu();
        if (hs == null) return -1;
        int n = all ? hs.getScreenHandler().slots.size() : menuSize();
        String q = namepart.toLowerCase(Locale.ROOT);
        for (int i = 0; i < n; i++) if (name(slot(i)).toLowerCase(Locale.ROOT).contains(q)) return i;
        return -1;
    }

    public static boolean click(int slot, int button, SlotActionType type) {
        MinecraftClient c = mc();
        HandledScreen<?> hs = menu();
        if (hs == null || c.player == null || c.interactionManager == null) return false;
        ScreenHandler h = hs.getScreenHandler();
        if (slot < 0 || slot >= h.slots.size()) return false;
        c.interactionManager.clickSlot(h.syncId, slot, button, type, c.player);
        return true;
    }

    public static boolean click(int slot) {
        return click(slot, 0, SlotActionType.PICKUP);
    }

    public static boolean middleClick(int slot) {
        return click(slot, 2, SlotActionType.CLONE);
    }

    public static boolean shiftClick(int slot) {
        return click(slot, 0, SlotActionType.QUICK_MOVE);
    }

    public static void closeMenu() {
        ClientPlayerEntity p = mc().player;
        if (p != null && mc().currentScreen instanceof HandledScreen<?>) p.closeHandledScreen();
    }

    /** Player inventory index (0-35) → slot id in the open menu. */
    public static int invToMenuSlot(int inv) {
        int base = menuSize();
        return inv < 9 ? base + 27 + inv : base + inv - 9;
    }

    /** "1,234.5" → 1234.5 */
    public static double num(String s) {
        try {
            return Double.parseDouble(s.replace(",", "").trim());
        } catch (Exception e) {
            return Double.NaN;
        }
    }

    // ---------------------------------------------------------------- signs

    /** True while a sign editor is open. */
    public static boolean signOpen() {
        return mc().currentScreen instanceof net.minecraft.client.gui.screen.ingame.AbstractSignEditScreen;
    }

    /** Writes text on a sign line (0-3) of the open sign editor and closes it (which sends it). */
    public static boolean writeSign(int line, String text) {
        if (!(mc().currentScreen instanceof net.minecraft.client.gui.screen.ingame.AbstractSignEditScreen sc)) return false;
        String[] m = ((com.example.macrohub.mixin.SignScreenAccessor) sc).macrohub$messages();
        m[line] = text;
        sc.close();
        return true;
    }

    /** First empty slot count in the main inventory (0-35). */
    public static int freeSlots(ClientPlayerEntity p) {
        int n = 0;
        for (int i = 0; i < 36; i++) if (p.getInventory().getStack(i).isEmpty()) n++;
        return n;
    }

    /** Line after a header in the tab list ("Visitors:", "Pests:"...), until a blank line. */
    public static List<String> tabSection(String header, int max) {
        List<String> t = tab(), out = new ArrayList<>();
        int start = -1;
        for (int i = 0; i < t.size(); i++) if (t.get(i).contains(header)) {
            start = i;
            break;
        }
        if (start < 0) return out;
        for (int i = start + 1; i < t.size() && out.size() < max; i++) {
            String x = t.get(i).trim();
            if (x.isEmpty()) break;
            out.add(x);
        }
        return out;
    }

    /**
     * A real player (not a mob that uses a player model, like Goblins, Glacite Walkers and Treasure
     * Hoarders): a v4 UUID that's in the tab list.
     */
    public static boolean realPlayer(Entity e) {
        if (!(e instanceof net.minecraft.entity.player.PlayerEntity)) return false;
        if (e == mc().player) return true;
        // Fakepixel's player-model mobs have a blank name (and are even in the tab list, as blank lines)
        // (the name can be only colour codes, e.g. "§r", which still shows as nothing)
        // ...or an invisible private-use character (Glacite Walkers are named U+E000): a real player's
        // name is always 1-16 letters, digits or underscores
        String n = strip(e.getName().getString());
        if (n == null || !n.matches("[A-Za-z0-9_]{1,16}")) return false;
        if (e.getUuid().version() != 4) return false;
        return mc().getNetworkHandler() == null || mc().getNetworkHandler().getPlayerListEntry(e.getUuid()) != null;
    }
}
