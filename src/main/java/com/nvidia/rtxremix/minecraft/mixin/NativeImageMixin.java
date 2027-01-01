/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.mixin;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.nvidia.rtxremix.minecraft.texture.DynamicTextureCache;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Captures the pixels of a dynamic texture, such as a map, where a whole image is written to it.
 * Every image reaches the GPU through this one method; only a texture {@code TextureManagerMixin}
 * saw registered is kept, and any other costs a map lookup.
 */
@Mixin(NativeImage.class)
public class NativeImageMixin {
    @Inject(method = "writeToGpuTexture(Lcom/mojang/renderpearl/api/commands/CommandEncoder;Lcom/mojang/renderpearl/api/textures/GpuTexture;IIII)V",
            at = @At("HEAD"))
    private void rtxremix$onUpload(CommandEncoder encoder, GpuTexture destination, int mipLevel, int depthOrLayer,
                                   int destX, int destY, CallbackInfo ci) {
        NativeImage image = (NativeImage) (Object) this;
        if (mipLevel == 0 && depthOrLayer == 0 && destX == 0 && destY == 0
                && image.getWidth() == destination.getWidth(0) && image.getHeight() == destination.getHeight(0)) {
            DynamicTextureCache.captureFromUpload(destination, image);
        }
    }
}
