/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.compat.physicsmod;

import com.nvidia.rtxremix.minecraft.terrain.capture.BlockQuadEmitter;
import net.diebuddies.physics.snow.SnowSearcher;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SnowyBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Keeps Physics Mod's snow in the path-traced terrain (#35). Physics Mod cancels the block
 * renderer for its snow blocks and snow-covered grass and draws its own snow mesh, which only
 * lies over the Remix image; left out, a snowfield would have no ground for shadows, light
 * and reflections. Any Physics Mod release: one whose snow test is not the one this mod was
 * built against falls back to vanilla's snow blocks.
 */
public final class PhysicsModSnow {
    private static final Logger LOGGER = LoggerFactory.getLogger(PhysicsModSnow.class);
    private static volatile boolean physicsModTest = true;

    private PhysicsModSnow() { }

    public static void register() {
        BlockQuadEmitter.drawDespiteHooks(PhysicsModSnow::isSnow);
    }

    private static boolean isSnow(BlockState state) {
        if (physicsModTest) {
            try {
                return SnowSearcher.isPhysicsSnow(state);
            } catch (LinkageError changed) {
                physicsModTest = false;
                LOGGER.warn("Physics Mod's snow test is not the one this mod was built against; "
                        + "vanilla's snow blocks stay in the path-traced terrain", changed);
            }
        }
        return state.is(Blocks.SNOW) || state.is(Blocks.SNOW_BLOCK) || state.is(Blocks.POWDER_SNOW)
                || state.getBlock() instanceof SnowyBlock && state.getValue(SnowyBlock.SNOWY);
    }
}
