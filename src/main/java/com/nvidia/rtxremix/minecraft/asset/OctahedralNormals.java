/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.asset;

import java.nio.ByteBuffer;

/**
 * Encodes a DirectX normal map in the two-channel octahedral form the runtime's materials read,
 * with the runtime's own arithmetic. The runtime does this conversion itself for a texture handed
 * over as a DirectX normal map, and then refuses new pixels for it; encoded here, the texture can
 * be overwritten like any other ({@link SpareTextures}, upstream #172).
 */
final class OctahedralNormals {
    private OctahedralNormals() {
    }

    /**
     * @param rgba DirectX normal map, four bytes per pixel; alpha is ignored
     * @param out  receives two bytes per pixel, for {@code RG8_UNORM} with purpose {@code NORMAL_OTH}
     */
    static void encode(ByteBuffer rgba, ByteBuffer out, int width, int height) {
        byte[] row = new byte[width * 4];
        byte[] encoded = new byte[width * 2];
        for (int y = 0; y < height; y++) {
            rgba.get(y * row.length, row);
            encodeRow(row, encoded);
            out.put(y * encoded.length, encoded);
        }
    }

    static void encodeRow(byte[] rgba, byte[] out) {
        for (int pixel = 0; pixel < out.length / 2; pixel++) {
            float x = ((rgba[pixel * 4] & 0xFF) / 255.0f) * 2.0f - 1.0f;
            // DirectX green points down the texture.
            float y = -(((rgba[pixel * 4 + 1] & 0xFF) / 255.0f) * 2.0f - 1.0f);
            float z = ((rgba[pixel * 4 + 2] & 0xFF) / 255.0f) * 2.0f - 1.0f;

            float sum = Math.abs(x) + Math.abs(y) + Math.max(z, 0.0f);
            float u = 0.0f;
            float v = 0.0f;
            if (sum != 0.0f) {
                // Summing before dividing keeps rounding from pushing a coordinate outside [0, 1].
                u = (x + y) / sum;
                v = (x - y) / sum;
            }
            out[pixel * 2] = unorm8(u * 0.5f + 0.5f);
            out[pixel * 2 + 1] = unorm8(v * 0.5f + 0.5f);
        }
    }

    private static byte unorm8(float value) {
        return (byte) (int) Math.floor(value * 255.0f + 0.5f);
    }
}
