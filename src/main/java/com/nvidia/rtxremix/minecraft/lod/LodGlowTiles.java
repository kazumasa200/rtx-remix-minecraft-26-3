/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.lod;

import com.nvidia.rtxremix.HardcodedVertex;
import com.nvidia.rtxremix.RemixAPI;
import com.nvidia.rtxremix.TextureBatchEntry;
import com.nvidia.rtxremix.TextureFormat;
import com.nvidia.rtxremix.TexturePatch;
import com.nvidia.rtxremix.TexturePatchInfo;
import com.nvidia.rtxremix.TexturePurpose;
import com.nvidia.rtxremix.minecraft.asset.RemixTexture;
import com.nvidia.rtxremix.minecraft.asset.RemixTextureStore;
import com.nvidia.rtxremix.minecraft.util.DirectBufferPool;

import java.nio.ByteBuffer;
import java.util.HashMap;
import java.util.Map;

/**
 * The tiles of glowing blocks in the colours they are drawn in, so a lamp or lava in the LOD
 * terrain shows its texture where the LOD mod has one for it (#46). The runtime takes emission
 * only from a texture and does not multiply it by a vertex colour, and a {@link LodTiles} tile
 * holds only the ratio of each texel to the face's average, which the vertex colour carries. So
 * each tile a glowing quad names is copied here once per colour it comes in, each texel the
 * colour the ground's material would show there: the quad's colour scaled by the tile, times
 * the tile's texel.
 *
 * <p>Mesh builders take slots on their own threads; the render thread uploads the slots taken
 * before it installs the meshes that name them ({@link #flush}). A slot is keyed by the
 * generation of the LOD mod's tiles as well, since a tile number can name other pixels after
 * the LOD mod numbers its tiles anew; {@link #reset} frees every slot once no mesh names one.
 */
final class LodGlowTiles {

    static final int TILE = LodTiles.TILE;
    static final int SLOTS_PER_ROW = LodTiles.TILES_PER_ROW;
    static final int ROWS = 16;
    /** Glowing tiles in their colours; a quad past this glows in its plain colour, as before. */
    static final int CAPACITY = SLOTS_PER_ROW * ROWS;
    static final int WIDTH = SLOTS_PER_ROW * TILE;
    static final int HEIGHT = ROWS * TILE;
    private static final int ROW_BYTES = WIDTH * 4;
    private static final int SIZE = WIDTH * HEIGHT * 4;

    static final float TILE_U = TILE / (float) WIDTH;
    static final float TILE_V = TILE / (float) HEIGHT;

    /** A tile's converted texels, as {@link LodTiles#texel} gives them. */
    @FunctionalInterface
    interface Texels {
        int texel(int tile, int x, int y);
    }

    private final Texels tiles;
    private final Map<Long, Integer> slots = new HashMap<>();
    private final ByteBuffer pixels;
    private RemixTexture texture;
    private int count;
    /** Rows written since the last upload, or -1. */
    private int dirtyFirst = -1;
    private int dirtyLast = -1;

    LodGlowTiles(Texels tiles) {
        this.tiles = tiles;
        pixels = DirectBufferPool.acquire(SIZE);
        for (int i = 0; i < SIZE; i++) pixels.put(i, (byte) 0);
        pixels.limit(SIZE);
    }

    static float u0(int slot) {
        return (slot % SLOTS_PER_ROW) * TILE / (float) WIDTH;
    }

    static float v0(int slot) {
        return (slot / SLOTS_PER_ROW) * TILE / (float) HEIGHT;
    }

    static int boundsMin(int slot) {
        return HardcodedVertex.packHalf2x16(u0(slot), v0(slot));
    }

    static int boundsMax(int slot) {
        return HardcodedVertex.packHalf2x16(u0(slot) + TILE_U, v0(slot) + TILE_V);
    }

    /**
     * Any thread. The slot holding {@code tile} in {@code argb}'s colour scaled by the tile's
     * {@code scale}, taken now if need be; -1 once every slot is taken. The tile must be one
     * uploaded before the caller's build began, so its pixels stand. {@code cutOut} keeps the
     * tile's clear texels clear, for a quad that reads its own coordinates, a block model's; the
     * LOD mod cuts no other quad, so for those every texel is kept.
     */
    synchronized int slot(int generation, int tile, int argb, float scale, boolean cutOut) {
        long key = (cutOut ? 1L << 63 : 0L) | (long) (generation & 0x7FFFFF) << 40
                | (long) (tile & 0xFFFF) << 24 | argb & 0xFFFFFFL;
        Integer known = slots.get(key);
        if (known != null) return known;
        if (count >= CAPACITY) return -1;
        int slot = count++;
        write(slot, tile, LodTiles.scaled(argb, scale), cutOut);
        slots.put(key, slot);
        int row = slot / SLOTS_PER_ROW;
        dirtyFirst = dirtyFirst < 0 ? row : Math.min(dirtyFirst, row);
        dirtyLast = Math.max(dirtyLast, row);
        return slot;
    }

