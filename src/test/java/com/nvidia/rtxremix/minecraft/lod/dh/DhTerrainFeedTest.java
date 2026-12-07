/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.lod.dh;

import com.seibel.distanthorizons.api.interfaces.render.renderDef.objects.IDhApiTerrainBufferContainer;
import com.seibel.distanthorizons.api.interfaces.render.renderDef.objects.IDhApiTerrainContainerUniformBufferWrapper;
import com.seibel.distanthorizons.api.interfaces.render.renderDef.objects.IDhApiVertexBufferWrapper;
import com.seibel.distanthorizons.api.objects.math.DhApiVec3i;
import com.seibel.distanthorizons.api.objects.util.IDhApiReadOnlyList;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class DhTerrainFeedTest {

    private final DhTerrainFeed feed = new DhTerrainFeed();

    private record Container(IDhApiVertexBufferWrapper[] opaque, IDhApiVertexBufferWrapper[] transparent,
                             IDhApiVertexBufferWrapper[] plain) implements IDhApiTerrainBufferContainer {
        @Override public IDhApiVertexBufferWrapper[] getVboOpaqueWrappers() { return opaque; }
        @Override public IDhApiVertexBufferWrapper[] getVboTransparentWrappers() { return transparent; }
        @Override public IDhApiVertexBufferWrapper[] getVboWithoutSsaoWrappers() { return plain; }
        @Override public IDhApiTerrainContainerUniformBufferWrapper getUniformContainer() { return null; }
        @Override public byte getDetailLevel() { return 0; }
        @Override public int getLodPosX() { return 0; }
        @Override public int getLodPosZ() { return 0; }
        @Override public DhApiVec3i getMinCornerBlockPos() { return new DhApiVec3i(64, -64, 128); }
    }

    private static IDhApiReadOnlyList<IDhApiTerrainBufferContainer> list(IDhApiTerrainBufferContainer... containers) {
        List<IDhApiTerrainBufferContainer> backing = List.of(containers);
        return new IDhApiReadOnlyList<>() {
            @Override public IDhApiTerrainBufferContainer get(int index) { return backing.get(index); }
            @Override public int size() { return backing.size(); }
        };
    }

    private static CapturedVertexBuffer uploaded(int quads) {
        CapturedVertexBuffer buffer = new CapturedVertexBuffer();
        buffer.uploadVertexBuffer(ByteBuffer.allocate(quads * 96), quads * 4);
        return buffer;
    }

    private static Container section(CapturedVertexBuffer... opaque) {
        return new Container(opaque, new IDhApiVertexBufferWrapper[0], new IDhApiVertexBufferWrapper[0]);
    }

    @Test
    void aSectionIsTrackedFromItsFirstDrawUntilItsBuffersClose() {
        CapturedVertexBuffer a = uploaded(2);
        CapturedVertexBuffer b = uploaded(1);
        Container container = section(a, b);

        feed.frame(list(container));
        assertEquals(1, feed.liveCount());
        assertNull(a.take(), "its bytes were taken into the section's geometry");

        // Hidden, not gone: it may be drawn again without a new upload.
        feed.frame(list());
        assertEquals(1, feed.liveCount());

        a.close();
        feed.frame(list());
        assertEquals(1, feed.liveCount(), "one buffer still open");
        b.close();
        feed.frame(list());
        assertEquals(0, feed.liveCount());
    }

    @Test
    void aSectionWithoutBuffersIsPassedOver() {
        feed.frame(list(section()));
        assertEquals(0, feed.liveCount());
    }

    @Test
    void aBufferClosedBeforeTheFirstDrawStillLetsTheSectionClose() {
        CapturedVertexBuffer open = uploaded(1);
        CapturedVertexBuffer closed = uploaded(1);
        Container container = new Container(new IDhApiVertexBufferWrapper[] {open},
                new IDhApiVertexBufferWrapper[0], new IDhApiVertexBufferWrapper[] {closed});
        closed.close();

        feed.frame(list(container));
        assertEquals(1, feed.liveCount());
        open.close();
        feed.frame(list());
        assertEquals(0, feed.liveCount());
    }

    @Test
    void aNewBuildOfASectionIsANewSection() {
        Container first = section(uploaded(1));
        Container rebuilt = section(uploaded(1));
        feed.frame(list(first));
        feed.frame(list(rebuilt));
        assertEquals(2, feed.liveCount(), "the old build lingers hidden until it closes");
        for (IDhApiVertexBufferWrapper buffer : first.opaque()) buffer.close();
        feed.frame(list(rebuilt));
        assertEquals(1, feed.liveCount());
    }

    @Test
    void clearingForgetsEverySectionAndIgnoresLaterCloses() {
        CapturedVertexBuffer buffer = uploaded(1);
        feed.frame(list(section(buffer)));
        feed.clear();
        assertEquals(0, feed.liveCount());
        buffer.close();
        feed.frame(list());
        assertEquals(0, feed.liveCount());
    }
}
