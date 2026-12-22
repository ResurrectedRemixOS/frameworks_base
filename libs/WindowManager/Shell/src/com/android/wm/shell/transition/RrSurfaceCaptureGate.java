/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.wm.shell.transition;

import com.android.wm.shell.common.ShellExecutor;

/** One-shot, bounded readiness gate confined to the Shell animation executor. */
final class RrSurfaceCaptureGate {
    private final ShellExecutor mExecutor;
    private final long mTimeoutMs;
    private final Runnable mOnTimeout;
    private final Runnable mDeadline = this::onDeadline;
    private Runnable mPending;
    private boolean mReady;
    private boolean mDispatched;
    private boolean mClosed;

    RrSurfaceCaptureGate(ShellExecutor executor, long timeoutMs, Runnable onTimeout) {
        mExecutor = executor;
        mTimeoutMs = timeoutMs;
        mOnTimeout = onTimeout;
    }

    void await(Runnable play) {
        if (mClosed || mDispatched || mPending != null) return;
        mPending = play;
        if (mReady) {
            dispatch();
        } else {
            mExecutor.executeDelayed(mDeadline, mTimeoutMs);
        }
    }

    void ready() {
        if (mClosed || mDispatched) return;
        mReady = true;
        dispatch();
    }

    private void onDeadline() {
        if (mClosed || mDispatched || mPending == null) return;
        mOnTimeout.run();
        dispatch();
    }

    private void dispatch() {
        if (mPending == null || mClosed || mDispatched) return;
        final Runnable play = mPending;
        mPending = null;
        mDispatched = true;
        mExecutor.removeCallbacks(mDeadline);
        play.run();
    }

    /** Returns true only when playback had been deferred and has not started. */
    boolean close() {
        final boolean wasPending = mPending != null;
        mClosed = true;
        mPending = null;
        mExecutor.removeCallbacks(mDeadline);
        return wasPending;
    }
}
