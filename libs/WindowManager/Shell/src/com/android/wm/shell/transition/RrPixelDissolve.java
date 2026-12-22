// SPDX-License-Identifier: Apache-2.0
package com.android.wm.shell.transition;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Point;
import android.graphics.PorterDuff;
import android.graphics.Rect;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.hardware.HardwareBuffer;
import android.util.Log;
import android.view.Surface;
import android.view.SurfaceControl;
import android.view.animation.AlphaAnimation;
import android.view.animation.LinearInterpolator;
import android.window.ScreenCapture.ScreenCaptureParams;
import android.window.ScreenCaptureInternal;

import com.android.internal.policy.RrAnimationStyle;
import com.android.internal.policy.RrFracture;

import java.util.concurrent.Executor;

/** A short-lived, masked copy of the foreground layer. The live leash supplies the fade fallback. */
final class RrPixelDissolve extends AlphaAnimation {
    private static final String TAG = "RrPixelDissolve";
    private final boolean mEnter;
    private final int mStyle;
    private final int mAccent;
    private RrFracture mFracture;
    private final Paint mPaint = new Paint();
    private SurfaceControl mOverlay;
    private Surface mSurface;
    private RuntimeShader mMask;
    private boolean mClosed;
    private boolean mFailed;

    RrPixelDissolve(boolean enter, int speed, int style, int accent) {
        super(enter ? 0f : 1f, enter ? 1f : 0f);
        mEnter = enter;
        mStyle = style;
        mAccent = accent;
        setInterpolator(new LinearInterpolator());
        setDuration(RrAnimationStyle.duration(300, speed));
    }

    void prepare(SurfaceControl leash, SurfaceControl root, Rect crop, Point offset,
            SurfaceControl.Transaction start, SurfaceControl.Transaction finish,
            ValueAnimator animator, Executor animationExecutor) {
        final int w = crop.width();
        final int h = crop.height();
        if (animator.getDuration() == 0 || crop.isEmpty() || (long) w * h > 5000000L) return;
        animator.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator animation) { release(); }
            @Override public void onAnimationCancel(Animator animation) { release(); }
        });
        try {
            // Never request secure or protected pixels. Only the changing app, never the display.
            final var args = new ScreenCaptureInternal.LayerCaptureArgs.Builder(leash)
                    .setChildrenOnly(true)
                    .setSourceCrop(crop)
                    .setSecureContentPolicy(ScreenCaptureParams.SECURE_CONTENT_POLICY_THROW_EXCEPTION)
                    .setProtectedContentPolicy(
                            ScreenCaptureParams.PROTECTED_CONTENT_POLICY_THROW_EXCEPTION)
                    .build();
            mOverlay = new SurfaceControl.Builder().setName(TAG).setParent(root)
                    .setBufferSize(w, h).setFormat(PixelFormat.RGBA_8888)
                    .setOpaque(false).setHidden(true).build();
            finish.reparent(mOverlay, null);
            start.setRelativeLayer(mOverlay, leash, 1).setPosition(mOverlay, offset.x, offset.y);
            start.setAlpha(leash, mEnter ? 0f : 1f);
            // Deliver once on the animation thread. Never wait for SurfaceFlinger on Shell main.
            int result = ScreenCaptureInternal.captureLayers(args,
                    new ScreenCaptureInternal.ScreenCaptureListener((shot, status) ->
                            animationExecutor.execute(() -> receive(shot, status, w, h))));
            if (result != 0) mFailed = true;
        } catch (RuntimeException e) {
            mFailed = true;
            Log.w(TAG, "Using window fade", e);
        }
    }

    private void receive(ScreenCaptureInternal.ScreenshotHardwareBuffer shot, int status,
            int width, int height) {
        if (shot == null || shot.getHardwareBuffer() == null) {
            mFailed = true;
            return;
        }
        try (HardwareBuffer buffer = shot.getHardwareBuffer()) {
            if (mClosed || mFailed || status != 0 || shot.containsSecureLayers()
                    || shot.containsHdrLayers() || buffer.getWidth() != width
                    || buffer.getHeight() != height) {
                mFailed = true;
                return;
            }
            Bitmap page = Bitmap.wrapHardwareBuffer(buffer, shot.getColorSpace());
            if (page == null) {
                mFailed = true;
                return;
            }
            if (mStyle == RrAnimationStyle.FRACTURE) {
                mFracture = new RrFracture(page);
            } else {
                if (mStyle == RrAnimationStyle.TIME_ECHO) {
                    mMask = RrAnimationStyle.timeEchoMask(mAccent);
                } else if (mStyle == RrAnimationStyle.INK_BLEED) {
                    mMask = RrAnimationStyle.inkBleedMask(mAccent);
                } else if (mStyle == RrAnimationStyle.DOMINO) {
                    mMask = RrAnimationStyle.dominoMask(mAccent);
                } else if (mStyle == RrAnimationStyle.PRISM_SHIFT) {
                    mMask = RrAnimationStyle.prismShiftMask(mAccent);
                } else if (mStyle == RrAnimationStyle.GRAVITY_WELL) {
                    mMask = RrAnimationStyle.gravityWellMask(mAccent);
                } else if (mStyle == RrAnimationStyle.LIQUID_PEEL) {
                    mMask = RrAnimationStyle.liquidPeelMask();
                } else {
                    mMask = RrAnimationStyle.pixelMask();
                }
                mMask.setFloatUniform("size", width, height);
                mMask.setInputShader("page", new BitmapShader(page, Shader.TileMode.CLAMP,
                        Shader.TileMode.CLAMP));
                mPaint.setShader(mMask);
            }
            mSurface = new Surface(mOverlay);
        } catch (RuntimeException e) {
            mFailed = true;
            Log.w(TAG, "Cannot prepare mask", e);
        }
    }

    /** Called only by the existing Shell animator. Switch surfaces in its frame transaction. */
    float drawFrame(SurfaceControl.Transaction transaction, float visibility) {
        if (mClosed || mOverlay == null || mFailed) return visibility;
        float progress = mEnter ? visibility : 1f - visibility;
        if (progress >= 1f) {
            transaction.hide(mOverlay);
            return visibility;
        }
        if (mSurface == null) {
            // A late capture must not replace a fade already in progress.
            if (progress >= 0.12f) {
                mFailed = true;
                return visibility;
            }
            return mEnter ? 0f : 1f;
        }
        try {
            Canvas canvas = mSurface.lockHardwareCanvas();
            try {
                canvas.drawColor(0, PorterDuff.Mode.CLEAR);
                if (mFracture != null) {
                    mFracture.draw(canvas, visibility);
                } else {
                    mMask.setFloatUniform("visibility", visibility);
                    canvas.drawPaint(mPaint);
                }
            } finally {
                mSurface.unlockCanvasAndPost(canvas);
            }
            transaction.show(mOverlay);
            return 0f;
        } catch (RuntimeException e) {
            transaction.hide(mOverlay);
            mFailed = true;
            Log.w(TAG, "Cannot draw mask", e);
            return visibility;
        }
    }

    private void release() {
        if (mClosed) return;
        mClosed = true;
        if (mSurface != null) mSurface.release();
        if (mOverlay != null) mOverlay.release();
        mPaint.setShader(null);
        mMask = null;
        mFracture = null;
        mSurface = null;
        mOverlay = null;
    }
}
