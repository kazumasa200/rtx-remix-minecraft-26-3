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
import it.unimi.dsi.fastutil.ints.Int2FloatOpenHashMap;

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
 * the tile's texel. A second copy holds what each texel gives off: the same colour times how
 * strongly that colour glows on the blocks that give off light ({@link LodGlowTable}), so a
 * lantern's flame glows and its frame only takes the flame's light, as the placed block does.
 * Without a table, or for a colour it does not know, the texel glows whole, as before.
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
    private final ByteBuffer glowPixels;
    private RemixTexture texture;
    private RemixTexture glowTexture;
    private LodGlowTable table;
    private int count;
    /** Rows written since the last upload, or -1. */
    private int dirtyFirst = -1;
    private int dirtyLast = -1;

    LodGlowTiles(Texels tiles) {
        this.tiles = tiles;
        pixels = DirectBufferPool.acquire(SIZE);
        glowPixels = DirectBufferPool.acquire(SIZE);
        for (int i = 0; i < SIZE; i++) {
            pixels.put(i, (byte) 0);
            glowPixels.put(i, (byte) 0);
        }
        pixels.limit(SIZE);
        glowPixels.limit(SIZE);
    }

    /** Render thread. Whether the slots written from now on know how strongly their colours glow. */
    synchronized boolean hasTable() {
        return table != null;
    }

    /** Render thread, after a resource reload: the textures may differ, so the table is made anew. */
    synchronized void dropTable() {
        table = null;
        slots.clear();
    }

    /**
     * Render thread. The table slots written from now on read; null makes every texel glow whole.
     * Slots written before are taken by no new build, which would show a copy made without the
     * table: a build left running past a {@link #reset} takes slots after it.
     */
    synchronized void setTable(LodGlowTable table) {
        this.table = table;
        slots.clear();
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
     * LOD mod cuts no other quad, so for those every texel is kept. {@code lamp} is a block that
     * gives off light, whose texels glow by the table; lava, which the table does not hold,
     * glows whole.
     */
    synchronized int slot(int generation, int tile, int argb, float[] scale, boolean cutOut, boolean lamp) {
        long key = (cutOut ? 1L << 63 : 0L) | (lamp ? 1L << 62 : 0L) | (long) (generation & 0x3FFFFF) << 40
                | (long) (tile & 0xFFFF) << 24 | argb & 0xFFFFFFL;
        Integer known = slots.get(key);
        if (known != null) return known;
        if (count >= CAPACITY) return -1;
        int slot = count++;
        write(slot, tile, argb, scale, cutOut, lamp ? table : null);
        slots.put(key, slot);
        int row = slot / SLOTS_PER_ROW;
        dirtyFirst = dirtyFirst < 0 ? row : Math.min(dirtyFirst, row);
        dirtyLast = Math.max(dirtyLast, row);
        return slot;
    }

    /** The share of a copy's texels whose colour its sprite holds, below which the copy glows whole. */
    static final float KNOWN_SHARE = 0.9f;
    /** The LOD mod's largest ratio, twice the face's average; a texel it capped lost its colour. */
    private static final float CAPPED = 1.985f;

    /**
     * Each texel the colour the tile's ground draws there, the quad's colour times the tile's
     * factor, which the LOD mod gives the texel's own colour back with, cut to 255 only at the
     * end; and what it gives off: that colour times its glow in the sprite of {@code table} that
     * holds most of the copy's colours. A texel the LOD mod capped, or whose colour that sprite
     * does not hold, glows whole, and so does every texel of a copy the sprite holds too little
     * of, a block with no emissive map that only happens to share some colours with a lamp: a few
     * of its texels gone dark would have mottled it.
     */
    private void write(int slot, int tile, int argb, float[] scale, boolean cutOut, LodGlowTable table) {
        float r = (argb >> 16 & 0xFF) * scale[0];
        float g = (argb >> 8 & 0xFF) * scale[1];
        float b = (argb & 0xFF) * scale[2];
        int[] colours = new int[TILE * TILE];
        boolean[] capped = new boolean[TILE * TILE];
        boolean[] counted = new boolean[TILE * TILE];
        for (int y = 0; y < TILE; y++) {
            for (int x = 0; x < TILE; x++) {
                int texel = tiles.texel(tile, x, y);
                float fr = (texel >>> 24) / 255f, fg = (texel >> 16 & 0xFF) / 255f, fb = (texel >> 8 & 0xFF) / 255f;
                int i = y * TILE + x;
                colours[i] = clamp(r * fr) << 16 | clamp(g * fg) << 8 | clamp(b * fb);
                capped[i] = Math.max(fr * scale[0], Math.max(fg * scale[1], fb * scale[2])) > CAPPED;
                counted[i] = !capped[i] && (texel & 0xFF) != 0;
            }
        }
        LodGlowTable.Sprite sprite = table != null ? table.likeliest(colours, counted) : null;
        float[] glows = new float[TILE * TILE];
        Int2FloatOpenHashMap looked = new Int2FloatOpenHashMap();
        int known = 0;
        int total = 0;
        for (int i = 0; i < glows.length; i++) {
            // A texel cut out of a model's quad is never seen.
            boolean seen = !capped[i] && (counted[i] || !cutOut);
            if (sprite != null && seen) {
                int rgb = colours[i];
                if (!looked.containsKey(rgb)) looked.put(rgb, sprite.glow(rgb));
                glows[i] = looked.get(rgb);
            } else {
                glows[i] = Float.NaN;
            }
            if (!counted[i]) continue;
            total++;
            if (!Float.isNaN(glows[i])) known++;
        }
        boolean whole = sprite == null || total == 0 || known < KNOWN_SHARE * total;
        int x0 = (slot % SLOTS_PER_ROW) * TILE;
        int y0 = (slot / SLOTS_PER_ROW) * TILE;
        for (int y = 0; y < TILE; y++) {
            int row = (y0 + y) * ROW_BYTES + x0 * 4;
            for (int x = 0; x < TILE; x++) {
                int i = y * TILE + x;
                int at = row + x * 4;
                int rgb = colours[i];
                byte alpha = cutOut ? (byte) (tiles.texel(tile, x, y) & 0xFF) : (byte) -1;
                pixels.put(at, (byte) (rgb >> 16));
                pixels.put(at + 1, (byte) (rgb >> 8));
                pixels.put(at + 2, (byte) rgb);
                pixels.put(at + 3, alpha);
                float glow = whole || Float.isNaN(glows[i]) ? 1f : glows[i];
                glowPixels.put(at, (byte) Math.round((rgb >> 16 & 0xFF) * glow));
                glowPixels.put(at + 1, (byte) Math.round((rgb >> 8 & 0xFF) * glow));
                glowPixels.put(at + 2, (byte) Math.round((rgb & 0xFF) * glow));
                glowPixels.put(at + 3, alpha);
            }
        }
    }

    private static int clamp(float channel) {
        return Math.min(255, Math.round(channel));
    }

    /**
     * Render thread. The colours' texture, made with the glow's on first use; null if either
     * cannot be made. Both hold every slot written so far.
     */
    synchronized RemixTexture texture() {
        return ensureTextures() ? texture : null;
    }

    /** Render thread. What each texel gives off, as {@link #texture}. */
    synchronized RemixTexture glowTexture() {
        return ensureTextures() ? glowTexture : null;
    }

    private boolean ensureTextures() {
        if (texture != null && !texture.isDeleted() && glowTexture != null && !glowTexture.isDeleted()) return true;
        destroy();
        texture = create(pixels);
        glowTexture = texture != null ? create(glowPixels) : null;
        if (glowTexture == null) {
            destroy();
            return false;
        }
        dirtyFirst = -1;
        dirtyLast = -1;
        return true;
    }

    private static RemixTexture create(ByteBuffer source) {
        // The store hands the creation data back to the pool once the texture exists.
        ByteBuffer initial = DirectBufferPool.acquire(SIZE);
        initial.put(0, source, 0, SIZE).limit(SIZE);
        try {
            return RemixTextureStore.get().create(new RemixTexture(WIDTH, HEIGHT,
                    TextureFormat.RGBA8_UNORM, TexturePurpose.COLOR, initial));
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** Render thread, before installing meshes: uploads the slots taken since the last call. */
    synchronized void flush(RemixAPI api) {
        if (dirtyFirst < 0 || texture == null || texture.isDeleted()
                || glowTexture == null || glowTexture.isDeleted()) return;
        TexturePatchInfo info = new TexturePatchInfo();
        info.entries = new TextureBatchEntry[] {entry(texture, pixels), entry(glowTexture, glowPixels)};
        api.updateTextureFromMemory(info);
        dirtyFirst = -1;
        dirtyLast = -1;
    }

    private TextureBatchEntry entry(RemixTexture target, ByteBuffer source) {
        TexturePatch patch = new TexturePatch();
        patch.dstX = 0;
        patch.dstY = dirtyFirst * TILE;
        patch.width = WIDTH;
        patch.height = (dirtyLast - dirtyFirst + 1) * TILE;
        patch.rowPitch = ROW_BYTES;
        patch.format = TextureFormat.RGBA8_UNORM;
        patch.pixelData = source.duplicate().position(patch.dstY * ROW_BYTES)
                .limit((patch.dstY + patch.height) * ROW_BYTES).slice();
        TextureBatchEntry entry = new TextureBatchEntry();
        entry.handle = target.getHandle();
        entry.patches = new TexturePatch[] {patch};
        return entry;
    }

    /**
     * Render thread, once no installed mesh names a slot: every slot is free again. The table
     * stays, since only a reload brings other textures ({@link #dropTable}); made anew on every
     * change of an LOD setting, a 128x pack's held the render thread 68 ms.
     */
    synchronized void reset() {
        slots.clear();
        count = 0;
        dirtyFirst = -1;
        dirtyLast = -1;
    }

    /** One texel of a slot, red, green, blue and alpha from the high byte down. */
    synchronized int pixel(int slot, int x, int y) {
        return read(pixels, slot, x, y);
    }

    /** What one texel of a slot gives off, as {@link #pixel}. */
    synchronized int glowPixel(int slot, int x, int y) {
        return read(glowPixels, slot, x, y);
    }

    private static int read(ByteBuffer source, int slot, int x, int y) {
        int at = ((slot / SLOTS_PER_ROW) * TILE + y) * ROW_BYTES + ((slot % SLOTS_PER_ROW) * TILE + x) * 4;
        return (source.get(at) & 0xFF) << 24 | (source.get(at + 1) & 0xFF) << 16
                | (source.get(at + 2) & 0xFF) << 8 | source.get(at + 3) & 0xFF;
    }

    synchronized int count() {
        return count;
    }

    /** Render thread. Drops the texture; the slots written stay for the next one. */
    synchronized void destroy() {
        if (texture != null && !texture.isDeleted()) texture.destroy();
        if (glowTexture != null && !glowTexture.isDeleted()) glowTexture.destroy();
        texture = null;
        glowTexture = null;
    }
}
