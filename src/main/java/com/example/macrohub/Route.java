package com.example.macrohub;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.util.math.BlockPos;

import java.util.ArrayList;
import java.util.List;

/** A list of waypoints (blocks) saved in the config, with "add / remove / clear" setting buttons. */
public class Route {

    private final String key;
    public final List<BlockPos> pts = new ArrayList<>();

    public Route(String key) {
        this.key = key;
        load();
    }

    public void load() {
        pts.clear();
        for (String s : HubConfig.str(key, "").split(";")) {
            String[] a = s.trim().split(",");
            if (a.length != 3) continue;
            try {
                pts.add(new BlockPos(Integer.parseInt(a[0].trim()), Integer.parseInt(a[1].trim()), Integer.parseInt(a[2].trim())));
            } catch (NumberFormatException ignored) {
            }
        }
    }

    public void save() {
        StringBuilder b = new StringBuilder();
        for (BlockPos p : pts) b.append(p.getX()).append(',').append(p.getY()).append(',').append(p.getZ()).append(';');
        HubConfig.put(key, b.toString());
        HubConfig.save();
    }

    public boolean isEmpty() {
        return pts.isEmpty();
    }

    public int size() {
        return pts.size();
    }

    public BlockPos get(int i) {
        return pts.get(Math.floorMod(i, pts.size()));
    }

    public int nearest(BlockPos from) {
        int best = 0;
        double bd = Double.MAX_VALUE;
        for (int i = 0; i < pts.size(); i++) {
            double d = pts.get(i).getSquaredDistance(from);
            if (d < bd) {
                bd = d;
                best = i;
            }
        }
        return best;
    }

    /** Adds "Add standing / Add looked-at / Remove last / Clear" buttons and a count line. */
    public void addSettings(List<Setting> s, String what) {
        s.add(new Setting.Action("Add " + what + ": block you stand on", "Adds the block under your feet", () -> {
            ClientPlayerEntity p = MinecraftClient.getInstance().player;
            if (p == null) return;
            pts.add(p.getBlockPos().down());
            save();
            Hub.say(MinecraftClient.getInstance(), "Added point " + pts.size() + ".");
        }));
        s.add(new Setting.Action("Add " + what + ": block you look at", "Adds the block in your crosshair", () -> {
            BlockPos b = MH.crosshairBlock();
            if (b == null) {
                Hub.say(MinecraftClient.getInstance(), "Look at a block first.");
                return;
            }
            pts.add(b);
            save();
            Hub.say(MinecraftClient.getInstance(), "Added point " + pts.size() + ".");
        }));
        s.add(new Setting.Action("Remove last point", "", () -> {
            if (!pts.isEmpty()) pts.remove(pts.size() - 1);
            save();
        }));
        s.add(new Setting.Action("Clear all points", "", () -> {
            pts.clear();
            save();
        }));
        s.add(new Setting.Action("Import from Waypointer", "Copy the Waypointer route nearest to you (replaces these points)", () -> {
            String msg = WaypointerBridge.importInto(pts, true);
            save();
            Hub.say(MinecraftClient.getInstance(), msg);
        }));
        s.add(new Setting.Action("Show in Waypointer", "Draw these points with Waypointer (until you show another route)", () ->
                Hub.say(MinecraftClient.getInstance(), WaypointerBridge.show(what, pts))));
        s.add(new Setting.Info(() -> pts.size() + " point" + (pts.size() == 1 ? "" : "s") + (pts.isEmpty() ? "" : ", first " + pts.get(0).toShortString())));
    }
}
