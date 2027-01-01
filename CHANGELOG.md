# Changelog

Notable changes to RTX Remix for Minecraft, newest first. Changes that a
player, a map author, or a contributor would notice go here; internal
refactoring does not.

The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and the project uses [Semantic Versioning](https://semver.org/spec/v2.0.0.html).
The version in a release is the `mod_version` in `gradle.properties`, and it is
also part of every mod file name.

## Unreleased

## 0.4.0-pre.18-mc26.4.1 - 2027-01-01

### Changed

- This build is for Minecraft 26.4.1. It needs Fabric Loader 0.20.1 or later and
  Fabric API 0.170.1+26.4.1 or later, and works with Sodium 0.9.4, Distant
  Horizons 3.5.0, ImmediatelyFast 1.18.1 and Physics Mod 3.2.8 for that version

## 0.4.0-pre.18 - 2027-01-01

### Fixed

- RTX starts on Windows 10 again. The runtime in 0.4.0-pre.16 and 0.4.0-pre.17
  came with an `rtxio.dll` that loads on Windows 11 only; NVIDIA's fixed version
  of that file now ships in its place (#46)

## 0.4.0-pre.17 - 2027-01-01

### Changed

- When the RTX Remix runtime cannot be loaded, the log gives the Windows error and
  the version and place of the C++ runtime in use, which tells an old Java from a
  missing file (#46)
- Sodium 0.9.3 and 0.9.4 are supported beside 0.9.2; the game refused to start
  with them
- Distant Horizons 3.5.0 is supported beside 3.4.1: zooming in no longer makes it
  build detail it drops again a moment later

### Fixed

- When the mod could not unpack its runtime and an earlier release's stayed,
  Minecraft crashed at startup; it now starts without RTX and the log says why

## 0.4.0-pre.16 - 2026-12-24

### Added

- Draw Cancelled Blocks, Debug settings: draws every block as Minecraft's
  model, even one another mod draws its own way, to show whether a missing
  block was left out for that mod (#35)
- Underwater Torches, in the new Held Lights group of the Lighting settings:
  keeps a held torch burning under water. It is the switch
  `/rtx heldlights underwater` flips, and the choice is now saved with the
  other settings (upstream #123)

### Changed

- The RTX Remix runtime moves to 2555bbc3, a build with dxvk-remix main merged
  in, and the mod to its Remix API, 0.19.0 (upstream #132, #160)
- The developer tools require Pillow 13.0, which fixes the CVEs reported
  against 12.3 (upstream #120)
- The runtime's crash reports name this mod, its version and build, the
  Minecraft version and the loader, instead of javaw.exe (upstream #133)
- Lit windows and other glowing blocks keep their brightness at a distance and
  seen from the side, where they used to dim, so a city at night looks brighter
- The light in the fog is sampled on 64 depth slices instead of 128, which saves
  about 1.6 ms a frame at 4K on an RTX 5090 in a city on a rainy night

### Fixed

- Glowing blocks seen edge on, such as a floor of sea lanterns at eye level, no
  longer draw as a red line
- Distant ground keeps its colour: far grass no longer turns brown or red, nor
  sand and concrete dull, from the block textures packed beside theirs
- Distant Horizons: strongly coloured blocks keep their colour in the nearest
  LODs. Orange wool showed olive there, since its red was cut off
- After a teleport or a join, the ground around you no longer stays missing, or
  shown as Distant Horizons' LODs, until the rest of the view has loaded
- Rain splashes and dripping water are blue again instead of black under a rainy
  sky
- Unbound clouds no longer turn flat white now and then, which lasted for as long
  as the view was held still
- At night, distant buildings behind a row of lamps fade into the dark sky beside
  them instead of standing out as pale outlines through the lamps' glow
- At night, distant lamps and lit windows shine through haze and rain instead of
  fading out with the land around them
- A beacon's beam no longer tints the Unbound clouds, nor outlines them in blue,
  around it and wherever you look afterwards
- Better End: its End sky no longer draws over the terrain and your hand with
  RTX on. While RTX is on, the End shows this mod's own dark sky instead of
  Better End's nebula (#49)
- The End no longer shows a black sky when a world is joined there right after
  the game starts; it stayed black until the next change of dimension (#49)
- Physics Mod: blocks it swings, such as doors, trapdoors, vines, tall grass and
  flowers, chains and hanging signs, are no longer drawn twice, once standing
  still in the terrain and once moving. The same holds for fire under its fire
  effect, and for any mod that takes a block's drawing over at the head of the
  block renderer (#35)
- Physics Mod: pieces of broken glass, ice and other see-through blocks show
  through as the placed block does, instead of turning opaque (#35)
- Physics Mod: the grass and flowers it swings let sunlight through as the
  placed plants do, so with a pack that gives them subsurface scattering they
  no longer show as a darker, bluer patch around the player (#35)
- Distant Horizons: glowing blocks in the nearest LODs glow only where the
  texture pack's emissive maps make the placed block glow, so a lantern's
  flame glows and its frame does not. Their colours match the placed blocks
  too: lava, glowstone and shroomlight had lost some of their red (#46)
- Open water no longer shows blotchy reflections at low angles: its normal map
  is written in the form the runtime reads, which read every wave mirrored and
  at 0.7 of its slope (upstream #161)
- With a launcher that starts the game outside its game folder, the runtime
  reads the mod's rtx.conf and keeps its logs and caches in the game folder
  (upstream #117)
- A beacon's beam glows at night instead of turning as dark as the sky behind
  it (upstream #66)
- Reloading resources no longer leaves unused copies of every block texture in
  video memory (upstream #121)
- An install interrupted part way no longer leaves a cut-off shipped file that
  later launches keep as if it had been edited (upstream #103, #122)
- LabPBR normal and specular maps are kept out of every atlas, not only the
  block and item atlases, so they no longer tint particles and entity textures
  beside them at a distance (upstream #114, #131)
- Far from spawn, where the scene origin moves every few thousand blocks, the
  indirect light no longer starts over at each move: the runtime moves its
  scene and history along (upstream #136)
- Water in a cauldron stays still instead of rippling like open water
  (upstream #163)
- A held torch whose flame is out, under water or after Toggle Held Lights, no
  longer shows its head glowing white (upstream #123)
- Glass, stained glass, glass panes and ice held in the hand, lying on the
  ground or in an item frame let the light through as their placed blocks do
  and take their placed block's tint, instead of drawing as an opaque frame.
  They had lost their placed block's material in 0.4.0-pre.8
- Physics Mod: its rain slants in the wind with RTX on as it does with RTX off,
  instead of lying across the sky. Every particle is drawn as it draws itself,
  so another mod's particles that turn their own way keep it too
- A Copper Beacon held in first person shines from the beacon in your hand,
  centred where you look, instead of from beside you with its spot cut off.
  It had lost its place in 0.4.0-pre.8
- At night and in the End, the ground no longer turns half as dark once you
  are a few thousand blocks from spawn: the sky's soft light stays over you
  wherever you go
- Reloading resources no longer adds to GPU memory each time. The textures of
  each rain's puddles, and of the sky after a change of dimension, are reused
  the same way (upstream #172)
- With DLSS Frame Generation on, a held torch no longer throws a ghost flame
  between the hands, and a beacon's beam no longer tears for a frame every two
  seconds. In a world older than a few hundred days, held flames and smoke move
  smoothly instead of in steps (upstream #171)
- Lights below no longer all go out when you stand on a block or a small
  platform high in the air with nothing else around it (upstream #151)

## 0.4.0-pre.15 - 2026-12-18

### Added

- Physics Mod and Physics Mod Pro 3.2.8: block and mob pieces, ragdolls and
  Physics Mod's 3D particles are path traced with shadows and reflections,
  instead of being drawn flat over the image. A piece that fades out shrinks
  away instead. Physics Mod's snow, smoke, fire, ocean and liquids are still
  drawn over the image (#35)

### Fixed

- Distant Horizons: glowing blocks in the nearest LODs, such as redstone lamps,
  glowstone, lanterns, campfires and lava, show their textures as they glow,
  instead of glowing as plain bright boxes (#46)
- Block lights fade out over the last part of their reach and before the light
  cull distance instead of going out at once, so the light on the ground around
  a lamp no longer cuts off as you move away from it, most plainly at
  Minecraft's render distance beside Distant Horizons' terrain, whose lamps
  only glow (#46)
- Unbound clouds: the sky right beside land, trees and buildings shows the
  Unbound clouds too, instead of the runtime's paler clouds, which outlined
  everything against an overcast (#42)
- OrthoCamera: turning the view no longer smears the image for as long as it
  turns. The runtime took the far camera's swing for a camera cut every frame
  and dropped the denoiser's history; a new conf layer,
  `confs/orthographic_camera.conf`, prevents that (#34)
- OrthoCamera: views zoomed far out keep their parallel look. The camera now
  stands up to 65,536 blocks back instead of 8,192, so a view up to about 1,000
  blocks tall shows no perspective (#34)
- Spatial GUI: with RTX on, your player stays in the path-traced scene while a
  screen is open, with its shadow, instead of being drawn flat over the image.
  Spatial GUI's Player in Front of Screen and Blur World Background then stay
  off, as they do with a shader pack (#45)

## 0.4.0-pre.14 - 2026-12-16

0.4.0-pre.13 was withdrawn within the hour of its release: with Distant
Horizons 3.4.x it drew long green lines across the view, from flowers and grass
in the nearest LODs, whose model corners it put 65535 blocks away. This release
fixes that and replaces it.

### Added

- Distant Horizons: nearby LODs show blocks in their real shape, such as
  torches, flowers, fences and stairs, cut out where their textures are clear,
  and water with its lowered surface, as Distant Horizons 3.4.0 draws them (#46)
- Flashback: players and entities hidden in Flashback's replay editor stay
  hidden with RTX on, in reflections and shadows too, from Flashback 0.43.6 on
  (#38, by donotbanthisaccount)

### Changed

- Distant Horizons: 3.4.0 or later is needed for the full LOD terrain. Its
  terrain, textures and beacon beams are now taken through its public render
  API, so a later release keeps working as long as that API stays. With 3.3.x,
  LOD terrain is built from its public data instead, nearer and without its
  textures. 3.4.1 is the tested release: with any other, zooming in raises the
  LOD detail at once instead of only once the zoom has been held (#46)

### Fixed

- Distant Horizons: the distant beacon beams of a dimension no longer stay in
  view after moving to another dimension (#36)
- The Unbound clouds no longer stay in the sky of the Nether and the End after
  a visit to the Overworld (#43)
- Resizing the window, or switching between fullscreen and a window, no longer
  takes away the Unbound clouds, the haze over distant land and the clouds'
  shadows until the game restarts (#44)
- With the Unbound clouds, the edges of trees and hills against the sky no
  longer flicker with white specks, most visibly under an overcast with DLSS set
  toward performance (#42)
- The images shared with the runtime are imported as the dedicated allocations
  they are, which Wine and Proton need: there the world was reported to show
  upside down with no UI (upstream #100, by Sam Bourne)

## 0.4.0-pre.12 - 2026-11-29

### Added

- A dimension with the Overworld's sky but no time of day of its own, as some
  mods add, can run the Overworld's day or hold the sky at a chosen hour:
  Clockless Time, under Sky on the Lighting page. Only what you see changes; the
  server keeps its own time (#37)
- Distant Horizons: beacon beams past the render distance show with RTX on, as
  do other boxes the mod or its add-ons draw through its API (#36)

### Fixed

- Taking damage tilts the view, and walking bobs it, as they do without RTX. A
  camera mod that moves that view, such as Camera Overhaul or Shoulder Surfing,
  moves the path-traced world with it, and the lens effects and the rain follow
  it. Items in the hand follow the view, including a roll, and bob with the walk.
- Standing in a nether portal warps the view, and a nausea effect such as a
  pufferfish spins it, as they do without RTX, the rain included. The lens's
  flares are left out while the view is warped, since they cannot follow it.
- Looking through a mob in spectator, or through a freecam mod, keeps the world
  visible.
- A frame the runtime finishes without a new picture, as it can while shaders
  compile on a world's first load, shows the last finished picture, lens effects
  and rain included, instead of the previous one turned upside down under the
  hotbar and chat.
- Trimmed armour, the dyed leather helmet, tunic, pants and boots, and dyed
  leather horse armour no longer render black with RTX on, with a pack that ships
  its trims already coloured, such as SPBR, too. The trim and leather's undyed
  details now lie on the armour as decals, and horse armour's straps are painted
  into its dyed layer (#39)
- With Shoulder Surfing's player transparency on, iron armour no longer vanishes
  and netherite no longer turns pink with RTX on. The fade near the camera does
  not show with RTX on, as for the player's skin (#40)
- Horse armour shows the horse through its holes, as without RTX, instead of
  black patches at the chest and the neck (#41)

## 0.4.0-pre.11 - 2026-11-15

### Added

- An orthographic view from another mod, such as OrthoCamera, shows with RTX
  on. The runtime cannot trace a parallel projection, so the mod draws the scene
  from far behind the camera through a narrow field of view, which comes within
  a few hundredths of the game's own orthographic view. That view has no
  fog, no lens effects and no rain streaks, and clouds between the far camera
  and the scene cover it as they do without RTX. Under a roof, such as the
  Nether's, the view shows the top of the roof, as the game does without Sodium (#34)

### Changed

- The water's wave normals are computed when the game starts, in about a second,
  and no longer shipped as a 160 MB texture: the download is about 145 MB
  smaller, and `textures\water_normals_flipbook.dds` is removed from the game
  folder on the next launch. The water looks the same. After upstream's
  generator (NVIDIAGameWorks/rtx-remix-minecraft#106)

## 0.4.0-pre.10 - 2026-11-14

### Fixed

- With a light in hand, the player's shadow and reflection stay where the player
  is and follow the view smoothly. The hidden body was held about a third of a
  block behind and jumped in steps as the view turned (#33)
- Item pickups, the elder guardian's warning and particles a mod draws in a group
  of its own show with RTX on. Every particle group but the one Remix draws was
  left out of the image

## 0.4.0-pre.9 - 2026-11-13

### Added

- Distant Horizons: with a release other than 3.3.4, LOD terrain is built from
  Distant Horizons' public data, out to 4096 blocks and coloured by block and biome
  rather than with its textures, instead of none at all. 3.3.4 keeps the full LOD
  terrain

### Changed

- Distant Horizons: its renderer is captured only with Distant Horizons 3.3.4, the
  release the capture was written against. With another release the game starts,
  logs a warning and keeps Distant Horizons' own drawing off the path-traced image,
  where a changed internal could stop it while loading

### Fixed

- The debug world (Debug Mode world type) renders. A copper beacon whose facing lies
  on its mount's axis, a state only commands and the debug world make, failed every
  frame, and the picture stayed upside down and doubled
- A frame that fails before it reaches Remix shows nothing of the world rather than
  the previous frame turned upside down, and its error is logged once rather than
  every frame

## 0.4.0-pre.8 - 2026-11-13

### Changed

- Entities, block entities and the first-person hand are captured after vanilla's
  own render queue and feature renderers have processed them, so what another mod
  adds there is drawn without code written for that mod

### Fixed

- With Entity Model Features and a player model pack such as FA+Player, the
  player's body animates with RTX on as it does without, and a held gun sits in
  the animated hand (#29, #30)

- Distant Horizons: LODs take the textures of a resource pack chosen inside a
  world. They kept the old pack's until the world was entered again, and could
  show the wrong texture on a block (#25)

## 0.4.0-pre.7 - 2026-11-12

### Fixed

- A Figura avatar (NoFigura) shows in the path-traced world, with the text,
  items and blocks a script attaches to it, and hides the vanilla player where
  it asks to. With RTX on, the player drew with the vanilla model and skin and
  the avatar did not draw at all (#30)

## 0.4.0-pre.6 - 2026-11-12

Tagged but not published; its change is in 0.4.0-pre.7.

## 0.4.0-pre.5 - 2026-11-11

### Changed

- The recommended JVM arguments run ZGC on the fixed 16 GB heap, touched up
  front, with compact object headers and string deduplication. Over a 4K city
  flight on an RTX 5090 the slowest frame fell from 77 ms to 51 ms and the 99th
  percentile from 31.7 ms to 29.2 ms; G1 had paused up to 82 ms.
- Solid blocks that a pack gives subsurface scattering, such as quartz, take
  sharp shadows and the water's caustics, as other blocks do. They used to
  blur every shadow on them, and a torch behind a wall of them made it glow.

### Fixed

- A world with very many lights no longer slows down as they load. In a city
  of some 290,000 light blocks the frame time climbed from 8 ms to about 27 ms
  over the first four minutes and stayed there, with the GPU a third idle;
  it now holds at 8 ms. The lights drawn are the same, and all of them are
  known within seconds of arriving instead of over minutes.
- With Distant Horizons, a short look through a sight, spyglass or zoom no
  longer rebuilds the distant terrain in view. Its finer detail for a zoomed
  view arrives once the zoom has been held for two and a half seconds and
  stays for ten seconds after.
- With Distant Horizons' LOD terrain, the sky seen through stained glass or
  water keeps its tint instead of showing through untinted.
- The Unbound clouds seen through stained glass, ice or water show as the
  runtime draws them, tinted with the sky behind, instead of white over it.
- Under water, the caustics on a pool's walls no longer break into fine vertical
  stripes.
- A world entered with the camera under water (with Sodium), in lava or in
  powder snow no longer draws the whole view black until the camera leaves it.
- Looking through glass that touches water, or through two kinds of glass side
  by side, shows what lies behind: the faces they share no longer cross, so the
  view through a glass tank of water no longer breaks into dark patches and
  folded sky, and a stack of different colours tints with every one of them.
  After PurrsianMilkman's Glass Layer Gap.
- A mod that rolls the camera, such as Do a Barrel Roll in elytra flight, rolls
  the path-traced world as well; the world used to stay level while the clouds
  turned (#28).
- A first-person model another mod draws with its own renderer, such as a gun
  from Timeless and Classics Zero, shows in the hand as it does without RTX. It
  was missing or drew many times too large and turned with the view, and a
  model of more than about a thousand faces was cut short. Such a gun also
  shows in the hands of players seen from outside (#29).

### Added

- LOD Light Glow and LOD Light Fade (Performance) set how lights in distant
  Distant Horizons terrain glow. Glow is how strongly torches, lamps and other
  lights glow there, 0.2 of their glow nearby as before, down to none. Fade is
  the dimming of far lights that 0.4.0-pre.4 brought, now a switch: off,
  lights glow the same at every distance, so a city seen from above keeps its
  lights, while far ones show as glowing boxes again (#23). Glow replaces the
  `rtxremix.lod.lampEmission` JVM property.
- Sun Size (Lighting) widens the light of the sun and the moon so the edges
  of their shadows soften, without lighting more. Glass Block Depth
  (Materials) sets how strongly a block of glass tints what lies behind it.
  Both start at the look as before, after PurrsianMilkman's settings.
- Distant Horizons LODs show block textures when its LOD Textures option is on,
  as they do without RTX, instead of one flat colour per block (#25).
- Powered redstone dust glows in its own colour and fades as the signal
  weakens. A full signal stays at full brightness, and unpowered dust stays
  dark. Dust from a 128x pack is cut so a crossing does not glow as a solid
  square, and a layer the cut cannot split stays dark instead of lighting the
  whole block face.

## 0.4.0-pre.4 - 2026-11-08

### Changed

- Torches, lamps and other lights in distant Distant Horizons terrain fade
  with its detail: the nearest LODs keep their glow, and coarser ones, which
  draw a light as a box several blocks wide, give off one block's light over
  that box, so far rooftops no longer glow white. The rule needs no list of
  blocks, so modded lights follow it too (#23).

## 0.4.0-pre.3 - 2026-11-04

### Added

- Puddles in Dry Weather (Materials) keeps rain puddles on the ground when it
  is not raining, with still water (#24).

### Changed

- Above ground, unlit caves deep in distant terrain are left out of the
  path-traced scene, which saves GPU memory and acceleration-structure work;
  they come back once you go underground (#21).

### Fixed

- Glass, stained glass, glass panes, ice, slime and honey resting on a solid
  block now tint the surface under them and no longer look half clear, the
  same as when they stand a block above it.
- Far from spawn (tens of thousands of blocks out), the ground under leaf litter
  no longer shows through, grass block sides no longer mix their two textures,
  seams no longer open between blocks, and the first-person arm no longer
  shakes. The sky's ambient light also keeps lighting the world there (#22).
- Distant Horizons: torches and other glowing blocks beyond the vanilla
  render distance glow softly instead of lighting whole rooftops white at
  night; lava keeps its full glow (#23).

## 0.4.0-pre.2 - 2026-11-03

### Added

- On Windows, avoid Vulkan startup failures on systems that cannot share the
  game window. The original presentation mode remains available through a
  launch argument; a mistyped value warns and uses the default.
- With Sodium 0.9.2 installed, terrain is captured for path tracing through its
  optimized chunk builder. Sodium remains optional; other versions prevent
  Minecraft from starting because their capture APIs are untested.
- With ImmediatelyFast 1.17.1 installed, maps and cached sign text appear in the
  path-traced image while its optimizations stay enabled. Other versions warn
  and skip the map/sign adapter; their rendering remains untested.
- Rain falls through leaves here and there instead of stopping at every
  treetop.
- A debug view, Show Dome Clouds Only, leaves the Unbound clouds as RTX Remix
  draws them, to tell whether a flaw comes from the per-pixel clouds.

### Changed

- A lightning bolt flashes over the whole land and sky, day or night, instead of
  lighting only the ground beside the strike; the camera's exposure no longer
  cancels the flash.
- Terrain appears much sooner when many chunks load at once, such as when Bobby
  loads its cached chunks while you fly.

### Fixed

- With Bobby, flying on no longer breaks the terrain into chunk-sized squares
  of wrong textures, black blocks and land drawn in the wrong place: chunks it
  keeps beyond the render distance are no longer kept in the path-traced scene.
- With Sodium, building a chunk whose blocks draw through the Fabric renderer,
  as Continuity's connected textures do, no longer crashes the game.
- Seen from under water, a dirt path's sides no longer show through.
- End portals and gateways show vanilla's drifting starfield instead of a dark
  plane, with the stars glowing; a portal's stars lie at different depths, so
  it looks deep as you move.
- Distant land, such as Distant Horizons' LOD buildings, no longer shows through
  a nearby torch's glow as pale outlines at night, and the torch's flame no
  longer vanishes against it.
- At night the Unbound clouds keep one colour wherever you look: the aurora and
  the moon's glow no longer tint them green, purple or pale, the moonlight no
  longer leaks through their edges in blocks, and a fire burning behind a hill
  no longer lights a disc of sky over the clouds above it.
- After jumping the time of day, the Unbound clouds no longer turn orange and
  blue for a moment before settling.
- Beyond the vanilla render distance, Distant Horizons' glass is see-through
  instead of solid pale blocks, and lava and glowing blocks such as glowstone
  glow.
- With Continuity, connected-texture packs such as Patrix keep their normal and
  specular maps on every block face, and rain puddles no longer show the pack's
  "enable connected textures" placeholder text.

## 0.4.0-pre.1 - 2026-11-01

A pre-release: lightning that lights the clouds and the ground, rain puddles
reworked, a brighter rain sky, a setting for how much memory Distant Horizons'
LOD terrain may use, and fixes for yellow lines at night and torch glow.

### Added

- Lightning lights the ground around the strike for a moment, and with Unbound
  clouds lights the cloud around the bolt from within, brightest where it
  reaches into the cloud and fading over the deck around it.
- LOD Memory, a Distance & Culling setting: how much mesh data Distant Horizons'
  terrain may hold for path tracing, from 256 to 4096 MiB, or Unlimited.
- Puddle Amount and Puddle Reflection, Materials settings: how much of the
  ground rain puddles cover, and how strongly their water reflects, from clear
  water's faint reflection up to a mirror.
- A Debug page in the settings, for views that help find rendering problems.
  Show Puddle Mask paints rain puddles red by how much water stands there.

### Fixed

- A torch's glow over the sky is no longer a deep red ring that stops at the
  skyline, and with Unbound clouds the clouds around a torch no longer turn
  pink or red.
- At night, thin yellow lines no longer glow on block sides and plants that
  line up with the camera, which showed most from high up as lines running
  straight down along the world's X and Z axes; a surface seen edge on took
  the averaged glow of every lamp, torch and lava texture.
- In rain the sky shows as grey overcast brighter than the ground instead of
  as dark as a thunderstorm's; the rain fog is thinner. A thunderstorm keeps
  its darkness. An existing install keeps its own `weather/rain.conf`; delete it
  to take the new default.
- Lightning bolts are drawn in thunderstorms again, glowing and lighting the
  ground around the strike; they had been dropped from capture.
- With Distant Horizons, the LOD terrain holds 2048 MiB of meshes by default
  again, as before 0.3.0, so on graphics cards with 8 GB of memory a higher
  Distant Horizons quality no longer shrinks it to the ground around you.
- With ScalableLux installed, receiving a chunk no longer fails: its light
  engine has no vanilla sky-light source table, and the mod now leaves such
  chunks to it.
- With Unbound clouds, the glow of a torch or lamp near the camera now spreads
  over the clouds as it does over the sky, instead of stopping at them with a
  dark outline.
- Rain puddles' reflections grow gradually from their edges to a mirror in the
  middle, instead of a water surface appearing suddenly on dry ground; the
  ground around them grows wet and a little darker; puddles cover less of the
  ground; and
  puddles grow and dry smoothly instead of in visible steps, without the short
  stutter each step used to cost.
- Puddles no longer have waves: the rain ripples them with smaller, more
  numerous rings, and once it stops they lie still like mirrors. Rivers and the
  sea keep their waves.
- With Unbound clouds, the sky no longer turns into completely different clouds
  every so often as the wind carries them, or when the rain ends.
- With Unbound clouds, their shadows no longer turn the view blue, and no
  longer slide across the land while you turn the camera.
- Caustics stay on the floor of shallow water right below you instead of
  disappearing within a block and a half of the camera.
- With Unbound clouds, the sky no longer jumps slightly brighter or darker every
  few seconds while you walk.
- What other mods draw in the world, such as Litematica's selection boxes,
  MiniHUD's overlays and Axiom's tool previews, shows over the path-traced
  image, hidden behind blocks as without RTX.
- Mobs from GeckoLib mods that draw a layer over the body, such as a pet's
  armour slot, are no longer black.


## 0.3.0 - 2026-10-28

Water caustics, skies that change from day to day, a much lighter lens, and
fixes for Distant Horizons' LOD terrain flickering and leaving holes. The same
changes went out the same day as the pre-release 0.3.0-pre.1.

### Added

- Water Caustics, a Lens setting: on the floor of sunlit water, up to about
  250 blocks away, light that the waves gather plays in a moving web. It fades
  with depth, so no line marks where it ends; a low sun draws it out along its
  direction, and it stays on floors seen at a glancing angle and on the
  shallows by a shore. Terrain and passing clouds shade it, and it fades as the
  sun sets or the rain comes.
- The Unbound sky varies from day to day: some days bring more cumulus, others
  a thicker altostratus, and the sky clouds over before the rain and clears
  after it. In single-player the clouds gather ahead of the rain.
- Rarely, on a calm day, a cloud in the shape of a creeper's head.

### Changed

- New defaults: Depth of Field 0.4, Lens Flare 0.5, Moon Intensity 0.2 and
  Cloud Coverage 0.3 of their old scales. Their sliders now read 1 at these
  defaults, so values saved for them earlier are dropped.
- Glowing blocks such as sea lanterns, redstone lamps and glowstone light their
  surroundings about as far as a torch of the same light level, instead of
  about fifteen times as much, and are drawn from about as far away, so
  hundreds of distant ones no longer fill the list of lights in use; lanterns
  shine out of their glass instead of lighting only its inside.
- The water's waves no longer repeat every ten blocks in a lattice of swells
  that stood out across open water; the surface repeats only every forty
  blocks, with no lattice.
- The lens and the Unbound clouds take far less GPU time: at 4K on an RTX 5090
  the lens went from 7 to 10 milliseconds a frame to under 3.
- With Distant Horizons, the LOD terrain's memory follows the graphics card: a
  sixteenth of its video memory, at most 2 GiB as before, so a card with less
  memory keeps less LOD terrain. Distant Horizons no longer keeps a GPU copy of
  its terrain while Remix draws it.

### Fixed

- Opening a menu while chunks are loading, the first Escape menu or inventory
  above all, no longer freezes the game, for minutes on a busy server.
- With Distant Horizons, LOD terrain no longer stays drawn over nearby land
  that Minecraft's terrain has already loaded, in worlds edited without their
  heightmaps updated either.
- The ground behind and beside you is path traced before you turn to it, so it
  casts its shadows and shows in reflections, and turning round or moving no
  longer shows holes or, with Distant Horizons, LOD terrain at arm's length
  until Minecraft builds it.
- Unbound cumulus are no longer flat-topped, sheer-sided slabs: their
  outlines change with height and their surfaces puff up, so the sky breaks
  into ragged, billowing clumps.
- Unbound clouds no longer judder while you move. The sky and its reflections
  in water stepped fifteen times a second; the clouds on screen now follow every
  frame, and their reflections thirty times a second while the camera moves.
- With Distant Horizons, the edges of the land and of the LOD terrain against
  the sky no longer flicker or show a flickering blue line, and distant land no
  longer flickers in and out of the clouds' shadows.
- With Distant Horizons, there is no gap between Minecraft's terrain and the
  LOD terrain, and the LOD terrain near you keeps its place when its memory
  budget fills; the farthest gives way first.
- The sun's flare no longer flickers.
- Seen from under water, the clouds now wobble with the waves instead of
  floating over them.
- With JourneyMap installed, villagers no longer turn black.
- Block lights on builds with open air below them, such as a platform in the
  sky or a lamp under a bridge seen from its deck, now light their
  surroundings; they glowed but cast no light.
- With Distant Horizons, distant terrain no longer flickers as it changes
  detail: the old terrain stays until the terrain replacing it is ready.
- Aerial Haze no longer fades distant land toward a sky seen earlier from
  higher up. In the rain, the land at the horizon could glow white under the
  dark overcast.
- Unbound clouds seen from above no longer turn flat white when no cloud lies
  above you, as at a low Cloud Coverage.
- At a low Cloud Coverage, sparse Unbound clouds no longer stand up as walls
  under flat tops.
- At night, Unbound clouds no longer show pale rims along their edges or a
  white band at the horizon, and no longer take on the colour of nearby lamps:
  the sky behind their thin edges is the sky beside them, with the moon's glow
  only around the moon.
- Unbound clouds no longer show pale or dark rims, or pale wisps beside them,
  where the sky is brighter on one side than the other, as toward the moon or
  the sunset.
- The glow around lamps, glowing blocks and the moon lies over Unbound clouds as
  it does over everything else; it stopped at the skyline.
- With Distant Horizons, arriving somewhere new or flying fast no longer opens
  pits in the ground where the LOD terrain gave way before Minecraft's terrain
  was drawn there.

## 0.2.1 - 2026-10-26

The fork's own look since 0.2.0: sky, clouds, lens, LOD terrain and rain, and
a much lighter frame in places full of lights.

### Added

- Sky Appearance settings: saturation, sunset warmth, sun glare, rainbows
  after rain, star brightness, high cirrus and northern aurora.
- Two cloud styles. Reimagined draws large rounded blocky clouds in one or two
  thick layers. Unbound draws soft volumetric clouds out to the horizon in
  three layers, small and large cumulus and an altostratus sheet, that cast
  shadows on the land as they drift.
- Cloud coverage, speed and Unbound shape and lighting settings.
- LOD Terrain: with Distant Horizons 3.3.4 installed, its distant terrain is
  path traced beyond Minecraft's render distance, and the view fade moves out
  to its LOD radius. Experimental; needs Auto View Fade.
- Puddles on open ground in the rain: thin sheets of clear water that the
  raindrop rings ripple. They pull back from sheltered and lower ground, so a
  roof's edge leaves no straight line.
- Lens settings: a light depth of field that focuses on what the crosshair
  rests on, and lens flare from lights, such as the sun and a held torch:
  round ghosts and a rainbow ring along the line through the screen centre,
  and a starburst on the sun.
- The sun glints on rippling water.
- Aerial Haze: distant land fades into the colour of the sky, most in low
  valleys and least on high ground.
- Unbound clouds are drawn for every pixel, sharp and with the parallax of
  real clouds: you can fly into and through them, and from above you look
  down on them, with the land showing through the gaps.

### Changed

- High Cirrus is off by default. Seen from below, its streaks fanned out from
  the zenith and the sun like smears; the slider still turns it on.
- Direct sunlight is slightly warmer.
- Block lights, item lights and beacon beams are 1.5 times as bright.
- Water is clearer: a riverbed shows several blocks down, and a bright cloud's
  reflection no longer hides it in shallow water.
- Puddles reflect more of the sky, and raindrop rings land more often and
  ripple harder.
- Unbound clouds are brighter on the sun's side and greyer on the far side,
  and the bases of the cumulus are flat rather than frayed. Their sides bulge
  and round into the base instead of standing like walls.
- Rain closes the view: distant land fades into the grey of the overcast sky
  instead of standing dark against it.
- A rainy day is brighter, and a thunderstorm about as dark as rain was, so
  neither is mistaken for night.
- Where thousands of lights are in reach, as in a city lit by sea lanterns,
  the light reach shrinks until about four thousand are drawn, the faintest
  where you stand going first. The frame rate no longer sinks there, and the
  lights around you no longer go missing or leave the floor noisy. The
  `rtxremix.chunk.maxDrawnLights` JVM property sets the count.
- The lens effects take half the GPU time with Unbound clouds and aerial haze.
- Depth of field blurs half as much at the same setting.
- The daytime sky deepens to a richer blue overhead and pales to white at the
  horizon, as a clear sky does: its scattering now follows measured
  atmospheres (aerosols of an ordinary clear day, ozone, and multiple
  scattering), the glow around the sun stays close to it instead of greying
  the whole sky, and the blue overhead that the tone mapping bleaches is
  deepened back. Sky Saturation scales that, and Sun Glare now sets the glow
  close around the sun.
- Unbound clouds are lit more like real clouds: sunlit tops are bright white,
  their shaded sides cooler, and their bases grey instead of black, lit by the
  ground below and by light scattered deep inside the cloud. Sunlit clouds
  next to the sun are no longer duller than the sky behind them.
- The sun mirrored on water and puddles glows, and its glints throw streaks in
  the same six directions as the sun's starburst, scaled by Lens Flare; the
  sun's reflection is wider, and daytime bloom spreads from the brightest
  glints.

### Fixed

- Distant Horizons no longer turns Minecraft's clouds off, which removed
  every cloud while it was installed.
- Distant leaves no longer turn violet, and distant faces no longer pick up
  lines or a neighbour's glow, with high-resolution LabPBR packs. Their
  normal and specular maps stay out of the block and item atlases, and the
  atlases are stitched without a border around each sprite, which keeps every
  sprite on its own power-of-two grid so the runtime's mips never blend it with
  a neighbour. A 128-texel pack's atlases are a quarter of the size the wider
  border needed, which saves about 6 GB of video memory.
- Leaves, grass and packed ice with LabPBR subsurface scattering no longer
  glow far brighter than their surroundings at night and in the rain. The
  radiance cache no longer shades them where they are seen directly.
- `rtx screenshots refresh --resource-pack local:` accepts a pack already in
  the instance's resource packs folder.
- Unbound clouds no longer show a fine diagonal grid where the sky overhead is
  magnified.
- Seen from above the Unbound clouds, the land below keeps its colours, and
  the clouds over it are the same clouds as the ones in the sky, not a flat
  layer that appears as you climb past them.
- Distant ridges no longer show a dark outline that crawls along them against
  the sky: aerial haze now covers the pixels along a silhouette.
- In the rain, the aerial haze, the Unbound clouds over the land and the depth
  of field are no longer undone wherever rain falls.
- The aerial haze no longer flickers toward the edges of the screen while you
  look down or into trees.
- The bases of Unbound clouds near the horizon no longer show grainy patches.
- The bases of Unbound clouds overhead no longer show grain, or dark lines
  along their outlines.
- Distant towers in the rain no longer glow against the sky where lights below
  brighten the fog.
- Your own body no longer drops out of shadows and reflections where many
  entities are in view, such as rooms full of item frames.
- The sun's flare and starburst no longer shine through ceilings, glass and
  other blocks between you and the sun.
- The flare from a torch in your hand starts at the flame on screen.
- When the time of day jumps, as with `/time set`, sleeping or a camera path,
  riverbeds and shaded ground no longer keep glowing with the old daylight
  for half a minute: the runtime's radiance cache is cleared.
- Benchmarks are no longer held at 30 FPS after a minute by Minecraft's
  inactivity frame limit.

## 0.2.0 - 2026-10-25

The port to Minecraft 26.3.

### Changed

- Minecraft Java Edition 26.3 on Fabric, with Java 25.
- The game heap defaults to a fixed 16 GB.
- Changing a Block Lights multiplier updates the loaded lights in place
  instead of rebuilding all terrain, which could fill video memory.

### Added

- Raindrop rings on open water while it rains.
- Japanese translation.

### Fixed

- Distant terrain no longer shows purple tints and lines from neighbouring
  atlas sprites; every atlas sprite gets at least an eight-texel border.
- See-through sleeves on the first-person arm show the arm instead of black.
- Slab sides next to leaves or glass no longer vanish depending on the view.

## 0.1.0 - 2026-10-23

The first public release, a beta.

### Added

- Path-traced rendering of Minecraft Java Edition 1.21.1 through RTX Remix:
  terrain, entities and block entities, particles, the sky, and clouds, with
  baseline LabPBR textures built into the mod JAR through Fabric's `fabric` pack.
- Lighting that follows the game: time of day, weather, being underwater, and
  per-dimension skies, with the End's constant dark dome and a black sky with
  no ambient where a dimension has none. Map authors can give zones and biomes
  their own looks through gameplay-driven conf profiles installed beside the
  mod, with an authoring guide.
- Block lights from resource-pack rules, a Light Reach setting and an Auto
  light cull distance, flames and lights on hand-held items, and the `G` key
  to put out and relight what the local player holds.
- The Copper Beacon, a placeable and craftable directional lamp: dye and
  saturation, intensity, cone angle, redstone control, and static, rotating,
  oscillating, or patrolling motion that every player sees the same way.
- An RTX Remix settings screen in Options, a button into Remix's own Graphics
  Settings, the `/rtx` command tree, `F8` to toggle path tracing, and
  session-only quality presets through `/rtx preset <name>` or
  `-Drtxremix.preset=<name>`.
- Camera paths: record a flythrough by walking it and replay it on wall-clock
  time or one fixed step per frame. Still shots keep a pose together with its
  time of day, weather, path-tracing state, and cloud style.
- Procedural clouds, selectable in place of vanilla's.
- Steadier frames at high render distance: paced chunk delivery and unloads
  in single-player, a hold behind the loading screen after joining a world,
  and allocation-free hot paths that keep garbage collection out of the frame.
- A self-contained mod JAR that any Fabric launcher can install on its own,
  and a Windows installer for Prism Launcher and the Microsoft launcher that
  sets up Java, Fabric, the mod, and tuned JVM arguments, and repairs,
  upgrades, uninstalls, or exports an install.
- Developer tools under `tools/` through the `rtx` CLI: launching, benchmarks
  on the pinned demo world, built by [BlockWorks](https://www.blockworks.uk/),
  and the LabPBR art pack, created by an art team at NVIDIA, or on locally
  staged fixtures, JFR and Tracy profiling, and the contributor checks.
- Developer tools launch Minecraft through a Prism Launcher data folder for
  each checkout, signed in to a Microsoft account that owns Minecraft: Java
  Edition. `tools\rtx.bat prism signin` signs a checkout in, and
  `launch.jvmArgs` carries developer JVM options.
