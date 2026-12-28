/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.wm.shell.transition;

/** Single-flight capture requests; the readiness gate owns the overall deadline. */
final class RrSurfaceCaptureAttempts {
    private static final int MAX_ATTEMPTS = 2;
    private int mAttempts;
    private boolean mHandled;

    /** Zero means a capture is already in flight or the budget has been consumed. */
    int begin() {
        if (mAttempts >= MAX_ATTEMPTS || (mAttempts != 0 && !mHandled)) return 0;
        mHandled = false;
        return ++mAttempts;
    }

    /** A synchronous request error and a late/duplicate callback can resolve only once. */
    boolean claim(int attempt) {
        if (attempt <= 0 || attempt != mAttempts || mHandled) return false;
        mHandled = true;
        return true;
    }

    boolean canRetry() {
        return mHandled && mAttempts < MAX_ATTEMPTS;
    }

    static boolean isTransientStatus(int status) {
        // NAME_NOT_FOUND / WOULD_BLOCK / NO_INIT from the layer capture service.
        // No permission or protected-content error is retryable.
        return status == -2 || status == -11 || status == -19;
    }
}
