/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft;

import com.nvidia.rtxremix.RemixAPI;
import com.nvidia.rtxremix.RemixException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Warns about every runtime option this mod sets that the runtime does not know. The runtime
 * takes an unknown name in a conf file or a {@code SetConfigVariable} call without a word, so an
 * option that a runtime move renamed would silently stop applying. Once, on the render thread,
 * after the runtime has started.
 */
final class RuntimeOptionCheck {

    private static final Logger LOGGER = LoggerFactory.getLogger(RuntimeOptionCheck.class);

    /** The options the mod's code writes by name; {@code RuntimeOptionCheckTest} keeps it whole. */
    static final List<String> SET_IN_CODE = List.of(
            "rtx.autoExposure.evMaxValue",
            "rtx.autoExposure.evMinValue",
            "rtx.crashReporting.sentryTags",
            "rtx.graphicsPreset",
            "rtx.localtonemap.exposure",
            "rtx.localtonemap.highlights",
            "rtx.localtonemap.shadows",
            "rtx.materials.smoothReliefMapFiltering",
            "rtx.neuralRadianceCache.resetHistory",
            "rtx.showUI",
            "rtx.spatiallyHashedRadianceCache.resetHistory");

    /** A name no runtime has: if it resolves, the runtime cannot tell, and nothing is checked. */
    private static final String NO_SUCH_OPTION = "rtx.rtxRemixMinecraftNoSuchOption";

    private RuntimeOptionCheck() {
    }

    static void run(RemixAPI api, Path gameDir) {
        if (knows(api, NO_SUCH_OPTION)) {
            LOGGER.info("The runtime resolves unknown option names, so the mod's options were not checked");
            return;
        }
        Map<String, String> options = new LinkedHashMap<>();
        for (String name : SET_IN_CODE) options.put(name, "the mod's code");
        addConf(options, gameDir.resolve("rtx.conf"), gameDir);
        Path confs = gameDir.resolve("rtx-remix").resolve("mods");
        if (Files.isDirectory(confs)) {
            try (Stream<Path> files = Files.walk(confs)) {
                files.filter(f -> f.getFileName().toString().endsWith(".conf")).sorted()
                        .forEach(f -> addConf(options, f, gameDir));
            } catch (IOException e) {
                LOGGER.warn("Could not list {} to check its options: {}", confs, e.toString());
            }
        }
        int unknown = 0;
        for (Map.Entry<String, String> option : options.entrySet()) {
            if (!knows(api, option.getKey())) {
                LOGGER.warn("The runtime does not know the option {}, set in {}", option.getKey(), option.getValue());
                unknown++;
            }
        }
        LOGGER.info("Runtime options checked: {} known of {}", options.size() - unknown, options.size());
    }

    private static boolean knows(RemixAPI api, String name) {
        try {
            api.getConfigVariableResolved(name);
            return true;
        } catch (RemixException e) {
            return false;
        }
    }

    private static void addConf(Map<String, String> options, Path conf, Path gameDir) {
        if (!Files.isRegularFile(conf)) return;
        try {
            for (String name : optionNames(Files.readAllLines(conf, StandardCharsets.UTF_8))) {
                options.putIfAbsent(name, gameDir.relativize(conf).toString());
            }
        } catch (IOException e) {
            LOGGER.warn("Could not read {} to check its options: {}", conf, e.toString());
        }
    }

    /** The {@code rtx.} options a conf file sets, one {@code name = value} a line, {@code #} starting a comment. */
    static List<String> optionNames(List<String> lines) {
        List<String> names = new ArrayList<>();
        for (String line : lines) {
            String text = line.strip();
            int equals = text.indexOf('=');
            if (text.isEmpty() || text.startsWith("#") || equals <= 0) continue;
            String name = text.substring(0, equals).strip();
            if (name.startsWith("rtx.")) names.add(name);
        }
        return names;
    }
}
