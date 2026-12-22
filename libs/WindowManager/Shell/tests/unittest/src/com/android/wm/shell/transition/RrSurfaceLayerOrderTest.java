/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.wm.shell.transition;

import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class RrSurfaceLayerOrderTest {
    @Test
    public void twoPageOpen_oldPageIsStrictlyAboveDestination() {
        int stockTopOpeningLayer = 2 * 2 + 1;
        assertTrue(RrSurfaceLayerOrder.foregroundLayer(2, 1) > stockTopOpeningLayer);
        assertTrue(RrSurfaceLayerOrder.maskLayer(2, 1)
                > RrSurfaceLayerOrder.foregroundLayer(2, 1));
    }

    @Test
    public void masksDoNotCollideAndPreserveParticipantOrder() {
        for (int count = 1; count <= 16; count++) {
            for (int index = 0; index < count; index++) {
                int live = RrSurfaceLayerOrder.foregroundLayer(count, index);
                int mask = RrSurfaceLayerOrder.maskLayer(count, index);
                assertTrue(live > 2 * count + 1);
                assertTrue(mask > live);
                if (index > 0) {
                    assertTrue(mask < RrSurfaceLayerOrder.foregroundLayer(count, index - 1));
                }
            }
        }
    }

    @Test
    public void wrappedMaskIsAboveItsLiveWindow() {
        assertTrue(RrSurfaceLayerOrder.WRAPPED_MASK_LAYER
                > RrSurfaceLayerOrder.WRAPPED_LIVE_LAYER);
    }
}
