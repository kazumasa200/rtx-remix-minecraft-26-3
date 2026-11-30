/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.gl;

import com.mojang.renderpearl.backend.opengl.GlStateManager;

/**
 * Deletes GL textures the way renderpearl does. Its state manager remembers the texture bound on
 * each unit and skips a bind of that same name, and only its own delete forgets a deleted one. GL
 * hands freed names out again, so after a raw delete a new texture given the old name was never
 * bound and its unit read nothing: a resize recreated the shared Remix images under their old
 * names, and the lens, which binds them on units vanilla never binds, lost its clouds, haze and
 * cloud shadows until the game restarted (#44).
 *
 * <p>Render thread only, as every GL call.
 */
public final class GlTextures {

    private GlTextures() {}

    /** Deletes a texture; 0 names none and is skipped. */
    public static void delete(int texture) {
        if (texture != 0) {
            GlStateManager._deleteTexture(texture);
        }
    }

    /** Deletes every texture the array names, skipping zeros. */
    public static void delete(int[] textures) {
        for (int texture : textures) {
            delete(texture);
        }
    }
}
