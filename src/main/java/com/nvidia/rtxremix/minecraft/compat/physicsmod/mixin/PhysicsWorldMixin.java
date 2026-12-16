/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.compat.physicsmod.mixin;

import com.mojang.renderpearl.api.vertex.VertexFormat;
import com.nvidia.rtxremix.minecraft.compat.physicsmod.PhysicsBodies;
import java.nio.ByteBuffer;
import net.diebuddies.physics.Model;
import net.diebuddies.physics.PhysicsWorld;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Keeps each model's packed mesh for the Remix capture; Physics Mod frees its own CPU copy. */
@Mixin(value = PhysicsWorld.class, remap = false)
abstract class PhysicsWorldMixin {
    @Shadow public abstract VertexFormat getModelVertexFormat();

    @Inject(method = "stageModelUpload", at = @At("HEAD"))
    private void rtxremix$keepGeometry(Model model, ByteBuffer vertexData, ByteBuffer indexData, int indexCount,
                                       CallbackInfoReturnable<Boolean> cir) {
        PhysicsBodies.keep(model, vertexData, indexData, indexCount, getModelVertexFormat().getVertexSize());
    }

    @Inject(method = "removeModelRenderBuffers", at = @At("HEAD"))
    private void rtxremix$dropGeometry(Model model, CallbackInfo ci) {
        PhysicsBodies.drop(model);
    }
}
