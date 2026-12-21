/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.systemui.rr.lockwidgets.render

import android.graphics.RectF
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.roundToInt

object LockWidgetsGeometry {

    const val LAYOUT_CIRCLES = 0
    const val LAYOUT_PILLS = 1
    const val LAYOUT_PILLS_CIRCLES = 2
    const val LAYOUT_GRID = 3

    const val POSITION_UNDER_CLOCK = 0
    const val POSITION_ABOVE_FINGERPRINT = 1

    const val TINT_MONET = 0
    const val TINT_NEUTRAL = 1

    const val SIZE_S = 0
    const val SIZE_M = 1
    const val SIZE_L = 2

    const val SHAPE_PILL = 0
    const val SHAPE_SQUIRCLE = 1
    const val SHAPE_CUT = 2

    const val ROW_INSET_DP = 28f
    const val ROW_WIDTH_DP = 307f
    const val ROW_GAP_DP = 12f
    const val PILL_GAP_DP = 10f
    const val CIRC_MIN_GAP_DP = 6f
    const val DOTS_HEIGHT_DP = 24f
    const val DOTS_CENTER_DP = 20f

    const val ROW_CLOCK_GAP_DP = 12f
    const val ROW_SENSOR_GAP_DP = 16f
    const val ROW_NOWBAR_GAP_DP = 12f

    const val GLASS_STROKE_DP = 1f
    const val AOD_STROKE_DP = 1.25f

    private val PILL_HEIGHTS_DP = floatArrayOf(52f, 58f, 64f)
    private val PILL_CHIP_SIZES_DP = floatArrayOf(32f, 36f, 40f)
    private val PILL_GLYPH_SIZES_DP = floatArrayOf(18f, 20f, 22f)
    private val CIRCLE_SIZES_DP = floatArrayOf(40f, 44f, 48f)
    private val CIRCLE_GLYPH_SIZES_DP = floatArrayOf(19f, 21f, 23f)

    class Frames(val cells: Map<Int, RectF>, val height: Float)

    @JvmStatic fun pillHeightDp(size: Int): Float = PILL_HEIGHTS_DP[size.coerceIn(0, 2)]

    @JvmStatic fun pillChipSizeDp(size: Int): Float = PILL_CHIP_SIZES_DP[size.coerceIn(0, 2)]

    @JvmStatic fun pillGlyphSizeDp(size: Int): Float = PILL_GLYPH_SIZES_DP[size.coerceIn(0, 2)]

    @JvmStatic fun circleBaseDiameterDp(size: Int): Float = CIRCLE_SIZES_DP[size.coerceIn(0, 2)]

    @JvmStatic
    fun circleGlyphSizeDp(size: Int): Float = CIRCLE_GLYPH_SIZES_DP[size.coerceIn(0, 2)]

    @JvmStatic
    fun circleDiameterDp(size: Int, count: Int, rowWidthDp: Float = ROW_WIDTH_DP): Float {
        val base = circleBaseDiameterDp(size)
        if (count <= 1) return base
        val fit = floor((rowWidthDp - (count - 1) * CIRC_MIN_GAP_DP) / count)
        return min(base, fit).coerceAtLeast(0f)
    }

    @JvmStatic
    fun frames(pack: LockWidgetBoard.Pack, widthDp: Float, size: Int): Frames {
        val rows = pack.rows
        if (rows.isEmpty() || widthDp <= 0f) return Frames(emptyMap(), 0f)
        val pill = pillHeightDp(size)
        val tops = FloatArray(rows.size)
        val heights = FloatArray(rows.size)
        var y = 0f
        for (r in rows.indices) {
            if (r > 0) y += gapDp(rows[r - 1], rows[r])
            tops[r] = y
            heights[r] =
                if (rows[r].circlesOnly) circleDiameterDp(size, rows[r].circles, widthDp) else pill
            y += heights[r]
        }
        val column = (widthDp - (LockWidgetBoard.COLUMNS - 1) * PILL_GAP_DP) / LockWidgetBoard.COLUMNS
        val out = HashMap<Int, RectF>(pack.cells.size)
        for (cell in pack.cells) {
            val row = rows[cell.row]
            val top = tops[cell.row]
            if (cell.item.size == LockWidgetBoard.CIRCLE) {
                val d = if (row.circlesOnly) heights[cell.row] else min(circleBaseDiameterDp(size), column)
                val cx =
                    if (row.circlesOnly) (cell.column + 0.5f) * widthDp / row.circles
                    else cell.column * (column + PILL_GAP_DP) + column / 2f
                val cy = top + heights[cell.row] / 2f
                out[cell.index] = RectF(cx - d / 2f, cy - d / 2f, cx + d / 2f, cy + d / 2f)
            } else {
                val span = LockWidgetBoard.columns(cell.item.size)
                val left = cell.column * (column + PILL_GAP_DP)
                val w = span * column + (span - 1) * PILL_GAP_DP
                val h = if (cell.item.size == LockWidgetBoard.CARD) pill * 2f + PILL_GAP_DP else pill
                out[cell.index] = RectF(left, top, left + w, top + h)
            }
        }
        return Frames(out, y)
    }

    private fun gapDp(above: LockWidgetBoard.Row, below: LockWidgetBoard.Row): Float =
        if (above.circlesOnly || below.circlesOnly) ROW_GAP_DP else PILL_GAP_DP

    @JvmStatic
    fun heightDp(
        pages: List<List<LockBoardItem>>,
        size: Int,
        hidden: Set<String> = emptySet(),
        widthDp: Float = ROW_WIDTH_DP,
    ): Float {
        val shown = pages.map { page -> page.filter { it.id !in hidden } }.filter { it.isNotEmpty() }
        if (shown.isEmpty()) return 0f
        val board = shown.maxOf { frames(LockWidgetBoard.pack(it), widthDp, size).height }
        return board + if (shown.size > 1) DOTS_HEIGHT_DP else 0f
    }

    @JvmStatic
    fun heightPx(
        density: Float,
        pages: List<List<LockBoardItem>>,
        size: Int,
        hidden: Set<String> = emptySet(),
    ): Int = (heightDp(pages, size, hidden) * density).roundToInt()
}
