/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.gl;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Every texture the mod deletes goes through {@link GlTextures#delete}: a raw glDeleteTextures
 * leaves renderpearl's binding cache naming the texture, and a new texture handed the freed name
 * is then never bound (#44).
 */
class TextureDeletionBoundaryTest {
    private static final Path SOURCE_ROOT = Path.of("src", "main", "java", "com", "nvidia", "rtxremix", "minecraft");
    private static final Pattern RAW_DELETE = Pattern.compile("\\bglDeleteTextures\\s*\\(");

    @Test
    void texturesAreDeletedThroughRenderpearl() throws Exception {
        Set<String> offenders = new TreeSet<>();
        try (Stream<Path> sources = Files.walk(SOURCE_ROOT)) {
            var iterator = sources.filter(path -> path.toString().endsWith(".java")).iterator();
            while (iterator.hasNext()) {
                Path source = iterator.next();
                if (RAW_DELETE.matcher(Files.readString(source)).find()) {
                    offenders.add(SOURCE_ROOT.relativize(source).toString());
                }
            }
        }

        assertEquals(Set.of(), offenders, "delete textures with GlTextures.delete, not glDeleteTextures");
    }
}
