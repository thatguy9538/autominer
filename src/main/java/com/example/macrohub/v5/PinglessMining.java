package com.example.macrohub.v5;

import com.example.macrohub.MH;
import com.example.macrohub.MacroBase;
import com.example.macrohub.PacketHooks;
import com.example.macrohub.Setting;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.network.packet.c2s.play.PlayerActionC2SPacket;
import net.minecraft.util.math.BlockPos;

import java.util.List;

/**
 * V5 "Pingless Miner": in the Crystal Hollows, when you start breaking hardstone or an ore with a
 * pickaxe/drill, it removes the block on your screen after a tick or two instead of waiting for the
 * server, so you move on to the next block sooner.
 */
public class PinglessMining extends MacroBase {

    private BlockPos pos = null;
    private int countdown = 0;

    public PinglessMining() {
        super("v5pingless", "Pingless Mining", "Mining", "V5's Pingless Miner: hardstone and ores in the Crystal Hollows vanish "
                + "on your screen a tick after you start breaking them, instead of waiting for the server. Runs alongside anything.");
        PacketHooks.SEND.add(pk -> {
            if (!on || !(pk instanceof PlayerActionC2SPacket a) || a.getAction() != PlayerActionC2SPacket.Action.START_DESTROY_BLOCK) return false;
            MinecraftClient c = MinecraftClient.getInstance();
            if (c.player == null || c.world == null || !c.player.isOnGround()) return false;
            if (!MH.area().equals("Crystal Hollows")) return false;
            if (!MH.holding(c.player, "pick", "drill", "gauntlet")) return false;
            String id = MH.blockId(c.world.getBlockState(a.getPos()));
            if ((!id.equals("stone") && !id.contains("ore")) || id.contains("redstone")) return false;
            pos = a.getPos().toImmutable();
            countdown = i("delay");
            return false;
        });
    }

    @Override
    protected void addSettings(List<Setting> s) {
        s.add(number("delay", "Tick delay", "Ticks before the block is removed", 0, 5, 1, " ticks", 1));
    }

    @Override
    public boolean exclusive() {
        return false;
    }

    @Override
    protected boolean pauseInMenus() {
        return false;
    }

    @Override
    protected void onTick(MinecraftClient c, ClientPlayerEntity p, ClientWorld w) {
        status = "On";
        if (pos == null) return;
        if (countdown-- > 0) return;
        w.setBlockState(pos, Blocks.AIR.getDefaultState());
        pos = null;
    }
}
