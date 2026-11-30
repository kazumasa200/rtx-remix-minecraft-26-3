/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.lod;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LodBoxesTest {

    private final LodBoxes boxes = new LodBoxes();
    /** The LOD mod's box renderers of two levels. */
    private final Object overworld = new Object();
    private final Object nether = new Object();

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
    void aGroupIsDrawnOnlyWhileItsLevelsRendererIs() {
        Group beacons = new Group();
        LodBoxes.opened(beacons, overworld);
        boxes.applyEvents();
        assertTrue(boxes.isShown(beacons, overworld));
        // In the Nether the Overworld's renderer is stopped, not closed: its groups stay held.
        assertFalse(boxes.isShown(beacons, nether));
        assertFalse(boxes.isShown(beacons, LodBoxes.NO_RENDERER));
        assertEquals(1, boxes.liveCount());
        // Unable to tell which renderer is drawn, every group is.
        assertTrue(boxes.isShown(beacons, null));
    }

    @Test
    void aGroupLeavesWithTheRendererThatHeldIt() {
        Group beacons = new Group();
        LodBoxes.opened(beacons, overworld);
        boxes.applyEvents();
        assertEquals(1, boxes.liveCount());

        // The level's renderer closes and reports each group it held.
        LodBoxes.closed(beacons);
        boxes.applyEvents();
        assertEquals(0, boxes.liveCount());
    }

    @Test
    void aGroupRemovedAndAddedAgainBetweenFramesStays() {
        Group beacons = new Group();
        LodBoxes.opened(beacons, overworld);
        LodBoxes.closed(beacons);
        LodBoxes.opened(beacons, nether);
        boxes.applyEvents();
        assertEquals(1, boxes.liveCount());
        assertTrue(boxes.isShown(beacons, nether));
        assertFalse(boxes.isShown(beacons, overworld));
    }

    @Test
    void groupsAreToldApartByIdentityNotEquality() {
        Group overworldBeacons = new Group();
        Group netherBeacons = new Group();
        LodBoxes.opened(overworldBeacons, overworld);
        LodBoxes.opened(netherBeacons, nether);
        LodBoxes.closed(overworldBeacons);
        // Closing both the group and its renderer reports it twice.
        LodBoxes.closed(overworldBeacons);
        boxes.applyEvents();
        assertEquals(1, boxes.liveCount());
        assertTrue(boxes.isShown(netherBeacons, nether));
    }

    @Test
    void addingAGroupTwiceKeepsOneEntry() {
        Group beacons = new Group();
        LodBoxes.opened(beacons, overworld);
        LodBoxes.opened(beacons, overworld);
        LodBoxes.closed(beacons);
        boxes.applyEvents();
        assertEquals(0, boxes.liveCount());
    }
}
