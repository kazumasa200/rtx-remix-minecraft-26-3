/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.asset;

import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;

/**
 * Upstream's expected bytes, worked by hand from the runtime's own conversion of a DirectX normal
 * map: decode each channel as c / 255 * 2 - 1, negate y, then u = (x + y) / s and v = (x - y) / s
 * with s = |x| + |y| + max(z, 0), each stored as floor((t * 0.5 + 0.5) * 255 + 0.5).
 */
class OctahedralNormalsTest {
    private static byte[] encode(int width, int height, int... rgba) {
        ByteBuffer in = ByteBuffer.allocateDirect(rgba.length);
        for (int i = 0; i < rgba.length; i++) in.put(i, (byte) rgba[i]);
        ByteBuffer out = ByteBuffer.allocateDirect(rgba.length / 2);
        OctahedralNormals.encode(in, out, width, height);
        byte[] bytes = new byte[rgba.length / 2];
        out.get(0, bytes);
        return bytes;
    }

    private static byte[] rg(int... bytes) {
        byte[] out = new byte[bytes.length];
        for (int i = 0; i < bytes.length; i++) out[i] = (byte) bytes[i];
        return out;
    }

    @Test
    void aFlatNormalSitsAtTheCentre() {
        assertArrayEquals(rg(128, 128), encode(1, 1, 128, 128, 255, 255));
    }

    @Test
    void aNormalLeaningAlongXMovesBothCoordinatesTogether() {
        // x = 1, y = -0.0039, z = 1: u = 0.4971, v = 0.5010.
        assertArrayEquals(rg(191, 191), encode(1, 1, 255, 128, 255, 255));
    }

    @Test
    void directXGreenPointsDownSoItIsNegated() {
        // x = 0.0039, y = 1 after negation, z = 0.0039: u = 0.9961, v = -0.9883.
        assertArrayEquals(rg(255, 1), encode(1, 1, 128, 0, 128, 255));
    }

    @Test
    void aNormalBelowTheSurfaceIsEncodedAsIfItLayInIt() {
        // x = 0.0039, y = -0.0039, z = -1 clamps to 0: u = 0, v = 1.
        assertArrayEquals(rg(128, 255), encode(1, 1, 128, 128, 0, 255));
    }

    @Test
    void everyRowIsEncodedInItsPlace() {
        assertArrayEquals(rg(128, 128, 255, 1, 128, 255, 191, 191), encode(2, 2,
                128, 128, 255, 0, 128, 0, 128, 0,
                128, 128, 0, 0, 255, 128, 255, 0));
    }
}
