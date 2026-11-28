/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.lod.dh.mixin;

import com.nvidia.rtxremix.minecraft.lod.LodBoxes;
import com.seibel.distanthorizons.api.enums.rendering.EDhApiBlockMaterial;
import com.seibel.distanthorizons.api.objects.math.DhApiVec3d;
import com.seibel.distanthorizons.api.objects.render.DhApiRenderableBox;
import com.seibel.distanthorizons.core.render.renderer.RenderableBoxGroup;
import java.util.List;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Hands Remix the boxes Distant Horizons draws for itself or another mod through its API, its
 * beacon beams past the render distance among them (#36). Its rendering is cancelled while Remix
 * draws the world, so a group is followed from its creation to its close rather than from its
 * draws. Its clouds are left out, since the mod draws its own, and its beacons are shown only past
 * Minecraft's terrain, as it shows them itself.
 */
@Mixin(RenderableBoxGroup.class)
abstract class RenderableBoxGroupMixin implements LodBoxes.Source {

    private static final String DH = "DistantHorizons";

    @Shadow @Final private List<DhApiRenderableBox> boxList;
    @Shadow @Final private DhApiVec3d originBlockPos;

    @Inject(method = "<init>", at = @At("TAIL"))
    private void rtxremix$opened(CallbackInfo ci) {
        LodBoxes.opened(this);
    }

    @Inject(method = "close", at = @At("HEAD"))
    private void rtxremix$closed(CallbackInfo ci) {
        LodBoxes.closed(this);
    }

    @Override
    public long rtxremix$id() {
        return self().id;
    }

    @Override
    public boolean rtxremix$drawn() {
        RenderableBoxGroup group = self();
        return group.active && !(DH.equals(group.resourceLocationNamespace)
                && "Clouds".equals(group.resourceLocationPath));
    }

    @Override
    public boolean rtxremix$beyondTerrainOnly() {
        RenderableBoxGroup group = self();
        return DH.equals(group.resourceLocationNamespace) && "Beacons".equals(group.resourceLocationPath);
    }

    @Override
    public void rtxremix$forEachBox(LodBoxes.BoxConsumer consumer) {
        boolean relative = self().positionBoxesRelativeToGroupOrigin;
        double ox = relative ? originBlockPos.x : 0.0;
        double oy = relative ? originBlockPos.y : 0.0;
        double oz = relative ? originBlockPos.z : 0.0;
        // The list is synchronized; another thread of the LOD mod refills the beacons' group.
        synchronized (boxList) {
            for (DhApiRenderableBox box : boxList) {
                consumer.box(box.minPos.x + ox, box.minPos.y + oy, box.minPos.z + oz,
                        box.maxPos.x + ox, box.maxPos.y + oy, box.maxPos.z + oz,
                        box.color.getRGB() & 0xFFFFFF, box.material == EDhApiBlockMaterial.ILLUMINATED.index);
            }
        }
    }

    private RenderableBoxGroup self() {
        return (RenderableBoxGroup) (Object) this;
    }
}
