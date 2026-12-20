/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.particle;

import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

class ParticleQuadCaptureTest {

    /** A particle as {@code ParticleStateMixin} makes it. */
    private static final class FakeParticle implements RemixParticleStateAccess {
        private ParticleQuadCapture.Quad quad;
        @Override public Object rtxremix$getParticleBucket() { return null; }
        @Override public void rtxremix$setParticleBucket(Object bucket) {}
        @Override public int rtxremix$getParticleSlot() { return -1; }
        @Override public void rtxremix$setParticleSlot(int slot) {}
        @Override public ParticleQuadCapture.Quad rtxremix$getCapturedQuad() { return quad; }
        @Override public void rtxremix$setCapturedQuad(ParticleQuadCapture.Quad quad) { this.quad = quad; }
    }

    @Test
    void cornersAreTheOnesVanillasRenderStateBuilds() {
        // Turned along its fall and rolled, as a mod's rain drop may be: no camera-facing basis.
        Quaternionf rotation = new Quaternionf().rotateY(0.7f).rotateX(-1.2f).rotateZ(0.4f);
        float scale = 0.3f;
        float[] corners = new float[12];
        ParticleQuadCapture.corners(rotation.x, rotation.y, rotation.z, rotation.w, scale, corners);
        float[][] unit = {{-1, -1}, {1, -1}, {1, 1}, {-1, 1}};
        for (int i = 0; i < 4; i++) {
            // QuadParticleRenderState.renderVertex.
            Vector3f expected = new Vector3f(unit[i][0], unit[i][1], 0f).rotate(rotation).mul(scale);
            assertEquals(expected.x, corners[i * 3], 1e-5f, "x of corner " + i);
            assertEquals(expected.y, corners[i * 3 + 1], 1e-5f, "y of corner " + i);
            assertEquals(expected.z, corners[i * 3 + 2], 1e-5f, "z of corner " + i);
        }
    }

    @Test
    void theNormalFacesAwayFromTheSideTheQuadShows() {
        Quaternionf rotation = new Quaternionf().rotateY(-2.1f).rotateX(0.5f);
        float[] normal = new float[3];
        ParticleQuadCapture.normal(rotation.x, rotation.y, rotation.z, rotation.w, normal);
        Vector3f facing = new Vector3f(0f, 0f, 1f).rotate(rotation).negate();
        assertEquals(facing.x, normal[0], 1e-5f);
        assertEquals(facing.y, normal[1], 1e-5f);
        assertEquals(facing.z, normal[2], 1e-5f);
    }

    @Test
    void aParticleKeepsItsFirstQuadOfTheFrameAndOnlyForThatFrame() {
        FakeParticle particle = new FakeParticle();
        ParticleQuadCapture.beginGroup(10.0, 64.0, -5.0);
        ParticleQuadCapture.beginParticle(particle);
        ParticleQuadCapture.add(1f, 2f, 3f, 0f, 0f, 0f, 1f, 0.5f, 0.1f, 0.2f, 0.3f, 0.4f, 0x80FF0000);
        ParticleQuadCapture.add(9f, 9f, 9f, 0f, 0f, 0f, 1f, 9f, 0f, 0f, 0f, 0f, 0);
        ParticleQuadCapture.endParticle();
        ParticleQuadCapture.endGroup();

        ParticleQuadCapture.Quad quad = ParticleQuadCapture.latest(particle);
        assertNotNull(quad);
        assertEquals(1f, quad.x);
        assertEquals(0.5f, quad.scale);
        assertEquals(0x80FF0000, quad.color);
        assertEquals(10.0, ParticleQuadCapture.cameraX());

        // The next extraction leaves it out of the frustum: last frame's quad is not reused.
        ParticleQuadCapture.beginGroup(10.0, 64.0, -5.0);
        ParticleQuadCapture.endGroup();
        assertNull(ParticleQuadCapture.latest(particle));

        // Extracted again, it reuses the same holder.
        ParticleQuadCapture.beginGroup(0.0, 0.0, 0.0);
        ParticleQuadCapture.beginParticle(particle);
        ParticleQuadCapture.add(4f, 5f, 6f, 0f, 0f, 0f, 1f, 1f, 0f, 1f, 0f, 1f, -1);
        ParticleQuadCapture.endParticle();
        ParticleQuadCapture.endGroup();
        assertSame(quad, ParticleQuadCapture.latest(particle));
        assertEquals(4f, quad.x);
    }

    @Test
    void quadsAddedOutsideTheSingleQuadGroupAreNotKept() {
        FakeParticle particle = new FakeParticle();
        ParticleQuadCapture.beginParticle(particle);
        ParticleQuadCapture.add(1f, 2f, 3f, 0f, 0f, 0f, 1f, 1f, 0f, 1f, 0f, 1f, -1);
        ParticleQuadCapture.endParticle();
        assertNull(particle.rtxremix$getCapturedQuad());
    }
}
