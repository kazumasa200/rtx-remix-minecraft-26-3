/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class RuntimeOptionCheckTest {

    @Test
    void aConfLineNamesItsOptionAndCommentsAndOtherLinesNameNone() {
        assertEquals(List.of("rtx.a.b", "rtx.c"), RuntimeOptionCheck.optionNames(List.of(
                "# rtx.commented = 1",
                "  rtx.a.b = 1.5  ",
                "",
                "dxvk.other = 2",
                "rtx.c=true",
                "no equals here")));
    }

    /** Every option name the main sources write as a string literal is in the list the check resolves. */
    @Test
    void theListHoldsEveryOptionTheCodeNames() throws IOException {
        Pattern literal = Pattern.compile("\"(rtx\\.[A-Za-z0-9_.]+)\"");
        Set<String> named = new TreeSet<>();
        try (Stream<Path> files = Files.walk(Path.of("src/main/java"))) {
            for (Path file : (Iterable<Path>) files.filter(f -> f.toString().endsWith(".java"))::iterator) {
                Matcher matcher = literal.matcher(Files.readString(file));
                while (matcher.find()) named.add(matcher.group(1));
            }
        }
        named.remove("rtx.conf");
        named.remove("rtx.rtxRemixMinecraftNoSuchOption");
        assertEquals(named, new TreeSet<>(RuntimeOptionCheck.SET_IN_CODE));
    }
}
