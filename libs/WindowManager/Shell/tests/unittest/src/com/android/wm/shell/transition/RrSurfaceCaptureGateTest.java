/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.wm.shell.transition;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.android.wm.shell.TestShellExecutor;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

public class RrSurfaceCaptureGateTest {
    private final TestShellExecutor mExecutor = new TestShellExecutor();
    private final List<String> mEvents = new ArrayList<>();
    private final RrSurfaceCaptureGate mGate = new RrSurfaceCaptureGate(mExecutor, 240,
            () -> mEvents.add("fallback"));

    @Test
    public void readyAfterStartRequest_playsOnceAndCancelsDeadline() {
        mGate.await(() -> mEvents.add("play"));
        assertTrue(mEvents.isEmpty());
        mGate.ready();
        mExecutor.flushAll();
        mGate.ready();
        assertEquals(List.of("play"), mEvents);
    }

    @Test
    public void readyBeforeStartRequest_playsImmediately() {
        mGate.ready();
        mGate.await(() -> mEvents.add("play"));
        mGate.await(() -> mEvents.add("duplicate"));
        mExecutor.flushAll();
        assertEquals(List.of("play"), mEvents);
    }

    @Test
    public void deadline_usesFallbackOnlyOnce() {
        mGate.await(() -> mEvents.add("play"));
        mExecutor.flushAll();
        mGate.ready();
        assertEquals(List.of("fallback", "play"), mEvents);
    }

    @Test
    public void cancelledBeforeReady_doesNotRestartAfterCaptureOrTimeout() {
        mGate.await(() -> mEvents.add("play"));
        assertTrue(mGate.close());
        assertFalse(mGate.close());
        mGate.ready();
        mExecutor.flushAll();
        assertTrue(mEvents.isEmpty());
    }
}
