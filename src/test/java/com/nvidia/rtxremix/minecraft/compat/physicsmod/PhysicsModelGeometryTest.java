/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.compat.physicsmod;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PhysicsModelGeometryTest {
    private static final int STRIDE = 28;

    @Test
    void aFaceSplitInTwoIsOneQuadWhicheverWayItsTrianglesAreListed() {
        for (int[] split : new int[][] {{0, 1, 2, 0, 2, 3}, {0, 1, 2, 2, 3, 0}, {0, 1, 2, 3, 0, 2}}) {
            int[] quads = PhysicsModelGeometry.quads(split, 4);
            assertEquals(4, quads.length, java.util.Arrays.toString(split));
            assertEquals(triangles(split), triangles(drawn(quads)), java.util.Arrays.toString(split));
        }
    }

    @Test
    void aPairThatIsNotOneFaceDrawsItsOwnTwoTriangles() {
        // Two faces of a fractured piece meeting at an angle along a shared edge.
        int[] fold = {0, 1, 2, 2, 1, 3};
        assertEquals(triangles(fold), triangles(drawn(PhysicsModelGeometry.quads(fold, 4))));
    }

    @Test
    void anyOtherTriangleRepeatsItsThirdCorner() {
        assertArrayEquals(new int[] {0, 1, 2, 2, 0, 1, 3, 3},
                PhysicsModelGeometry.quads(new int[] {0, 1, 2, 0, 1, 3}, 4));
        assertArrayEquals(new int[] {0, 1, 2, 2},
                PhysicsModelGeometry.quads(new int[] {0, 1, 2}, 3));
    }

    @Test
    void aTriangleNamingAMissingVertexIsLeftOut() {
        assertArrayEquals(new int[] {0, 1, 2, 2},
                PhysicsModelGeometry.quads(new int[] {0, 1, 2, 0, 1, 9}, 3));
    }

    /** The triangles the capture draws for these quads: each split along its first-to-third diagonal. */
    private static int[] drawn(int[] quads) {
        int[] out = new int[quads.length / 4 * 6];
        for (int q = 0, o = 0; q < quads.length; q += 4) {
            int[] tris = {quads[q], quads[q + 1], quads[q + 2], quads[q], quads[q + 2], quads[q + 3]};
            System.arraycopy(tris, 0, out, o, 6);
            o += 6;
        }
        return out;
    }

    /** Non-degenerate triangles as rotation-independent keys, so winding counts and start corner does not. */
    private static java.util.Set<java.util.List<Integer>> triangles(int[] list) {
        java.util.Set<java.util.List<Integer>> set = new java.util.HashSet<>();
        for (int i = 0; i + 2 < list.length; i += 3) {
            int a = list[i], b = list[i + 1], c = list[i + 2];
            if (a == b || b == c || c == a) continue;
            int min = Math.min(a, Math.min(b, c));
            set.add(min == a ? java.util.List.of(a, b, c) : min == b ? java.util.List.of(b, c, a) : java.util.List.of(c, a, b));
        }
        return set;
    }

    @Test
    void colourBytesInRgbaOrderBecomeArgb() {
        assertEquals(0x44112233, PhysicsModelGeometry.argb(0x44332211));
        assertEquals(0xFFFFFFFF, PhysicsModelGeometry.argb(-1));
    }

    @Test
    void readsThePackedVerticesAndIndices() {
        ByteBuffer vertices = ByteBuffer.allocateDirect(2 * STRIDE).order(ByteOrder.nativeOrder());
        putVertex(vertices, 0, 1.5f, -2.0f, 3.25f, 0xFF332211, 0.25f, 0.75f, 0, 127, 0);
        putVertex(vertices, 1, 0.0f, 0.0f, 1.0f, 0x80000000, 1.0f, 0.0f, -127, 0, 0);
        ByteBuffer indices = ByteBuffer.allocateDirect(3 * 4).order(ByteOrder.nativeOrder());
        indices.putInt(0, 0).putInt(4, 1).putInt(8, 1);

        PhysicsModelGeometry geometry = PhysicsModelGeometry.read(vertices, indices, 3, STRIDE);

        assertArrayEquals(new float[] {1.5f, -2.0f, 3.25f, 0.0f, 0.0f, 1.0f}, geometry.positions());
        assertArrayEquals(new int[] {0xFF112233, 0x80000000}, geometry.colors());
        assertArrayEquals(new float[] {0.25f, 0.75f, 1.0f, 0.0f}, geometry.uvs());
        assertArrayEquals(new float[] {0.0f, 1.0f, 0.0f, -1.0f, 0.0f, 0.0f}, geometry.normals());
        assertArrayEquals(new int[] {0, 1, 1, 1}, geometry.quads());
    }

    /** As Physics Mod's {@code Model.createModelMemorySegment} packs a vertex. */
    private static void putVertex(ByteBuffer buffer, int index, float x, float y, float z, int rgba,
                                  float u, float v, int nx, int ny, int nz) {
        int at = index * STRIDE;
        buffer.putFloat(at, x).putFloat(at + 4, y).putFloat(at + 8, z)
                .putInt(at + 12, rgba)
                .putFloat(at + 16, u).putFloat(at + 20, v)
                .putInt(at + 24, nx & 0xFF | (ny & 0xFF) << 8 | (nz & 0xFF) << 16);
    }
}
