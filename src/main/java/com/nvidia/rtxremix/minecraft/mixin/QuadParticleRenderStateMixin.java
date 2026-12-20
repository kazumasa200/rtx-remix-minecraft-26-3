/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.mixin;

import com.nvidia.rtxremix.minecraft.particle.ParticleQuadCapture;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.client.renderer.state.level.QuadParticleRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Hands {@link ParticleQuadCapture} every quad a particle adds while it extracts. */
@Mixin(QuadParticleRenderState.class)
public abstract class QuadParticleRenderStateMixin {

    @Inject(method = "add", at = @At("HEAD"))
    private void rtxremix$captureQuad(SingleQuadParticle.Layer layer, float x, float y, float z,
                                      float xRot, float yRot, float zRot, float wRot, float scale,
                                      float u0, float u1, float v0, float v1, int color, int lightCoords,
                                      CallbackInfo ci) {
        ParticleQuadCapture.add(x, y, z, xRot, yRot, zRot, wRot, scale, u0, u1, v0, v1, color);
    }
}
