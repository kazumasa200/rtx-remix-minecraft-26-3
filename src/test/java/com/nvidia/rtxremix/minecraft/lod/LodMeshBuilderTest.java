/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.lod;

import com.nvidia.rtxremix.minecraft.texture.BlockTextureManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LodMeshBuilderTest {

    private static final int UP = 1;
    private static final int NORTH = 2;
    private static final int SOUTH = 3;
    private static final int STONE = 2;

    private final LodMeshBuilder.Bucket ground = new LodMeshBuilder.Bucket(false);
    private final LodMeshBuilder.Bucket water = new LodMeshBuilder.Bucket(true);
    private final LodMeshBuilder.Bucket glass = new LodMeshBuilder.Bucket(LodMeshBuilder.Paint.GLASS);
    private final LodMeshBuilder.Bucket glow = new LodMeshBuilder.Bucket(LodMeshBuilder.Paint.PALETTE);
    private final LodMeshBuilder.Bucket lamp = new LodMeshBuilder.Bucket(LodMeshBuilder.Paint.PALETTE);

    @AfterEach
    void releaseBuckets() {
        ground.release();
        water.release();
        glass.release();
        glow.release();
        lamp.release();
    }

    @Test
    void anUnclippedQuadKeepsItsCornersBelowMinecraftsSurface() {
        ByteBuffer dh = quads(1);
        top(dh, 0, 64, 70, 0, 64, STONE, 0x30, 0x60, 0x90);

        convert(dh, LodMeshBuilder.Clip.NONE, 1024, -512);

        assertEquals(1, ground.quads);
        assertEquals(64f, maxLocal(ground, 0));
        assertEquals(70f - LodMeshBuilder.SINK, ground.vertices.getFloat(4));
        assertEquals(1f, ground.vertices.getFloat(16), "up normal");
        assertEquals(0xFF306090, ground.vertices.getInt(32));
    }

    @Test
    void aTexturedQuadRepeatsItsTileOnceABlockUnderItsScaledColour() {
        ByteBuffer dh = quads(2);
        top(dh, 0, 2, 70, 0, 1, STONE, 0x40, 0x40, 0x40);
        dh.putShort(14, (short) 2);
        top(dh, 4, 5, 70, 0, 1, STONE, 0x40, 0x40, 0x40);
        dh.putShort(LodMeshBuilder.DH_QUAD_BYTES + 14, (short) 7);
        dh.flip();
        LodGeometry geometry = LodGeometry.copyOf(List.of(dh), List.of());
        LodMeshBuilder.Bucket tiled = new LodMeshBuilder.Bucket(
                new float[][] {LodTiles.UNSCALED, LodTiles.UNSCALED, {1.5f, 1.5f, 1.5f}});
        try {
            LodMeshBuilder.convert(geometry, LodMeshBuilder.Clip.NONE, 0, 0, tiled, water);

            assertEquals(2, tiled.quads);
            assertEquals(0xFF606060, tiled.vertices.getInt(32), "the colour carries the tile's scale");
            assertEquals(LodTiles.boundsMin(2), tiled.vertices.getInt(36));
            assertEquals(LodTiles.boundsMax(2), tiled.vertices.getInt(40));
            float uSpan = 0;
            for (int v = 1; v < 4; v++) {
                uSpan = Math.max(uSpan, Math.abs(tiled.vertices.getFloat(v * 64 + 24) - tiled.vertices.getFloat(24)));
            }
            assertEquals(2 * LodTiles.TILE_U, uSpan, 1e-6f, "two blocks wide, the tile twice");

            int second = 4 * 64;
            assertEquals(0xFF404040, tiled.vertices.getInt(second + 32), "a tile not yet uploaded is untextured");
            assertEquals(LodTiles.boundsMin(0), tiled.vertices.getInt(second + 36));
        } finally {
            tiled.release();
            geometry.release();
        }
    }

    @Test
    void aMergedQuadLosesOnlyTheChunksMinecraftDraws() {
        ByteBuffer dh = quads(1);
        // World x 0..64 on chunk row z = 0: chunks 0 to 3.
        top(dh, 0, 64, 70, 0, 16, STONE, 1, 1, 1);

        convert(dh, LodMeshBuilder.Clip.disk(0, 0, 1), 0, 0);

        assertEquals(1, ground.quads, "chunks 2 and 3 stay one quad");
        assertEquals(32f, minLocal(ground, 0));
        assertEquals(64f, maxLocal(ground, 0));
    }

    @Test
    void aSideFaceIsClippedWithTheBlockBehindIt() {
        ByteBuffer dh = quads(2);
        // Both faces lie on z = 16: the south face belongs to chunk z = 0, the north face to z = 1.
        side(dh, SOUTH, 0, 16, 60, 70, 16);
        side(dh, NORTH, 0, 16, 60, 70, 16);

        convert(dh, LodMeshBuilder.Clip.disk(0, 0, 0), 0, 0);

        assertEquals(1, ground.quads);
        assertEquals(-1f, ground.vertices.getFloat(20), "the north face survives");
    }

    @Test
    void waterTakesWorldSpaceUvsAndSitsAtAStillSurface() {
        ByteBuffer dh = quads(1);
        top(dh, 0, 16, 63, 0, 16, LodMeshBuilder.WATER_MATERIAL, 0x20, 0x40, 0xC0);

        convert(dh, LodMeshBuilder.Clip.NONE, 160, 0);

        assertEquals(0, ground.quads);
        assertEquals(1, water.quads);
        assertEquals(63f - LodMeshBuilder.SINK - LodMeshBuilder.WATER_SINK, water.vertices.getFloat(4));
        assertEquals(160f / BlockTextureManager.getWaterTileSize(), water.vertices.getFloat(24));
        assertNotEquals(0, water.vertices.getInt(40), "water wraps inside its texture bounds");
    }

    @Test
    void glowingBlocksAndLavaReadTheirColourFromThePalette() {
        ByteBuffer dh = quads(2);
        top(dh, 0, 16, 40, 0, 16, LodMeshBuilder.LAVA_MATERIAL, 0xD0, 0x60, 0x10);
        top(dh, 16, 32, 70, 0, 16, LodMeshBuilder.ILLUMINATED_MATERIAL, 0xF0, 0xE0, 0x90);

        convertSplit(dh, quads(0), LodMeshBuilder.Clip.NONE, 0, 0);

        assertEquals(0, ground.quads);
        assertEquals(1, glow.quads, "lava glows at the terrain's emission");
        assertEquals(1, lamp.quads, "other blocks that give off light glow dimmer");
        assertEquals(0xFFFFFFFF, glow.vertices.getInt(32), "the vertex colour leaves the texel alone");
        assertEquals(LodPalette.u(0xD06010), glow.vertices.getFloat(24));
        assertEquals(LodPalette.v(0xD06010), glow.vertices.getFloat(28));
        assertEquals(LodPalette.u(0xF0E090), lamp.vertices.getFloat(24));
    }

    @Test
    void aGlowingBlockModelShowsItsTileInItsColourAndStillGlows() {
        ByteBuffer dh = quads(2);
        // A lantern's side in block 3, 70, 5, reading its own coordinates on tile 9 ...
        offsetVertex(dh, 3, 70, 5, 80, 0, 80, LodMeshBuilder.FLAG_MODEL_UV, 0, 255, 9,
                LodMeshBuilder.ILLUMINATED_MATERIAL, NORTH);
        offsetVertex(dh, 3, 70, 5, 176, 0, 80, LodMeshBuilder.FLAG_MODEL_UV, 255, 255, 9,
                LodMeshBuilder.ILLUMINATED_MATERIAL, NORTH);
        offsetVertex(dh, 3, 70, 5, 176, 144, 80, LodMeshBuilder.FLAG_MODEL_UV, 255, 0, 9,
                LodMeshBuilder.ILLUMINATED_MATERIAL, NORTH);
        offsetVertex(dh, 3, 70, 5, 80, 144, 80, LodMeshBuilder.FLAG_MODEL_UV, 0, 0, 9,
                LodMeshBuilder.ILLUMINATED_MATERIAL, NORTH);
        // ... and a far glowstone top the LOD mod left untextured.
        top(dh, 16, 17, 70, 0, 1, LodMeshBuilder.ILLUMINATED_MATERIAL, 0xF0, 0xE0, 0x90);
        dh.flip();
        LodGeometry geometry = LodGeometry.copyOf(List.of(dh), List.of());
        float[][] scales = new float[10][];
        java.util.Arrays.fill(scales, LodTiles.UNSCALED);
        LodGlowTiles glowTiles = new LodGlowTiles((tile, x, y) -> 0xFFFFFFFF);
        LodMeshBuilder.Bucket tiled = new LodMeshBuilder.Bucket(scales);
        LodMeshBuilder.Bucket lampTile = new LodMeshBuilder.Bucket(glowTiles, 0, scales);
        lamp.textured = lampTile;
        try {
            LodMeshBuilder.convert(geometry, LodMeshBuilder.Clip.NONE, 0, 0, tiled, tiled, water, tiled, glow, lamp);

            assertEquals(1, lampTile.quads, "the lantern shows its tile");
            assertEquals(1, lamp.quads, "the untextured top glows in its plain colour, as before");
            assertEquals(0, tiled.quads, "neither draws as plain ground");
            assertEquals(0xFFFFFFFF, lampTile.vertices.getInt(32), "the slot holds the colour");
            assertEquals(LodGlowTiles.u0(0), lampTile.vertices.getFloat(24), 1e-6f);
            assertEquals(LodGlowTiles.v0(0) + 0.999f * LodGlowTiles.TILE_V, lampTile.vertices.getFloat(28), 1e-6f);
            assertEquals(LodGlowTiles.boundsMin(0), lampTile.vertices.getInt(36));
            assertEquals(LodPalette.u(0xF0E090), lamp.vertices.getFloat(24));
            assertEquals(1, glowTiles.count());
        } finally {
            lamp.textured = null;
            tiled.release();
            lampTile.release();
            geometry.release();
        }
    }

    @Test
    void translucentBuffersBecomeGlassTintedByTheirHue() {
        ByteBuffer opaque = quads(1);
        top(opaque, 0, 16, 64, 0, 16, STONE, 0x50, 0x50, 0x50);
        ByteBuffer translucent = quads(2);
        top(translucent, 0, 16, 70, 0, 16, STONE, 0xC0, 0x30, 0x30);
        top(translucent, 0, 16, 60, 0, 16, LodMeshBuilder.WATER_MATERIAL, 0x20, 0x40, 0xC0);

        convertSplit(opaque, translucent, LodMeshBuilder.Clip.NONE, 0, 0);

        assertEquals(1, ground.quads);
        assertEquals(1, water.quads, "water stays water in the translucent buffer");
        assertEquals(1, glass.quads);
        int tint = LodPalette.glassTint(0xC03030);
        assertEquals(LodPalette.u(tint), glass.vertices.getFloat(24));
        assertEquals(LodPalette.v(tint), glass.vertices.getFloat(28));
    }

    @Test
    void aBlockModelsQuadKeepsItsCornersAndTileCoordinatesAndIsCutOut() {
        ByteBuffer dh = quads(1);
        // A flower's diagonal plane in block 3, 70, 5: corner to corner, a pixel in from each edge.
        offsetVertex(dh, 3, 70, 5, 16, 0, 16, LodMeshBuilder.FLAG_MODEL_UV, 0, 255, 9, STONE, NORTH);
        offsetVertex(dh, 3, 70, 5, 240, 0, 240, LodMeshBuilder.FLAG_MODEL_UV, 255, 255, 9, STONE, NORTH);
        offsetVertex(dh, 3, 70, 5, 240, 224, 240, LodMeshBuilder.FLAG_MODEL_UV, 255, 0, 9, STONE, NORTH);
        offsetVertex(dh, 3, 70, 5, 16, 224, 16, LodMeshBuilder.FLAG_MODEL_UV, 0, 0, 9, STONE, NORTH);
        dh.flip();
        LodGeometry geometry = LodGeometry.copyOf(List.of(dh), List.of());
        float[][] scales = new float[10][];
        java.util.Arrays.fill(scales, LodTiles.UNSCALED);
        LodMeshBuilder.Bucket tiled = new LodMeshBuilder.Bucket(scales);
        LodMeshBuilder.Bucket cutout = new LodMeshBuilder.Bucket(scales);
        try {
            LodMeshBuilder.convert(geometry, LodMeshBuilder.Clip.NONE, 0, 0, tiled, cutout, water, tiled, tiled, tiled);

            assertEquals(0, tiled.quads);
            assertEquals(1, cutout.quads, "a quad reading its own coordinates goes to the cutout material");
            assertEquals(3f + 16f / 256f, cutout.vertices.getFloat(0), 1e-6f);
            assertEquals(70f - LodMeshBuilder.SINK, cutout.vertices.getFloat(4), 1e-6f);
            assertEquals(5f + 240f / 256f, cutout.vertices.getFloat(64 + 8), 1e-6f);
            assertEquals(70f + 224f / 256f - LodMeshBuilder.SINK, cutout.vertices.getFloat(2 * 64 + 4), 1e-6f);
            // Diagonal: its normal lies in the horizontal plane, turned toward the north it is shaded as.
            assertEquals(0f, cutout.vertices.getFloat(16), 1e-6f);
            assertTrue(cutout.vertices.getFloat(20) < 0f, "turned to face north");
            assertEquals(LodTiles.u0(9), cutout.vertices.getFloat(24), 1e-6f);
            assertEquals(LodTiles.u0(9) + 0.999f * LodTiles.TILE_U, cutout.vertices.getFloat(64 + 24), 1e-6f);
            assertEquals(LodTiles.v0(9) + 0.999f * LodTiles.TILE_V, cutout.vertices.getFloat(28), 1e-6f);
            assertEquals(LodTiles.boundsMin(9), cutout.vertices.getInt(36));
        } finally {
            tiled.release();
            cutout.release();
            geometry.release();
        }
    }

    @Test
    void aModelsQuadReachingPastTheSectionCornerStaysBesideIt() {
        ByteBuffer dh = quads(1);
        // A flower in the section's corner block, offset a fifth of a block west: the LOD mod
        // writes the west corners as block -1 plus 205 / 256.
        offsetVertex(dh, -1, 70, 0, 205, 0, 16, LodMeshBuilder.FLAG_MODEL_UV, 0, 255, 0, STONE, NORTH);
        offsetVertex(dh, 0, 70, 0, 205, 0, 240, LodMeshBuilder.FLAG_MODEL_UV, 255, 255, 0, STONE, NORTH);
        offsetVertex(dh, 0, 70, 0, 205, 224, 240, LodMeshBuilder.FLAG_MODEL_UV, 255, 0, 0, STONE, NORTH);
        offsetVertex(dh, -1, 70, 0, 205, 224, 16, LodMeshBuilder.FLAG_MODEL_UV, 0, 0, 0, STONE, NORTH);

        convert(dh, LodMeshBuilder.Clip.NONE, 0, 0);

        assertEquals(1, ground.quads);
        assertEquals(-1f + 205f / 256f, minLocal(ground, 0), 1e-6f, "not 65535 blocks east");
        assertEquals(205f / 256f, maxLocal(ground, 0), 1e-6f);
        assertEquals(-1, LodMeshBuilder.cornerBlock((short) -1));
        assertEquals(32768, LodMeshBuilder.cornerBlock((short) 32768), "a section's far edge stays unsigned");
    }

    @Test
    void aLoweredWaterTopStandsWhereTheLodModLeftIt() {
        ByteBuffer dh = quads(1);
        // The LOD mod lowers a still water top to 14 / 16 of its block: one block down, 224 / 256 up.
        offsetVertex(dh, 1, 62, 0, 0, 224, 0, 0, 0, 0, 0, LodMeshBuilder.WATER_MATERIAL, UP);
        offsetVertex(dh, 1, 62, 1, 0, 224, 0, 0, 0, 0, 0, LodMeshBuilder.WATER_MATERIAL, UP);
        offsetVertex(dh, 0, 62, 1, 0, 224, 0, 0, 0, 0, 0, LodMeshBuilder.WATER_MATERIAL, UP);
        offsetVertex(dh, 0, 62, 0, 0, 224, 0, 0, 0, 0, 0, LodMeshBuilder.WATER_MATERIAL, UP);

        convert(dh, LodMeshBuilder.Clip.NONE, 0, 0);

        assertEquals(1, water.quads);
        assertEquals(62f + 224f / 256f - LodMeshBuilder.SINK, water.vertices.getFloat(4), 1e-6f,
                "not sunk again by the still-surface offset");
        assertEquals(1f, water.vertices.getFloat(16), 1e-6f, "up normal");
    }

    @Test
    void aQuadWithinABlockIsClippedWholeByTheChunkOfItsCentre() {
        ByteBuffer dh = quads(2);
        for (int x : new int[] {3, 40}) {
            offsetVertex(dh, x, 70, 5, 0, 128, 0, LodMeshBuilder.FLAG_MODEL_UV, 0, 0, 0, STONE, UP);
            offsetVertex(dh, x, 70, 5, 0, 128, 255, LodMeshBuilder.FLAG_MODEL_UV, 0, 255, 0, STONE, UP);
            offsetVertex(dh, x, 70, 5, 255, 128, 255, LodMeshBuilder.FLAG_MODEL_UV, 255, 255, 0, STONE, UP);
            offsetVertex(dh, x, 70, 5, 255, 128, 0, LodMeshBuilder.FLAG_MODEL_UV, 255, 0, 0, STONE, UP);
        }

        convert(dh, LodMeshBuilder.Clip.disk(0, 0, 1), 0, 0);

        assertEquals(1, ground.quads, "the block in chunk 0 gives way; the one in chunk 2 stays");
        assertEquals(40f, minLocal(ground, 0), 1e-6f);
    }

    @Test
    void theSignatureChangesOnlyWithTheChunksItRemoves() {
        LodMeshBuilder.Clip near = LodMeshBuilder.Clip.disk(0, 0, 4);
        assertEquals(0, near.signature(1024, 1024, 64), "a far section loses nothing");
        assertEquals(0, LodMeshBuilder.Clip.NONE.signature(0, 0, 64));
        assertEquals(near.signature(0, 0, 64), near.signature(0, 0, 64));
        assertNotEquals(near.signature(0, 0, 64), LodMeshBuilder.Clip.disk(1, 0, 4).signature(0, 0, 64));
        assertEquals(LodMeshBuilder.Clip.disk(10, 10, 1).signature(-64, -64, 64),
                LodMeshBuilder.Clip.disk(20, 20, 1).signature(-64, -64, 64));
    }

    @Test
    void theClipTellsASectionItCoversFromOneItCrosses() {
        LodMeshBuilder.Clip clip = LodMeshBuilder.Clip.disk(0, 0, 4);
        assertTrue(clip.covers(-32, -32, 64), "four chunks around the centre lie inside");
        assertTrue(clip.intersects(-32, -32, 64));
        assertFalse(clip.covers(0, 0, 128), "a section reaching past the radius is only crossed");
        assertTrue(clip.intersects(0, 0, 128));
        assertFalse(clip.intersects(64, 64, 16), "chunk 4, 4 lies outside a radius of 4");
        assertFalse(clip.intersects(1024, 1024, 64));
        assertFalse(LodMeshBuilder.Clip.NONE.covers(0, 0, 64));
        assertFalse(LodMeshBuilder.Clip.NONE.intersects(0, 0, 64));
        LodMeshBuilder.Clip holed = LodMeshBuilder.Clip.of(0, 0, 4, (x, z) -> x != 1 || z != 1);
        assertFalse(holed.covers(0, 0, 32), "a chunk Minecraft has not drawn keeps its LOD");
        assertTrue(holed.covers(-32, -32, 32));
        assertFalse(holed.clips(5, 0), "nothing past the window is clipped");
    }

    private void convert(ByteBuffer dh, LodMeshBuilder.Clip clip, int originX, int originZ) {
        dh.flip();
        LodGeometry geometry = LodGeometry.copyOf(List.of(dh), List.of());
        try {
            LodMeshBuilder.convert(geometry, clip, originX, originZ, ground, water);
        } finally {
            geometry.release();
        }
    }

    private void convertSplit(ByteBuffer opaque, ByteBuffer translucent, LodMeshBuilder.Clip clip,
                              int originX, int originZ) {
        opaque.flip();
        translucent.flip();
        LodGeometry geometry = LodGeometry.copyOf(List.of(opaque), List.of(translucent));
        try {
            LodMeshBuilder.convert(geometry, clip, originX, originZ, ground, ground, water, glass, glow, lamp);
        } finally {
            geometry.release();
        }
    }

    private static ByteBuffer quads(int count) {
        return ByteBuffer.allocate(count * LodMeshBuilder.DH_QUAD_BYTES).order(ByteOrder.LITTLE_ENDIAN);
    }

    private static void top(ByteBuffer dh, int x0, int x1, int y, int z0, int z1,
                            int material, int r, int g, int b) {
        vertex(dh, x1, y, z0, r, g, b, material, UP);
        vertex(dh, x1, y, z1, r, g, b, material, UP);
        vertex(dh, x0, y, z1, r, g, b, material, UP);
        vertex(dh, x0, y, z0, r, g, b, material, UP);
    }

    private static void side(ByteBuffer dh, int face, int x0, int x1, int y0, int y1, int z) {
        vertex(dh, x0, y0, z, 9, 9, 9, STONE, face);
        vertex(dh, x0, y1, z, 9, 9, 9, STONE, face);
        vertex(dh, x1, y1, z, 9, 9, 9, STONE, face);
        vertex(dh, x1, y0, z, 9, 9, 9, STONE, face);
    }

    private static void vertex(ByteBuffer dh, int x, int y, int z, int r, int g, int b,
                               int material, int face) {
        dh.putShort((short) x).putShort((short) y).putShort((short) z).putShort((short) 0xF0);
        dh.put((byte) r).put((byte) g).put((byte) b).put((byte) 255);
        dh.put((byte) material).put((byte) face).putShort((short) 0);
        dh.putLong(0L);
    }

    /** A vertex with offsets in 256ths, flags and texture coordinates in 255ths, as a block model's. */
    private static void offsetVertex(ByteBuffer dh, int x, int y, int z, int subX, int subY, int subZ,
                                     int flags, int u, int v, int tile, int material, int face) {
        dh.putShort((short) x).putShort((short) y).putShort((short) z).putShort((short) 0xF0);
        dh.put((byte) 0x40).put((byte) 0x40).put((byte) 0x40).put((byte) 255);
        dh.put((byte) material).put((byte) face).putShort((short) tile);
        dh.put((byte) subX).put((byte) subY).put((byte) subZ).put((byte) flags);
        dh.put((byte) u).put((byte) v).putShort((short) 0x7F7F);
    }

    private static float minLocal(LodMeshBuilder.Bucket bucket, int axisOffset) {
        float min = Float.MAX_VALUE;
        for (int v = 0; v < bucket.quads * 4; v++) {
            min = Math.min(min, bucket.vertices.getFloat(v * 64 + axisOffset));
        }
        return min;
    }

    private static float maxLocal(LodMeshBuilder.Bucket bucket, int axisOffset) {
        float max = -Float.MAX_VALUE;
        for (int v = 0; v < bucket.quads * 4; v++) {
            max = Math.max(max, bucket.vertices.getFloat(v * 64 + axisOffset));
        }
        return max;
    }
}
