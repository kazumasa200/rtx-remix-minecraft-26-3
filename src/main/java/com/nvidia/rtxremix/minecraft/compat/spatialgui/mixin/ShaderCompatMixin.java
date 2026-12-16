/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.compat.spatialgui.mixin;

import com.nvidia.rtxremix.minecraft.RtxRemixMod;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Spatial GUI treats RTX as the shader pack it is like (#45). With Player in Front of Screen or
 * Blur World Background on, it holds the local player back from the level render and draws it
 * once the frame is finished, after the Remix image is made, so the player showed flat over the
 * image with no shadow. It leaves both off while a shader pack is in use, which it asks this one
 * method. Named by string with {@code require = 0}: a release that renamed it loads all the same
 * and only brings the flat player back.
 */
@Pseudo
@Mixin(targets = "org.tastytrash.spatialGUI.compat.ShaderCompat", remap = false)
abstract class ShaderCompatMixin {

    @Inject(method = "shaderPackActive", at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private static void rtxremix$rtxIsAShaderPack(CallbackInfoReturnable<Boolean> cir) {
        if (RtxRemixMod.isRtxEnabled()) cir.setReturnValue(true);
    }
}
