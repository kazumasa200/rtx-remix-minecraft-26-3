/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.texture;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.resources.Identifier;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The cases of upstream's {@code LabPBRSidecarFilterTest} (#114, #131), on the decision alone. */
class LabPBRSidecarFilterTest {

    private static final LabPBRSidecarFilter.DirectorySource BLOCKS =
            new LabPBRSidecarFilter.DirectorySource("block", "");
    private static final LabPBRSidecarFilter.DirectorySource PARTICLES =
            new LabPBRSidecarFilter.DirectorySource("particle", "");

    @Test
    void sidecarsOfAStitchedSpriteAreDropped() {
        Set<Identifier> sidecars = new LabPBRSidecarFilter(List.of(BLOCKS)).sidecars(
                ids("stone", "stone_n", "stone_s", "oak_leaves", "oak_leaves_sss"),
                files("block", "stone", "stone_n", "stone_s", "oak_leaves", "oak_leaves_sss")::contains);

        assertEquals(ids("stone_n", "stone_s", "oak_leaves_sss"), sidecars);
    }

    @Test
    void aSidecarStitchedByAParticleDirectorySourceIsDropped() {
        Set<Identifier> sidecars = new LabPBRSidecarFilter(List.of(PARTICLES)).sidecars(
                ids("flame", "flame_s"), files("particle", "flame", "flame_s")::contains);

        assertEquals(ids("flame_s"), sidecars);
    }

    @Test
    void aSidecarUnderADirectoryPrefixIsFoundWithoutThePrefix() {
        Set<Identifier> sidecars = new LabPBRSidecarFilter(List.of(
                new LabPBRSidecarFilter.DirectorySource("particle", "particle_"))).sidecars(
                ids("particle_flame", "particle_flame_s"), files("particle", "flame", "flame_s")::contains);

        assertEquals(ids("particle_flame_s"), sidecars);
    }

    /** Vanilla's enchanting glyph particles are lettered {@code sga_a} to {@code sga_z}, with no {@code sga}. */
    @Test
    void aSuffixedSpriteWithoutItsBaseStays() {
        Set<Identifier> sidecars = new LabPBRSidecarFilter(List.of(PARTICLES)).sidecars(
                ids("sga_m", "sga_n", "sga_s", "flame"), files("particle", "sga_m", "sga_n", "sga_s", "flame")::contains);

        assertEquals(Set.of(), sidecars);
    }

    @Test
    void theBaseIsLookedUpInTheSidecarsOwnNamespace() {
        Set<Identifier> sprites = Set.of(Identifier.withDefaultNamespace("block/stone"),
                Identifier.fromNamespaceAndPath("other", "block/stone_n"));
        Set<Identifier> textures = Set.of(texture("minecraft", "block/stone"), texture("other", "block/stone_n"));

        assertEquals(Set.of(), new LabPBRSidecarFilter(List.of(new LabPBRSidecarFilter.DirectorySource("", "")))
                .sidecars(sprites, textures::contains));
    }

    @Test
    void namesThatOnlyEndInTheSuffixLettersStay() {
        Set<Identifier> sidecars = new LabPBRSidecarFilter(List.of(BLOCKS)).sidecars(
                ids("furnace_front", "furnace_front_on", "gras", "grass", "tnt_side", "tnt_sides"),
                files("block", "furnace_front", "furnace_front_on", "gras", "grass", "tnt_side", "tnt_sides")::contains);

        assertEquals(Set.of(), sidecars);
    }

    @Test
    void aTextureNamedLikeASidecarKeepsItsOwnSidecars() {
        Set<Identifier> sidecars = new LabPBRSidecarFilter(List.of(BLOCKS)).sidecars(
                ids("pipe_s", "pipe_s_n"), files("block", "pipe_s", "pipe_s_n")::contains);

        assertEquals(ids("pipe_s_n"), sidecars);
    }

    /** A {@code single} source's alias {@code panel_n} has no texture file of its own name behind it. */
    @Test
    void aColourAliasEndingInASidecarSuffixWithoutItsOwnTextureFileStays() {
        Set<Identifier> sidecars = new LabPBRSidecarFilter(List.of(BLOCKS)).sidecars(
                ids("panel", "panel_n"), files("block", "dirt", "stone")::contains);

        assertEquals(Set.of(), sidecars);
    }

    private static Set<Identifier> ids(String... paths) {
        Set<Identifier> ids = new HashSet<>();
        for (String path : paths) ids.add(Identifier.withDefaultNamespace(path));
        return ids;
    }

    /** {@code textures/<source>/<path>.png} for each default-namespace path. */
    private static Set<Identifier> files(String source, String... paths) {
        Set<Identifier> files = new HashSet<>();
        for (String path : paths) files.add(texture("minecraft", source + "/" + path));
        return files;
    }

    private static Identifier texture(String namespace, String path) {
        return Identifier.fromNamespaceAndPath(namespace, "textures/" + path + ".png");
    }
}
