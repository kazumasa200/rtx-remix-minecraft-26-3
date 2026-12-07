/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.lod.dh;

import com.nvidia.rtxremix.minecraft.lod.LodTiles;
import com.seibel.distanthorizons.api.DhApi;
import com.seibel.distanthorizons.api.enums.config.EDhApiDepthDirection;
import com.seibel.distanthorizons.api.enums.config.EDhApiDepthRange;
import com.seibel.distanthorizons.api.enums.config.EDhApiRenderingApi;
import com.seibel.distanthorizons.api.enums.rendering.EDhApiTerrainRenderPass;
import com.seibel.distanthorizons.api.enums.rendering.EDhApiTerrainVertexFormat;
import com.seibel.distanthorizons.api.interfaces.override.rendering.IDhApiCullingFrustum;
import com.seibel.distanthorizons.api.interfaces.render.IDhApiRenderProxy;
import com.seibel.distanthorizons.api.interfaces.render.IDhApiRenderableBoxGroup;
import com.seibel.distanthorizons.api.interfaces.render.renderDef.AbstractDhApiRenderDefinition;
import com.seibel.distanthorizons.api.interfaces.render.renderDef.IDhApiAntiAliasRenderer;
import com.seibel.distanthorizons.api.interfaces.render.renderDef.IDhApiBlockTextureAtlas;
import com.seibel.distanthorizons.api.interfaces.render.renderDef.IDhApiDebugWireframeRenderer;
import com.seibel.distanthorizons.api.interfaces.render.renderDef.IDhApiFarFadeRenderer;
import com.seibel.distanthorizons.api.interfaces.render.renderDef.IDhApiFogRenderer;
import com.seibel.distanthorizons.api.interfaces.render.renderDef.IDhApiGenericRenderer;
import com.seibel.distanthorizons.api.interfaces.render.renderDef.IDhApiMetaRenderer;
import com.seibel.distanthorizons.api.interfaces.render.renderDef.IDhApiSsaoRenderer;
import com.seibel.distanthorizons.api.interfaces.render.renderDef.IDhApiTerrainRenderer;
import com.seibel.distanthorizons.api.interfaces.render.renderDef.IDhApiTestTriangleRenderer;
import com.seibel.distanthorizons.api.interfaces.render.renderDef.IDhApiVanillaFadeRenderer;
import com.seibel.distanthorizons.api.interfaces.render.renderDef.objects.IDhApiGenericObjectVertexBufferContainer;
import com.seibel.distanthorizons.api.interfaces.render.renderDef.objects.IDhApiTerrainBufferContainer;
import com.seibel.distanthorizons.api.interfaces.render.renderDef.objects.IDhApiTerrainContainerUniformBufferWrapper;
import com.seibel.distanthorizons.api.interfaces.render.renderDef.objects.IDhApiVertexBufferWrapper;
import com.seibel.distanthorizons.api.methods.events.sharedParameterObjects.DhApiRenderParam;
import com.seibel.distanthorizons.api.objects.math.DhApiMat4f;
import com.seibel.distanthorizons.api.objects.render.DhApiRenderableBox;
import com.seibel.distanthorizons.api.objects.render.IDebugBox;
import com.seibel.distanthorizons.api.objects.util.IDhApiReadOnlyList;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;

/**
 * Takes Distant Horizons' rendering over through its public render-definition API while Remix
 * draws the world, so nothing of its internals is named and any release with this API loads.
 *
 * <p>Distant Horizons keeps choosing, building and uploading its sections, and calls this
 * definition where it would draw. The vertex buffers it uploads stay in memory
 * ({@link CapturedVertexBuffer}); the sections it draws each frame become LOD sections
 * ({@link DhTerrainFeed}); the tiles it writes into its atlas become the LOD terrain's texture
 * ({@link DhTileAtlas}); the box groups it draws go to the LOD boxes ({@link DhBoxFeed}). Every other
 * pass, its fog, its fades and its copy into Minecraft's frame among them, draws nothing, so nothing
 * of it reaches the main target. A frustum that culls nothing makes it hand over the sections behind
 * the camera too, which the path tracer needs for shadows and reflections.
 *
 * <p>The definition asks for the vertex layout with offsets within the block, the only one Distant
 * Horizons builds block models for. Binding or clearing it makes Distant Horizons rebuild every
 * section, which is how a capture that starts late receives the sections already built. Render
 * thread only, except where noted.
 */
