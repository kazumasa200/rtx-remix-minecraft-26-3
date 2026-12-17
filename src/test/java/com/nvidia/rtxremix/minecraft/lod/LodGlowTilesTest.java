/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.lod;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

class LodGlowTilesTest {

    /** Tile 3's texel 0, 0 is half bright and cut out; the rest is full and kept. */
    private static int texel(int tile, int x, int y) {
        return tile == 3 && x == 0 && y == 0 ? 0x80808000 : 0xFFFFFFFF;
    }

    @Test
    void aSlotHoldsTheColourTheGroundWouldShowThere() {
        LodGlowTiles glow = new LodGlowTiles(LodGlowTilesTest::texel);

        int slot = glow.slot(0, 3, 0xFF402010, 2f, true);

        assertEquals(0, slot);
        // The colour doubled by the tile's scale, then times the texel, as the ground draws it.
        assertEquals(0x804020FF, glow.pixel(slot, 1, 0), "a full texel is the scaled colour");
        assertEquals(0x40201000, glow.pixel(slot, 0, 0), "half a texel, half of it, and cut out");
    }

    @Test
    void aBoxFaceKeepsEveryTexelOfItsTileWhereABlockModelCutsTheClearOnesOut() {
        LodGlowTiles glow = new LodGlowTiles(LodGlowTilesTest::texel);

        int model = glow.slot(0, 3, 0xFF402010, 2f, true);
        int face = glow.slot(0, 3, 0xFF402010, 2f, false);

        assertNotEquals(model, face);
        assertEquals(0x00, glow.pixel(model, 0, 0) & 0xFF);
        assertEquals(0x402010FF, glow.pixel(face, 0, 0), "the colour stays, opaque, as the LOD mod draws it");
    }

    @Test
    void aTileInOneColourTakesOneSlotAndEachOtherColourOrGenerationAnother() {
        LodGlowTiles glow = new LodGlowTiles(LodGlowTilesTest::texel);

        int first = glow.slot(0, 3, 0xFF402010, 1f, true);
        assertEquals(first, glow.slot(0, 3, 0xFF402010, 1f, true));
        assertNotEquals(first, glow.slot(0, 3, 0xFF102040, 1f, true), "another colour");
        assertNotEquals(first, glow.slot(1, 3, 0xFF402010, 1f, true), "the LOD mod numbered its tiles anew");
        assertEquals(3, glow.count());

        glow.reset();
        assertEquals(0, glow.slot(0, 4, 0xFF000000, 1f, true), "a reset frees every slot");
    }

    @Test
    void pastItsCapacityAGlowingTileKeepsItsPlainColour() {
        LodGlowTiles glow = new LodGlowTiles(LodGlowTilesTest::texel);
        for (int i = 0; i < LodGlowTiles.CAPACITY; i++) glow.slot(0, 1, i, 1f, true);

        assertEquals(-1, glow.slot(0, 2, 0, 1f, true));
    }
}
