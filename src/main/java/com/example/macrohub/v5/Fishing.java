package com.example.macrohub.v5;

import com.example.macrohub.MH;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.decoration.ArmorStandEntity;

/** Shared fishing bits: SkyBlock shows a "!!!" armor stand over the bobber when a fish bites. */
final class Fishing {

    private Fishing() {
    }

    static boolean bite(ClientWorld w, ClientPlayerEntity p) {
        for (ArmorStandEntity a : w.getEntitiesByClass(ArmorStandEntity.class, p.getBoundingBox().expand(40), x -> x.hasCustomName())) {
            if (MH.label(a).equals("!!!")) return true;
        }
        return false;
    }

    static int rnd(int min, int max) {
        return min + (int) Math.round(Math.random() * (max - min));
    }
}
