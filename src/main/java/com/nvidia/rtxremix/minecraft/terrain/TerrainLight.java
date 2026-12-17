/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.terrain;

import com.nvidia.rtxremix.minecraft.asset.RemixLight;
import com.nvidia.rtxremix.minecraft.asset.SceneSpace;
import com.nvidia.rtxremix.minecraft.lens.FlareSources;
import com.nvidia.rtxremix.minecraft.light.LightEntry;
import com.nvidia.rtxremix.minecraft.light.LightPower;
import org.jetbrains.annotations.Nullable;

/**
 * One terrain block light as the draw loop sees it: the native handle plus
 * the position and power the reach cull needs, which the {@link RemixLight}
 * itself does not hold. The handle sleeps, with no native light behind it, until
 * the light is first drawn and again once it has gone undrawn for a while.
 *
 * <p>Render-thread only. The drawn-frame stamp is written only when the light
 * is visited, so a light skipped wholesale by the column or section gates
 * needs no per-light write and simply reads as not drawn.
 */
public final class TerrainLight {

    private static final double FOUR_PI = 4.0 * Math.PI;
    /**
     * A light is whole while its weight is at least 1.5x the threshold, inside about 0.82x the
     * reach in distance, and fades out by the time its weight falls to the threshold, at the reach.
     */
    private static final float FADE_RANGE = 1.5f;
    private static final double LOG_FADE_RANGE = Math.log(FADE_RANGE);
    /**
     * Steps a light's brightness takes as it fades out toward the edge of its reach or of the
     * light cull distance (#46): cut off whole there, every lamp's pool of light on the ground
     * went out at once as the camera passed a distance.
     */
    public static final int FADE_LEVELS = 8;
    /** Blocks over which lights fade out before the light cull distance. */
    public static final double CULL_FADE_BLOCKS = 24.0;
    /** How far past a step the fade must move before the light is built again at the next. */
    private static final double FADE_STEP_HYSTERESIS = 0.75;

    public final RemixLight light;
    /** The rule output the native light was last built from, so its radiance can be re-derived. */
    private @Nullable LightEntry source;
    private float x, y, z;
    private float power;
    private long lastDrawnFrame = Long.MIN_VALUE;
    /** The scene origin the native light was built against; see {@link #behindOrigin}. */
    private long sceneEpoch;
    /** The fade step the native light was built at, 1 to {@link #FADE_LEVELS}. */
    private int fadeLevel = FADE_LEVELS;

    public TerrainLight(RemixLight light) {
        this.light = light;
    }

    /** Records where the light is and how much it emits; called at create and update. */
    public void place(float x, float y, float z, float power) {
        this.x = x;
        this.y = y;
        this.z = z;
        this.power = power;
        this.sceneEpoch = SceneSpace.epoch();
    }

    /** Whether the scene origin moved since the native light was built, which leaves it misplaced. */
    public boolean behindOrigin() {
        return sceneEpoch != SceneSpace.epoch();
    }

    /** Records the rule output the native light was built from, where it is and how much it emits. */
    public void place(LightEntry source, float power) {
        this.source = source;
        place(source.x(), source.y(), source.z(), power);
    }

    public @Nullable LightEntry source() {
        return source;
    }

    public float power() {
        return power;
    }

    public boolean drawnInFrame(long frame) {
        return lastDrawnFrame == frame;
    }

    /** Whether the light has passed no reach test for more than {@code frames} frames. */
    public boolean idleFor(long frame, long frames) {
        return lastDrawnFrame < frame - frames;
    }

    /**
     * The fade step to draw the light at this frame, 0 for not drawn, and records a draw. The
     * light fades out over the last fifth of its reach, whole while its weight at the camera is
     * at least {@link #FADE_RANGE} times the threshold and out at the threshold; it fades out too
     * over the last {@link #CULL_FADE_BLOCKS} before the light cull distance, {@code cullBlocks}
     * from the camera on either horizontal axis, where its column is dropped. A light drawn the
     * frame before keeps its step until the fade moves most of a step past it, so one between two
     * steps is not built again every frame.
     */
    public int drawLevel(double camX, double camY, double camZ, float threshold, double cullBlocks, long frame) {
        double dx = x - camX, dy = y - camY, dz = z - camZ;
        double distanceSq = Math.max(1.0, dx * dx + dy * dy + dz * dz);
        double weight = power / (FOUR_PI * distanceSq);
        if (weight <= threshold) return 0;
        // Most lights stand inside the band or past it; only the band pays for the logarithm.
        double reachFade = weight >= threshold * FADE_RANGE ? 1.0
                : Math.log(weight / threshold) / LOG_FADE_RANGE;
        double cullFade = (cullBlocks - Math.max(Math.abs(dx), Math.abs(dz))) / CULL_FADE_BLOCKS;
        double steps = Math.min(1.0, Math.min(reachFade, cullFade)) * FADE_LEVELS;
        int level;
        if (lastDrawnFrame == frame - 1 && Math.abs(steps - fadeLevel) < FADE_STEP_HYSTERESIS) {
            level = fadeLevel;
        } else {
            level = (int) Math.max(0, Math.min(FADE_LEVELS, Math.round(steps)));
        }
        if (level > 0) lastDrawnFrame = frame;
        return level;
    }

    /** The fade step the native light was built at. */
    public int fadeLevel() {
        return fadeLevel;
    }

    /** Records the fade step the native light was just built at. */
    public void builtAt(int level) {
        fadeLevel = level;
    }

    /** Whether a light of this power, at least this far from the camera, could be drawn this frame at all. */
    public static boolean mayDraw(double minDistanceSq, float power, float threshold) {
        return power / (FOUR_PI * Math.max(1.0, minDistanceSq)) > threshold;
    }

    /** Offers this light to the lens flare, weighted by how brightly it shines at the camera. */
    public void offerFlare(double camX, double camY, double camZ) {
        double dx = x - camX, dy = y - camY, dz = z - camZ;
        FlareSources.offer(x, y, z, power / Math.max(1.0, dx * dx + dy * dy + dz * dz));
    }

    /**
     * Weight threshold for a light reach in blocks: the weight of the shipped
     * torch at that distance. A light of power P is then drawn out to
     * reach x sqrt(P / torch power).
     */
    public static float thresholdFor(int reachBlocks) {
        double reach = Math.max(1, reachBlocks);
        return (float) (LightPower.torchReference() / (FOUR_PI * reach * reach));
    }
}
