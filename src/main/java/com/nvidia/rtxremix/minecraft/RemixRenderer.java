/*
 * SPDX-FileCopyrightText: Copyright (c) 2024-2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft;

import com.mojang.blaze3d.vertex.PoseStack;
import com.nvidia.rtxremix.core.CrashReportTags;
import com.nvidia.rtxremix.core.RuntimeHome;
import com.nvidia.rtxremix.CameraInfo;
import com.nvidia.rtxremix.CameraInfoParameterizedEXT;
import com.nvidia.rtxremix.CameraType;
import com.nvidia.rtxremix.InteropInfo;
import com.nvidia.rtxremix.PresentInfo;
import com.nvidia.rtxremix.RemixAPI;
import com.nvidia.rtxremix.RemixException;
import com.nvidia.rtxremix.StartupInfo;
import com.nvidia.rtxremix.minecraft.util.FailureLogThrottle;
import com.nvidia.rtxremix.minecraft.asset.RemixInstanceStore;
import com.nvidia.rtxremix.minecraft.asset.RemixLightStore;
import com.nvidia.rtxremix.minecraft.asset.RemixMaterial;
import com.nvidia.rtxremix.minecraft.asset.RemixMaterialStore;
import com.nvidia.rtxremix.minecraft.asset.RemixMeshStore;
import com.nvidia.rtxremix.minecraft.asset.RemixTexture;
import com.nvidia.rtxremix.minecraft.asset.RemixTextureStore;
import com.nvidia.rtxremix.minecraft.asset.SceneSpace;
import com.nvidia.rtxremix.minecraft.benchmark.BenchmarkController;
import com.nvidia.rtxremix.minecraft.gl.CompositeHold;
import com.nvidia.rtxremix.minecraft.gl.GlInterop;
import com.nvidia.rtxremix.minecraft.gl.RemixPresentationWindow;
import com.nvidia.rtxremix.minecraft.gl.PresentationMode;
import com.nvidia.rtxremix.minecraft.util.CleanupSteps;
import com.nvidia.rtxremix.minecraft.light.LightManager;
import com.nvidia.rtxremix.minecraft.logic.ViewDistanceFade;
import com.nvidia.rtxremix.minecraft.profiling.PerformanceTimer;
import com.nvidia.rtxremix.minecraft.profiling.ProfileScope;
import com.nvidia.rtxremix.minecraft.settings.PostProcessingSettings;
import com.nvidia.rtxremix.minecraft.sky.SkyRenderer;
import com.nvidia.rtxremix.minecraft.terrain.ChunkManager;
import com.nvidia.rtxremix.minecraft.lod.LodTerrain;
import com.nvidia.rtxremix.minecraft.texture.AtlasAnimationForwarder;
import com.nvidia.rtxremix.minecraft.compat.immediatelyfast.SignTextGeometryCache;
import com.nvidia.rtxremix.minecraft.texture.BlockTextureManager;
import com.nvidia.rtxremix.minecraft.texture.ParticleAtlasManager;
import com.nvidia.rtxremix.minecraft.particle.RemixParticleRenderer.PreparedFrame;
import com.nvidia.rtxremix.minecraft.particle.RemixParticleRenderer;
import com.nvidia.rtxremix.minecraft.weather.Puddles;
import com.nvidia.rtxremix.minecraft.weather.RainSurfaces;
import com.nvidia.rtxremix.minecraft.weather.RemixWeatherRenderer;
import com.nvidia.rtxremix.minecraft.lens.LensEffects;
import com.nvidia.rtxremix.minecraft.camera.CameraController;
import com.nvidia.rtxremix.minecraft.camera.LevelViewPose;
import com.nvidia.rtxremix.minecraft.camera.PortalWarp;
import com.nvidia.rtxremix.minecraft.camera.WorldCameraAxes;
import com.nvidia.rtxremix.minecraft.logic.ConfLayerDriver;
import com.nvidia.rtxremix.minecraft.logic.ZoneRegistry;
import com.nvidia.rtxremix.minecraft.entity.EntityRenderContext;
import com.nvidia.rtxremix.minecraft.entity.RemixBlockDamagePass;
import com.nvidia.rtxremix.minecraft.entity.RemixBlockEntityPass;
import com.nvidia.rtxremix.minecraft.entity.RemixBlockOutlinePass;
import com.nvidia.rtxremix.minecraft.entity.RemixEntityPass;
import com.nvidia.rtxremix.minecraft.entity.RemixEntitySubmitter;
import com.nvidia.rtxremix.minecraft.entity.RemixFirstPersonPass;
import com.nvidia.rtxremix.minecraft.entity.RenderStateOwner;
import com.nvidia.rtxremix.minecraft.cloud.CloudRenderer;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.SharedConstants;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.FirstPersonHandsAndItemsRenderer;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.state.level.BlockBreakingRenderState;
import net.minecraft.client.renderer.state.level.BlockOutlineRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.client.renderer.state.level.FirstPersonHandsAndItemsRenderState;
import net.minecraft.client.renderer.state.level.PlayerRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GLCapabilities;
import org.lwjgl.sdl.SDLProperties;
import org.lwjgl.sdl.SDLVideo;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Render-thread bridge between Minecraft's world and the RTX Remix runtime.
 *
 * <p>Owns Remix initialization against the Minecraft window, per-frame capture
 * of the scene (terrain, entities, block entities, particles, weather, sky,
 * clouds and lights) into Remix meshes, materials and instances, and camera and
 * frame submission. All of it runs once per rendered frame on the render
 * thread, not once per client tick.
 *
 * <p>Remix renders into a Vulkan image that {@link GlInterop} imports into
 * OpenGL through {@code EXT_memory_object} and {@code EXT_semaphore}. Minecraft
 * composites its own GL output onto that shared image, and {@link
 * #presentFrameVk()} hands the result back to Remix to put on screen.
 */
public class RemixRenderer {

    private static final Logger LOGGER = LoggerFactory.getLogger(RemixRenderer.class);
    private static final float[] NO_SUN = {0.0f, -1.0f, 0.0f};

    /**
     * Launcher options that carry the player's name, session token and account
     * IDs. The runtime's crash dumps copy the process command line, so their
     * values are blanked before the runtime loads. Minecraft parsed them at
     * startup.
     */
    private static final List<String> ACCOUNT_OPTIONS =
            List.of("--username", "--accessToken", "--uuid", "--xuid", "--clientId");

    /**
     * Whether a fatal fault inside a Remix call goes to the runtime's crash
     * reporter. False leaves it to HotSpot, whose {@code hs_err_pid*.log} keeps
     * the Java frames that led to the call.
     */
    private static final boolean FORWARD_REMIX_FAULTS =
            Boolean.parseBoolean(System.getProperty("rtxremix.forwardRemixFaults", "true"));

    /**
     * {@code runtime} crashes the game inside a Remix call on the render thread
     * once {@link #FAULT_IN_REMIX_CALL_FRAME} frames have been presented, and
     * {@code jvm} faults inside {@code jvm.dll} under the same call instead.
     * Checks where a native crash on the render thread is reported.
     */
    private static final String FAULT_IN_REMIX_CALL = System.getProperty("rtxremix.debug.faultInRemixCall", "");
    private static final int FAULT_IN_REMIX_CALL_FRAME = 120;

    // Remix API instance
    private RemixAPI remixApi;
    private boolean initialized = false;
    private long windowHandle;
    private long sdlWindowHandle;
    private RemixPresentationWindow presentationWindow;
    private int presentationSourceFbo = -1;
    private int presentationSourceWidth;
    private int presentationSourceHeight;
    /** Overlay source chosen by the latest {@link #blitVkImageToGL(boolean)}. */
    private CompositeHold.Decision overlayDecision = new CompositeHold.Decision(
            CompositeHold.Source.INTEROP, false, false, false, false);
    
    private GlInterop interopGlVk = null;
    
    private boolean submitFrameCalled = false;
    /**
     * One per step of the frame that continues past a failure, and one for the frame itself:
     * a persistent failure logs once rather than every frame (a broken light logged 4,000
     * traces in a minute).
     */
    private final FailureLogThrottle lightFailures = new FailureLogThrottle(LOGGER, "Light update");
    private final FailureLogThrottle chunkFailures = new FailureLogThrottle(LOGGER, "Chunk update");
    private final FailureLogThrottle lodFailures = new FailureLogThrottle(LOGGER, "LOD terrain update");
    private final FailureLogThrottle entityFailures = new FailureLogThrottle(LOGGER, "Entity rendering");
    private final FailureLogThrottle outlineFailures = new FailureLogThrottle(LOGGER, "Block outline rendering");
    private final FailureLogThrottle skyFailures = new FailureLogThrottle(LOGGER, "Sky rendering");
    private final FailureLogThrottle cloudFailures = new FailureLogThrottle(LOGGER, "Cloud rendering");
    private final FailureLogThrottle frameFailures = new FailureLogThrottle(LOGGER, "Frame rendering");
    private final FailureLogThrottle[] failureLogs = {
            lightFailures, chunkFailures, lodFailures, entityFailures,
            outlineFailures, skyFailures, cloudFailures, frameFailures};
    private boolean presentFailureLogged = false;
    private int presentedFrames = 0;

    // Scene managers
    private ChunkManager chunkManager;
    private LodTerrain lodTerrain;
    // Zones authored via command blocks / commands; written on the server and
    // client threads, read per-frame on the render thread.
    private final ZoneRegistry zoneRegistry = new ZoneRegistry();
    // Drives the minecraft-logic conf option-layers per frame; acquired during
    // initialize(), so it is null only before the renderer comes up.
    private ConfLayerDriver confLayerDriver;
    private LightManager lightManager;
    private SkyRenderer skyRenderer;
    private CloudRenderer cloudRenderer;
    private BlockTextureManager textureManager;
    private PostProcessingSettings postProcessingSettings;
    
    // Entity rendering pipeline: vanilla capture + skinned submission
    private RemixEntityPass entityPass;
    private RemixEntitySubmitter entitySubmitter;
    private RemixFirstPersonPass firstPersonPass;

    // Block entity rendering: captured in place from vanilla's dispatcher and
    // submitted through the entity submitter with the block entity as owner
    private RemixBlockEntityPass blockEntityPass;
    private boolean entityAtlasPreloadPending = true;

    // Block-breaking cracks: captured in place from vanilla's damage render and
    // submitted through the entity submitter as terrain decals
    private RemixBlockDamagePass blockDamagePass;

    // Targeted-block outline: Fabric event capture + dynamic Remix submission
    private RemixBlockOutlinePass blockOutlinePass;

