/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.lod;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

class LodGlowTilesTest {

    private static final float[] TWICE = {2f, 2f, 2f};

    /** Tile 3's texel 0, 0 is half bright and cut out; the rest is full and kept. */
    private static int texel(int tile, int x, int y) {
        return tile == 3 && x == 0 && y == 0 ? 0x80808000 : 0xFFFFFFFF;
    }

    @Test
    void aSlotHoldsTheColourTheGroundWouldShowThere() {
        LodGlowTiles glow = new LodGlowTiles(LodGlowTilesTest::texel);

        int slot = glow.slot(0, 3, 0xFF402010, TWICE, true, true);

        assertEquals(0, slot);
        // The colour doubled by the tile's scale, then times the texel, as the ground draws it.
        assertEquals(0x804020FF, glow.pixel(slot, 1, 0), "a full texel is the scaled colour");
        assertEquals(0x40201000, glow.pixel(slot, 0, 0), "half a texel, half of it, and cut out");
    }

    @Test
    void aBoxFaceKeepsEveryTexelOfItsTileWhereABlockModelCutsTheClearOnesOut() {
        LodGlowTiles glow = new LodGlowTiles(LodGlowTilesTest::texel);

        int model = glow.slot(0, 3, 0xFF402010, TWICE, true, true);
        int face = glow.slot(0, 3, 0xFF402010, TWICE, false, true);

        assertNotEquals(model, face);
        assertEquals(0x00, glow.pixel(model, 0, 0) & 0xFF);
        assertEquals(0x402010FF, glow.pixel(face, 0, 0), "the colour stays, opaque, as the LOD mod draws it");
    }

    @Test
    void aTileInOneColourTakesOneSlotAndEachOtherColourOrGenerationAnother() {
        LodGlowTiles glow = new LodGlowTiles(LodGlowTilesTest::texel);

        int first = glow.slot(0, 3, 0xFF402010, LodTiles.UNSCALED, true, true);
        assertEquals(first, glow.slot(0, 3, 0xFF402010, LodTiles.UNSCALED, true, true));
        assertNotEquals(first, glow.slot(0, 3, 0xFF102040, LodTiles.UNSCALED, true, true), "another colour");
        assertNotEquals(first, glow.slot(1, 3, 0xFF402010, LodTiles.UNSCALED, true, true), "the LOD mod numbered its tiles anew");
        assertEquals(3, glow.count());

        glow.reset();
        assertEquals(0, glow.slot(0, 4, 0xFF000000, LodTiles.UNSCALED, true, true), "a reset frees every slot");
    }

    @Test
    void withoutATableEveryTexelGlowsInItsColour() {
        LodGlowTiles glow = new LodGlowTiles(LodGlowTilesTest::texel);

        int slot = glow.slot(0, 3, 0xFF402010, TWICE, true, true);

        assertEquals(glow.pixel(slot, 1, 0), glow.glowPixel(slot, 1, 0));
    }

    @Test
    void aTexelGivesOffItsColourByHowStronglyThatColourGlows() {
        LodGlowTiles glow = new LodGlowTiles(LodGlowTilesTest::texel);
        LodGlowTable table = new LodGlowTable();
        table.addDark(new int[] {0xFF804020});
        glow.setTable(table);

        int dark = glow.slot(0, 3, 0xFF804020, LodTiles.UNSCALED, true, true);
        assertEquals(0x804020FF, glow.pixel(dark, 1, 0), "the colour stays");
        assertEquals(0x000000FF, glow.glowPixel(dark, 1, 0), "a colour that does not glow gives off nothing");

        int unknown = glow.slot(0, 3, 0xFF204080, LodTiles.UNSCALED, true, true);
        assertEquals(glow.pixel(unknown, 1, 0), glow.glowPixel(unknown, 1, 0), "an unknown colour glows whole");

        int lava = glow.slot(0, 3, 0xFF804020, LodTiles.UNSCALED, true, false);
        assertEquals(glow.pixel(lava, 1, 0), glow.glowPixel(lava, 1, 0), "lava does not read the table");

        glow.reset();
        int afterReset = glow.slot(0, 3, 0xFF804020, LodTiles.UNSCALED, true, true);
        assertEquals(0x000000FF, glow.glowPixel(afterReset, 1, 0), "a reset keeps the table");

        glow.dropTable();
        int afterReload = glow.slot(0, 3, 0xFF804020, LodTiles.UNSCALED, true, true);
        assertEquals(glow.pixel(afterReload, 1, 0), glow.glowPixel(afterReload, 1, 0), "a reload drops it");
    }

    @Test
    void aColourBrighterThanTheQuadsKeepsItsChannelsPast255() {
        // Glowstone's kind: the quad's colour times the tile's scale passes 255 in red and green,
        // and the texel at half brings it back under; cut first, red came out at 128.
        LodGlowTiles glow = new LodGlowTiles((tile, x, y) -> 0x808080FF);

        int slot = glow.slot(0, 5, 0xFFC08040, TWICE, false, true);

        int pixel = glow.pixel(slot, 0, 0);
        assertEquals(193, pixel >>> 24);
        assertEquals(129, pixel >> 16 & 0xFF);
        assertEquals(64, pixel >> 8 & 0xFF);
    }

    @Test
    void aTexelTheLodModCappedGlowsWhole() {
        // A lantern's flame: twice the face's average, past which the LOD mod keeps no colour.
        LodGlowTiles glow = new LodGlowTiles(LodGlowTilesTest::texel);
        LodGlowTable table = new LodGlowTable();
        table.addDark(new int[] {0xFF804020});
        glow.setTable(table);

        int slot = glow.slot(0, 3, 0xFF402010, TWICE, true, true);

        assertEquals(glow.pixel(slot, 1, 0), glow.glowPixel(slot, 1, 0));
    }

    @Test
    void aCopyTheTableKnowsTooLittleOfGlowsWhole() {
        // Only the cut-out texel's colour is a lamp's that does not glow: one in 256 known.
        LodGlowTiles glow = new LodGlowTiles(LodGlowTilesTest::texel);
        LodGlowTable table = new LodGlowTable();
        table.addDark(new int[] {0xFF402010});
        glow.setTable(table);

        int slot = glow.slot(0, 3, 0xFF804020, LodTiles.UNSCALED, false, true);

        assertEquals(glow.pixel(slot, 0, 0), glow.glowPixel(slot, 0, 0));
        assertEquals(glow.pixel(slot, 1, 0), glow.glowPixel(slot, 1, 0));
    }

    @Test
    void aCopyMadeBeforeTheTableIsNotTakenAgainAfterIt() {
        LodGlowTiles glow = new LodGlowTiles(LodGlowTilesTest::texel);
        int before = glow.slot(0, 3, 0xFF804020, LodTiles.UNSCALED, true, true);
        LodGlowTable table = new LodGlowTable();
        table.addDark(new int[] {0xFF804020});
        glow.setTable(table);

        int after = glow.slot(0, 3, 0xFF804020, LodTiles.UNSCALED, true, true);

        assertNotEquals(before, after);
        assertEquals(0x000000FF, glow.glowPixel(after, 1, 0));
    }

    @Test
    void pastItsCapacityAGlowingTileKeepsItsPlainColour() {
        LodGlowTiles glow = new LodGlowTiles(LodGlowTilesTest::texel);
        for (int i = 0; i < LodGlowTiles.CAPACITY; i++) glow.slot(0, 1, i, LodTiles.UNSCALED, true, true);

        assertEquals(-1, glow.slot(0, 2, 0, LodTiles.UNSCALED, true, true));
    }
}
