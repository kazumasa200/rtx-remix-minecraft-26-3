/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.sky;

import java.util.Optional;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.attribute.EnvironmentAttribute;
import net.minecraft.world.attribute.EnvironmentAttributeLayer;
import net.minecraft.world.attribute.EnvironmentAttributeSystem;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.clock.ClockInstance;
import net.minecraft.world.clock.ClockManager;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.dimension.BuiltinDimensionTypes;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.timeline.Timeline;

/**
 * A time of day for dimensions that keep none (#37). In 26.3 the sun, the moon, the stars and the
 * sky's brightness follow the timelines a dimension type names, and a mod's dimension that names
 * none, such as one with no clock, keeps them where its attributes leave them. While the setting
 * is on, the client lays the overworld's timelines over such a dimension, read from a clock of its
 * own: the level's game time for a day cycle, or a fixed hour. Only the client's sky and light
 * change; the server keeps its own time.
 */
public final class ClocklessSkyTime {

    /** The dimension keeps vanilla's sky. */
    public static final int OFF = 0;
    /** The overworld's day runs on the level's game time. */
    public static final int CYCLE = 1;
    /** Setting values from this one on fix the time at hour {@code value - FIRST_HOUR}, 0 to 23. */
    public static final int FIRST_HOUR = 2;
    public static final int MAX = FIRST_HOUR + 23;
    private static final int TICKS_PER_HOUR = 1000;
    /** The hour a Minecraft day starts at: tick 0 of the overworld's clock is 06:00. */
    private static final int DAY_START_HOUR = 6;

    private static volatile int setting = OFF;

    private ClocklessSkyTime() {}

    public static int get() {
        return setting;
    }

    public static void set(int value) {
        setting = Math.clamp(value, OFF, MAX);
    }

    /** The hour a setting value fixes, or -1 for off and the day cycle. */
    public static int hour(int value) {
        return value >= FIRST_HOUR ? value - FIRST_HOUR : -1;
    }

    /** The overworld clock's tick at a fixed hour. */
    static long ticksAt(int hour) {
        return (long) Math.floorMod(hour - DAY_START_HOUR, 24) * TICKS_PER_HOUR;
    }

    /**
     * Adds the overworld's timelines to a level's environment attributes when its dimension shows
     * the overworld's sky and nothing turns its sun. Each layer passes its value through while the
     * setting is off, so the setting applies without rebuilding the level.
     */
    public static void addLayers(Level level, EnvironmentAttributeSystem.Builder builder) {
        DimensionType type = level.dimensionType();
        if (type.skybox() != DimensionType.Skybox.OVERWORLD || turnsTheSun(type.timelines())) {
            return;
        }
        Optional<Holder.Reference<DimensionType>> overworld = level.registryAccess()
                .lookupOrThrow(Registries.DIMENSION_TYPE).get(BuiltinDimensionTypes.OVERWORLD);
        if (overworld.isEmpty()) {
            return;
        }
        ClockInstance clock = new Clock(level);
        ClockManager clocks = definition -> clock;
        for (Holder<Timeline> timeline : overworld.get().value().timelines()) {
            if (type.timelines().contains(timeline)) {
                continue;
            }
            for (EnvironmentAttribute<?> attribute : timeline.value().attributes()) {
                addLayer(builder, timeline, attribute, clocks);
            }
        }
    }

    private static boolean turnsTheSun(HolderSet<Timeline> timelines) {
        for (Holder<Timeline> timeline : timelines) {
            if (timeline.value().attributes().contains(EnvironmentAttributes.SUN_ANGLE)) {
                return true;
            }
        }
        return false;
    }

    private static <Value> void addLayer(EnvironmentAttributeSystem.Builder builder, Holder<Timeline> timeline,
                                         EnvironmentAttribute<Value> attribute, ClockManager clocks) {
        EnvironmentAttributeLayer.TimeBased<Value> track = timeline.value().createTrackSampler(attribute, clocks);
        builder.addTimeBasedLayer(attribute,
                (value, cacheTickId) -> setting == OFF ? value : track.applyTimeBased(value, cacheTickId));
    }

    /** The clock the added timelines read: the level's game time, or the fixed hour. */
    private record Clock(Level level) implements ClockInstance {
        @Override
        public long totalTicks() {
            int hour = hour(setting);
            return hour >= 0 ? ticksAt(hour) : level.getGameTime();
        }

        @Override
        public float partialTick() {
            return 0.0f;
        }

        @Override
        public float rate() {
            return hour(setting) >= 0 ? 0.0f : 1.0f;
        }

        @Override
        public boolean isPaused() {
            return hour(setting) >= 0;
        }
    }
}
