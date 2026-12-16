/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.compat.physicsmod;

import com.mojang.blaze3d.vertex.VertexConsumer;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import net.minecraft.client.renderer.texture.OverlayTexture;
import org.jspecify.annotations.Nullable;
import org.joml.Matrix4f;

/**
 * One model's mesh as Physics Mod packed it: position, RGBA colour, texture
 * coordinates already mapped into the sprite, and a byte-packed normal, in
 * vertices of {@code stride} bytes with 32-bit triangle indices.
 */
record PhysicsModelGeometry(float[] positions, int[] colors, float[] uvs, float[] normals, int[] quads) {

    static PhysicsModelGeometry read(ByteBuffer vertexData, ByteBuffer indexData, int indexCount, int stride) {
        ByteBuffer vertices = vertexData.duplicate().order(ByteOrder.nativeOrder());
        ByteBuffer indices = indexData.duplicate().order(ByteOrder.nativeOrder());
        int count = vertices.remaining() / stride;
        float[] positions = new float[count * 3];
        int[] colors = new int[count];
        float[] uvs = new float[count * 2];
        float[] normals = new float[count * 3];
        for (int i = 0; i < count; i++) {
            int at = vertices.position() + i * stride;
            positions[i * 3] = vertices.getFloat(at);
            positions[i * 3 + 1] = vertices.getFloat(at + 4);
            positions[i * 3 + 2] = vertices.getFloat(at + 8);
            colors[i] = argb(vertices.getInt(at + 12));
            uvs[i * 2] = vertices.getFloat(at + 16);
            uvs[i * 2 + 1] = vertices.getFloat(at + 20);
            int normal = vertices.getInt(at + 24);
            normals[i * 3] = (byte) normal / 127.0f;
            normals[i * 3 + 1] = (byte) (normal >> 8) / 127.0f;
            normals[i * 3 + 2] = (byte) (normal >> 16) / 127.0f;
        }
        int[] triangles = new int[indexCount];
        for (int i = 0; i < indexCount; i++) {
            triangles[i] = indices.getInt(indices.position() + i * 4);
        }
        return new PhysicsModelGeometry(positions, colors, uvs, normals, quads(triangles, count));
    }

    /** Bytes R, G, B, A, read as a little-endian int, to ARGB. */
    static int argb(int rgba) {
        return (rgba & 0xFF00FF00) | (rgba & 0xFF) << 16 | (rgba >>> 16) & 0xFF;
    }

    /**
     * The capture takes quads, split along the diagonal from their first corner to their
     * third: two triangles in a row that share an edge, as Physics Mod writes every face
     * it splits in two, become one quad with that edge as its diagonal, so it draws the
     * same two triangles, and any other triangle a quad whose last corner repeats its
     * third.
     */
    static int[] quads(int[] triangles, int vertexCount) {
        IntArrayList quads = new IntArrayList(triangles.length);
        int i = 0;
        while (i + 2 < triangles.length) {
            int a = triangles[i];
            int b = triangles[i + 1];
            int c = triangles[i + 2];
            int step = 3;
            int q0 = a, q1 = b, q2 = c, q3 = c;
            if (i + 5 < triangles.length) {
                int[] pair = pairQuad(a, b, c, triangles[i + 3], triangles[i + 4], triangles[i + 5]);
                if (pair != null) {
                    q0 = pair[0];
                    q1 = pair[1];
                    q2 = pair[2];
                    q3 = pair[3];
                    step = 6;
                }
            }
            if (q0 < vertexCount && q1 < vertexCount && q2 < vertexCount && q3 < vertexCount
                    && (q0 | q1 | q2 | q3) >= 0) {
                quads.add(q0);
                quads.add(q1);
                quads.add(q2);
                quads.add(q3);
            }
            i += step;
        }
        return quads.toIntArray();
    }

    /**
     * The quad {@code s1 e s2 o} for triangles {@code o s1 s2} and one that runs along
     * their shared edge the other way, {@code s2 s1 e}; null for any other pair.
     */
    private static int @Nullable [] pairQuad(int a, int b, int c, int x, int y, int z) {
        int[] first = {a, b, c};
        int[] second = {x, y, z};
        for (int k = 0; k < 3; k++) {
            int o = first[k];
            int s1 = first[(k + 1) % 3];
            int s2 = first[(k + 2) % 3];
            for (int m = 0; m < 3; m++) {
                int e = second[(m + 2) % 3];
                if (second[m] == s2 && second[(m + 1) % 3] == s1 && e != o && e != s1 && e != s2) {
                    return new int[] {s1, e, s2, o};
                }
            }
        }
        return null;
    }

    /** {@code LightTexture.FULL_BRIGHT}; the capture reads no light. */
    private static final int FULL_BRIGHT = 0xF000F0;

    void write(VertexConsumer out, Matrix4f pose, @Nullable Matrix4f uvMatrix,
               float red, float green, float blue) {
        for (int i : quads) {
            float u = uvs[i * 2];
            float v = uvs[i * 2 + 1];
            if (uvMatrix != null) {
                // Physics Mod's shader maps a 3D particle's coordinates into its sprite.
                float mapped = uvMatrix.m00() * u + uvMatrix.m10() * v + uvMatrix.m30();
                v = uvMatrix.m01() * u + uvMatrix.m11() * v + uvMatrix.m31();
                u = mapped;
            }
            int color = colors[i];
            out.addVertex(pose, positions[i * 3], positions[i * 3 + 1], positions[i * 3 + 2])
                    .setColor(color & 0xFF000000
                            | (int) (((color >> 16) & 0xFF) * red) << 16
                            | (int) (((color >> 8) & 0xFF) * green) << 8
                            | (int) ((color & 0xFF) * blue))
                    .setUv(u, v)
                    .setOverlay(OverlayTexture.NO_OVERLAY)
                    .setLight(FULL_BRIGHT)
                    .setNormal(normals[i * 3], normals[i * 3 + 1], normals[i * 3 + 2]);
        }
    }
}
