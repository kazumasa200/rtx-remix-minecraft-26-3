/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.lod.dh;

import com.nvidia.rtxremix.minecraft.lod.LodTiles;
import com.seibel.distanthorizons.api.DhApi;
import com.seibel.distanthorizons.api.enums.config.EDhApiLodShading;
import com.seibel.distanthorizons.api.interfaces.config.IDhApiConfig;
import com.seibel.distanthorizons.api.interfaces.config.IDhApiConfigValue;
import com.seibel.distanthorizons.api.methods.events.abstractEvents.DhApiBeforeDeferredRenderEvent;
import com.seibel.distanthorizons.api.methods.events.abstractEvents.DhApiBeforeRenderEvent;
import com.seibel.distanthorizons.api.methods.events.sharedParameterObjects.DhApiCancelableEventParam;
import com.seibel.distanthorizons.api.methods.events.sharedParameterObjects.DhApiRenderParam;

/**
 * The Distant Horizons API calls the LOD capture needs, for a release with render definitions.
 * Only ever loaded with Distant Horizons installed, so nothing else in the mod names its types,
 * and it names nothing of Distant Horizons' internals.
 */
public final class DistantHorizonsCompat {

    /** Shown in Distant Horizons' menu beside the options this mod overrides. */
    private static final String OWNER = "RTX Remix";

    private static volatile boolean capturing;
    private static boolean eventsBound;

    private DistantHorizonsCompat() {}

    /**
     * Render thread. While capturing, Remix's render definition stands in for Distant Horizons'
     * own, which then draws nothing (Remix draws its LODs), and Distant Horizons stops baking face
     * shading into their colours (Remix lights them). Either way it rebuilds every section, which
     * is how a capture that starts late receives the sections already built.
     */
    public static void setCapturing(boolean on) {
        capturing = on;
        bindEvents();
        IDhApiConfig configs = DhApi.Delayed.configs;
        if (configs != null) {
            IDhApiConfigValue<EDhApiLodShading> shading = configs.graphics().lodShading();
            if (on) {
                shading.setValue(EDhApiLodShading.DISABLED, OWNER);
            } else {
                shading.clearValue();
            }
        }
        RemixRenderDefinition.setBound(on);
    }

    /**
     * Render thread, every frame of a capture: Distant Horizons may start after the capture
     * does, so the render definition is bound once it can be.
     */
    public static void keepBound() {
        if (capturing) RemixRenderDefinition.setBound(true);
    }

    /**
     * Render thread, after a resource reload. Distant Horizons cuts a block face's tile when it
     * first meets the block and drops its tiles only when a world loads or its render cache is
     * cleared, so a pack chosen in a world kept the old pack's textures on the LODs until the world
     * was entered again (#25). While capturing, the cache is cleared and every section rebuilt at
     * once; otherwise that waits for the capture to start, which clears it anyway.
     */
    public static void reloadTiles() {
        if (capturing && DhApi.Delayed.renderProxy != null) DhApi.Delayed.renderProxy.clearRenderDataCache();
    }

    /**
     * Render thread, before a world loads: Distant Horizons caches a block state's
     * material when it first meets the state, so the material override must be
     * bound before then. The render definition takes effect a frame or more after it
     * is asked for, and until then Distant Horizons' own renderer would draw into the
     * main target over the Remix image, so its frames are cancelled meanwhile.
     */
    public static void bindEvents() {
        DhPublicApi.bindLitBlocks();
        if (eventsBound) return;
        eventsBound = true;
        DhApi.events.bind(DhApiBeforeRenderEvent.class, new HoldOwnRenderer());
        DhApi.events.bind(DhApiBeforeDeferredRenderEvent.class, new HoldOwnDeferredRenderer());
    }

    private static boolean heldBack(DhApiRenderParam param) {
        return capturing && param.renderDefinition != RemixRenderDefinition.INSTANCE;
    }

    private static final class HoldOwnRenderer extends DhApiBeforeRenderEvent {
        @Override
        public void beforeRender(DhApiCancelableEventParam<DhApiRenderParam> event) {
            if (heldBack(event.value)) event.cancelEvent();
        }
    }

    private static final class HoldOwnDeferredRenderer extends DhApiBeforeDeferredRenderEvent {
        @Override
        public void beforeRender(DhApiCancelableEventParam<DhApiRenderParam> event) {
            if (heldBack(event.value)) event.cancelEvent();
        }
    }

    /** Any thread. Whether Remix draws the LODs in place of Distant Horizons. */
    public static boolean capturing() {
        return capturing;
    }

    /** Distant Horizons' LOD render radius in chunks, or 0 before it has started. */
    public static int lodRadiusChunks() {
        return DhPublicApi.lodRadiusChunks();
    }

    /** The block-face tiles Distant Horizons writes into its atlas while captured. */
    public static LodTiles.Source tiles() {
        return RemixRenderDefinition.tiles();
    }
}
