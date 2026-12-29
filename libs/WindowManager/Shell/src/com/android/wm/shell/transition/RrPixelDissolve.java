// SPDX-License-Identifier: Apache-2.0
package com.android.wm.shell.transition;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.app.ActivityManager;
import android.graphics.BLASTBufferQueue;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Point;
import android.graphics.PorterDuff;
import android.graphics.Rect;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.hardware.HardwareBuffer;
import android.os.Build;
import android.util.Log;
import android.view.Choreographer;
import android.view.Surface;
import android.view.SurfaceControl;
import android.view.animation.AlphaAnimation;
import android.view.animation.LinearInterpolator;
import android.window.ScreenCapture.ScreenCaptureParams;
import android.window.ScreenCaptureInternal;

import com.android.internal.policy.RrAnimationStyle;
import com.android.internal.policy.RrFracture;
import com.android.wm.shell.common.ShellExecutor;

import java.util.function.ObjIntConsumer;

/** A short-lived, masked copy of the foreground layer. The live leash supplies the fade fallback. */
final class RrPixelDissolve extends AlphaAnimation {
    private static final String TAG = "RrPixelDissolve";
    // Wait for the first rendered mask, not a fixed number of frames. Preparation is separate
    // from the selected effect duration and cannot stall the transition indefinitely.
    private static final long MAX_CAPTURE_PREPARE_MS = 240;
    private static final int PAGE_PROBE_SIZE = 16;
    private static final long CAPTURE_RETRY_MS = 24;

    /** Marker for the live page behind a surface effect, never used by native animations. */
    static final class Backdrop extends AlphaAnimation {
        Backdrop(int speed) {
            super(1f, 1f);
            setDuration(RrAnimationStyle.duration(RrAnimationStyle.WINDOW_DURATION_MS, speed));
        }
    }

    private final boolean mEnter;
    private final int mStyle;
    private final int mAccent;
    private RrFracture mFracture;
    private final Paint mPaint = new Paint();
    private final RrSurfaceCaptureAttempts mCaptureAttempts = new RrSurfaceCaptureAttempts();
    private SurfaceControl mOverlay;
    private BLASTBufferQueue mQueue;
    private Surface mSurface;
    private SurfaceControl.Transaction mFirstMask;
    private boolean mMaskReady;
    private RuntimeShader mMask;
    private boolean mClosed;
    private boolean mFailed;
    private RrSurfaceCaptureGate mCaptureGate;
    private RrSurfaceResolution.Plan mResolution;
    private final RrSurfaceResolution.FrameStats mFrameStats =
            new RrSurfaceResolution.FrameStats();
    private boolean mPlaybackCompleted;

    RrPixelDissolve(boolean enter, int speed, int style, int accent) {
        super(enter ? 0f : 1f, enter ? 1f : 0f);
        mEnter = enter;
        mStyle = style;
        mAccent = accent;
        setInterpolator(new LinearInterpolator());
        setDuration(RrAnimationStyle.duration(RrAnimationStyle.WINDOW_DURATION_MS, speed));
    }

