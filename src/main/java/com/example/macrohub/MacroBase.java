package com.example.macrohub;

import com.example.ghostbot.Keys;
import com.example.ghostbot.Walker;
import com.example.ghostbot.v5.V5Camera;
import com.example.ghostbot.v5.V5PathWalker;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.util.math.BlockPos;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Base for the V5 ports: on/off, status line, saved settings by key, failsafe check, a walker, and
 * chat hooks. Subclasses implement {@link #onTick}, and optionally onStart/onStop/onChat.
 */
public abstract class MacroBase extends Macro {

    protected boolean on = false;
    protected String status = "";
    protected V5PathWalker walker = null;
    protected long nowMs;
    protected int ticks = 0;
    private final Map<String, Object> vals = new LinkedHashMap<>();
    private final Map<String, Object> defaults = new LinkedHashMap<>();

    protected MacroBase(String id, String name, String category, String description) {
        super(id, name, category, description);
        ClientTickEvents.END_CLIENT_TICK.register(this::baseTick);
        ClientReceiveMessageEvents.GAME.register((msg, overlay) -> {
            if (on && !overlay) {
                try {
                    onChat(MinecraftClient.getInstance(), MH.strip(msg.getString()));
                } catch (Exception ex) {
                    Hub.say(MinecraftClient.getInstance(), name + " error: " + ex);
                }
            } else if (on) {
                onActionBar(MH.strip(msg.getString()));
            }
        });
    }

    // ------------------------------------------------------------ settings by key

    private String k(String key) {
        return id + "." + key;
    }

    protected Setting toggle(String key, String label, String tip, boolean def) {
        defaults.put(key, def);
        vals.put(key, HubConfig.bool(k(key), def));
        return new Setting.Toggle(label, tip, () -> (Boolean) vals.get(key), v -> vals.put(key, v));
    }

    protected Setting number(String key, String label, String tip, int min, int max, int step, String unit, int def) {
        defaults.put(key, def);
        vals.put(key, HubConfig.integer(k(key), def));
        return new Setting.Number(label, tip, min, max, step, unit, () -> (Integer) vals.get(key), v -> vals.put(key, v));
    }

    protected Setting choice(String key, String label, String tip, List<String> options, String def) {
        defaults.put(key, def);
        String v0 = HubConfig.str(k(key), def);
        vals.put(key, options.contains(v0) ? v0 : def);
        return new Setting.Choice(label, tip, options, () -> (String) vals.get(key), v -> vals.put(key, v));
    }

    /** A free-text value with a text box in the hub. */
    protected Setting text(String key, String label, String tip, String def) {
        defaults.put(key, def);
        vals.put(key, HubConfig.str(k(key), def));
        return new Setting.Text(label, tip, () -> (String) vals.get(key), v -> vals.put(key, v));
    }

    /** Comma-separated text setting as a list (trimmed, lower case, no blanks). */
    protected java.util.List<String> list(String key) {
        java.util.List<String> out = new java.util.ArrayList<>();
        for (String x : s(key).split(",")) if (!x.isBlank()) out.add(x.trim().toLowerCase(java.util.Locale.ROOT));
        return out;
    }

    private Object val(String key) {
        if (vals.isEmpty()) settings();
        Object v = vals.get(key);
        return v != null ? v : defaults.get(key);
    }

    protected boolean b(String key) {
        Object v = val(key);
        return v instanceof Boolean x && x;
    }

    protected int i(String key) {
        Object v = val(key);
        return v instanceof Integer x ? x : 0;
    }

    protected String s(String key) {
        Object v = val(key);
        return v == null ? "" : v.toString();
    }

    protected void set(String key, Object v) {
        if (vals.isEmpty()) settings();
        vals.put(key, v);
        save();
    }

    @Override
    public void save() {
        for (Map.Entry<String, Object> e : vals.entrySet()) HubConfig.put(k(e.getKey()), e.getValue());
        HubConfig.save();
    }

    // ------------------------------------------------------------ lifecycle

    @Override
    public boolean running() {
        return on;
    }

    @Override
    public String status() {
        return status.isEmpty() ? (on ? "Running" : "Off") : status;
    }

    @Override
    public void start(MinecraftClient c) {
        if (vals.isEmpty()) settings();
        on = true;
        status = "";
        ticks = 0;
        Failsafe.reset();
        try {
            onStart(c);
        } catch (Exception ex) {
            on = false;
            Hub.say(c, name + " couldn't start: " + ex);
        }
    }

    @Override
    public void stop(MinecraftClient c) {
        boolean was = on;
        on = false;
        stopWalking(c);
        if (was) {
            try {
                onStop(c);
            } catch (Exception ignored) {
            }
        }
        V5Camera.stop();
        if (usesKeys()) Keys.releaseAll(c);
        c.options.attackKey.setPressed(false);
        c.options.useKey.setPressed(false);
        c.options.sneakKey.setPressed(false);
    }

    /** Stop with a message. */
    protected void quit(MinecraftClient c, String why) {
        Doctor.stopped(this, why);
        stop(c);
        Hub.say(c, name + ": " + why);
    }

    protected void onStart(MinecraftClient c) {
    }

    protected void onStop(MinecraftClient c) {
    }

    protected void onChat(MinecraftClient c, String msg) {
    }

    protected void onActionBar(String msg) {
    }

    protected abstract void onTick(MinecraftClient c, ClientPlayerEntity p, ClientWorld w);

    /** Movement keys through Ghost Bot's human-timed Keys (main macros only). */
    protected boolean usesKeys() {
        return exclusive();
    }

    /** Check the shared failsafes each tick. */
    protected boolean useFailsafe() {
        return exclusive();
    }

    /** Pause while a menu is open (false for menu macros). */
    protected boolean pauseInMenus() {
        return true;
    }

    private void baseTick(MinecraftClient c) {
        if (!on) return;
        ClientPlayerEntity p = c.player;
        ClientWorld w = c.world;
        if (p == null || w == null) {
            stop(c);
            return;
        }
        nowMs = System.currentTimeMillis();
        ticks++;
        if (usesKeys()) Keys.tick(c);
        if (useFailsafe()) {
            String why = Failsafe.check(p);
            if (why != null) {
                Doctor.failsafe(this, why);
                quit(c, "stopped - " + why + ".");
                return;
            }
        }
        if (pauseInMenus() && c.currentScreen != null) {
            c.options.attackKey.setPressed(false);
            return;
        }
        try {
            onTick(c, p, w);
        } catch (Exception ex) {
            Doctor.crashed(this, ex);
            quit(c, "error - " + ex);
        }
    }

    // ------------------------------------------------------------ walking

    /** Start walking to a block (V5 pathfinder). */
    protected void walkTo(BlockPos target, double radius) {
        stopWalking(MinecraftClient.getInstance());
        walker = V5PathWalker.to(target, radius);
    }

    /** Keeps walking; returns true while still on the way. */
    protected boolean walking(MinecraftClient c) {
        if (walker == null) return false;
        Walker.Result r = walker.tick(c);
        if (r == Walker.Result.WALKING) return true;
        stopWalking(c);
        lastWalk = r;
        return false;
    }

    protected Walker.Result lastWalk = null;

    protected void stopWalking(MinecraftClient c) {
        if (walker != null) walker.stop(c);
        walker = null;
    }

    protected void holdAttack(MinecraftClient c, boolean down) {
        c.options.attackKey.setPressed(down);
    }

    protected void holdUse(MinecraftClient c, boolean down) {
        c.options.useKey.setPressed(down);
    }

    protected void sneak(MinecraftClient c, boolean down) {
        c.options.sneakKey.setPressed(down);
    }
}
