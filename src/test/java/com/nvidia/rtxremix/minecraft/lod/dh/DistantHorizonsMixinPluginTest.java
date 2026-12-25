/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.lod.dh;

import net.fabricmc.loader.api.Version;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DistantHorizonsMixinPluginTest {
    @Test
    void renderDefinitionsCameWithThreeFour() throws Exception {
        for (String version : new String[] {"3.4.0", "3.4.0+26.3", "3.4.1", "3.5.0", "4.0.0"}) {
            assertTrue(DistantHorizonsMixinPlugin.hasRenderDefinitions(Version.parse(version)), version);
        }
        for (String version : new String[] {"3.3.4", "3.3.4+26.3", "2.9.0", "development"}) {
            assertFalse(DistantHorizonsMixinPlugin.hasRenderDefinitions(Version.parse(version)), version);
        }
    }

    @Test
    void onlyTheReleasesItWasTriedOnTakeTheZoomHook() throws Exception {
        for (String version : new String[] {"3.4.1", "3.4.1+26.3", "3.5.0", "3.5.0+26.3"}) {
            assertTrue(DistantHorizonsMixinPlugin.takesZoomHook(Version.parse(version)), version);
        }
        for (String version : new String[] {"3.3.4", "3.4.0", "3.4.2", "3.4.1-dev", "3.5.1", "4.5.0", "development"}) {
            assertFalse(DistantHorizonsMixinPlugin.takesZoomHook(Version.parse(version)), version);
        }
    }

    @Test
    void absenceAppliesNothing() {
        assertFalse(DistantHorizonsMixinPlugin.INSTALLED);
        assertFalse(DistantHorizonsMixinPlugin.RENDER_DEFINITIONS);
        assertFalse(DistantHorizonsMixinPlugin.UNTESTED);
    }
}
