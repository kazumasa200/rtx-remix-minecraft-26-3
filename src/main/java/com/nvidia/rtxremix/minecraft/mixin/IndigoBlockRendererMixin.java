/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.mixin;

import com.nvidia.rtxremix.minecraft.terrain.capture.BlockQuadEmitter;
import com.nvidia.rtxremix.minecraft.terrain.capture.BlockRenderProbe;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Ends the capture's probe of a block on vanilla's path (#35). With Fabric API, vanilla's
 * section build hands every block to Fabric's renderer, Indigo's here. Applied after every
 * hook another mod puts at the head of its {@code tesselateBlock}, so a probe that gets here
 * was not cancelled by any of them, and it stops before the renderer does any work. Named by
 * string with {@code require = 0}: without it the renderer is no {@link BlockRenderProbe} and
 * the capture leaves nothing out ({@link BlockQuadEmitter#probeState}).
 */
@Pseudo
@Mixin(targets = "net.fabricmc.fabric.impl.client.indigo.renderer.render.AltModelBlockRendererImpl", remap = false)
public abstract class IndigoBlockRendererMixin implements BlockRenderProbe {
    @Unique private boolean rtxremix$probe;
    @Unique private boolean rtxremix$reached;

    @Inject(method = "tesselateBlock", at = @At("HEAD"), cancellable = true, order = 5000, require = 0, remap = false)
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
