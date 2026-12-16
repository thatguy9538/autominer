package com.example.macrohub;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.option.KeyBinding;

import java.util.ArrayList;
import java.util.List;

/** One macro (or tool) shown in the Macro Hub. */
public abstract class Macro {
    public final String id, name, category, description;
    /** Its toggle key (Options > Controls > Key Binds > Macro Hub). */
    public KeyBinding key;
    /** Set while another macro is driving this one (it may then run alongside it). */
    public Macro managedBy = null;
    private List<Setting> settings;

    protected Macro(String id, String name, String category, String description) {
        this.id = id;
        this.name = name;
        this.category = category;
        this.description = description;
    }

    public abstract boolean running();

    public abstract void start(MinecraftClient client);

    public abstract void stop(MinecraftClient client);

    /** One short line about what it's doing. */
    public String status() {
        return running() ? "Running" : "Off";
    }

    /** False for helpers that can run next to anything else (solvers, overlays). */
    public boolean exclusive() {
        return true;
    }

    /** False for tools with nothing to start (only settings). */
    public boolean startable() {
        return true;
    }

    /** The bot's own full settings screen, if it has one. */
    public Screen ownScreen(Screen parent) {
        return null;
    }

    protected abstract void addSettings(List<Setting> out);

    /** Saves after a setting changed. */
    public void save() {
    }

    public final List<Setting> settings() {
        if (settings == null) {
            settings = new ArrayList<>();
            addSettings(settings);
        }
        return settings;
    }
}
