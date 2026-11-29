package com.babbur.waypointer.core;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Minecraft 1.21.10 / Fakepixel port addition.
 *
 * <p>Without the Hypixel Mod API (Fakepixel doesn't send its location packets) the location comes
 * from the sidebar's "⏣ ..." line, which names the AREA you're standing in ("The Mist", "Village",
 * "Royal Mines"), not the island. Upstream turned every unknown area into its own zone, so a route
 * made in one area only showed up in that area. This table maps SkyBlock area names to their island
 * so routes work island-wide, and {@link #islandOf(String)} lets groups saved under an area's zone id
 * (before this change) show up anywhere on that island.
 */
public final class IslandAreas {

    private IslandAreas() {
    }

    /** lower-cased area name -> island zone id */
    private static final Map<String, String> AREA_TO_ISLAND = new HashMap<>();
    /** area zone id (sanitized name) -> island zone id */
    private static final Map<String, String> AREA_ID_TO_ISLAND = new HashMap<>();

    private static void island(String islandId, String... areas) {
        for (String a : areas) {
            AREA_TO_ISLAND.putIfAbsent(a.toLowerCase(Locale.ROOT), islandId);
            AREA_ID_TO_ISLAND.putIfAbsent(sanitize(a), islandId);
        }
    }

    static {
        island("hub", "Village", "Mountain", "Forest", "Coal Mine", "Colosseum", "Colosseum Arena",
                "Graveyard", "Wilderness", "Farm", "Ruins", "Fisherman's Hut", "High Level", "Bank",
                "Auction House", "Bazaar Alley", "Library", "Community Center", "Flower House",
                "Canvas Room", "Museum", "Wizard Tower", "Builder's House", "Election Room",
                "Hexatorum", "Tavern", "Blacksmith", "Farmhouse", "Fashion Shop", "Pet Care",
                "Archery Range", "Carnival", "Thaumaturgist", "Unincorporated", "Artist's Abode",
                "Weaponsmith", "Trade Center", "Crypts", "Catacombs Entrance", "Fishing Outpost",
                "Kat's House", "Mushroom Biome", "Dark Thicket Entrance");
        island("the_park", "Birch Park", "Spruce Woods", "Dark Thicket", "Savanna Woodland",
                "Jungle Island", "Howling Cave", "Lonely Island", "Viking Longhouse",
                "Melody's Plateau", "The Park");
        island("the_farming_isles", "The Barn", "Mushroom Desert", "Windmill", "Desert Settlement",
                "Oasis", "Mushroom Gorge", "Glowing Mushroom Cave", "Overgrown Mushroom Cave",
                "Jake's House", "Shepherd's Keep", "Treasure Hunter Camp", "Trapper's Den",
                "Farming Islands");
        island("spiders_den", "Arachne's Burrow", "Arachne's Sanctuary", "Archaeologist's Site",
                "Gravel Mines", "Grandma's House", "Spider Mound", "Spider's Den");
        island("the_end", "Dragon's Nest", "Void Sepulture", "Zealot Bruiser Hideout", "Void Slate",
                "The End");
        island("crimson_isle", "Stronghold", "Crimson Fields", "Blazing Volcano", "Odger's Hut",
                "Plhlegblast Pool", "Magma Chamber", "Aura's Lab", "Matriarch's Lair",
                "Belly of the Beast", "Dojo", "Dojo Arena", "Burning Desert", "Mystic Marsh",
                "Barbarian Outpost", "Mage Outpost", "Dragontail", "Dragontail Townsquare",
                "Dragontail Auction House", "Dragontail Bazaar", "Dragontail Bank",
                "Dragontail Blacksmith", "Minion Shop", "The Dukedom", "The Bastion", "Scarleton",
                "Scarleton Plaza", "Scarleton Auction House", "Scarleton Bazaar", "Scarleton Bank",
                "Scarleton Blacksmith", "Scarleton Minion Shop", "Throne Room", "Cathedral",
                "Courtyard", "Forgotten Skull", "Smoldering Tomb", "Igrupan's House",
                "Igrupan's Chicken Coop", "Chief's Hut", "Ruins of Ashfang", "Kuudra's Hollow Entrance",
                "Crimson Isle");
        island("deep_caverns", "Gunpowder Mines", "Lapis Quarry", "Pigmen's Den", "Slimehill",
                "Diamond Reserve", "Obsidian Sanctuary", "Deep Caverns");
        island("dwarven_mines", "Dwarven Village", "The Mist", "Royal Mines", "Royal Palace",
                "Royal Quarters", "Palace Bridge", "The Forge", "Forge Basin", "Lava Springs",
                "Cliffside Veins", "Rampart's Quarry", "Upper Mines", "Far Reserve", "Goblin Burrows",
                "Hanging Court", "Divan's Gateway", "Grand Library", "Barracks of Heroes",
                "Aristocrat Passage", "The Lift", "Gates to the Mines", "Miner's Guild",
                "Dwarven Tavern", "Great Ice Wall", "The Great Ice Wall", "Fossil Research Center",
                "Glacite Tunnels", "Dwarven Base Camp", "Great Glacite Lake", "Dwarven Mines");
        island("crystal_hollows", "Crystal Nucleus", "Jungle", "Jungle Temple", "Mithril Deposits",
                "Mines of Divan", "Precursor Remnants", "Lost Precursor City", "Goblin Holdout",
                "Goblin Queen's Den", "Magma Fields", "Khazad-dûm", "Khazad-dum", "Fairy Grotto",
                "Dragon's Lair", "Crystal Hollows");
        island("winter", "Jerry Pond", "Reflective Pond", "Sunken Jerry Pond", "Gary's Shack",
                "Glacial Cave", "Mount Jerry", "Hot Springs", "Terry's Shack", "Einary's Emporium",
                "Sherry's Showroom", "Jerry's Workshop");
        island("garden", "The Garden", "Garden");
    }

    /** The island zone id for an area name from the sidebar, or null if it isn't a known area. */
    public static String islandForAreaName(String areaName) {
        if (areaName == null) return null;
        String n = areaName.trim().toLowerCase(Locale.ROOT);
        String island = AREA_TO_ISLAND.get(n);
        if (island != null) return island;
        if (n.startsWith("plot")) return "garden";          // "Plot: 12", "Plot - Tall"
        return null;
    }

    /** The island an area zone id (as saved by older versions) belongs to, or null. */
    public static String islandOf(String zoneId) {
        return zoneId == null ? null : AREA_ID_TO_ISLAND.get(zoneId);
    }

    /** True if a group saved under {@code groupZoneId} should show while you're in {@code currentZoneId}. */
    public static boolean sameIsland(String currentZoneId, String groupZoneId) {
        if (currentZoneId == null || groupZoneId == null) return false;
        if (currentZoneId.equals(groupZoneId)) return true;
        String island = islandOf(groupZoneId);
        if (island == null && groupZoneId.startsWith("plot")) island = "garden";
        return currentZoneId.equals(island);
    }

    private static String sanitize(String raw) {
        return raw.toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]+", "_")
                .replaceAll("^_+|_+$", "");
    }
}
