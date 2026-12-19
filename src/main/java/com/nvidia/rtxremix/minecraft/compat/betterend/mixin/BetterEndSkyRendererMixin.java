/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.compat.betterend.mixin;

import com.nvidia.rtxremix.minecraft.RtxRemixMod;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Better End draws its End sky at Fabric's START_MAIN, into the opaque terrain pass and with no
 * depth test, for the terrain drawn after it to paint over. While Minecraft's terrain draws are
 * skipped that terrain never comes, so the sky stayed in the main target and was laid over the
 * Remix image, terrain and hand included (#49). The End then shows this mod's own sky. Named by
 * string with {@code require = 0}: a release that renamed it loads all the same and only brings
 * the overdraw back.
 */
@Pseudo
@Mixin(targets = "org.betterx.betterend.client.render.BetterEndSkyRenderer", remap = false)
abstract class BetterEndSkyRendererMixin {

    @Inject(method = "startMain", at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private void rtxremix$noSkyOverRemix(CallbackInfo ci) {
        if (RtxRemixMod.isRasterTerrainSkipped()) ci.cancel();
    }
}
