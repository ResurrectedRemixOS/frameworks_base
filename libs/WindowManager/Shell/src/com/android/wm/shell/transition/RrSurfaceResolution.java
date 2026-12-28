/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.wm.shell.transition;

import java.util.LinkedHashMap;

/** Resolution budget for RR mask buffers, independent of screen geometry and animation speed. */
final class RrSurfaceResolution {
    private static final long LOW_MEMORY_PIXELS = 2_000_000L;
    private static final long DEFAULT_PIXELS = 5_000_000L;
    private static final long HIGH_QUALITY_PIXELS = 8_294_400L;
    private static final int MAX_BUFFER_SIDE = 8192;
    private static final int MAX_PROFILES = 48;
    private static final float[] QUALITY_STEPS = {1f, .85f, .70f, .55f};

    // Scope feedback by display, effect and source area. A slow tablet pane or heavy
    // shader must not reduce the resolution of unrelated, smooth transitions.
    private record Key(int display, int style, long areaBucket, boolean lowMemory,
            boolean highQuality) {}
    private static final LinkedHashMap<Key, Profile> sProfiles =
            new LinkedHashMap<>(16, .75f, true);

    private RrSurfaceResolution() {}

    static Plan choose(int display, int style, int width, int height,
            boolean lowMemory, boolean highQuality) {
        return choose(display, style, width, height, lowMemory, highQuality, 0);
    }

    static synchronized Plan choose(int display, int style, int width, int height,
            boolean lowMemory, boolean highQuality, int thermalLevel) {
        if (width <= 0 || height <= 0) throw new IllegalArgumentException("Empty capture");
        highQuality &= !lowMemory;
        final long pixels = (long) width * height;
        final Key key = new Key(display, style, (pixels - 1) / 1_000_000L,
                lowMemory, highQuality);
        Profile profile = sProfiles.get(key);
        if (profile == null) {
            profile = new Profile(lowMemory, highQuality);
            sProfiles.put(key, profile);
            if (sProfiles.size() > MAX_PROFILES) {
                sProfiles.remove(sProfiles.keySet().iterator().next());
            }
        }
        return profile.plan(width, height, thermalLevel);
    }

    /** The dimensions and transformation stay fixed for the whole transition. */
    static final class Plan {
        final int sourceWidth;
        final int sourceHeight;
        final int width;
        final int height;
        final int level;
        final boolean highQuality;
        private final Profile mProfile;

        private Plan(int sourceWidth, int sourceHeight, int width, int height,
                int level, boolean highQuality, Profile profile) {
            this.sourceWidth = sourceWidth;
            this.sourceHeight = sourceHeight;
            this.width = width;
            this.height = height;
            this.level = level;
            this.highQuality = highQuality;
            mProfile = profile;
        }

        boolean isScaled() {
            return width != sourceWidth || height != sourceHeight;
        }

        // SurfaceFlinger truncates source size * frameScale to an integer. Aim
        // inside the desired pixel rather than risking a float round-down by one.
        float captureScaleX() {
            return width == sourceWidth ? 1f : (width + .25f) / sourceWidth;
        }

        float captureScaleY() {
            return height == sourceHeight ? 1f : (height + .25f) / sourceHeight;
        }

        float expandX() {
            return sourceWidth / (float) width;
        }

        float expandY() {
            return sourceHeight / (float) height;
        }

        int report(FrameStats stats) {
            return mProfile == null ? level : mProfile.report(level, stats);
        }
    }

    /** One profile adjusts only future captures, after repeated sustained overload. */
    static final class Profile {
        private final boolean mLowMemory;
        private final boolean mHighQuality;
        private int mLevel;
        private int mSlowRuns;
        private int mFastRuns;

        Profile(boolean lowMemory, boolean highQuality) {
            mLowMemory = lowMemory;
            mHighQuality = highQuality && !lowMemory;
            mLevel = lowMemory ? 1 : 0;
        }

        Plan plan(int width, int height) {
            return plan(width, height, 0);
        }

        synchronized Plan plan(int width, int height, int thermalLevel) {
            final long pixels = (long) width * height;
            final long budget = mLowMemory ? LOW_MEMORY_PIXELS
                    : mHighQuality ? HIGH_QUALITY_PIXELS : DEFAULT_PIXELS;
            final double safe = Math.min(1d, Math.min(Math.sqrt(budget / (double) pixels),
                    MAX_BUFFER_SIDE / (double) Math.max(width, height)));
            // Never compound the pressure limit with an existing quality reduction.
            // Do not feed temporarily scaled runs into the cool device's profile.
            final int level = Math.min(QUALITY_STEPS.length - 1, Math.max(thermalLevel, mLevel));
            final double scale = safe * QUALITY_STEPS[level];
            return new Plan(width, height, Math.max(1, (int) Math.floor(width * scale)),
                    Math.max(1, (int) Math.floor(height * scale)), level, mHighQuality,
                    thermalLevel > 0 ? null : this);
        }

        synchronized int report(int usedLevel, FrameStats stats) {
            // A strong hardware capability signal keeps full quality within the safety budget.
            // Ignore short/cancelled samples and stale concurrent transition results.
            if (mHighQuality || usedLevel != mLevel || stats.samples < 8) return mLevel;
            if (stats.slow * 3 >= stats.samples) {
                mFastRuns = 0;
                if (++mSlowRuns >= 2) {
                    mLevel = Math.min(QUALITY_STEPS.length - 1, mLevel + 1);
                    mSlowRuns = 0;
                }
            } else if (stats.slow * 10 <= stats.samples) {
                mSlowRuns = 0;
                if (++mFastRuns >= 4) {
                    mLevel = Math.max(0, mLevel - 1);
                    mFastRuns = 0;
                }
            } else {
                mSlowRuns = mFastRuns = 0;
            }
            return mLevel;
        }
    }

    /** Samples the mask draw path, not application or Recents frame statistics. */
    static final class FrameStats {
        private long mLastStart;
        private int mWarmupFrames;
        int samples;
        int slow;

        void sample(long startNanos, long drawNanos, long intervalNanos) {
            if (intervalNanos <= 0) intervalNanos = 16_666_667L;
            final long gap = mLastStart == 0 ? 0 : startNanos - mLastStart;
            mLastStart = startNanos;
            // Exclude capture, shader warm-up and the first couple of animation frames.
            if (++mWarmupFrames <= 2) return;
            samples++;
            // A long callback gap alone can come from unrelated scheduling. Require
            // some evidence of work on the mask path before reducing visual quality.
            if (drawNanos >= intervalNanos * .9
                    || (gap >= intervalNanos * 1.65 && drawNanos >= intervalNanos * .35)) {
                slow++;
            }
        }
    }
}
