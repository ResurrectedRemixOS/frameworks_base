/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.systemui.rr.lockwidgets.render

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.TextPaint
import android.util.AttributeSet
import android.view.View
import android.view.ViewOutlineProvider
import kotlin.math.min
import kotlin.math.roundToInt

class LockWidgetsThumbnailView
@JvmOverloads
constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    var layoutMode: Int = LockWidgetsGeometry.LAYOUT_PILLS_CIRCLES
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    var specs: List<LockWidgetSpec> = emptyList()
        set(value) {
            field = value
            invalidate()
        }

    var tintMode: Int = LockWidgetsGeometry.TINT_MONET
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    var placedUnderClock: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    var smallClock: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    private val density = resources.displayMetrics.density
    private val cornerRadiusPx = 14f * density
    private val boundsRect = RectF()

    init {
        outlineProvider =
            object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    if (view.width > 0 && view.height > 0) {
                        outline.setRoundRect(0, 0, view.width, view.height, cornerRadiusPx)
                    }
                }
            }
        clipToOutline = true
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val hMode = MeasureSpec.getMode(heightMeasureSpec)
        val targetH = (w * 112f / 74f).roundToInt()
        val h =
            when (hMode) {
                MeasureSpec.EXACTLY -> MeasureSpec.getSize(heightMeasureSpec)
                MeasureSpec.AT_MOST -> min(targetH, MeasureSpec.getSize(heightMeasureSpec))
                else -> targetH
            }
        setMeasuredDimension(w, h)
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        boundsRect.set(0f, 0f, w, h)
        drawThumbnail(
            context = context,
            canvas = canvas,
            bounds = boundsRect,
            layout = layoutMode,
            specs = specs,
            tint = tintMode,
            placedUnderClock = placedUnderClock,
            smallClock = smallClock,
        )
    }

    companion object {
        private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val tilePaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val fpPaint =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                color = 0xB3FFFFFF.toInt()
            }
        private val clockPaint =
            TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                typeface = Typeface.create(Typeface.DEFAULT, 750, false)
                fontFeatureSettings = "tnum"
            }
        private val tileRect = RectF()

        @JvmStatic
        @JvmOverloads
        fun drawThumbnail(
            context: Context,
            canvas: Canvas,
            bounds: RectF,
            layout: Int,
            specs: List<LockWidgetSpec>,
            tint: Int = LockWidgetsGeometry.TINT_MONET,
            placedUnderClock: Boolean = false,
            smallClock: Boolean = false,
            skyTopColor: Int =
                LockWidgetPalette.blendRgb(
                    context.getColor(android.R.color.system_neutral1_900),
                    context.getColor(android.R.color.system_accent1_800),
                    0.35f,
                ),
            skyBottomColor: Int =
                LockWidgetPalette.blendRgb(
                    context.getColor(android.R.color.system_accent1_700),
                    context.getColor(android.R.color.system_neutral1_800),
                    0.35f,
                ),
        ) {
            val w = bounds.width()
            val h = bounds.height()
            if (w <= 0f || h <= 0f) return
            val sx = w / 74f
            val sy = h / 112f
            val u = min(sx, sy)

            bgPaint.shader =
                LinearGradient(
                    bounds.left,
                    bounds.top,
                    bounds.left,
                    bounds.bottom,
                    skyTopColor,
                    skyBottomColor,
                    Shader.TileMode.CLAMP,
                )
            canvas.drawRect(bounds, bgPaint)
            bgPaint.shader = null

            if (smallClock) {
                clockPaint.textSize = 12f * u
                clockPaint.textAlign = Paint.Align.LEFT
                val y = bounds.top + 8f * sy - clockPaint.ascent()
                canvas.drawText("10:48", bounds.left + 7f * sx, y, clockPaint)
            } else {
                clockPaint.textSize = 16f * u
                clockPaint.textAlign = Paint.Align.CENTER
                val y = bounds.top + 22f * sy - clockPaint.ascent()
                canvas.drawText("10:48", bounds.centerX(), y, clockPaint)
            }

            fpPaint.strokeWidth = 1.2f * u
            val fpRadius = 4.5f * u
            val fpCy = bounds.bottom - 9f * sy - fpRadius
            canvas.drawCircle(bounds.centerX(), fpCy, fpRadius, fpPaint)

            val rows = LockWidgetsGeometry.resolveRows(layout, specs)
            if (rows.isEmpty) return

            val activeColor =
                if (tint == LockWidgetsGeometry.TINT_NEUTRAL) {
                    Color.WHITE
                } else {
                    context.getColor(android.R.color.system_accent1_300)
                }
            val inactiveColor = 0x57FFFFFF

            val insetX = 7f * sx
            val rowAvailW = (w - 2f * insetX).coerceAtLeast(1f)
            val gap = 3f * sx
            val rowGap = 4f * sy
            val pillH = 11f * sy
            val pillW = ((rowAvailW - gap) / 2f).coerceAtLeast(1f)
            val circD =
                if (rows.circleRow.isEmpty()) {
                    0f
                } else {
                    min(
                        7.5f * u,
                        ((rowAvailW - (rows.circleRow.size - 1) * 2f * sx) / rows.circleRow.size)
                            .coerceAtLeast(2f),
                    )
                }

            var blockH =
                if (rows.pillRows.isNotEmpty()) {
                    rows.pillRows.size * pillH + (rows.pillRows.size - 1) * rowGap
                } else {
                    0f
                }
            if (rows.circleRow.isNotEmpty()) {
                if (rows.pillRows.isNotEmpty()) blockH += rowGap
                blockH += circD
            }

            var y =
                if (placedUnderClock) {
                    bounds.top + 27f * sy
                } else {
                    bounds.bottom - 24f * sy - blockH
                }

            for (i in rows.pillRows.indices) {
                val pillRow = rows.pillRows[i]
                if (pillRow.size == 1) {
                    val left = bounds.left + insetX + (rowAvailW - pillW) / 2f
                    tileRect.set(left, y, left + pillW, y + pillH)
                    tilePaint.color = if (pillRow[0].active) activeColor else inactiveColor
                    canvas.drawRoundRect(tileRect, pillH / 2f, pillH / 2f, tilePaint)
                } else if (pillRow.size >= 2) {
                    val left1 = bounds.left + insetX
                    tileRect.set(left1, y, left1 + pillW, y + pillH)
                    tilePaint.color = if (pillRow[0].active) activeColor else inactiveColor
                    canvas.drawRoundRect(tileRect, pillH / 2f, pillH / 2f, tilePaint)

                    val left2 = bounds.right - insetX - pillW
                    tileRect.set(left2, y, left2 + pillW, y + pillH)
                    tilePaint.color = if (pillRow[1].active) activeColor else inactiveColor
                    canvas.drawRoundRect(tileRect, pillH / 2f, pillH / 2f, tilePaint)
                }
                y += pillH
                if (i < rows.pillRows.lastIndex) y += rowGap
            }

            if (rows.circleRow.isNotEmpty()) {
                if (rows.pillRows.isNotEmpty()) y += rowGap
                val n = rows.circleRow.size
                val step = circD + 3f * sx
                val totalCircW = n * circD + (n - 1) * 3f * sx
                var cx = bounds.centerX() - totalCircW / 2f + circD / 2f
                val cy = y + circD / 2f
                for (item in rows.circleRow) {
                    tilePaint.color = if (item.active) activeColor else inactiveColor
                    canvas.drawCircle(cx, cy, circD / 2f, tilePaint)
                    cx += step
                }
            }
        }
    }
}
