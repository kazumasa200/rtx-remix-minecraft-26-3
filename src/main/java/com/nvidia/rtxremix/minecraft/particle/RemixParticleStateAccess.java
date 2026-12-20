/*
 * SPDX-FileCopyrightText: Copyright (c) 2024-2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.particle;

/**
 * Per-particle Remix bookkeeping stored on vanilla's {@code Particle} by
 * {@code ParticleStateMixin}: the bucket a particle was assigned to and its slot
 * within that bucket, so a live particle keeps the same Remix mesh slot between
 * frames, and the quad it last handed vanilla's render state ({@link ParticleQuadCapture}).
 *
 * <p>Written and read by the particle worker during preparation and by the
 * render thread at publication and extraction; a particle is only ever touched by one of
 * them at a time.
 */
public interface RemixParticleStateAccess {
    Object rtxremix$getParticleBucket();
    void rtxremix$setParticleBucket(Object bucket);
    int rtxremix$getParticleSlot();
    void rtxremix$setParticleSlot(int slot);
    /** The quad {@link ParticleQuadCapture} kept, or null before the particle is first extracted. */
    ParticleQuadCapture.Quad rtxremix$getCapturedQuad();
    void rtxremix$setCapturedQuad(ParticleQuadCapture.Quad quad);
}
