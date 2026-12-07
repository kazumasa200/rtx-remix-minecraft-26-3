/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.lod.dh;

import com.nvidia.rtxremix.minecraft.lod.LodSection;
import com.nvidia.rtxremix.minecraft.util.DirectBufferPool;
import com.seibel.distanthorizons.api.interfaces.render.renderDef.objects.IDhApiTerrainBufferContainer;
import com.seibel.distanthorizons.api.interfaces.render.renderDef.objects.IDhApiVertexBufferWrapper;
import com.seibel.distanthorizons.api.objects.math.DhApiVec3i;
import com.seibel.distanthorizons.api.objects.util.IDhApiReadOnlyList;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Turns the sections Distant Horizons draws into {@link LodSection}s. Each frame it hands the
 * terrain renderer every section it shows that has its buffers uploaded; the render definition
 * binds a frustum that culls nothing, so that is every section it has chosen, behind the camera
 * too. A section's buffers are uploaded once into a new container, so a container stands for one
 * build of one section: it becomes a {@link LodSection} when first drawn, its geometry copied out
 * of its buffers, is shown while it is drawn and hidden while it is not, and closes when its
 * buffers close. A container with no buffers holds nothing to draw and is passed over.
 *
 * <p>{@link #frame} runs on the render thread; buffers close on any thread.
 */
final class DhTerrainFeed {

    /** One container Distant Horizons has drawn, and the section standing for it. */
    static final class Tracked {
        final IDhApiTerrainBufferContainer container;
        final LodSection section;
        private final AtomicInteger openBuffers = new AtomicInteger();
        private final ConcurrentLinkedQueue<Tracked> closings;
        boolean drawn;
        int seen;
        int liveIndex = -1;

        Tracked(IDhApiTerrainBufferContainer container, LodSection section, ConcurrentLinkedQueue<Tracked> closings) {
            this.container = container;
            this.section = section;
            this.closings = closings;
        }

        /** Any thread: the last buffer to close closes the section. */
        void bufferClosed() {
            if (openBuffers.decrementAndGet() == 0) closings.add(this);
        }
    }

    private final Map<IDhApiTerrainBufferContainer, Tracked> tracked = new IdentityHashMap<>();
    private final List<Tracked> live = new ArrayList<>();
    private final ConcurrentLinkedQueue<Tracked> closings = new ConcurrentLinkedQueue<>();
    private final List<ByteBuffer> opaque = new ArrayList<>();
    private final List<ByteBuffer> transparent = new ArrayList<>();
    private int frame;

    /** Render thread. The sections Distant Horizons draws this frame. */
    void frame(IDhApiReadOnlyList<? extends IDhApiTerrainBufferContainer> containers) {
        closeFinished();
        frame++;
        for (int i = 0, n = containers.size(); i < n; i++) {
            IDhApiTerrainBufferContainer container = containers.get(i);
            Tracked entry = tracked.get(container);
            if (entry == null) {
                entry = track(container);
                if (entry == null) continue;
            }
            entry.seen = frame;
            if (!entry.drawn) {
                entry.drawn = true;
                entry.section.publishEnabled(true);
            }
        }
        for (int i = 0; i < live.size(); i++) {
            Tracked entry = live.get(i);
            if (entry.drawn && entry.seen != frame) {
                entry.drawn = false;
                entry.section.publishEnabled(false);
            }
        }
    }

    /** Render thread. Forgets every section; Distant Horizons rebuilds them when drawn again. */
    void clear() {
        for (int i = 0; i < live.size(); i++) {
            Tracked entry = live.get(i);
            entry.section.publishClosed();
            // Its buffers may still close later; a forgotten entry ignores that.
            entry.liveIndex = -1;
        }
        live.clear();
        tracked.clear();
        closings.clear();
    }

    /** How many sections are tracked, for tests. */
    int liveCount() {
        return live.size();
    }

    private void closeFinished() {
        Tracked entry;
        while ((entry = closings.poll()) != null) {
            if (entry.liveIndex < 0) continue;
            entry.section.publishClosed();
            tracked.remove(entry.container);
            Tracked last = live.remove(live.size() - 1);
            if (last != entry) {
                live.set(entry.liveIndex, last);
                last.liveIndex = entry.liveIndex;
            }
            entry.liveIndex = -1;
        }
    }

    private Tracked track(IDhApiTerrainBufferContainer container) {
        opaque.clear();
        transparent.clear();
        IDhApiVertexBufferWrapper[] opaqueBuffers = container.getVboOpaqueWrappers();
        IDhApiVertexBufferWrapper[] transparentBuffers = container.getVboTransparentWrappers();
        // Block models drawn without ambient occlusion are as opaque as the rest.
        IDhApiVertexBufferWrapper[] plainBuffers = container.getVboWithoutSsaoWrappers();
        take(opaqueBuffers, opaque);
        take(plainBuffers, opaque);
        take(transparentBuffers, transparent);
        if (opaque.isEmpty() && transparent.isEmpty()) return null;

        DhApiVec3i corner = container.getMinCornerBlockPos();
        LodSection section = new LodSection(corner.x, corner.y, corner.z, 64 << container.getDetailLevel());
        section.publishGeometry(opaque, transparent);
        release(opaque);
        release(transparent);

        Tracked entry = new Tracked(container, section, closings);
        entry.liveIndex = live.size();
        live.add(entry);
        tracked.put(container, entry);
        // Counted in full before any is owned, so one closed already cannot close the rest.
        entry.openBuffers.set(captured(opaqueBuffers) + captured(plainBuffers) + captured(transparentBuffers));
        own(opaqueBuffers, entry);
        own(plainBuffers, entry);
        own(transparentBuffers, entry);
        return entry;
    }

    private static int captured(IDhApiVertexBufferWrapper[] buffers) {
        int n = 0;
        if (buffers != null) {
            for (IDhApiVertexBufferWrapper buffer : buffers) {
                if (buffer instanceof CapturedVertexBuffer) n++;
            }
        }
        return n;
    }

    private static void take(IDhApiVertexBufferWrapper[] buffers, List<ByteBuffer> out) {
        if (buffers == null) return;
        for (IDhApiVertexBufferWrapper buffer : buffers) {
            if (buffer instanceof CapturedVertexBuffer captured) {
                ByteBuffer data = captured.take();
                if (data != null) out.add(data);
            }
        }
    }

    private static void release(List<ByteBuffer> buffers) {
        for (int i = 0; i < buffers.size(); i++) DirectBufferPool.release(buffers.get(i));
        buffers.clear();
    }

    /** Ties the container's buffers to its section; one that closed already counts closed at once. */
    private static void own(IDhApiVertexBufferWrapper[] buffers, Tracked entry) {
        if (buffers == null) return;
        for (IDhApiVertexBufferWrapper buffer : buffers) {
            if (buffer instanceof CapturedVertexBuffer captured && !captured.own(entry)) entry.bufferClosed();
        }
    }
}
