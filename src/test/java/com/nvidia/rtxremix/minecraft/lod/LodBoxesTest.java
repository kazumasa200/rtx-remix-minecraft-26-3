/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.lod;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class LodBoxesTest {

    private final LodBoxes boxes = new LodBoxes();

    /** A group with no boxes; equal to every other, as the LOD mod's empty lists are. */
    private static final class Group implements LodBoxes.Source {
        @Override public long rtxremix$id() { return 1; }
        @Override public boolean rtxremix$drawn() { return true; }
        @Override public boolean rtxremix$beyondTerrainOnly() { return false; }
        @Override public void rtxremix$forEachBox(LodBoxes.BoxConsumer consumer) { }
        @Override public boolean equals(Object other) { return other instanceof Group; }
        @Override public int hashCode() { return 1; }
    }

    @BeforeEach
    void drainEventsOfOtherTests() {
        boxes.applyEvents();
    }

    @Test
    void aGroupCountsFromItsOpeningToItsClosing() {
        Group beacons = new Group();
        LodBoxes.opened(beacons);
        boxes.applyEvents();
        assertEquals(1, boxes.liveCount());

        LodBoxes.closed(beacons);
        boxes.applyEvents();
        assertEquals(0, boxes.liveCount());
    }

    @Test
    void aGroupClosedAndOpenedAgainBetweenFramesStays() {
        Group beacons = new Group();
        LodBoxes.opened(beacons);
        LodBoxes.closed(beacons);
        LodBoxes.opened(beacons);
        boxes.applyEvents();
        assertEquals(1, boxes.liveCount());
    }

    @Test
    void groupsAreToldApartByIdentityNotEquality() {
        Group overworldBeacons = new Group();
        Group netherBeacons = new Group();
        LodBoxes.opened(overworldBeacons);
        LodBoxes.opened(netherBeacons);
        LodBoxes.closed(overworldBeacons);
        LodBoxes.closed(overworldBeacons);
        boxes.applyEvents();
        assertEquals(1, boxes.liveCount());
    }

    @Test
    void openingAGroupTwiceKeepsOneEntry() {
        Group beacons = new Group();
        LodBoxes.opened(beacons);
        LodBoxes.opened(beacons);
        LodBoxes.closed(beacons);
        boxes.applyEvents();
        assertEquals(0, boxes.liveCount());
    }
}
