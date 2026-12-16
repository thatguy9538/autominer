# Macro Hub 1.0.0 (Fabric 1.21.10)

Every macro in one mod, with one panel to run them all. Made for Fakepixel SkyBlock.

**Open it:** Right Shift, `/hub` (or `/macrohub`), or Mod Menu → Macro Hub → configure.

| Category | Macro | What it does |
|---|---|---|
| Combat | Ghost Bot | Clears ghosts anywhere in the Mist, optimal kill order, V5 pathing & camera |
| Combat | Slayer Bot | Starts quests, kills mobs and the boss, restarts |
| Mining | Commission Bot | Does Dwarven commissions (etherwarp optional) |
| Mining | Auto Miner | Mines the blocks you pick |
| Mining | Powder Assist | Hardstone/gemstone mining, chest solver, ESP |
| Farming | Farming Macro | V5's 14 farm patterns, rewarp to /warp garden |
| Foraging | Foraging Macro | Finds, walks to and chops logs |
| Other | Auto Experiments | V5's Chronomatron / Ultrasequencer / Superpairs solver |
| Other | Wardrobe Keys | A key per wardrobe slot |

- Only one main macro runs at a time (starting one stops the other). Auto Experiments can run next to anything.
- Each macro can get its own on/off key: Controls → Key Binds → **Macro Hub**.
- **Failsafe:** every macro stops (with an anvil sound) if you're teleported unexpectedly, if your camera is moved by something other than the bot, or if you die.
- Settings save to `config/macrohub.properties`.

**Install:** remove the separate `ghostbot`, `slayerbot`, `autominer`, `powderassist` and `wardrobekeys` jars first; Macro Hub contains all of them and won't load next to them. Needs Fabric API; Mod Menu is optional.

Using macros breaks the rules of most servers and can get your account banned. Use at your own risk.

## Credits
Contains code ported from **V5** (https://github.com/V5-Client/V5, GPL-3.0), by the V5 contributors: pathfinding (A*), path walking, rotations, jumps and recovery (Ghost Bot `v5` package), the farming patterns (`FarmingMacro`), and Auto Experiments (`ExperimentsMacro`). Because of that, Macro Hub as a whole is licensed under GPL-3.0 (see LICENSE).
