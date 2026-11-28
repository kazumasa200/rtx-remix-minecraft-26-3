/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.gl;

/**
 * Decides whether the overlay may Y-flip the shared interop image.
 *
 * <p>The image Remix presents is the same image the overlay reads. After the HUD
 * is drawn, that image holds an upright composite. Shader compilation and a pause
 * still signal a finished submit, so a flip of that composite turns the previous
 * HUD upside down under the new one. A frame Remix replaced is flipped in, drawn
 * over by the lens and the weather, and then kept as a private copy of the
 * finished world; a frame it did not replace shows that copy instead, lens and
 * weather included, and never the composite. While this check is armed a moved
 * timeline value is a new frame only when its stamp differs from the composite's.
 * Eight replaced frames in a row with no screen open retire the check: steady play
 * then trusts the timeline and does not read the image back. Opening a screen arms
 * the check again, and that one frame stays on the private copy.
 *
 * <p>The stamp is sixteen pixels on two rows. A world that is black on both, such
 * as a view from inside a block or under the world, matches the saved composite
 * too, so the hold can stay on behind an open screen there; the copy it shows is
 * black as well.
 *
 * <p>No GL. The caller reads pixels only when a decision asks for the stamp.
 */
public final class CompositeHold {
    /** Replaced frames required before the stamp read stands down. */
    public static final int REAL_FRAMES_TO_DISARM = 8;

    public enum Source {
        /** The shared Remix image. {@code flipInterop} says whether to flip it. */
        INTEROP,
        /** The private copy of the last finished world, lens and weather in it. Never flipped. */
        LAST_WORLD
    }

    /**
     * @param source where the overlay copies the world from
     * @param flipInterop Y-flip when {@code source} is {@link Source#INTEROP}
     * @param updateLastWorld keep the finished world as the private copy once the lens and
     *                        the weather have drawn
     * @param sampleEffects lens and weather may sample the interop image this frame
     * @param stampOnPresent read the composite stamp after this frame is copied back
     */
    public record Decision(
            Source source,
            boolean flipInterop,
            boolean updateLastWorld,
            boolean sampleEffects,
            boolean stampOnPresent) {
    }

    /** A new world while the check is armed: shown and kept as in steady play, then stamped. */
    private static final Decision ARMED_NEW_WORLD =
            new Decision(Source.INTEROP, true, true, true, true);
    private static final Decision HELD_WORLD =
            new Decision(Source.LAST_WORLD, false, false, false, true);
    private static final Decision STRAIGHT_COMPOSITE =
            new Decision(Source.INTEROP, false, false, false, true);

    private boolean armed = true;
    private int newFrameStreak;
    private boolean screenWasOpen;
    private boolean haveLastWorld;

    public boolean isArmed() {
        return armed;
    }

    /** The timeline value did not move. The pixels are not read. */
    public Decision unchangedSemaphore(boolean screenOpen) {
        if (rearmBecauseScreenOpened(screenOpen)) {
            return finish(screenOpen, heldOrStraight());
        }
        if (armed) {
            newFrameStreak = 0;
        }
        // The image is the composite the last present copied in: show the finished world
        // instead, which has no HUD in it to lie under the new one.
        return finish(screenOpen, heldOrStraight());
    }

    /**
     * The timeline moved while the check is disarmed. The pixels are not read:
     * steady play treats that signal as a new world, and a screen that just
     * opened stays on the private copy instead.
     */
    public Decision advancedWhileDisarmed(boolean screenOpen) {
        if (armed) {
            throw new IllegalStateException("overlay hold is armed");
        }
        if (rearmBecauseScreenOpened(screenOpen)) {
            return finish(screenOpen, heldOrStraight());
        }
        haveLastWorld = true;
        return finish(screenOpen, new Decision(Source.INTEROP, true, true, true, false));
    }

    /**
     * The timeline moved while the check is armed.
     * {@code imageMatchesComposite} is the stamp the caller just read.
     */
    public Decision advancedWhileArmed(boolean screenOpen, boolean imageMatchesComposite) {
        if (!armed) {
            throw new IllegalStateException("overlay hold is disarmed");
        }
        if (imageMatchesComposite) {
            newFrameStreak = 0;
            return finish(screenOpen, heldOrStraight());
        }
        haveLastWorld = true;
        newFrameStreak++;
        if (newFrameStreak >= REAL_FRAMES_TO_DISARM && !screenOpen) {
            armed = false;
            newFrameStreak = 0;
            return finish(screenOpen, new Decision(Source.INTEROP, true, true, true, false));
        }
        if (newFrameStreak > REAL_FRAMES_TO_DISARM) {
            newFrameStreak = REAL_FRAMES_TO_DISARM;
        }
        return finish(screenOpen, ARMED_NEW_WORLD);
    }

    private boolean rearmBecauseScreenOpened(boolean screenOpen) {
        boolean opened = screenOpen && !screenWasOpen && !armed;
        if (opened) {
            armed = true;
            newFrameStreak = 0;
        }
        return opened;
    }

    /** The finished world's private copy when one exists, otherwise the composite copied straight. */
    private Decision heldOrStraight() {
        return haveLastWorld ? HELD_WORLD : STRAIGHT_COMPOSITE;
    }

    private Decision finish(boolean screenOpen, Decision decision) {
        screenWasOpen = screenOpen;
        return decision;
    }
}