    // Particle rendering: atlas manager + per-frame renderer
    private ParticleAtlasManager particleAtlasManager;
    private RemixParticleRenderer particleRenderer;
    private RemixWeatherRenderer weatherRenderer;
    private final LensEffects lensEffects = new LensEffects();
    private float farPlane = 1000.0f;
    private float nearPlane = 0.05f;
    private final OrthographicView orthographicView = new OrthographicView();
    private final RainSurfaces rainSurfaces = new RainSurfaces();
    private final Puddles puddles = new Puddles();
    private final ExecutorService particleExecutor = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "RTX Remix Particles");
        thread.setDaemon(true);
        return thread;
    });
    private volatile CompletableFuture<ParticleRenderResult> particleRenderFuture;
    // Double-buffer: holds frame N's prepared particles for submission during frame N+1.
    private PreparedFrame pendingParticleFrame;
    private long particleNanosThisFrame;
    /** World the pending payload was prepared against, so a swap cannot publish it. */
    private ClientLevel pendingParticleFrameWorld;
    
    // Deferred operations: flags are set from any thread, executed on the render thread.
    private volatile boolean pendingTextureReload = false;
    private volatile boolean pendingTerrainRecaptureAfterTextureReload = false;
    
    // Performance timing & benchmarking
    private final PerformanceTimer perfTimer = new PerformanceTimer();
    private final CameraController cameraController = new CameraController();
    private final BenchmarkController benchmarkController = new BenchmarkController(cameraController);
    private int perfCamera = -1;
    private int perfLights = -1;
    private int perfChunkGen = -1;
    private int perfChunkDraw = -1;
    private int perfEntities = -1;
    private int perfSky = -1;
    private int perfClouds = -1;
    private int perfCloudGen = -1;
    private int perfAtlas = -1;
    private int perfSubmit = -1;
    private int cntEntities = -1;
    private int cntEntLayers = -1;
    private int cntEntDraws = -1;
    private int cntEntBones = -1;
    private int cntEntMeshCreates = -1;
    private int cntCloudVisible = -1;
    private int cntCloudInstances = -1;
    private int cntCloudPaletteCreates = -1;
    private int cntCloudDraws = -1;
    private int cntCloudVertices = -1;
    private int cntCloudTriangles = -1;
    private int cntEntSkipped = -1;
    private int perfEntCapture = -1;
    private int perfEntSubmit = -1;
    private int perfEntOffSweep = -1;
    private int cntEntOffFrustum = -1;
    private int cntEntOffDraws = -1;
    private int cntEntOffReused = -1;
    private int cntEntPoolSize = -1;
    private int perfBlockEntityCapture = -1;
    private int perfBlockEntitySubmit = -1;
    private int cntBlockEntities = -1;
    private int cntBlockEntityParts = -1;
    private int cntBlockEntityMeshCreates = -1;
    private long lastCameraMediumHandle = Long.MIN_VALUE;
    private final ViewDistanceFade viewDistanceFade = new ViewDistanceFade();
    private int perfParticles = -1;
    private int cntParticles = -1;
    private int cntParticleDraws = -1;
    private int cntParticleDynamicQuads = -1;
    private int cntParticleNewSlots = -1;
    private int cntParticleRemovedSlots = -1;
    private int cntParticleCapacityGrows = -1;
    private int cntParticleCapacity = -1;
    private int cntParticleMeshUpdates = -1;
    
    public RemixRenderer() {
    }
    
    /**
     * Initializes the RTX Remix runtime with the Minecraft window
     */
    public void initialize() {
        LOGGER.info("Initializing RTX Remix renderer...");

        try {
            lastCameraMediumHandle = Long.MIN_VALUE;

            Minecraft client = Minecraft.getInstance();
            long sdlHandle = client.getWindow().handle();
            sdlWindowHandle = sdlHandle;
            
            windowHandle = getHwndFromSdl(sdlHandle);
            
            if (windowHandle == 0) {
                throw new RuntimeException("Failed to get native window handle");
            }
            
            LOGGER.info("Got window handle: 0x{}", Long.toHexString(windowHandle));
            
            Path gameDir = FabricLoader.getInstance().getGameDir();
            Path dll = runtimeDll(gameDir);
            if (!Files.isRegularFile(dll)) {
                throw new IllegalStateException("RTX Remix runtime not found at " + dll
                        + "; reinstall the mod or run gradlew setupRuntime");
            }
            LOGGER.info("Loading Remix from: {}", dll);

            String dllPath = dll.toAbsolutePath().toString();
            int blankedValues = RemixAPI.redactCommandLineOptions(dllPath, ACCOUNT_OPTIONS);
            LOGGER.info("Blanked {} account values in the process command line", blankedValues);

            // A launcher may start the game in another directory than the game's, where the
            // runtime would look for rtx.conf and write its logs and caches (upstream #117).
            // Applied before the runtime loads, since it fixes some of its locations then.
            RuntimeHome runtimeHome = RuntimeHome.resolve(
                    gameDir, Path.of(RemixAPI.processWorkingDirectory(dllPath)), System::getenv);
            if (!runtimeHome.environment().isEmpty()) {
                LOGGER.info("The working directory {} is not the game directory {}, so RTX Remix "
                                + "is pointed at the game directory through {}",
                        runtimeHome.workingDirectory(), runtimeHome.home(), runtimeHome.environment().keySet());
            }
            for (String warning : runtimeHome.warnings()) {
                LOGGER.warn(warning);
            }
            RemixAPI.setProcessEnvironment(dllPath, runtimeHome.environment());
            if (!RemixAPI.setCrashDirectory(dllPath, runtimeHome.crashDirectory().toString())) {
                LOGGER.warn("{} is too long a path for the bridge's crash files; they go to "
                        + "crash\\ under the working directory, {}",
                        runtimeHome.crashDirectory(), runtimeHome.workingDirectory());
            }

            remixApi = RemixAPI.load(dllPath);
            LOGGER.info("RTX Remix API loaded successfully");
            if (!FORWARD_REMIX_FAULTS) {
                remixApi.setFaultForwarding(false);
                LOGGER.info("Native crashes in Remix calls go to hs_err_pid*.log, as rtxremix.forwardRemixFaults=false asks");
            }

            if (Boolean.getBoolean("rtxremix.crashDumpDetail")) {
                remixApi.setCrashDumpDetail(true);
                LOGGER.warn("rtxremix.crashDumpDetail is on: a crash dump in crash\\ can include "
                        + "the launcher's access token, so keep it private");
            }

            // The runtime's crash reports name the game after the executable, java.exe; these
            // tags say which mod release, Minecraft version and loader it was (upstream #133).
            // Written before startup(), so the runtime has them when it first reads its options,
            // and before RTXREMIX_EXTRA_RTXCONF, which may override them.
            String crashReportTags = CrashReportTags.optionValue(
                    FabricLoader.getInstance().getModContainer("rtx-remix-renderer")
                            .map(mod -> mod.getMetadata().getVersion().getFriendlyString()).orElse(null),
                    SharedConstants.getCurrentVersion().name(), "fabric");
            LOGGER.info("Crash report tags: {}", crashReportTags);
            remixApi.setConfigVariable(CrashReportTags.OPTION, crashReportTags);

            // RTXREMIX_EXTRA_RTXCONF="rtx.a=1;rtx.b=true" applies arbitrary rtx.conf
            // overrides for this session. Applied before startup() so options that
            // are only read at device/swapchain creation (e.g. frame generation)
            // take effect. Benchmark runs use this for per-run config matrices.
            String extraConf = System.getenv("RTXREMIX_EXTRA_RTXCONF");
            if (extraConf != null && !extraConf.isBlank()) {
                for (String pair : extraConf.split(";")) {
                    int eq = pair.indexOf('=');
                    if (eq <= 0) {
                        LOGGER.warn("RTXREMIX_EXTRA_RTXCONF: skipping malformed entry '{}'", pair);
                        continue;
                    }
                    String key = pair.substring(0, eq).trim();
                    String value = pair.substring(eq + 1).trim();
                    LOGGER.info("RTXREMIX_EXTRA_RTXCONF: {} = {}", key, value);
                    remixApi.setConfigVariable(key, value);
                }
            }

            // RTXREMIX_WINDOW_POS="x,y" moves the window before startup() so the
            // swapchain is created on the monitor that will display it (benchmarks
            // use this to target a specific monitor, e.g. a 4K panel at a negative
            // desktop coordinate). SDL dispatches to its window thread when required.
            String windowPos = System.getenv("RTXREMIX_WINDOW_POS");
            if (windowPos != null && !windowPos.isBlank()) {
                String[] parts = windowPos.split(",");
                try {
                    int x = Integer.parseInt(parts[0].trim());
                    int y = Integer.parseInt(parts[1].trim());
                    SDLVideo.SDL_SetWindowPosition(sdlHandle, x, y);
                    LOGGER.info("RTXREMIX_WINDOW_POS: moved window to ({}, {})", x, y);
                } catch (RuntimeException e) {
                    LOGGER.warn("RTXREMIX_WINDOW_POS: could not apply '{}': {}", windowPos, e.getMessage());
                }
            }

            {
                if (checkExternalMemorySupport()){
                    LOGGER.info("GL interop: required GL extensions are supported");
                } else {
                    LOGGER.error("GL interop: required GL extensions are not supported. Remix present via GL-VK interop will not work.");
                    throw new RuntimeException("GL interop: required GL extensions are not supported");
                }

                PresentationMode presentationMode = PresentationMode.configured();
                if (presentationMode == PresentationMode.CHILD) {
                    presentationWindow = new RemixPresentationWindow(windowHandle,
                            client.getWindow().getWidth(), client.getWindow().getHeight());
                    windowHandle = presentationWindow.handle();
                }
                LOGGER.info("Remix presentation mode: {}", presentationMode);
                StartupInfo startupInfo = StartupInfo.builder()
                    .hwnd(windowHandle)
                    .forceNoVkSwapchain(false)
                    .interopImage(true)
                    .build();
                remixApi.startup(startupInfo);
                LOGGER.info("RTX Remix API started");

            }

            postProcessingSettings = new PostProcessingSettings(remixApi::setConfigVariable);
            
            // NOTE: Submit() allocates the image, but semaphores are always ready
            InteropInfo interopInfo = remixApi.dxvkGetInteropInfo();
            LOGGER.info(
                    "GL interop: got Remix info: dxvkDoneSemaphore_Handle=0x{}, clientDoneSemaphore_Handle=0x{}, imageMemory_Handle=0x{}, w={}, h={}",
                    Long.toHexString(interopInfo.dxvkDoneSemaphore_Handle),
                    Long.toHexString(interopInfo.clientDoneSemaphore_Handle),
                    Long.toHexString(interopInfo.imageMemory_Handle),
                    interopInfo.width, interopInfo.height);

            interopGlVk = new GlInterop(interopInfo);
            LOGGER.info(
                    "GL interop created: vkDoneSemaphore=0x{}, clientDoneSemaphore=0x{}",
                    Integer.toHexString(interopGlVk.getVkDoneSemaphore()),
                    Integer.toHexString(interopGlVk.getClientDoneSemaphore()));
            
            textureManager = new BlockTextureManager(this);
            chunkManager = new ChunkManager(this);
            lodTerrain = new LodTerrain(perfTimer);
            lightManager = new LightManager(this);
            skyRenderer = new SkyRenderer(this);
            cloudRenderer = new CloudRenderer(this);
            
            particleAtlasManager = new ParticleAtlasManager(this);
            entityPass = new RemixEntityPass(lightManager::ownsLightThisFrame);
            entitySubmitter = new RemixEntitySubmitter(remixApi, particleAtlasManager);
            firstPersonPass = new RemixFirstPersonPass();

            blockEntityPass = new RemixBlockEntityPass();
            blockDamagePass = new RemixBlockDamagePass();

            particleRenderer = new RemixParticleRenderer(this, particleAtlasManager);
            weatherRenderer = new RemixWeatherRenderer();
            
            perfCamera = perfTimer.registerSection("Camera");
            perfLights = perfTimer.registerSection("Lights");
            perfChunkGen = perfTimer.registerSection("Chunk.Gen");
            perfChunkDraw = perfTimer.registerSection("Chunk.Draw");
            perfEntities = perfTimer.registerSection("Entities");
            perfSky = perfTimer.registerSection("Sky");
            perfClouds = perfTimer.registerSection("Clouds");
            perfCloudGen = perfTimer.registerSection("Cloud.Gen");
            cntEntities = perfTimer.registerCounter("Ent.Count");
            cntEntLayers = perfTimer.registerCounter("Ent.Layers");
            cntEntDraws = perfTimer.registerCounter("Ent.Draws");
            cntEntBones = perfTimer.registerCounter("Ent.Bones");
            cntEntMeshCreates = perfTimer.registerCounter("Ent.MeshCreates");
            cntCloudVisible = perfTimer.registerCounter("Cloud.Visible");
            cntCloudInstances = perfTimer.registerCounter("Cloud.Instances");
            cntCloudPaletteCreates = perfTimer.registerCounter("Cloud.PaletteCreates");
            cntCloudDraws = perfTimer.registerCounter("Cloud.Draws");
            cntCloudVertices = perfTimer.registerCounter("Cloud.Vertices");
            cntCloudTriangles = perfTimer.registerCounter("Cloud.Triangles");
            cntEntSkipped = perfTimer.registerCounter("Ent.Skipped");
            // Only the capture half is addressable from Java; the submit half is
            // almost entirely native, so judging them together hides which one moved.
            perfEntCapture = perfTimer.registerSection("Ent.Capture");
            perfEntSubmit = perfTimer.registerSection("Ent.Submit");
            // Selecting which off-screen entities to capture: the world walk and the
            // closest-first heap. The capture and submit work that follows is reported by
            // Ent.Capture and Ent.Submit, so these three do not overlap and can be summed.
            perfEntOffSweep = perfTimer.registerSection("Ent.OffSweep");
            cntEntOffFrustum = perfTimer.registerCounter("Ent.OffFrustum");
            cntEntOffDraws = perfTimer.registerCounter("Ent.OffDraws");
            cntEntOffReused = perfTimer.registerCounter("Ent.OffReused");
            cntEntPoolSize = perfTimer.registerCounter("Ent.PoolSize");
            // Block entities are captured and submitted in place during vanilla's
            // world render, so both halves are timed there and injected here.
            perfBlockEntityCapture = perfTimer.registerSection("BE.Capture");
            perfBlockEntitySubmit = perfTimer.registerSection("BE.Submit");
            perfSubmit = perfTimer.registerSection("Submit");
            cntBlockEntities = perfTimer.registerCounter("BE.Count");
            cntBlockEntityParts = perfTimer.registerCounter("BE.Parts");
            cntBlockEntityMeshCreates = perfTimer.registerCounter("BE.MeshCreates");
            perfAtlas = perfTimer.registerSection("Atlas");
            perfParticles = perfTimer.registerSection("Particles");
            cntParticles = perfTimer.registerCounter("Ptcl.Count");
            cntParticleDraws = perfTimer.registerCounter("Ptcl.MeshBuckets");
            cntParticleDynamicQuads = perfTimer.registerCounter("Ptcl.DynamicQuads");
            cntParticleNewSlots = perfTimer.registerCounter("Ptcl.NewSlots");
            cntParticleRemovedSlots = perfTimer.registerCounter("Ptcl.RemovedSlots");
            cntParticleCapacityGrows = perfTimer.registerCounter("Ptcl.CapacityGrows");
            cntParticleCapacity = perfTimer.registerCounter("Ptcl.Capacity");
            cntParticleMeshUpdates = perfTimer.registerCounter("Ptcl.MeshUpdates");
            
            initAssetStores();
            blockOutlinePass = new RemixBlockOutlinePass(remixApi);
            
            // Conf layers own every dynamic gameplay look, so a runtime or an
            // install that cannot provide them fails initialization instead of
            // rendering a scene nothing drives. The gate runs before the
            // renderer calls itself initialized, so a failing install never
            // logs success.
            if (!remixApi.isConfigLayersSupported()) {
                throw new IllegalStateException("runtime lacks the config-layer API (needs API >= 0.9.0)");
            }
            Path waterConf = gameDir.resolve("rtx-remix").resolve("mods").resolve("minecraft-logic")
                    .resolve("confs").resolve("water.conf");
            if (!Files.exists(waterConf)) {
                throw new IllegalStateException("conf payload missing (restored on the next launch): "
                        + waterConf);
            }
            ConfLayerDriver driver = new ConfLayerDriver();
            if (!driver.acquireAll(remixApi, gameDir)) {
                throw new IllegalStateException("conf failed to acquire (see log): " + waterConf);
            }
            confLayerDriver = driver;
            LOGGER.info("Config option-layers acquired - conf-layer blending active");

            initialized = true;
            RuntimeOptionCheck.run(remixApi, gameDir);
            SceneSpace.followWith(this::moveRuntimeOrigin);
            LOGGER.info("RTX Remix renderer initialized successfully!");

        } catch (RemixException e) {
            LOGGER.error("Failed to initialize RTX Remix: {} (error code: {})",
                e.getMessage(), e.getErrorCode());
            releasePartialInitialization();
            throw e;
        } catch (Exception | LinkageError e) {
            // A LinkageError is another release's bridge, left in place by a failed extraction.
            LOGGER.error("Failed to initialize RTX Remix", e);
            releasePartialInitialization();
            throw new RuntimeException("RTX Remix initialization failed", e);
        }
    }

    /**
     * Tears down whatever initialization managed to build. A failure can land
     * after the runtime has started and the subsystems own native resources,
     * so the session must not carry a half-built renderer. A secondary failure
     * inside the teardown is logged rather than thrown, because the caller is
     * about to rethrow the original cause.
     */
    private void releasePartialInitialization() {
        initialized = false;
        try {
            shutdown();
        } catch (Exception e) {
            LOGGER.error("Error tearing down a failed RTX Remix initialization", e);
        }
    }

    private void initAssetStores() {
        RemixMeshStore.init(remixApi);
        RemixInstanceStore.init(remixApi);
        RemixTextureStore.init(remixApi);
        RemixMaterialStore.init(remixApi);
        RemixLightStore.init(remixApi);
    }

    private void gcAssetStores() {
        if (RemixMeshStore.get() != null)      RemixMeshStore.get().gc();
        if (RemixInstanceStore.get() != null)  RemixInstanceStore.get().gc();
        if (RemixTextureStore.get() != null)   RemixTextureStore.get().gc();
        if (RemixMaterialStore.get() != null)  RemixMaterialStore.get().gc();
        if (RemixLightStore.get() != null)     RemixLightStore.get().gc();
    }

    /**
     * Checks if GL/VK interop extensions are available
     */
    static boolean checkExternalMemorySupport() {
        try {
            GLCapabilities caps = GL.getCapabilities();

            if (!caps.GL_EXT_memory_object) {
                LOGGER.error("GL_EXT_memory_object not supported. Remix present via GL-VK interop will not work.");
                return false;
            }
            if (!caps.GL_EXT_semaphore) {
                LOGGER.error("GL_EXT_semaphore not supported. Remix present via GL-VK interop will not work.");
                return false;
            }
            if (!caps.GL_EXT_memory_object_win32) {
                LOGGER.error("GL_EXT_memory_object_win32 not supported. Remix present via GL-VK interop will not work.");
                return false;
            }
            if (!caps.GL_EXT_semaphore_win32) {
                LOGGER.error("GL_EXT_semaphore_win32 not supported. Remix present via GL-VK interop will not work.");
                return false;
            }
            if (!caps.GL_NV_timeline_semaphore) {
                LOGGER.warn("GL_NV_timeline_semaphore reported as unsupported. Remix present via GL-VK interop might not work.");
                // Driver capability reports under-report GL_NV_timeline_semaphore, so this check only warns; interop initialization is the authoritative test.
            }
            return true;
        } catch (Exception e) {
            LOGGER.warn("Could not check GL capabilities: {}", e.getMessage());
            return false;
        }
    }
    
    /**
     * Gets the Win32 HWND from an SDL window handle, or 0 where SDL has none.
     */
    private long getHwndFromSdl(long sdlHandle) {
        int properties = SDLVideo.SDL_GetWindowProperties(sdlHandle);
        if (properties == 0) {
            return 0;
        }
        return SDLProperties.SDL_GetPointerProperty(
                properties, SDLVideo.SDL_PROP_WINDOW_WIN32_HWND_POINTER, 0L);
    }
    
    /**
     * The single location of the RTX Remix runtime. The extractor installs the
     * packaged runtime here and development launches stage it here, so no other
     * path is searched.
     */
    static Path runtimeDll(Path gameDir) {
        return gameDir.resolve("remix-sdk").resolve("d3d9.dll");
    }
    
    /**
     * Applies pending world/resource invalidation and preloads the large
     * block-entity atlases. Call before vanilla's world render, which is where
     * block entities are captured in place.
     */
    public void beginWorldRenderFrame() {
        if (!initialized) return;

        applyPendingWorldResourceChanges();
        if (RtxRemixMod.isBlockEntitiesEnabled()) {
            preloadEntityAtlasesForCapture();
        }
    }

    private void applyPendingWorldResourceChanges() {
        if (!pendingTextureReload) return;

        boolean recaptureTerrain = pendingTerrainRecaptureAfterTextureReload;
        pendingTextureReload = false;
        LOGGER.info("Reloading textures, materials, and terrain");
        SignTextGeometryCache.clear();
        joinInFlightParticleRenderTask();
        discardPendingParticleFrame();
        AtlasAnimationForwarder.clear();
        // Retained meshes hold material handles. Release them before any of the
        // materials they reference are destroyed or rebuilt: the submitter's own,
        // the block atlas material it borrows from BlockTextureManager, and the
        // particle atlas material it borrows from ParticleAtlasManager.
        if (entitySubmitter != null) entitySubmitter.reloadMaterials();
        if (entityPass != null) entityPass.discardPoseSnapshots();
        if (particleRenderer != null) particleRenderer.cleanup();
        if (particleAtlasManager != null) particleAtlasManager.cleanup();
        entityAtlasPreloadPending = true;
        if (weatherRenderer != null) weatherRenderer.cleanup();
        puddles.destroy();
        if (chunkManager != null) chunkManager.clear();
        if (lodTerrain != null) lodTerrain.reloadTextures();
        if (textureManager != null) textureManager.reload();
        if (skyRenderer != null) skyRenderer.reloadResources();
        if (cloudRenderer != null) {
            try {
                cloudRenderer.cleanup();
            } catch (RuntimeException e) {
                LOGGER.error("Failed to release cloud resources during resource reload", e);
            }
        }
        if (recaptureTerrain) {
            Minecraft client = Minecraft.getInstance();
            if (client != null && client.levelRenderer != null) {
                LongSet built = RtxRemixMod.builtSections(client);
                client.levelExtractor.allChanged();
                RtxRemixMod.recaptureTerrainForRemix(client, built);
            }
            pendingTerrainRecaptureAfterTextureReload = false;
        }
    }

    private void preloadEntityAtlasesForCapture() {
        if (textureManager == null || entitySubmitter == null) return;
        if (!entityAtlasPreloadPending && entitySubmitter.hasLiveLargeBlockEntityAtlasMaterial()) return;

        textureManager.initialize();
        if (!textureManager.isInitialized()) return;

        try (ProfileScope ignored = ProfileScope.begin("EntityAtlas.preload")) {
            entityAtlasPreloadPending = !entitySubmitter.preloadLargeBlockEntityAtlases();
        }
    }

    private final JoinBurstHold joinBurstHold = new JoinBurstHold(JoinBurstHold.ENABLED);

    /**
     * The join hold of the renderer that is drawing the world, or null while Remix is not
     * rendering (no renderer, initialization failed, RTX toggled off), in which case vanilla
     * closes its terrain-download screen as usual.
     */
    public static JoinBurstHold activeJoinBurstHold() {
        RtxRemixMod mod = RtxRemixMod.getInstance();
        RemixRenderer renderer = mod == null ? null : mod.getRenderer();
        if (renderer == null || !renderer.initialized || !RtxRemixMod.isRtxEnabled()) {
            return null;
        }
        return renderer.joinBurstHold;
    }
    private boolean renderThreadNamed;

    /**
     * Advances camera and benchmark frame-start state before Minecraft builds
     * its {@link Camera} for a world render.
     *
     * <p>This is called from the invocation boundary immediately before
     * {@code GameRenderer.render}. The eligibility check mirrors
     * {@code GameRenderer.render}: menu/loading frames that will not call
     * {@code renderWorld} must not advance an interactive camera timeline or a
     * deterministic benchmark frame.</p>
     */
    public void onMinecraftWorldRenderFrameStart(Minecraft client, boolean tick) {
        if (!initialized || remixApi == null || client == null) {
            return;
        }
        if (!shouldAdvanceWorldRenderFrame(tick, client.isGameLoadFinished(), client.level != null)) {
            return;
        }

        cameraController.onFrameStart(client);
        benchmarkController.onFrameStart(perfTimer);
    }

    static boolean shouldAdvanceWorldRenderFrame(boolean tick, boolean finishedLoading, boolean worldLoaded) {
        return tick && finishedLoading && worldLoaded;
    }

    /**
     * Opens a fresh entity capture window for the world render that is starting.
     *
     * <p>{@code LevelRenderEvents.END_MAIN} does not fire during loading screens, so a
     * capture window can be opened and never closed. Resetting at the start of
     * every world render stops a dropped frame bleeding into the next one, and
     * opening the submitter's frame here (rather than in
     * {@link #renderAndSubmitFrame}) is what lets parts captured in place be
     * stamped with the frame that will decide whether to retire them.
     */
    public void beginEntityFrame() {
        if (entityPass == null || entitySubmitter == null) {
            return;
        }
        entityPass.resetFrame();
        if (initialized && RtxRemixMod.isRtxEnabled() && RtxRemixMod.isEntitiesEnabled()) {
            entityPass.beginFrame(entitySubmitter);
        }
    }

    /**
     * Captures one entity at vanilla's own traversal point, in place of the render
     * that would have gone to OpenGL.
     *
     * <p>Called from {@code WorldRendererMixin}'s wrap of the dispatcher submit in
     * {@code LevelRenderer.submitEntities}. Returning true tells the mixin to skip
     * vanilla's submit, which is what reduces each entity to a single model
     * evaluation per frame. Returning false hands the entity back to vanilla, so
     * an uninitialised renderer or a disabled toggle still renders normally.
     */
    public boolean renderEntityInPlace(EntityRenderState state, CameraRenderState camera, float tickDelta) {
        if (!initialized || remixApi == null || entityPass == null || entitySubmitter == null) {
            return false;
        }
        if (!RtxRemixMod.isRtxEnabled() || !RtxRemixMod.isEntitiesEnabled()) {
            return false;
        }
        Minecraft client = Minecraft.getInstance();
        EntityRenderDispatcher dispatcher = client == null ? null : client.getEntityRenderDispatcher();
        if (dispatcher == null) {
            return false;
        }
        if (!(((RenderStateOwner) state).rtxremix$owner() instanceof Entity entity)) {
            return false;
        }
        entityPass.beginFrame(entitySubmitter);
        entityPass.captureAndSubmit(entity, state, camera, dispatcher, tickDelta, entitySubmitter);
        return true;
    }

    /**
     * Captures one block entity at vanilla's own dispatch point, in place of the
     * render that would have gone to OpenGL.
     *
     * <p>Called from {@code WorldRendererMixin}'s wrap of the dispatcher submit in
     * {@code LevelRenderer.submitBlockEntities}. Returning true tells the mixin to
     * skip vanilla's submit; returning false hands the block entity back
     * to vanilla, so an uninitialised renderer or a disabled toggle still renders
     * normally. A block entity dispatched while a capture is already open is left
     * to that capture's owner.
     *
     * <p>The submitter's frame is opened here, idempotently, because retaining a
     * part requires an open frame and block entities are captured even while the
     * entity toggle, whose pass normally opens it, is off.
     */
    public boolean renderBlockEntityInPlace(BlockEntityRenderState state, CameraRenderState camera) {
        if (!initialized || remixApi == null || blockEntityPass == null || entitySubmitter == null) {
            return false;
        }
        if (!RtxRemixMod.isRtxEnabled() || !RtxRemixMod.isBlockEntitiesEnabled()) {
            return false;
        }
        if (EntityRenderContext.get().isActive()) {
            return false;
        }
        if (!(((RenderStateOwner) state).rtxremix$owner() instanceof BlockEntity be)) {
            return false;
        }
        Minecraft client = Minecraft.getInstance();
        BlockEntityRenderDispatcher dispatcher = client == null ? null : client.getBlockEntityRenderDispatcher();
        if (dispatcher == null) {
            return false;
        }
        entitySubmitter.beginFrame();
        blockEntityPass.capture(be, state, camera, dispatcher, entitySubmitter);
        return true;
    }

    /**
     * The entity submitter with its frame open, for a compat pass that captures
     * another mod's moving geometry as entities; null while Remix draws no entities,
     * when the other mod should draw it itself.
     */
    public @Nullable RemixEntitySubmitter openEntityFrame() {
        if (!initialized || remixApi == null || entitySubmitter == null) {
            return null;
        }
        if (!RtxRemixMod.isRtxEnabled() || !RtxRemixMod.isEntitiesEnabled()) {
            return null;
        }
        entitySubmitter.beginFrame();
        return entitySubmitter;
    }

    /**
     * Captures one block's breaking crack at vanilla's own render point, in place of
     * the render that would have gone to OpenGL.
     *
     * <p>Called from {@code WorldRendererMixin}'s wrap of
     * {@code submitBreakingBlockModel}. Returning true tells the mixin to skip
     * vanilla's submit; returning false hands the crack back to vanilla, so an
     * uninitialised renderer or a disabled toggle still renders normally. The crack is
     * terrain decoration, so it follows the world toggle rather than the entity toggle.
     * The submitter's frame is opened here, idempotently, because retaining a part
     * requires an open frame and the entity pass, which normally opens it, runs only
     * while the entity toggle is on.
     */
    public boolean renderBlockDamageInPlace(BlockBreakingRenderState state, List<BlockStateModelPart> parts) {
        if (!initialized || remixApi == null || blockDamagePass == null || entitySubmitter == null) {
            return false;
        }
        if (!RtxRemixMod.isRtxEnabled() || !RtxRemixMod.isWorldEnabled()) {
            return false;
        }
        entitySubmitter.beginFrame();
        blockDamagePass.capture(state.blockPos(), state.blockState(), state.progress(), parts, entitySubmitter);
        return true;
    }

    /**
     * Brings the retained scene to the scene origin if it moved this frame, before anything else
     * is submitted: the camera moves with the origin, so an instance left behind would show
     * thousands of blocks off. The radiance caches are keyed on scene positions, so they start
     * over, as after a jump in the time of day.
     */
    private void followSceneOrigin() {
        if (!RemixInstanceStore.get().syncToOrigin()) return;
        boolean followed = SceneSpace.runtimeFollowed();
        if (lightManager != null && !followed) lightManager.resetRadianceCaches();
        SceneSpace.Origin origin = SceneSpace.current();
        LOGGER.info("Scene origin moved to ({}, {}){}", origin.x(), origin.z(),
                followed ? ", and the runtime's with it" : "");
    }

    /**
     * Moves the runtime's world origin to the scene origin, so the runtime carries its scene and
     * history along; false, and logged, when it refuses.
     */
    private boolean moveRuntimeOrigin(int x, int z) {
        try {
            remixApi.setWorldOrigin(x, 0, z);
            return true;
        } catch (RemixException e) {
            LOGGER.warn("The runtime refused to move its world origin ({}): from now on the radiance "
                    + "caches start over at each move of the scene origin", e.getMessage());
            return false;
        }
    }

    /**
     * Builds and submits this frame's scene.
     *
     * @return whether the scene was submitted. When it was not, the shared image still holds
     *     the composite the last present copied into it, and compositing that again turned it
     *     upside down under the new HUD every frame, so the caller composites nothing.
     */
    public boolean renderAndSubmitFrame() {
        if (!initialized || remixApi == null) {
            return false;
        }

        joinBurstHold.onFrame(System.nanoTime());

        if (!renderThreadNamed) {
            RemixAPI.tracyThreadName("Render");
            renderThreadNamed = true;
        }

        perfTimer.beginFrame();
        followSceneOrigin();

        CompletableFuture<ParticleRenderResult> particleFuture = null;
        boolean entityFrameClosed = false;
        boolean submitted = false;
        try (ProfileScope frameScope = ProfileScope.begin("renderAndSubmitFrame")) {
            Minecraft client = Minecraft.getInstance();
            ClientLevel world = client.level;
            
            if (world == null || client.gameRenderer == null) {
                if (chunkManager != null) chunkManager.hideRetainedInstances();
                if (lodTerrain != null) lodTerrain.update(remixApi, null, null, false, null);
                discardPendingParticleFrame();
                // Closed by the finally, like the RTX-disabled branch below. endFrame is not
                // idempotent: it re-adds elapsed from the same frame start and refolds min,
                // max and the frame count.
                return false;
            }

            // RTX disabled: hand all rendering back to vanilla's GL path. Skip every
            // scene-submission step below (particle task, camera, lights, chunks,
            // entities, block entities, sky, atlas flush, Submit). The present path
            // (GlSurfaceMixin -> presentFrameVk -> blitGlToRemix) still runs
            // unconditionally and composites vanilla's GL frame, exactly like the
            // no-world case above. The finally block closes the frame (gc, endFrame,
            // benchmark). VK<->GL semaphore signaling lives in the present path and is
            // intentionally left untouched so off<->on transitions don't desync.
            if (!RtxRemixMod.isRtxEnabled()) {
                if (chunkManager != null) chunkManager.hideRetainedInstances();
                if (lodTerrain != null) lodTerrain.update(remixApi, null, null, false, null);
                // A payload prepared before the toggle holds world-space vertices from the
                // old camera position; publishing it on re-enable would draw stale geometry.
                discardPendingParticleFrame();
                return false;
            }

            // Submit the prepared frame from the previous render call before dispatching
            // the next prepare task. The render thread never blocks on particles here:
            // the work is already done and waiting. A world swap that keeps the connection
            // alive, such as a portal, replaces client.world without a disconnect or a null
            // frame, so the payload is checked against the world it was prepared for rather
            // than relying on a teardown path to have discarded it.
            if (pendingParticleFrame != null && pendingParticleFrameWorld != world) {
                discardPendingParticleFrame();
            }
            submitPendingParticleFrame();

            Camera camera = client.gameRenderer.mainCamera();
            float tickDelta = client.getDeltaTracker().getGameTimeDeltaPartialTick(true);
            particleFuture = startParticleRenderTask(tickDelta, ProfileScope.currentFrameIndex());
            
            perfTimer.begin(perfCamera);
            try (ProfileScope cameraScope = ProfileScope.begin("Camera")) {
                updateCamera(camera, tickDelta);
            } finally {
                perfTimer.end(perfCamera);
            }
            
            Vec3 cameraPos = camera.position();

            perfTimer.begin(perfLights);
            try (ProfileScope lightsScope = ProfileScope.begin("Lights")) {
                // Entity lights first: updateLights() draws them, so updating
                // after it would submit last frame's positions. Visible as a
                // one-frame lag between a spinning beacon and its beam.
                lightManager.updateEntityLights(world, camera, tickDelta);
                lightManager.updateLights(world);
            } catch (RuntimeException e) {
                lightFailures.noteFailure("updating lights", e);
            } finally {
                perfTimer.end(perfLights);
            }

            if (RtxRemixMod.isWorldEnabled()) {
                try {
                    chunkManager.updateVisibleChunks(world, cameraPos, perfTimer, perfChunkGen, perfChunkDraw);
                } catch (Exception e) {
                    chunkFailures.noteFailure("updating chunks", e);
                }
                try (ProfileScope lodScope = ProfileScope.begin("LOD terrain")) {
                    lodTerrain.update(remixApi, cameraPos, textureManager, true, chunkManager);
                } catch (Exception e) {
                    lodFailures.noteFailure("updating LOD terrain", e);
                }
                if (textureManager != null) {
                    rainSurfaces.update(world, tickDelta, textureManager);
                    puddles.render(remixApi, world, cameraPos, tickDelta, textureManager);
                }
            } else {
                chunkManager.hideRetainedInstances();
                lodTerrain.update(remixApi, cameraPos, textureManager, false, chunkManager);
            }

            entitySubmitter.beginFrame();
            try {
                if (RtxRemixMod.isEntitiesEnabled()) {
                    perfTimer.begin(perfEntities);
                    try (ProfileScope entitiesScope = ProfileScope.begin("Entities")) {
                        RemixEntityPass.FrameStats stats =
                                entityPass.finishFrame(
                                        world,
                                        cameraPos,
                                        tickDelta,
                                        lightManager.getFirstPersonShadowModelOffset(),
                                        entitySubmitter);
                        entitiesScope.entityCount(stats.entityCount())
                                .layerCount(stats.layerCount())
                                .boneCount(stats.boneCount())
                                .drawCalls(stats.drawCount())
                                .meshCreates(stats.meshCreates());
                        perfTimer.count(cntEntities, stats.entityCount());
                        perfTimer.count(cntEntLayers, stats.layerCount());
                        perfTimer.count(cntEntBones, stats.boneCount());
                        perfTimer.count(cntEntDraws, stats.drawCount());
                        perfTimer.count(cntEntMeshCreates, stats.meshCreates());
                        perfTimer.count(cntEntSkipped, stats.capSkipped());
                        perfTimer.injectNanos(perfEntCapture, stats.captureMicros() * 1000L);
                        perfTimer.injectNanos(perfEntSubmit, stats.submitMicros() * 1000L);
                        perfTimer.count(cntEntOffFrustum, stats.offFrustumCount());
                        perfTimer.injectNanos(perfEntOffSweep, stats.offSweepMicros() * 1000L);
                        perfTimer.count(cntEntOffDraws, stats.offFrustumDraws());
                        perfTimer.count(cntEntOffReused, stats.offFrustumReused());
                        perfTimer.count(cntEntPoolSize, stats.poolSize());
                    } catch (Exception e) {
                        entityFailures.noteFailure("rendering entities", e);
                    } finally {
                        perfTimer.end(perfEntities);
                    }
                }

                // The first-person pass is captured from GameRenderer.renderHand just
                // before this scene is submitted. It intentionally uses the same
                // entity mesh/material path, but with a camera-to-world root transform.
                if (firstPersonPass != null && firstPersonPass.hasPendingCapture()) {
                    try (ProfileScope firstPersonScope = ProfileScope.begin("FirstPersonModel")) {
                        firstPersonPass.submitPending(entitySubmitter);
                    }
                }
            } finally {
                closeEntityFrame();
                entityFrameClosed = true;
            }
            blockDamagePass.finishFrame();

            // Submit the targeted-block outline through Remix so it is
            // depth-tested against the traced scene.
            if (blockOutlinePass != null) {
                try (ProfileScope blockOutlineScope = ProfileScope.begin("BlockOutline")) {
                    blockOutlinePass.submit();
                } catch (Exception e) {
                    outlineFailures.noteFailure("rendering the targeted-block outline", e);
                }
            }

            // Render sky (dome, sun, moon)
            if (RtxRemixMod.isSkyEnabled()) {
                perfTimer.begin(perfSky);
                try (ProfileScope skyScope = ProfileScope.begin("Sky")) {
                    skyRenderer.render(world, cameraPos, tickDelta);
                } catch (Exception e) {
                    skyFailures.noteFailure("rendering the sky", e);
                } finally {
                    perfTimer.end(perfSky);
                }
            }

            if (RtxRemixMod.isWorldActive()) {
                perfTimer.begin(perfClouds);
                try (ProfileScope cloudScope = ProfileScope.begin("Clouds")) {
                    cloudRenderer.render(world, cameraPos, tickDelta);
                    perfTimer.injectNanos(perfCloudGen, cloudRenderer.getLastGenerationNanos());
                    perfTimer.count(cntCloudVisible, cloudRenderer.getLastCloudCount());
                    perfTimer.count(cntCloudInstances, cloudRenderer.getLastInstanceCount());
                    perfTimer.count(
                            cntCloudPaletteCreates,
                            cloudRenderer.getLastPaletteCreateCount());
                    perfTimer.count(cntCloudDraws, cloudRenderer.getLastDrawCount());
                    perfTimer.count(cntCloudVertices, cloudRenderer.getLastVertexCount());
                    perfTimer.count(cntCloudTriangles, cloudRenderer.getLastTriangleCount());
                    cloudScope
                            .drawCalls(cloudRenderer.getLastDrawCount())
                            .vertexCount(cloudRenderer.getLastVertexCount());
                } catch (Exception e) {
                    cloudFailures.noteFailure("rendering clouds", e);
                } finally {
                    perfTimer.end(perfClouds);
                }
            } else {
                try {
                    cloudRenderer.disable();
                } catch (RuntimeException e) {
                    LOGGER.error("Failed to disable cloud rendering", e);
                }
            }

            // Forward atlas animation patches to Remix before presenting
            if (textureManager != null) {
                perfTimer.begin(perfAtlas);
                try (ProfileScope atlasScope = ProfileScope.begin("Atlas")) {
                    RemixTexture albedoTex = textureManager.getBlockAtlasTexture();
                    RemixTexture emissiveTex = textureManager.getEmissiveAtlasTexture();
                    RemixTexture roughnessTex = textureManager.getRoughnessAtlasTexture();
                    RemixTexture metallicTex = textureManager.getMetallicAtlasTexture();
                    RemixTexture sssTex = textureManager.getSssAtlasTexture();
                    long albedoHandle = albedoTex != null ? albedoTex.getHandle() : 0;
                    long emissiveHandle = emissiveTex != null ? emissiveTex.getHandle() : 0;
                    long roughnessHandle = roughnessTex != null ? roughnessTex.getHandle() : 0;
                    long metallicHandle = metallicTex != null ? metallicTex.getHandle() : 0;
                    long sssHandle = sssTex != null ? sssTex.getHandle() : 0;
                    if (albedoHandle != 0) {
                        AtlasAnimationForwarder.flush(remixApi, albedoHandle, emissiveHandle,
                                roughnessHandle, metallicHandle, sssHandle);
                    }
                } finally {
                    perfTimer.end(perfAtlas);
                }
            }

            perfTimer.begin(perfSubmit);
            try (ProfileScope submitScope = ProfileScope.begin("Submit")) {
                submitFrame();
                submitFrameCalled = true;
                submitted = true;
            } finally {
                perfTimer.end(perfSubmit);
            }

            // Join after present: if the particle worker is slow, the delay lands in
            // the inter-frame gap rather than pushing out this frame's submit.
            joinAndStoreParticleFrame(particleFuture, world);
            particleFuture = null;

        } catch (RemixException e) {
            frameFailures.noteFailure("in Remix during frame render (code " + e.getErrorCode() + ")", e);
        } catch (Exception e) {
            frameFailures.noteFailure("during frame render; the frame is not submitted", e);
        } finally {
            // In-place capture during vanilla's world render opens the entity frame before
            // this method runs, so a frame that aborts above the bracket would otherwise
            // leave it open.
            if (!entityFrameClosed) {
                try {
                    closeEntityFrame();
                } catch (RuntimeException e) {
                    LOGGER.error("Error closing the entity frame", e);
                }
            }
            // Error path: future wasn't joined in the try block, so discard without submitting.
            if (particleFuture != null) {
                discardParticleRenderTask(particleFuture);
            }
            flushParticleFrameTiming();
            try (ProfileScope gcScope = ProfileScope.begin("gcAssetStores")) {
                gcAssetStores();
            }
            perfTimer.endFrame();
            benchmarkController.onFrameEnd(perfTimer);
            for (FailureLogThrottle log : failureLogs) log.endFrame();
        }
        return submitted;
    }

    /**
     * Retires entity parts and closes the block-entity frame, publishing its counters
     * while the block-entity toggle is on so a disabled frame contributes no zero sample.
     * Block entities are captured and submitted in place during vanilla's world render,
     * inside the entity frame this closes. Retirement runs before Submit: an instance
     * destroyed after the submit is still in that frame's scene.
     */
    private void closeEntityFrame() {
        entitySubmitter.endFrame();
        RemixBlockEntityPass.FrameStats stats = blockEntityPass.finishFrame();
        if (!RtxRemixMod.isBlockEntitiesEnabled()) {
            return;
        }
        perfTimer.count(cntBlockEntities, stats.count());
        perfTimer.count(cntBlockEntityParts, stats.parts());
        perfTimer.count(cntBlockEntityMeshCreates, stats.meshCreates());
        perfTimer.injectNanos(perfBlockEntityCapture, stats.captureMicros() * 1000L);
        perfTimer.injectNanos(perfBlockEntitySubmit, stats.submitMicros() * 1000L);
    }

    private CompletableFuture<ParticleRenderResult> startParticleRenderTask(float tickDelta, long frameIndex) {
        if (!RtxRemixMod.isParticlesEnabled() || particleRenderer == null || particleAtlasManager == null) {
            return null;
        }

        if (!particleAtlasManager.isInitialized()) {
            particleAtlasManager.initialize();
        }
        if (!particleAtlasManager.isInitialized()) {
            return null;
        }

        SceneSpace.Origin origin = SceneSpace.current();
        CompletableFuture<ParticleRenderResult> future = CompletableFuture.supplyAsync(
                () -> renderParticlesOnWorker(tickDelta, frameIndex, origin),
                particleExecutor);
        particleRenderFuture = future;
        return future;
    }

    private ParticleRenderResult renderParticlesOnWorker(float tickDelta, long frameIndex,
                                                         SceneSpace.Origin origin) {
        RemixAPI.tracyThreadName("Particles");
        long previousFrameIndex = ProfileScope.setFrameIndexForCurrentThread(frameIndex);
        PreparedFrame preparedFrame = null;
        // The scope records the worker's own duration on the worker thread, which is where it
        // belongs. It is deliberately not returned to the render thread: it is off the critical
        // path, so charging it to a render-thread section overstates that section.
        try (ProfileScope particleScope = ProfileScope.begin("Particles")) {
            preparedFrame = particleRenderer.prepare(tickDelta, origin);
            particleScope
                    .captureCount(preparedFrame.particleCount())
                    .drawCalls(preparedFrame.plannedDrawCount())
                    .vertexCount(preparedFrame.plannedActiveQuadCount() * 4);
            return new ParticleRenderResult(preparedFrame, null);
        } catch (Exception e) {
            if (preparedFrame != null) preparedFrame.close();
            return new ParticleRenderResult(null, e);
        } catch (Error e) {
            if (preparedFrame != null) preparedFrame.close();
            throw e;
        } finally {
            ProfileScope.restoreFrameIndexForCurrentThread(previousFrameIndex);
        }
    }

    /**
     * Joins the particle worker and releases its payload without publishing it. Used on the
     * frame error path and by every teardown path, where publishing transient native assets
     * moments before {@code particleRenderer.cleanup()} would leak them.
     */
    private void discardParticleRenderTask(CompletableFuture<ParticleRenderResult> future) {
        if (future == null) {
            return;
        }

        try {
            ParticleRenderResult result = future.join();
            PreparedFrame preparedFrame = result.preparedFrame();
            if (preparedFrame != null) {
                preparedFrame.close();
            }
            if (result.error() != null) {
                LOGGER.error("Error rendering particles", result.error());
            }
        } catch (CompletionException e) {
            Throwable cause = e.getCause() != null ? e.getCause() : e;
            LOGGER.error("Error rendering particles", cause);
        } finally {
            if (particleRenderFuture == future) {
                particleRenderFuture = null;
            }
        }
    }

    /** Submits the frame prepared by the previous render call. No blocking: the work is already done. */
    private void submitPendingParticleFrame() {
        PreparedFrame frame = pendingParticleFrame;
        pendingParticleFrame = null;
        if (frame == null) return;

        long submitStart = System.nanoTime();
        try (ProfileScope scope = ProfileScope.begin("Particles.Submit")) {
            particleRenderer.submit(frame);
            scope.captureCount(particleRenderer.getLastParticleCount())
                 .drawCalls(particleRenderer.getLastDrawCount())
                 .vertexCount(particleRenderer.getLastActiveQuadCount() * 4);
            recordParticleCounters();
        } catch (Exception e) {
            LOGGER.error("Error submitting particles", e);
        } finally {
            frame.close();
            particleNanosThisFrame += System.nanoTime() - submitStart;
        }
    }

    /**
     * Joins the particle worker after {@code submitFrame()} and stores the result for the
     * next frame's submit. Never submits native Remix calls, which happen in
     * {@link #submitPendingParticleFrame()}.
     *
     * <p>Only the wait itself is charged to the frame, not the worker's own run time. Since the
     * prepare task is dispatched at the top of the frame and joined after Submit, it has
     * normally finished long before this runs, so its duration is not on the critical path.
     * Charging it made the section report several times what the render thread actually paid,
     * and made it appear to grow on slow frames it had not contributed to. Timing the wait
     * keeps a worker that genuinely does stall the frame visible.
     *
     * @param preparedFor the world the prepare task was dispatched against, recorded with the
     *                    payload so the next frame can refuse it after a world swap
     */
    private void joinAndStoreParticleFrame(CompletableFuture<ParticleRenderResult> future,
                                           ClientLevel preparedFor) {
        if (future == null) return;
        try {
            long waitStart = System.nanoTime();
            ParticleRenderResult result = future.join();
            particleNanosThisFrame += System.nanoTime() - waitStart;

            if (result.error() != null) {
                LOGGER.error("Error rendering particles", result.error());
            } else {
                pendingParticleFrame = result.preparedFrame();
                pendingParticleFrameWorld = preparedFor;
            }
        } catch (CompletionException e) {
            Throwable cause = e.getCause() != null ? e.getCause() : e;
            LOGGER.error("Error rendering particles", cause);
        } finally {
            if (particleRenderFuture == future) particleRenderFuture = null;
        }
    }

    /**
     * Publishes the frame's total particle cost as one sample. {@code injectNanos} overwrites
     * rather than accumulates, so the double-buffer's two contributions (the previous frame's
     * submit and this frame's prepare) must be summed before a single injection.
     */
    private void flushParticleFrameTiming() {
        perfTimer.injectNanos(perfParticles, particleNanosThisFrame);
        particleNanosThisFrame = 0L;
    }

    /** Closes the pending particle frame without submitting it. Used during cleanup and world changes. */
    private void discardPendingParticleFrame() {
        PreparedFrame frame = pendingParticleFrame;
        pendingParticleFrame = null;
        pendingParticleFrameWorld = null;
        if (frame != null) frame.close();
    }

    private void joinInFlightParticleRenderTask() {
        CompletableFuture<ParticleRenderResult> future = particleRenderFuture;
        if (future != null) {
            discardParticleRenderTask(future);
        }
    }

    private void recordParticleCounters() {
        perfTimer.count(cntParticles, particleRenderer.getLastParticleCount());
        perfTimer.count(cntParticleDraws, particleRenderer.getLastDrawCount());
        perfTimer.count(cntParticleDynamicQuads, particleRenderer.getLastActiveQuadCount());
        perfTimer.count(cntParticleNewSlots, particleRenderer.getLastNewSlotCount());
        perfTimer.count(cntParticleRemovedSlots, particleRenderer.getLastRemovedSlotCount());
        perfTimer.count(cntParticleCapacityGrows, particleRenderer.getLastCapacityGrowCount());
        perfTimer.count(cntParticleCapacity, particleRenderer.getLastCapacityCount());
        perfTimer.count(cntParticleMeshUpdates, particleRenderer.getLastMeshUpdateCount());
    }

    /** Exactly one component is set; a prepare that failed has already closed its frame. */
    private record ParticleRenderResult(
            PreparedFrame preparedFrame,
            Exception error) {}

    public void onMinecraftRenderFrameEnd(long fullFrameNanos) {
        if (!initialized || benchmarkController == null) {
            return;
        }
        benchmarkController.onMinecraftRenderFrameEnd(fullFrameNanos, perfTimer);
    }

    /**
     * Portal and nausea strength already lerped into this frame's render state.
     * The distortion slider is squared, matching {@code GameRenderer.renderLevel}.
     */
    private static float portalWarpIntensity(Minecraft client) {
        PlayerRenderState player = client.gameRenderer.gameRenderState().levelRenderState.playerRenderState;
        if (!player.hasPlayer) {
            return 0.0f;
        }
        return PortalWarp.intensity(
                player.portalEffectIntensity,
                player.nauseaEffectIntensity,
                client.gameRenderer.gameRenderState().optionsRenderState.screenEffectScale);
    }

    /** The warped camera's matrices, rebuilt in place each frame the warp is on. */
    private final Matrix4f cameraView = new Matrix4f();
    private final Matrix4f cameraProjection = new Matrix4f();
    private final float[] viewFloats = new float[16];
    private final float[] projectionFloats = new float[16];

    /**
     * One view and one projection for the world and the hand. Differing projections
     * would make Remix rebuild its view-model correction, which stays identity when
     * both cameras match.
     */
    private void submitCameraPair(Matrix4f view, Matrix4f projection) {
        view.get(viewFloats);
        projection.get(projectionFloats);
        remixApi.setupCamera(CameraInfo.builder()
                .type(CameraType.WORLD)
                .view(viewFloats)
                .projection(projectionFloats)
                .build());
        remixApi.setupCamera(CameraInfo.builder()
                .type(CameraType.VIEW_MODEL)
                .view(viewFloats)
                .projection(projectionFloats)
                .build());
    }

    /**
     * Updates the Remix camera from Minecraft's camera. The quaternion carries roll, which
     * Do a Barrel Roll writes into {@code setRotation}; yaw and pitch alone stay level.
     * {@code renderLevel}'s pose, captured after {@code bobHurt} and {@code bobView},
     * adds damage tilt, view bobbing, and any camera mod injected there.
     * The portal and nausea warp is the view-space scale {@code renderLevel} applies
     * outside that pose. It is sent as raw matrices only while the effect is on. The
     * projection stays a plain frustum so Remix can still read near, far and fov.
     */
    private void updateCamera(Camera camera, float tickDelta) {
        try {
            Vec3 pos = camera.position();
            // The camera's own axes, not ones rebuilt from its yaw and pitch: a mod that rolls the
            // camera turns its rotation, which yaw and pitch do not show (#28).
            WorldCameraAxes.Axes axes = WorldCameraAxes.fromCamera(
                    camera.forwardVector(), camera.leftVector(), camera.upVector());
            Matrix4f levelPose = LevelViewPose.consume();

            Minecraft client = Minecraft.getInstance();
            float worldFov = camera.getFov();
            int width = client.getWindow().getWidth();
            int height = client.getWindow().getHeight();
            float aspect = (float) width / (float) height;
            float lodRadius = lodTerrain != null ? lodTerrain.radiusBlocks() : 0f;
            float farPlane = Math.max(1000.0f, lodRadius * 1.25f);

            // An orthographic view is drawn from far behind the game's camera (OrthographicView),
            // without the level's pose or the portal warp. The lens and the weather keep the
            // game's camera there: neither draws in that view.
            orthographicView.update(camera);
            boolean orthographic = orthographicView.active();
            float sceneX = SceneSpace.x(pos.x);
            float sceneY = SceneSpace.y(pos.y);
            float sceneZ = SceneSpace.z(pos.z);
            LevelViewPose.PlacedCamera placed = LevelViewPose.place(
                    axes, sceneX, sceneY, sceneZ, orthographic ? null : levelPose);
            float portalIntensity = orthographic ? 0.0f : portalWarpIntensity(client);
            float spinningAngle = client.gameRenderer.gameRenderState().levelRenderState.playerRenderState.spinningEffectAngle;

            // The lens and the weather take the camera Remix is handed, so what they place by it
            // stays on the image through view bobbing, the hurt tilt and other mods' rolls. The
            // weather draws through one matrix and takes the portal warp as vanilla does; the
            // lens builds its rays from a frustum and cannot, so it leaves its flares out under it.
            if (weatherRenderer != null) {
                weatherRenderer.updateCamera(
                        camera,
                        orthographic ? null : levelPose,
                        spinningAngle,
                        portalIntensity,
                        worldFov,
                        aspect);
            }
            LightManager.SkyLightState sky = lightManager != null
                    ? lightManager.getSkyLightState() : LightManager.SkyLightState.empty();
            // Only a sky with a lit sun draws its starburst; the empty state's sun points up.
            float[] sunDirection = sky.sunDirectRadiance()[1] > 0.0f ? sky.sunPosition() : NO_SUN;
            if (textureManager != null) {
                lensEffects.setWaterIor(textureManager.getWaterIor());
            }
            lensEffects.updateCamera(camera, client.level, placed.axes(),
                    pos.x + (placed.sceneX() - sceneX),
                    pos.y + (placed.sceneY() - sceneY),
                    pos.z + (placed.sceneZ() - sceneZ),
                    portalIntensity > 0.0f, worldFov, aspect, farPlane, sunDirection);

            float nearPlane = 0.05f;
            double x = pos.x;
            double y = pos.y;
            double z = pos.z;
            if (orthographic) {
                float back = orthographicView.distance();
                float right = orthographicView.centerX();
                float above = orthographicView.centerY();
                x += -axes.forwardX() * back + axes.rightX() * right + axes.upX() * above;
                y += -axes.forwardY() * back + axes.rightY() * right + axes.upY() * above;
                z += -axes.forwardZ() * back + axes.rightZ() * right + axes.upZ() * above;
                worldFov = orthographicView.fovYDegrees();
                aspect = orthographicView.aspect();
                nearPlane = orthographicView.nearPlane();
                farPlane += back;
            }
            this.farPlane = farPlane;
            this.nearPlane = nearPlane;

            if (portalIntensity > 0.0f) {
                PortalWarp.worldToView(cameraView, axes, sceneX, sceneY, sceneZ);
                PortalWarp.projection(cameraProjection, worldFov, aspect, nearPlane, farPlane);
                PortalWarp.apply(cameraView, spinningAngle, portalIntensity);
                LevelViewPose.premultiply(cameraView, levelPose);
                submitCameraPair(cameraView, cameraProjection);
            } else {
                WorldCameraAxes.Axes view = placed.axes();
                CameraInfoParameterizedEXT worldCameraParams = CameraInfoParameterizedEXT.builder()
                    .position(orthographic ? SceneSpace.x(x) : placed.sceneX(),
                            orthographic ? SceneSpace.y(y) : placed.sceneY(),
                            orthographic ? SceneSpace.z(z) : placed.sceneZ())
                    .forward(view.forwardX(), view.forwardY(), view.forwardZ())
                    .up(view.upX(), view.upY(), view.upZ())
                    .right(view.rightX(), view.rightY(), view.rightZ())
                    .fovYInDegrees(worldFov)
                    .aspect(aspect)
                    .nearPlane(nearPlane)
                    .farPlane(farPlane)
                    .build();

                CameraInfo worldCameraInfo = CameraInfo.builder()
                    .type(CameraType.WORLD)
                    .parameterizedExt(worldCameraParams)
                    .build();

                CameraInfo viewModelCameraInfo = CameraInfo.builder()
                    .type(CameraType.VIEW_MODEL)
                    // The hand-FOV adjustment is already applied to first-person
                    // bones. Supplying the exact world camera keeps Remix's
                    // perspective-correction matrix at identity while retaining
                    // its per-frame view-model transform/history update.
                    .parameterizedExt(worldCameraParams)
                    .build();

                remixApi.setupCamera(worldCameraInfo);
                remixApi.setupCamera(viewModelCameraInfo);
            }
            int renderDistance = ClientViewDistance.chunks();
            float viewDistanceStrength = viewDistanceFade.layerStrength(renderDistance);
            float lodFadeStrength = viewDistanceFade.lodLayerStrength(renderDistance, lodRadius);
            updateCameraMedium(camera, pos, viewDistanceStrength, lodFadeStrength, tickDelta);
        } catch (RemixException e) {
            LOGGER.error("Error updating camera: {} (code: {})", e.getMessage(), e.getErrorCode());
        } catch (Exception e) {
            LOGGER.error("Error updating camera", e);
        }
    }

    ViewDistanceFade getViewDistanceFade() {
        return viewDistanceFade;
    }

    public boolean isViewDistanceFadeAuto() {
        return viewDistanceFade.isAuto();
    }

    public void setViewDistanceFadeAuto(boolean auto) {
        viewDistanceFade.setAuto(auto);
        syncViewDistanceFade();
    }

    /**
     * Recomputes the band that {@code /rtx viewdistance} and the settings
     * screen report, so a mode change is visible before the next rendered
     * frame recomputes it anyway. The driver takes its strength from
     * {@code updateCamera}.
     */
    private void syncViewDistanceFade() {
        if (!initialized) {
            return;
        }
        int renderDistance = ClientViewDistance.chunks();
        viewDistanceFade.layerStrength(renderDistance);
        viewDistanceFade.lodLayerStrength(renderDistance, lodTerrain != null ? lodTerrain.radiusBlocks() : 0f);
    }

    private void updateCameraMedium(Camera camera, Vec3 cameraPos, float viewDistanceStrength,
                                    float lodFadeStrength, float tickDelta) {
        try {
            Minecraft client = Minecraft.getInstance();
            ClientLevel world = client != null ? client.level : null;
    
            // Submersion is read before material readiness so the driver sees
            // it on early frames.
            // The Remix camera of an orthographic view stands far behind the game's, out of its fluid.
            boolean orthographic = orthographicView.active();
            boolean underwater = !orthographic && camera.getFluidInCamera() == FogType.WATER;
            long materialHandle = 0;
            if (underwater && textureManager != null) {
                RemixMaterial cameraMediumMaterial = textureManager.getWaterCameraMediumMaterial();
                if (cameraMediumMaterial != null && !cameraMediumMaterial.isDeleted()) {
                    materialHandle = cameraMediumMaterial.getHandle();
                }
            }
    
            remixApi.setCameraMediumMaterial(materialHandle);
            // Conf layers own the volumetric profile and the view-distance
            // fade. A driver left inactive by a failed reload drives nothing
            // until the next successful /rtx conf reload.
            if (confLayerDriver != null && confLayerDriver.isActive() && world != null) {
                confLayerDriver.update(world, cameraPos, underwater, orthographic,
                        viewDistanceStrength, lodFadeStrength, tickDelta, zoneRegistry);
            }
            if (materialHandle != lastCameraMediumHandle) {
                LOGGER.info("Camera medium updated: {}", materialHandle != 0 ? "water" : "clear");
                lastCameraMediumHandle = materialHandle;
            }
        } catch (RemixException e) {
            LOGGER.error("Error updating camera medium: {} (code: {})", e.getMessage(), e.getErrorCode());
        } catch (Exception e) {
            LOGGER.error("Error updating camera medium", e);
        }
    }
    
    private void submitFrame() {
        remixApi.submit(null);
    }
    
    /**
     * Presents the frame through Remix, which owns the swapchain for as long as the
     * renderer is initialized: this method replaces the SDL buffer swap, so returning
     * without calling present leaves the window frozen on the last presented image.
     * A failed GL-to-Remix copy therefore still presents, and a failure is logged once
     * per run rather than once per frame.
     */
    public void presentFrameVk() {
        if (!FAULT_IN_REMIX_CALL.isEmpty() && presentedFrames == FAULT_IN_REMIX_CALL_FRAME) {
            faultInRemixCall();
        }
        boolean failed = false;
        try {
            GlInterop interop = requireInterop();
            try (ProfileScope ignored = ProfileScope.begin("Interop.GLToVK")) {
                blitGlToRemix(interop);
            } catch (RuntimeException e) {
                failed = true;
                logPresentFailureOnce("Error copying GL frame to Remix", e);
            }
            PresentInfo presentInfo = new PresentInfo();
            presentInfo.hwndOverride = windowHandle;
            presentInfo.skipVulkanSwapchain = 0;
            presentInfo.interopFlipY = 1;
            presentInfo.clientDoneSemaphore_ValueToWait =
                    interop.getClientDoneSemaphoreValue();
            presentInfo.disableCpuWaitForExternalSemaphores = 0;
            try (ProfileScope ignored = ProfileScope.begin("Remix.Present")) {
                remixApi.present(presentInfo);
            }
            if (presentationWindow != null) presentationWindow.show();
            presentedFrames++;
            submitFrameCalled = false;
        } catch (Exception e) {
            failed = true;
            logPresentFailureOnce("Error presenting frame", e);
        }
        presentationSourceFbo = -1;
        if (!failed) {
            presentFailureLogged = false;
        }
    }

    private void faultInRemixCall() {
        boolean insideJvm = FAULT_IN_REMIX_CALL.equals("jvm");
        if (!insideJvm && !FAULT_IN_REMIX_CALL.equals("runtime")) {
            LOGGER.warn("Ignoring rtxremix.debug.faultInRemixCall={}: expected runtime or jvm",
                    FAULT_IN_REMIX_CALL);
            return;
        }
        LOGGER.warn("Crashing inside a Remix call ({}), as rtxremix.debug.faultInRemixCall asks",
                FAULT_IN_REMIX_CALL);
        try {
            remixApi.faultInRemixCall(insideJvm);
        } catch (RemixException e) {
            LOGGER.error("Could not crash inside a Remix call: {} (code: {})", e.getMessage(), e.getErrorCode());
        }
    }

    private void logPresentFailureOnce(String message, Exception e) {
        if (presentFailureLogged) {
            return;
        }
        presentFailureLogged = true;
        LOGGER.error("{}; further present failures stay unlogged until one frame presents",
                message, e);
    }
    
    /**
     * Returns the GL texture ID containing the Remix output for this frame, or 0 when
     * no interop texture exists this frame; the caller then skips compositing.
     * {@code screenOpen} keeps the composite check armed while a screen is up.
     */
    public int blitVkImageToGL(boolean screenOpen) {
        try (ProfileScope ignored = ProfileScope.begin("Interop.VKToGL")) {
            // must be called after Submit(), which allocates the image
            InteropInfo interopInfo = remixApi.dxvkGetInteropInfo();
            interopGlVk.recreateImagesIf(interopInfo);

            // The present path waits on this same timeline value later and must
            // not decide the flip again. A moved value can still be the composite.
            boolean semaphoreAdvanced = interopGlVk.waitForVk(interopInfo);
            overlayDecision = interopGlVk.decideOverlay(screenOpen, semaphoreAdvanced);

            // return VK-GL shared image, so GL can copy/draw on top
            return interopGlVk.getTexture();
        }
    }

    /** Overlay source chosen by the latest {@link #blitVkImageToGL(boolean)}. */
    public CompositeHold.Decision overlayDecision() {
        return overlayDecision;
    }

    /** Called after the GL backend attaches the completed frame's texture. Render thread only. */
    public void setPresentationSource(int framebuffer, int width, int height) {
        presentationSourceFbo = framebuffer;
        presentationSourceWidth = width;
        presentationSourceHeight = height;
    }

    private GlInterop requireInterop() {
        if (interopGlVk == null) {
            throw new IllegalStateException("Initialized renderer has no GL/Vulkan interop");
        }
        return interopGlVk;
    }

    private void blitGlToRemix(GlInterop interop) {
        if (!submitFrameCalled) {
            // if there was no submitFrame, then interop image might not be allocated yet
            // we must have a image to blit into (e.g. UI if there's no world)
            submitFrame();
        }

        // must be called after Submit(), which allocates the image
        InteropInfo interopInfo = remixApi.dxvkGetInteropInfo();
        interop.recreateImagesIf(interopInfo);

        // Every Submit hands the shared image from Vulkan to GL. The world
        // overlay path may already have acquired this same timeline value.
        interop.waitForVk(interopInfo);

        if (presentationSourceFbo >= 0) {
            interop.copyFromFramebuffer(presentationSourceFbo,
                    presentationSourceWidth, presentationSourceHeight);
        }

        // signal that GL is done copying, so VK can read the image and present
        interop.signalDone();
    }

    public int getInteropDepthTexture() {
        return interopGlVk.getDepthTexture();
    }

    /** The far plane of the last world camera given to Remix, which its depth is written against. */
    public float getFarPlane() {
        return farPlane;
    }

    /** The near plane of the last world camera given to Remix. */
    public float getNearPlane() {
        return nearPlane;
    }

    /** The view of the last world camera while the game's projection is orthographic. */
    public OrthographicView getOrthographicView() {
        return orthographicView;
    }

    /** Runs on the client executor so the clear lands during teardown, before the next world initializes. */
    public void clearWorld() {
        LOGGER.info("World clear requested (will execute on render thread)");
        Minecraft.getInstance().execute(() -> {
            if (initialized) {
                doClearWorld();
            }
        });
    }

    /**
     * Requests a full texture/material rebuild at the next world-render start.
     * Call when the sprite atlas changes (resource pack add/remove/reorder).
     */
    public void requestTextureReload() {
        if (initialized) pendingTextureReload = true;
    }

    /** Requests a material reload followed by one complete loaded-terrain recapture. */
    public void requestMaterialSettingsReload() {
        if (!initialized) return;
        pendingTerrainRecaptureAfterTextureReload = true;
        pendingTextureReload = true;
    }

    /** Clears stale outline capture at the start of vanilla world rendering. */
    public void beginBlockOutlineFrame() {
        if (blockOutlinePass != null) {
            blockOutlinePass.beginFrame();
        }
    }

    /**
     * Captures vanilla's targeted-block outline for Remix submission later in
     * the same frame.
     */
    public void captureBlockOutline(LevelRenderState levelState, BlockOutlineRenderState outline) {
        if (blockOutlinePass != null) {
            Minecraft client = Minecraft.getInstance();
            blockOutlinePass.captureBlockOutline(client.level, outline, levelState.cameraRenderState,
                    client.gameRenderer.mainCamera().getFov());
        }
    }
    
    /**
     * Actually clears all world-specific Remix resources (meshes, materials, lights)
     * without tearing down the API or GL state. Must be called on the render thread.
     */
    private void doClearWorld() {
        LOGGER.info("Clearing world resources...");
        SignTextGeometryCache.clear();
        joinInFlightParticleRenderTask();
        discardPendingParticleFrame();
        
        if (chunkManager != null) {
            chunkManager.clear();
        }
        if (lodTerrain != null) {
            lodTerrain.reset();
        }
        if (lightManager != null) {
            lightManager.clear();
        }
        if (entitySubmitter != null) {
            entitySubmitter.clear();
        }
        entityAtlasPreloadPending = true;
        if (firstPersonPass != null) {
            firstPersonPass.clearPending();
        }
        if (blockOutlinePass != null) {
            blockOutlinePass.clear();
        }
        if (particleRenderer != null) {
            particleRenderer.cleanup();
        }
        if (weatherRenderer != null) {
            weatherRenderer.cleanup();
        }
        lensEffects.cleanup();
        puddles.destroy();
        if (skyRenderer != null) {
            skyRenderer.cleanup();
        }
        if (cloudRenderer != null) {
            try {
                cloudRenderer.cleanup();
            } catch (RuntimeException e) {
                LOGGER.error("Failed to release cloud resources during world cleanup", e);
            }
        }
        LOGGER.info("World resources cleared");
    }
    
    /**
     * Shuts down the renderer
     */
    public void shutdown() {
        LOGGER.info("Shutting down RTX Remix renderer...");

        initialized = false;
        presentationSourceFbo = -1;
        CleanupSteps cleanup = new CleanupSteps();
        if (presentationWindow != null) {
            cleanup.run(presentationWindow::stop);
        }
        pendingTextureReload = false;
        pendingTerrainRecaptureAfterTextureReload = false;

        // Deactivate patch forwarding so the sprite-upload mixin stops queuing
        // records into a list that will never be drained.
        AtlasAnimationForwarder.clear();

        cleanup.run(this::joinInFlightParticleRenderTask);
        cleanup.run(this::discardPendingParticleFrame);
        cleanup.run(this::shutdownParticleExecutor);
        cleanup.run(this::doClearWorld);
        if (skyRenderer != null) {
            cleanup.run(() -> { skyRenderer.shutdown(); skyRenderer = null; });
        }

        // Release the conf option-layers while the runtime is still alive
        // (remixApi shutdown itself is deferred until window close).
        if (confLayerDriver != null) {
            cleanup.run(() -> { confLayerDriver.releaseAll(); confLayerDriver = null; });
        }

        if (chunkManager != null) {
            cleanup.run(chunkManager::destroy);
        }
        if (lodTerrain != null) {
            cleanup.run(lodTerrain::destroy);
        }

        // Retained entity meshes reference the block atlas and particle atlas
        // materials their managers own, so the submitter goes before both.
        if (entitySubmitter != null) {
            cleanup.run(() -> { entitySubmitter.close(); entitySubmitter = null; });
        }
        if (particleRenderer != null) {
            cleanup.run(() -> { particleRenderer.cleanup(); particleRenderer = null; });
        }
        if (weatherRenderer != null) {
            cleanup.run(() -> { weatherRenderer.cleanup(); weatherRenderer = null; });
        }
        cleanup.run(lensEffects::cleanup);
        if (particleAtlasManager != null) {
            cleanup.run(() -> { particleAtlasManager.cleanup(); particleAtlasManager = null; });
        }
        if (textureManager != null) {
            cleanup.run(() -> { textureManager.cleanup(); textureManager = null; });
        }
        if (firstPersonPass != null) {
            cleanup.run(() -> { firstPersonPass.close(); firstPersonPass = null; });
        }
        if (blockOutlinePass != null) {
            cleanup.run(() -> { blockOutlinePass.close(); blockOutlinePass = null; });
        }

        cleanup.run(this::shutdownAssetStores);

        if (interopGlVk != null) {
            cleanup.run(() -> { interopGlVk.destroy(); interopGlVk = null; });
        }

        LOGGER.info("RTX Remix native runtime shutdown deferred until Minecraft window close");
        LOGGER.info("RTX Remix renderer shut down");
        cleanup.finish();
    }

    /**
     * Completes native runtime shutdown after Minecraft has destroyed its SDL window.
     */
    public void shutdownNativeRuntime() {
        try {
            shutdownRemixApi();
        } finally {
            if (presentationWindow != null) {
                presentationWindow.close();
                presentationWindow = null;
            }
        }
    }

    /** Destroys this renderer's SDL parent synchronously before deferred native shutdown. */
    public void destroySdlWindow(long sdlHandle, Runnable destruction) {
        if (presentationWindow != null && sdlHandle == sdlWindowHandle) {
            presentationWindow.destroyParentWindow(destruction);
        } else {
            destruction.run();
        }
    }

    private void shutdownRemixApi() {
        SceneSpace.followWith(null);
        if (remixApi != null) {
            try {
                remixApi.shutdown();
            } catch (Exception e) {
                LOGGER.error("Error during Remix shutdown", e);
            }
            remixApi = null;
            LOGGER.info("RTX Remix native runtime shut down");
        }
    }

    private void shutdownAssetStores() {
        CleanupSteps cleanup = new CleanupSteps();
        cleanup.run(RemixInstanceStore::shutdown);
        cleanup.run(RemixMeshStore::shutdown);
        cleanup.run(RemixLightStore::shutdown);
        cleanup.run(RemixMaterialStore::shutdown);
        cleanup.run(RemixTextureStore::shutdown);
        cleanup.finish();
    }

    private void shutdownParticleExecutor() {
        particleExecutor.shutdown();
        try {
            if (!particleExecutor.awaitTermination(2, TimeUnit.SECONDS)) {
                particleExecutor.shutdownNow();
            }
        } catch (InterruptedException e) {
            particleExecutor.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }
    
    public boolean isInitialized() {
        return initialized;
    }
    
    public RemixAPI getRemixApi() {
        return remixApi;
    }
    
    public ChunkManager getChunkManager() {
        return chunkManager;
    }

    public LodTerrain getLodTerrain() {
        return lodTerrain;
    }

    public ZoneRegistry getZoneRegistry() {
        return zoneRegistry;
    }

    /**
     * Null before initialize() acquires the layers and after shutdown. Can
     * also be non-null but inactive ({@code isActive() == false}) after a
     * failed reload; a later successful {@link ConfLayerDriver#reload()}
     * reactivates it.
     */
    public ConfLayerDriver getConfLayerDriver() {
        return confLayerDriver;
    }

    public LightManager getLightManager() {
        return lightManager;
    }

    public BlockTextureManager getTextureManager() {
        return textureManager;
    }

    public RemixWeatherRenderer getWeatherRenderer() {
        return weatherRenderer;
    }

    public LensEffects getLensEffects() {
        return lensEffects;
    }
    
    public PerformanceTimer getPerfTimer() {
        return perfTimer;
    }

    public BenchmarkController getBenchmarkController() {
        return benchmarkController;
    }

    public CameraController getCameraController() {
        return cameraController;
    }

    public SkyRenderer getSkyRenderer() {
        return skyRenderer;
    }

    public CloudRenderer getCloudRenderer() {
        return cloudRenderer;
    }

    public PostProcessingSettings getPostProcessingSettings() {
        return postProcessingSettings;
    }

    public RemixEntityPass getEntityPass() {
        return entityPass;
    }

    /** Returns the current captured first-person held-beacon emitter anchor, if available. */
    public Vec3 getFirstPersonHeldLightPosition(EquipmentSlot slot) {
        return firstPersonPass != null
                ? firstPersonPass.getPendingHeldLightPosition(slot)
                : null;
    }

    public void captureFirstPersonModel(
            FirstPersonHandsAndItemsRenderer handsRenderer,
            float tickDelta,
            PoseStack matrices,
            PlayerRenderState playerState,
            FirstPersonHandsAndItemsRenderState handsState,
            CameraRenderState cameraState) {
        if (firstPersonPass != null && initialized && RtxRemixMod.isRtxEnabled()) {
            firstPersonPass.capture(handsRenderer, tickDelta, matrices, playerState, handsState, cameraState);
        }
    }
}