final class RemixRenderDefinition extends AbstractDhApiRenderDefinition {

    private static final Logger LOGGER = LoggerFactory.getLogger(RemixRenderDefinition.class);
    private static final String NAME = "RTX Remix";

    static final RemixRenderDefinition INSTANCE = new RemixRenderDefinition();

    final DhTerrainFeed terrain = new DhTerrainFeed();
    final DhTileAtlas tiles = new DhTileAtlas();
    final DhBoxFeed boxes = new DhBoxFeed();

    private final IDhApiCullingFrustum noCulling = new NoCulling();
    private final IDhApiMetaRenderer meta = new Meta();
    private final IDhApiTerrainRenderer terrainRenderer = new Terrain();
    private final IDhApiGenericRenderer genericRenderer = new Generic();
    private final IDhApiSsaoRenderer ssao = param -> {};
    private final IDhApiFogRenderer fog = (param, fogParam) -> {};
    private final IDhApiFarFadeRenderer farFade = param -> {};
    private final IDhApiAntiAliasRenderer antiAlias = param -> {};
    private final IDhApiVanillaFadeRenderer vanillaFade = param -> {};
    private final IDhApiTestTriangleRenderer testTriangle = param -> {};
    private final IDhApiDebugWireframeRenderer wireframes = new Wireframes();
    private boolean bound;
    /** Whether this frame's sections have been taken; every terrain pass of a frame gets the same. */
    private boolean terrainTaken;

    private RemixRenderDefinition() {}

    /** The tiles Distant Horizons writes into its atlas. */
    static LodTiles.Source tiles() {
        return INSTANCE.tiles;
    }

    /** Render thread. Takes Distant Horizons' rendering over, or gives it back. */
    static void setBound(boolean on) {
        INSTANCE.bind(on);
    }

    private void bind(boolean on) {
        if (on == bound) return;
        IDhApiRenderProxy proxy = DhApi.Delayed.renderProxy;
        if (proxy == null) return;
        bound = on;
        if (on) {
            DhApi.overrides.bind(IDhApiCullingFrustum.class, noCulling);
            proxy.setRenderDefinitionOverrideAsync(this, NAME).thenAccept(result -> {
                if (!result.success) LOGGER.warn("Distant Horizons refused the RTX Remix renderer: {}", result.message);
            });
        } else {
            proxy.clearRenderDefinitionOverrideAsync();
            DhApi.overrides.unbind(IDhApiCullingFrustum.class, noCulling);
            terrain.clear();
            boxes.clear();
        }
    }

    @Override
    public String getName() {
        return NAME;
    }

    @Override
    public EDhApiDepthDirection getDepthDirection() {
        return EDhApiDepthDirection.FORWARD_Z;
    }

    @Override
    public EDhApiDepthRange getDepthRange() {
        return EDhApiDepthRange.ZERO_TO_POS_ONE;
    }

    @Override
    public EDhApiRenderingApi getRenderApi() {
        // Remix shares its image with Minecraft through OpenGL.
        return EDhApiRenderingApi.OPEN_GL;
    }

    @Override
    public boolean isNativeRenderer() {
        return false;
    }

    @Override
    public EDhApiTerrainVertexFormat getTerrainVertexFormat() {
        return EDhApiTerrainVertexFormat.POS_META_COLOR_MATERIAL_NORMAL_TEXTURE_OFFSET;
    }

    @Override
    public IDhApiMetaRenderer getMetaRenderer() {
        return meta;
    }

    @Override
    public IDhApiTerrainRenderer getTerrainRenderer() {
        return terrainRenderer;
    }

    @Override
    public IDhApiSsaoRenderer getSsaoRenderer() {
        return ssao;
    }

    @Override
    public IDhApiFogRenderer getFogRenderer() {
        return fog;
    }

