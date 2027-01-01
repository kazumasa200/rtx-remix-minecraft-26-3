# AGENTS.md: rtx-remix-minecraft

Context for AI coding agents working in this repository.

## Project Overview

`rtx-remix-minecraft` is a Fabric mod that renders Minecraft 26.4.1 through
NVIDIA RTX Remix. It captures terrain, entities, particles, sky, and clouds from
the client and submits them to the Remix runtime as a path-traced scene. The
Java facade and JNI bridge are tracked under `rtxremix-java/`; the native
runtime and the Remix C API come from dxvk-remix. A change often spans all
three layers.

This is a fork that ports the upstream 1.21.1 mod to Minecraft 26 and adds its
own rendering features. Its main line is the branch `26.3`; this branch (`26.4`)
carries it to Minecraft 26.4.1. Changes that are not about 26.4.1 land on `26.3`
and are merged into this branch, never the other way. Its installer names the Prism
instance and the launcher profile after 26.4.1, or it would move a 26.3 instance and
its worlds to the new version. `PORTING.md` (Japanese) records what
the port changed and why, feature by feature. It is ignored by git because it
holds machine-local paths, so it exists only in the maintainer's checkout.

## Source Of Truth

Prefer these sources in this order:

1. source under `src/main/java/`
2. `build.gradle`
3. the Architecture section below
4. `README.md`, the guides under `docs/`, and the local `PORTING.md` where it
   exists

This file must describe the code as it is. When you find it disagreeing with the
code, report the mismatch to the user and rewrite this file to the newer state
in the same change; do the same for the guides under `docs/`. Never work around
a stale sentence silently.

There is deliberately no standalone architecture document. One existed and went
stale faster than the code it described. Code standards and review expectations
are in [CONTRIBUTING.md](CONTRIBUTING.md) and apply to agent-written code too. A
subdirectory may carry its own `AGENTS.md`; read the nearest one as well.

Mixin class names keep their 1.21.1 names so the fork diffs cleanly against
upstream: `WorldRendererMixin` targets `LevelRenderer`, for example. Comments
and guides use the 26.4.1 vanilla class names.

## Build, Run, Package, Test

A JDK 25 (with `JAVA_HOME` set, since the native build reads `jni.h` from it),
Windows, and the MSVC toolchain are required. Gradle fetches a missing Remix
runtime automatically. [Getting Started](docs/GETTING_STARTED.md) covers local
overrides.

```powershell
.\gradlew.bat build
.\tools\rtx.bat launch
.\gradlew.bat test
.\gradlew.bat package -Parch=win64
```

