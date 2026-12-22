/*
 * SPDX-FileCopyrightText: Copyright (c) 2024-2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix;

import java.nio.ByteBuffer;

/**
 * Information for creating a texture from raw pixel data in memory.
 */
public class TextureFromMemoryInfo {
    /** {@code REMIXAPI_TEXTURE_FROM_MEMORY_BIT_NO_MIPMAPS}: Remix keeps mip 0 alone. */
    public static final int NO_MIPMAPS = 1 << 0;

    public long hash;
    public ByteBuffer pixelData;
    public int width;
    public int height;
    public int format;
    public int purpose;
    /** {@code remixapi_TextureFromMemoryFlags}; 0 has Remix generate every mip. */
    public int flags;

    public TextureFromMemoryInfo() {}

    public static class Builder {
        private long hash;
        private ByteBuffer pixelData;
        private int width;
        private int height;
        private int format = TextureFormat.RGBA8_SRGB;
        private int purpose = TexturePurpose.COLOR;
        private int flags;

        public Builder hash(long hash) {
            this.hash = hash;
            return this;
        }

        public Builder pixelData(ByteBuffer data) {
            this.pixelData = data;
            return this;
        }

        public Builder size(int width, int height) {
            this.width = width;
            this.height = height;
            return this;
        }

        public Builder format(int format) {
            this.format = format;
            return this;
        }

        public Builder purpose(int purpose) {
            this.purpose = purpose;
            return this;
        }

        public Builder flags(int flags) {
            this.flags = flags;
            return this;
        }

        public TextureFromMemoryInfo build() {
            TextureFromMemoryInfo info = new TextureFromMemoryInfo();
            info.hash = this.hash;
            info.pixelData = this.pixelData;
            info.width = this.width;
            info.height = this.height;
            info.format = this.format;
            info.purpose = this.purpose;
            info.flags = this.flags;
            return info;
        }
    }

    public static Builder builder() {
        return new Builder();
    }
}
