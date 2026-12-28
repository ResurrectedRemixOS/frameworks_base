/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.wm.shell.transition;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class RrSurfaceResolutionTest {
    @Test
    public void capablePhoneKeepsFullQuality() {
        RrSurfaceResolution.Profile profile = new RrSurfaceResolution.Profile(false, true);
        RrSurfaceResolution.Plan plan = profile.plan(1344, 2992);
        assertFalse(plan.isScaled());
        assertEquals(1f, plan.captureScaleX(), 0f);
        assertEquals(1f, plan.captureScaleY(), 0f);
        assertEquals(0, plan.report(slowFrames()));
        assertEquals(0, plan.report(slowFrames()));
        assertFalse(profile.plan(1344, 2992).isScaled());
    }

    @Test
    public void temporaryThermalCeilingAlsoAppliesToFlagships() {
        for (boolean flagship : new boolean[] {true, false}) {
            RrSurfaceResolution.Profile p = new RrSurfaceResolution.Profile(false, flagship);
            int[] widths = {1000, 850, 700, 550};
            for (int heat = 1; heat <= 3; heat++) {
                RrSurfaceResolution.Plan plan = p.plan(1000, 2000, heat);
                assertEquals(widths[heat], plan.width, 1);
                plan.report(slowFrames());
                plan.report(slowFrames());
                assertFalse(p.plan(1000, 2000).isScaled());
            }
        }
    }

    @Test
    public void normalPhoneAndTabletStartAtFullQuality() {
        RrSurfaceResolution.Profile profile = new RrSurfaceResolution.Profile(false, false);
        assertFalse(profile.plan(1080, 2404).isScaled());
        assertFalse(profile.plan(1600, 2560).isScaled());
        assertFalse(profile.plan(2560, 1600).isScaled());
    }

    @Test
    public void overBudgetSourceScalesRatherThanSkipping() {
        RrSurfaceResolution.Profile profile = new RrSurfaceResolution.Profile(false, false);
        RrSurfaceResolution.Plan plan = profile.plan(3000, 2000);
        assertTrue(plan.isScaled());
        assertTrue((long) plan.width * plan.height <= 5_000_000);
        assertEquals(plan.width, (int) (3000 * plan.captureScaleX()));
        assertEquals(plan.height, (int) (2000 * plan.captureScaleY()));
        assertEquals(3000f, plan.width * plan.expandX(), .01f);
        assertEquals(2000f, plan.height * plan.expandY(), .01f);
    }

    @Test
    public void lowMemoryStartsConservativeAndRemainsWithinBudget() {
        RrSurfaceResolution.Profile profile = new RrSurfaceResolution.Profile(true, false);
        RrSurfaceResolution.Plan plan = profile.plan(1600, 2560);
        assertTrue(plan.isScaled());
        assertTrue((long) plan.width * plan.height <= 2_000_000);
        assertEquals(1, plan.level);
    }

    @Test
    public void repeatedOverloadLowersNextRunAndSmoothRunsRecover() {
        RrSurfaceResolution.Profile profile = new RrSurfaceResolution.Profile(false, false);
        RrSurfaceResolution.Plan plan = profile.plan(1600, 2560);
        assertEquals(0, plan.report(slowFrames()));
        assertEquals(1, plan.report(slowFrames()));
        assertFalse(plan.isScaled()); // never resize the playing animation
        RrSurfaceResolution.Plan scaled = profile.plan(1600, 2560);
        assertTrue(scaled.isScaled());
        assertEquals(1360, scaled.width);
        // Ignore a late sample from a previous quality level.
        assertEquals(1, plan.report(slowFrames()));
        for (int i = 0; i < 3; i++) assertEquals(1, scaled.report(fastFrames()));
        assertEquals(0, scaled.report(fastFrames()));
        assertFalse(profile.plan(1600, 2560).isScaled());
    }

    @Test
    public void shortOrSchedulingOnlySamplesDoNotLowerQuality() {
        RrSurfaceResolution.Profile profile = new RrSurfaceResolution.Profile(false, false);
        RrSurfaceResolution.Plan plan = profile.plan(1600, 2560);
        RrSurfaceResolution.FrameStats shortRun = new RrSurfaceResolution.FrameStats();
        for (int i = 0; i < 5; i++) shortRun.sample(1 + i * 30_000_000L,
                20_000_000L, 16_666_667L);
        for (int run = 0; run < 3; run++) assertEquals(0, plan.report(shortRun));
        RrSurfaceResolution.FrameStats scheduling = new RrSurfaceResolution.FrameStats();
        for (int i = 0; i < 15; i++) scheduling.sample(1 + i * 34_000_000L,
                1_000_000L, 16_666_667L);
        assertEquals(0, plan.report(scheduling));
        assertEquals(0, plan.report(scheduling));
    }

    @Test
    public void qualityFeedbackIsIsolatedByEffectDisplayAndArea() {
        RrSurfaceResolution.Plan plan = RrSurfaceResolution.choose(71, 7, 1600, 2560,
                false, false);
        plan.report(slowFrames());
        plan.report(slowFrames());
        assertTrue(RrSurfaceResolution.choose(71, 7, 1600, 2560, false, false).isScaled());
        assertFalse(RrSurfaceResolution.choose(71, 8, 1600, 2560, false, false).isScaled());
        assertFalse(RrSurfaceResolution.choose(72, 7, 1600, 2560, false, false).isScaled());
        assertFalse(RrSurfaceResolution.choose(71, 7, 800, 2560, false, false).isScaled());
    }

    private static RrSurfaceResolution.FrameStats slowFrames() {
        RrSurfaceResolution.FrameStats stats = new RrSurfaceResolution.FrameStats();
        for (int i = 0; i < 15; i++) stats.sample(1 + i * 34_000_000L,
                18_000_000L, 16_666_667L);
        return stats;
    }

    private static RrSurfaceResolution.FrameStats fastFrames() {
        RrSurfaceResolution.FrameStats stats = new RrSurfaceResolution.FrameStats();
        for (int i = 0; i < 15; i++) stats.sample(1 + i * 16_666_667L,
                2_000_000L, 16_666_667L);
        return stats;
    }
}
