# Macro Hub 2.0.11 (Fabric 1.21.10) - V5 edition

Every macro in one mod, with one panel to run them all. Made for Fakepixel SkyBlock.

**Open it:** Right Shift, `/macrohub`, or Mod Menu -> Macro Hub -> configure.
Pick a category on the left, a macro in the middle (scroll the list with the mouse wheel), and use Start/Stop,
its key and its settings on the right.

## What's in it

2.0.0 is V5-only: your own bots (Ghost Bot, Slayer Bot, Commission Bot, Auto Miner, Powder Assist, Tree Chopper) are gone,
replaced by their V5 versions (Combat Bot with the Ghosts preset or target names, V5 Commission Macro, Mining Bot,
Powder Loop / Powder Nuker, V5 Foraging Bot). V5's Freelook and Freecam replace the freelook mod, and V5's Route Walker
replaces Waypointer. Wardrobe Keys stays (V5 has nothing like it).

**V5 ports (by category):**
- **Combat:** Combat Bot, Voidgloom Helper, Rat Macro
- **Mining:** Commission Macro, Mining Bot, Gemstone Macro, Ore Macro, Tunnels Miner, Glacite Commissions, Powder Loop, Powder Nuker, Nuker,
  Scatha Macro, Excavator Macro, Lobby Hopper, Pingless Mining, Jasper Drill Exploit, Auto Forge
- **Farming:** Farming Macro (all V5 patterns) + garden jobs: Visitor Macro, Pest Killer, Auto Philip Bonus, Auto Sell, loadouts; Glowing Mushrooms
- **Foraging / hunting:** Foraging Bot (unfinished in V5), Mudworm Nuker, Lushlilac Nuker, Sea Lumie, Pelt Macro, Hunting Helper, Auto Harp
- **Fishing:** Fishing Macro (Hype), Fishing Helper, Stridersurfer Macro
- **Rift:** Sun Gecko, Mirrorverse Dance, Living Metal Nuker, Kloon Hacking, Scribe Nuker, Agaricus Cap Triggerbot
- **Other:** Auto Experiments, Chocolate Factory, Jerry Box Opener, Minion Collector, Route Walker, Auto Combine, Beachballer,
  Auction Helper, Auto Fusion Repeat, Auto Conversation, Left-click Etherwarp, Cancel Interact, Inventory Walk, Macro Scheduler, Freelook, Freecam

**Not ported:** Bazaar to NPC (it prices orders from Hypixel's live Bazaar API, which is wrong for Fakepixel's economy),
FishOnMC and Wynncraft macros (other servers), AutoBeg (spams players), V5's visual-only modules (ESPs, HUD, GIFs, music, Discord).

## Notes
- Main macros run one at a time (starting one stops the other). Helpers (Auto Experiments, Auto Harp, Auction Helper,
  Kloon Hacking, Scheduler...) run alongside anything.
- Each macro can get its own on/off key: Controls -> Key Binds -> **Macro Hub**.
- **Failsafe:** main macros stop (anvil sound) on an unexpected teleport, a camera move that isn't the bot's, or death.
- Garden jobs run at the farm's rewarp end point (Rewarp must be on) - turn them on in the Farming Macro's settings.
- Macro Scheduler: turn it on, then start a macro. It disconnects for breaks and reconnects to the same server; set the
  rejoin command (default `play skyblock`) to whatever Fakepixel uses.
- Settings save to `config/macrohub.properties`.
- **Something not working?** Type `/macrohub debug` where it goes wrong (open a menu within 5 s for the second dump), then send `logs/latest.log` or `config/macrohub-debug.txt`.

**Install:** remove the separate `ghostbot`, `slayerbot`, `autominer`, `powderassist`, `wardrobekeys`, `freelook` and `waypointer` jars first.
Needs Fabric API; Mod Menu is optional. Untested on Fakepixel: coordinates, menu names and NPC names come from
Hypixel and may differ.

Using macros breaks the rules of most servers and can get your account banned. Use at your own risk.

## Credits
Contains code ported from **V5** (https://github.com/V5-Client/V5, GPL-3.0), by the V5 contributors: pathfinding (A*),
path walking, rotations, and every macro listed under "V5 ports". Because of that, Macro Hub as a whole is licensed
under GPL-3.0 (see LICENSE).
