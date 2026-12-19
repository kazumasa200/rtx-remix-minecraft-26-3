/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.texture;

import com.mojang.serialization.MapCodec;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import net.minecraft.client.renderer.texture.atlas.SpriteSource;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.ResourceManager;

/**
 * Sprite source that keeps LabPBR sidecars out of every atlas (upstream #114, #131).
 *
 * <p>Vanilla stitches every texture under an atlas's source directories, so a sidecar becomes
 * a sprite beside the texture it describes. The Remix copy of an atlas is one base colour
 * texture with a full mip chain, and a mip texel coarser than a sprite averages that sprite
 * with its neighbours: a normal map next to a base colour tints it blue-violet wherever a wide
 * ray footprint samples it. Sidecars reach Remix from their files, so an atlas needs none of
 * them. A filter in each atlas's definition did this for the block and item atlases only, and
 * by name alone.
 *
 * <p>A sprite is a sidecar when its name is another sprite's in the same atlas plus
 * {@code _n}, {@code _s} or {@code _sss}, and a directory source of the atlas maps it to a
 * texture file of its own. A suffixed sprite with no such base stays, as vanilla's enchanting
 * glyph particles {@code sga_n} and {@code sga_s} do, and so does a colour sprite that only
 * borrows a suffixed name, an alias a {@code single} source makes with no file behind it.
 */
public final class LabPBRSidecarFilter implements SpriteSource {

    /** What a sidecar's name adds to the name of the texture it describes. */
    static final List<String> SIDECAR_SUFFIXES = List.of("_n", "_s", "_sss");

    /** Never read from or written to an atlas definition: the filter is appended in code. */
    private static final MapCodec<LabPBRSidecarFilter> CODEC = MapCodec.unit(new LabPBRSidecarFilter(List.of()));

    private final List<DirectorySource> directorySources;

    public LabPBRSidecarFilter(List<DirectorySource> directorySources) {
        this.directorySources = List.copyOf(directorySources);
    }

    /** A directory source's folder and prefix, which map a sprite name back to its texture file. */
    public record DirectorySource(String source, String prefix) {}

    @Override
    public void run(ResourceManager resourceManager, Output output) {
        // An Output shows its sprites only to a removeAll predicate.
        Set<Identifier> sprites = new HashSet<>();
        output.removeAll(sprite -> {
            sprites.add(sprite);
            return false;
        });
        Set<Identifier> sidecars = sidecars(sprites, texture -> resourceManager.getResource(texture).isPresent());
        output.removeAll(sidecars::contains);
    }

    /** The sprites of an atlas that are sidecars, by which texture files exist. */
    Set<Identifier> sidecars(Set<Identifier> sprites, Predicate<Identifier> textureExists) {
        Set<Identifier> sidecars = new HashSet<>();
        for (Identifier sprite : sprites) {
            if (hasBase(sprite, sprites) && hasTextureFile(sprite, textureExists)) sidecars.add(sprite);
        }
        return sidecars;
    }

    private static boolean hasBase(Identifier sprite, Set<Identifier> sprites) {
        String path = sprite.getPath();
        for (String suffix : SIDECAR_SUFFIXES) {
            if (path.endsWith(suffix)
                    && sprites.contains(sprite.withPath(path.substring(0, path.length() - suffix.length())))) {
                return true;
            }
        }
        return false;
    }

    private boolean hasTextureFile(Identifier sprite, Predicate<Identifier> textureExists) {
        for (DirectorySource directory : directorySources) {
            if (!sprite.getPath().startsWith(directory.prefix())) continue;
            String relative = sprite.getPath().substring(directory.prefix().length());
            if (textureExists.test(Identifier.fromNamespaceAndPath(
                    sprite.getNamespace(), "textures/" + directory.source() + "/" + relative + ".png"))) {
                return true;
            }
        }
        return false;
    }

    @Override
    public MapCodec<? extends SpriteSource> codec() {
        return CODEC;
    }
}
