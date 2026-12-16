package com.example.macrohub.v5;

import com.example.macrohub.MH;
import com.example.macrohub.MacroBase;
import com.example.macrohub.PacketHooks;
import com.example.macrohub.Setting;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.minecraft.block.BlockState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ChatScreen;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.Entity;
import net.minecraft.entity.decoration.ArmorStandEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.network.packet.c2s.play.ClickSlotC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerInteractBlockC2SPacket;
import net.minecraft.registry.Registries;
import net.minecraft.text.ClickEvent;
import net.minecraft.text.Text;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The small V5 helpers (each one its own toggle in the hub). Ported from V5's modules/other, rift
 * and foraging folders (https://github.com/V5-Client/V5, GPL-3.0).
 */
public final class SmallHelpers {

    private SmallHelpers() {
    }

    /** Base for helpers that only watch menus / clicks and run next to any macro. */
    abstract static class Helper extends MacroBase {
        Helper(String id, String name, String cat, String desc) {
            super(id, name, cat, desc);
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
        protected void addSettings(List<Setting> s) {
        }
    }

    // ------------------------------------------------------------------ Auto Harp
    public static class AutoHarp extends Helper {
        private final boolean[] clicked = new boolean[7];
        private final int[] delay = new int[7];

        public AutoHarp() {
            super("v5harp", "Auto Harp", "Foraging", "V5's Auto Harp: plays Melody's Harp songs for you (open the harp, it clicks the notes).");
        }

        @Override
        protected void addSettings(List<Setting> s) {
            s.add(number("delay", "Delay", "Wait between repeated notes", 0, 500, 50, " ms", 150));
        }

        @Override
        protected void onStart(MinecraftClient c) {
            java.util.Arrays.fill(clicked, false);
            java.util.Arrays.fill(delay, 0);
        }

        @Override
        protected void onTick(MinecraftClient c, ClientPlayerEntity p, ClientWorld w) {
            if (!MH.menuTitle().contains("Harp")) return;
            for (int n = 0; n < 7; n++) {
                int slot = 37 + n;
                if (delay[n] > 0) delay[n]--;
                String item = Registries.ITEM.getId(MH.slot(slot).getItem()).getPath();
                if (MH.slot(slot).isEmpty() || item.contains("terracotta")) {
                    clicked[n] = false;
                    delay[n] = 0;
                }
                if (!item.contains("quartz") || clicked[n] || delay[n] != 0) continue;
                String below = Registries.ITEM.getId(MH.slot(slot - 9).getItem()).getPath();
                if (below.contains("wool")) delay[n] = Math.round(i("delay") / 50f);
                else clicked[n] = true;
                MH.middleClick(slot);
            }
        }
    }

    // ------------------------------------------------------------------ Auto Fusion Repeat
    public static class AutoFusionRepeat extends Helper {
        private long last = 0;

        public AutoFusionRepeat() {
            super("v5fusion", "Auto Fusion Repeat", "Other", "V5's Auto Fusion Repeat: clicks Repeat Previous Fusion, then Fusion, as soon as each shows up.");
        }

        @Override
        protected void onTick(MinecraftClient c, ClientPlayerEntity p, ClientWorld w) {
            if (MH.menu() == null || nowMs - last < 150) return;
            int s = MH.findSlot("Repeat Previous Fusion", false);
            if (s < 0) s = exact("Fusion");
            if (s >= 0 && MH.click(s)) last = nowMs;
        }

        static int exact(String n) {
            for (int i = 0; i < MH.menuSize(); i++) if (MH.name(MH.slot(i)).equals(n)) return i;
            return -1;
        }
    }

    // ------------------------------------------------------------------ Auction Helper
    public static class AuctionHelper extends Helper {
        private boolean selecting = false;
        private long lastConfirm = 0, last = 0;

        public AuctionHelper() {
            super("v5auction", "Auction Helper", "Other", "V5's Auction Helper: sets BIN auctions to 2 days and confirms them for you.");
        }

        @Override
        protected void addSettings(List<Setting> s) {
            s.add(toggle("twoDay", "Auto 2 Day", "Change the duration from 6 hours to 2 days", true));
            s.add(toggle("quick", "Quick Create", "Confirm the BIN auction straight away", true));
        }

        @Override
        protected void onTick(MinecraftClient c, ClientPlayerEntity p, ClientWorld w) {
            String gui = MH.menuTitle();
            if (gui.isEmpty() || nowMs - last < 200) return;
            if (b("twoDay")) {
                int s;
                if (gui.equals("Create BIN Auction") && (s = MH.findSlot("Duration: 6 Hours", false)) >= 0) {
                    MH.click(s);
                    selecting = true;
                    last = nowMs;
                    return;
                } else if (selecting && (s = MH.findSlot("2 Days", false)) >= 0) {
                    MH.click(s);
                    selecting = false;
                    last = nowMs;
                    return;
                }
            }
            if (!b("quick")) return;
            int s;
            if (gui.equals("Confirm BIN Auction") && (s = MH.findSlot("Confirm BIN Auction", false)) >= 0) {
                MH.click(s);
                lastConfirm = last = nowMs;
            } else if (gui.equals("BIN Auction View") && nowMs - lastConfirm < 1000 && (s = MH.findSlot("Go Back", false)) >= 0) {
                MH.click(s);
                last = nowMs;
            }
        }
    }

    // ------------------------------------------------------------------ Auto Conversation
    public static class AutoConversation extends Helper {
        public AutoConversation() {
            super("v5convo", "Auto Conversation", "Other", "V5's Auto Conversation: clicks NPC dialogue options for you.");
            ClientReceiveMessageEvents.GAME.register((msg, overlay) -> {
                if (!on || overlay) return;
                String plain = MH.strip(msg.getString()).trim();
                if (!plain.startsWith("[NPC]") && !plain.startsWith("Select an option:")) return;
                List<String> cmds = new ArrayList<>();
                collect(msg, cmds);
                if (cmds.isEmpty() || (cmds.size() > 1 && !b("first"))) return;
                String cmd = cmds.get(0);
                MinecraftClient.getInstance().send(() -> MH.command(cmd));
            });
        }

        private static void collect(Text t, List<String> out) {
            if (t.getStyle() != null && t.getStyle().getClickEvent() instanceof ClickEvent.RunCommand rc) out.add(rc.command());
            for (Text s : t.getSiblings()) collect(s, out);
        }

        @Override
        protected void addSettings(List<Setting> s) {
            s.add(toggle("first", "Select first option", "If there are several options, pick the first", true));
        }

        @Override
        protected void onTick(MinecraftClient c, ClientPlayerEntity p, ClientWorld w) {
        }
    }

    // ------------------------------------------------------------------ Hunting Helpers
    public static class HuntingHelper extends Helper {
        private boolean reeled = false;

        public HuntingHelper() {
            super("v5hunting", "Hunting Helper", "Foraging", "V5's Hunting Helpers: auto-reels your Lasso when REEL appears.");
        }

        @Override
        protected void onTick(MinecraftClient c, ClientPlayerEntity p, ClientWorld w) {
            boolean reel = false;
            if (MH.holding(p, "Lasso")) {
                for (Entity e : w.getEntities()) {
                    if (e instanceof ArmorStandEntity && MH.label(e).equals("REEL") && e.squaredDistanceTo(p) < 64 * 64) {
                        reel = true;
                        break;
                    }
                }
            }
            if (!reel) {
                reeled = false;
                return;
            }
            if (reeled || c.currentScreen != null) return;
            MH.useItem(c);
            reeled = true;
        }
    }

    // ------------------------------------------------------------------ Left-click etherwarp
    public static class LeftClickEtherwarp extends Helper {
        private boolean wasDown = false;
        private long clickStart = Long.MAX_VALUE;

        public LeftClickEtherwarp() {
            super("v5leftether", "Left-click Etherwarp", "Other", "V5's Leftclick Etherwarp: left click with an Aspect of the Void/End to etherwarp.");
        }

        private static boolean aspect(ClientPlayerEntity p) {
            return MH.holding(p, "Aspect of the Void", "Aspect of the End");
        }

        @Override
        protected void onStop(MinecraftClient c) {
            clickStart = Long.MAX_VALUE;
        }

        @Override
        protected void onTick(MinecraftClient c, ClientPlayerEntity p, ClientWorld w) {
            if (c.currentScreen != null) return;
            boolean down = GLFW.glfwGetMouseButton(c.getWindow().getHandle(), GLFW.GLFW_MOUSE_BUTTON_LEFT) == GLFW.GLFW_PRESS;
            if (down && !wasDown && aspect(p)) {
                c.options.sneakKey.setPressed(true);
                clickStart = nowMs;
            }
            wasDown = down;
            if (nowMs - clickStart > 50) {
                if (aspect(p)) MH.useItem(c);
                c.options.sneakKey.setPressed(false);
                clickStart = Long.MAX_VALUE;
            }
        }
    }

    // ------------------------------------------------------------------ Cancel Interact
    public static class CancelInteract extends Helper {
        private static final Set<String> ALLOWED = Set.of("lever", "chest", "trapped_chest");

        public CancelInteract() {
            super("v5cancelinteract", "Cancel Interact", "Other", "V5's Cancel Interact: with an Ender Pearl in hand, right-clicking a block throws the pearl instead of using the block.");
            PacketHooks.SEND.add(pk -> {
                if (!on || !(pk instanceof PlayerInteractBlockC2SPacket ib)) return false;
                ClientPlayerEntity p = MinecraftClient.getInstance().player;
                if (p == null || !p.getMainHandStack().isOf(Items.ENDER_PEARL)) return false;
                BlockState s = MinecraftClient.getInstance().world.getBlockState(ib.getBlockHitResult().getBlockPos());
                String id = Registries.BLOCK.getId(s.getBlock()).getPath();
                return !s.isAir() && !ALLOWED.contains(id) && !id.endsWith("_button");
            });
        }

        @Override
        protected void onTick(MinecraftClient c, ClientPlayerEntity p, ClientWorld w) {
        }
    }

    // ------------------------------------------------------------------ Inventory Walk
    public static class InventoryWalk extends Helper {
        private long clickedAt = 0;

        public InventoryWalk() {
            super("v5invwalk", "Inventory Walk", "Other", "V5's Inventory Walk: keep walking while a menu is open (pauses briefly when you click a slot). Use at your own risk.");
            PacketHooks.SEND.add(pk -> {
                if (on && pk instanceof ClickSlotC2SPacket) {
                    clickedAt = System.currentTimeMillis();
                    release(MinecraftClient.getInstance());
                }
                return false;
            });
        }

        private static KeyBinding[] keys(MinecraftClient c) {
            return new KeyBinding[]{c.options.forwardKey, c.options.leftKey, c.options.rightKey, c.options.backKey, c.options.jumpKey, c.options.sprintKey, c.options.sneakKey};
        }

        private static void release(MinecraftClient c) {
            for (KeyBinding k : keys(c)) k.setPressed(false);
        }

        @Override
        protected void onStop(MinecraftClient c) {
            release(c);
        }

        @Override
        protected void onTick(MinecraftClient c, ClientPlayerEntity p, ClientWorld w) {
            if (!(c.currentScreen instanceof HandledScreen<?> hs)) return;
            if (hs.getFocused() instanceof TextFieldWidget) return;
            if (nowMs - clickedAt < 350) return;
            long win = c.getWindow().getHandle();
            for (KeyBinding k : keys(c)) {
                int code = KeyBindingHelper.getBoundKeyOf(k).getCode();
                k.setPressed(code > 0 && GLFW.glfwGetKey(win, code) == GLFW.GLFW_PRESS);
            }
        }
    }

    // ------------------------------------------------------------------ Rift: Agaricus Cap
    public static class AgaricusCap extends Helper {
        private long ready = 0;

        public AgaricusCap() {
            super("v5agaricus", "Agaricus Cap Triggerbot", "Rift", "V5's Agaricus Cap Triggerbot: clicks Agaricus Caps (red mushrooms) you look at while holding a Wand of Farming.");
        }

        @Override
        protected void onTick(MinecraftClient c, ClientPlayerEntity p, ClientWorld w) {
            if (nowMs < ready || c.currentScreen != null || !MH.holding(p, "Wand of Farming")) return;
            BlockPos b = MH.crosshairBlock();
            if (b == null || !Registries.BLOCK.getId(w.getBlockState(b).getBlock()).getPath().equals("red_mushroom")) return;
            MH.leftClick(c);
            ready = nowMs + 1000;
        }
    }

    // ------------------------------------------------------------------ Rift: Kloon hacking
    public static class KloonHacking extends Helper {
        private static final Object[][] TERMINALS = {{"RED", -69, 65, -63}, {"ORANGE", -44, 71, -62}, {"YELLOW", -39, 71, -95}, {"GREEN", -62, 71, -83},
                {"AQUA", -33, 70, -134.5}, {"BLUE", -66.5, 72, -119}, {"PURPLE", -89, 73, -115}, {"PINK", -110, 73, -107}};
        private final Set<Integer> done = new HashSet<>();
        private long lastColor = 0;

        public KloonHacking() {
            super("v5kloon", "Kloon Hacking", "Rift", "V5's Kloon Hacking Macro: solves the Rift hacking rows and picks the terminal's color.");
        }

        @Override
        protected void onTick(MinecraftClient c, ClientPlayerEntity p, ClientWorld w) {
            String gui = MH.menuTitle();
            if (gui.isEmpty()) {
                done.clear();
                return;
            }
            if (gui.equals("Hacking") || gui.equals("Hacking (As seen on CSI)")) {
                for (int row = 0; row < 5; row++) {
                    ItemStack want = MH.slot(2 + row);
                    int slot = 11 + 10 * row;
                    if (want.isEmpty() || MH.slot(slot).getCount() != want.getCount()) {
                        done.remove(row);
                        continue;
                    }
                    if (!done.contains(row) && MH.middleClick(slot)) done.add(row);
                }
                return;
            }
            if (!gui.equals("Hacked Terminal Color Picker") || nowMs - lastColor < 500) return;
            for (Object[] t : TERMINALS) {
                double x = ((Number) t[1]).doubleValue(), y = ((Number) t[2]).doubleValue(), z = ((Number) t[3]).doubleValue();
                if (p.getEntityPos().distanceTo(new Vec3d(x, y, z)) >= 8) continue;
                for (int i = 0; i < MH.menuSize(); i++) {
                    if (MH.loreText(MH.slot(i)).contains((String) t[0])) {
                        if (MH.click(i)) lastColor = nowMs;
                        return;
                    }
                }
            }
        }
    }

    // ------------------------------------------------------------------ Rift: Scribe nuker
    public static class ScribeNuker extends MacroBase {
        private final Map<BlockPos, Long> retry = new HashMap<>();

        public ScribeNuker() {
            super("v5scribe", "Scribe Nuker", "Rift", "V5's Scribe Nuker: snaps your view to nearby coal blocks (the Scribe's) one after another. Hold left click yourself.");
        }

        @Override
        protected void addSettings(List<Setting> s) {
        }

        @Override
        protected void onStart(MinecraftClient c) {
            retry.clear();
        }

        @Override
        protected void onTick(MinecraftClient c, ClientPlayerEntity p, ClientWorld w) {
            retry.values().removeIf(t -> t <= nowMs);
            int r = 12;
            BlockPos me = p.getBlockPos();
            Vec3d eye = p.getEyePos();
            BlockPos best = null;
            Vec3d bestPt = null;
            double closest = r * r;
            int minY = Math.max(me.getY() - r, 67), maxY = Math.min(me.getY() + r, 73);
            for (int y = minY; y <= maxY; y++) {
                for (int x = me.getX() - r; x <= me.getX() + r; x++) {
                    for (int z = me.getZ() - r; z <= me.getZ() + r; z++) {
                        BlockPos b = new BlockPos(x, y, z);
                        if (!w.getBlockState(b).isOf(net.minecraft.block.Blocks.COAL_BLOCK)) continue;
                        if (y == 69 && x >= 18 && x <= 27 && z >= -50 && z <= -48) continue;
                        double d = Vec3d.ofCenter(b).squaredDistanceTo(eye);
                        if (d >= closest || retry.containsKey(b)) continue;
                        Vec3d pt = MH.visiblePoint(w, p, b, r);
                        if (pt == null) continue;
                        closest = d;
                        best = b;
                        bestPt = pt;
                    }
                }
            }
            status = best == null ? "No coal in range" : "Looking at coal";
            if (best == null) return;
            float[] a = MH.angles(eye, bestPt);
            com.example.macrohub.Failsafe.botTurned(net.minecraft.util.math.MathHelper.wrapDegrees(a[0] - p.getYaw()), a[1] - p.getPitch());
            p.setYaw(a[0]);
            p.setPitch(a[1]);
            retry.put(best, nowMs + 1000);
        }
    }
}
