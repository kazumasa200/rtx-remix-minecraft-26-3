/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.lod.dh;

import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.SemanticVersion;
import net.fabricmc.loader.api.Version;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.Set;

/**
 * Tells which way the installed Distant Horizons is captured, and applies the two hooks into
 * its internals that its public API has no switch for.
 *
 * <p>From 3.4.0 its renderer is captured through its public render-definition API
 * ({@link RemixRenderDefinition}). Before it, LOD terrain is built from its public data
 * ({@code LodApiSections}). The zoom hold reaches into a class of its internals, which any release
 * may change, and a mixin that no longer fits stops the game while it loads, so it applies only to
 * the releases it was tried on. The hook that keeps Minecraft's cloud setting names its
 * method by string and is allowed to miss, so it applies to every release.
 */
public final class DistantHorizonsMixinPlugin implements IMixinConfigPlugin {

    private static final Logger LOGGER = LoggerFactory.getLogger(DistantHorizonsMixinPlugin.class);

    /** Whether Distant Horizons is installed at all. */
    public static final boolean INSTALLED = FabricLoader.getInstance().isModLoaded("distanthorizons");

    /** Whether the installed Distant Horizons has render definitions, so its renderer is captured. */
    public static final boolean RENDER_DEFINITIONS;

    /** Whether the installed Distant Horizons predates render definitions, so it draws for itself. */
    public static final boolean UNTESTED;

    /** Whether the installed Distant Horizons is a release the zoom hold was tried on. */
    static final boolean ZOOM_HOOK;

    static {
        Version version = FabricLoader.getInstance().getModContainer("distanthorizons")
                .map(mod -> mod.getMetadata().getVersion()).orElse(null);
        RENDER_DEFINITIONS = version != null && hasRenderDefinitions(version);
        UNTESTED = version != null && !RENDER_DEFINITIONS;
        ZOOM_HOOK = version != null && takesZoomHook(version);
        if (UNTESTED) {
            LOGGER.warn("Distant Horizons {} predates render definitions; its renderer is not captured. Where its "
                    + "public API matches, LOD terrain is built from its public data instead, nearer and without "
                    + "its textures. Use Distant Horizons 3.4.0 or later for the full LOD terrain.",
                    version.getFriendlyString());
        } else if (RENDER_DEFINITIONS && !ZOOM_HOOK) {
            LOGGER.warn("Distant Horizons {} is untested; its LOD terrain is captured through its public render "
                    + "API, but its zoom is not held back, so zooming in builds detail it may not keep.",
                    version.getFriendlyString());
        }
    }

    /** Render definitions came with 3.4.0. Build metadata such as +26.3 does not count. */
    static boolean hasRenderDefinitions(Version version) {
        return version instanceof SemanticVersion semantic
                && semantic.getVersionComponentCount() >= 2
                && (semantic.getVersionComponent(0) > 3
                    || semantic.getVersionComponent(0) == 3 && semantic.getVersionComponent(1) >= 4);
    }

    /** The releases the zoom hold was tried on, 3.4.1 and 3.5.0. Build metadata such as +26.3 does not count. */
    static boolean takesZoomHook(Version version) {
        return version instanceof SemanticVersion semantic
                && semantic.getVersionComponentCount() == 3
                && semantic.getVersionComponent(0) == 3
                && (semantic.getVersionComponent(1) == 4 && semantic.getVersionComponent(2) == 1
                    || semantic.getVersionComponent(1) == 5 && semantic.getVersionComponent(2) == 0)
                && semantic.getPrereleaseKey().isEmpty();
    }

    @Override
    public void onLoad(String mixinPackage) {
    }

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        return mixinClassName.endsWith(".CameraZoomMixin") ? ZOOM_HOOK : INSTALLED;
    }

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {
    }

    @Override
    public List<String> getMixins() {
        return null;
    }

    @Override
    public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
    }

    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
    }
}
