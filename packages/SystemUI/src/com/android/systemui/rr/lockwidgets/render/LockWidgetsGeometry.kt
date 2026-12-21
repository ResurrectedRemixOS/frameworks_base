/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.systemui.rr.lockwidgets.render

import kotlin.math.ceil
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

    const val ROW_INSET_DP = 28f
    const val ROW_WIDTH_DP = 307f
    const val ROW_GAP_DP = 12f
    const val PILL_GAP_DP = 10f
    const val PILL_WIDTH_DP = 148.5f
    const val CIRC_MIN_GAP_DP = 6f
    const val PILL_SIDE_PADDING_DP = 10f
    const val PILL_CONTENT_GAP_DP = 8f

    const val ROW_CLOCK_GAP_DP = 12f
    const val ROW_SENSOR_GAP_DP = 16f
    const val ROW_NOWBAR_GAP_DP = 12f

    const val LABEL_TEXT_SP = 14f
    const val STATE_TEXT_SP = 12f
    const val GLASS_STROKE_DP = 1f
    const val AOD_STROKE_DP = 1.25f

    private val PILL_HEIGHTS_DP = floatArrayOf(52f, 58f, 64f)
    private val PILL_CHIP_SIZES_DP = floatArrayOf(32f, 36f, 40f)
    private val PILL_GLYPH_SIZES_DP = floatArrayOf(18f, 20f, 22f)
    private val CIRCLE_SIZES_DP = floatArrayOf(40f, 44f, 48f)
    private val CIRCLE_GLYPH_SIZES_DP = floatArrayOf(19f, 21f, 23f)

    data class ResolvedRows(
        val pillRows: List<List<LockWidgetSpec>>,
        val circleRow: List<LockWidgetSpec>,
    ) {
        val isEmpty: Boolean
            get() = pillRows.isEmpty() && circleRow.isEmpty()
    }

    @JvmStatic
    fun slotCountForLayout(layout: Int): Int =
        when (layout) {
            LAYOUT_PILLS -> 2
            LAYOUT_GRID -> 4
            else -> 6
        }

    @JvmStatic
    fun isPillSlot(layout: Int, slotIndex: Int): Boolean =
        when (layout) {
            LAYOUT_CIRCLES -> false
            LAYOUT_PILLS_CIRCLES -> slotIndex < 2
            else -> true
        }

    @JvmStatic
    fun pillHeightDp(size: Int): Float = PILL_HEIGHTS_DP[size.coerceIn(0, 2)]

    @JvmStatic
    fun pillChipSizeDp(size: Int): Float = PILL_CHIP_SIZES_DP[size.coerceIn(0, 2)]

    @JvmStatic
    fun pillGlyphSizeDp(size: Int): Float = PILL_GLYPH_SIZES_DP[size.coerceIn(0, 2)]

    @JvmStatic
    fun circleBaseDiameterDp(size: Int): Float = CIRCLE_SIZES_DP[size.coerceIn(0, 2)]

    @JvmStatic
    fun circleGlyphSizeDp(size: Int): Float = CIRCLE_GLYPH_SIZES_DP[size.coerceIn(0, 2)]

    @JvmStatic
    @JvmOverloads
    fun circleDiameterDp(
        size: Int,
        visibleCircleCount: Int,
        rowWidthDp: Float = ROW_WIDTH_DP,
    ): Float {
        val base = circleBaseDiameterDp(size)
        if (visibleCircleCount <= 1) return base
        val maxFit =
            floor(
                    ((rowWidthDp - (visibleCircleCount - 1) * CIRC_MIN_GAP_DP) / visibleCircleCount)
                        .toDouble()
                )
                .toFloat()
        return min(base, maxFit).coerceAtLeast(0f)
    }

    @JvmStatic
    fun resolveRows(layout: Int, specs: List<LockWidgetSpec>): ResolvedRows {
        val limit = slotCountForLayout(layout)
        val pills = ArrayList<LockWidgetSpec>(4)
        val circles = ArrayList<LockWidgetSpec>(6)
        val count = min(limit, specs.size)
        for (i in 0 until count) {
            val spec = specs[i]
            if (!spec.visible || spec.type.isEmpty() || spec.type == "none") continue
            if (isPillSlot(layout, spec.slotIndex)) {
                pills.add(spec)
            } else {
                circles.add(spec)
            }
        }
        val pillRows = if (pills.isEmpty()) emptyList() else pills.chunked(2)
        return ResolvedRows(pillRows = pillRows, circleRow = circles)
    }

    @JvmStatic
    @JvmOverloads
    fun estimateHeightDp(
        layout: Int,
        size: Int,
        slotTypes: List<String>,
        hideMedia: Boolean = false,
        rowWidthDp: Float = ROW_WIDTH_DP,
    ): Float {
        val limit = min(slotCountForLayout(layout), slotTypes.size)
        var pills = 0
        var circles = 0
        for (i in 0 until limit) {
            val id = slotTypes[i]
            if (id.isEmpty() || id == "none" || (id == "media" && hideMedia)) continue
            if (isPillSlot(layout, i)) pills++ else circles++
        }
        if (pills == 0 && circles == 0) return 0f
        val pillRows = ceil(pills / 2.0).toInt()
        var heightDp =
            if (pillRows > 0) {
                pillRows * pillHeightDp(size) + (pillRows - 1) * PILL_GAP_DP
            } else {
                0f
            }
        if (circles > 0) {
            heightDp += (if (pillRows > 0) ROW_GAP_DP else 0f) +
                circleDiameterDp(size, circles, rowWidthDp)
        }
        return heightDp
    }

    @JvmStatic
    @JvmOverloads
    fun estimateHeightPx(
        density: Float,
        layout: Int,
        size: Int,
        slotTypes: List<String>,
        hideMedia: Boolean = false,
        rowWidthDp: Float = ROW_WIDTH_DP,
    ): Int = (estimateHeightDp(layout, size, slotTypes, hideMedia, rowWidthDp) * density).roundToInt()
}
