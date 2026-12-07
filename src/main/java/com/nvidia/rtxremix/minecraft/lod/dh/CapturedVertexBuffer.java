/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.lod.dh;

import com.nvidia.rtxremix.minecraft.util.DirectBufferPool;
import com.seibel.distanthorizons.api.interfaces.render.renderDef.objects.IDhApiVertexBufferWrapper;

import java.nio.ByteBuffer;

/**
 * One of Distant Horizons' vertex buffers, kept in memory instead of on the GPU. It uploads each
 * buffer once, on the render thread, from a pooled buffer it reuses afterwards, so the bytes are
 * copied. {@link DhTerrainFeed} takes them when the section is first drawn; the section's close
 * closes the buffer, on whatever thread closes the section.
 */
final class CapturedVertexBuffer implements IDhApiVertexBufferWrapper {

    /** Guarded by this. */
    private ByteBuffer data;
    private int vertexCount;
    /** Guarded by this. */
    private DhTerrainFeed.Tracked owner;
    /** Guarded by this. */
    private boolean closed;

    @Override
    public synchronized void uploadVertexBuffer(ByteBuffer vertices, int vertexCount) {
        if (closed) return;
        DirectBufferPool.release(data);
        int bytes = vertices.remaining();
        ByteBuffer copy = DirectBufferPool.acquire(Math.max(bytes, 1));
        copy.put(0, vertices, vertices.position(), bytes).limit(bytes);
        data = copy;
        this.vertexCount = vertexCount;
    }

    @Override
    public void uploadIndexBuffer(ByteBuffer indices, int vertexCount) {
        // Quads are rebuilt from their corners; the indices only pair them into triangles.
    }

    @Override
    public synchronized int getVertexCount() {
        return vertexCount;
    }

    /** Render thread. The uploaded bytes, which the caller now owns; null once taken or closed. */
    synchronized ByteBuffer take() {
        ByteBuffer taken = data;
        data = null;
        return taken;
    }

    /**
     * Render thread. Names the section this buffer belongs to; returns false when the buffer has
     * closed already, so the owner counts it closed at once.
     */
    synchronized boolean own(DhTerrainFeed.Tracked tracked) {
        if (closed) return false;
        owner = tracked;
        return true;
    }

    @Override
    public void close() {
        DhTerrainFeed.Tracked notify;
        synchronized (this) {
            if (closed) return;
            closed = true;
            DirectBufferPool.release(data);
            data = null;
            notify = owner;
            owner = null;
        }
        if (notify != null) notify.bufferClosed();
    }
}
