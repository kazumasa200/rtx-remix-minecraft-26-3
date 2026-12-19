/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.texture;

/**
 * The runtime's two-channel normal encoding, {@code TexturePurpose.NORMAL_OTH}: with p a
 * normal's x and y over the sum of its absolute components, a texel holds
 * (p.x + p.y, p.x - p.y), each mapped from [-1, 1] to a byte. Written as p itself, the
 * runtime read every water normal mirrored across a diagonal and at 0.7 of its slope, which
 * showed as blotchy reflections on open water at low angles (upstream #161).
 */
final class OctahedralNormal {

    private OctahedralNormal() {
    }

    /** Writes the normal whose octahedral projection is {@code (px, py)} at {@code at} and the byte after it. */
    static void put(byte[] out, int at, float px, float py) {
        out[at] = toByte(px + py);
        out[at + 1] = toByte(px - py);
    }

    /** The projection's x of the normal a texel's two bytes hold. */
    static float x(byte first, byte second) {
        return (unit(first) + unit(second)) * 0.5f;
    }

    /** The projection's y of the normal a texel's two bytes hold. */
    static float y(byte first, byte second) {
        return (unit(first) - unit(second)) * 0.5f;
    }

    private static float unit(byte component) {
        return (component & 0xFF) / 127.5f - 1f;
    }

    private static byte toByte(float value) {
        return (byte) Math.round((value * 0.5f + 0.5f) * 255f);
    }
}
