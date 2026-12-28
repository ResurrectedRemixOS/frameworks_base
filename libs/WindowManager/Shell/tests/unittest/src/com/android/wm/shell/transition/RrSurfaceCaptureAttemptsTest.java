/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.wm.shell.transition;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class RrSurfaceCaptureAttemptsTest {
    @Test
    public void retryOnceAfterTransientFailure() {
        RrSurfaceCaptureAttempts attempts = new RrSurfaceCaptureAttempts();
        assertEquals(1, attempts.begin());
        assertFalse(attempts.canRetry());
        assertEquals(0, attempts.begin());
        assertTrue(attempts.claim(1));
        assertTrue(attempts.canRetry());
        assertEquals(2, attempts.begin());
        assertTrue(attempts.claim(2));
        assertFalse(attempts.canRetry());
        assertEquals(0, attempts.begin());
    }

    @Test
    public void duplicateAndLateCallbacksAreIgnored() {
        RrSurfaceCaptureAttempts attempts = new RrSurfaceCaptureAttempts();
        assertEquals(1, attempts.begin());
        assertTrue(attempts.claim(1));
        assertFalse(attempts.claim(1));
        assertEquals(2, attempts.begin());
        assertFalse(attempts.claim(1));
        assertTrue(attempts.claim(2));
        assertFalse(attempts.claim(2));
    }

    @Test
    public void onlyTransientStatusCodesAreRetried() {
        assertTrue(RrSurfaceCaptureAttempts.isTransientStatus(-2));
        assertTrue(RrSurfaceCaptureAttempts.isTransientStatus(-11));
        assertTrue(RrSurfaceCaptureAttempts.isTransientStatus(-19));
        assertFalse(RrSurfaceCaptureAttempts.isTransientStatus(-1));
        assertFalse(RrSurfaceCaptureAttempts.isTransientStatus(-13));
        assertFalse(RrSurfaceCaptureAttempts.isTransientStatus(-22));
    }
}
