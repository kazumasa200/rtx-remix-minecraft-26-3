/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.lod.dh.mixin;

import com.nvidia.rtxremix.minecraft.lod.LodBoxes;
import com.nvidia.rtxremix.minecraft.lod.dh.DistantHorizonsCompat;
import com.seibel.distanthorizons.api.interfaces.render.IDhApiRenderableBoxGroup;
import com.seibel.distanthorizons.common.render.blaze.BlazeDhGenericObjectRenderer;
import com.seibel.distanthorizons.common.render.openGl.generic.GlGenericObjectRenderer;
import com.seibel.distanthorizons.core.render.renderer.RenderableBoxGroup;
import java.util.concurrent.ConcurrentHashMap;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Follows the box groups each of Distant Horizons' per-level renderers holds (#36), from a group's
 * addition until it is removed or its renderer is cleared or closed; {@link LodBoxes} then draws
 * only the groups of the renderer Distant Horizons draws, its level's. A renderer outlives a stop of
 * its level's rendering and closes none of its groups, so the beacon beams of a dimension left
 * behind stayed in the Remix scene while only the groups' own close was followed.
 */
@Mixin({BlazeDhGenericObjectRenderer.class, GlGenericObjectRenderer.class})
abstract class GenericObjectRendererMixin {

    // A mixin of two classes cannot remap one shadow for both; the LOD mod's names are not mapped anyway.
    @Shadow(remap = false) @Final private ConcurrentHashMap<Long, RenderableBoxGroup> boxGroupById;

    @Inject(method = "add", at = @At("RETURN"))
    private void rtxremix$added(IDhApiRenderableBoxGroup group, CallbackInfo ci) {
        // Reached only once the group is in the map: the renderer throws on any other group.
        if (!(group instanceof LodBoxes.Source source)) return;
        LodBoxes.opened(source, this);
        // Each start of a level's rendering makes a new beacon group and leaves the last one in
        // the renderer, no longer updated: a beacon broken meanwhile kept its beam, and every
        // visit drew the beams once more.
        if (group instanceof RenderableBoxGroup added && DistantHorizonsCompat.isBeaconGroup(added)) {
            for (RenderableBoxGroup other : boxGroupById.values()) {
                if (other != added && DistantHorizonsCompat.isBeaconGroup(other)
                        && (Object) other instanceof LodBoxes.Source stale) {
                    LodBoxes.closed(stale);
                }
            }
        }
    }

    @Inject(method = "remove", at = @At("RETURN"))
    private void rtxremix$removed(long id, CallbackInfoReturnable<IDhApiRenderableBoxGroup> cir) {
        if (cir.getReturnValue() instanceof LodBoxes.Source source) LodBoxes.closed(source);
    }

    @Inject(method = {"clear", "close"}, at = @At("HEAD"))
    private void rtxremix$emptied(CallbackInfo ci) {
        for (RenderableBoxGroup group : boxGroupById.values()) {
            if ((Object) group instanceof LodBoxes.Source source) LodBoxes.closed(source);
        }
    }
}
