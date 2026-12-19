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

    @Test
    void aBlockQuadTakesItsOwnPlanesNormalFacingAsPhysicsModsDoes() {
        // A cross plant's quad runs corner to corner, while Physics Mod gives it the face
        // direction north.
        float[] positions = {0, 0, 0, 1, 0, 1, 1, 1, 1, 0, 1, 0};
        float[] north = {0, 0, -1, 0, 0, -1, 0, 0, -1, 0, 0, -1};
        int[] quads = {0, 1, 2, 3};
        PhysicsModelGeometry geometry = new PhysicsModelGeometry(positions, new int[] {-1, -1, -1, -1},
                new float[8], north, quads, PhysicsModelGeometry.faceNormals(positions, north, quads));
        float h = (float) Math.sqrt(0.5);

        float[] own = normalsWritten(geometry, true);
        for (int v = 0; v < 4; v++) {
            assertEquals(h, own[v * 3], 1e-5f);
            assertEquals(0.0f, own[v * 3 + 1], 1e-5f);
            assertEquals(-h, own[v * 3 + 2], 1e-5f);
        }
        assertArrayEquals(north, normalsWritten(geometry, false), 1e-6f);
    }

    @Test
    void aPairOfTrianglesAcrossAnEdgeKeepsPhysicsModsNormals() {
        // Two triangles that share corners but fold along their diagonal, as a broken piece's
        // faces may: no one plane, so Physics Mod's own normals stand.
        float[] positions = {0, 0, 0, 1, 0, 0, 1, 1, 0, 0, 1, 1};
        float[] own = {0, 0, 1, 0, 0, 1, 0, 0, 1, 0, 0, 1};
        int[] quads = {0, 1, 2, 3};
        float[] face = PhysicsModelGeometry.faceNormals(positions, own, quads);
        assertTrue(Float.isNaN(face[0]));
        PhysicsModelGeometry geometry = new PhysicsModelGeometry(positions, new int[] {-1, -1, -1, -1},
                new float[8], own, quads, face);
        assertArrayEquals(own, normalsWritten(geometry, true), 1e-6f);
    }

    private static float[] normalsWritten(PhysicsModelGeometry geometry, boolean faceNormals) {
        float[] out = new float[geometry.quads().length * 3];
        int[] at = {0};
        geometry.write(new com.mojang.blaze3d.vertex.VertexConsumer() {
            @Override public com.mojang.blaze3d.vertex.VertexConsumer addVertex(float x, float y, float z) { return this; }
            @Override public com.mojang.blaze3d.vertex.VertexConsumer setColor(int r, int g, int b, int a) { return this; }
            @Override public com.mojang.blaze3d.vertex.VertexConsumer setColor(int argb) { return this; }
            @Override public com.mojang.blaze3d.vertex.VertexConsumer setUv(float u, float v) { return this; }
            @Override public com.mojang.blaze3d.vertex.VertexConsumer setUv1(int u, int v) { return this; }
            @Override public com.mojang.blaze3d.vertex.VertexConsumer setUv2(int u, int v) { return this; }
            @Override public com.mojang.blaze3d.vertex.VertexConsumer setUv3(float u, float v) { return this; }
            @Override public com.mojang.blaze3d.vertex.VertexConsumer setLineWidth(float width) { return this; }
            @Override public com.mojang.blaze3d.vertex.VertexConsumer setNormal(float x, float y, float z) {
                out[at[0]++] = x; out[at[0]++] = y; out[at[0]++] = z;
                return this;
            }
        }, new org.joml.Matrix4f(), null, 1, 1, 1, faceNormals);
        return out;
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
