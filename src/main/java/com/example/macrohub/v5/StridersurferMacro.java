package com.example.macrohub.v5;

import com.example.macrohub.MH;
import com.example.macrohub.MacroBase;
import com.example.macrohub.Setting;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.decoration.ArmorStandEntity;
import net.minecraft.util.math.Vec3d;

import java.util.List;

/**
 * V5 "Stridersurfer Macro": lava-fishes for Stridersurfers. Reels in on the "!!!"; once there are 10+
 * Stridersurfers it does the kill combo (sneak + Flay, swap to axe, Flay again), then recasts. Hits a
 * single close Stridersurfer with the axe. Optional pet swaps by name.
 */
public class StridersurferMacro extends MacroBase {

    private enum Step { WAIT_BITE, POST_REEL, FLAY, COMBO1, AXE, REFLAY, COMBO2, RESET, ROD, CAST, PETS, PET_CLICK, SNAP, RESTORE }

    private Step step = Step.CAST;
    private int delay = 0;
    private long biteWaitStart = 0;
    private String pendingPet = "";
    private Step afterPet = Step.WAIT_BITE;
    private ArmorStandEntity strider = null;
    private float prevYaw, prevPitch;
    private int combos = 0;

    public StridersurferMacro() {
        super("v5strider", "Stridersurfer Macro", "Fishing", "V5's Stridersurfer macro: lava fishing loop that waits for 10+ "
                + "Stridersurfers and kills them with a Flay + axe combo. Needs a rod, a Flay and an axe in your hotbar.");
    }

    @Override
    protected void addSettings(List<Setting> s) {
        s.add(text("petKill", "Pet name (kill)", "Optional: pet to swap to before the kill combo", ""));
        s.add(text("petRecast", "Pet name (recast)", "Optional: pet to swap to after recasting", ""));
        s.add(number("threshold", "Kill at", "Stridersurfers before the combo", 1, 20, 1, "", 10));
    }

    @Override
    protected boolean usesKeys() {
        return false;
    }

    @Override
    protected boolean pauseInMenus() {
        return false;
    }

    @Override
    protected void onStart(MinecraftClient c) {
        step = Step.ROD;
        delay = 0;
        combos = 0;
    }

    private void go(Step s, int d) {
        step = s;
        delay = d;
    }

    private int rnd() {
        return Fishing.rnd(1, 3);
    }

    private List<ArmorStandEntity> striders(ClientWorld w, ClientPlayerEntity p) {
        return MH.stands(w, p, 30, "Stridersurfer");
    }

    @Override
    protected void onTick(MinecraftClient c, ClientPlayerEntity p, ClientWorld w) {
        status = step.name().toLowerCase().replace('_', ' ') + " (" + combos + " combos)";
        if (delay > 0) {
            delay--;
            return;
        }
        switch (step) {
            case WAIT_BITE -> {
                if (c.currentScreen != null) return;
                if (!Fishing.bite(w, p)) {
                    if (biteWaitStart > 0 && nowMs - biteWaitStart > 30000) {
                        biteWaitStart = 0;
                        go(Step.ROD, rnd());
                    }
                    return;
                }
                MH.useItem(c);
                go(Step.POST_REEL, rnd() + 2);
            }
            case POST_REEL -> {
                List<ArmorStandEntity> l = striders(w, p);
                if (l.size() >= i("threshold")) {
                    go(Step.FLAY, rnd());
                    return;
                }
                for (ArmorStandEntity a : l) {
                    if (a.squaredDistanceTo(p) < 16) {
                        strider = a;
                        prevYaw = p.getYaw();
                        prevPitch = p.getPitch();
                        MH.hold(p, "Axe");
                        go(Step.SNAP, 0);
                        return;
                    }
                }
                go(Step.CAST, rnd());
            }
            case FLAY -> {
                MH.hold(p, "Flay");
                if (!s("petKill").isBlank()) {
                    pendingPet = s("petKill");
                    afterPet = Step.COMBO1;
                    go(Step.PETS, rnd());
                    return;
                }
                sneak(c, true);
                go(Step.COMBO1, rnd());
            }
            case COMBO1 -> {
                MH.hold(p, "Flay");
                sneak(c, true);
                MH.useItem(c);
                go(Step.AXE, 1);
            }
            case AXE -> {
                MH.hold(p, "Axe");
                go(Step.REFLAY, 7 + rnd());
            }
            case REFLAY -> {
                MH.hold(p, "Flay");
                go(Step.COMBO2, rnd());
            }
            case COMBO2 -> {
                MH.useItem(c);
                combos++;
                go(Step.RESET, 0);
            }
            case RESET -> {
                MH.hold(p, "Axe");
                sneak(c, false);
                go(Step.ROD, 4 + rnd());
            }
            case ROD -> {
                MH.hold(p, "Rod");
                go(Step.CAST, 1 + rnd());
            }
            case CAST -> {
                MH.hold(p, "Rod");
                MH.useItem(c);
                biteWaitStart = nowMs;
                if (!s("petRecast").isBlank()) {
                    pendingPet = s("petRecast");
                    afterPet = Step.WAIT_BITE;
                    go(Step.PETS, rnd());
                } else go(Step.WAIT_BITE, rnd());
            }
            case PETS -> {
                MH.command("pets");
                go(Step.PET_CLICK, 4 + rnd());
            }
            case PET_CLICK -> {
                int slot = MH.findSlot(pendingPet, false);
                if (slot >= 0) MH.click(slot);
                else MH.closeMenu();
                go(afterPet, 2 + rnd());
                if (afterPet == Step.COMBO1) sneak(c, true);
            }
            case SNAP -> {
                if (strider == null || !strider.isAlive() || strider.squaredDistanceTo(p) > 25) {
                    go(Step.RESTORE, 0);
                    return;
                }
                Vec3d aim = MH.pos(strider).add(0, -0.3, 0);
                MH.aim(p, aim, 2.5f);
                if (MH.angleTo(p, aim) < 6) {
                    p.swingHand(net.minecraft.util.Hand.MAIN_HAND);
                    if (c.crosshairTarget instanceof net.minecraft.util.hit.EntityHitResult eh) MH.attack(c, eh.getEntity());
                    go(Step.RESTORE, 2);
                }
            }
            case RESTORE -> {
                MH.aimAngles(p, prevYaw, prevPitch, 2f);
                strider = null;
                go(Step.CAST, 6);
            }
        }
    }
}
