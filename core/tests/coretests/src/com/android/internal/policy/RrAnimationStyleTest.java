/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.internal.policy;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.view.animation.Animation;
import android.view.animation.Transformation;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public class RrAnimationStyleTest {
    @Test
    public void windowDirectionUsesIndependentKeys() {
        assertEquals("rr_animation_window", RrAnimationStyle.windowKey(true));
        assertEquals("rr_animation_window_exit", RrAnimationStyle.windowKey(false));
    }

    @Test
    public void destructiveWindowEffectsUseOutgoingPage() {
        for (int style = RrAnimationStyle.DEFAULT; style <= RrAnimationStyle.TIME_ECHO; style++) {
            assertEquals(style == RrAnimationStyle.FRACTURE
                            || style == RrAnimationStyle.PIXEL_DISSOLVE,
                    RrAnimationStyle.destroysOutgoingWindow(style));
        }
    }

    @Test
    public void durationIsBounded() {
        assertEquals(800L, RrAnimationStyle.duration(RrAnimationStyle.WINDOW_DURATION_MS, 0));
        assertEquals(400L, RrAnimationStyle.duration(RrAnimationStyle.WINDOW_DURATION_MS, 100));
        assertEquals(267L, RrAnimationStyle.duration(RrAnimationStyle.WINDOW_DURATION_MS, 999));
        assertTrue(RrAnimationStyle.duration(160, 50) <= 333);
        assertTrue(RrAnimationStyle.duration(120, 50) <= 250);
    }

    @Test
    public void surfaceEffectsAreAvailableInBothDirectionsButNotForPowerButtons() {
        String[] keys = {RrAnimationStyle.WINDOW, RrAnimationStyle.WINDOW_EXIT,
                RrAnimationStyle.TOAST_IN,
                RrAnimationStyle.TOAST_OUT, RrAnimationStyle.POWER_IN, RrAnimationStyle.POWER_OUT};
        for (int style = RrAnimationStyle.PIXEL_DISSOLVE;
                style <= RrAnimationStyle.TIME_ECHO; style++) {
            for (String key : keys) {
                assertEquals(style, RrAnimationStyle.validatedStyle(key, style));
            }
            assertEquals(RrAnimationStyle.DEFAULT,
                    RrAnimationStyle.validatedStyle(RrAnimationStyle.POWER_ACTION, style));
        }
        assertEquals(RrAnimationStyle.DEFAULT,
                RrAnimationStyle.validatedStyle(RrAnimationStyle.TOAST_IN, RrAnimationStyle.FLIP));
        assertEquals(RrAnimationStyle.DEFAULT,
                RrAnimationStyle.validatedStyle(RrAnimationStyle.POWER_OUT, Integer.MAX_VALUE));
    }

    @Test
    public void allWindowStylesFinishAtExpectedAlpha() {
        for (int style = RrAnimationStyle.ROTATION; style <= RrAnimationStyle.BOUNCE; style++) {
            for (boolean enter : new boolean[] {true, false}) {
                Animation animation = RrAnimationStyle.windowAnimation(style, enter, 100);
                animation.initialize(1080, 1920, 1080, 1920);
                animation.setStartTime(1000);
                Transformation transformation = new Transformation();
                animation.getTransformation(1000, transformation);
                assertEquals(enter ? 0f : 1f, transformation.getAlpha(), 0.001f);
                animation.getTransformation(1400, transformation);
                assertEquals(enter ? 1f : 0f, transformation.getAlpha(), 0.001f);
                assertEquals(400L, animation.computeDurationHint());
            }
        }
    }
}
