/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.lod.dh;

import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

class DhTileAtlasTest {

    private final DhTileAtlas atlas = new DhTileAtlas();

    private void write(int id, int fill) {
        ByteBuffer pixels = ByteBuffer.allocate(16 * 16 * 4);
        for (int i = 0; i < pixels.capacity(); i++) pixels.put(i, (byte) fill);
        atlas.writeToTexture(pixels, (id % 256) * 16, (id / 256) * 16, 16, 16);
    }

    @Test
    void tilesAreNumberedByWhereTheyAreWritten() {
        atlas.tryCreateOrResize(4096, 256);
        for (int id = 0; id < 300; id++) write(id, id);
        assertEquals(300, atlas.tileCount());
        byte[][] out = new byte[2][];
        assertEquals(2, atlas.tiles(256, out));
        assertEquals((byte) 256, out[0][0], "tile 256 begins the second row");
        assertEquals(1, atlas.tiles(299, out));
    }

    @Test
    void writingOverAHeldTileStartsAGeneration() {
        atlas.tryCreateOrResize(4096, 256);
        for (int id = 0; id < 5; id++) write(id, id);
        int generation = atlas.generation();
        // The render cache was cleared and the tiles numbered anew from the start.
        write(0, 9);
        write(1, 9);
        assertNotEquals(generation, atlas.generation());
        assertEquals(2, atlas.tileCount());
    }

    @Test
    void growingTheAtlasRewritesEveryTileInOneGeneration() {
        atlas.tryCreateOrResize(4096, 256);
        for (int id = 0; id < 5; id++) write(id, id);
        atlas.tryCreateOrResize(4096, 512);
        int generation = atlas.generation();
        for (int id = 0; id < 5; id++) write(id, id);
        assertEquals(generation, atlas.generation(), "the rewrite after growing is not a renumbering");
        assertEquals(5, atlas.tileCount());
    }
}
