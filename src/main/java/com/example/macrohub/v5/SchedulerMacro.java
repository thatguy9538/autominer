package com.example.macrohub.v5;

import com.example.macrohub.Hub;
import com.example.macrohub.HubConfig;
import com.example.macrohub.MH;
import com.example.macrohub.Macro;
import com.example.macrohub.Setting;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.TitleScreen;
import net.minecraft.client.gui.screen.multiplayer.ConnectScreen;
import net.minecraft.client.network.ServerAddress;
import net.minecraft.client.network.ServerInfo;
import net.minecraft.text.Text;

import java.util.ArrayList;
import java.util.List;

/**
 * V5's Macro Scheduler: lets your macros run for a random session length, then stops them,
 * disconnects for a random break, reconnects to the same server, rejoins SkyBlock and starts the
 * same macros again. Ported from V5 (https://github.com/V5-Client/V5, GPL-3.0):
 * {@code modules/other/MacroScheduler.js} (no Discord webhooks).
 */
public class SchedulerMacro extends Macro {

    private enum State { IDLE, RUNNING, PAUSED, RESTING, RETURNING }

    private int macroMin = HubConfig.integer("sched.macroMin", 80), macroMax = HubConfig.integer("sched.macroMax", 140);
    private int breakMin = HubConfig.integer("sched.breakMin", 50), breakMax = HubConfig.integer("sched.breakMax", 100);
    private String joinCommand = HubConfig.str("sched.join", "play skyblock");

    private boolean on = false;
    private State state = State.IDLE;
    private final List<Macro> tracked = new ArrayList<>();
    private long timerEnd = 0, pausedLeft = 0, worldGoneAt = 0;
    private int returnStep = 0;
    private ServerInfo server = null;

    public SchedulerMacro() {
        super("v5scheduler", "Macro Scheduler", "Other", "V5's Scheduler: runs your macros in random-length sessions with random breaks (disconnects, "
                + "then reconnects, rejoins SkyBlock and restarts the same macros). Turn it on, then start a macro.");
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
    }

    @Override
    public boolean exclusive() {
        return false;
    }

    @Override
    public boolean running() {
        return on;
    }

    @Override
    public void start(MinecraftClient c) {
        on = true;
        if (state != State.IDLE && tracked.isEmpty()) state = State.IDLE;
        Hub.say(c, "Scheduler on.");
    }

    @Override
    public void stop(MinecraftClient c) {
        on = false;
        state = State.IDLE;
        tracked.clear();
    }

    @Override
    public String status() {
        if (!on) return "Off";
        long left = state == State.PAUSED ? pausedLeft : Math.max(0, timerEnd - System.currentTimeMillis());
        return state == State.IDLE ? "Waiting for a macro" : state.name().toLowerCase() + " " + fmt(left);
    }

    private static String fmt(long ms) {
        long s = ms / 1000;
        return s >= 3600 ? (s / 3600) + "h " + (s % 3600 / 60) + "m" : (s / 60) + "m " + (s % 60) + "s";
    }

    @Override
    public void save() {
        HubConfig.put("sched.macroMin", macroMin);
        HubConfig.put("sched.macroMax", macroMax);
        HubConfig.put("sched.breakMin", breakMin);
        HubConfig.put("sched.breakMax", breakMax);
        HubConfig.put("sched.join", joinCommand);
        HubConfig.save();
    }

    @Override
    protected void addSettings(List<Setting> s) {
        s.add(new Setting.Number("Session min", "", 10, 240, 5, " min", () -> macroMin, v -> macroMin = v));
        s.add(new Setting.Number("Session max", "", 10, 240, 5, " min", () -> macroMax, v -> macroMax = v));
        s.add(new Setting.Number("Break min", "", 10, 180, 5, " min", () -> breakMin, v -> breakMin = v));
        s.add(new Setting.Number("Break max", "", 10, 180, 5, " min", () -> breakMax, v -> breakMax = v));
        s.add(new Setting.Text("Rejoin command", "Sent after reconnecting (without /)", () -> joinCommand, v -> joinCommand = v));
    }

