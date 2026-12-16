/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.compat.physicsmod;

import net.fabricmc.loader.api.Version;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PhysicsModMixinPluginTest {
    @Test
    void supportsTheTestedReleaseIncludingBuildMetadata() throws Exception {
        assertTrue(PhysicsModMixinPlugin.supports(Version.parse("3.2.8")));
        assertTrue(PhysicsModMixinPlugin.supports(Version.parse("3.2.8+26.3")));
    }

    @Test
    void untestedAndPrereleaseVersionsLeaveTheBodiesToPhysicsMod() throws Exception {
        for (String version : new String[] {"3.2.7", "3.2.9", "3.3.0", "4.0.0", "3.2.8-beta",
                "development", "3.2.8.1"}) {
            assertFalse(PhysicsModMixinPlugin.supports(Version.parse(version)), version);
        }
    }

    @Test
    void absenceAppliesNoHooks() {
        var plugin = new PhysicsModMixinPlugin();
        plugin.onLoad("com.nvidia.rtxremix.minecraft.compat.physicsmod.mixin");
        assertFalse(plugin.shouldApplyMixin("net.diebuddies.render.MainRenderer", "MainRendererMixin"));
    }
}
