/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.wm.shell.transition;

/** Reserve distinct layers for RR foreground and mask above the normal app transition layers. */
final class RrSurfaceLayerOrder {
    private RrSurfaceLayerOrder() {}

    static final int WRAPPED_LIVE_LAYER = 0;
    static final int WRAPPED_MASK_LAYER = 1;

    static int foregroundLayer(int count, int index) {
        // TransitionUtil.calculateAnimLayer ends at 2 * count + 1. Starting there
        // ties the top opening app with the old page being dissolved. Reserve two
        // layers per change, preserving the original top-to-bottom participant order.
        return 2 * count + 2 + 2 * (count - 1 - index);
    }

    static int maskLayer(int count, int index) {
        return foregroundLayer(count, index) + 1;
    }
}
