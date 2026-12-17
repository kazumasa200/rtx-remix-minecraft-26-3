/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.terrain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.nvidia.rtxremix.minecraft.asset.RemixLight;
import com.nvidia.rtxremix.minecraft.light.LightPower;
import org.junit.jupiter.api.Test;

class TerrainLightTest {

    private static final int WHOLE = TerrainLight.FADE_LEVELS;
    /** A light cull distance far past every light here. */
    private static final double NO_CULL = 1.0e6;

    @Test
    void aLightIsIdleOnceItHasGoneUndrawnForLongerThanTheWait() {
        TerrainLight light = new TerrainLight(new RemixLight(null, null));
        light.place(0f, 0f, 0f, 1f);
        assertTrue(light.idleFor(0L, 240L), "never drawn");

        assertEquals(WHOLE, light.drawLevel(0, 0, 0, 1.0e-9f, NO_CULL, 100L));
        assertFalse(light.idleFor(100L, 240L));
        assertFalse(light.idleFor(340L, 240L));
        assertTrue(light.idleFor(341L, 240L));
    }

    private static TerrainLight torchAtOrigin() {
        TerrainLight torch = new TerrainLight(new RemixLight(null, null));
        torch.place(0f, 0f, 0f, LightPower.torchReference());
        return torch;
    }

    @Test
    void aTorchFadesOutOverTheLastFifthOfItsReach() {
        float threshold = TerrainLight.thresholdFor(48);
        // Whole out to 48 / sqrt(1.5) = 39.2 blocks.
        assertEquals(WHOLE, torchAtOrigin().drawLevel(39, 0, 0, threshold, NO_CULL, 1));
        int previous = WHOLE;
        // Then it dims step by step, never brightening, and is out at the reach.
        for (int distance = 40; distance <= 47; distance++) {
            int level = torchAtOrigin().drawLevel(distance, 0, 0, threshold, NO_CULL, 1);
            assertTrue(level <= previous, "at " + distance);
            previous = level;
        }
        assertTrue(previous > 0 && previous < WHOLE / 2, "nearly out just inside the reach");
        assertEquals(0, torchAtOrigin().drawLevel(48.5, 0, 0, threshold, NO_CULL, 1));
    }

    @Test
    void aDrawnLightKeepsItsStepUntilTheFadeMovesMostOfAStepPastIt() {
        float threshold = TerrainLight.thresholdFor(48);
        TerrainLight torch = torchAtOrigin();
        int first = torch.drawLevel(43, 0, 0, threshold, NO_CULL, 1);
        torch.builtAt(first);
        assertTrue(first > 0 && first < WHOLE);
        assertEquals(first, torch.drawLevel(43.2, 0, 0, threshold, NO_CULL, 2), "a small move keeps the step");
        assertTrue(torch.drawnInFrame(2));
        assertTrue(torch.drawLevel(46, 0, 0, threshold, NO_CULL, 3) < first, "a larger one takes the next");
    }

    @Test
    void lightsFadeOutBeforeTheLightCullDistance() {
        float threshold = TerrainLight.thresholdFor(256);
        double cull = 128.0;
        assertEquals(WHOLE, torchAtOrigin().drawLevel(100, 0, 0, threshold, cull, 1));
        int nearEdge = torchAtOrigin().drawLevel(0, 0, 120, threshold, cull, 1);
        assertTrue(nearEdge > 0 && nearEdge < WHOLE, "the last blocks before the edge dim it");
        assertEquals(0, torchAtOrigin().drawLevel(129, 0, 0, threshold, cull, 1), "past it, out");
        assertEquals(0, torchAtOrigin().drawLevel(-130, 0, 30, threshold, cull, 1), "on either axis");
    }

    @Test
    void brighterLightsReachFurther() {
        float threshold = TerrainLight.thresholdFor(48);
        TerrainLight lightBlock = new TerrainLight(new RemixLight(null, null));
        // 3.17x a torch: reach 48 * sqrt(3.17) = 85 blocks, whole out to 85 / sqrt(1.5) = 70.
        lightBlock.place(0f, 0f, 0f, LightPower.torchReference() * 3.17f);
        assertEquals(WHOLE, lightBlock.drawLevel(69, 0, 0, threshold, NO_CULL, 1));
        assertTrue(lightBlock.drawLevel(80, 0, 0, threshold, NO_CULL, 1) > 0);
        assertEquals(0, lightBlock.drawLevel(86, 0, 0, threshold, NO_CULL, 1));
    }

    @Test
    void aLightAtTheCameraIsWeightedAsIfOneBlockAway() {
        TerrainLight candle = new TerrainLight(new RemixLight(null, null));
        float power = 3.3f;
        candle.place(0f, 0f, 0f, power);
        float weightAtOneBlock = (float) (power / (4.0 * Math.PI));
        // The distance floor keeps a light at the camera finite: whole where its one-block weight
        // clears the band, out where it does not reach the threshold.
        assertEquals(WHOLE, candle.drawLevel(0, 0, 0, weightAtOneBlock / 1.6f, NO_CULL, 1));
        assertEquals(0, candle.drawLevel(0, 0, 0, weightAtOneBlock * 1.01f, NO_CULL, 2));
    }
}
