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
        for (int style = RrAnimationStyle.DEFAULT; style <= RrAnimationStyle.SLIM_RIBBON; style++) {
            assertEquals(style == RrAnimationStyle.FRACTURE
                            || style == RrAnimationStyle.PIXEL_DISSOLVE,
                    RrAnimationStyle.destroysOutgoingWindow(style));
        }
    }

    @Test
    public void durationIsBounded() {
        assertEquals(800L, RrAnimationStyle.duration(RrAnimationStyle.WINDOW_DURATION_MS, 0));
        assertEquals(800L, RrAnimationStyle.duration(RrAnimationStyle.WINDOW_DURATION_MS, 25));
        assertEquals(800L, RrAnimationStyle.duration(RrAnimationStyle.WINDOW_DURATION_MS, 50));
        assertEquals(400L, RrAnimationStyle.duration(RrAnimationStyle.WINDOW_DURATION_MS, 100));
        assertEquals(267L, RrAnimationStyle.duration(RrAnimationStyle.WINDOW_DURATION_MS, 999));
        assertEquals(1500L, RrAnimationStyle.duration(375, 25));
        assertEquals(752L, RrAnimationStyle.duration(376, 25));
        assertEquals(800L, RrAnimationStyle.duration(400, 45));
        assertEquals(1200L, RrAnimationStyle.duration(300, 25));
        assertEquals(640L, RrAnimationStyle.duration(160, 25));
        assertEquals(50, RrAnimationStyle.minimumSpeed(RrAnimationStyle.WINDOW_SPEED));
        assertEquals(25, RrAnimationStyle.minimumSpeed(RrAnimationStyle.TOAST_SPEED));
        assertEquals(25, RrAnimationStyle.minimumSpeed(RrAnimationStyle.POWER_SPEED));
        assertEquals(25, RrAnimationStyle.minimumSpeed(RrAnimationStyle.DIALOG_SPEED));
        assertEquals(1040L, RrAnimationStyle.duration(RrAnimationStyle.DIALOG_ENTER_MS, 25));
        assertEquals(800L, RrAnimationStyle.duration(RrAnimationStyle.DIALOG_EXIT_MS, 25));
        assertTrue(RrAnimationStyle.duration(160, 50) <= 333);
        assertTrue(RrAnimationStyle.duration(120, 50) <= 250);
    }

    @Test
    public void categorySwitchesIncludeBothDirectionsAndPowerFeedback() {
        assertEquals(RrAnimationStyle.WINDOW_ENABLED,
                RrAnimationStyle.categoryKey(RrAnimationStyle.WINDOW_EXIT));
        assertEquals(RrAnimationStyle.TOAST_ENABLED,
                RrAnimationStyle.categoryKey(RrAnimationStyle.TOAST_OUT));
        assertEquals(RrAnimationStyle.POWER_ENABLED,
                RrAnimationStyle.categoryKey(RrAnimationStyle.POWER_ACTION));
        assertEquals(RrAnimationStyle.DIALOG_ENABLED,
                RrAnimationStyle.categoryKey(RrAnimationStyle.DIALOG_IN));
        assertEquals(RrAnimationStyle.DIALOG_ENABLED,
                RrAnimationStyle.categoryKey(RrAnimationStyle.DIALOG_OUT));
    }

    @Test
    public void allStylesAreAvailableOnEachDirectionOnly() {
        String[] keys = {RrAnimationStyle.WINDOW, RrAnimationStyle.WINDOW_EXIT,
                RrAnimationStyle.TOAST_IN, RrAnimationStyle.TOAST_OUT,
                RrAnimationStyle.DIALOG_IN, RrAnimationStyle.DIALOG_OUT,
                RrAnimationStyle.POWER_IN, RrAnimationStyle.POWER_OUT};
        for (String key : keys) {
            for (int style = RrAnimationStyle.DEFAULT; style <= RrAnimationStyle.SLIM_RIBBON;
                    style++) {
                assertEquals(key, style, RrAnimationStyle.validatedStyle(key, style));
            }
            assertEquals(RrAnimationStyle.DEFAULT, RrAnimationStyle.validatedStyle(key, -1));
            assertEquals(RrAnimationStyle.DEFAULT, RrAnimationStyle.validatedStyle(
                    key, RrAnimationStyle.SLIM_RIBBON + 1));
        }
    }

    @Test
    public void actionButtonsOnlyAcceptTheirOwnFeedbackStyles() {
        for (int style = RrAnimationStyle.DEFAULT; style <= RrAnimationStyle.SLIM_RIBBON;
                style++) {
            int expected = style == RrAnimationStyle.ZOOM || style == RrAnimationStyle.FADE
                    ? style : RrAnimationStyle.DEFAULT;
            assertEquals(expected, RrAnimationStyle.validatedStyle(
                    RrAnimationStyle.POWER_ACTION, style));
            assertEquals(RrAnimationStyle.DEFAULT,
                    RrAnimationStyle.validatedStyle(RrAnimationStyle.TOAST_SPEED, style));
        }
    }

    @Test
    public void signatureColorTracksNewPresetsAndFallsBackToPalette() {
        String preset = "{\"android.theme.customization.color_source\":\"preset\","
                + "\"android.theme.customization.system_palette\":\"";
        int fallback = 0xff424242;
        assertEquals(0xff0000ff, RrAnimationStyle.signatureColor(preset + "0000FF\"}", fallback));
        assertEquals(0xffff0000, RrAnimationStyle.signatureColor(preset + "#FF0000\"}", fallback));
        assertEquals(0xffffff00, RrAnimationStyle.signatureColor(preset + "FFFF00\"}", fallback));
        assertEquals(fallback, RrAnimationStyle.signatureColor(preset + "bad\"}", fallback));
        assertEquals(fallback, RrAnimationStyle.signatureColor(null, fallback));
        assertEquals(fallback, RrAnimationStyle.signatureColor("{}", fallback));
    }

    @Test
    public void signatureMasksCompileAndAcceptBothDirections() {
        for (int style = RrAnimationStyle.PULSE_COLLAPSE; style <= RrAnimationStyle.SLIM_RIBBON;
                style++) {
            assertTrue(RrAnimationStyle.isSignatureStyle(style));
            android.graphics.RuntimeShader mask = RrAnimationStyle.signatureMask(style, 0xff0088ff);
            mask.setFloatUniform("size", 1080f, 2400f);
            for (float visibility : new float[] {0f, .5f, 1f, .5f, 0f}) {
                mask.setFloatUniform("visibility", visibility);
                android.graphics.RenderEffect.createRuntimeShaderEffect(mask, "page");
            }
        }
    }

    @Test
    public void thermalEventsRequireSustainedHeatAndRecoverWithoutPolling() {
        RrAnimationStyle.ThermalHistory state = new RrAnimationStyle.ThermalHistory();
        state.record(100, android.os.PowerManager.THERMAL_STATUS_MODERATE);
        assertEquals(0, state.level(5099));
        assertEquals(60, RrAnimationStyle.maskRate(state.level(5100)));
        state.record(5200, android.os.PowerManager.THERMAL_STATUS_SEVERE);
        assertEquals(45, RrAnimationStyle.maskRate(state.level(5200)));
        state.record(5300, android.os.PowerManager.THERMAL_STATUS_LIGHT);
        assertEquals(0, state.level(5300));
        state.record(5400, android.os.PowerManager.THERMAL_STATUS_CRITICAL);
        assertEquals(30, RrAnimationStyle.maskRate(state.level(5400)));
        state.record(5500, android.os.PowerManager.THERMAL_STATUS_NONE);
        assertEquals(0, state.level(5500));
    }

    @Test
    public void concurrentMasksNeverShareUniformsAndReturnedMasksCanBeReused() {
        RrAnimationStyle.MaskPool pool = new RrAnimationStyle.MaskPool();
        for (int style = RrAnimationStyle.PIXEL_DISSOLVE; style <= RrAnimationStyle.SLIM_RIBBON;
                style++) {
            android.graphics.RuntimeShader first = pool.acquire(style, 0xff0000ff);
            android.graphics.RuntimeShader second = pool.acquire(style, 0xffff0000);
            assertTrue(first != second);
            first.setFloatUniform("size", 320f, 64f);
            first.setFloatUniform("visibility", .5f);
            android.graphics.RenderEffect.createRuntimeShaderEffect(first, "page");
            pool.recycleWindow(style, first);
            assertTrue(first == pool.acquire(style, 0xffffff00));
        }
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
