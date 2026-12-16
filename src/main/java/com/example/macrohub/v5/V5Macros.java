package com.example.macrohub.v5;

import com.example.macrohub.Macro;

import java.util.List;

/** Every V5 macro port, in the order shown in the hub. */
public final class V5Macros {

    private V5Macros() {
    }

    public static void register(List<Macro> out) {
        // mining
        CombatBotMacro combat = new CombatBotMacro();
        MiningBotMacro miningBot = new MiningBotMacro();
        out.add(new CommissionMacroV5(miningBot, combat));
        out.add(miningBot);
        out.add(new GemstoneMacro());
        out.add(new OreMacro());
        TunnelsMinerMacro tunnels = new TunnelsMinerMacro();
        out.add(tunnels);
        out.add(new GlaciteCommissionMacro(tunnels));
        out.add(new PowderLoopMacro());
        out.add(new PowderNukerMacro());
        out.add(new NukerMacro());
        out.add(new ScathaMacro());
        out.add(new ExcavatorMacro());
        out.add(new LobbyHopperMacro());
        out.add(new PinglessMining());
        out.add(new JasperDrillExploit());
        // farming
        out.add(new GlowingMushroomMacro());
        // combat
        out.add(combat);
        out.add(new VoidgloomHelper());
        out.add(new RatMacro());
        // fishing
        out.add(new FishingHypeMacro());
        out.add(new FishingHelperMacro());
        out.add(new StridersurferMacro());
        // other
        out.add(new ChocolateFactoryMacro());
        out.add(new JerryBoxMacro());
        out.add(new MinionCollector());
        out.add(new RouteWalkerMacro());
        out.add(new AutoForgeMacro());
        out.add(new AutoCombineMacro());
        out.add(new BeachBallerMacro());
        out.add(new SchedulerMacro());
        out.add(new FreeCamera.Freelook());
        out.add(new FreeCamera.Freecam());
        out.add(new SmallHelpers.AutoFusionRepeat());
        out.add(new SmallHelpers.AuctionHelper());
        out.add(new SmallHelpers.AutoConversation());
        out.add(new SmallHelpers.LeftClickEtherwarp());
        out.add(new SmallHelpers.CancelInteract());
        out.add(new SmallHelpers.InventoryWalk());
        // foraging
        out.add(new SmallHelpers.AutoHarp());
        out.add(new SmallHelpers.HuntingHelper());
        out.add(new PeltMacro());
        out.add(new GalateaMacros.Mudworm());
        out.add(new GalateaMacros.LushLilac());
        out.add(new GalateaMacros.SeaLumie());
        out.add(new ForagingBotV5());
        // rift
        out.add(new SmallHelpers.AgaricusCap());
        out.add(new SmallHelpers.KloonHacking());
        out.add(new SmallHelpers.ScribeNuker());
        out.add(new RiftMacros.Mirrorverse());
        out.add(new RiftMacros.LivingMetal());
        out.add(new SunGeckoMacro(combat));
    }
}
