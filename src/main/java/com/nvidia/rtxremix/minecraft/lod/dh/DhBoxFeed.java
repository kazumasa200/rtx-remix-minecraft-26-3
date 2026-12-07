/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.lod.dh;

import com.nvidia.rtxremix.minecraft.lod.LodBoxes;
import com.seibel.distanthorizons.api.enums.rendering.EDhApiBlockMaterial;
import com.seibel.distanthorizons.api.interfaces.render.IDhApiRenderableBoxGroup;
import com.seibel.distanthorizons.api.objects.math.DhApiVec3d;
import com.seibel.distanthorizons.api.objects.render.DhApiRenderableBox;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Hands {@link LodBoxes} the box groups Distant Horizons draws: its own beacon beams and other
 * mods' groups through its API. Each frame it renders every active group of the level the player
 * is in, so a group seen in one frame and not the next has gone, whether it was removed, emptied,
 * closed or left behind in another level. Render thread only.
 */
final class DhBoxFeed {

    /** The namespace Distant Horizons gives its own box groups. */
    private static final String DH_NAMESPACE = "DistantHorizons";
    private final Map<IDhApiRenderableBoxGroup, Source> sources = new IdentityHashMap<>();
    private final List<Source> shown = new ArrayList<>();
    private int frame;

    /** Starts a frame of Distant Horizons' rendering. */
    void beginFrame() {
        frame++;
    }

    /** A group Distant Horizons renders this frame. */
    void rendered(IDhApiRenderableBoxGroup group) {
        Source source = sources.get(group);
        if (source == null) {
            source = new Source(group);
            sources.put(group, source);
            shown.add(source);
            LodBoxes.opened(source);
        }
        source.seen = frame;
    }

    /** Ends the frame: the groups it did not render have gone. */
    void endFrame() {
        for (int i = shown.size() - 1; i >= 0; i--) {
            Source source = shown.get(i);
            if (source.seen == frame) continue;
            LodBoxes.closed(source);
            sources.remove(source.group);
            shown.set(i, shown.get(shown.size() - 1));
            shown.remove(shown.size() - 1);
        }
    }

    /** Forgets every group; the next frames find them again. */
    void clear() {
        for (int i = 0; i < shown.size(); i++) LodBoxes.closed(shown.get(i));
        shown.clear();
        sources.clear();
    }

    private static final class Source implements LodBoxes.Source, Consumer<DhApiRenderableBox> {
        final IDhApiRenderableBoxGroup group;
        int seen;
        /** The walk in progress, held here so a walk allocates nothing. */
        private LodBoxes.BoxConsumer consumer;
        private double ox;
        private double oy;
        private double oz;

        Source(IDhApiRenderableBoxGroup group) {
            this.group = group;
        }

        private boolean isOwn(String path) {
            return DH_NAMESPACE.equals(group.getResourceLocationNamespace())
                    && path.equals(group.getResourceLocationPath());
        }

        @Override
        public long rtxremix$id() {
            return group.getId();
        }

        @Override
        public boolean rtxremix$drawn() {
            // Distant Horizons' own clouds give way to the renderer's.
            return group.isActive() && !isOwn("Clouds");
        }

        @Override
        public boolean rtxremix$beyondTerrainOnly() {
            return isOwn("Beacons");
        }

        @Override
        public void rtxremix$forEachBox(LodBoxes.BoxConsumer consumer) {
            // Distant Horizons draws every group offset by its origin, which stays zero for a group
            // of boxes placed in world coordinates.
            DhApiVec3d origin = group.getOriginBlockPos();
            ox = origin.x;
            oy = origin.y;
            oz = origin.z;
            this.consumer = consumer;
            // Its forEach holds the list's lock; another thread of Distant Horizons refills the beacons' group.
            group.forEach(this);
            this.consumer = null;
        }

        @Override
        public void accept(DhApiRenderableBox box) {
            consumer.box(box.minPos.x + ox, box.minPos.y + oy, box.minPos.z + oz,
                    box.maxPos.x + ox, box.maxPos.y + oy, box.maxPos.z + oz,
                    box.color.getRGB() & 0xFFFFFF, box.material == EDhApiBlockMaterial.ILLUMINATED.index);
        }
    }
}
