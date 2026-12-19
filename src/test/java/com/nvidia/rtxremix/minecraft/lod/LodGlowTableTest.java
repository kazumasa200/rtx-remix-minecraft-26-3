/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.lod;

import com.nvidia.rtxremix.minecraft.texture.BlockTextureManager;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LodGlowTableTest {

    /** A lantern-like sprite: a bright flame that glows fully and a grey frame that does not. */
    private static LodGlowTable lantern() {
        LodGlowTable table = new LodGlowTable();
        table.add(new BlockTextureManager.GlowTexels(
                new int[] {0xFFFFD27A, 0xFF4A4F55, 0x00000000},
                new byte[] {(byte) 255, 0, (byte) 255}));
        return table;
    }

    private static LodGlowTable.Sprite sprite(LodGlowTable table, int... rgb) {
        boolean[] counted = new boolean[rgb.length];
        java.util.Arrays.fill(counted, true);
        return table.likeliest(rgb, counted);
    }

    @Test
    void aColourOfTheSpriteGlowsAsItsTexelDoes() {
        LodGlowTable.Sprite lantern = sprite(lantern(), 0xFFD27A);
        assertEquals(1f, lantern.glow(0xFFD27A), 1e-6);
        assertEquals(0f, lantern.glow(0x4A4F55), 1e-6);
    }

    @Test
    void aCopyRoundedOffTheSpritesColourStillFindsIt() {
        LodGlowTable.Sprite lantern = sprite(lantern(), 0xFED37B);
        assertEquals(1f, lantern.glow(0xFED37B), 1e-6, "one off on every channel");
        assertEquals(0f, lantern.glow(0x4C4D55), 1e-6, "two off");
        assertTrue(Float.isNaN(lantern.glow(0x4D4F55)), "three off is another colour");
    }

    @Test
    void aColourNoSpriteHoldsTellsNoSpriteAndAClearTexelIsNoColour() {
        LodGlowTable table = lantern();
        assertNull(sprite(table, 0x10A040));
        assertNull(sprite(table, 0x000000), "the clear texel was left out");
        assertEquals(2, table.size());
    }

    @Test
    void aColourASpriteHoldsTwiceGlowsAtItsStrongest() {
        LodGlowTable table = new LodGlowTable();
        table.add(new int[] {0xFF808080, 0xFF808080, 0xFF808080, 0xFF101010}, new byte[] {0, (byte) 128, 64, (byte) 255});
        assertEquals(128 / 255f, sprite(table, 0x808080).glow(0x808080), 1e-6);
    }

    @Test
    void theNearestColourWinsOverAFartherOne() {
        LodGlowTable table = new LodGlowTable();
        table.add(new int[] {0xFF808080, 0xFF838383}, new byte[] {(byte) 255, 0});
        LodGlowTable.Sprite grey = sprite(table, 0x808080);
        assertEquals(0f, grey.glow(0x828282), 1e-6);
        assertEquals(1f, grey.glow(0x818181), 1e-6);
    }

    @Test
    void aColourOneOffAGlowingOneGlowsThoughItIsOneThatDoesNot() {
        // An end rod's rod and base: a rod texel the copy rounded one off lands on the base's colour.
        LodGlowTable table = new LodGlowTable();
        table.add(new int[] {0xFFE0D7C7, 0xFFDFD7C8, 0xFF5F5A55}, new byte[] {(byte) 226, 0, 0});
        LodGlowTable.Sprite rod = sprite(table, 0xDFD7C8);

        assertEquals(1f, rod.glow(0xDFD7C8), 1e-6);
        assertEquals(0f, rod.glow(0x5F5A55), 1e-6);
    }

    @Test
    void aSpriteGlowsAtItsBrightestAsAWholeCopyDid() {
        // A froglight's map: a quarter everywhere; a lantern's frame stays dark beside its flame.
        LodGlowTable table = new LodGlowTable();
        table.add(new int[] {0xFFF0E0A0, 0xFFC0B080}, new byte[] {70, 70});
        table.add(new int[] {0xFF3E4453, 0xFFF9C966}, new byte[] {0, (byte) 247});

        assertEquals(1f, sprite(table, 0xF0E0A0, 0xC0B080).glow(0xC0B080), 1e-6);
        LodGlowTable.Sprite lantern = sprite(table, 0x3E4453, 0xF9C966);
        assertEquals(1f, lantern.glow(0xF9C966), 1e-6);
        assertEquals(0f, lantern.glow(0x3E4453), 1e-6);
    }

    @Test
    void aSpriteThatGlowsOnlyFaintlyIsLeftOutAndItsCopyGlowsWhole() {
        LodGlowTable table = new LodGlowTable();
        assertFalse(table.add(new int[] {0xFF808080, 0xFF404040}, new byte[] {10, 0}));
        assertEquals(0, table.size());
        assertNull(sprite(table, 0x808080));
    }

    @Test
    void aTieFallsToTheSpriteWithFewerColours() {
        // A furnace's top beside its lit front, which holds the top's colours and more.
        LodGlowTable table = new LodGlowTable();
        table.add(new int[] {0xFF606060, 0xFF707070, 0xFFF0A040}, new byte[] {(byte) 255, (byte) 255, (byte) 255});
        table.addDark(new int[] {0xFF606060, 0xFF707070});

        assertEquals(0f, sprite(table, 0x606060, 0x707070).glow(0x606060), 1e-6);
    }

    @Test
    void anotherSpritesColourDoesNotDarkenATexelOneOffItsOwn() {
        // A 128x pack holds so many colours that a lamp texel the copy rounded one off its own
        // lands on another sprite's colour exactly, one that does not glow.
        LodGlowTable table = new LodGlowTable();
        table.add(new int[] {0xFFE0C080, 0xFFF0D090}, new byte[] {(byte) 255, (byte) 255});
        table.addDark(new int[] {0xFFE1C181, 0xFF303030});

        LodGlowTable.Sprite lamp = sprite(table, 0xE1C181, 0xF0D090, 0xF0D090);

        assertEquals(1f, lamp.glow(0xE1C181), 1e-6);
        assertEquals(1f, lamp.glow(0xF0D090), 1e-6);
    }
}
