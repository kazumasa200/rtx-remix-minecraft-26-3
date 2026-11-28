/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.sky;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class ClocklessSkyTimeTest {

    @Test
    void offAndCycleFixNoHour() {
        assertEquals(-1, ClocklessSkyTime.hour(ClocklessSkyTime.OFF));
        assertEquals(-1, ClocklessSkyTime.hour(ClocklessSkyTime.CYCLE));
        assertEquals(0, ClocklessSkyTime.hour(ClocklessSkyTime.FIRST_HOUR));
        assertEquals(23, ClocklessSkyTime.hour(ClocklessSkyTime.MAX));
    }

    @Test
    void hoursMapOntoTheOverworldClock() {
        // Tick 0 of a Minecraft day is 06:00, noon is 6000 and midnight 18000.
        assertEquals(0L, ClocklessSkyTime.ticksAt(6));
        assertEquals(6000L, ClocklessSkyTime.ticksAt(12));
        assertEquals(18000L, ClocklessSkyTime.ticksAt(0));
        assertEquals(23000L, ClocklessSkyTime.ticksAt(5));
    }

    @Test
    void settingIsClamped() {
        int before = ClocklessSkyTime.get();
        try {
            ClocklessSkyTime.set(99);
            assertEquals(ClocklessSkyTime.MAX, ClocklessSkyTime.get());
            ClocklessSkyTime.set(-4);
            assertEquals(ClocklessSkyTime.OFF, ClocklessSkyTime.get());
        } finally {
            ClocklessSkyTime.set(before);
        }
    }
}
