/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.wm.shell.transition;

import static android.app.WindowConfiguration.ROTATION_UNDEFINED;
import static android.view.Display.INVALID_DISPLAY;
import static android.view.WindowManager.TRANSIT_OPEN;
import static android.window.TransitionInfo.FLAG_IS_DISPLAY;

import android.window.TransitionInfo;

/** Distinguishes a newly attached app from an actual display or orientation change. */
final class RrTransitionGeometry {
    private RrTransitionGeometry() {}

    static boolean canAnimate(TransitionInfo info, TransitionInfo.Change change) {
        if (change.isCrossDisplay()) return false;
        final int startRotation = change.getStartRotation();
        final int endRotation = change.getEndRotation();
        if (startRotation == endRotation) return true;

        // A newly created activity/task can be collected before it attaches to a display.
        // Its initial rotation is undefined, not a real rotation away from the end rotation.
        // Restrict this exception to OPEN; never hide a known rotation or display move.
        if (change.getMode() != TRANSIT_OPEN || startRotation != ROTATION_UNDEFINED
                || endRotation == ROTATION_UNDEFINED
                || change.getEndDisplayId() == INVALID_DISPLAY
                || change.getEndFixedRotation() != ROTATION_UNDEFINED) return false;

        // A display may really be rotating while a new activity is being launched.
        // Let the platform rotation animation keep ownership in that case.
        for (TransitionInfo.Change other : info.getChanges()) {
            if (other.hasFlags(FLAG_IS_DISPLAY)
                    && (other.getStartDisplayId() == change.getEndDisplayId()
                            || other.getEndDisplayId() == change.getEndDisplayId())
                    && other.getStartRotation() != other.getEndRotation()) return false;
        }
        return true;
    }
}
