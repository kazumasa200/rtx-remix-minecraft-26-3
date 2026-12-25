/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft;

import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.nio.file.Path;
import net.fabricmc.loader.api.Version;
import net.fabricmc.loader.api.metadata.version.VersionPredicate;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SodiumVersionsTest {
    @Test
    void metadataRejectsUntestedInternalApisWithoutRequiringOptionalMods() throws Exception {
        var metadata = JsonParser.parseString(Files.readString(Path.of("src/main/resources/fabric.mod.json"))).getAsJsonObject();
        for (String mod : new String[] {"sodium"}) {
            assertFalse(metadata.getAsJsonObject("depends").has(mod));
            var supported = java.util.Set.of("0.9.2", "0.9.2+mc26.3", "0.9.3", "0.9.4", "0.9.4+mc26.3");
            for (String version : java.util.stream.Stream.concat(supported.stream(),
                    java.util.stream.Stream.of("0.9.2-alpha", "0.9.5", "99.0.0", "0.0.1")).toList()) {
                boolean blocked = false;
                for (var predicate : metadata.getAsJsonObject("breaks").getAsJsonArray(mod)) {
                    blocked |= VersionPredicate.parse(predicate.getAsString()).test(Version.parse(version));
                }
                assertEquals(!supported.contains(version), blocked, mod + " " + version);
            }
        }
    }
}