`tools\rtx.bat launch` builds the mod, installs it into a checkout-specific
Prism Launcher instance, and starts Minecraft through Prism. Installed Prism
reuses its normal account profile; portable Prism keeps its profile under
`run-prism/`. Use `tools\rtx.bat prism signin` with a Microsoft account that
owns Minecraft: Java Edition. See
[Getting Started](docs/GETTING_STARTED.md#sign-in-to-prism).

`classes` depends on `setupRuntime`, which compiles the JNI bridge, fetches a
missing runtime, and stages it along with `rtx.conf`, the Packman runtime
textures and the `rtx-remix/` conf payload, and migrates `run/` resource packs.
Even `test` therefore needs the C++ toolchain, PowerShell and Packman access.
`build` leaves a lightweight JAR in `build/libs/`; `package` embeds the runtime
and payload in `build/distributions/`. It verifies inclusion of every
`packaging/licenses/` file and every `packaging/rtx-remix/` file, and fails if
the runtime payload contains a Python interpreter or bindings. Staged and
packaged contents must agree with `NativeExtractor`. See
[Getting Started](docs/GETTING_STARTED.md) and [`build.gradle`](build.gradle)
for the staging inventory.

Distant Horizons is an optional compile-only dependency (Modrinth Maven, never
shipped), compiled against 3.5.0. From 3.4.0 its renderer is captured through its
public render-definition API (`lod/dh/RemixRenderDefinition`, see LOD terrain below),
which names nothing of its internals, so a later release with that API still loads.
`DistantHorizonsMixinPlugin` tells the releases apart by version and applies the two
hooks into its internals that the API has no switch for
(`rtx-remix-renderer.distanthorizons.mixins.json`): the zoom hold (`CameraZoomMixin`)
only on 3.4.1 and 3.5.0, since a mixin that no longer fits stops the game while it loads, and
the hook that keeps Minecraft's cloud setting (`MinecraftClientWrapperMixin`) on every
release, named by string with `require = 0`. A release before 3.4.0 whose public
API has the major version this mod compiles against (`DhPublicApi.API_MAJOR`) gets
LOD sections this mod builds itself from that API (`LodApiSections`, below);
`DhApiTerrain` and `DhPublicApi` name nothing of its internals. `DistantHorizonsRasterHold`
then cancels that release's own draws through its public API while Remix draws the
world: they go into the main target, which is laid over the Remix image. The API has
no switch for its fade of vanilla's terrain, so `UntestedFadeMixin`
(`rtx-remix-renderer.distanthorizons-untested.mixins.json`) stops that one, named by
string with `require = 0` so a release that renamed it still loads. Its
`renderingEnabled` config is not a way to stop it: a write through the API lands in
the saved config as `rendererMode = "DISABLED"`.

On that path `LodApiSections` chooses the sections around the camera itself, a
quadtree whose sections are 64 cells of `2^d` blocks and split while the camera is
nearer than three widths (`LodSelection`), and reads them on two low-priority threads
through `DhApiTerrain`: the API hands out every column at full detail, never Distant
Horizons' own coarser copies, so a section of the finest detail reads its 64 by 64
columns and a coarser one the column at each cell's centre. `LodColumnMesher` turns
the runs into Distant Horizons' vertex layout, so `LodTerrain` installs them as it
installs captured sections; air the sky's light does not reach hides the faces into
it, since a section otherwise held every cave wall under it, 4.5 GB over the demo
city. Colours are each face sprite's alpha-weighted average
(`BlockTextureManager.spriteColors`) times the block's tint for the biome Distant
Horizons recorded, read through a `BlockAndTintGetter` that answers only that biome
(`LodBlockColors`). Blocks with no collision and no light are left out. A replaced
section is closed once the sections over its ground are built. A chunk Distant
Horizons saves anew (`DhApiChunkModifiedEvent`) rebuilds the sections over it. It
reaches 4096 blocks at most (`rtxremix.lod.apiRadius`): over the demo city 414
sections took 40 s and 1.7 GiB, against the capture's 8192 blocks in 2.2 GiB. A
level with a ceiling builds nothing: no sky light reaches its air, and its reads
waited minutes on Distant Horizons' generation. A stop interrupts the reads in
flight for the same reason.

Sodium 0.9.4 for 26.4.1 is compile-only and never bundled, and 0.9.2 to 0.9.4 are
supported: every member the mixins name is declared alike in all three. Its conditional
`rtx-remix-renderer.sodium.mixins.json` adapts section jobs under
`terrain/sodium/`; without Sodium the vanilla capture path remains active.
Loader metadata restricts the tested API versions. The animation eligibility
override and accessor are installed only by the optional Sodium configuration.

ImmediatelyFast 1.18.1+26.4.1 is compile-only and never bundled. Its conditional
mixins and helpers are under `compat/immediatelyfast/`; see
[ImmediatelyFast Compatibility](docs/IMMEDIATELYFAST.md).
The plugin applies map/sign hooks only to 1.18.1 (including build metadata).
Other versions warn and skip those hooks; their rendering is unsupported.
Shared glyph-page mirroring stays active, and no ImmediatelyFast option is
changed. Version selection happens at startup, never per frame.

Spatial GUI is not a dependency at all. With its Player in Front of Screen or
Blur World Background on, it holds the local player back from the level render
and draws it once the frame is finished, over the Remix image and with no
shadow, so while RTX is on its own check for a shader pack answers yes
(`compat/spatialgui/`, `rtx-remix-renderer.spatialgui.mixins.json`, named by
string with `require = 0`) and it leaves both off, as it does under Iris (#45).

Better End is not a dependency either. It draws its End sky at Fabric's
START_MAIN into the opaque terrain pass with no depth test, for the terrain
drawn after it to paint over. While Minecraft's terrain draws are skipped
(`RtxRemixMod.isRasterTerrainSkipped`: Sodium's whenever it captures, vanilla's
while Remix draws the world) that terrain never comes, and the sky lay over the
Remix image, terrain and hand included, so its draw is cancelled then
(`compat/betterend/`, `rtx-remix-renderer.betterend.mixins.json`, named by
string with `require = 0`). The End then shows this mod's own sky (#49).

Physics Mod 3.2.8 for 26.4.1 is compile-only and never bundled; Physics Mod Pro
reports the same version and ships the same renderer classes. Its conditional
`rtx-remix-renderer.physicsmod.mixins.json` applies only to 3.2.8
(`PhysicsModMixinPlugin`); another version warns and draws its bodies itself.
Physics Mod draws its rigid bodies (block and mob pieces, ragdolls, its 3D
particles) through its own pipeline into the main target, which the overlay
layer laid over the image flat (#35). `compat/physicsmod/` keeps each model's
packed mesh as Physics Mod uploads it (`PhysicsWorld.stageModelUpload`, after
which it frees its CPU copy), captures every body as an owner of its own through
the entity submitter once Physics Mod has posed them for the frame
(`MainRenderer.prepareMainRendering`), one part per model so that a mob piece's
layers, a villager's type, are painted into its body texture, and skips
Physics Mod's `executeDrawCalls` while Remix draws them. A body that has moved
less than five millimetres since it was last submitted keeps its parts
(`RemixEntitySubmitter.keepOwner`): resubmitted every frame, the 1600 pieces of
six TNT cost ten milliseconds a frame. Its snow, smoke, fire, ocean and liquids
are still drawn over the image. A block it draws its own way, Pro's swinging
doors, vines and tall plants and, with its fire effect, fire, it takes out of the
terrain at the head of the block renderer, and the capture follows that (Terrain,
below), so such a block is no longer drawn twice. Its snow and snowy grass lie
only over the image, so they stay in the terrain (`PhysicsModSnow`), and the faces
it shows against them are hidden again where the snow is a whole opaque block. A
block piece takes its block's terrain layer, as a held block does, so a glass's
pieces are glass, not opaque (#35). A cut-out or solid block whose particle sprite
terrain draws with subsurface scattering marks its pieces so
(`EntityRenderContext.BLOCK_SUBSURFACE`), and they take terrain's subsurface
atlas material (`SurfaceMode.SUBSURFACE`): the grass Pro swings around the player
was lit as a bluish band against the grass beyond. A held block is not marked.

Do not run Gradle while a client from the same checkout is up: staging can fail
on locked DLLs or replace its live configuration. Stop the client or use another
worktree. Build guards should prevent a silently wrong artifact, as the
mixed-runtime-source guard does, rather than police checkout cleanliness.

Keep the unconditional tuning arguments in `loom.runs.client.vmArgs` in
`build.gradle` and `RECOMMENDED_JVM_ARGS` in `packaging/installer.ps1`
identical, and when `RECOMMENDED_JVM_ARGS` changes, append its outgoing value to
`PREVIOUS_RECOMMENDED_JVM_ARGS`. Opt-in benchmark and profiling arguments are
excluded. See [JVM Arguments](docs/TUNING.md#jvm-arguments). The Fabric API
version in `build.gradle` and `packaging/installer.ps1` must match too.

## Runtime And Install Model

The mod needs the native runtime, not only Java code, and `NativeExtractor`
unpacks the bundled payload on first launch, version or architecture change,
or when `remix-sdk/` or its `d3d9.dll` is missing. The version marker includes
the build's timestamp and commit, so every new build extracts in full once.
Deleting `.rtx-remix-version` also forces full re-extraction. Full extraction
replaces the mod-owned `remix-sdk/`, `rtx.conf`, and the shipped runtime
textures in `textures/`, leaving anything else in that folder alone, so a JAR
installed without the release installer is complete. The water normal flipbook
earlier releases shipped there, `textures/water_normals_flipbook.dds`, is
retired: every launch and `tools\rtx.bat install` remove that exact path.
With a matching marker and runtime present, launch restores a missing
`rtx.conf`, a missing runtime
texture, and any missing shipped files under `rtx-remix/` without replacing
existing files. The `rtx-remix/` payload is author-owned: existing files,
including edited confs, are never overwritten by `NativeExtractor`, even during
full extraction (`tools\rtx.bat install` does overwrite shipped payload files in
a development instance). Deleting a shipped conf restores its default on the
next launch. A missing or unacquirable `water.conf` prevents renderer
initialization and the error names the file; any other conf that fails to
acquire is skipped with a warning naming it, and `/rtx conf reload` retries it.
The runtime takes an unknown option name in a conf or a `SetConfigVariable` call
without a word, so once it has started, every option the mod sets in its code,
`rtx.conf` and its shipped conf layers is resolved and each unknown name logged
(`RuntimeOptionCheck`): a runtime move that renamed one would have left it
silently unapplied.

The runtime resolves `rtx.conf`, `dxvk.conf`, its `rtx-remix/` folder, its
caches, and its dump files against the process working directory, which a
launcher need not set to the game directory. When the two differ,
`RuntimeHome` (upstream #117) moves each of those into the game directory
through the environment variable the runtime reads it from, set in the process
before the runtime loads, and leaves alone a variable the process started with.
The bridge's `crash\` folder is always under the game directory. `user.conf`
and `imgui.ini` have no such variable and stay in the working directory; a
`user.conf` in the game directory that will not be read is logged. Prism and the
installer's Microsoft profile start the game in its own directory, so nothing
is set there.

Baseline LabPBR textures live in `src/main/resources/assets/` and load as the
mod's own resource pack, `rtx-remix-renderer`, below user packs: Fabric API for
26.4.1 lists each mod's resources as a pack of its own, and the `fabric` id the
tools still write into `options.txt` no longer exists, so the game drops it with a
warning at launch. Development setup, `rtx install`,
and the release installer use `packaging/migrate_resource_packs.ps1` to remove
their exactly identified legacy baseline copies and migrate existing pack order.
A sprite source appended to every atlas (`LabPBRSidecarFilter`,
`SpriteSourceListMixin`, upstream #114 and #131) keeps LabPBR `_n`, `_s` and
`_sss` sprites out of it, where a mip coarser than a sprite tinted its neighbour:
one whose name is another sprite's in the atlas plus the suffix and which has a
texture file of its own, so vanilla's `sga_n` glyph and an alias a `single`
source names so stay. The mod reads those maps from the resources directly.
Filters in `atlases/blocks.json` and `items.json` also drop a `_n`, `_s` or `_sss`
sprite of those two atlases by name alone (`PbrAtlasFilterTest`), since vanilla
names none of their textures so: a pack's sidecar for a texture that no longer
exists has no base for the sprite source to find, and SPBR 22.5 ships eighteen.

## Architecture

**Orchestration.** `RtxRemixMod` is the Fabric entrypoint: lifecycle hooks, key
bindings, and the `/rtx` command tree. `RemixRenderer` is the render thread's
bridge into Remix and owns the frame. Minecraft 26.4.1 renders a level in two
halves, extraction into render states and submission to a
`SubmitNodeCollector`; Remix captures from the extracted states and replaces
the submits it renders itself (see
[Cancelling Vanilla Render Work](CONTRIBUTING.md#cancelling-vanilla-render-work)).
Other mods draw into the main target during the level render, through Fabric's
`LevelRenderEvents` or at the return of `LevelRenderer.render` (Litematica,
MiniHUD, Axiom), and the opaque Remix image covered them: `ModOverlayLayer`
clears the main target's colour to transparent at the main pass's start, gives it
the last Remix frame's depth and has the pass open without its own clears, keeps the colour once the level render
returns, and lays it over the image after the lens and weather. Vanilla's block
outline is cancelled while RTX is on, since Remix draws its own. A frame that fails
before its Submit composites nothing (`renderAndSubmitFrame` returns false): the
shared image still holds the composite the last present copied into it, and laying
that over the frame again turned it upside down under the new HUD every frame. A
submit the runtime completes without a new picture, as while shaders compile, leaves
that composite too; `gl/CompositeHold` tells it by a sixteen-pixel stamp on two rows
while armed (after a join and whenever a screen opens) and shows the private copy of
the last finished world instead, which `TextureOverlay.keepFinishedWorld` takes from
the main target once the lens and the weather have drawn, about 26 µs a frame at 4K.
Each step that continues past a failure logs it once per episode (`FailureLogThrottle`).
Thread-safe stores wrap Remix-side meshes, instances, textures, materials, and
lights over raw `long` handles from the JNI wrapper. `JoinBurstHold` keeps
vanilla's terrain-download screen up for a bounded wait for stable frames after
a world join, hiding first-sight mesh, pipeline, and BLAS costs without holding
the screen indefinitely.
Remix traces rays in float32, and at x = 40 000 a float step is 0.004 blocks:
rays slipped past the ground under leaf litter, a grass side's overlay fought
its face and the arm shook. So every position the mod hands to Remix is in
scene space, world space less an origin on a 4096-block grid (`SceneSpace`, y
never shifted). The origin is zero within 6144 blocks of spawn and otherwise
moves to the camera, rounded to the grid, once the camera is 6144 from it on
either axis; it moves at the head of `GameRenderer.extract`, before entities
and the hands are captured, so a frame takes every position against one origin.
A position re-sent each frame converts through `SceneSpace.x/y/z`; a retained
instance is placed with `RemixInstance.setWorldTranslation` and writes its
transform again on its first submit after a move, and the frame the origin
moves `RemixInstanceStore.syncToOrigin` re-sends every one in the scene,
staged and retiring terrain pages included, since the camera moves with the
origin. Terrain block lights are built again as they are drawn
(`TerrainLight.behindOrigin`), and the particle payload, prepared a frame
earlier, is drawn shifted by the whole blocks the origin moved. The move goes
through the runtime's own `SetWorldOrigin` as well (upstream #136), at the same
head of `GameRenderer.extract`, since what the frame captures after it is in the
new coordinates: the runtime carries its retained instances, lights, camera and
temporal history along, so its radiance caches keep their light. Once the runtime
refuses a move, as it does with `rtx.gpuResidentScene` off, its origin no longer
matches and it is asked no more; the radiance caches, keyed on scene positions,
then start over at each move. Culling, raycasts, the lens,
flare sources and texture coordinates stay in world space. The Debug page's
Offset Scene Origin moves the origin 4096 blocks even near spawn: anything
handed over in world coordinates then vanishes, and toggling it runs a move.
When another mod makes the game's projection orthographic (OrthoCamera, #34),
the runtime cannot draw it, since it casts every primary ray from one point.
`OrthographicView` reads the projection the camera renders with, and
`RemixRenderer` then places the Remix camera 128 blocks behind the game's for
each block of the view's half height, 65536 at most, with the field of view that
spans the same extent at the game camera's plane: across a depth of that half
height, sizes differ by under a hundredth. At 8192 at most, a view zoomed out
over a city, a few hundred blocks tall, showed perspective (#34); at 65536 a
float steps by 0.008 blocks, and a view 3000 blocks tall over a city showed no
artefact of it. Seen from that far, the medium and
the view-distance fade covered the whole scene, so the `mc.orthographic` conf
layer takes both away and the camera medium stays clear; the lens and the
weather, which place the scene from the game's camera, do not draw; and
`ModOverlayLayer` takes that distance off the Remix depth, so other mods'
draws still line up. Under a roof the far camera sees its top: the Nether is
dark, as the game is without Sodium, whose raster drops a section's faces that
turn away from the camera. That camera swings around the game's by hundreds of
blocks a frame as the view turns, which the runtime took for a camera cut every
frame, dropping the denoisers' history, so the image smeared for as long as the
view turned (#34). The `mc.orthographic.camera` layer, a file of its own so that
existing installs receive it, raises `rtx.uniqueObjectDistance` past any turn.

**Presentation.** `gl/RemixPresentationWindow` hosts Vulkan in a child of
Minecraft's SDL/OpenGL window by default; `-Drtxremix.presentation=parent`
selects the original host. Invalid values warn and use the default child host.
Mirrored input never bubbles into SDL twice, and
cursor messages stay with SDL. `GlSurfaceMixin` records the completed texture's
existing framebuffer for the GL-to-Vulkan copy. Window operations run on SDL's
owner thread; `WindowMixin` completes parent destruction synchronously before
the deferred native shutdown, including when an event-thread mod queues SDL
operations. Independent teardown steps report accumulated errors after release;
callbacks remain allocated while live windows or classes can invoke them.

**Sky.** `SkyRenderer` branches on the dimension's sky type: the End keeps a
constant dark dome and a skyless dimension a black one with no sky ambient, and
both withdraw the Unbound clouds, whose last field the lens otherwise went on
drawing above the Nether's roof (#43). The first frame after the game starts
reads no sky type, since vanilla makes its sky renderer only once it draws a
level, so a constant dome is filled again when its constant changes
(`fixedDomeRadiance`): kept, a world joined in the End showed a black sky. In
the Overworld, `AtmosphericSkyGenerator` computes the atmosphere with compute
shaders (`sky_atmosphere.comp`) into the texture of a Remix dome light, which
primary rays that miss show as the visible sky: Rayleigh scattering, aerosols
of an ordinary clear day and an ozone layer, with the higher orders of
scattering from a per-height table (Hillaire 2020) and each step's light
integrated in closed form over steps that lengthen away from the eye, so the
zenith stays blue and the horizon whitens. The sun's aureole is a narrow lobe
over the aerosols' phase; boosting the whole phase greyed the zenith. The sun's
disc is painted in as a spread splat with a wide, faint skirt
(`LightManager.SUN_DISC_GAIN`) so that reflections, which read the dome
texture, glint; the distant sun light gives up the same share. `SkyLayers`
draws cirrus and aurora, `SkyRenderer` the stars and celestial bodies, in the
sky matte, which `rtx.skyForceHDR` keeps scene-linear; `SkyLook` holds the sky
appearance settings. `SkyFrame` reads the sky state vanilla extracts, which it
extracts only through its own `SkyRenderer`, made in the first level render.
A dimension type that shows the overworld's sky but names no timeline that turns
the sun keeps its sun, moon and sky where its attributes put them, as some mods'
dimensions do. Clockless Time (Lighting page, Sky) lays the overworld's timelines
over such a dimension on the client, read from a clock of `ClocklessSkyTime`'s
own: the level's game time for a day cycle, or a fixed hour
(`ClientLevelTimelineMixin`, #37). Its layers pass the value through while the
setting is off, so a change applies within a tick; the server's time is untouched,
and vanilla's raster sky follows as well.

**Overlay input.** `RemixInputGate` owns the Minecraft-side capture session for
the Remix overlays; `KeyboardMixin` and `MouseMixin` route SDL input events
through it. Capture follows whether a native menu is shown, which `rtx.showUI`
records: `GameRendererMixin` has the gate read it through
`GetConfigVariableResolved` at the head of `GameRenderer.extract`, before the
frame's GUI is extracted. The mod opens and closes menus by writing it, and the
menus' own close and switch controls, the runtime's menu hotkey, and its First
Use Guide change it too. Alt+X without Control toggles the developer menu over
gameplay or a screen. The only other open command in the mod is the RTX Remix
Graphics Settings button on the settings landing page; both open through
`RtxRemixMod.openRemixMenu`, and the button queues its request so the click
finishes dispatching first. Opening, by the mod or the runtime, finalizes held
key bindings, vanilla's F3 combination state, and active mouse interactions
because their releases will not reach Minecraft. Capture excludes Minecraft
input and cursor-lock requests, and screens see an off-screen cursor to clear
hover state. Remix resolves a write a frame or more later, so after the mod's
own write the gate ignores reads until one agrees with it. After
`OWN_WRITE_OVERDUE_FRAMES` frames without one, it logs that a config layer above
Derived Settings likely sets `rtx.showUI` and follows reads again. The native
controls take effect only because `SetConfigVariable` writes `NoSave` options
such as `rtx.showUI` to the Derived layer, where the menus write them; a User
Settings value would mask every native close. The packaged `rtx.conf` parks the
runtime binding on a chord Windows cannot deliver.

**Camera paths.** A time-aware shape-preserving cubic Hermite path over
nonuniform waypoint times with shortest-route unwrapped yaw, a strict version 1
JSON codec, and world-scoped storage. Playback applies each pose at the
pre-`GameRenderer` hook. The default clock follows wall time with bounded stall
smoothing (`PresentationClock`); the fixed-60 clock (`FixedStepClock`) advances
one deterministic sample per rendered frame, which benchmarks reuse with their
own frame index. Still shots for the screenshot tool use their own codec
(`StillShotCodec`, version 2 adds the cloud style, version 1 still reads).
`docs/CAMERA_PATHS.md` is the canonical guide.

**Gameplay-driven conf layers.** `ConfLayerDriver` fades a fixed table of mod
layers (water, view distance, its LOD extension and the fade mode that goes
with it, volumetric settling, rain, thunder, a lightning flash, an orthographic
view, and four times of day) by gameplay state. The
lightning layer slows the auto exposure while a bolt flashes and for a moment
after, or the exposure undid the flash within a fifth of a second. Option layers come from a mod
root shipping archetypes, acquired at init, and a world root inside a save
supplying zone and biome profiles, acquired on join. A world layer sits just
above its mod counterpart, so a map overrides per option rather than replacing
an archetype, and it needs the integrated server, so it is single-player only.
Profiles resolve above `rtx.conf` and below user settings and quality presets.
`ViewDistanceFade` sets the view-distance fade from Minecraft's render distance,
or from the LOD radius while LOD terrain draws. While it draws, the fade also
switches from the smooth mode to the noise mode (`view_distance_lod_mode.conf`):
the smooth mode blended a ray that crossed glass or water and then met the sky
into the untinted sky, and at Minecraft's own render distance the noise mode
would cut away the last blocks the smooth mode fades.

**Clouds.** Four styles (`CloudStyle`). Classic (the default) voxelizes
vanilla's cloud texture with vanilla's world-time period and phase. Procedural
draws puffy meshes: identity and motion are stateless functions of cell
coordinates and synchronized world time, so clients reconstruct the same clouds
with no network state; one worker builds the mesh palette lazily, the render
thread uploads one mesh per frame, and each visible cloud submits one palette
mesh with one transform. Reimagined uses the texture-chunk path over a generated
mask (`ReimaginedCloudMask`) in one or two thick layers. Unbound is not drawn by
`CloudRenderer`: `sky/VolumetricClouds` ray-marches three cloud layers (small
and large cumulus, altostratus) and the cirrus on the GPU
(`volumetric_clouds.comp`) into a panorama shown on a dome in the sky category.
The panorama is marched from where the camera stands, fifteen times a second
while the camera holds still and thirty while it moves: marched fifteen
times a second on the move, the clouds' parallax stepped, in the sky and in
their reflections, and marched every frame, its march, readback and upload cost
about a millisecond and a half of each frame at 4K. On screen the lens draws them per pixel instead, and the shadows they cast on
the land, since the runtime casts none (see Lens). The dome stays as what the
lens replaces, and its opacity toward the sun hides the sun's disc in the
atmosphere's dome texture, so a glint on water goes out under a cloud; the
sun's distant light keeps its strength. The density field, lighting, march and
shadow live once in `cloud_field.glsl`, which both include (`CloudField`). A
sample is lit by the sun through light steps that double in length so they
cross the layer, by light scattered many times that thins as one over the
optical depth toward the sun, and by the sky through the cloud above it and the
ground's light through the cloud below it, so bases stay grey rather than
black. A cumulus layer's cover is broad weather cells read flat and clumps read
through the layer's height as well, about a noise cell from base to top, so a
cloud's outline changes on the way up and the sky breaks into ragged clumps;
read flat, every cloud was its outline stood up, a flat-topped, sheer-sided
slab. Above the flat base the detail noise's Perlin-Worley puffs the surface
in, and out half as far, which a thin edge grew into crumbs.
`CloudWeather` sets each layer's coverage and how calm the day is.
Every layer keeps its share of the Cloud Coverage setting, and two moods a day,
which turn into the next day's overnight, move it a little either way: how
unstable the air is grows the cumulus, and how moist it is spreads the large
cumulus and the altostratus.
A lightning bolt lights the cloud around where it reaches into their base
(`LightningFlash`, `Flash` in `cloud_field.glsl`): its light falls off over
tens of blocks, so the cloud around the bolt glows and the deck beyond stays
dark; while it flashes the panorama is marched every frame and neither march
keeps its history, which made the light lag and linger.
The large cumulus and the altostratus close in ahead of the rain, and broken
cumulus linger after it. A layer's cover climbs from its edge over at least a
quarter of the field's span, since a span as small as a low coverage stood
sparse clouds up as walls. The day and the hour
come from the world clock, so players agree; only the integrated server's
weather timers say when rain will come, so the sky closes ahead of it in
single-player alone; the closing ahead of the rain eases over at least 2400
ticks, since the server's timer jumps when the rain ends, after a night slept
through and on a weather command, and the sky turned into other clouds at once
each time. The clouds' frame wraps at `VolumetricClouds.WRAP_PERIOD`, which
every noise period in `cloud_field.glsl` divides (`VolumetricCloudsTest`); at a
wrap most of them did not divide, the whole sky changed whenever the wind or the
camera carried the frame across it. `CloudShapes` adds a shaped cloud to the field: rarely, on
a calm day, a creeper's head, a function of its cell in the clouds' wrapped
frame, the weather and the world's day, so clients agree with no network state.
It lies inside a bounding sphere that the march clips its ray to and crosses by
the distance to the surface, and takes the sky's light from its sides, through
the cloud between a point and its surface, rather than down a column.

**Terrain.** Minecraft workers build section meshes, a low-concurrency executor
merges them into chunk-column assets split into byte-capped pages per category,
and the render thread publishes them under a frame budget and retires replaced
pages through a bounded queue. Concurrent vanilla section builds are capped.
A column leaves with its chunk, or once it lies more than two chunks beyond
the render distance even while its chunk stays loaded (`ChunkManager.retained`):
Bobby keeps chunks left behind for a minute, and flying on piled up twice the
view area's instances, past what the runtime holds, so whole columns drew with
the wrong mesh or none. The audit that finds them runs through light and
retirement backpressure, which only holds back removals: a city's light backlog
stopped it. The performance report counts every live Remix mesh, instance and
material (`Remix.*`) against the GPU-resident scene's fixed capacities.
While the camera is above ground, a column more than four chunks away builds
without the sections that, with their six neighbours, hold no sky light and no
fluid that runs up into sky light (`DeepCaveCull`, `Chunk.CulledCaveSections`):
light inside a solid block reads zero, so the ground under open air would go if
a section were judged alone, and the fluid keeps the sea floor that deep water
leaves unlit while water held in rock does not. Block light does not count: a
cave lit by lava or glow lichen is no more seen from above than a dark one.
Most sections deep in rock hold no sky layer and read, as vanilla reads them,
the bottom row of the first layer above. Light-only rebuilds are
dropped (`ClientChunkManagerMixin`, `LightStorageMixin`), so a cave opened to
the sky beside a column that did not change kept its sections out; a sky light
change marks its column and the four beside it to be judged again once any
build in flight is done (`SkippedSectionRebuilds.recordSkyLightChanged`). With
Sodium, a camera above ground captures few cave sections, since its walk does
not reach them; the cull matters once the camera has been underground, where
they are captured and stay. Going
underground (no sky light at the
camera, or eight blocks of ground over it) rebuilds those columns whole, nearest
first at the usual budget, after ten frames; coming up culls them again only
after five seconds, so walking in and out of a cave mouth does not rebuild the
view each time.
A column with nothing published builds before one that only needs a rebuild, except
within four chunks of the camera, where the nearest goes first
(`ChunkManager.waitsForUnpublished`): a column counts as published once its first
section arrives, even an empty one, and after a jump the ground underfoot waited
behind the whole view, showing LOD terrain or nothing for ten seconds and more.
Visibility is vanilla's `SectionOcclusionGraph`; the 1.21.1 allocation-free
walk and coarse frustum index were not ported. Vanilla compiles a section only
once it is in view, and the path tracer needs the ground behind and beside the
camera, so `UnseenSectionCompiles` hands vanilla's section updates the dirty
sections outside the frustum, a few a frame and nearest first, while vanilla's
own compile queue is short (`LevelExtractorMixin`). Hidden sections inside the
frustum, such as caves under the ground in view, are left alone: compiling them
rebuilt the columns on screen one after another, and the runtime's depth left a
rebuilt column out for a while, which the lens read as sky. While capture is on,
integrated-server chunk delivery and chunk unloads are paced by measured
render-thread cost under separate budgets, with chunk caps on delivery and a
ring-edge bypass for unloads (`LocalChunkBatchPacing`, `PacedUnloadQueue`,
`ChunkDataSenderMixin`); the client light engine publishes its live section map
as its snapshot (`ClientLightSnapshotPolicy`, `LightStorageMixin`) while the
integrated server's engines, which have real readers on other threads, publish
an immutable layered view instead of vanilla's whole-map clone
(`ServerLightSnapshot`); and the client's sky-light surface walk is seeded at
the packet's `WORLD_SURFACE` height (`SeededSurfaceScan`,
`SkyLightSurfaceScanPolicy`), with capture on or off. `VanillaSectionBuilds`
keeps real copies until every build that latched capture off has finished.
Each policy has a `rtxremix.*` kill switch listed in `docs/TUNING.md`;
`rtxremix.light.vanillaSnapshot` covers both light snapshot policies.
Replacement light engines may omit vanilla's sky-source palette. The surface
hook then calls the original initialization operation instead of seeding a
palette that does not exist; ScalableLux keeps its own initialization hooks,
storage, propagation and scheduling.

With Sodium installed, its existing worker block loop feeds `BlockQuadEmitter`
instead of building another raster terrain mesh. Sodium retains ownership of
snapshots, discovery, block entities, cancellation and result acceptance.
Capture ownership follows the build output until render-thread acceptance;
rejected results release it. Existing recapture requests use Sodium's deferred
job budget, including retained sections outside the raster frustum. Reload
recapture waits for the new manager, and worker-context retirement releases
capture buffers. Raster draws and translucent sorting are skipped only while
Remix capture is active. Animation forwarding remains independent of raster
visibility so retained geometry can animate in reflections and shadows.

The capture emits a block in place of the block renderer's call, which another
mod may cancel at its head for a block it draws its own way. So it first makes
that call with a probe up: Sodium's `BlockRenderer.renderModel`, or on vanilla's
path Fabric's renderer, which vanilla's section build hands every block to
(Indigo's `AltModelBlockRendererImpl.tesselateBlock`). A hook applied last at the
head (`order = 5000`; `SodiumBlockRendererMixin`, `IndigoBlockRendererMixin`)
answers the probe and cancels before any work. The probe is a flag on the
renderer (`BlockRenderProbe`), which each build thread owns, so a raster build
pays a field read for it. A block whose probe goes unanswered is left out
(`Chunk.BlocksLeftToMods`) unless a compat has it drawn regardless
(`BlockQuadEmitter.drawDespiteHooks`). Each path first probes plain stone, and if
no hook answers it warns and leaves nothing out. The Debug page's Draw Cancelled
Blocks skips the probe and draws every block. A mod that removes geometry at the
renderer's return or inside it, as Physics Mod Pro's ocean does inside
`FluidRenderer.tesselate`, is not followed.

**LOD terrain.** With Distant Horizons 3.4.0 or later installed, `lod/LodTerrain` builds
its far terrain as retained Remix instances beyond Minecraft's own terrain: the
LOD mod decides which sections exist and which are drawn and hands them over through
its render-definition API. While Remix draws the world, `RemixRenderDefinition`
stands in for the LOD mod's own renderer (`setRenderDefinitionOverrideAsync`): it keeps
the vertex buffers the LOD mod uploads in memory (`CapturedVertexBuffer`), takes the
sections it draws each frame as LOD sections (`DhTerrainFeed`: a buffer container is
one build of one section, shown while drawn, hidden while not, closed when its buffers
close), and draws nothing itself, the LOD mod's fog, fades and copy into the main
target included. A bound frustum that culls nothing (`IDhApiCullingFrustum`) makes it
hand over the sections behind the camera too. Binding or clearing the definition
rebuilds every section, which is how a capture that starts late receives the sections
already built; stopping capture gives the LOD mod its own drawing back. Three low-priority
threads build each section's mesh against the current clip (one fell some
eighty sections behind a camera flying across a city), and the render
thread installs them under a frame budget and a budget of mesh data, the LOD
Memory setting, 2 GiB by default or no cap at all (Remix's buffers and acceleration structures
take about twice that; a budget worked out from the card's memory held an 8 GB
card to 512 MiB, where 2 GiB had run). The
clip is the chunks Minecraft draws, each column up to its highest section that
holds a block, as the column's published meshes hold it (`ChunkManager.isColumnDrawn`;
the heightmap is no measure, since a world edited without updating it keeps a
surface far above its blocks, and a captured section is drawn only a few frames
later, once its column is rebuilt, so going by the capture left pits after a
jump), rebuilt when that set changes, at most every
four frames, or the camera crosses a chunk: a section the set now covers retires
at once and one it changed is rebuilt first, so the LOD terrain meets
Minecraft's with neither a gap nor a square drawn over it. A build that
finishes against an older clip is dropped when the set now covers its section,
and otherwise installed and rebuilt first; installed with nothing queued, it
stayed over Minecraft's terrain for good. When the mesh budget
fills, the farthest sections give way, nearest first, and none is drawn beyond
the nearest given up; that radius grows back by a tenth as the camera moves
while a quarter of the budget is free. The LOD mod
swaps detail once its own buffers are uploaded, before these threads have built
the meshes, so a section it hides lingers, still drawn, while one it shows over
the same ground awaits its mesh, and built ones are held hidden until the
lingering ones go: the detail changes at once rather than through a hole. Zoomed
in by half or more, the LOD mod raises the detail of every
section in a cone about the view and lowers it when the zoom ends; here each is a
mesh handed to Remix, 1.8 GiB in twelve seconds for a pistol's sight across a
city, so while capturing a zoom reaches the terrain only once it has been held for
two and a half seconds and the detail stays ten seconds past its end (`ZoomHold`,
`CameraZoomMixin`). `Lod.Installs` and `Lod.InstallKB` in the performance report
count what a frame handed over.
LOD quads carry the LOD mod's one averaged colour per block, which lights the
ground as vertex colour. With the LOD mod's LOD textures on, a quad near enough
also names a 16-texel tile of the face's colour against that average, which the
LOD mod draws as colour times twice the tile. `LodTiles` copies the tiles into one
texture, each channel divided by its largest factor, and the quad carries its colour
times those factors, since the runtime multiplies a vertex colour by a texture that
holds at most 1 (one factor for all three channels cut the strongest at 255, and
orange wool showed olive); the coordinates repeat the tile once a block in the LOD mod's
orientation, wrapped within its bounds. Tile 0, the untextured one, is white.
The tiles arrive as the LOD mod writes them into its atlas (`DhTileAtlas`). It cuts
a tile when it first meets a block and drops its tiles only when a world loads or
its render cache is cleared, so a resource reload clears the cache, which rebuilds
every section (`DistantHorizonsCompat.reloadTiles`); a write over a tile already
held, as after such a clear, starts `LodTiles`' copy over, not only a count that falls.
At its finest detail the LOD mod builds block models: quads with offsets within the
block in 256ths and, flagged, texture coordinates across their tile, only for a
definition that asks for that vertex layout, which `RemixRenderDefinition` does.
`LodMeshBuilder` emits a quad with offsets by its corners, kept or dropped whole by
the chunk its centre stands in, and a quad that reads its own coordinates is cut out
where its tile is clear, as the LOD mod discards those texels: `LodTiles` keeps
alpha 0 there and the cutout tile material tests it. Water tops come lowered to
their surface the same way and are not sunk again. The runtime takes emission and a
translucent surface's transmittance only from textures, so lava and glowing
blocks (the LOD mod's `LAVA` and `ILLUMINATED` materials) and its translucent
buffer (glass, ice) carry their colour as coordinates into a palette texture of
every colour at five bits a channel (`LodPalette`): lava glows at the terrain's
emission and the other glowing blocks at the LOD Light Glow setting's share of it, a fifth by default (`LodTerrain.getLampGlow`),
and the translucent buffer is thin-walled glass tinted by the block's hue. Drawn as plain
ground, glass stood as pale solid blocks and lava did not glow. A lava or glowing quad that
names a tile glows in a copy of that tile instead (`LodGlowTiles`): each texel the colour the
ground's material would show there, the quad's scaled colour times the tile, cut to 255 only
at the end (cut first, lava and glowstone lost their red), copied once per tile, colour and
generation of the LOD mod's tiles, since the runtime multiplies no vertex colour into
emission. Mesh builders take the copies on their threads and the render thread uploads them
before it installs the meshes that name them. From the palette alone, a lamp in the nearest
LODs was a bright box without its texture (#46). A second copy holds what each texel gives
off: its colour times how strongly that colour glows on the blocks that give off light, by
the pack's emissive maps or this mod's built-in masks (`LodGlowTable`, from
`BlockTextureManager.glowTexels`), with that block's other sprites glowing nowhere, as the
placed block's do: a jack o'lantern's sides, which otherwise outshone its face. A lamp none of
whose sprites glow, or only below a sixteenth, is left out and glows whole. The LOD mod's
tiles do not say which sprite they came from, but its opaque texels are copied unchanged, so
the copy's colours tell the sprite that holds most of them, on a tie the one with fewer
colours, and each texel takes the strongest glow of its colour and those one off it in that
sprite, whose brightest texel glows whole, as the whole copy did: a froglight's map glows at
a quarter everywhere, and the LOD Light Glow share dimmed it again. The table is made again
only after a resource reload (`LodGlowTiles.dropTable`); a 128x pack's takes 50 to 70 ms on
the render thread. Lava, a texel the LOD mod capped at twice the face's average and a copy
whose sprite holds under nine in ten of its texels glow whole. Glowing whole, a lantern's
frame shone white (#46); looked up over every sprite at once, a 128x pack's 184,000 colours
dotted lamps with dark texels. The LOD mod
draws an area of many blocks as one of them, so a rooftop torch became a box
several blocks across, which at the full emission lit the roofs around and
bloomed to white. That share holds where a cell is one block; a coarser
section's lamps glow over the area of their box less (`LodSection.blocksPerCell`),
so a lamp gives off one block's light at any detail and distant ones fade. The
vertex says only that a block glows, not which block or how large its flame
is, so the rule is the same for every block and mod. Seen from above, the
faded lights leave a far city dark, so the LOD Light Fade setting turns the
fade off and every detail level glows alike (#23). Changing either setting
installs every section again (`LodTerrain.clear`), since a lamp material holds
its strength.
The LOD mod names a material by block id before it asks about light, so
glowstone and lit redstone lamps came out as stone; every block that gives off
light, liquids aside, is marked illuminated through its block-state event
(`DistantHorizonsCompat`), bound before a world loads since the LOD mod caches a
state's material.
The boxes the LOD mod draws for itself or another mod through its API, its beacon
beams past the render distance among them, arrive through the definition's generic
renderer, which the LOD mod calls each frame for every active group of the level the
player is in (`DhBoxFeed`): a group seen in one frame and not the next has gone,
whether it was removed, closed or left behind in another level. Leaving a dimension
in single-player stops that level's renderer without closing it or its groups, and
followed only to their close, the last dimension's beams had stayed (#36). A box lies
at its group's origin plus its own position, as the LOD mod draws it: the beacons'
group moves its origin near the camera. `Lod.BoxGroups` in the performance report
counts the groups drawn. Each
group becomes one retained mesh (`LodBoxes`, #36): glowing
boxes in the palette's emissive material at the terrain's emission, the rest in
their colour. A group's mesh is built again when its boxes change. The beacon group
keeps the LOD mod's cut to what lies past Minecraft's render distance, which it
makes while it draws; its clouds are left out, as the mod draws its own.

**Allocation.** The collector's concurrent work is what stretches frames at
high render distance, so the hot vanilla paths that run per section or per
frame are ported allocation-free and kept that way: biome colour blending
(`ClientWorldColorMixin`, `BiomeMixin`, `BiomeColorGeneration`). Retained
section meshes live in C-allocated direct buffers outside the JDK's
direct-memory budget (`SectionMeshData`, `DirectBufferPool`) and render-region
section snapshots (`SectionCopy`, through `SectionCopyMixin`) in pooled heap
arrays (`RenderRegionStoragePool`), both under explicit reference counts: the
creator's reference travels worker, `BlockDataQueue`, `TerrainState` entry; a
column build retains each snapshot before submission and releases in its
executor task's `finally`; the last release returns the buffers and makes the
surfaces unreadable while the cached hashes stay readable for diffing.

**Textures and atlases.** Atlas capture produces atlas-level materials plus
atlas-level PBR, emissive, and luminance textures; a sprite carries its UV bounds
and flags, never textures of its own, since a reload left each sprite's unread
copies in the runtime's texture cache (upstream #121). Every atlas is stitched
without a sprite border (`StitcherMixin`, `AtlasPadding`,
`-Drtxremix.atlas.vanillaPadding` restores vanilla's): the runtime mips the
whole atlas by halving it, and with no border the stitcher puts power-of-two
sprites on multiples of their own size, so no mip blends a sprite with its
neighbour until the sprite is one texel (`AtlasSprites.offGrid` counts the
exceptions in the block atlas log line). The mips past that average whole
sprites, and ground seen far off at a shallow angle reads them: packed by name,
grass took the brown and red sprites beside it and turned brown in the distance.
So sprites of one size trade slots until like colours fill squares together
(`AtlasOrder`), greys apart from colours, since the game tints grass and leaves
from grey sprites. For grass two mips past its last texel, that took the drift
from 55 levels of 255 to 3. The other channels, roughness and metal among them,
follow the colours' slots. Vanilla animates sprites on the GPU, so
`SpriteAtlasTextureMixin` reads each animation's state after
`TextureAtlas.cycleAnimationFrames` and `AtlasAnimationForwarder` rebuilds the
frames on the CPU, LabPBR channels in
phase, and sends them in one batched `UpdateTextureFromMemory` call. Glyph pages
are mirrored on upload (`CommandEncoderGlyphMirrorMixin`,
`BitmapGlyphStagingMixin`), because vanilla assembles them on the GPU and never
keeps them on the CPU. Mirrors use the actual GPU page dimensions, and texture
closure unregisters only that page incarnation. ImmediatelyFast map capture
uses the original image-backed map and restores the raster atlas state after
submission. Its experimental sign buffering uses a bounded source-glyph cache
for Remix, preserving text depth while the raster atlas stays active. Font
generation and resource/world teardown invalidate prepared glyphs. Text and
layout jointly identify cache entries; cache-hit lookup reuses a probe whose
miss key is snapshotted before reentrant font preparation. `TextGlyphCapture`
owns preparation and emission for both cached and ordinary text.
An entity layer's texture is read from its pack file, or from the snapshot taken
when a whole image is written to a texture code registered
(`DynamicTextureCache`, `TextureManagerMixin`, `NativeImageMixin`), as a map's is.
Textures are followed by their `GpuTexture`, since 26.4 has no texture classes, only
handles. One with neither, a downloaded skin, whose image is in before it is
registered, or a texture another mod keeps its own way, is read back from the GPU
once, when a material first needs it, and again after anything writes to that GPU
texture (`GpuTextureReadback`, `CommandEncoderGlyphMirrorMixin`). The texture
manager holds no handle for an external texture until something draws with it, which
nothing does while Remix draws the player, so the readback asks its provider.
`BlockTextureManager` keeps only mostly translucent
sprites translucent; doors, flowers and the like become cutout. Only terrain
whose sprite has texels in the emissive atlas takes an atlas material that
samples it (`_emissive` buckets, `getAtlasMaterialWithoutEmission` for the
rest). The emissive atlas has no mips (`TextureFromMemoryInfo.NO_MIPMAPS`): a face
seen edge on samples an atlas's coarsest mip, the average of every glowing texel,
which drew a floor of sea lanterns at eye level as a red line, and a far lit
window averaged its glow with the black around its sprite and dimmed. A pixel
reads one texel of the glow instead, and the denoiser averages them over frames;
over a city at night 4 to 7% more pixels change between frames. The other atlases
keep their mips, so their edge-on faces still take the atlas's average.


**Water and weather.** `WaterNormals` holds the water normal map, and raindrop
rings from `RainRipples` are written into it as texture content each frame by
`RainSurfaces` (`-Drtxremix.rain.ripples=false` turns them off). The texture
covers 40 blocks: the ocean flipbook, whose frame spans ten, laid three times
over at one, two and four times its size, turned and on different frames, each
without its longest waves, which drew a lattice of swells at whatever size a
layer was laid. The flipbook is no file: the JNI bridge computes its 120 frames
on a worker at first use, about a second (`water_normals.cpp`, taken from
upstream), and `WaterNormals` keeps them at half size for the session; shipped
as a DDS it was 160 MB of every release. A frame is composed on a thread of its
own and uploaded once done. `Puddles` and `PuddleMask` lay rain puddles on open ground as a decal
(`DECAL_STATIC`, alpha-blended), which the runtime folds into the ground
beneath: by its opacity it blends the ground's colour, reflectance, roughness
and normal toward its own. Each tile of 16 blocks has a texture, 32 texels a
block, whose colour is a copy of every top (`BlockTextureManager.spriteSamples`
of the model variant's upward face, tinted) a little darker, so the decal shades
the ground only slightly (any other colour darkens it by the opacity), and
whose alpha is how wet the ground is, over most open ground. Two more textures,
roughness and metal share, bring the reflection only where water stands, a
fifth of open ground at the default Puddle Amount: from wet ground's sheen at a
puddle's edge to a mirror over its middle. Water over every wet place covered
nearly all of it. The metal, by the Puddle Reflection setting, is coloured and
darkened as metal is, since water's 4% head-on reflection showed almost
nothing over bright ground and lightening the colour to make up for the metal
blew it out to white. Its normals are the puddles' own ring texture
(`WaterNormals.puddleTexture`: smaller and more rings, no waves, flat once the
rain stops). A clear-water sheet before it
reflected by the runtime's Schlick Fresnel alone, strong at a grazing view
whatever the index, so it began on a sharp edge however its materials were
stepped. Tiles are retraced in turn within a millisecond a frame as the wetness
changes, so an edge creeps rather than jumps. The Puddles in Dry Weather setting
holds the wetness at soaked without rain (#24).
`RemixWeatherRenderer` redraws vanilla's rain and snow over the Remix image,
occluded through the interop depth texture; rain refracts a copy of the main
target as the lens left it, since it draws opaquely. Vanilla's own sky,
weather and cloud draws are skipped; 26.4 draws its sky in the main pass. While RTX is on, one leaf-topped rain column in four,
picked by position, falls on through the canopy to the ground
(`RainThroughLeaves`, `WeatherEffectRendererMixin`): vanilla stops every column at
the leaves, and no rain fell under a tree.

**Lens.** `lens/LensEffects` is a GL pass after the Remix composite and before
the weather: depth of field focused on what the crosshair rests on, flares from
the sun and the brightest drawn lights (`FlareSources`; the terrain light loop
and the first-person flame offer them, and the list is cleared after the lens
draws), aerial haze, thickened by rain, and the Unbound clouds and their
shadows on the land. Under water there is no haze, and the clouds are left to
the runtime's image, which shows them through the waves. The sun flares only as
far as rays cast toward it through the loaded world meet no block and the depth
around it on screen shows sky: the depth alone let it through glass, which reads
as sky, and lit ceilings. The sun's light for its flare is eased over a tenth of
a second in a pass of one texel.
The lens and the weather take the camera Remix is handed: the game's camera moved
by the pose `renderLevel` multiplies in after the hurt tilt and the view bob,
which other mods' rolls land in too (`LevelViewPose`). The weather draws through
one matrix and takes the portal and nausea warp as vanilla does (`PortalWarp`);
the lens builds its rays from a frustum, so it leaves its flares out while the
warp is on.
It works on the runtime's tone-mapped image and the interop depth, which is
not antialiased, so haze, clouds and shadows treat a sky pixel beside the land
as land. The depth is jittered from frame to frame as well, so a silhouette
flips between land and sky; the haze's amount is kept in a history reprojected
by the camera's motion and clamped to its neighbours' range, and without it
the edges of the land and the LOD terrain against the sky flickered. The same
history settles the share of each pixel that shows sky, by which the clouds
replace the dome's, the sky is deepened and the clouds' shadow darkens only the
land's share (a sky pixel beside the land takes the land's distance, and
darkening it drew a flickering blue line along ridges), and the shadow itself,
taken at a distance from the camera settled over frames: the jitter moves
distant land seen at a grazing angle by tens of blocks, and its shadow came and
went; settled along the view axis, the distance changed as the camera turned
and the shadow was taken short of the land or past it. Beside a silhouette each
frame adds to that share not the depth's all or none but the share the
antialiased image shows (`skyFromImage`): the pixel's colour placed between the
land and the sky around it. The share settled from the depth alone still wobbled
by a tenth there; read from each frame's image alone, it took up the flicker of
a thin flower, which the upscaler redraws every frame. The clouds in front of
the land and their shadow are laid on the land's share of such a pixel whatever
this frame's depth says of it, the shadow as deep as on the land around
(`shadeBesideLand`); laid on only in the frames the depth read land, they
flickered as white specks along treetops against an overcast (#42). The marched
clouds replace the dome's over the sky's share of such a pixel as well, by what they
do to the open sky beside it in the image (`skyBeside`); left as the dome showed it,
that share outlined everything against an overcast in the dome's paler clouds (#42).
Haze fades land toward the sky the image
shows at the land's own height, kept per band of elevation, times how each
screen column's sky differs from its band where the column was read. A band's
trust falls while it shows no sky and climbs back while it does, and readers
pass over by it to the nearest band in view, so land below the horizon takes the
horizon's sky, not one seen earlier from higher up; the residual row of the
clouds' calibration does the same. Turning to a neighbour at once stepped the
sky whenever walking bobbed a band at the edge of the view in and out of it. The column's
read takes only sky that runs on for a few rows, never a lone texel with
nothing drawn. Fading toward a column's own lowest sky made whole towers glow
in the rain, where light from below brightens fog that has no depth. The sky
bands and the clouds' calibration loop over one coarse sample of the screen
taken once a frame. A shadow darkens the land per
channel by the share of its light that comes straight from the sun or moon,
taken most of the way to grey, since the direct light's share is warm and left
every shadow cold blue. Drawn over the finished image, it cannot tell the sun's
light from a lamp's, so a torch under a cloud's shadow dims with the land.
The clouds are marched at half resolution for every pixel, between the camera
and the land or through the whole sky, and folded into a history reprojected
by the camera's motion. Their light is brought to the image's exposure by
comparing the dome's opaque clouds on screen with the panorama, per brightness
band of one stop, less the atmosphere they let through, since at night the sky
outshines a moonlit cloud; the sky matte is scene-linear, so sunlit cloud is not
clipped at 1 nor its shade crushed by an sRGB decode. Until any band has been measured,
as when the only clouds lie below the camera, each band holds a guess from how
bright the clear upper sky shows against its radiance. With no guess either, in a
view that has shown neither opaque cloud nor high clear sky yet, the image keeps
the dome's clouds: the marched ones' scene-linear light went onto it unscaled and
showed flat white. Each measured band keeps the exposure it was measured at, told
by the clear sky or read back from the figure itself: with no clear sky in view,
as a band is first measured, and in rain, whose overcast can dim the sky by more
than the clouds. It gives way to the guess once the image's exposure is under a
quarter of that (`STALE_EXPOSURE`), never in rain: from the ground few clouds
count as opaque, so one measured in an overexposed image, or at night, held until
the view was turned up, and the clouds stayed white. At one hour the exposure told
by the sky varies threefold with the view, toward the sun and away. A band never
measured takes the nearest one's figure, brought down along the tone curve's
shoulder for a brighter band: a dim band's, taken as it was, showed every brighter
cloud flat white. Over the sky they replace the dome's clouds outright, over the
sky behind those: read out of the image through thin dome clouds, using the
panorama the dome shows (`VolumetricCloudGenerator.shownPanoramaTexture`), and
where they are thick, the atmosphere the dome light shows
(`CloudField.skyTexture`). The image shows that atmosphere about half as bright as
the clouds' calibration would bring it, and its tone mapper mixes the channels, so
the clear sky on screen is measured against it twice more: per brightness band, a
mean in stops that drops the samples more than a stop from the plain mean, so no
star, moon or lamp's bloom passes for sky, and per band of elevation for what that
still leaves. Each of these rows reads every other sample each way on one thread
per band, and a median found by halving there cost four to seven milliseconds a
frame at 4K; the composite reads the rows once resolved, one linear read each. A
sky kept per band of elevation instead held whatever it last saw, the day's
white at the horizon into the night, and spread the moon's glow and the lamps'
bloom along its band, which the clouds' thin edges showed as pale rims. Within a
band the atmosphere still ran from half to twice the image's sky, toward the moon
and away, and showed as pale or dark rims where the dome's clouds outlast the
marched ones, so a quarter-resolution pass also maps, read coarse, how the
image's clear sky around differs from it, in stops, up to twice it. The same pass
maps what the image shows beyond that over clear sky, and beyond their light and
the sky behind them over the dome's thick clouds: the runtime's bloom over the
dome's clouds, which the composite takes out of the image before it replaces the
clouds and lays back over all of it, since a lamp's glow otherwise stopped at the
skyline. A torch beside the camera at night brightens the sky many times over;
taken as an error of the atmosphere and put back only over the clouds, its glow
was cut off at them, with a dark rim wherever thin dome cloud stood beside. Over
clear sky what lies beyond the atmosphere is a lamp's bloom only around the lamp;
elsewhere it is the sky's own light, the moon's halo and the aurora, which stays
in the sky behind the clouds, and toward the moon its halo runs on, coarse, behind
the dome's thick clouds too: laid over the clouds, it tinted them green and purple
toward the aurora and lit their edges by the moon in blocks. Neither the moon's
halo nor the aurora's half of the sky (`SkyRenderer.auroraVisibility`) is sampled
for the clouds' calibration and the clear sky's rows and map, which keep what they
last saw: the runtime's bloom of them coloured clouds anywhere afterwards. Around
the lamps the flare sources place on screen, unless the land in front hides them,
the clear sky is not measured and all the image shows over the sky expected there
counts as glow, kept as the image shows it where the dome holds no thick cloud:
measured as sky, a torch's bloom turned the clouds behind it red, and laid back
coarse it spread into a wide pink ring; around a fire a storm had set burning
behind a ridge, it laid a disc of the sky's light over the clouds above it.
The flare sources are at most eight points, so once the sun is six degrees down,
when the afterglow no longer passes for a lamp, a small map of how strongly what
the image nearly saturates glows around it (`LAMPS_FRAGMENT_SHADER`) counts as
lamps too: a beacon's beam left the clouds red and cyan wherever one looked
afterwards, and the glow of a street's lamps, taken for the sky, faded dark
towers behind it into pale outlines.
A lamp's flame and bloom lie in front of everything but carry the depth of
what lies behind, so around a lamp the haze and the clouds only brighten the
image and, after sunset, the clouds' shadows leave it: faded, clouded or
shaded with the distant land behind, the flame went out and the land showed
through the glow as pale outlines.
The haze leaves whole every pixel the map calls lit, distant lamps with it, so at
night a far shore's lamps and windows shine through the rain. That is the
maintainer's choice: fading them by their own distance (e395152) gave the picture
less than half the light.
Sky seen through stained glass, ice or water within 32 blocks stays as the
runtime draws it, its own clouds there tinted with it, and the sky's measures
leave it out (`GlassVolume`, a window of the see-through blocks around the
camera measured a layer a frame, which the lens follows block by block along
the view). With the sky behind glass tinted the marched clouds floated white
over it, and the glass's tint taken for the sky's spread around it. Told by the
image's hue instead, whole clouds in open sky passed for seen through glass and
turned cyan, and under a large roof the sky's measures took the tint.
Keeping the image wherever the two marches
agreed drew the panorama's speckle and outlines, which the denoiser smooths out
of the image, onto the bases of clouds overhead. The panorama copy is mipmapped
and read over the pixel's footprint, its colour averaged over neighbours of
matching opacity and its opacity only deep inside a cloud, because the runtime
mips the dome's texture and its denoiser smooths the march's speckle out of the
image but keeps the outlines. Before the clouds, the clear sky toward the zenith
is deepened back toward its blue, which the tone mapper's shoulder bleaches;
only colour leaning the way the sky's band of elevation does, since a lamp's
orange glow over the sky was pushed to red and stopped at the skyline.
After the composite, the sun mirrored on level water glows and its glints
streak: quarter-resolution passes keep the near-saturated pixels whose view ray,
turned back up off the horizontal, nears the sun, and streak only those that
stand out from their neighbours, in the starburst's six directions.
The floors of sunlit water get caustics as far as the water is measured. A
point takes its light from the water column a little in front of it along the
view: on a pool's wall, which lies on the edge between the water's column and the
wall's, the depth's error picked one or the other pixel column by pixel column, and
the web on the wall broke into fine vertical stripes.
`WaterColumns` keeps, in a ring texture 512 columns across around the camera,
refreshed a row a frame and a row within 32 blocks of it, each column's water
surface, floor (searched 32 blocks down) and the top that shades it. The 32
summed waves, whose lengths never line up and which run every way alike, are
rounded to whole waves over 40 blocks, so the surface repeats every 40 blocks
and one traced period serves all the water there is. A grid over that period,
sixteen cells a block, is tilted by the waves' slope, bends the sunlight down
to ten depths, no deeper than the deepest water measured and every other depth
each frame, and is drawn where the light lands, each triangle
adding the surface it covered over the floor it covers, then folded back onto
the period into a mipmapped array of one layer a depth at 32 texels a block;
where folds of light cross they add up, and a low sun draws the web out along
its direction. The composite reads the layers either side of a floor's depth
with anisotropic filtering over the floor a pixel covers, so distant floors
settle to their mean instead of showing the web as a pattern and a floor seen
edge on keeps its web. The web greys out with depth and is gone by the deepest
floor measured, so no depth draws a line where it stops. The waves are not the
runtime's normal map. Seen from above, the interop depth through water is the
runtime's unbent path, which lies below the floor, so the lens follows the view
bent where it crosses the surface, column by column, to the ground it meets: a
floor rising toward a shore, or the side of a column that stands higher. Seen
from under water the depth is the real point. A march over the column tops
toward the sun and the clouds' shadow put the web out.

**Particles.** Slot preparation and CPU mesh snapshots run on a dedicated worker
and are double buffered: the render thread publishes the previous frame's
payload at the top of the frame and joins the worker after submit, so particles
trail the scene by exactly one frame. Only `SINGLE_QUADS` particles are
captured, and only that group's vanilla submit is skipped (`ParticleManagerMixin`
notes its extracted state, `WorldRendererMixin` skips it): item pickups, elder
guardians and a mod's own particle groups submit as vanilla does, and skipping
every group had left them out of the image. Each is drawn as the quad it
handed vanilla's render state that frame, with its own facing, roll, size, sprite
and colour (`ParticleQuadCapture`, `QuadParticleGroupMixin`), so a mod's particle
that faces its own way keeps it: rebuilt as a camera-facing billboard, Physics
Mod's rain lay across the sky. One outside the frustum, which vanilla does not
extract, is drawn as that billboard. Item-atlas particles are
alpha-tested. Vanilla particle colours are
lightmap tints, not albedos, and the runtime lights a blended particle from the
radiance cache with no self-shadowing, so `ParticleTint` draws soot near-black
to keep smoke dark over a lit floor. That light is the fog's alone, which the sky
never reaches, so under a rainy sky the splashes were black. Splashes and water
drips (`RemixParticleRenderer.isWaterDrop`) are cut out and lit as surfaces
instead, through a material of their own (`ParticleAtlasManager.getDropMaterial`),
since one that names a blend type is blended whatever the instance says. It lets
light through from behind, or a splash between the eye and a lamp is black. The
other particles stay blended and dark under an overcast: as surfaces, bubbles
under water lost their light, and redstone's dust would shade its own torch.

**Entities.** A renderer's submits are captured after vanilla's own storage and
feature renderers have had them (`VanillaFeatureCapture`): the capture passes hand
a renderer vanilla's `SubmitNodeStorage` itself, then have vanilla's feature
renderers build each submit, and only the vertex builder those ask for is the
capture's (`RenderTypeFeatureRendererMixin`, the one place a feature renderer takes
it from). Whatever another mod puts into the storage or a feature renderer
therefore runs, with no code written for the mod: Figura's avatars and the
callbacks that hide the vanilla player,
Entity Model Features' animation, a renderer that fills its buffer after
submitting it. The port first gave renderers a collector of its own that redid
each feature renderer, and none of that ran (#29, #30). Submits are
built in the order they arrived, not grouped as vanilla groups them, since a
layer's index is its first use and an overlay is painted onto the layer before it.
What an item submit knows of its item, the terrain layer of a block item,
whether a held torch is out and the first-person hand holding it, is kept with
each node it submitted and set again while that node is built
(`VanillaFeatureCapture`), since the item's submit has returned by then. Glass and translucent blocks drawn from the block atlas as
entities, held, dropped, framed or another mod's pieces, take a thin-walled copy
of their terrain material (`BlockTextureManager.getEntityAtlasMaterial`), so a
small one keeps its block's tint: absorbed over the distance through it, a stained
glass item showed almost no colour.
Text submits go to the capture's own layout and the End portal's faces to
`EndPortalFaces` (`SpecialSubmits`); blob shadows, outlines, crumbling overlays, the water mask and
gizmos are left unbuilt. `ModelPart.translateAndRotate` is vanilla's too: the
capture once replaced it with pooled arithmetic on its own pose stack, which
dropped what Entity Model Features adds there. Vertices a renderer transformed
itself are streamed as a new mesh each frame until a part comes back unchanged,
when it takes a pooled mesh like any other (an item frame's model through Fabric's
renderer). Code that asks whether a collector is a capture's asks
`VanillaFeatureCapture.provider`. Entities and block entities that vanilla already
draws are captured in place, so a model is evaluated once rather than once for OpenGL and
again for Remix; entities outside vanilla's frustum are swept up closest-first
under a budget, because a path tracer needs them for shadows and reflections,
and an entity that owns a Remix light this frame is swept at any distance so
its light never arrives without its housing. The local player keeps a capture slot,
even when vanilla's own draws use up the budget, because in first person its
hidden body is captured nowhere else. Flashback's logical visibility
exclusions take precedence in both capture paths, including cached off-screen
poses (`EntityCaptureVisibility`, `compat/flashback/FlashbackVisibility`): UUID
hiding, spectator and entity-type filters, and the independent avatar/entity
switches. The adapter reads the current replay or export editor state, discards
hidden owners' cached poses, and leaves unseen retained parts to the usual
frame-end retirement. Its compile-only API is loaded only for supported
Flashback versions (0.43.6 and later releases); absent, older or prerelease Flashback leaves capture unchanged, with a warning
for an older or prerelease version. Raster frustum and distance checks are not added to
Remix's sweep. Rigid occurrences retain instances
keyed by owner, category, layer, and part; strips and beams stream transient
meshes per frame. `OverlayComposite` paints cutout overlay layers, such as a
villager's profession, a sheep's wool or a GeckoLib model's layer drawn again
vertex by vertex, into a copy of the body texture so they do not render black.
A shell that wraps the body a hair out with the body's texture layout, as horse
and wolf armour do a tenth or a fifth of a pixel out, is painted in too
(`OverlayComposite.wrapsBase`, #41): a ray through its holes was continued past
that gap into the body and saw the inside of the shell.
A cutout layer that repeats another layer but is not painted into the body, such
as dyed leather's undyed overlay, whose base takes its dye part by part, and an
armour trim, which repeats its piece's geometry from a paletted atlas or from a
trim a pack ships already coloured under `textures/trims/` (SPBR), draw as
no-offset decals instead (`SurfaceMode.DECAL`, `decalSurfaceMode`), as a map's
decorations do. Armour a mod draws through a translucent program, as Shoulder
Surfing does for every piece while its player transparency is on, cuts out
instead (`equipmentSurfaceMode`, #40): blended, iron armour vanished. A
repeating layer becomes a decal only where its texels all lie on its base's
(`overlayCoverage`). A horse's leather armour fills the holes of
its dyed layer with its straps, which as a decal had no surface under them, so
they are painted into the dyed layer's texture with its dye baked in
(`OverlayComposite.texture` with a base tint), and the layer draws white; that
takes a layer of cuboids with one dye. A vertex written without a
pose is one its writer transformed: it sits under the capture's root, the
first-person pass gives it an identity bone so the view correction reaches it
(`EntityRenderContext.boneUnposedVertices`), a layer grows from 4096 vertices to
65,536 for such vertices alone, and their mesh is rebuilt every frame instead of
pooled, as a streamed layer's is. A mesh rebuilt every frame takes its shell offset
by welding the corners its faces share, not by the search for faces a vertex
stands on, which is quadratic in quads (#29). `RemixBlockDamagePass` submits static terrain damage
decals. Vanilla draws the End portal's and gateway's starfield in a shader from
screen position, with position-only faces; `EndPortalFaces` lays vanilla's layers
along the face in world space instead, the stars glowing over a dark sky and
drifting with the day, and sinks a portal's layers to different depths inside its
block so they part as the camera moves. Vanilla's beacon beam is an emitter, not a lit surface, which at night was as dark
as the sky behind it: its translucent glow blends and its core is alpha-tested
(`SurfaceMode.EMISSIVE_CUTOUT`), so the core stays whole through stained glass. It
gets no light of its own, since strong cylinder lights shimmer in unrelated places
(upstream #66). `CopperBeaconBlockEntityRenderer` submits the articulated beacon model;
the mount stays in terrain. `CopperBeaconPose` is shared with the per-frame disk
light. Server-authoritative block-entity state owns the axis parameters and
anchor tick; clients reconstruct motion from those and synchronized world time.

**Lights.** Block lights are created, updated, and destroyed on the render
thread under their own budget, from resource-pack rules keyed by block state.
A glowing cube's and a lantern's sphere stands a little out of the faces around
it, at the brightness at which the part that stands out gives off a torch's
power per light level (`BlockLightDefaults.torchParityIntensity`): vanilla rates a light
by its level alone, and at the plain light-level radiance a glowing cube gave
off about fifteen times a torch while a lantern's flame lit only its glass.
Changing the block-light multipliers updates existing lights in place over a few
frames (`ChunkManager.refreshBlockLightIntensities`); terrain is not rebuilt. A
lightning bolt carries a bluish sphere light a few blocks up from the strike
while it shows, and the nearest bolt flashes over all the land through a broad
distant light from high up it, weaker the farther the bolt, while the overcast
dome brightens with it (`LightningFlash.reach`): the sphere alone lit only the
ground beside it. Neither lights fog: lit in the volumetrics, the whole sky
turned white with each strike. A
hand-held item whose placed block shows a lit particle gets the same element in
hand, emitted once the item's pose is on the matrix stack
(`ItemLayerRenderStateMixin`), so first person, the hidden shadow model, and
other players share one hook. The local first-person held light stands on the
camera centreline just outside the hidden model's head clearance
(`HeldLightPlacement`), so in the open the hidden model stays under the player;
when a wall pulls the light in, the model moves straight away from it through a
spring (`FirstPersonShadowModelPlacement`), since its arm and held item in the
light lay a hand's shadow ahead of the player. `HeldLightState` is the one
decision on whether a held item's lit element is burning: the local player's
Toggle Held Lights key puts out everything in their own hands, and by default an
open flame goes out for any holder whose eyes are under water. A torch's own
texture glows, so an item whose flame is out is drawn through the atlas material
with its emission off (`SurfaceMode.DOUSED`). When the time of
day jumps by more
than a hundredth of a day in one frame, `LightManager` clears the runtime's
radiance caches (`rtx.spatiallyHashedRadianceCache.resetHistory`, and
`rtx.neuralRadianceCache.resetHistory` for the presets that use it), which would
otherwise keep the old light for half a minute where few paths refresh it, and
marks the jump (`SkyTimeJump`): the clouds' panorama is marched afresh, the lens
drops its measurements of the sky and its histories, and for four seconds it
shows the image's own clouds, then fades its marched ones back in over one. The
runtime's land and dome clouds take about four seconds to darken from noon into
midnight while its clear sky changes at once; measured meanwhile, the lens's
clouds went orange and blue, then white.

Terrain block lights are per-frame draws, not retained instances: every frame
`ChunkManager.draw` submits each surviving `TerrainLight` (the `RemixLight`
plus its position, power, rule output, and last drawn frame). Not drawing a light
does not make it free: the runtime walks every light that exists each frame, and
290,000 created and undrawn in a city took the frame from 8 ms to 27. So a
terrain light is registered asleep, with a hash and no native light
(`RemixLight.isAsleepFast`); the draw loop wakes it when it first passes the cull,
at most 128 a frame, building it from its rule output at the current scene
origin, and a light undrawn for 240 frames sleeps again (`ChunkManager.sleepIdleLights`,
`Chunk.LightsAwake`). Registering costs no native call, so the light budget's
call cap leaves it to the time budget and a city's lights are all known within
seconds. Culling applies the column Chebyshev box and the
section connectivity flood in `TerrainState`, then a power-aware reach test. A light
does not go out at once at either edge: it fades in eight steps over the last fifth of
its reach and over the last 24 blocks before the light cull distance, where its column
is dropped, each step a rebuild of its native light under its hash, at most 64 a frame
dimming and 192 brightening, since a light left dim as the camera nears shows and one left
bright as it recedes does not (`TerrainLight.drawLevel`, `Chunk.LightsFaded`, which also
counts the rebuilds after the scene origin moves). Cut off whole, every lamp's pool of
light went out as the camera passed a distance, most plainly at Minecraft's render
distance beside Distant Horizons' terrain, whose lamps only glow (#46).
When more lights pass than `ChunkManager.MAX_DRAWN_LIGHTS`, the next
frames raise the reach test's weight floor for every light alike until the
count fits, and skip unread any section no light could pass: the runtime drops
every light past 65,535, and its sampler draws candidates evenly from the whole
list. A light cull distance of 0 means Auto: `ChunkManager` resolves it,
and any explicit value, against Minecraft's render distance and pushes the
radius into `TerrainState` only on change, so `TerrainState` is always finite.
The flood rebuilds into a second set in per-frame slices and swaps it in when
complete; a section added mid-build marks the set dirty rather than expanding a
set about to be replaced. Every section holding a block is captured, a solid one
included, so the flood crosses a missing section as open air between the lowest
and highest captured heights, and a section that replaces air it crossed with
anything sealed marks the set dirty. `LightManager` lights are never culled. Some small
emitters use `BuiltinEmission` instead of built-in analytic-light rules to avoid
diluting the sampler's candidate pool.

## Invariants

- Every Remix handle is created, updated, and destroyed on the render thread;
  workers hand over CPU data through bounded, generation-tagged queues
  (`BlockDataQueue`, `ChunkManager`).
- A retained instance is submitted where it is created or mutated, never once
  per frame, and every one in the scene again the frame the scene origin moves
  (`ChunkManager`, `RemixEntitySubmitter`, `LodTerrain`, `RemixInstanceStore`).
- A retained part keeps its ordinal and its transform moves without jumps,
  because the runtime takes motion vectors from each instance's previous
  transform and frame generation follows them: held smoke slots never share a
  pose, which would merge them into one part, the held-effect clock is summed
  in double precision, and the spin of the beacon's and the end gateway's beam
  wraps on a whole turn (`HeldItemSmoke`, `HeldItemFlame`, `BeaconBeamSpin`).
- A destroyed texture is kept as a spare, and the next one of the same size,
  format, purpose and flags overwrites it. The runtime keeps the image of a
  destroyed texture that a material has used, so without this every resource
  reload, change of dimension and new rain left another copy of its textures in
  GPU memory until the game exits. DirectX normal maps are encoded to the runtime's octahedral
  form in the mod, because the runtime refuses to overwrite a texture it
  converted itself (`SpareTextures`, `RemixTexture`, `OctahedralNormals`).
- Every position handed to Remix is in scene space: converted through
  `SceneSpace`, or a retained instance placed with `setWorldTranslation`, never
  a world double cast to float (`SceneSpaceBoundaryTest`).
- A prepared particle payload holds scene-space vertices and a live bucket, so
  every path that suspends or tears down rendering discards it rather than
  publishing it, including a world swap that keeps the connection alive
  (`RemixRenderer`).
- A coplanar decal stack, such as a banner's pattern layers, is one mesh in
  paint order, because Remix orders coplanar decals by primitive index rather
  than by depth; text turns draw order into depth the same way
  (`RemixEntitySubmitter`).
- Coplanar alpha-tested layers must not overlap: Remix continues a ray past a
  transparent texel from beyond its plane, so only the first layer hit is seen.
  Placed redstone dust's layers are cut so each texel is drawn once, by the
  topmost layer opaque there (`DirectQuadWriter`).
- A local first-person light is submitted with a zero volumetric radiance scale,
  because the volumetric grid reuses the previous frame's radiance and a
  camera-locked emitter would smear into distant geometry (`LightManager`).
- Ordinary classes must not live in the mixin package (`MixinPackageBoundaryTest`).
- The `asset`, `profiling` and `util` packages name nothing from Minecraft, Mojang
  or Fabric, so a module shared by several game versions and loaders could hold
  them unchanged (`CorePackageBoundaryTest`).
- A mixin that skips vanilla render work skips a whole draw or submit, never
  part of a `RenderPass`'s setup: pipelines carry their own state, so nothing
  needs replaying, but a half-skipped pass leaves uniforms and samplers half set
  (`ChunkSectionsToRenderMixin`, `WorldRendererMixin`). Raw GL calls outside
  renderpearl save and restore what they change.
- Every texture the mod deletes goes through `GlTextures.delete`, which deletes it
  through Minecraft's `GlStateManager` (`GlState`): renderpearl skips a bind of the name it remembers on a
  unit and forgets a name only in its own delete, and GL hands freed names out
  again, so after a raw delete a recreated texture was never bound. A resize
  recreates the shared Remix images under their old names, and the lens lost its
  clouds, haze and cloud shadows until a restart (#44, `TextureDeletionBoundaryTest`).
- Never cancel `LevelRenderer.render()` or `LevelExtractor.extract()`. Remix is
  hosted inside vanilla's frame and captures entities and block entities at
  their submit points; skip submits, never extraction. See
  [Cancelling Vanilla Render Work](CONTRIBUTING.md#cancelling-vanilla-render-work).
- A terrain recapture must clear Remix terrain, reload vanilla terrain, and
  explicitly queue the previous built set. Snapshot `builtSections` before
  `LevelExtractor.allChanged()` forgets it, then call `recaptureTerrainForRemix`,
  which queues the set for vanilla's next view-area rebuild.
  `RtxRemixMod.rebuildLoadedTerrain()` owns this sequence. A setting that only
  changes light radiance uses `refreshBlockLightIntensities()` instead. Commit
  settings once per transaction, never once per slider step.
- Schedule world-transition work through `client.execute`, not a flag drained
  by a world-render hook: those hooks stop when `client.level` is null, so the
  clear would land in the next world's initialization. Re-check the session
  after an executor hop.
- `JOIN` and `DISCONNECT` are not paired across server reconfiguration. A join
  handler must release the previous session's state before acquiring new state.
- Keep terrain budget loops allocation-free and do not time individual native
  calls with additional `System.nanoTime` reads. Reuse `ProfileScope`, the
  loop's deadline read, and clock-free `TerrainNativeCallStats` tallies.
  Avoid per-block/per-quad capture allocation and per-frame render allocation.
- Vanilla section capture has one path (`SectionBuilderMixin`); LOD-mod terrain
  is a separate source (`LodTerrain`).
- Every retained `SectionMeshData` or render-region reference is released
  exactly once: `SectionMeshData` rejects an over-release, `DirectBufferPool`
  ignores a buffer that is already idle, and `RenderRegionStoragePool` relies
  on its callers' counts (`SectionMeshData`, `DirectBufferPool`,
  `RenderRegionStoragePool`).
- A queued chunk unload is cancelled by the column's re-send, and a queued
  column that reaches the client ring's edge is sent at once regardless of
  budget (`PacedUnloadQueue`).
- Nothing a `ServerLightSnapshot` has published is ever mutated; the engine
  copies a nibble array before its first write after a publish
  (`LightStorageMixin`).
- The camera schema stays strict version 1 and its discriminator stays
  `"catmull-rom"` (`CameraPathCodec`); still shots are a separate file with
  their own strict codec, never extra waypoint fields (`StillShotCodec`).
- Authored camera paths stay separate from launcher-owned fixture staging,
  and shot sets live in the directory the trigger names, never inside a world
  fixture (`CameraController`).
- A value meant to stay dynamically blended is written as a conf layer, never
  through a user-layer config write (`ConfLayerDriver`).
- `remix-sdk/` and `rtx.conf` stay mod-owned and the `rtx-remix/` payload
  author-owned, and the native compile tasks, `setupRuntime`, and `package` stay
  aligned with the packaged contents they verify (`NativeExtractor`,
  `build.gradle`).
- The runtime's and the bridge's files follow the game directory, not the
  process working directory, and `RuntimeHome` is applied before the runtime
  loads, because the runtime decides where `metrics.txt` goes while it loads
  (`RuntimeHome`, `RemixRenderer`).
- The launcher's account options (`--username`, `--accessToken`, `--uuid`,
  `--xuid`, `--clientId`) are blanked in the process command line before the
  runtime loads, because its crash dumps copy that line (`RemixRenderer`,
  `CommandLineRedaction`).
- Vanilla's shared worker pool and section-builder concurrency stay capped
  (`WorkerPoolCap`, `SectionBuildConcurrency`).
- Nothing but the render thread reads client light (`Level.getBrightness`,
  `LevelLightEngine`) while capture is on: the published snapshot is then the
  engine's live map (`ClientLightSnapshotPolicy`, `LightStorageMixin`).
- There is one overlay toggle path. `RemixInputGate` alone owns the capture
  session. Every open request goes through `RtxRemixMod.openRemixMenu`, and
  every menu the runtime shows or hides reaches the gate through
  `RtxRemixMod.followRemixMenuVisibility`, which `GameRendererMixin` calls at
  the start of each frame and which allocates nothing on the Java heap. The
  packaged runtime menu binding stays away from Alt+X (`KeyboardMixin`,
  `MouseMixin`, `RtxSettingsScreen`, `packaging/rtx.conf`).
- The placed Copper Beacon is not a `BlockLightDefaults` rule: its block entity
  owns a dynamic articulated light, and a static rule would light it twice
  (`LightManager`, `CopperBeaconBlockEntityRenderer`).
- Whether a held item's lit element burns is decided once, in `HeldLightState`;
  the flame, the smoke, the hand light, the held beam, and the glow of the
  item's own texture all consult it (`HeldItemEffectsRenderer`, `LightManager`,
  `ItemStackRenderStateMixin`).
- A terrain light's cull is the decision not to draw it this frame, never the
  end of the light: its registration and hash stand until its block goes, and
  only its native light comes and goes with being drawn, so ReSTIR meets the
  same source each time (`RemixLight.wake`, `RemixLight.sleep`). The radius
  `TerrainState` holds is finite and pushed only on
  change, because a changed radius dirties the whole flood, and the draw
  budget raises the weight floor, never that radius (`ChunkManager`,
  `TerrainState`).
- Keep `rtx.showUICursor = false` in `packaging/rtx.conf`. The mod does not
  write this key; the runtime software cursor can leave the OS cursor hidden.
- Change `BlockLightDefaults` and `BlockLightIntensityControls` together.
  Their rule-id sets are validated during resource reload, not just unit tests.
- Run entity capture on the render thread. Vanilla shares mutable renderer and
  model instances; gathering entities in parallel races on their part angles.
- Atlases are stitched without sprite borders; a wider border to fight mip
  bleeding costs atlas area fourfold for 128-texel packs (`AtlasPadding`).
- The Unbound clouds' density, lighting and march are written once, in
  `cloud_field.glsl`; the dome's march and the lens's per-pixel march include
  it, so the clouds on screen and the panorama they replace agree
  (`CloudField`, `VolumetricCloudGenerator`, `LensEffects`).
- Every noise period in `cloud_field.glsl` divides `VolumetricClouds.WRAP_PERIOD`,
  or the whole sky changes when the clouds' frame wraps (`VolumetricCloudsTest`).
- Anything drawn after the lens reads the main target, never the runtime's raw
  image, or it undoes the lens where it draws (`RemixWeatherRenderer`).
- The developer tools launch only through a signed-in Prism; they never pass
  Prism's `--offline` or launch `runClient` (`test_public_boundary.py`).
- Working-tree line endings follow `.gitattributes` and no file mixes them
  (`test_line_endings.py`): a scripted edit reads and writes bytes, or opens
  with `newline=''` and keeps the file's own ending, since Python's text mode
  on Windows writes CRLF into `eol=lf` Java.

## Focused Engineering Guides

- [Rendering Diagnostics](docs/RENDERING_DIAGNOSTICS.md): lifecycle, recapture,
  material updates, entity precision, and runtime surface-capacity symptoms.
- [Tuning](docs/TUNING.md): queue waiting, retirement gates, worker limits, and
  JVM argument ownership. Named source classes own the defaults.
- [Benchmarking](tools/docs/BENCHMARKING.md) and
  [Profiling](tools/docs/PROFILING.md): counter interpretation and measurement.
- [Getting Started](docs/GETTING_STARTED.md): runtime staging, initialization
  failures, debug views, and worktree setup. Debug-view indices belong to the
  matching dxvk-remix source, not this repository.
- `PORTING.md` (local, untracked): what the 26.4.1 port changed, the fork's own
  features, and what the runtime was found to do (Japanese).

## Integrated JNI Wrapper

`rtxremix-java/` is a Minecraft-agnostic Java facade and JNI shim over the
RTX Remix C API. It must never import `net.minecraft` or `net.fabricmc`;
`RemixJavaBoundaryTest.shimSourcesDoNotImportMinecraftOrFabric` enforces this
boundary across `rtxremix-java/src/`. Keep game-state capture and Fabric
integration in the mod, not in the shim. Wrapper and affected mod callers
change in the same pull request. The fork's own features reuse the existing
batched `updateTextureFromMemory`, config-variable and config-layer entry points.
The wrapper otherwise changes by taking upstream's changes to it (Java 8
compatibility, the `remixCall` fault guard, crash dumps without the sign-in
token, the water normal generator), so that those keep merging. The fork's own
additions are two. The `flags` argument of `createTextureFromMemory` carries a
field the C API already had: without it no texture can be made without mips, and
no runtime option does that for one texture. `runtimeLoadFailure` says why the
runtime's DLL did not load, the Windows error and the C++ runtime
(`msvcp140.dll`) in use, which only the bridge can read at that moment: a Java
with one older than 14.38 gives error 1114, a missing file 126 (#46).

The wrapper's source of truth, in order, is:

1. `rtxremix-java/src/com/nvidia/rtxremix/`: `RemixAPI.java` is the facade,
   `RemixBridge.java` declares static JNI entry points, and the other API types
   are data holders, builders, constants, handles, and small utilities such as
   `CommandLineRedaction`.
2. `rtxremix-java/native/remixbridge.cpp`: loads `d3d9.dll`, calls
   `remixapi_InitializeLibrary`, stores the native interface, and forwards calls.
   `water_normals.cpp` beside it generates the water normal flipbook and never
   touches the runtime.
3. `rtxremix-java/native/include/remix_c.h`: the copied C API header.
4. `rtxremix-java/native/build_native.bat`: the MSVC bridge build.
5. `packman/remix-sdk.packman.xml`: the published runtime pins.
6. SDK source management in `tools/src/rtx_tools/sdk.py` and fetching in `build.gradle`.

The root Gradle build compiles the Java sources directly and builds
`remixbridge.dll` into `build/native/{win64|arm64}/`. There is no separate
wrapper Java build or example launcher. The native build needs Visual Studio
C++ tools and `JAVA_HOME` pointing to a 64-bit JDK 25. It uses the
copied header unless `REMIX_INCLUDE` explicitly selects another directory.
The supported targets are Windows x64 and ARM64; agent shells may be POSIX
even though the Gradle wrapper and native compiler entry points are batch scripts.

Runtime payloads live in `remix-runtime/{win64|arm64}/`, outside `build/` so
Gradle `clean` cannot traverse Packman links into the shared package cache.
The runtime textures' link, `remix-runtime/textures/`, sits beside them, and so
does `remix-runtime/rtxio/`, NVIDIA's `rtxio.dll` for Windows 10: the one in the
pinned win64 runtime imports IoRing, which only Windows 11 has, and the whole
runtime then failed to load with Windows error 127 (#46). `build.gradle` and
`install.py` put the fixed DLL in its place wherever they stage that runtime, and
leave a local runtime its own. Drop it when a runtime carries the fix, and compare
the imports of a new runtime's DLLs with the Windows 10 SDK before moving to it. Packman
makes these links as junctions or directory symlinks depending on the machine.
Treat them as read-only, and keep every Packman link under
`remix-runtime/`, which git has never tracked: a checkout of a commit that
tracks files under a link writes and deletes them in the shared cache. Staging and packaging combine the selected
SDK with the separately built bridge; never write the bridge into a
Packman-managed directory. The SDK contains `d3d9.dll`, dependent runtime DLLs,
and USD plugin payload under `usd/`. SDK payloads and bridge outputs stay
ignored by Git.

Gradle fetches a missing SDK before `syncRuntimeSdk` and fetches the selected
architectures before packaging. Existing runtime directories and local overrides
are left alone. Run source-management commands from the repository root:

- `tools\rtx.bat sdk status --arch {win64|arm64}` reports the staged source and
  local-copy freshness without changing it.
- `tools\rtx.bat sdk local --arch {win64|arm64} [PATH | --path <path>]` replaces
  the selected link with a snapshot copy and writes `.local-sdk-source`.
  Without a path, it reuses the sentinel's source, then `sdk.localPath` from
  ignored `tools/config.local.json`, then `../dxvk-remix/_output`. Relative
  paths start at the repository root. Worktrees can set that local default
  once or pass a path. `sdk restage` refreshes the recorded snapshot, and
  `sdk auto-restage [on|off]` controls whether launch re-stages a changed local
  build (on by default).
- `tools\rtx.bat sdk packman --arch {win64|arm64|all}` clears local staging
  and restores the pinned runtime. It is a no-op on the pinned version unless
  `--force` is passed.
- `tools\rtx.bat sdk tracy-tools` fetches the pinned Tracy tools.
- Bridge-only builds use `gradlew.bat compileNativeWin64 compileNativeArm64`,
  or `rtxremix-java/native/build_native.bat x64` or `arm64`.

Every call from the bridge into the runtime, the Remix C API, its D3D9
objects, and its Tracy exports, goes through `remixCall`. The exceptions are
`LoadLibraryW` and `FreeLibrary` of `d3d9.dll`, which run its `DllMain` under
the loader lock. Remix calls run on Java threads, where on x64 HotSpot catches
a native fault before any unhandled-exception filter; there the guard hands a
fatal fault in the runtime to the runtime's crash reporter first and leaves
faults in `jvm.dll`, stack overflows, and floating-point exceptions to
HotSpot. Other architectures leave every fault to HotSpot until forwarding is
checked on them, and `-Drtxremix.forwardRemixFaults=false` does the same on
x64. Keep the guarded body to the call itself: marshalling, string lengths,
and vtable loads stay outside it.

The C API is reached only through JNI, never a JNA interface table. Java-side
handles stay raw `long` values, not JNA `Pointer`s or wrapper objects. Native
methods that require direct `ByteBuffer`s must never receive heap buffers;
document buffer directness on every new JNI entry point.

## Runtime And Java API Changes

A change to native API functions, structure layouts, atlas animation forwarding,
or runtime assets may span the separate native runtime, the integrated wrapper,
and the mod, so check all three layers explicitly. Renderer behavior and the
C API surface belong in dxvk-remix; marshalling and Java API types belong in
the shim.

Once the matching runtime package is published, update both architecture pins
in `packman/remix-sdk.packman.xml`, the copied header, JNI marshalling in
`rtxremix-java/native/remixbridge.cpp`, `RemixBridge.java`, `RemixAPI.java`,
affected data-holder types, and mod callers together. The copied header
matches the pinned runtime, which can be ahead of dxvk-remix `main`; never
edit it in isolation. From the repository root, restore the SDKs with
`.\tools\rtx.bat sdk packman --arch all` and rebuild the bridges with
`.\gradlew.bat compileNativeWin64 compileNativeArm64`.

`StructType.java` constants must exactly match `REMIXAPI_STRUCT_TYPE_*` in
the copied header. Parallel API additions can claim the same number; after
rebasing, assign any colliding new type the next free value in all four places:

1. `public/include/remix/remix_c.h` in dxvk-remix.
2. `src/dxvk/rtx_render/rtx_remix_specialization.inl` in dxvk-remix.
3. `rtxremix-java/native/include/remix_c.h` here.
4. `rtxremix-java/src/com/nvidia/rtxremix/StructType.java` here.

The copied header defines `REMIXAPI_VERSION_{MAJOR,MINOR,PATCH}`. The JNI
bridge passes those constants through `REMIXAPI_VERSION_MAKE(...)` to
`remixapi_InitializeLibrary`; version changes must keep the header, bridge,
facade, and runtime payload in step.

Verify the full root `build`, `test`, and `tools\rtx.bat launch` path before
requesting review. Compilation and JVM tests do not exercise JNI loading or
rendering. Open the pull request only once the runtime package that implements
the change is published and pinned: the runtime is distributed as binaries, so
the package is what makes a change public. The header and facade must never run
ahead of it.

## Tests

JVM tests live under `src/test/java/` and `gradlew.bat test` runs them all;
`TerrainStateTest` and its `terrain/` neighbours cover the chunk pipeline.
The suite does not cross the JNI boundary or render, so a rendering change is
verified by launching with `tools\rtx.bat launch` and looking, or with the
screenshot tool's shot sets (`tools\rtx.bat screenshots refresh`).

Python tooling uses `tools\rtx.bat check --tests` for its test suite.
Its shared defaults pin the demo world and art pack without selecting a
graphics preset; machine-local choices belong in ignored
`tools/config.local.json`. See `tools/AGENTS.md` for the configuration and
benchmark contracts.

Keep implementation plans and task checklists outside the repository. Source
and maintained guides are the durable record, not planning scaffolding.
