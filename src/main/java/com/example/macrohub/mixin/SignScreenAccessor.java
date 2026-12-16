package com.example.macrohub.mixin;

import net.minecraft.client.gui.screen.ingame.AbstractSignEditScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Lets macros type into a sign (Bazaar / Auction "custom amount" signs). */
@Mixin(AbstractSignEditScreen.class)
public interface SignScreenAccessor {
    @Accessor("messages")
    String[] macrohub$messages();
}
