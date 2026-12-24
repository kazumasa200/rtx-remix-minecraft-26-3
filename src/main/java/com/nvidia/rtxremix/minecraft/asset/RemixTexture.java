/*
 * SPDX-FileCopyrightText: Copyright (c) 2024-2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.asset;

import com.nvidia.rtxremix.RemixAPI;
import com.nvidia.rtxremix.TextureFormat;
import com.nvidia.rtxremix.TextureFromMemoryInfo;
import com.nvidia.rtxremix.TexturePurpose;
import com.nvidia.rtxremix.minecraft.util.DirectBufferPool;

import java.lang.ref.Reference;
import java.nio.ByteBuffer;

/**
 * Wraps a single Remix texture resource backed by pixel data in memory.
 *
 * <p>Create via {@link RemixTextureStore#create(RemixAssetBase)}.
 * Destroy via the public {@link #destroy()} method. The native texture may be one that
 * another texture of the same shape was destroyed with, see {@link SpareTextures}.
 */
public class RemixTexture extends RemixAssetBase {

    private SpareTextures.Shape shape;
    private ByteBuffer pixelData;

    public RemixTexture(int width, int height, int format, int purpose, ByteBuffer pixelData) {
        this(width, height, format, purpose, pixelData, 0);
    }

    /** @param flags {@link TextureFromMemoryInfo#flags} */
    public RemixTexture(int width, int height, int format, int purpose, ByteBuffer pixelData, int flags) {
        this.shape = new SpareTextures.Shape(width, height, format, purpose, flags);
        this.pixelData = pixelData;
    }

    @Override
    protected long doCreate(RemixAPI api, long hash) {
        if (shape.purpose() == TexturePurpose.NORMAL_DX && shape.format() == TextureFormat.RGBA8_UNORM) {
            encodeNormals();
        }
        long spare = RemixTextureStore.get().spares().reuse(shape, pixelData);
        if (spare != 0) return spare;

        TextureFromMemoryInfo info = new TextureFromMemoryInfo();
        info.hash = hash;
        info.width = shape.width();
        info.height = shape.height();
        info.format = shape.format();
        info.purpose = shape.purpose();
        info.pixelData = pixelData;
        info.flags = shape.flags();

        long result = api.createTextureFromMemory(info);
        Reference.reachabilityFence(pixelData);
        return result;
    }

    private void encodeNormals() {
        ByteBuffer encoded = DirectBufferPool.acquire(shape.width() * shape.height() * 2);
        OctahedralNormals.encode(pixelData, encoded, shape.width(), shape.height());
        DirectBufferPool.release(pixelData);
        pixelData = encoded;
        shape = new SpareTextures.Shape(shape.width(), shape.height(),
                TextureFormat.RG8_UNORM, TexturePurpose.NORMAL_OTH, shape.flags());
    }

    @Override
    protected void doDestroy(RemixAPI api, long handle) {
        RemixTextureStore.get().spares().park(shape, handle);
    }

    @Override
    protected void doDisposeData() {
        DirectBufferPool.release(pixelData);
        pixelData = null;
    }

    @Override
    protected String typeName() {
        return "RemixTexture";
    }
}
