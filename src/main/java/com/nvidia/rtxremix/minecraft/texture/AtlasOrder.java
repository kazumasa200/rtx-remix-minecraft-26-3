/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.texture;

import com.mojang.blaze3d.platform.NativeImage;
import com.nvidia.rtxremix.minecraft.mixin.SpriteContentsAccessor;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.IntBinaryOperator;
import net.minecraft.client.renderer.texture.SpriteContents;
import net.minecraft.client.renderer.texture.Stitcher;

/**
 * Puts sprites of like colour side by side in an atlas.
 *
 * <p>The runtime mips the whole atlas by halving it, so past the mip where a sprite is one texel
 * ({@link AtlasPadding}) a texel averages the sprites around it. Ground seen far off at a shallow
 * angle reads those mips. Packed by name, grass sat among brown and red sprites and turned brown
 * in the distance. Sprites of one size can trade places, so this takes the stitcher's slots and
 * hands them out again: slots in Z-order, where every 4, 16 and 64 in a row fill a square, and
 * sprites by {@link #key}, so that the squares a mip averages hold colours close to each other.
 *
 * <p>Collects what {@code Stitcher.gatherSprites} reports, then reports it on to another loader.
 */
public final class AtlasOrder<T extends Stitcher.Entry> implements Stitcher.SpriteLoader<T> {

    private record Slot<T>(T entry, int x, int y, int padding) {
    }

    private final Map<Long, List<Slot<T>>> slotsBySize = new LinkedHashMap<>();

    @Override
    public void load(T entry, int x, int y, int padding) {
        slotsBySize.computeIfAbsent((long) entry.width() << 32 | entry.height(), size -> new ArrayList<>())
                .add(new Slot<>(entry, x, y, padding));
    }

    /** Reports every sprite collected to {@code loader}, each in the slot its colour gives it. */
    public void loadInto(Stitcher.SpriteLoader<T> loader) {
        for (List<Slot<T>> slots : slotsBySize.values()) {
            record Keyed<T>(T entry, long key) {
            }
            List<Keyed<T>> entries = new ArrayList<>(slots.size());
            for (Slot<T> slot : slots) entries.add(new Keyed<>(slot.entry, key(slot.entry)));
            entries.sort(Comparator.comparingLong(Keyed::key)); // stable: like colours stay in the order of names
            slots.sort(Comparator.comparingLong(slot -> interleave(slot.y, slot.x, 0, 2)));
            for (int i = 0; i < slots.size(); i++) {
                Slot<T> slot = slots.get(i);
                loader.load(entries.get(i).entry, slot.x, slot.y, slot.padding);
            }
        }
    }

    private static long key(Stitcher.Entry entry) {
        if (!(entry instanceof SpriteContents contents)) return 0;
        NativeImage image = ((SpriteContentsAccessor) contents).getImage();
        return key(image::getPixelABGR, contents.width(), contents.height());
    }

    /**
     * Where a sprite belongs in the order: opaque sprites first, then the others by how much of them
     * is clear, since clear texels thin a mip's alpha; in each, greys by brightness, then colours
     * by a Z-order through the colour cube. Greys keep to themselves because the game tints grass
     * and leaves from grey sprites, where any other hue shows.
     */
    static long key(IntBinaryOperator abgr, int width, int height) {
        // A 32nd of a side is close enough for a mean, and keeps a 512x pack's sprites quick.
        int step = Math.max(1, Math.min(width, height) / 32);
        long red = 0, green = 0, blue = 0, alpha = 0, count = 0;
        boolean opaque = true;
        for (int y = 0; y < height; y += step) {
            for (int x = 0; x < width; x += step) {
                int texel = abgr.applyAsInt(x, y);
                int a = texel >>> 24;
                red += (long) (texel & 0xFF) * a;
                green += (long) (texel >> 8 & 0xFF) * a;
                blue += (long) (texel >> 16 & 0xFF) * a;
                alpha += a;
                count++;
                opaque &= a == 255;
            }
        }
        long clear = opaque ? 0 : 1 + (255 - alpha / count) / 64;
        if (alpha == 0) return clear << 32;
        int r = (int) (red / alpha), g = (int) (green / alpha), b = (int) (blue / alpha);
        int brightest = Math.max(r, Math.max(g, b));
        boolean grey = brightest - Math.min(r, Math.min(g, b)) < Math.max(10, brightest * 3 / 25);
        return clear << 32 | (grey ? brightest : 1L << 31 | interleave(r, g, b, 3));
    }

    /** The bits of {@code a}, {@code b} and, for three, {@code c} in turn, highest first. */
    private static long interleave(int a, int b, int c, int parts) {
        long bits = 0;
        for (int bit = parts == 3 ? 7 : 15; bit >= 0; bit--) {
            bits = bits << 1 | a >> bit & 1;
            bits = bits << 1 | b >> bit & 1;
            if (parts == 3) bits = bits << 1 | c >> bit & 1;
        }
        return bits;
    }
}
