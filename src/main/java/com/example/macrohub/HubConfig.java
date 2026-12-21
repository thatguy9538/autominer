package com.example.macrohub;

import net.fabricmc.loader.api.FabricLoader;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/** Settings of Macro Hub's own macros: config/macrohub.properties (the merged bots keep their own files). */
public final class HubConfig {

    private HubConfig() {
    }

    public static final Properties P = new Properties();

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("macrohub.properties");
    }

    public static void load() {
        try {
            if (Files.exists(file())) try (var r = Files.newBufferedReader(file())) {
                P.load(r);
            }
        } catch (Exception ignored) {
        }
        Hub.hud = bool("hub.hud", true);
        Hub.cameraFailsafe = bool("hub.cameraFailsafe", true);
        Hub.cameraSpeed = integer("hub.cameraSpeed", 100);
        Hub.autoRefuel = bool("hub.autoRefuel", true);
    }

    public static void save() {
        P.setProperty("hub.hud", String.valueOf(Hub.hud));
        P.setProperty("hub.cameraFailsafe", String.valueOf(Hub.cameraFailsafe));
        P.setProperty("hub.cameraSpeed", String.valueOf(Hub.cameraSpeed));
        P.setProperty("hub.autoRefuel", String.valueOf(Hub.autoRefuel));
        try (var w = Files.newBufferedWriter(file())) {
            P.store(w, "Macro Hub");
        } catch (Exception ignored) {
        }
    }

    public static int integer(String k, int def) {
        try {
            return Integer.parseInt(P.getProperty(k, String.valueOf(def)).trim());
        } catch (Exception e) {
            return def;
        }
    }

    public static boolean bool(String k, boolean def) {
        return Boolean.parseBoolean(P.getProperty(k, String.valueOf(def)).trim());
    }

    public static double dbl(String k, double def) {
        try {
            return Double.parseDouble(P.getProperty(k, String.valueOf(def)).trim());
        } catch (Exception e) {
            return def;
        }
    }

    public static String str(String k, String def) {
        return P.getProperty(k, def);
    }

    public static void put(String k, Object v) {
        P.setProperty(k, String.valueOf(v));
    }
}
