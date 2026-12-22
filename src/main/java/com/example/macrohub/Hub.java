package com.example.macrohub;

import com.example.macrohub.macros.*;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.render.RenderTickCounter;
import net.minecraft.client.util.InputUtil;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Identifier;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Macro Hub: every macro in one place. Open with Right Shift (changeable in Controls), /macrohub, or
 * Mod Menu. Only one "exclusive" macro runs at a time: starting one stops the others.
 */
public class Hub implements ClientModInitializer {

    public static final String MOD_ID = "macrohub";
    public static final List<String> CATEGORIES = List.of("Combat", "Mining", "Farming", "Foraging", "Fishing", "Rift", "Other");
    public static final List<Macro> MACROS = new ArrayList<>();
    public static boolean hud = true;
    /** Stop macros when the camera is turned by something other than the bot (e.g. you or a staff check). */
    public static boolean cameraFailsafe = true;
    /** Camera turn speed for every macro, in percent. */
    public static int cameraSpeed = 100;
    /** Refuel the drill with an Abiphone when it runs dry while mining. */
    public static boolean autoRefuel = true;

    private static KeyBinding openKey;
    private static boolean openNextTick = false;
    private static final Set<Macro> wasRunning = new HashSet<>();

    @Override
    public void onInitializeClient() {
        HubConfig.load();
        DrillRefuel.init();
        Doctor.init();
        MACROS.add(new FarmingMacro());
        MACROS.add(new ExperimentsMacro());
        MACROS.add(new WardrobeTool());
        com.example.macrohub.v5.V5Macros.register(MACROS);
        MACROS.add(Doctor.INSTANCE);

        KeyBinding.Category cat = KeyBinding.Category.create(Identifier.of(MOD_ID, "main"));
        openKey = KeyBindingHelper.registerKeyBinding(new KeyBinding("key.macrohub.open",
                InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_RIGHT_SHIFT, cat));
        for (Macro m : MACROS) {
            if (!m.startable()) continue;
            m.key = KeyBindingHelper.registerKeyBinding(new KeyBinding("key.macrohub.toggle." + m.id,
                    InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_UNKNOWN, cat));
        }
        ClientTickEvents.END_CLIENT_TICK.register(Hub::tick);
        ClientPlayConnectionEvents.DISCONNECT.register((h, c) -> stopAll(c));
        HudElementRegistry.addLast(Identifier.of(MOD_ID, "hud"), Hub::renderHud);
        ClientCommandRegistrationCallback.EVENT.register((d, a) -> {
            for (String root : new String[]{"macrohub"}) {
                d.register(ClientCommandManager.literal(root).executes(c -> {
                    openNextTick = true;                 // the chat screen closes first
                    return 1;
                }).then(ClientCommandManager.literal("debug").executes(c -> {
                    DebugDump.request(MinecraftClient.getInstance());
                    return 1;
                })).then(ClientCommandManager.literal("doctor").executes(c -> {
                    Doctor.checkup(MinecraftClient.getInstance());
                    return 1;
                })
                        .then(ClientCommandManager.literal("fix").then(ClientCommandManager.argument("id", com.mojang.brigadier.arguments.IntegerArgumentType.integer())
                                .executes(c -> {
                                    Doctor.apply(com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(c, "id"));
                                    return 1;
                                })))
                        .then(ClientCommandManager.literal("ignore").then(ClientCommandManager.argument("id", com.mojang.brigadier.arguments.IntegerArgumentType.integer())
                                .executes(c -> {
                                    Doctor.dismiss(com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(c, "id"));
                                    return 1;
                                })))));
            }
        });
    }

    private static void tick(MinecraftClient client) {
        DebugDump.tick(client);
        while (openKey.wasPressed()) if (client.currentScreen == null) client.setScreen(new HubScreen(null));
        if (openNextTick && client.currentScreen == null) {
            openNextTick = false;
            client.setScreen(new HubScreen(null));
        }
        for (Macro m : MACROS) {
            if (m.key == null) continue;
            while (m.key.wasPressed()) toggle(client, m);
        }
        // only one exclusive macro at a time, even when started with its own key or command
        Set<Macro> now = new HashSet<>();
        for (Macro m : MACROS) if (m.running()) now.add(m);
        for (Macro started : now) {
            if (wasRunning.contains(started) || !started.exclusive()) continue;
            for (Macro other : now) {
                if (other != started && other.exclusive() && other.running() && other.managedBy != started && started.managedBy != other) {
                    other.stop(client);
                    say(client, "Stopped " + other.name + " (started " + started.name + ").");
                }
            }
        }
        wasRunning.clear();
        for (Macro m : MACROS) if (m.running()) wasRunning.add(m);
    }

    public static void toggle(MinecraftClient client, Macro m) {
        if (m.running()) m.stop(client);
        else start(client, m);
    }

    public static void start(MinecraftClient client, Macro m) {
        if (m.exclusive()) {
            for (Macro other : MACROS) if (other != m && other.exclusive() && other.running()) other.stop(client);
        }
        Failsafe.reset();
        m.start(client);
    }

    public static void stopAll(MinecraftClient client) {
        for (Macro m : MACROS) if (m.running()) m.stop(client);
    }

    public static void say(MinecraftClient client, String msg) {
        if (client.player != null) {
            client.player.sendMessage(Text.literal("[Macro Hub] ").formatted(Formatting.LIGHT_PURPLE)
                    .append(Text.literal(msg).formatted(Formatting.GRAY)), false);
        }
    }

    private static void renderHud(DrawContext ctx, RenderTickCounter counter) {
        if (!hud) return;
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player == null || mc.options.hudHidden) return;
        List<String> lines = new ArrayList<>();
        for (Macro m : MACROS) if (m.running()) lines.add("▶ " + m.name + ": " + m.status());
        if (lines.isEmpty()) return;
        int w = 0;
        for (String l : lines) w = Math.max(w, mc.textRenderer.getWidth(l));
        int x = ctx.getScaledWindowWidth() - w - 8;
        ctx.fill(x - 4, 2, x + w + 4, 6 + lines.size() * 10, 0x90000000);
        for (int i = 0; i < lines.size(); i++) ctx.drawTextWithShadow(mc.textRenderer, lines.get(i), x, 5 + i * 10, 0xFFE0A8FF);
    }
}
