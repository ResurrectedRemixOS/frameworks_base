/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.systemui.rr.lockwidgets.render

import android.content.Context
import android.util.AttributeSet
import android.view.ViewGroup
import kotlin.math.roundToInt

open class LockWidgetsRowView
@JvmOverloads
constructor(
    context: Context,
    attrs: AttributeSet? = null,
    tileFactory: ((Context) -> LockWidgetTileView)? = null,
) : ViewGroup(context, attrs) {

    private val density = resources.displayMetrics.density
    private val tileViews: Array<LockWidgetTileView>
    private var interactionListener: TileInteractionListener? = null

    var currentSpecs: List<LockWidgetSpec> = emptyList()
        private set
    var currentStyle: LockWidgetStyleConfig = LockWidgetStyleConfig()
        private set

    private var resolvedRows: LockWidgetsGeometry.ResolvedRows =
        LockWidgetsGeometry.ResolvedRows(emptyList(), emptyList())

    init {
        clipChildren = false
        clipToPadding = false
        val factory = tileFactory ?: { LockWidgetTileView(it) }
        tileViews =
            Array(MAX_SLOTS) { index ->
                factory(context).also { tile ->
                    tile.visibility = GONE
                    tile.setOnClickListener { v ->
                        val cur = tile.spec
                        if (!currentStyle.isAodOutline && cur.visible) {
                            interactionListener?.onTileClick(index, cur.type, v)
                        }
                    }
                    tile.setOnLongClickListener { v ->
                        val cur = tile.spec
                        if (currentStyle.isAodOutline || !cur.visible) {
                            false
                        } else if (cur.longClickable) {
                            interactionListener?.onTileLongClick(index, cur.type, v) ?: true
                        } else {
                            interactionListener != null
                        }
                    }
                    addView(tile, LayoutParams(0, 0))
                }
            }
    }

    fun setTileInteractionListener(listener: TileInteractionListener?) {
        interactionListener = listener
        val interactive = listener != null && !currentStyle.isAodOutline
        for (tile in tileViews) {
            tile.isClickable = interactive
            tile.isLongClickable = interactive
            tile.isFocusable = interactive
        }
    }

    fun getTileView(slotIndex: Int): LockWidgetTileView? = tileViews.getOrNull(slotIndex)

    fun animateTileToggle(slotIndex: Int, newActive: Boolean) {
        tileViews.getOrNull(slotIndex)?.animateToggle(newActive)
    }

    fun animateTileBlocked(slotIndex: Int) {
        tileViews.getOrNull(slotIndex)?.animateBlocked()
    }

    fun cancelAnimations() {
        for (tile in tileViews) {
            tile.cancelAnimations()
        }
    }

    fun setEffectiveBlurAlpha(alpha: Float) {
        for (tile in tileViews) {
            tile.setEffectiveBlurAlpha(alpha)
        }
    }

    fun refreshPalette() {
        for (tile in tileViews) {
            tile.refreshPalette()
        }
    }

    fun update(specs: List<LockWidgetSpec>, style: LockWidgetStyleConfig) {
        val prevLayout = currentStyle.layout
        val prevSize = currentStyle.size
        val prevSignature = layoutSignature(resolvedRows)

        currentSpecs = specs
        currentStyle = style
        val padded =
            List(MAX_SLOTS) { index ->
                specs.firstOrNull { it.slotIndex == index }
                    ?: specs.getOrNull(index)?.copy(slotIndex = index)
                    ?: LockWidgetSpec(slotIndex = index, type = "none", visible = false)
            }
        val nextResolved = LockWidgetsGeometry.resolveRows(style.layout, padded)
        resolvedRows = nextResolved

        val visibleSlots = HashSet<Int>(MAX_SLOTS)
        for (row in nextResolved.pillRows) {
            for (item in row) {
                visibleSlots.add(item.slotIndex)
            }
        }
        for (item in nextResolved.circleRow) {
            visibleSlots.add(item.slotIndex)
        }

        val interactive = interactionListener != null && !style.isAodOutline
        for (i in 0 until MAX_SLOTS) {
            val tile = tileViews[i]
            val item = padded[i]
            val isVisible = i in visibleSlots
            val pill = LockWidgetsGeometry.isPillSlot(style.layout, i)
            tile.isClickable = interactive && isVisible
            tile.isLongClickable = interactive && isVisible
            tile.isFocusable = interactive && isVisible
            tile.bind(item, style, pill)
            val targetVis = if (isVisible) VISIBLE else GONE
            if (tile.visibility != targetVis) {
                tile.visibility = targetVis
            }
        }

        if (
            prevLayout != style.layout ||
                prevSize != style.size ||
                prevSignature != layoutSignature(nextResolved)
        ) {
            requestLayout()
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val widthMode = MeasureSpec.getMode(widthMeasureSpec)
        val defaultWidthPx = (LockWidgetsGeometry.ROW_WIDTH_DP * density).roundToInt()
        val rowWidthPx =
            when (widthMode) {
                MeasureSpec.EXACTLY -> MeasureSpec.getSize(widthMeasureSpec)
                MeasureSpec.AT_MOST ->
                    minOf(defaultWidthPx, MeasureSpec.getSize(widthMeasureSpec))
                else -> defaultWidthPx
            }

        val rows = resolvedRows
        if (rows.isEmpty || rowWidthPx <= 0) {
            setMeasuredDimension(rowWidthPx.coerceAtLeast(0), 0)
            return
        }

        val pillGapPx = (LockWidgetsGeometry.PILL_GAP_DP * density).roundToInt()
        val rowGapPx = (LockWidgetsGeometry.ROW_GAP_DP * density).roundToInt()
        val pillWidthPx = ((rowWidthPx - pillGapPx) / 2f).roundToInt().coerceAtLeast(0)
        val pillHeightPx =
            (LockWidgetsGeometry.pillHeightDp(currentStyle.size) * density).roundToInt()

        for (pillRow in rows.pillRows) {
            for (item in pillRow) {
                tileViews[item.slotIndex].measure(
                    MeasureSpec.makeMeasureSpec(pillWidthPx, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(pillHeightPx, MeasureSpec.EXACTLY),
                )
            }
        }

        var totalHeight =
            if (rows.pillRows.isNotEmpty()) {
                rows.pillRows.size * pillHeightPx + (rows.pillRows.size - 1) * pillGapPx
            } else {
                0
            }

        if (rows.circleRow.isNotEmpty()) {
            val circleDp =
                LockWidgetsGeometry.circleDiameterDp(
                    currentStyle.size,
                    rows.circleRow.size,
                    rowWidthPx / density,
                )
            val circlePx = (circleDp * density).roundToInt().coerceAtLeast(0)
            val spec = MeasureSpec.makeMeasureSpec(circlePx, MeasureSpec.EXACTLY)
            for (item in rows.circleRow) {
                tileViews[item.slotIndex].measure(spec, spec)
            }
            if (rows.pillRows.isNotEmpty()) {
                totalHeight += rowGapPx
            }
            totalHeight += circlePx
        }

        setMeasuredDimension(rowWidthPx, resolveSize(totalHeight, heightMeasureSpec))
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val rowWidthPx = r - l
        val rows = resolvedRows
        if (rows.isEmpty || rowWidthPx <= 0) return

        val rtl = layoutDirection == LAYOUT_DIRECTION_RTL
        val pillGapPx = (LockWidgetsGeometry.PILL_GAP_DP * density).roundToInt()
        val rowGapPx = (LockWidgetsGeometry.ROW_GAP_DP * density).roundToInt()
        val pillWidthPx = ((rowWidthPx - pillGapPx) / 2f).roundToInt().coerceAtLeast(0)
        val pillHeightPx =
            (LockWidgetsGeometry.pillHeightDp(currentStyle.size) * density).roundToInt()

        var y = 0
        for (rowIndex in rows.pillRows.indices) {
            val pillRow = rows.pillRows[rowIndex]
            if (pillRow.size == 1) {
                val tile = tileViews[pillRow[0].slotIndex]
                val left = (rowWidthPx - pillWidthPx) / 2
                tile.layout(left, y, left + pillWidthPx, y + pillHeightPx)
            } else if (pillRow.size >= 2) {
                val first = tileViews[pillRow[0].slotIndex]
                val second = tileViews[pillRow[1].slotIndex]
                val firstLeft = if (rtl) rowWidthPx - pillWidthPx else 0
                val secondLeft = if (rtl) 0 else rowWidthPx - pillWidthPx
                first.layout(firstLeft, y, firstLeft + pillWidthPx, y + pillHeightPx)
                second.layout(secondLeft, y, secondLeft + pillWidthPx, y + pillHeightPx)
            }
            y += pillHeightPx
            if (rowIndex < rows.pillRows.lastIndex) {
                y += pillGapPx
            }
        }

        val circles = rows.circleRow
        if (circles.isNotEmpty()) {
            if (rows.pillRows.isNotEmpty()) {
                y += rowGapPx
            }
            val n = circles.size
            val colWidth = rowWidthPx.toFloat() / n
            val circlePx = tileViews[circles[0].slotIndex].measuredWidth
            for (i in 0 until n) {
                val tile = tileViews[circles[i].slotIndex]
                val col = if (rtl) (n - 1 - i) else i
                val cx = (col + 0.5f) * colWidth
                val left = (cx - circlePx / 2f).roundToInt()
                tile.layout(left, y, left + circlePx, y + circlePx)
            }
        }
    }

    private fun layoutSignature(rows: LockWidgetsGeometry.ResolvedRows): Int {
        var hash = 17
        for (pillRow in rows.pillRows) {
            hash = 31 * hash + pillRow.size
            for (item in pillRow) {
                hash = 31 * hash + item.slotIndex
            }
        }
        hash = 31 * hash + rows.circleRow.size
        for (item in rows.circleRow) {
            hash = 31 * hash + item.slotIndex
        }
        return hash
    }

    companion object {
        const val MAX_SLOTS = 6
    }
}
