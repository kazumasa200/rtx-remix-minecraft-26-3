/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.particle;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Field;
import net.minecraft.client.particle.FlameParticle;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.SplashParticle;
import net.minecraft.client.particle.WaterDropParticle;
import org.junit.jupiter.api.Test;
import sun.misc.Unsafe;

class WaterDropTest {

    @Test
    void splashesAreDropsAndOtherParticlesAreNot() throws ReflectiveOperationException {
        assertTrue(RemixParticleRenderer.isWaterDrop(allocate(WaterDropParticle.class)));
        assertTrue(RemixParticleRenderer.isWaterDrop(allocate(SplashParticle.class)));
        assertFalse(RemixParticleRenderer.isWaterDrop(allocate(FlameParticle.class)));
    }

    /** A particle's constructors need a level, which the rule never reads. */
    private static Particle allocate(Class<? extends Particle> type) throws ReflectiveOperationException {
        Field unsafe = Unsafe.class.getDeclaredField("theUnsafe");
        unsafe.setAccessible(true);
        return (Particle) ((Unsafe) unsafe.get(null)).allocateInstance(type);
    }
}
