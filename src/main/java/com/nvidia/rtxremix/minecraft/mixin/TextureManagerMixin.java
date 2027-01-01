/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.mixin;

import com.nvidia.rtxremix.minecraft.texture.DynamicTextureCache;
import net.minecraft.client.renderer.texture.ExternalTextureProvider;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.client.renderer.texture.TextureProvider;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Notes the id of every texture made by code rather than loaded from a pack, so that what is
 * written to it later can be captured ({@code NativeImageMixin}). Such a texture is registered as
 * an {@link ExternalTextureProvider} around its handle: maps, skins, server icons, atlases and the
 * font's glyph pages, which {@code GlyphAtlasTextureMixin} registers again with their mirror.
 */
@Mixin(TextureManager.class)
public class TextureManagerMixin {
    @Inject(method = "registerProvider", at = @At("HEAD"))
    private void rtxremix$onRegisterTexture(Identifier id, TextureProvider<?, ?> provider, CallbackInfo ci) {
        if (provider instanceof ExternalTextureProvider external) {
            DynamicTextureCache.onRegisterTexture(id, external.missingState().handle().textureView().texture());
        }
    }
}
