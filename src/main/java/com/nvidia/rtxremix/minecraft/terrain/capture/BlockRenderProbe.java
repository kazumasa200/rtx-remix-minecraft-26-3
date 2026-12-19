/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.terrain.capture;

/**
 * A block renderer the terrain capture calls to learn whether other mods' hooks at its head
 * let a block through (#35). The renderer's last hook at its head answers a raised probe and
 * cancels the call; a hook before it that cancels the block leaves the probe unanswered. The
 * flag lives on the renderer, which each build thread owns, so a call that is no probe pays a
 * field read.
 */
public interface BlockRenderProbe {
    /** Raises the probe for the next call into this renderer. */
    void rtxremix$beginProbe();

    /** Lowers the probe and tells whether the call since {@link #rtxremix$beginProbe} reached the last hook. */
    boolean rtxremix$endProbe();
}