    private List<Macro> schedulable() {
        List<Macro> out = new ArrayList<>();
        for (Macro m : Hub.MACROS) if (m != this && m.exclusive() && m.running()) out.add(m);
        return out;
    }

    private long random(int a, int b) {
        int lo = Math.min(a, b), hi = Math.max(a, b);
        return (long) ((lo + Math.random() * (hi - lo)) * 60_000);
    }

    private void tick(MinecraftClient c) {
        if (!on) return;
        long now = System.currentTimeMillis();
        if (c.getCurrentServerEntry() != null) server = c.getCurrentServerEntry();
        switch (state) {
            case IDLE -> {
                List<Macro> en = schedulable();
                if (!en.isEmpty()) {
                    tracked.clear();
                    tracked.addAll(en);
                    begin(0);
                }
            }
            case RUNNING -> {
                if (now >= timerEnd) {
                    endSession(c);
                    return;
                }
                if (c.world == null) {
                    if (worldGoneAt == 0) worldGoneAt = now + 7000 + (long) (Math.random() * 6000);
                    if (now >= worldGoneAt) {
                        worldGoneAt = 0;
                        pausedLeft = timerEnd - now;
                        state = State.RETURNING;
                        returnStep = 0;
                    }
                    return;
                }
                worldGoneAt = 0;
                List<Macro> en = schedulable();
                if (en.isEmpty()) {
                    pausedLeft = Math.max(0, timerEnd - now);
                    state = State.PAUSED;
                } else if (!en.equals(tracked)) {
                    tracked.clear();
                    tracked.addAll(en);
                }
            }
            case PAUSED -> {
                List<Macro> en = schedulable();
                if (!en.isEmpty()) {
                    tracked.clear();
                    tracked.addAll(en);
                    timerEnd = now + pausedLeft;
                    pausedLeft = 0;
                    state = State.RUNNING;
                }
            }
            case RESTING -> {
                if (now >= timerEnd) {
                    pausedLeft = 0;
                    state = State.RETURNING;
                    returnStep = 0;
                }
            }
            case RETURNING -> returning(c, now);
        }
    }

    private void begin(long remaining) {
        state = State.RUNNING;
        timerEnd = System.currentTimeMillis() + (remaining > 0 ? remaining : random(macroMin, macroMax));
        returnStep = 0;
    }

    private void endSession(MinecraftClient c) {
        long brk = random(breakMin, breakMax);
        for (Macro m : tracked) if (m.running()) m.stop(c);
        String why = "Scheduler: resting for " + fmt(brk);
        if (c.getNetworkHandler() != null) c.getNetworkHandler().getConnection().disconnect(Text.literal(why));
        state = State.RESTING;
        timerEnd = System.currentTimeMillis() + brk;
    }

    private void returning(MinecraftClient c, long now) {
        switch (returnStep) {
            case 0 -> {
                if (c.world != null) {
                    returnStep = 2;
                    timerEnd = now + 5000;
                    return;
                }
                connect(c);
                returnStep = 1;
                timerEnd = now + 15000;
            }
            case 1 -> {
                if (c.world == null) {
                    if (now < timerEnd) return;
                    connect(c);
                    timerEnd = now + 15000;
                    return;
                }
                returnStep = 2;
                timerEnd = now + 5000;
            }
            case 2 -> {
                if (now < timerEnd || c.player == null) return;
                if (!joinCommand.isBlank()) MH.command(joinCommand.trim());
                returnStep = 3;
                timerEnd = now + 4000;
            }
            case 3 -> {
                if (now < timerEnd || c.player == null) return;
                Hub.say(c, "Scheduler: starting macros.");
                for (Macro m : tracked) if (!m.running()) Hub.start(c, m);
                begin(pausedLeft);
                pausedLeft = 0;
            }
            default -> returnStep = 0;
        }
    }

    private void connect(MinecraftClient c) {
        if (server == null) {
            Hub.say(c, "Scheduler: no server to reconnect to.");
            return;
        }
        ConnectScreen.connect(new TitleScreen(), c, ServerAddress.parse(server.address), server, false, null);
    }
}
