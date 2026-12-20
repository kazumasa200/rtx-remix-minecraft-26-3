/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.core;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CrashReportTagsTest {
    @Test
    void buildVersionSplitsIntoVersionAndCommit() {
        assertEquals(
                "game=rtx-remix-minecraft-26-3;version=0.4.0;commit=d3e8285;mc_version=26.3;loader=fabric",
                CrashReportTags.optionValue("0.4.0-202612111830-d3e8285", "26.3", "fabric"));
    }

    @Test
    void uncommittedChangesStayOnTheCommit() {
        assertEquals(
                "game=rtx-remix-minecraft-26-3;version=0.4.0;commit=d3e8285-dirty;mc_version=26.3;loader=fabric",
                CrashReportTags.optionValue("0.4.0-202612111830-d3e8285-dirty", "26.3", "fabric"));
    }

    @Test
    void preReleaseSuffixStaysOnTheVersion() {
        assertEquals(
                "game=rtx-remix-minecraft-26-3;version=0.4.0-pre.15;commit=0123abc;mc_version=26.3;loader=fabric",
                CrashReportTags.optionValue("0.4.0-pre.15-202612111830-0123abc", "26.3", "fabric"));
    }

    @Test
    void aSingleArchitectureBuildDropsItsArchitecture() {
        assertEquals(
                "game=rtx-remix-minecraft-26-3;version=0.4.0-pre.15;commit=7095ad0;mc_version=26.3;loader=fabric",
                CrashReportTags.optionValue("0.4.0-pre.15-202612200701-7095ad0-win64", "26.3", "fabric"));
        assertEquals(
                "game=rtx-remix-minecraft-26-3;version=0.4.0;commit=7095ad0-dirty;mc_version=26.3;loader=fabric",
                CrashReportTags.optionValue("0.4.0-202612200701-7095ad0-dirty-arm64", "26.3", "fabric"));
    }

    @Test
    void versionOfAnotherShapeIsReportedWhole() {
        assertEquals(
                "game=rtx-remix-minecraft-26-3;version=0.4.0;mc_version=26.3;loader=fabric",
                CrashReportTags.optionValue("0.4.0", "26.3", "fabric"));
    }

    @Test
    void valueTheRuntimeWouldRejectIsLeftOut() {
        assertEquals(
                "game=rtx-remix-minecraft-26-3;loader=fabric",
                CrashReportTags.optionValue("${version}", "26.3 Pre-Release 2", "fabric"));
        assertEquals(
                "game=rtx-remix-minecraft-26-3;mc_version=26.3",
                CrashReportTags.optionValue(null, "26.3", ""));
        assertEquals(
                "game=rtx-remix-minecraft-26-3;mc_version=26.3;loader=fabric",
                CrashReportTags.optionValue("v".repeat(65), "26.3", "fabric"));
    }
}
