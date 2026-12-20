/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.internal.policy;

import android.animation.Animator;
import android.animation.AnimatorSet;
import android.animation.ObjectAnimator;
import android.animation.StateListAnimator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.os.Binder;
import android.provider.Settings;
import android.view.View;
import android.view.animation.AlphaAnimation;
import android.view.animation.Animation;
import android.view.animation.AnimationSet;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.view.animation.RotateAnimation;
import android.view.animation.ScaleAnimation;
import android.view.animation.TranslateAnimation;

/** Shared, bounded RR animation settings and effects. @hide */
public final class RrAnimationStyle {
    public static final String WINDOW = "rr_animation_window";
    public static final String WINDOW_SPEED = "rr_animation_window_speed";
    public static final String TOAST_IN = "rr_animation_toast_in";
    public static final String TOAST_OUT = "rr_animation_toast_out";
    public static final String TOAST_SPEED = "rr_animation_toast_speed";
    public static final String POWER_IN = "rr_animation_power_in";
    public static final String POWER_OUT = "rr_animation_power_out";
    public static final String POWER_SPEED = "rr_animation_power_speed";
    public static final String POWER_ACTION = "rr_animation_power_action";

    public static final int DEFAULT = 0;
    public static final int ROTATION = 1;
    public static final int FLIP = 2;
    public static final int ZOOM = 3;
    public static final int SLIDE = 4;
    public static final int FADE = 5;
    public static final int BOUNCE = 6;

    public static final int MIN_SPEED = 50;
    public static final int MAX_SPEED = 150;
    public static final int DEFAULT_SPEED = 100;

    private static final OvershootInterpolator BOUNCE_INTERPOLATOR =
            new OvershootInterpolator(1.2f);

    private RrAnimationStyle() {}

    public static int style(Context context, String key, int userId) {
        int value = read(context, key, DEFAULT, userId);
        if (value < DEFAULT || value > BOUNCE) return DEFAULT;
        if ((TOAST_IN.equals(key) || TOAST_OUT.equals(key))
                && (value == ROTATION || value == FLIP)) return DEFAULT;
        if ((POWER_IN.equals(key) || POWER_OUT.equals(key)) && value == FLIP) return DEFAULT;
        if (POWER_ACTION.equals(key) && value != ZOOM && value != FADE) return DEFAULT;
        return value;
    }

    public static int speed(Context context, String key, int userId) {
        int value = read(context, key, DEFAULT_SPEED, userId);
        return Math.max(MIN_SPEED, Math.min(MAX_SPEED, value));
    }

    private static int read(Context context, String key, int defaultValue, int userId) {
        final long identity = Binder.clearCallingIdentity();
        try {
            return Settings.Secure.getIntForUser(context.getContentResolver(), key,
                    defaultValue, userId);
        } finally {
            Binder.restoreCallingIdentity(identity);
        }
    }

    public static long duration(long base, int speed) {
        return Math.round(base * 100f / Math.max(MIN_SPEED, Math.min(MAX_SPEED, speed)));
    }