    void prepare(SurfaceControl leash, SurfaceControl root, Rect crop, Point offset, int maskLayer,
            int displayId, SurfaceControl.Transaction start, SurfaceControl.Transaction finish,
            ValueAnimator animator, ShellExecutor animationExecutor) {
        final int w = crop.width();
        final int h = crop.height();
        if (animator.getDuration() == 0 || crop.isEmpty()) {
            markFailure("invalid or unsupported capture bounds=" + w + "x" + h
                    + " duration=" + animator.getDuration());
            return;
        }
        final boolean lowMemory = !ActivityManager.isHighEndGfx();
        // Media performance class is a conservative capability hint, not a GPU benchmark.
        // Unclassified devices start at full quality too, then use sustained draw feedback.
        final boolean highQuality = !lowMemory
                && Build.VERSION.MEDIA_PERFORMANCE_CLASS >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE;
        mResolution = RrSurfaceResolution.choose(displayId, mStyle, w, h, lowMemory, highQuality);
        mCaptureGate = new RrSurfaceCaptureGate(animationExecutor, MAX_CAPTURE_PREPARE_MS,
                () -> markFailure("capture deadline expired"));
        animator.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator animation) { release(true); }
            @Override public void onAnimationCancel(Animator animation) { release(false); }
        });
        try {
            mOverlay = new SurfaceControl.Builder().setName(TAG).setParent(root)
                    .setBufferSize(mResolution.width, mResolution.height)
                    .setFormat(PixelFormat.RGBA_8888)
                    .setOpaque(false).setHidden(true).build();
            finish.reparent(mOverlay, null);
            // The overlay is a sibling with its own absolute layer; it must not be
            // traversed or hidden as a relative child of the source during capture/playback.
            start.setLayer(mOverlay, maskLayer).setPosition(mOverlay, offset.x, offset.y);
            // Scale only the dedicated effect buffer back to its original bounds.
            // The live app, pane position, and foreground/mask Z ordering do not change.
            if (mResolution.isScaled()) {
                start.setMatrix(mOverlay, mResolution.expandX(), 0f, 0f, mResolution.expandY());
            }
            start.show(leash).setAlpha(leash, mEnter ? 0f : 1f);
            // Commit the new leash hierarchy before capturing.
            start.addTransactionCommittedListener(animationExecutor, () -> {
                if (mEnter) {
                    captureWhenShown(leash, crop, animationExecutor);
                } else {
                    requestCapture(leash, crop, animationExecutor);
                }
            });
        } catch (RuntimeException e) {
            Log.w(TAG, "Cannot create effect surface", e);
            fail("effect surface preparation failed");
        }
    }

    private int capture(SurfaceControl leash, Rect crop, float scaleX, float scaleY,
            ShellExecutor executor,
            ObjIntConsumer<ScreenCaptureInternal.ScreenshotHardwareBuffer> receiver) {
        // Never request secure/protected pixels or capture the display itself.
        final var args = new ScreenCaptureInternal.LayerCaptureArgs.Builder(leash)
                .setChildrenOnly(true)
                .setSourceCrop(crop)
                .setFrameScale(scaleX, scaleY)
                .setSecureContentPolicy(ScreenCaptureParams.SECURE_CONTENT_POLICY_THROW_EXCEPTION)
                .setProtectedContentPolicy(
                        ScreenCaptureParams.PROTECTED_CONTENT_POLICY_THROW_EXCEPTION)
                .build();
        return ScreenCaptureInternal.captureLayers(args,
                new ScreenCaptureInternal.ScreenCaptureListener((shot, status) ->
                        executor.execute(() -> receiver.accept(shot, status))));
    }

    private void captureWhenShown(SurfaceControl leash, Rect crop, ShellExecutor executor) {
        if (mClosed || mFailed) return;
        try {
            final int result = capture(leash, crop, (PAGE_PROBE_SIZE + .25f) / crop.width(),
                    (PAGE_PROBE_SIZE + .25f) / crop.height(), executor, (shot, status) -> {
                        if (isBlank(shot) && status == 0) {
                            captureWhenShown(leash, crop, executor);
                        } else {
                            requestCapture(leash, crop, executor);
                        }
                    });
            if (result != 0) requestCapture(leash, crop, executor);
        } catch (RuntimeException e) {
            Log.w(TAG, "Capture failed", e);
            fail("capture exception");
        }
    }

    private static boolean isBlank(ScreenCaptureInternal.ScreenshotHardwareBuffer shot) {
        if (shot == null) return true;
        try (HardwareBuffer buffer = shot.getHardwareBuffer()) {
            final Bitmap page = Bitmap.wrapHardwareBuffer(buffer, shot.getColorSpace())
                    .copy(Bitmap.Config.ARGB_8888, false);
            final int[] pixels = new int[page.getWidth() * page.getHeight()];
            page.getPixels(pixels, 0, page.getWidth(), 0, 0, page.getWidth(), page.getHeight());
            int shown = 0;
            for (int pixel : pixels) {
                if (Color.alpha(pixel) != 0) shown++;
            }
            return shown * 2 < pixels.length;
        } catch (RuntimeException e) {
            return false;
        }
    }

    private void requestCapture(SurfaceControl leash, Rect crop, ShellExecutor executor) {
        if (mClosed || mFailed || mSurface != null) return;
        final int attempt = mCaptureAttempts.begin();
        if (attempt == 0) return;
        final int result;
        try {
            result = capture(leash, crop, mResolution.captureScaleX(),
                    mResolution.captureScaleY(), executor,
                    (shot, status) -> receive(shot, status, attempt, leash, crop, executor));
        } catch (RuntimeException e) {
            if (claimCaptureResult(attempt)) {
                Log.w(TAG, "Capture failed", e);
                fail("capture exception");
            }
            return;
        }
        if (result != 0 && claimCaptureResult(attempt)) {
            // Do not repeat permission/secure content failures. Only retry transient
            // source-not-ready status codes, and only within the existing capture deadline.
            captureFailure("capture request status=" + result,
                    RrSurfaceCaptureAttempts.isTransientStatus(result), leash, crop, executor);
        }
    }

    private boolean claimCaptureResult(int attempt) {
        return !mClosed && !mFailed && mCaptureAttempts.claim(attempt);
    }

    private void captureFailure(String reason, boolean retryable, SurfaceControl leash, Rect crop,
            ShellExecutor executor) {
        if (mClosed || mFailed) return;
        if (retryable && mCaptureAttempts.canRetry()) {
            Log.i(TAG, "Retrying capture: style=" + mStyle + " entering=" + mEnter + " " + reason);
            executor.executeDelayed(() -> requestCapture(leash, crop, executor), CAPTURE_RETRY_MS);
        } else {
            fail(reason);
        }
    }

    void startWhenReady(Runnable play) {
        if (mCaptureGate == null) {
            play.run();
        } else {
            mCaptureGate.await(play);
        }
    }

    /** Prevent a callback from starting playback after merge/end/cancel. */
    boolean abortPendingStart() {
        final boolean pending = mCaptureGate != null && mCaptureGate.close();
        if (pending) mFailed = true;
        return pending;
    }

    private void markFailure(String reason) {
        if (mClosed || mFailed) return;
        mFailed = true;
        Log.i(TAG, "Using window fade: style=" + mStyle + " entering=" + mEnter + " " + reason);
    }

    private void fail(String reason) {
        markFailure(reason);
        if (mCaptureGate != null) mCaptureGate.ready();
    }

    private void receive(ScreenCaptureInternal.ScreenshotHardwareBuffer shot, int status,
            int attempt, SurfaceControl leash, Rect crop, ShellExecutor executor) {
        final int width = mResolution.width;
        final int height = mResolution.height;
        // Even a rejected or late callback owns a buffer that must be closed.
        try (HardwareBuffer buffer = shot == null ? null : shot.getHardwareBuffer()) {
            if (!claimCaptureResult(attempt)) return;
            if (shot != null && (shot.containsSecureLayers() || shot.containsHdrLayers())) {
                fail("capture rejected secure=" + shot.containsSecureLayers()
                        + " hdr=" + shot.containsHdrLayers());
                return;
            }
            if (buffer == null) {
                captureFailure("empty capture status=" + status,
                        status == 0 || RrSurfaceCaptureAttempts.isTransientStatus(status),
                        leash, crop, executor);
                return;
            }
            if (status != 0 || buffer.getWidth() != width || buffer.getHeight() != height) {
                captureFailure("capture rejected status=" + status + " size=" + buffer.getWidth()
                        + "x" + buffer.getHeight() + " expected=" + width + "x" + height,
                        status == 0 || RrSurfaceCaptureAttempts.isTransientStatus(status),
                        leash, crop, executor);
                return;
            }
            Bitmap page = Bitmap.wrapHardwareBuffer(buffer, shot.getColorSpace());
            if (page == null) {
                fail("could not wrap capture");
                return;
            }
            if (mStyle == RrAnimationStyle.FRACTURE) {
                mFracture = new RrFracture(page, mAccent);
            } else {
                mMask = RrAnimationStyle.obtainMask(mStyle, mAccent);
                // Keep the authored shader geometry and constants in source pixels even
                // when its input and render target are smaller.
                mMask.setFloatUniform("size", mResolution.sourceWidth, mResolution.sourceHeight);
                BitmapShader pageShader = new BitmapShader(page, Shader.TileMode.CLAMP,
                        Shader.TileMode.CLAMP);
                if (mResolution.isScaled()) {
                    Matrix sampleMatrix = new Matrix();
                    sampleMatrix.setScale(mResolution.expandX(), mResolution.expandY());
                    pageShader.setLocalMatrix(sampleMatrix);
                    pageShader.setFilterMode(BitmapShader.FILTER_MODE_LINEAR);
                }
                mMask.setInputShader("page", pageShader);
                mPaint.setShader(mMask);
            }
            mQueue = new BLASTBufferQueue(TAG, false);
            mQueue.update(mOverlay, width, height, PixelFormat.RGBA_8888);
            mQueue.syncNextTransaction(mask -> executor.execute(() -> onFirstMask(mask)));
            mSurface = mQueue.createSurface();
            drawMask(mEnter ? 0f : 1f);
        } catch (RuntimeException e) {
            Log.w(TAG, "Cannot prepare mask", e);
            fail("mask preparation failed");
        }
    }

    private void onFirstMask(SurfaceControl.Transaction mask) {
        if (mClosed || mFailed) {
            mask.close();
            return;
        }
        mFirstMask = mask;
        mMaskReady = true;
        mCaptureGate.ready();
    }

    /** Called only by the existing Shell animator. Switch surfaces in its frame transaction. */
    float drawFrame(SurfaceControl.Transaction transaction, float visibility) {
        if (mClosed || mOverlay == null || mFailed) return visibility;
        float progress = mEnter ? visibility : 1f - visibility;
        if (progress >= 1f) {
            mPlaybackCompleted = true;
            transaction.hide(mOverlay);
            return visibility;
        }
        if (!mMaskReady) {
            // Never switch from a partially played fade to a late screenshot. Normally
            // the readiness gate prevents playback before the initial mask is queued.
            if (progress > 0f) {
                markFailure("capture not ready at playback");
            }
            return visibility;
        }
        try {
            if (mFirstMask != null) {
                transaction.merge(mFirstMask).show(mOverlay);
                mFirstMask.close();
                mFirstMask = null;
            }
            if (progress > 0f) {
                final long frameStart = System.nanoTime();
                drawMask(visibility);
                final long drawTime = System.nanoTime() - frameStart;
                mFrameStats.sample(frameStart, drawTime,
                        Choreographer.getInstance().getFrameIntervalNanos());
            }
            return 0f;
        } catch (RuntimeException e) {
            transaction.hide(mOverlay);
            markFailure("mask drawing failed");
            Log.w(TAG, "Cannot draw mask", e);
            return visibility;
        }
    }

    private void drawMask(float visibility) {
        Canvas canvas = mSurface.lockHardwareCanvas();
        try {
            canvas.drawColor(0, PorterDuff.Mode.CLEAR);
            if (mFracture != null) {
                mFracture.draw(canvas, visibility);
            } else {
                mMask.setFloatUniform("visibility", visibility);
                if (mResolution.isScaled()) {
                    int save = canvas.save();
                    canvas.scale(1f / mResolution.expandX(), 1f / mResolution.expandY());
                    canvas.drawRect(0, 0, mResolution.sourceWidth, mResolution.sourceHeight, mPaint);
                    canvas.restoreToCount(save);
                } else {
                    // Identical to the verified full-resolution implementation.
                    canvas.drawPaint(mPaint);
                }
            }
        } finally {
            mSurface.unlockCanvasAndPost(canvas);
        }
    }

    private void release(boolean completed) {
        if (mClosed) return;
        mClosed = true;
        if (completed && mPlaybackCompleted && !mFailed && mResolution != null) {
            mResolution.report(mFrameStats);
        }
        if (mCaptureGate != null) mCaptureGate.close();
        if (mFirstMask != null) mFirstMask.close();
        if (mSurface != null) mSurface.release();
        if (mQueue != null) mQueue.destroy();
        if (mOverlay != null) mOverlay.release();
        mPaint.setShader(null);
        if (mMask != null) RrAnimationStyle.recycleMask(mStyle, mMask);
        mMask = null;
        mFracture = null;
        mFirstMask = null;
        mSurface = null;
        mQueue = null;
        mOverlay = null;
    }
}
