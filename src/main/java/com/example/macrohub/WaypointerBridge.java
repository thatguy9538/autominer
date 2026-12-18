package com.example.macrohub;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.util.math.BlockPos;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/**
 * Optional link to the Waypointer mod (the 1.21.10 port), through its public API
 * (com.babbur.waypointer.api), found by reflection so Macro Hub works with or without it.
 * <ul>
 *   <li>import: copy the route Waypointer is showing (nearest active route) into a Macro Hub route</li>
 *   <li>show: draw a Macro Hub route in Waypointer as a temporary overlay</li>
 * </ul>
 */
public final class WaypointerBridge {

    private WaypointerBridge() {
    }

    private static Object overlay = null;   // WaypointerHandle of the overlay we're showing

    private static Object api() {
        if (!FabricLoader.getInstance().isModLoaded("waypointer")) return null;
        try {
            return Class.forName("com.babbur.waypointer.WaypointerClient").getMethod("api").invoke(null);
        } catch (Throwable t) {
            return null;
        }
    }

    public static boolean available() {
        return api() != null;
    }

    private static Object call(Object o, String name) throws Exception {
        Method m = o.getClass().getMethod(name);
        m.setAccessible(true);
        return m.invoke(o);
    }

    /** A Waypointer route: its name and its points (block positions, as Waypointer stores them). */
    public record WRoute(String name, List<BlockPos> points) {
    }

    /** Active Waypointer routes (the ones it's showing), else all saved routes. */
    public static List<WRoute> routes() {
        List<WRoute> out = new ArrayList<>();
        Object api = api();
        if (api == null) return out;
        try {
            List<?> groups = (List<?>) call(api, "activeGroups");
            if (groups.isEmpty()) groups = (List<?>) call(api, "savedRoutes");
            for (Object g : groups) {
                List<BlockPos> pts = new ArrayList<>();
                for (Object w : (List<?>) call(g, "waypoints")) {
                    pts.add(new BlockPos((Integer) call(w, "x"), (Integer) call(w, "y"), (Integer) call(w, "z")));
                }
                if (!pts.isEmpty()) out.add(new WRoute(String.valueOf(call(g, "name")), pts));
            }
        } catch (Throwable t) {
            MinecraftClient c = MinecraftClient.getInstance();
            Hub.say(c, "Waypointer: couldn't read routes (" + t.getClass().getSimpleName() + ").");
        }
        return out;
    }

    /** The Waypointer route with a point nearest to you. */
    public static WRoute nearestRoute() {
        ClientPlayerEntity p = MinecraftClient.getInstance().player;
        WRoute best = null;
        double bd = Double.MAX_VALUE;
        for (WRoute r : routes()) {
            for (BlockPos b : r.points()) {
                double d = p == null ? 0 : b.getSquaredDistance(p.getBlockPos());
                if (d < bd) {
                    bd = d;
                    best = r;
                }
            }
        }
        return best;
    }

    /**
     * Waypointer marks a block; Macro Hub routes hold the block you stand ON. If the marked block is
     * air with something solid under it, use the block under it.
     */
    public static BlockPos toStandOn(BlockPos b) {
        var w = MinecraftClient.getInstance().world;
        if (w == null) return b;
        if (w.getBlockState(b).isAir() && !w.getBlockState(b.down()).isAir()) return b.down();
        return b;
    }

    /** Copies the nearest Waypointer route into this list. Returns a message for chat. */
    public static String importInto(List<BlockPos> into, boolean standOn) {
        if (!FabricLoader.getInstance().isModLoaded("waypointer")) return "Waypointer isn't installed.";
        if (api() == null) return "Waypointer isn't ready yet.";
        WRoute r = nearestRoute();
        if (r == null) return "Waypointer has no routes to import (load or make one first).";
        into.clear();
        for (BlockPos b : r.points()) into.add(standOn ? toStandOn(b) : b);
        return "Imported " + r.points().size() + " points from Waypointer route \"" + r.name() + "\".";
    }

    /** Shows these points in Waypointer as a temporary route (replacing the last one shown). */
    public static String show(String name, List<BlockPos> pts) {
        Object api = api();
        if (api == null) return FabricLoader.getInstance().isModLoaded("waypointer") ? "Waypointer isn't ready yet." : "Waypointer isn't installed.";
        try {
            hide();
            Class<?> specC = Class.forName("com.babbur.waypointer.api.WaypointSpec");
            Constructor<?> spec = specC.getConstructor(int.class, int.class, int.class, String.class, int.class, int.class, double.class, String.class);
            List<Object> specs = new ArrayList<>();
            int i = 1;
            for (BlockPos b : pts) specs.add(spec.newInstance(b.getX(), b.getY(), b.getZ(), String.valueOf(i++), 0xE6C4BA, 0, 0.0, "macrohub"));
            Class<?> modeC = Class.forName("com.babbur.waypointer.api.RouteLoadMode");
            Object stat = modeC.getField("STATIC").get(null);
            String zone = null;
            try {
                Object z = call(api, "currentZone");
                if (z != null) zone = (String) call(z, "id");
            } catch (Throwable ignored) {
            }
            Class<?> ovC = Class.forName("com.babbur.waypointer.api.RouteOverlaySpec");
            Object ov = ovC.getConstructor(String.class, String.class, modeC, List.class).newInstance("Macro Hub: " + name, zone, stat, specs);
            overlay = api.getClass().getMethod("showRouteOverlay", ovC).invoke(api, ov);
            return "Showing " + pts.size() + " points in Waypointer.";
        } catch (Throwable t) {
            return "Waypointer: couldn't show the route (" + t.getClass().getSimpleName() + ").";
        }
    }

    public static void hide() {
        if (overlay == null) return;
        try {
            Class.forName("com.babbur.waypointer.api.WaypointerHandle").getMethod("close").invoke(overlay);
        } catch (Throwable ignored) {
        }
        overlay = null;
    }
}
