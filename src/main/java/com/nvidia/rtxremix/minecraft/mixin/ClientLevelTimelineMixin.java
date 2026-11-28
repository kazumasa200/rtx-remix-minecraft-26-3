/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.mixin;

import com.nvidia.rtxremix.minecraft.sky.ClocklessSkyTime;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.attribute.EnvironmentAttributeSystem;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Gives a dimension that keeps no time of day the overworld's, when the setting asks (#37). */
@Mixin(ClientLevel.class)
public abstract class ClientLevelTimelineMixin {

    @Inject(method = "addEnvironmentAttributeLayers", at = @At("RETURN"))
    private void rtxremix$addClocklessTime(EnvironmentAttributeSystem.Builder builder,
                                           CallbackInfoReturnable<EnvironmentAttributeSystem.Builder> cir) {
        ClocklessSkyTime.addLayers((ClientLevel) (Object) this, builder);
    }
}