    @Override
    public IDhApiFarFadeRenderer getFarFadeRenderer() {
        return farFade;
    }

    @Override
    public IDhApiAntiAliasRenderer getAntiAliasRenderer() {
        return antiAlias;
    }

    @Override
    public IDhApiDebugWireframeRenderer getDebugWireframeRenderer() {
        return wireframes;
    }

    @Override
    public IDhApiVanillaFadeRenderer getVanillaFadeRenderer() {
        return vanillaFade;
    }

    @Override
    public IDhApiTestTriangleRenderer getTestTriangleRenderer() {
        return testTriangle;
    }

    @Override
    public IDhApiGenericRenderer getGenericRenderer() {
        return genericRenderer;
    }

    @Override
    public IDhApiBlockTextureAtlas getTextureAtlasWrapper() {
        return tiles;
    }

    @Override
    public IDhApiVertexBufferWrapper createVboWrapper(String name) {
        return new CapturedVertexBuffer();
    }

    @Override
    public IDhApiTerrainContainerUniformBufferWrapper createLodContainerUniformWrapper() {
        return new NoUniforms();
    }

    @Override
    public IDhApiGenericObjectVertexBufferContainer createGenericObjectVboContainer() {
        return new GenericState();
    }

    private final class Meta implements IDhApiMetaRenderer {
        @Override
        public void runRenderPassSetup(DhApiRenderParam param) {
            terrainTaken = false;
            boxes.beginFrame();
        }

        @Override
        public void runRenderPassCleanup(DhApiRenderParam param) {
            boxes.endFrame();
        }

        @Override
        public void copyToMcTexture(DhApiRenderParam param) {
        }

        @Override
        public void clearDhDepthAndColorTextures(DhApiRenderParam param) {
        }
    }

    private final class Terrain implements IDhApiTerrainRenderer {
        @Override
        public void render(DhApiRenderParam param, EDhApiTerrainRenderPass pass,
                           IDhApiReadOnlyList<? extends IDhApiTerrainBufferContainer> containers) {
            if (terrainTaken) return;
            terrainTaken = true;
            terrain.frame(containers);
        }
    }

    private final class Generic implements IDhApiGenericRenderer {
        @Override
        public void preRender(DhApiRenderParam param) {
        }

        @Override
        public void render(DhApiRenderParam param, IDhApiRenderableBoxGroup group) {
            boxes.rendered(group);
        }

        @Override
        public void postRender(DhApiRenderParam param) {
        }

        @Override
        public void close() {
        }
    }

    /** Every section in view, whatever the camera faces. */
    private static final class NoCulling implements IDhApiCullingFrustum {
        @Override
        public void update(int worldMinBlockY, int worldMaxBlockY, DhApiMat4f worldViewProjection) {
        }

        @Override
        public boolean intersects(int minBlockX, int minBlockZ, int blockWidth, int detailLevel) {
            return true;
        }
    }

    private static final class Wireframes implements IDhApiDebugWireframeRenderer {
        @Override
        public void beginRenderBatch(DhApiRenderParam param) {
        }

        @Override
        public void renderBox(IDebugBox box) {
        }

        @Override
        public void endRenderBatch(DhApiRenderParam param) {
        }
    }

    private static final class NoUniforms implements IDhApiTerrainContainerUniformBufferWrapper {
        @Override
        public void tryUpload(IDhApiTerrainBufferContainer container) {
        }

        @Override
        public void close() {
        }
    }

    /**
     * A box group's vertex container. Distant Horizons fills it on a worker and uploads it on the
     * render thread before it renders the group; the boxes are read from the group itself, so only
     * the state is kept, and it reaches {@code RENDER} as it would with real buffers.
     */
    private static final class GenericState implements IDhApiGenericObjectVertexBufferContainer {
        private volatile EState state = EState.NEW;

        @Override
        public void uploadDataToGpu() {
        }

        @Override
        public void updateCpuSideVertexData(List<DhApiRenderableBox> boxes) {
        }

        @Override
        public EState getState() {
            return state;
        }

        @Override
        public void setState(EState state) {
            this.state = state;
        }

        @Override
        public void close() {
        }
    }
}
