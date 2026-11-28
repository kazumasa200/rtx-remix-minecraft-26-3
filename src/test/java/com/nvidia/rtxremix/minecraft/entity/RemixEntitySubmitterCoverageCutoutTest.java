/*
 * SPDX-FileCopyrightText: Copyright (c) 2024-2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.entity;

import com.nvidia.rtxremix.minecraft.texture.DynamicTextureCache;
import com.nvidia.rtxremix.minecraft.texture.GlyphPageMirror;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.material.MapColor;
import com.nvidia.rtxremix.InstanceCategoryBit;
import org.junit.jupiter.api.Test;

import static com.nvidia.rtxremix.minecraft.entity.RenderLayerUtils.SurfaceMode.CUTOUT;
import static com.nvidia.rtxremix.minecraft.entity.RenderLayerUtils.SurfaceMode.DECAL;
import static com.nvidia.rtxremix.minecraft.entity.RenderLayerUtils.SurfaceMode.EMISSIVE;
import static com.nvidia.rtxremix.minecraft.entity.RenderLayerUtils.SurfaceMode.TRANSLUCENT;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the material and instance classification used for map coverage textures and
 * the particle atlas, and the cutouts drawn as decals: map decorations, armour trims and
 * layers that repeat an earlier one.
 */
class RemixEntitySubmitterCoverageCutoutTest {

    private static final Identifier MAP_TEXTURE = Identifier.fromNamespaceAndPath("minecraft", "dynamic/map/42_1");

    @Test
    void dynamicMapsCutAtHalfCoverage() {
        assertEquals(128, RemixEntitySubmitter.cutoutAlphaReferenceValue(MAP_TEXTURE));
    }

    @Test
    void mapDecorationsCutAtHalfCoverage() {
        assertEquals(128, RemixEntitySubmitter.cutoutAlphaReferenceValue(
                Identifier.fromNamespaceAndPath("minecraft", "textures/atlas/map_decorations.png")));
    }

    @Test
    void mapDecorationsAreAlreadyOffsetDecals() {
        assertEquals(DECAL, RemixEntitySubmitter.decalSurfaceMode(
                Identifier.fromNamespaceAndPath("minecraft", "textures/atlas/map_decorations.png"), CUTOUT, false));
        assertEquals(CUTOUT, RemixEntitySubmitter.decalSurfaceMode(MAP_TEXTURE, CUTOUT, false));
        assertEquals(0, RemixEntitySubmitter.additionalCategoryFlagsForTexture(MAP_TEXTURE));
    }

    @Test
    void armourTrimsAreDecals() {
        assertEquals(DECAL, RemixEntitySubmitter.decalSurfaceMode(
                Identifier.fromNamespaceAndPath("minecraft", "paletted/atlas_0"), CUTOUT, false));
        assertEquals(DECAL, RemixEntitySubmitter.decalSurfaceMode(
                Identifier.fromNamespaceAndPath("minecraft", "paletted/overflow_0"), CUTOUT, false));
        assertEquals(CUTOUT, RemixEntitySubmitter.decalSurfaceMode(
                Identifier.fromNamespaceAndPath("example", "paletted/atlas_0"), CUTOUT, false));
        // A pack's trim coloured in advance, which the game draws as a texture of its own.
        assertEquals(DECAL, RemixEntitySubmitter.decalSurfaceMode(Identifier.fromNamespaceAndPath(
                "minecraft", "textures/trims/entity/humanoid/coast_emerald.png"), CUTOUT, false));
        assertEquals(DECAL, RemixEntitySubmitter.decalSurfaceMode(Identifier.fromNamespaceAndPath(
                "example", "textures/trims/entity/humanoid_leggings/wave_jade.png"), CUTOUT, false));
        assertEquals(1, RemixEntitySubmitter.cutoutAlphaReferenceValue(
                Identifier.fromNamespaceAndPath("minecraft", "paletted/atlas_0")));
    }

    @Test
    void armourDrawnTranslucentCutsOut() {
        Identifier iron = Identifier.fromNamespaceAndPath("minecraft", "textures/entity/equipment/humanoid/iron.png");
        Identifier modded = Identifier.fromNamespaceAndPath("example", "textures/entity/equipment/humanoid/jade.png");
        Identifier trim = Identifier.fromNamespaceAndPath("minecraft", "paletted/atlas_0");
        Identifier ghost = Identifier.fromNamespaceAndPath("minecraft", "textures/entity/ghast/ghast.png");
        assertEquals(CUTOUT, RemixEntitySubmitter.equipmentSurfaceMode(iron, TRANSLUCENT));
        assertEquals(CUTOUT, RemixEntitySubmitter.equipmentSurfaceMode(modded, TRANSLUCENT));
        assertEquals(DECAL, RemixEntitySubmitter.decalSurfaceMode(trim,
                RemixEntitySubmitter.equipmentSurfaceMode(trim, TRANSLUCENT), false));
        assertEquals(TRANSLUCENT, RemixEntitySubmitter.equipmentSurfaceMode(ghost, TRANSLUCENT));
        assertEquals(EMISSIVE, RemixEntitySubmitter.equipmentSurfaceMode(iron, EMISSIVE));
    }

    @Test
    void onlyCutoutLayersOverAnotherBecomeDecals() {
        Identifier overlay = Identifier.fromNamespaceAndPath(
                "minecraft", "textures/entity/equipment/humanoid/leather_overlay.png");
        assertEquals(DECAL, RemixEntitySubmitter.decalSurfaceMode(overlay, CUTOUT, true));
        assertEquals(CUTOUT, RemixEntitySubmitter.decalSurfaceMode(overlay, CUTOUT, false));
        assertEquals(TRANSLUCENT, RemixEntitySubmitter.decalSurfaceMode(overlay, TRANSLUCENT, true));
        assertTrue(RemixEntitySubmitter.shouldUseDiffusionProfile(DECAL));
    }

    @Test
    void particleAtlasPartsAreParticles() {
        assertEquals(InstanceCategoryBit.PARTICLE,
                RemixEntitySubmitter.additionalCategoryFlagsForTexture(
                        Identifier.fromNamespaceAndPath("minecraft", "textures/atlas/particles.png")));
    }

    @Test
    void glyphPagesCutAtHalfCoverage() {
        Identifier page = Identifier.fromNamespaceAndPath("minecraft", "default/7");
        DynamicTextureCache.onRegisterGlyphPage(page, new net.minecraft.client.renderer.texture.AbstractTexture() {}, new GlyphPageMirror(256, 256, false));

        assertEquals(128, RemixEntitySubmitter.cutoutAlphaReferenceValue(page));
    }

    @Test
    void vanillaMapPaletteHasBinaryAlpha() {
        for (int color = 0; color <= 255; color++) {
            int alpha = MapColor.getColorFromPackedId(color) >>> 24;
            assertTrue(alpha == 0 || alpha == 255, "map color " + color + " has alpha " + alpha);
        }
    }

    @Test
    void otherTexturesShowAnyTexelWithAlpha() {
        assertEquals(1, RemixEntitySubmitter.cutoutAlphaReferenceValue(
                Identifier.fromNamespaceAndPath("minecraft", "textures/entity/slime/slime.png")));
        assertEquals(1, RemixEntitySubmitter.cutoutAlphaReferenceValue(
                Identifier.fromNamespaceAndPath("example", "dynamic/map/42_1")));
    }
}
