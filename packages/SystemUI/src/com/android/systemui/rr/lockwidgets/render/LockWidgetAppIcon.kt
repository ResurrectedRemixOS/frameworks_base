/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.systemui.rr.lockwidgets.render

import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.InsetDrawable

class LockWidgetAppIcon(val drawable: Drawable, val colored: Boolean) {

    companion object {
        private const val INSET = -0.625f

        @JvmStatic
        fun of(icon: Drawable): LockWidgetAppIcon {
            val shape = (icon as? AdaptiveIconDrawable)?.monochrome
            return if (shape != null) {
                LockWidgetAppIcon(InsetDrawable(shape.mutate(), INSET), false)
            } else {
                LockWidgetAppIcon(icon, true)
            }
        }
    }
}