    /** Each texel the colour the tile's ground draws there: the scaled colour times the texel. */
    private void write(int slot, int tile, int scaled, boolean cutOut) {
        int r = scaled >> 16 & 0xFF;
        int g = scaled >> 8 & 0xFF;
        int b = scaled & 0xFF;
        int x0 = (slot % SLOTS_PER_ROW) * TILE;
        int y0 = (slot / SLOTS_PER_ROW) * TILE;
        for (int y = 0; y < TILE; y++) {
            int row = (y0 + y) * ROW_BYTES + x0 * 4;
            for (int x = 0; x < TILE; x++) {
                int texel = tiles.texel(tile, x, y);
                int at = row + x * 4;
                pixels.put(at, (byte) Math.round(r * (texel >>> 24) / 255f));
                pixels.put(at + 1, (byte) Math.round(g * (texel >> 16 & 0xFF) / 255f));
                pixels.put(at + 2, (byte) Math.round(b * (texel >> 8 & 0xFF) / 255f));
                pixels.put(at + 3, cutOut ? (byte) (texel & 0xFF) : (byte) -1);
            }
        }
    }

    /**
     * Render thread. The texture, made on first use; null if it cannot be made. It holds every
     * slot written so far.
     */
    synchronized RemixTexture texture() {
        if (texture != null && !texture.isDeleted()) return texture;
        // The store hands the creation data back to the pool once the texture exists.
        ByteBuffer initial = DirectBufferPool.acquire(SIZE);
        initial.put(0, pixels, 0, SIZE).limit(SIZE);
        try {
            texture = RemixTextureStore.get().create(new RemixTexture(WIDTH, HEIGHT,
                    TextureFormat.RGBA8_UNORM, TexturePurpose.COLOR, initial));
        } catch (RuntimeException e) {
            texture = null;
            return null;
        }
        dirtyFirst = -1;
        dirtyLast = -1;
        return texture;
    }

    /** Render thread, before installing meshes: uploads the slots taken since the last call. */
    synchronized void flush(RemixAPI api) {
        if (dirtyFirst < 0 || texture == null || texture.isDeleted()) return;
        TexturePatch patch = new TexturePatch();
        patch.dstX = 0;
        patch.dstY = dirtyFirst * TILE;
        patch.width = WIDTH;
        patch.height = (dirtyLast - dirtyFirst + 1) * TILE;
        patch.rowPitch = ROW_BYTES;
        patch.format = TextureFormat.RGBA8_UNORM;
        patch.pixelData = pixels.duplicate().position(patch.dstY * ROW_BYTES)
                .limit((patch.dstY + patch.height) * ROW_BYTES).slice();
        TextureBatchEntry entry = new TextureBatchEntry();
        entry.handle = texture.getHandle();
        entry.patches = new TexturePatch[] {patch};
        TexturePatchInfo info = new TexturePatchInfo();
        info.entries = new TextureBatchEntry[] {entry};
        api.updateTextureFromMemory(info);
        dirtyFirst = -1;
        dirtyLast = -1;
    }

    /** Render thread, once no installed mesh names a slot: every slot is free again. */
    synchronized void reset() {
        slots.clear();
        count = 0;
        dirtyFirst = -1;
        dirtyLast = -1;
    }

    /** One texel of a slot, red, green, blue and alpha from the high byte down. */
    synchronized int pixel(int slot, int x, int y) {
        int at = ((slot / SLOTS_PER_ROW) * TILE + y) * ROW_BYTES + ((slot % SLOTS_PER_ROW) * TILE + x) * 4;
        return (pixels.get(at) & 0xFF) << 24 | (pixels.get(at + 1) & 0xFF) << 16
                | (pixels.get(at + 2) & 0xFF) << 8 | pixels.get(at + 3) & 0xFF;
    }

    synchronized int count() {
        return count;
    }

    /** Render thread. Drops the texture; the slots written stay for the next one. */
    synchronized void destroy() {
        if (texture != null && !texture.isDeleted()) texture.destroy();
        texture = null;
    }
}
