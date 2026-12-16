package com.example.macrohub.mixin;

import net.minecraft.client.gui.hud.PlayerListHud;
import net.minecraft.client.network.PlayerListEntry;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

import java.util.List;

/** The tab list in the exact order the game draws it. */
@Mixin(PlayerListHud.class)
public interface PlayerListAccessor {
    @Invoker("collectPlayerEntries")
    List<PlayerListEntry> macrohub$entries();
}
