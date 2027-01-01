/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.gl;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.backend.opengl.GlDevice;
import com.mojang.renderpearl.backend.opengl.GlStateManager;
import com.mojang.renderpearl.frontend.FrontendGpuDevice;

/**
 * Minecraft's own record of the GL state, which its OpenGL device holds. State the mod sets goes
 * through it, so that renderpearl never skips a call on the strength of a stale entry. The viewport
 * is the exception: renderpearl keeps no record of it and sets it for each render pass.
 *
 * <p>Render thread only, as every GL call.
 */
public final class GlState {
    private static GlStateManager manager;

    private GlState() {}

    public static GlStateManager manager() {
        if (manager == null) {
            // PreferredGraphicsApiMixin keeps the game on OpenGL, so the device is always this one.
            manager = ((GlDevice) ((FrontendGpuDevice) RenderSystem.getDevice()).backend).stateManager();
        }
        return manager;
    }
}
