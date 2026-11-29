package com.babbur.waypointer.location;

import com.babbur.waypointer.Waypointer;
import com.babbur.waypointer.core.Zone;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.Component;
import net.minecraft.util.StringUtil;

import java.util.Objects;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fallback zone source that reads the Skyblock scoreboard sidebar.
 *
 * Skyblock's sidebar reliably contains one line formatted like {@code "⏣ Dwarven Mines"}
 * while the player is on a Skyblock server -- and goes missing on other Hypixel game modes.
 * That's enough to detect both the map AND whether we're on Skyblock at all.
 *
 * We poll at 10 Hz (every 2 ticks) which is plenty: zone changes aren't time-critical
 * for rendering, and the sidebar updates slower than that anyway.
 */
public final class ScoreboardZoneResolver implements ZoneSource {

    /**
     * Skyblock prefixes every location line with the ⏣ symbol. Capture everything after it
     * up to whitespace-comma (because the scoreboard sometimes appends " , (Coords)").
     */
    private static final Pattern LOCATION_LINE = Pattern.compile(
            "(?m)⏣[\\t ]*([^,\\r\\n]+?)[\\t ]*(?:,|$)");

    private static final int POLL_INTERVAL_TICKS = 2;

    private Consumer<Zone> listener;
    private Zone lastEmitted;
    private int tickCounter = 0;
    /** 1.21.10 / Fakepixel port: the island we're on, kept while unknown area names show up. */
    private Zone lastIsland;
    private ClientLevel lastLevel;

    /** Matches the tab list's "Area: Dwarven Mines" (or "Dungeon: Catacombs") widget line. */
    private static final Pattern TAB_AREA = Pattern.compile("^\\s*(?:Area|Dungeon)\\s*:\\s*(.+?)\\s*$");

    @Override
    public void register(Consumer<Zone> listener) {
        this.listener = listener;
        ClientTickEvents.END_CLIENT_TICK.register(this::onTick);
    }

    private void onTick(Minecraft mc) {
        if (++tickCounter < POLL_INTERVAL_TICKS) return;
        tickCounter = 0;

        Zone z = detect(mc);
        if (!Objects.equals(z, lastEmitted)) {
            lastEmitted = z;
            Waypointer.LOGGER.debug("Scoreboard zone resolved to {}", z);
            if (listener != null) listener.accept(z);
        }
    }

    private Zone detect(Minecraft mc) {
        if (mc == null || mc.level == null || mc.player == null) return null;
        if (mc.level != lastLevel) {                    // a new world: you may have changed islands
            lastLevel = mc.level;
            lastIsland = null;
        }
        Zone sidebar = resolveSidebarText(SidebarTexts.collectColorStripped(mc));
        // a known island (area names map to their island), dungeon floor or mineshaft layout
        if (sidebar != null && Zone.isKnown(sidebar)) {
            if (!sidebar.id().startsWith("dungeon")) lastIsland = sidebar;
            return sidebar;
        }
        // the island from the tab list's "Area:" line, when the server has one
        Zone tab = tabListIsland(mc);
        if (tab != null && Zone.isKnown(tab)) {
            lastIsland = tab;
            return tab;
        }
        // an area name we don't know: stay on the island we were already on (same world)
        if (lastIsland != null) return lastIsland;
        return sidebar != null ? sidebar : tab;
    }

    private static Zone tabListIsland(Minecraft mc) {
        ClientPacketListener connection = mc.getConnection();
        if (connection == null) return null;
        for (PlayerInfo info : connection.getListedOnlinePlayers()) {
            Component name = info.getTabListDisplayName();
            if (name == null) continue;
            String text = StringUtil.stripColor(name.getString());
            Matcher m = TAB_AREA.matcher(text);
            if (m.find()) return Zone.resolveFromDisplayName(m.group(1));
        }
        return null;
    }

    static Zone resolveSidebarText(String blob) {
        if (blob == null || blob.isBlank()) return null;
        // Specific mineshaft variants need scoreboard data because the Hypixel
        // location id does not identify their layouts. Dwarven surface areas use
        // the broad mining_3 location and resolve to dwarven_mines below.
        Zone mineshaftType = Zone.tryResolveMineshaftTypeFromSidebarBlob(blob);
        if (mineshaftType != null) return mineshaftType;
        Zone mineshaftArea = Zone.tryResolveDwarvenSubAreaFromSidebarBlob(blob);
        if (mineshaftArea != null) return mineshaftArea;
        Zone catacombsFloor = CatacombsFloorRefiner.tryResolveFromSidebarBlob(blob);
        if (catacombsFloor != null) return catacombsFloor;

        Matcher location = LOCATION_LINE.matcher(blob);
        if (location.find()) return Zone.resolveFromDisplayName(location.group(1).trim());
        return null;
    }
}
