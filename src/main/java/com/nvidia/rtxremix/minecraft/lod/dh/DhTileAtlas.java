/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.lod.dh;

import com.nvidia.rtxremix.minecraft.lod.LodTiles;
import com.seibel.distanthorizons.api.interfaces.render.renderDef.IDhApiBlockTextureAtlas;

import java.nio.ByteBuffer;
import java.util.Arrays;

/**
 * Distant Horizons' block-face tiles, as it writes them into its texture atlas: one 16 by 16 tile
 * at a time, 256 tiles a row, in the order it numbers them. Writes start again from tile 0 when
 * it grows the atlas, which rewrites every tile, and when it drops its tiles and numbers them
 * anew, as a render-cache clear does, so a write over a tile already held starts a new generation.
 *
 * <p>Distant Horizons writes on the render thread; {@link LodTiles} reads on it too, under the
 * same lock.
 */
final class DhTileAtlas implements IDhApiBlockTextureAtlas, LodTiles.Source {

    private static final int TILE = 16;
    private static final int TILES_PER_ROW = 256;
    private static final int TILE_BYTES = TILE * TILE * 4;

    private byte[][] tiles = new byte[256][];
    private int count;
    private volatile int generation;

    @Override
    public synchronized void tryCreateOrResize(int width, int height) {
        // Every tile is written again into the new atlas.
        count = 0;
        generation++;
    }

    @Override
    public void beforeWriteToTexture() {
    }

    @Override
    public void afterWriteToTexture() {
    }

    @Override
    public synchronized void writeToTexture(ByteBuffer pixels, int x, int y, int width, int height) {
        if (width != TILE || height != TILE || pixels.remaining() < TILE_BYTES) return;
        int id = (y / TILE) * TILES_PER_ROW + x / TILE;
        if (id < count) {
            // Numbered anew from here on.
            count = id;
            generation++;
        }
        if (id >= tiles.length) tiles = Arrays.copyOf(tiles, Math.max(id + 1, tiles.length * 2));
        byte[] tile = new byte[TILE_BYTES];
        pixels.get(pixels.position(), tile);
        tiles[id] = tile;
        // Ids are written in order; a gap is left untextured.
        count = id + 1;
    }

    @Override
    public synchronized int tileCount() {
        return count;
    }

    @Override
    public int generation() {
        return generation;
    }

    @Override
    public synchronized int tiles(int first, byte[][] out) {
        int n = Math.max(0, Math.min(out.length, count - first));
        System.arraycopy(tiles, first, out, 0, n);
        return n;
    }
}
