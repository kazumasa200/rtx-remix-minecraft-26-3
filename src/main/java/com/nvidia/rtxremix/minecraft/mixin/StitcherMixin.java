/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.nvidia.rtxremix.minecraft.texture.AtlasOrder;
import com.nvidia.rtxremix.minecraft.texture.AtlasPadding;
import net.minecraft.client.renderer.texture.Stitcher;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Stitches every atlas without a sprite border, see {@link AtlasPadding}, and with sprites of like
 * colour side by side, see {@link AtlasOrder}.
 */
@Mixin(Stitcher.class)
public abstract class StitcherMixin {

    @Shadow @Final @Mutable private int padding;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void rtxremix$alignSprites(int maxWidth, int maxHeight, int mipLevel, int anisotropyBits,
                                       CallbackInfo ci) {
        padding = AtlasPadding.border(padding);
    }

    @WrapMethod(method = "gatherSprites")
    private <T extends Stitcher.Entry> void rtxremix$orderByColour(Stitcher.SpriteLoader<T> loader,
                                                                   Operation<Void> original) {
        if (AtlasPadding.VANILLA) {
            original.call(loader);
            return;
        }
        AtlasOrder<T> order = new AtlasOrder<>();
        original.call(order);
        order.loadInto(loader);
    }
}
