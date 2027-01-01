/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.texture;

import com.mojang.renderpearl.api.textures.GpuTexture;
import java.lang.reflect.Proxy;

/** A GPU texture for tests, which have no device: it knows its identity and whether it is closed. */
public final class FakeGpuTexture {
    private FakeGpuTexture() {}

    public static GpuTexture create() {
        boolean[] closed = {false};
        return (GpuTexture) Proxy.newProxyInstance(GpuTexture.class.getClassLoader(),
                new Class<?>[] {GpuTexture.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "equals" -> proxy == args[0];
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "toString" -> "FakeGpuTexture@" + System.identityHashCode(proxy);
                    case "isClosed" -> closed[0];
                    case "close" -> {
                        closed[0] = true;
                        yield null;
                    }
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }
}
