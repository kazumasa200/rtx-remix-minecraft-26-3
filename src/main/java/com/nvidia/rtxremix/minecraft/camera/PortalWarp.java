/*
 * SPDX-FileCopyrightText: Copyright (c) 2024-2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.camera;

import net.minecraft.util.Mth;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * The nether-portal and nausea warp {@code GameRenderer.renderLevel} applies
 * after the camera quaternion. Remix decomposes the projection for fov, near,
 * far and handedness, so the stretch stays on the view and the projection
 * stays a plain left-handed frustum. The clip product is still
 * {@code P * F * warp * F * view}.
 *
 * <p>The runtime builds a left-handed perspective (forward is +Z). Vanilla
 * rotates in an OpenGL view (forward is -Z). {@link #apply} conjugates the
 * vanilla rotate / scale / rotate by a Z flip so the same stretch lands in
 * Remix's view.
 */
public final class PortalWarp {
    /** Same degree-to-radian factor {@code GameRenderer.renderLevel} multiplies into the angle. */
    private static final float DEGREES_TO_RADIANS = 0.017453292f;
    /** {@code (0, √2/2, √2/2)}, the axis vanilla tumbles the stretch around. */
    private static final Vector3f VANILLA_AXIS = new Vector3f(
            0.0f, Mth.SQRT_OF_TWO / 2.0f, Mth.SQRT_OF_TWO / 2.0f);

    private PortalWarp() {}

    /**
     * {@code max(portal, nausea) * screenEffectScale²}. Zero when the distortion
     * slider is zero, which is also when vanilla skips the warp.
     */
    public static float intensity(float portalEffectIntensity, float nauseaEffectIntensity, float screenEffectScale) {
        return Math.max(portalEffectIntensity, nauseaEffectIntensity) * screenEffectScale * screenEffectScale;
    }

    /**
     * Left-handed perspective matching {@code SetupByHalfFovy} with
     * {@code PROJ_LEFT_HANDED}: depth −1..1, symmetric frustum, column 2 negated.
     * {@link Matrix4f#get(float[])} writes column 0 first, which is how
     * {@code remixapi_CameraInfo.projection} is read.
     */
    public static Matrix4f projection(float fovYDegrees, float aspect, float nearPlane, float farPlane) {
        return projection(new Matrix4f(), fovYDegrees, aspect, nearPlane, farPlane);
    }

    /** {@link #projection(float, float, float, float)} written into {@code projection}. */
    public static Matrix4f projection(Matrix4f projection, float fovYDegrees, float aspect,
                                      float nearPlane, float farPlane) {
        float halfFov = (float) Math.toRadians(fovYDegrees) * 0.5f;
        float tanHalf = (float) Math.tan(halfFov);
        projection.identity();
        // JOML names an element by column then row. The runtime's a23 (row 2,
        // column 3) is therefore m32 here, and its a32 is m23.
        projection.m00(1.0f / (aspect * tanHalf));
        projection.m11(1.0f / tanHalf);
        projection.m22((farPlane + nearPlane) / (farPlane - nearPlane));
        projection.m32(2.0f * farPlane * nearPlane / (nearPlane - farPlane));
        projection.m23(1.0f);
        projection.m33(0.0f);
        return projection;
    }

    /**
     * World-to-view matching the runtime: view-to-world columns are normalized
     * right, up, forward and the scene-space position, then inverted.
     *
     * <p>The 16-float constructor stores its first four arguments as column 0
     * ({@code m00, m01, m02, m03}). Remix reads that same column. Writing the
     * basis as rows puts the camera position into {@code w} and turns a pitched
     * view into its transpose.
     */
    public static Matrix4f worldToView(WorldCameraAxes.Axes axes, float sceneX, float sceneY, float sceneZ) {
        return worldToView(new Matrix4f(), axes, sceneX, sceneY, sceneZ);
    }

    /** {@link #worldToView(WorldCameraAxes.Axes, float, float, float)} written into {@code view}. */
    public static Matrix4f worldToView(Matrix4f view, WorldCameraAxes.Axes axes,
                                       float sceneX, float sceneY, float sceneZ) {
        float right = length(axes.rightX(), axes.rightY(), axes.rightZ());
        float up = length(axes.upX(), axes.upY(), axes.upZ());
        float forward = length(axes.forwardX(), axes.forwardY(), axes.forwardZ());
        return view.set(
                axes.rightX() * right, axes.rightY() * right, axes.rightZ() * right, 0.0f,
                axes.upX() * up, axes.upY() * up, axes.upZ() * up, 0.0f,
                axes.forwardX() * forward, axes.forwardY() * forward, axes.forwardZ() * forward, 0.0f,
                sceneX, sceneY, sceneZ, 1.0f).invert();
    }

    /**
     * Premultiplies vanilla's {@code rotate}, {@code scale(1/skew, 1, 1)},
     * {@code rotate} back onto {@code worldToView}, conjugated into the
     * left-handed view. Intensity at or below zero leaves the matrix as it is.
     * The projection is not modified, so Remix still decomposes a real frustum.
     */
    public static void apply(Matrix4f worldToView, float spinningAngleDegrees, float intensity) {
        if (!(intensity > 0.0f)) {
            return;
        }
        openGlWarp(WARP, spinningAngleDegrees, intensity);
        // The Z flip on both sides, written into the receiver in turn: mul() writes into
        // its receiver, so a chain on one shared flip would multiply it by itself.
        VIEW_WARP.scaling(1.0f, 1.0f, -1.0f).mul(WARP).scale(1.0f, 1.0f, -1.0f);
        worldToView.mulLocal(VIEW_WARP);
    }

    /**
     * Vanilla's own warp in OpenGL view space, the matrix {@code renderLevel} multiplies
     * into the projection after the level's pose, written into {@code warp}: identity when
     * {@code intensity} is at or below zero.
     */
    public static Matrix4f openGlWarp(Matrix4f warp, float spinningAngleDegrees, float intensity) {
        warp.identity();
        if (!(intensity > 0.0f)) {
            return warp;
        }
        float skew = skew(intensity);
        float angleRad = spinningAngleDegrees * DEGREES_TO_RADIANS;
        return warp.rotate(angleRad, VANILLA_AXIS)
                .scale(1.0f / skew, 1.0f, 1.0f)
                .rotate(-angleRad, VANILLA_AXIS);
    }

    /** Render thread only: scratch for {@link #apply}. */
    private static final Matrix4f WARP = new Matrix4f();
    private static final Matrix4f VIEW_WARP = new Matrix4f();

    /** {@code (5 / (intensity² + 5) - intensity * 0.04)²}, vanilla's horizontal squeeze. */
    static float skew(float intensity) {
        float squeezed = 5.0f / (intensity * intensity + 5.0f) - intensity * 0.04f;
        return squeezed * squeezed;
    }

    /** The factor that makes {@code (x, y, z)} unit length, 0 for the zero vector. */
    private static float length(float x, float y, float z) {
        float length = (float) Math.sqrt(x * x + y * y + z * z);
        return length == 0.0f ? 0.0f : 1.0f / length;
    }
}