    /** Surface-safe affine effects (no perspective matrix on SurfaceControl). */
    public static Animation windowAnimation(int style, boolean enter, int speed) {
        AnimationSet set = new AnimationSet(false);
        long duration = duration(300, speed);
        Animation alpha = new AlphaAnimation(enter ? 0f : 1f, enter ? 1f : 0f);
        alpha.setInterpolator(enter ? new DecelerateInterpolator()
                : new AccelerateInterpolator());
        alpha.setDuration(duration);
        set.addAnimation(alpha);

        Animation motion = null;
        final int rel = Animation.RELATIVE_TO_SELF;
        switch (style) {
            case ROTATION:
                motion = new RotateAnimation(enter ? -28f : 0f, enter ? 0f : 28f,
                        rel, 0.5f, rel, 0.5f);
                break;
            case FLIP:
                motion = new ScaleAnimation(enter ? 0.12f : 1f, enter ? 1f : 0.12f,
                        1f, 1f, rel, 0.5f, rel, 0.5f);
                break;
            case ZOOM:
            case BOUNCE:
                float scale = style == BOUNCE ? 0.78f : 0.84f;
                motion = new ScaleAnimation(enter ? scale : 1f, enter ? 1f : scale,
                        enter ? scale : 1f, enter ? 1f : scale, rel, 0.5f, rel, 0.5f);
                break;
            case SLIDE:
                motion = new TranslateAnimation(rel, 0f, rel, 0f,
                        rel, enter ? 0.20f : 0f, rel, enter ? 0f : 0.20f);
                break;
            default:
                break;
        }
        if (motion != null) {
            motion.setDuration(duration);
            motion.setInterpolator(style == BOUNCE && enter
                    ? new OvershootInterpolator(1.2f)
                    : enter ? new DecelerateInterpolator() : new AccelerateInterpolator());
            set.addAnimation(motion);
        }
        return set;
    }

    /** Keep the background activity opaque while the foreground is animated. */
    public static Animation stationaryWindow(int speed) {
        Animation animation = new AlphaAnimation(1f, 1f);
        animation.setDuration(duration(300, speed));
        return animation;
    }

    /** Apply a view effect at visibility progress p (0 = hidden, 1 = shown). */
    public static void applyViewProgress(View view, int style, float p, boolean enter,
            float slidePx) {
        p = Math.max(0f, Math.min(1f, p));
        float hidden = 1f - p;
        view.setAlpha(p);
        view.setTranslationX(0f);
        view.setTranslationY(style == SLIDE ? slidePx * hidden : 0f);
        view.setRotation(style == ROTATION ? (enter ? -28f : 28f) * hidden : 0f);
        float scale = 1f;
        if (style == ZOOM || style == DEFAULT) scale = 1f - 0.16f * hidden;
        if (style == BOUNCE) {
            scale = 1f - 0.22f * hidden;
            if (enter) scale = 0.78f + 0.22f
                    * BOUNCE_INTERPOLATOR.getInterpolation(p);
        }
        view.setScaleX(style == FLIP ? 1f - 0.88f * hidden : scale);
        view.setScaleY(scale);
    }

    public static Animator viewAnimator(View view, int style, boolean enter, long duration,
            float slidePx) {
        ValueAnimator animator = ValueAnimator.ofFloat(enter ? 0f : 1f, enter ? 1f : 0f);
        animator.setDuration(duration);
        animator.setInterpolator(enter ? new DecelerateInterpolator()
                : new AccelerateInterpolator());
        animator.addUpdateListener(value -> applyViewProgress(view, style,
                (float) value.getAnimatedValue(), enter, slidePx));
        return animator;
    }

    /** Non-blocking press feedback; never delay or replace an action's click listener. */
    public static void configureAction(View view, int style) {
        if (style != ZOOM && style != FADE) return;
        StateListAnimator animator = new StateListAnimator();
        animator.addState(new int[] {android.R.attr.state_pressed, android.R.attr.state_enabled},
                actionAnimator(view, style, true));
        animator.addState(new int[0], actionAnimator(view, style, false));
        view.setStateListAnimator(animator);
    }

    private static Animator actionAnimator(View view, int style, boolean pressed) {
        Animator animator;
        if (style == FADE) {
            animator = ObjectAnimator.ofFloat(view, View.ALPHA, pressed ? 0.62f : 1f);
        } else {
            AnimatorSet set = new AnimatorSet();
            float scale = pressed ? 0.92f : 1f;
            set.playTogether(ObjectAnimator.ofFloat(view, View.SCALE_X, scale),
                    ObjectAnimator.ofFloat(view, View.SCALE_Y, scale));
            animator = set;
        }
        animator.setDuration(pressed ? 90 : 140);
        return animator;
    }
}
