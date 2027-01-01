/*
 * SPDX-FileCopyrightText: Copyright (c) 2024-2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.font.GlyphBitmap;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.nvidia.rtxremix.minecraft.texture.GlyphPageMirror;
import com.nvidia.rtxremix.minecraft.texture.DynamicTextureCache;
import net.minecraft.client.gui.font.FontTexture;
import net.minecraft.client.renderer.texture.TextureResources;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.Inject;

/**
 * Gives every glyph atlas page a {@link GlyphPageMirror} and brackets each glyph upload
 * so the upload mixins know which page the pixels are for.
 *
 * <p>{@code add} is the one place a page is written: it calls the glyph's {@code upload}
 * with the slot it found. The glyph implementations reach the GPU through three
 * command-encoder writes, a {@code NativeImage} for TrueType and built-in glyphs, a raw
 * buffer for Unihex, and a GPU staging-buffer copy for bitmap fonts, which is why the
 * scope is opened here and the pixels are read where they are written
 * ({@code CommandEncoderGlyphMirrorMixin}).
 */
@Mixin(FontTexture.class)
public abstract class GlyphAtlasTextureMixin {

    @Shadow @Final private boolean colored;

    @Shadow @Final private TextureResources texture;
    @Shadow @Final private Identifier textureId;

    private GlyphPageMirror rtxremix$mirror;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void rtxremix$mirrorPage(CallbackInfo ci) {
        GpuTexture page = texture.texture();
        rtxremix$mirror = new GlyphPageMirror(page.getWidth(0), page.getHeight(0), !colored);
        DynamicTextureCache.onRegisterGlyphPage(textureId, page, rtxremix$mirror);
    }

    @Inject(method = "close", at = @At("HEAD"))
    private void rtxremix$releasePage(CallbackInfo ci) {
        DynamicTextureCache.onReleaseGlyphPage(texture.texture(), rtxremix$mirror);
    }

    @WrapOperation(
        method = "add",
        at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/font/GlyphBitmap;upload(IILcom/mojang/renderpearl/api/textures/GpuTexture;)V")
    )
    private void rtxremix$mirrorGlyphUpload(GlyphBitmap glyph, int x, int y, GpuTexture texture,
                                            Operation<Void> original) {
        GlyphPageMirror.beginUpload(rtxremix$mirror);
        try {
            original.call(glyph, x, y, texture);
        } finally {
            GlyphPageMirror.endUpload();
        }
    }
}
