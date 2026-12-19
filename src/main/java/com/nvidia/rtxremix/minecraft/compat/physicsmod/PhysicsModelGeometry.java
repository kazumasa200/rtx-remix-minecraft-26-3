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
 * vertices of {@code stride} bytes with 32-bit triangle indices. {@code faceNormals} holds each
 * quad's plane normal ({@link #faceNormals}).
 */
record PhysicsModelGeometry(float[] positions, int[] colors, float[] uvs, float[] normals, int[] quads,
                            float[] faceNormals) {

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
        int[] quads = quads(triangles, count);
        return new PhysicsModelGeometry(positions, colors, uvs, normals, quads, faceNormals(positions, normals, quads));
    }

    /**
     * The unit normal of each quad's plane, three floats a quad, facing as the sum of
     * Physics Mod's normals at its corners does, as terrain gives a block's quads: Physics Mod
     * gives a block model's quad its face direction, which a rotated element, a cross plant's,
     * does not follow. NaN where the quad has no area or its two triangles, which
     * {@link #quads} pairs by shared corners alone, do not lie in one plane.
     */
    static float[] faceNormals(float[] positions, float[] normals, int[] quads) {
        float[] out = new float[quads.length / 4 * 3];
        for (int q = 0; q + 3 < quads.length; q += 4) {
            int a = quads[q] * 3, b = quads[q + 1] * 3, c = quads[q + 2] * 3, e = quads[q + 3] * 3;
            float[] first = cross(positions, a, b, c);
            float[] second = cross(positions, a, c, e);
            float firstLength = length(first), secondLength = length(second);
            int at = q / 4 * 3;
            boolean planar = firstLength > 1.0e-6f && (secondLength <= 1.0e-6f
                    || (first[0] * second[0] + first[1] * second[1] + first[2] * second[2])
                            / (firstLength * secondLength) >= 0.99f);
            if (!planar) {
                out[at] = out[at + 1] = out[at + 2] = Float.NaN;
                continue;
            }
            float facing = 0.0f;
            for (int k = 0; k < 4; k++) {
                int n = quads[q + k] * 3;
                facing += first[0] * normals[n] + first[1] * normals[n + 1] + first[2] * normals[n + 2];
            }
            float scale = (facing < 0.0f ? -1.0f : 1.0f) / firstLength;
            out[at] = first[0] * scale;
            out[at + 1] = first[1] * scale;
            out[at + 2] = first[2] * scale;
        }
        return out;
    }

    private static float[] cross(float[] p, int a, int b, int c) {
        float e1x = p[b] - p[a], e1y = p[b + 1] - p[a + 1], e1z = p[b + 2] - p[a + 2];
        float e2x = p[c] - p[a], e2y = p[c + 1] - p[a + 1], e2z = p[c + 2] - p[a + 2];
        return new float[] {e1y * e2z - e1z * e2y, e1z * e2x - e1x * e2z, e1x * e2y - e1y * e2x};
    }

    private static float length(float[] v) {
        return (float) Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]);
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

    /**
     * Writes the model. With {@code planeNormals} each quad takes the normal of its own plane
     * where it has one ({@link #faceNormals}): Physics Mod's swinging grass was lit 45 degrees
     * off the grass around it.
     */
    void write(VertexConsumer out, Matrix4f pose, @Nullable Matrix4f uvMatrix,
               float red, float green, float blue, boolean planeNormals) {
        for (int q = 0; q + 3 < quads.length; q += 4) {
            int at = q / 4 * 3;
            boolean own = planeNormals && !Float.isNaN(faceNormals[at]);
            for (int k = 0; k < 4; k++) {
                int i = quads[q + k];
                writeVertex(out, pose, uvMatrix, red, green, blue, i,
                        own ? faceNormals[at] : normals[i * 3],
                        own ? faceNormals[at + 1] : normals[i * 3 + 1],
                        own ? faceNormals[at + 2] : normals[i * 3 + 2]);
            }
        }
    }

    private void writeVertex(VertexConsumer out, Matrix4f pose, @Nullable Matrix4f uvMatrix,
                             float red, float green, float blue, int i, float nx, float ny, float nz) {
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
                .setNormal(nx, ny, nz);
    }
}
