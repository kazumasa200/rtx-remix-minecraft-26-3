/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.compat.physicsmod.mixin;

import com.mojang.renderpearl.api.commands.RenderPass;
import com.nvidia.rtxremix.minecraft.compat.physicsmod.PhysicsBodies;
import java.util.List;
import net.diebuddies.render.MainRenderer;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Captures the rigid bodies once Physics Mod has posed them for the frame, and skips
 * its own draws of them while Remix draws them: its opaque and translucent bodies both
 * draw through {@code executeDrawCalls}, and nothing else does.
 */
@Mixin(value = MainRenderer.class, remap = false)
abstract class MainRendererMixin {
    @Inject(method = "prepareMainRendering", at = @At("TAIL"))
    private void rtxremix$captureBodies(ClientLevel level, ChunkSectionLayer layer, CallbackInfo ci) {
        PhysicsBodies.capture(level);
    }

    @Inject(method = "executeDrawCalls", at = @At("HEAD"), cancellable = true)
    private void rtxremix$skipCapturedBodies(RenderPass renderPass, List<?> drawCalls, boolean translucent,
                                             CallbackInfo ci) {
        if (PhysicsBodies.drawnByRemix()) {
            ci.cancel();
        }
    }
}
