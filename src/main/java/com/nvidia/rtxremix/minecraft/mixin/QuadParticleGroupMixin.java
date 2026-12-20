/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.nvidia.rtxremix.minecraft.particle.ParticleQuadCapture;
import net.minecraft.client.Camera;
import net.minecraft.client.particle.QuadParticleGroup;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.client.renderer.state.level.QuadParticleRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Names each particle while it extracts, so {@link ParticleQuadCapture} keeps its quad on it
 * whatever its own {@code extract} does.
 */
@Mixin(QuadParticleGroup.class)
public abstract class QuadParticleGroupMixin {

    @WrapOperation(
            method = "extractRenderState",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/particle/SingleQuadParticle;extract(Lnet/minecraft/client/renderer/state/level/QuadParticleRenderState;Lnet/minecraft/client/Camera;F)V"
            ))
    private void rtxremix$captureParticleQuad(SingleQuadParticle particle, QuadParticleRenderState state,
                                              Camera camera, float partialTick, Operation<Void> original) {
        ParticleQuadCapture.beginParticle(particle);
        try {
            original.call(particle, state, camera, partialTick);
        } finally {
            ParticleQuadCapture.endParticle();
        }
    }
}
