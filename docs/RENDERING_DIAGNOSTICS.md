# Rendering Diagnostics

Read the [architecture and invariants](../AGENTS.md#architecture) first. This
guide explains failure signatures and the ownership boundaries behind them;
[Benchmarking](../tools/docs/BENCHMARKING.md) owns measured counters and
[Profiling](../tools/docs/PROFILING.md) owns capture analysis.

## World Transitions

Fabric's `ClientPlayConnectionEvents.JOIN` and `DISCONNECT` are not paired.
`DISCONNECT` fires when the connection closes. A server reconfiguration
(`EnterReconfigurationS2CPacket`) switches the play handler to a configuration
handler without closing that connection, clears `client.world`, and fires
`JOIN` again when play resumes. Modded servers and proxies switching backends
can do this; the integrated server does not reconfigure.

The `RtxRemixMod` disconnect cleanup therefore does not run on that path:
renderer world clear, benchmark and camera session reset, and world conf-layer
release cannot be assumed to have happened. The null-world frame path hides
retained terrain and discards the prepared particle payload. Join handlers
must release the previous session before acquiring the next one, as the zone
registry clear and `ConfLayerDriver.onWorldJoin` do.

Schedule transition work through the client executor and re-check the session
when it runs. A flag drained from `LevelRenderEvents` or the submit hook will
not drain while the world is null. It can instead clear native resources in
the first frame of the next world, during their reinitialization.

## Terrain Recapture

`RtxRemixMod.rebuildLoadedTerrain()` owns the full recapture sequence:

1. Clear the Remix terrain through `ChunkManager.clear()`.
2. Snapshot `builtSections(client)` before `LevelExtractor.allChanged()`
   forgets the old section slots, then reload vanilla terrain.
3. Call `recaptureTerrainForRemix(client, built)` to explicitly queue that set.

The RTX toggle and material/texture reload paths preserve the same contract.
A clear alone leaves an empty path-traced world until vanilla happens to
rebuild. A reload alone schedules only what its current occlusion graph
reaches and can omit terrain the prior scene held. The explicit queue restores
the previously built set, including accepted work still pending from an earlier
recapture in the same world. It does not capture every loaded section, which
would add terrain the scene never held and increase memory use. `/rtx reload`
uses this sequence too.

A settings transaction triggers one recapture, not one per slider step. When
it is expensive, investigate page sizing, native work and runtime capacity,
rather than silently omitting one of the steps. Queue waiting and the two
retirement gates are documented in [Tuning](TUNING.md#terrain-capture).

## Block Lights And Resource Reload

`BlockLightRuleManager` loads built-in rules from `BlockLightDefaults` and
resource-pack rules under `rtx_remix/block_lights/`. One `BlockLightKey`
(position, rule id, light index) owns one `RemixLight`; a rule can emit multiple
lights per block, and lights are not clustered. `TerrainState` owns the
section light set and connectivity flood; `ChunkManager.draw` applies the
culls and counts their outcomes. `/rtx lights` prints each rule's drawn and
loaded counts: a light in view that reads 0 drawn was culled by the flood or
the reach test. The [resource-pack guide](RESOURCE_PACKS.md) describes
authoring rules.

A Block Lights multiplier only scales radiance, so committing one never
recaptures terrain. `ChunkManager.refreshBlockLightIntensities()` queues an
in-place update for each existing light whose fingerprint no longer matches,
under the same light budget as creation. Each `TerrainLight` keeps the
`LightEntry` it was built from for this. The multiplier is part of the light
fingerprint, so a section captured after the change updates the lights it
would otherwise keep. A full rebuild for this used to destroy and recreate
every terrain mesh and BLAS at once, and repeated commits were reported to
push video memory to about 20 GB.

Keep `BlockLightDefaults` and `BlockLightIntensityControls` in lockstep.
`validateBuiltInRules` requires the built-in rule ids and slider control ids to
match when the catalog is built during resource reload. A mismatch throws from
the reload. Minecraft can then clear the selected packs and return to the
title screen, leaving a quick-play launch waiting for a world it will never
join. Read `logs/latest.log`, not just the launcher's final timeout.
`BlockLightIntensityControlsTest` checks distinct control mappings but cannot
build the registry-bootstrapped catalog.

## Entity Geometry And Motion

Capture uses vanilla's `EntityRenderDispatcher` only on the render thread.
The dispatcher owns one renderer and mutable model per entity type, so a
parallel gather would race on model part angles.

Minecraft's model parts are rigid: their pivot belongs in the instance
transform, not a skinning stream. Skinning would add CPU mesh work in the
runtime without deforming any vertices. GPU-instanced `RemixAPI.drawInstanced`
is not interchangeable with retained parts either: the runtime can derive
previous and current transforms from the same per-instance array beneath an
identity parent, yielding zero motion and denoiser trails. Verify the matching
runtime's transform-history behavior before changing the submission model.
`Ent.Draws` near `Ent.Bones` is expected for one instance per rigid part;
`Ent.MeshCreates`, not that ratio, exposes pooled-mesh misses.

Flat item cards use rectangles of opaque texels instead of two full faces.
The runtime resumes a ray after a transparent texel from an origin displaced
by a few floating-point units along the normal. A surface within that offset,
such as a held flame crossing the card, can be skipped and show a hairline of
background. The offset grows with world-position magnitude, and the view-model
rig is scaled by `RemixFirstPersonPass.VIEW_MODEL_SCALE`. Compare near the
origin and thousands of blocks away before attributing a distance-dependent
artifact to capture. Sprites exceeding
`RemixCapturingConsumer.MAX_CARD_FACE_RECTS` retain full faces and their alpha
relaunch behavior.

## Flashback Player Visibility

The optional integration supports Flashback 0.43.6 and later releases for Minecraft 26.3.
It compiles against 0.43.6 and neither bundles nor requires Flashback. Older
versions and prereleases log a warning and skip the integration. `FlashbackVisibility` reads the editor state
selected by `EditorStateManager.getCurrent()`, including an export job's state.

Player List **Hide/Show** changes a UUID set; **Hide All Spectators** and
entity-type filters also suppress entities through the dispatcher. Visuals'
**Render Players** and **Render Entities** instead guard vanilla's entity
submit call, classifying the extracted `AvatarRenderState`. Remix captures
outside both those vanilla paths for off-screen shadows, reflections, and the
local first-person body. `RemixEntityPass` applies the logical exclusions to
both capture paths and before pose reuse, without applying raster frustum or
distance culling. Hiding discards cached poses; normal frame-end retirement
removes retained parts before scene submission. Showing again extracts a fresh
pose. Ordinary invisibility and the separate first-person hands/items pass keep
their existing behavior. Independent analytic lights are not changed.

To verify in game, compare RTX off and on in the same replay. Hide and show one
recorded player, leaving another visible; test Render Players separately from
Render Entities. Repeat before and after capture, near the camera and beyond
64 blocks, while facing away, paused, playing, seeking, spectating, and exporting.
Check direct views, shadows, and reflections, then check ordinary first-person
body shadows/reflections and hands/items without Flashback. Record the surviving
entity's ID/UUID before attributing a model to duplicate capture: the replay
viewer has a separate UUID from recorded players. JVM tests cover admission,
pose invalidation, optional loading, and retirement, but do not establish visual
correctness or native renderer behavior.

## Material Updates And Surface Capacity

`RemixMaterialStore.update` uses the runtime's `UpdateMaterial` to mutate a
live material without changing its handle. Terrain pages and pooled meshes
that baked the handle then use the new parameters without rebuilding. Sun,
moon and star opacity, cloud tint, and the active beacon lens use this path.
Destroying and recreating the material instead orphans the baked handles and
requires recapture.

Success from the API alone is not proof of a visible update. The runtime can
reject a type or sprite-sheet-layout change with a warning, and updates rely
on the GPU-resident scene path. Verify the effect in game before removing a
recapture path. These semantics belong to the runtime revision pinned by
`packman/remix-sdk.packman.xml`; this repository's unit tests do not execute
that implementation.

Mod-built material parameters are not automatically exposed as `rtx.*` options.
`SetConfigVariable` accepts registered options and valid keys in registered
dynamic namespaces, not arbitrary material fields; `GetConfigVariableResolved`
reads back a registered option's resolved value, not a material's. A tunable
mod-built material parameter therefore
needs a mod-owned setting that the mod parses unless the runtime explicitly
exposes it.

Per-frame `drawInstance` submissions, including sky, clouds, the block outline
and particles, can return success while the runtime drops them for lack of a
free surface slot. `Cloud.Draws` counts calls made, not surfaces accepted, and
`latest.log` need not contain an error. Sky and cloud draws arrive late, so
intermittently missing clouds under load are a reason to inspect the runtime
log, not proof that the cloud generator failed.

Look in `rtx-remix/logs/remix-dxvk.log` under the game directory for
`GPU-resident scene exceeded its fixed surface capacity`. The runtime emits
that warning only once per process. Retained terrain/entity adds instead fail
through `sceneInstanceAdd`. Bursts can exhaust capacity while frees are still
pending and replacements arrive, even if steady-state use is low. The native
runtime owns the capacity and warning behavior; inspect that build rather than
hardcoding its pool size here.

## Separating Capture From Shading

Use a [Remix debug view](GETTING_STARTED.md#viewing-a-remix-debug-view) to isolate
texture coordinates, normals, emission, or mesh identity. A defect already
visible in those inputs points toward capture or its native interpretation;
a clean input with a defect only in the final image points toward shading or
denoising. Include player coordinates in the report and compare the same pose,
settings and resource pack. The [contribution guide](../CONTRIBUTING.md#visual-comparisons)
explains repeatable captures.
