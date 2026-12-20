/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.particle;

import net.minecraft.client.Camera;
import net.minecraft.world.phys.Vec3;

/**
 * Keeps, on each single-quad particle, the quad it handed vanilla's render state as it was
 * extracted, so {@link RemixParticleRenderer} draws what the particle drew.
 *
 * <p>A particle chooses its own facing, roll, size, sprite and colour in {@code extract}, and
 * a mod's particle may override any of them: Physics Mod's rain faces along its fall. A
 * camera-facing billboard rebuilt from the particle's fields drew such a particle turned on
 * its side. Vanilla extracts only the particles inside the frustum; the others keep no quad
 * for the frame and are drawn as that billboard.
 *
 * <p>Render thread only, while vanilla extracts the single-quad group. The particle worker
 * reads what the last extraction left after it, before the next one starts.
 */
public final class ParticleQuadCapture {

    /** One particle's quad as vanilla's render state takes it: camera-relative, square. */
    public static final class Quad {
        int generation = -1;
        public float x, y, z;
        public float qx, qy, qz, qw;
        public float scale;
        public float u0, u1, v0, v1;
        public int color;
    }

    private static boolean capturing;
    private static RemixParticleStateAccess current;
    private static int generation;
    private static double cameraX, cameraY, cameraZ;

    private ParticleQuadCapture() {}

    /** Starts the single-quad group's extraction for this frame. */
    public static void beginGroup(Camera camera) {
        Vec3 position = camera.position();
        beginGroup(position.x, position.y, position.z);
    }

    static void beginGroup(double x, double y, double z) {
        cameraX = x;
        cameraY = y;
        cameraZ = z;
        generation++;
        capturing = true;
    }

    public static void endGroup() {
        capturing = false;
        current = null;
    }

    /** Names the particle whose {@code extract} runs next, while the group is being captured. */
    public static void beginParticle(Object particle) {
        current = capturing && particle instanceof RemixParticleStateAccess access ? access : null;
    }

    public static void endParticle() {
        current = null;
    }

    /**
     * Keeps a quad the current particle adds to the render state. Its first quad of the frame
     * is the one kept; a particle that adds more is drawn by its first.
     */
    public static void add(float x, float y, float z, float qx, float qy, float qz, float qw,
                           float scale, float u0, float u1, float v0, float v1, int color) {
        RemixParticleStateAccess access = current;
        if (access == null) return;
        Quad quad = access.rtxremix$getCapturedQuad();
        if (quad == null) {
            quad = new Quad();
            access.rtxremix$setCapturedQuad(quad);
        } else if (quad.generation == generation) {
            return;
        }
        quad.generation = generation;
        quad.x = x;
        quad.y = y;
        quad.z = z;
        quad.qx = qx;
        quad.qy = qy;
        quad.qz = qz;
        quad.qw = qw;
        quad.scale = scale;
        quad.u0 = u0;
        quad.u1 = u1;
        quad.v0 = v0;
        quad.v1 = v1;
        quad.color = color;
    }

    /** The quad the particle handed the last extraction, or null when it handed none. */
    public static Quad latest(Object particle) {
        Quad quad = ((RemixParticleStateAccess) particle).rtxremix$getCapturedQuad();
        return quad != null && quad.generation == generation ? quad : null;
    }

    /** Where the camera stood for the last extraction; a quad's position is relative to it. */
    public static double cameraX() { return cameraX; }
    public static double cameraY() { return cameraY; }
    public static double cameraZ() { return cameraZ; }

    /**
     * Writes a quad's four corners as vanilla's render state builds them, with the same winding,
     * in the billboard's vertex order: (-1,-1), (1,-1), (1,1), (-1,1), each rotated by the quad's
     * quaternion and scaled. {@code out} takes x, y, z per corner, relative to the quad's centre.
     */
    static void corners(float qx, float qy, float qz, float qw, float scale, float[] out) {
        // Columns of the rotation: where the quad's x and y axes point.
        float rx = (1f - 2f * (qy * qy + qz * qz)) * scale;
        float ry = (2f * (qx * qy + qw * qz)) * scale;
        float rz = (2f * (qx * qz - qw * qy)) * scale;
        float ux = (2f * (qx * qy - qw * qz)) * scale;
        float uy = (1f - 2f * (qx * qx + qz * qz)) * scale;
        float uz = (2f * (qy * qz + qw * qx)) * scale;
        out[0] = -rx - ux; out[1] = -ry - uy; out[2] = -rz - uz;
        out[3] = rx - ux;  out[4] = ry - uy;  out[5] = rz - uz;
        out[6] = rx + ux;  out[7] = ry + uy;  out[8] = rz + uz;
        out[9] = -rx + ux; out[10] = -ry + uy; out[11] = -rz + uz;
    }

    /** The quad's normal: away from the side it shows, as the billboard's is. */
    static void normal(float qx, float qy, float qz, float qw, float[] out) {
        out[0] = -(2f * (qx * qz + qw * qy));
        out[1] = -(2f * (qy * qz - qw * qx));
        out[2] = -(1f - 2f * (qx * qx + qy * qy));
    }
}
