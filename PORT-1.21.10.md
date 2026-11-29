# Waypointer 1.8.6 for Minecraft 1.21.10 (unofficial port)

This is Waypointer 1.8.6 by Babbur (https://github.com/ethanrjs/waypointer, GPL-3.0-only),
built from the upstream commit that produced the official 1.21.11 release
(f6372fbb1954ffbcaf2dbb47d8919742e1c5ec6e, "Match SkyHanni export format on 1.21.11"),
changed to build and run on Minecraft 1.21.10. It is not an official release; please don't
report problems with it to the Waypointer author.

## What changed for 1.21.10
- `Identifier` is called `ResourceLocation` in 1.21.10 (Mojang renamed it in 1.21.11).
- Render types are built with 1.21.10's `RenderType.CompositeState` instead of 1.21.11's
  `RenderSetup` (WaypointerRenderPipelines, new access-widener entries).
- 1.21.11 stores a width on every line vertex; 1.21.10 has one width per render type. Lines are
  now recorded and replayed grouped by width into per-width render types (LineRecorder,
  RenderSubmission, RenderHelpers).
- Camera vectors: `leftVector/upVector/forwardVector` -> `getLeftVector/getUpVector/getLookVector`.
- Widgets draw in `renderWidget` (1.21.11 renamed it `renderContents`).
- Hypixel Mod API is optional ("suggests" instead of "depends"). Without it, Waypointer finds
  your location from the sidebar, which also works on servers like Fakepixel that don't send
  Hypixel Mod API packets.
- Island-wide waypoints without the Hypixel Mod API: the sidebar names the area you're in
  ("⏣ The Mist"), not the island, so upstream made every area its own zone. Area names now map
  to their island (core/IslandAreas), the tab list's "Area:" line is used when present, an
  unknown area name keeps the island you were on, and groups saved under an area name before
  this change show anywhere on that island.

## License
GPL-3.0-only, same as upstream (see LICENSE). Source for this port:
https://github.com/thatguy9538/autominer/tree/waypointer
