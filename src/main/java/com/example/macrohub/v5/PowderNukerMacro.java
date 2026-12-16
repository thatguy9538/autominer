package com.example.macrohub.v5;

import com.example.ghostbot.Keys;
import com.example.macrohub.MH;
import com.example.macrohub.MacroBase;
import com.example.macrohub.Nuke;
import com.example.macrohub.Setting;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * V5 "Powder Nuker": walks rows through the Crystal Hollows nuking the hardstone in front of you
 * (leaving gemstones alone), turning round at the end of each row and moving over a few blocks.
 */
public class PowderNukerMacro extends MacroBase {

    private float rowYaw;
    private BlockPos rowStart;
    private int dir = 1, stuck = 0, shifting = 0, count = 0;
    private Vec3d lastPos;
    private final Map<BlockPos, Integer> recent = new HashMap<>();

    public PowderNukerMacro() {
        super("v5powdernuker", "Powder Nuker", "Mining", "V5's Powder Nuker: walks rows in the Crystal Hollows, nuking hardstone "
                + "in front of you and leaving gemstones, turning round at the end of each row. Needs insta-mine speed on hardstone.");
    }

    @Override
    protected void addSettings(List<Setting> s) {
        s.add(number("row", "Row length", "", 8, 120, 4, " blocks", 40));
        s.add(number("gap", "Row spacing", "Blocks to move over between rows", 2, 8, 1, " blocks", 4));
        s.add(toggle("snail", "Snail mode", "Don't sneak while moving", false));
        s.add(number("perTick", "Blocks per tick", "", 1, 4, 1, "", 2));
    }

    @Override
    protected void onStart(MinecraftClient c) {
        rowYaw = Math.round(c.player.getYaw() / 90f) * 90f;
        rowStart = c.player.getBlockPos();
        dir = 1;
        stuck = shifting = count = 0;
        lastPos = MH.pos(c.player);
        recent.clear();
    }

    @Override
    protected void onTick(MinecraftClient c, ClientPlayerEntity p, ClientWorld w) {
        status = "Nuked " + count;
        MH.aimAngles(p, rowYaw, 10, 1.5f);
        sneak(c, !b("snail"));
        // nuke hardstone in a 3x3 tunnel ahead
        recent.values().removeIf(t -> ticks - t > 20);
        Vec3d look = Vec3d.fromPolar(0, rowYaw);
        int done = 0;
        for (int fwd = 1; fwd <= 4 && done < i("perTick"); fwd++) {
            for (int side = -1; side <= 1 && done < i("perTick"); side++) {
                for (int up = 0; up <= 2 && done < i("perTick"); up++) {
                    BlockPos b = BlockPos.ofFloored(p.getX() + look.x * fwd - look.z * side, p.getY() + up, p.getZ() + look.z * fwd + look.x * side);
                    if (recent.containsKey(b) || p.getEyePos().distanceTo(Vec3d.ofCenter(b)) > 4.5) continue;
                    if (!MH.blockId(w.getBlockState(b)).equals("stone")) continue;
                    Nuke.packet(c, b);
                    recent.put(b, ticks);
                    done++;
                    count++;
                }
            }
        }
        // walking
        if (shifting > 0) {
            shifting--;
            Keys.move(c, p, rowYaw + 90 * dir, false, MH.needJump(p));
            if (shifting == 0) {
                rowYaw = MathHelper.wrapDegrees(rowYaw + 180);
                rowStart = p.getBlockPos();
            }
            return;
        }
        Keys.move(c, p, rowYaw, false, MH.needJump(p));
        Vec3d pos = MH.pos(p);
        stuck = pos.squaredDistanceTo(lastPos) < 0.0004 ? stuck + 1 : 0;
        lastPos = pos;
        boolean rowDone = Math.sqrt(p.getBlockPos().getSquaredDistance(rowStart)) >= i("row");
        if (rowDone || stuck > 40) {
            stuck = 0;
            shifting = i("gap") * 5;
            dir = -dir;
        }
    }
}
