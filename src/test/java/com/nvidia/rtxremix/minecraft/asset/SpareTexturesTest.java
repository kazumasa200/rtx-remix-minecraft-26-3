/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.asset;

import com.nvidia.rtxremix.TextureFormat;
import com.nvidia.rtxremix.TextureFromMemoryInfo;
import com.nvidia.rtxremix.TexturePurpose;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SpareTexturesTest {
    private static final ByteBuffer PIXELS = ByteBuffer.allocateDirect(16);

    private static final class Recorder implements SpareTextures.Runtime {
        final List<Long> overwritten = new ArrayList<>();
        final List<Long> destroyed = new ArrayList<>();
        boolean refuse;

        @Override
        public void overwrite(long handle, SpareTextures.Shape shape, ByteBuffer pixels) {
            if (refuse) throw new IllegalStateException("refused");
            overwritten.add(handle);
        }

        @Override
        public void destroy(long handle) {
            destroyed.add(handle);
        }
    }

    private final Recorder runtime = new Recorder();
    private final SpareTextures spares = new SpareTextures(runtime);

    private static SpareTextures.Shape rgba(int width, int purpose, int flags) {
        return new SpareTextures.Shape(width, 16, TextureFormat.RGBA8_UNORM, purpose, flags);
    }

    @Test
    void aTextureOfTheSameShapeOverwritesTheOldestSpareAndTakesIt() {
        SpareTextures.Shape shape = rgba(16, TexturePurpose.COLOR, 0);
        spares.park(shape, 7);
        spares.park(shape, 8);

        assertEquals(7, spares.reuse(rgba(16, TexturePurpose.COLOR, 0), PIXELS));
        assertEquals(8, spares.reuse(shape, PIXELS));
        assertEquals(0, spares.reuse(shape, PIXELS));
        assertEquals(List.of(7L, 8L), runtime.overwritten);
        assertEquals(List.of(), runtime.destroyed);
    }

    @Test
    void aSpareOfAnotherShapeIsLeftAlone() {
        spares.park(rgba(16, TexturePurpose.COLOR, 0), 7);

        assertEquals(0, spares.reuse(rgba(32, TexturePurpose.COLOR, 0), PIXELS));
        assertEquals(0, spares.reuse(rgba(16, TexturePurpose.DATA, 0), PIXELS));
        assertEquals(0, spares.reuse(rgba(16, TexturePurpose.COLOR, TextureFromMemoryInfo.NO_MIPMAPS), PIXELS));
        assertEquals(List.of(), runtime.overwritten);
    }

    @Test
    void aNormalMapTheRuntimeConvertsIsDestroyedSinceItTakesNoNewPixels() {
        SpareTextures.Shape shape = rgba(16, TexturePurpose.NORMAL_OGL, 0);
        spares.park(shape, 7);

        assertEquals(List.of(7L), runtime.destroyed);
        assertEquals(0, spares.reuse(shape, PIXELS));
    }

    @Test
    void aRefusedOverwriteDestroysTheSpareAndLeavesTheCallerToCreate() {
        SpareTextures.Shape shape = rgba(16, TexturePurpose.COLOR, 0);
        spares.park(shape, 7);
        runtime.refuse = true;

        assertEquals(0, spares.reuse(shape, PIXELS));
        assertEquals(List.of(7L), runtime.destroyed);
    }

    @Test
    void shutdownDestroysEverySpare() {
        spares.park(rgba(16, TexturePurpose.COLOR, 0), 7);
        spares.park(rgba(32, TexturePurpose.COLOR, 0), 8);
        spares.destroyAll();

        assertEquals(List.of(7L, 8L), runtime.destroyed.stream().sorted().toList());
        assertEquals(0, spares.reuse(rgba(16, TexturePurpose.COLOR, 0), PIXELS));
    }
}
