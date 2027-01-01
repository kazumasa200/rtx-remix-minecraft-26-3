/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.mixin;

import net.minecraft.resources.ResourceKey;
import net.minecraft.client.particle.ParticleProvider;
import java.util.Map;
import net.minecraft.client.particle.ParticleResources;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(ParticleResources.class)
public interface ParticleResourcesAccessor {
    /**
     * Sprite sets keyed by their particle type's provider. The value class is private in vanilla,
     * so callers read it through the public {@code SpriteSet} interface it implements.
     */
    @Accessor("SPRITE_SETS")
    static Map<ResourceKey<ParticleProvider<?>>, ?> rtxremix$spriteSets() {
        throw new AssertionError();
    }
}
