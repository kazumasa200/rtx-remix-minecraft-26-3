/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.compat.physicsmod;

import java.util.List;
import java.util.Set;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.SemanticVersion;
import net.fabricmc.loader.api.Version;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Applies the rigid-body capture only to the Physics Mod release it was written
 * against: it hooks the mod's renderer internals, which change between releases.
 * Physics Mod Pro reports the same version and ships the same renderer classes.
 */
public final class PhysicsModMixinPlugin implements IMixinConfigPlugin {
    private static final Logger LOGGER = LoggerFactory.getLogger(PhysicsModMixinPlugin.class);
    private boolean supported;

    @Override public void onLoad(String mixinPackage) {
        FabricLoader.getInstance().getModContainer("physicsmod").ifPresent(mod -> {
            Version version = mod.getMetadata().getVersion();
            supported = supports(version);
            if (!supported) {
                LOGGER.warn("Physics Mod {} is untested; its rigid bodies stay drawn over the Remix image, "
                        + "without shadows or reflections. Use Physics Mod 3.2.8 for supported integration.",
                        version.getFriendlyString());
            }
        });
    }

    static boolean supports(Version version) {
        return version instanceof SemanticVersion semantic
                && semantic.getVersionComponentCount() == 3
                && semantic.getVersionComponent(0) == 3
                && semantic.getVersionComponent(1) == 2
                && semantic.getVersionComponent(2) == 8
                && semantic.getPrereleaseKey().isEmpty();
    }

    @Override public String getRefMapperConfig() { return null; }
    @Override public boolean shouldApplyMixin(String targetClassName, String mixinClassName) { return supported; }
    @Override public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {}
    @Override public List<String> getMixins() { return null; }
    @Override public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {}
    @Override public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {}
}
