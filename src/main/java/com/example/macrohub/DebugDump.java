package com.example.macrohub;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.network.PlayerListEntry;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.decoration.ArmorStandEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.text.Text;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * /macrohub debug: writes everything the macros read (tab list, scoreboard, nearby mobs, open menu,
 * running macros) to latest.log and config/macrohub-debug.txt. It dumps right away and again 5
 * seconds later, so you can open a menu (e.g. the Emissary's) for the second dump.
 */
public final class DebugDump {

    private static final Logger LOG = LoggerFactory.getLogger("MacroHub debug");
    private static long second = 0;

    private DebugDump() {
    }

    public static void request(MinecraftClient c) {
        second = System.currentTimeMillis() + 5000;
        c.send(() -> dump(c, 1));
        Hub.say(c, "Debug dump 1 written. Open a menu now if you want it in dump 2 (in 5 s).");
    }

    public static void tick(MinecraftClient c) {
        if (second > 0 && System.currentTimeMillis() >= second) {
            second = 0;
            dump(c, 2);
            Hub.say(c, "Debug dump 2 written. Send me logs/latest.log (or config/macrohub-debug.txt).");
        }
    }

    private static String raw(Text t) {
        return t == null ? "null" : t.getString().replace('§', '&');
    }

    private static void dump(MinecraftClient c, int n) {
        ClientPlayerEntity p = c.player;
        if (p == null || c.world == null) return;
        List<String> o = new ArrayList<>();
        o.add("===== Macro Hub debug dump " + n + " - " + LocalDateTime.now() + " =====");
        o.add("server: " + (c.getCurrentServerEntry() == null ? "?" : c.getCurrentServerEntry().address));
        o.add(String.format(Locale.ROOT, "player: %.2f %.2f %.2f yaw %.1f pitch %.1f  slot %d  held '%s'", p.getX(), p.getY(), p.getZ(), p.getYaw(),
                p.getPitch(), p.getInventory().getSelectedSlot() + 1, MH.name(p.getMainHandStack())));
        StringBuilder hb = new StringBuilder("hotbar:");
        for (int i = 0; i < 9; i++) hb.append(" ").append(i + 1).append("='").append(MH.name(p.getInventory().getStack(i))).append("'");
        o.add(hb.toString());
        o.add("area() = '" + MH.area() + "'   location() = '" + MH.location() + "'   islandOf(location) = '" + MH.islandOf(MH.location()) + "'");

        o.add("--- macros");
        for (Macro m : Hub.MACROS) if (m.running()) o.add("RUNNING " + m.name + ": " + m.status());

        o.add("--- tab list (draw order): stripped | raw");
        List<PlayerListEntry> entries;
        try {
            entries = ((com.example.macrohub.mixin.PlayerListAccessor) c.inGameHud.getPlayerListHud()).macrohub$entries();
        } catch (Throwable t) {
            entries = new ArrayList<>(c.getNetworkHandler().getPlayerList());
        }
        int i = 0;
        for (PlayerListEntry e : entries) {
            Text d = e.getDisplayName();
            o.add(String.format(Locale.ROOT, "%3d | %s | %s", i++, d == null ? "(no display name)" : MH.strip(d.getString()), raw(d)));
        }

        o.add("--- scoreboard sidebar");
        for (String s : MH.sidebar()) o.add("  " + s);

        o.add("--- entities within 20 blocks (nearest first)");
        List<Entity> near = new ArrayList<>();
        for (Entity e : c.world.getEntities()) if (e != p && e.squaredDistanceTo(p) < 400) near.add(e);
        near.sort(Comparator.comparingDouble(e -> e.squaredDistanceTo(p)));
        int count = 0;
        for (Entity e : near) {
            if (count++ >= 80) {
                o.add("  ... " + (near.size() - 80) + " more");
                break;
            }
            String tag = "";
            if (!(e instanceof ArmorStandEntity)) {
                for (Entity a : near) {
                    if (a instanceof ArmorStandEntity && a.hasCustomName() && Math.abs(a.getX() - e.getX()) < 1 && Math.abs(a.getZ() - e.getZ()) < 1
                            && a.getY() >= e.getY() && a.getY() - e.getY() < e.getHeight() + 2.2) {
                        tag += (tag.isEmpty() ? "" : " / ") + MH.label(a);
                    }
                }
            }
            String hp = e instanceof LivingEntity le ? String.format(Locale.ROOT, " hp %.0f/%.0f", le.getHealth(), le.getMaxHealth()) : "";
            boolean listed = c.getNetworkHandler().getPlayerListEntry(e.getUuid()) != null;
            o.add(String.format(Locale.ROOT, "  %.1fm %s [%s] name='%s' custom='%s' tag='%s' uuidV%d tabListed=%b realPlayer=%b invisible=%b size %.2fx%.2f%s at %.1f %.1f %.1f",
                    Math.sqrt(e.squaredDistanceTo(p)), e.getClass().getSimpleName(), Registries.ENTITY_TYPE.getId(e.getType()).getPath(),
                    MH.strip(e.getName().getString()), e.hasCustomName() ? raw(e.getCustomName()) : "", tag, e.getUuid().version(), listed,
                    MH.realPlayer(e), e.isInvisible(), e.getWidth(), e.getHeight(), hp, e.getX(), e.getY(), e.getZ()));
        }

        o.add("--- crosshair: " + (c.crosshairTarget == null ? "none" : c.crosshairTarget.getType()
                + (c.crosshairTarget instanceof net.minecraft.util.hit.EntityHitResult eh ? " entity " + MH.label(eh.getEntity()) : "")
                + (MH.crosshairBlock() != null ? " block " + MH.blockId(c.world.getBlockState(MH.crosshairBlock())) + " at " + MH.crosshairBlock().toShortString() : ""))
                + "   left click held: " + c.options.attackKey.isPressed());
        o.add("--- precision particles accepted by the miner so far: " + BlockMiner.precisionSeen);
        o.add("--- recent single particles (type, position):");
        for (String l : PacketHooks.RECENT_POINTS) o.add("  " + l);
        o.add("--- nuker block list: " + HubConfig.str("v5nuker.blocks", ""));
        java.util.Map<String, Integer> blocks = new java.util.TreeMap<>();
        for (net.minecraft.util.math.BlockPos b : net.minecraft.util.math.BlockPos.iterate(p.getBlockPos().add(-5, -5, -5), p.getBlockPos().add(5, 5, 5))) {
            if (!c.world.getBlockState(b).isAir()) blocks.merge(MH.blockId(c.world.getBlockState(b)), 1, Integer::sum);
        }
        o.add("--- blocks within 5: " + blocks);

        o.add("--- open menu: " + (MH.menu() == null ? "none (screen " + (c.currentScreen == null ? "none" : c.currentScreen.getClass().getSimpleName()) + ")"
                : "'" + MH.menuTitle() + "'"));
        if (MH.menu() != null) {
            ScreenHandler h = MH.menu().getScreenHandler();
            for (int s = 0; s < h.slots.size(); s++) {
                ItemStack st = h.getSlot(s).getStack();
                if (st.isEmpty()) continue;
                o.add(String.format(Locale.ROOT, "  slot %d: %s x%d '%s'", s, Registries.ITEM.getId(st.getItem()).getPath(), st.getCount(), MH.name(st)));
                for (String l : MH.lore(st)) o.add("      | " + l);
            }
        }
        o.add("===== end of dump " + n + " =====");

        for (String l : o) LOG.info(l);
        try {
            Path f = FabricLoader.getInstance().getConfigDir().resolve("macrohub-debug.txt");
            Files.write(f, o, StandardCharsets.UTF_8, n == 1 ? new java.nio.file.OpenOption[]{} : new java.nio.file.OpenOption[]{java.nio.file.StandardOpenOption.APPEND});
        } catch (Exception ex) {
            LOG.warn("couldn't write macrohub-debug.txt", ex);
        }
    }
}
