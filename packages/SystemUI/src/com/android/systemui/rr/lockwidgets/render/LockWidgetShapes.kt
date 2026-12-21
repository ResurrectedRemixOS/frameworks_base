/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.systemui.rr.lockwidgets.render

import android.graphics.Canvas
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import kotlin.math.min

object LockWidgetShapes {

    private const val CARD_RADIUS_DP = 28f
    private const val CUT_CIRCLE_DP = 12f
    private const val CUT_DP = 16.8f
    private const val CUT_BLUR_RADIUS = 1.71f

    @JvmStatic
    fun radiusDp(shape: Int, size: Int, widthDp: Float, heightDp: Float): Float =
        when (shape) {
            LockWidgetsGeometry.SHAPE_CUT -> 0f
            LockWidgetsGeometry.SHAPE_SQUIRCLE ->
                when (size) {
                    LockWidgetBoard.CIRCLE -> 15.8f
                    LockWidgetBoard.CARD -> 31.6f
                    else -> 20.5f
                }
            else ->
                if (size == LockWidgetBoard.CARD) CARD_RADIUS_DP else min(widthDp, heightDp) / 2f
        }

    @JvmStatic
    fun cutDp(size: Int): Float = if (size == LockWidgetBoard.CIRCLE) CUT_CIRCLE_DP else CUT_DP

    fun blurCutRadius(cutPx: Float): Float = cutPx * CUT_BLUR_RADIUS

    fun cutPath(out: Path, l: Float, t: Float, r: Float, b: Float, cut: Float, inset: Float = 0f) {
        val k = cut + inset * 0.414f
        out.rewind()
        out.moveTo(l + k, t + inset)
        out.lineTo(r - inset, t + inset)
        out.lineTo(r - inset, b - k)
        out.lineTo(r - k, b - inset)
        out.lineTo(l + inset, b - inset)
        out.lineTo(l + inset, t + k)
        out.close()
    }

    fun draw(
        canvas: Canvas,
        w: Float,
        h: Float,
        radius: Float,
        cut: Float,
        inset: Float,
        paint: Paint,
        scratch: Path,
    ) {
        if (cut > 0f) {
            cutPath(scratch, 0f, 0f, w, h, cut, inset)
            canvas.drawPath(scratch, paint)
        } else {
            val r = (radius - inset).coerceAtLeast(0f)
            canvas.drawRoundRect(inset, inset, w - inset, h - inset, r, r, paint)
        }
    }

    fun outline(outline: Outline, w: Int, h: Int, radius: Float, cut: Float, scratch: Path) {
        if (cut > 0f) {
            cutPath(scratch, 0f, 0f, w.toFloat(), h.toFloat(), cut)
            outline.setPath(scratch)
        } else {
            outline.setRoundRect(0, 0, w, h, radius)
        }
    }
}
