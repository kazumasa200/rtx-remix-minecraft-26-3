/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.terrain.sodium.mixin;

import com.nvidia.rtxremix.minecraft.terrain.capture.BlockRenderProbe;
import net.caffeinemc.mods.sodium.client.render.chunk.compile.pipeline.BlockRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Ends the capture's probe of a block on Sodium's path (#35): applied after every hook another
 * mod puts at the head of {@code renderModel}, so a probe that gets here was not cancelled by
 * any of them, and it stops before the renderer does any work.
 */
@Mixin(BlockRenderer.class)
public abstract class SodiumBlockRendererMixin implements BlockRenderProbe {
    @Unique private boolean rtxremix$probe;
    @Unique private boolean rtxremix$reached;

    @Inject(method = "renderModel", at = @At("HEAD"), cancellable = true, order = 5000)
    private void rtxremix$answerCaptureProbe(CallbackInfo ci) {
        // The flag stays up until the probe ends, so a call another mod's hook makes again
        // from inside is cancelled too and never draws into the build.
        if (rtxremix$probe) {
            rtxremix$reached = true;
            ci.cancel();
        }
    }

    @Override
    public void rtxremix$beginProbe() {
        rtxremix$probe = true;
        rtxremix$reached = false;
    }

    @Override
    public boolean rtxremix$endProbe() {
        rtxremix$probe = false;
        return rtxremix$reached;
    }
}
