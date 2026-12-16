package com.example.macrohub;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.network.packet.c2s.play.PlayerActionC2SPacket;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

/** Breaking blocks without looking at them (V5 utils/NukerUtils.js "queueNuke"). */
public final class Nuke {

    private Nuke() {
    }

    /** The face of the block closest to your eyes. */
    public static Direction face(ClientPlayerEntity p, BlockPos b) {
        Vec3d d = p.getEyePos().subtract(Vec3d.ofCenter(b));
        return Direction.getFacing(d.x, d.y, d.z);
    }

    /** "Hypixel" mode: one start-breaking packet (SkyBlock breaks it if your mining speed insta-mines it). */
    public static void packet(MinecraftClient c, BlockPos b) {
        if (c.player == null || c.getNetworkHandler() == null) return;
        Direction f = face(c.player, b);
        c.getNetworkHandler().sendPacket(new PlayerActionC2SPacket(PlayerActionC2SPacket.Action.START_DESTROY_BLOCK, b, f));
        c.player.swingHand(Hand.MAIN_HAND);
    }

    /** "Vanilla" mode: normal block breaking on that block, one tick at a time; true while still breaking. */
    public static boolean vanilla(MinecraftClient c, BlockPos b) {
        if (c.player == null || c.interactionManager == null || c.world == null) return false;
        if (c.world.getBlockState(b).isAir()) return false;
        Direction f = face(c.player, b);
        if (!c.interactionManager.isBreakingBlock()) c.interactionManager.attackBlock(b, f);
        else c.interactionManager.updateBlockBreakingProgress(b, f);
        c.player.swingHand(Hand.MAIN_HAND);
        return true;
    }
}
