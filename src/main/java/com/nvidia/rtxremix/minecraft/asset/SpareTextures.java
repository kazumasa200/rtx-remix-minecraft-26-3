/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.asset;

import com.nvidia.rtxremix.RemixAPI;
import com.nvidia.rtxremix.TextureBatchEntry;
import com.nvidia.rtxremix.TextureFormat;
import com.nvidia.rtxremix.TexturePatch;
import com.nvidia.rtxremix.TexturePatchInfo;
import com.nvidia.rtxremix.TexturePurpose;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.ByteBuffer;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;

/**
 * Native textures whose owner is done with them, kept so the next texture of the same shape
 * overwrites one instead of adding another.
 *
 * <p>Once a material has used a texture, the runtime keeps that texture's image for as long as it
 * runs, even after the texture is destroyed (upstream #172). A resource reload, a change of
 * dimension and the end of a rain each destroy textures that are soon created again, and each time
 * left another copy of them in GPU memory.
 *
 * <p>shortcut: a spare is never given back while the game runs, since destroying it frees nothing;
 * bound them once the runtime frees a destroyed texture's image.
 *
 * <p>Render thread only.
 */
final class SpareTextures {
    private static final Logger LOGGER = LoggerFactory.getLogger(SpareTextures.class);

    /** What two textures must share for one to be overwritten with the other's pixels. */
    record Shape(int width, int height, int format, int purpose, int flags) {
        /** Whether the runtime takes new pixels: not for a normal map that it converts itself. */
        boolean overwritable() {
            return purpose != TexturePurpose.NORMAL_DX && purpose != TexturePurpose.NORMAL_OGL;
        }
    }

    /** The runtime calls behind a spare; each throws when the runtime refuses. */
    interface Runtime {
        void overwrite(long handle, Shape shape, ByteBuffer pixels);

        void destroy(long handle);
    }

    private final Runtime runtime;
    /** Oldest first, so textures destroyed and created in one order mostly meet their old selves. */
    private final Map<Shape, ArrayDeque<Long>> spares = new HashMap<>();

    SpareTextures(Runtime runtime) {
        this.runtime = runtime;
    }

    static SpareTextures forApi(RemixAPI api) {
        return new SpareTextures(new Runtime() {
            @Override
            public void overwrite(long handle, Shape shape, ByteBuffer pixels) {
                TexturePatch patch = new TexturePatch();
                patch.width = shape.width();
                patch.height = shape.height();
                patch.pixelData = pixels;
                patch.rowPitch = shape.width() * bytesPerPixel(shape.format());
                patch.format = shape.format();
                TextureBatchEntry entry = new TextureBatchEntry();
                entry.handle = handle;
                entry.patches = new TexturePatch[] {patch};
                TexturePatchInfo info = new TexturePatchInfo();
                info.entries = new TextureBatchEntry[] {entry};
                api.updateTextureFromMemory(info);
            }

            @Override
            public void destroy(long handle) {
                api.destroyTexture(handle);
            }
        });
    }

    /** Takes a texture its owner is done with. */
    void park(Shape shape, long handle) {
        if (shape.overwritable()) {
            spares.computeIfAbsent(shape, key -> new ArrayDeque<>()).addLast(handle);
        } else {
            runtime.destroy(handle);
        }
    }

    /** Writes {@code pixels} into a spare of {@code shape} and returns its handle, or 0 for the caller to create one. */
    long reuse(Shape shape, ByteBuffer pixels) {
        ArrayDeque<Long> matching = spares.get(shape);
        if (matching == null || matching.isEmpty()) return 0;
        long handle = matching.removeFirst();
        try {
            runtime.overwrite(handle, shape, pixels);
            return handle;
        } catch (RuntimeException e) {
            LOGGER.warn("Could not overwrite a spare {}; creating a texture: {}", shape, e.getMessage());
            destroy(handle);
            return 0;
        }
    }

    void destroyAll() {
        for (ArrayDeque<Long> matching : spares.values()) {
            for (long handle : matching) destroy(handle);
        }
        spares.clear();
    }

    private void destroy(long handle) {
        try {
            runtime.destroy(handle);
        } catch (RuntimeException e) {
            LOGGER.warn("Failed to destroy a spare texture: {}", e.getMessage());
        }
    }

    static int bytesPerPixel(int format) {
        return switch (format) {
            case TextureFormat.R8_UNORM -> 1;
            case TextureFormat.RG8_UNORM -> 2;
            case TextureFormat.RGBA8_UNORM, TextureFormat.RGBA8_SRGB,
                    TextureFormat.BGRA8_UNORM, TextureFormat.BGRA8_SRGB, TextureFormat.R32_SFLOAT -> 4;
            case TextureFormat.RGBA16_SFLOAT -> 8;
            case TextureFormat.RGBA32_SFLOAT -> 16;
            default -> throw new IllegalArgumentException("unknown texture format " + format);
        };
    }
}
