/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.texture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.client.renderer.texture.Stitcher;
import net.minecraft.resources.Identifier;
import org.junit.jupiter.api.Test;

class AtlasOrderTest {

    private record Entry(String path, int width, int height) implements Stitcher.Entry {
        @Override
        public Identifier name() {
            return Identifier.withDefaultNamespace(path);
        }
    }

    private static long flat(int red, int green, int blue, int alpha) {
        return AtlasOrder.key((x, y) -> alpha << 24 | blue << 16 | green << 8 | red, 16, 16);
    }

    @Test
    void greysStandTogetherByBrightnessAheadOfColours() {
        long black = flat(8, 10, 15, 255);
        long grass = flat(138, 138, 138, 255);
        long stone = flat(125, 125, 126, 255);
        long redstone = flat(175, 24, 5, 255);

        assertTrue(black < stone && stone < grass, "greys run by brightness");
        assertTrue(grass < redstone, "no colour stands between greys");
    }

    @Test
    void whatIsClearStandsApartFromWhatIsNot() {
        long opaque = flat(255, 0, 0, 255);
        long tinted = flat(10, 10, 10, 200);
        long glass = flat(10, 10, 10, 20);

        assertTrue(opaque < tinted && tinted < glass);
    }

    /** The colour under clear texels is whatever the painter left there, and no one sees it. */
    @Test
    void clearTexelsDoNotCountTowardTheColour() {
        long half = AtlasOrder.key((x, y) -> x < 8 ? 0xFF3C8CDC : 0, 16, 16);
        long halfOnWhite = AtlasOrder.key((x, y) -> x < 8 ? 0xFF3C8CDC : 0x00FFFFFF, 16, 16);

        assertEquals(half, halfOnWhite);
    }

    @Test
    void everySpriteGetsOneSlotOfItsOwnSizeAndSlotsFillSquares() {
        AtlasOrder<Entry> order = new AtlasOrder<>();
        Set<String> slots = new HashSet<>();
        for (int i = 0; i < 16; i++) {
            order.load(new Entry("small" + i, 16, 16), i % 8 * 16, i / 8 * 16, 0);
            slots.add(i % 8 * 16 + "," + i / 8 * 16);
        }
        order.load(new Entry("wide", 32, 16), 0, 64, 0);
        List<String> names = new ArrayList<>();
        List<int[]> at = new ArrayList<>();
        Set<String> taken = new HashSet<>();

        order.loadInto((entry, x, y, padding) -> {
            if (entry.width() == 32) {
                assertEquals("wide 0,64", entry.path() + " " + x + "," + y);
                return;
            }
            names.add(entry.path());
            at.add(new int[]{x, y});
            taken.add(x + "," + y);
        });

        assertEquals(slots, taken);
        assertEquals(16, new HashSet<>(names).size());
        for (int first = 0; first < 16; first += 4) {
            Set<String> square = new HashSet<>();
            for (int i = first; i < first + 4; i++) square.add(at.get(i)[0] / 32 + "," + at.get(i)[1] / 32);
            assertEquals(1, square.size(), "four in a row share the texel of the next mip");
        }
    }
}
