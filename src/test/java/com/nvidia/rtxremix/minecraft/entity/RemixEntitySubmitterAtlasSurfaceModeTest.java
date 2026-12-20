/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.entity;

import com.nvidia.rtxremix.minecraft.texture.BlockTextureManager;
import net.minecraft.resources.Identifier;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class RemixEntitySubmitterAtlasSurfaceModeTest {

    private static final Identifier ENTITY_TEXTURE =
            Identifier.fromNamespaceAndPath("minecraft", "textures/entity/creeper/creeper.png");

    @Test
    void aHeldItemWhoseLitElementIsOutLosesTheAtlasMaterialThatGlows() {
        assertEquals(RenderLayerUtils.SurfaceMode.DOUSED,
                RemixEntitySubmitter.dousedSurfaceMode(BlockTextureManager.BLOCK_ATLAS_ID,
                        RenderLayerUtils.SurfaceMode.CUTOUT, true));
        assertEquals(RenderLayerUtils.SurfaceMode.CUTOUT,
                RemixEntitySubmitter.dousedSurfaceMode(BlockTextureManager.BLOCK_ATLAS_ID,
                        RenderLayerUtils.SurfaceMode.CUTOUT, false));
    }

    @Test
    void onlyAnAtlasCutoutIsEverDoused() {
        // Nothing that carries a lit element is glass or translucent, and an
        // entity texture has its own material.
        for (RenderLayerUtils.SurfaceMode mode : RenderLayerUtils.SurfaceMode.values()) {
            if (mode == RenderLayerUtils.SurfaceMode.CUTOUT) {
                continue;
            }
            assertEquals(mode, RemixEntitySubmitter.dousedSurfaceMode(
                    BlockTextureManager.BLOCK_ATLAS_ID, mode, true), mode.name());
        }
        assertEquals(RenderLayerUtils.SurfaceMode.CUTOUT,
                RemixEntitySubmitter.dousedSurfaceMode(ENTITY_TEXTURE, RenderLayerUtils.SurfaceMode.CUTOUT, true));
    }

    @Test
    void aDousedPartBorrowsTheAtlasCutoutItReplaces() {
        assertEquals(BlockTextureManager.L_CUTOUT,
                RemixEntitySubmitter.atlasLayerType(RenderLayerUtils.SurfaceMode.DOUSED));
    }

    @Test
    void aHeldTranslucentBlockKeepsItsTranslucentSurface() {
        assertEquals(RenderLayerUtils.SurfaceMode.TRANSLUCENT,
                RemixEntitySubmitter.atlasSurfaceMode(BlockTextureManager.BLOCK_ATLAS_ID,
                        RenderLayerUtils.SurfaceMode.TRANSLUCENT, BlockTextureManager.L_TRANS));
    }

    @Test
    void anOrdinaryItemOnTheTranslucentItemLayerFallsBackToCutout() {
        // Minecraft draws opaque items through its translucent item layer, so a
        // captured TRANSLUCENT on the atlas is not evidence of a translucent block.
        assertEquals(RenderLayerUtils.SurfaceMode.CUTOUT,
                RemixEntitySubmitter.atlasSurfaceMode(BlockTextureManager.BLOCK_ATLAS_ID,
                        RenderLayerUtils.SurfaceMode.TRANSLUCENT, EntityRenderContext.NO_BLOCK_ITEM));
        // Nor is an opaque block item drawn through it.
        assertEquals(RenderLayerUtils.SurfaceMode.CUTOUT,
                RemixEntitySubmitter.atlasSurfaceMode(BlockTextureManager.BLOCK_ATLAS_ID,
                        RenderLayerUtils.SurfaceMode.TRANSLUCENT, BlockTextureManager.L_SOLID));
    }

    @Test
    void aHeldClearGlassBlockTakesTheGlassSurfaceWhateverItWasCapturedAs() {
        // Vanilla draws clear glass through its cutout item layer, while terrain
        // gives the placed block a refracting layer of its own.
        for (RenderLayerUtils.SurfaceMode captured : new RenderLayerUtils.SurfaceMode[] {
                RenderLayerUtils.SurfaceMode.CUTOUT, RenderLayerUtils.SurfaceMode.TRANSLUCENT}) {
            assertEquals(RenderLayerUtils.SurfaceMode.GLASS,
                    RemixEntitySubmitter.atlasSurfaceMode(BlockTextureManager.BLOCK_ATLAS_ID,
                            captured, BlockTextureManager.L_GLASS), captured.name());
        }
    }

    @Test
    void aSubsurfaceBlockPieceTakesTheSubsurfaceSurface() {
        int grass = BlockTextureManager.L_CUTOUT | EntityRenderContext.BLOCK_SUBSURFACE;
        for (RenderLayerUtils.SurfaceMode captured : new RenderLayerUtils.SurfaceMode[] {
                RenderLayerUtils.SurfaceMode.CUTOUT, RenderLayerUtils.SurfaceMode.OPAQUE,
                RenderLayerUtils.SurfaceMode.TRANSLUCENT}) {
            assertEquals(RenderLayerUtils.SurfaceMode.SUBSURFACE,
                    RemixEntitySubmitter.atlasSurfaceMode(BlockTextureManager.BLOCK_ATLAS_ID, captured, grass),
                    captured.name());
        }
        // Emission keeps its own material, and only the block atlas has terrain's subsurface.
        assertEquals(RenderLayerUtils.SurfaceMode.EMISSIVE,
                RemixEntitySubmitter.atlasSurfaceMode(BlockTextureManager.BLOCK_ATLAS_ID,
                        RenderLayerUtils.SurfaceMode.EMISSIVE, grass));
        assertEquals(RenderLayerUtils.SurfaceMode.CUTOUT,
                RemixEntitySubmitter.atlasSurfaceMode(ENTITY_TEXTURE, RenderLayerUtils.SurfaceMode.CUTOUT, grass));
        assertEquals(BlockTextureManager.L_CUTOUT,
                RemixEntitySubmitter.atlasLayerType(RenderLayerUtils.SurfaceMode.SUBSURFACE));
    }

    @Test
    void otherAtlasSurfaceModesAreLeftAlone() {
        for (RenderLayerUtils.SurfaceMode mode : RenderLayerUtils.SurfaceMode.values()) {
            if (mode == RenderLayerUtils.SurfaceMode.TRANSLUCENT) {
                continue;
            }
            assertEquals(mode, RemixEntitySubmitter.atlasSurfaceMode(
                    BlockTextureManager.BLOCK_ATLAS_ID, mode, EntityRenderContext.NO_BLOCK_ITEM),
                    mode.name());
        }
    }

    @Test
    void texturesOtherThanTheAtlasAreNeverNarrowed() {
        // A genuinely translucent entity layer, a ghast or a slime, must keep it,
        // and an entity texture is never glass.
        assertEquals(RenderLayerUtils.SurfaceMode.TRANSLUCENT,
                RemixEntitySubmitter.atlasSurfaceMode(ENTITY_TEXTURE,
                        RenderLayerUtils.SurfaceMode.TRANSLUCENT, EntityRenderContext.NO_BLOCK_ITEM));
        assertEquals(RenderLayerUtils.SurfaceMode.CUTOUT,
                RemixEntitySubmitter.atlasSurfaceMode(ENTITY_TEXTURE,
                        RenderLayerUtils.SurfaceMode.CUTOUT, BlockTextureManager.L_GLASS));
    }

    @Test
    void aHeldBlockBorrowsTheAtlasMaterialItsPlacedCounterpartUses() {
        assertEquals(BlockTextureManager.L_TRANS,
                RemixEntitySubmitter.atlasLayerType(RenderLayerUtils.SurfaceMode.TRANSLUCENT));
        assertEquals(BlockTextureManager.layerType("glass"),
                RemixEntitySubmitter.atlasLayerType(RenderLayerUtils.SurfaceMode.GLASS));
        assertEquals(BlockTextureManager.L_CUTOUT,
                RemixEntitySubmitter.atlasLayerType(RenderLayerUtils.SurfaceMode.CUTOUT));
        assertEquals(BlockTextureManager.L_CUTOUT,
                RemixEntitySubmitter.atlasLayerType(RenderLayerUtils.SurfaceMode.OPAQUE));
    }
}
