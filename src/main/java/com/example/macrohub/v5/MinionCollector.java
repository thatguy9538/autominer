package com.example.macrohub.v5;

import com.example.macrohub.MH;
import com.example.macrohub.MacroBase;
import com.example.macrohub.Setting;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.decoration.ArmorStandEntity;
import net.minecraft.util.Hand;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * V5 "Minion Collector": on your Private Island, opens each minion within 3 blocks (without looking)
 * and presses "Collect All". Walk past your minions with it on.
 */
public class MinionCollector extends MacroBase {

    private final Set<Long> done = new HashSet<>();
    private final Deque<ArmorStandEntity> queue = new ArrayDeque<>();
    private boolean inMinion = false;
    private long clickedAt = 0, openedAt = 0;
    private int collected = 0;

    public MinionCollector() {
        super("v5minions", "Minion Collector", "Other", "V5's minion collector: on your Private Island, collects from every "
                + "minion you walk within 3 blocks of. Runs alongside other macros.");
    }

    @Override
    protected void addSettings(List<Setting> s) {
        s.add(new Setting.Action("Forget collected minions", "Collect from them again", done::clear));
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
    protected void onStart(MinecraftClient c) {
        done.clear();
        queue.clear();
        inMinion = false;
        collected = 0;
    }

    @Override
    protected void onTick(MinecraftClient c, ClientPlayerEntity p, ClientWorld w) {
        status = "Collected " + collected;
        if (!MH.area().isEmpty() && !MH.area().equals("Private Island")) return;
        if (inMinion) {
            if (!MH.menuTitle().contains("Minion")) {
                if (nowMs - openedAt > 3000) inMinion = false;
                return;
            }
            if (clickedAt == 0) {
                MH.click(48);
                clickedAt = nowMs;
                collected++;
            } else if (nowMs - clickedAt >= 500) {
                MH.closeMenu();
                inMinion = false;
            }
            return;
        }
        if (c.currentScreen != null) return;
        for (ArmorStandEntity a : w.getEntitiesByClass(ArmorStandEntity.class, p.getBoundingBox().expand(3), x -> true)) {
            long key = a.getBlockPos().asLong();
            if (done.contains(key) || a.distanceTo(p) >= 3) continue;
            boolean hasItem = false;
            for (EquipmentSlot s : EquipmentSlot.values()) if (!a.getEquippedStack(s).isEmpty()) hasItem = true;
            if (!hasItem || queue.contains(a)) continue;
            queue.add(a);
        }
        ArmorStandEntity next = queue.poll();
        if (next == null || c.interactionManager == null) return;
        done.add(next.getBlockPos().asLong());
        inMinion = true;
        clickedAt = 0;
        c.interactionManager.interactEntity(p, next, Hand.MAIN_HAND);
        openedAt = nowMs;
    }
}
