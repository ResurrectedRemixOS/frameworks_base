/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.systemui.rr.lockwidgets.render

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.os.Bundle
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.view.animation.PathInterpolator
import kotlin.math.abs
import kotlin.math.roundToInt

open class LockWidgetsRowView
@JvmOverloads
constructor(
    context: Context,
    attrs: AttributeSet? = null,
    private val tileFactory: (Context) -> LockWidgetTileView = { LockWidgetTileView(it) },
) : ViewGroup(context, attrs) {

    private val density = resources.displayMetrics.density
    private val tiles = LinkedHashMap<String, LockWidgetTileView>()
    private val frames = HashMap<String, RectF>()
    private var interactionListener: TileInteractionListener? = null

    var currentSpecs: List<LockWidgetSpec> = emptyList()
        private set
    var currentStyle: LockWidgetStyleConfig = LockWidgetStyleConfig()
        private set
    var pageCount = 1
        private set
    var page = 0
        private set
    var onPageChanged: ((Int) -> Unit)? = null
    var animateMoves = false

    private var layoutKey = ""
    private var framesKey = ""
    private var boardHeight = 0f
    private var offset = 0f
    private var doze = 0f
    private var blurAlpha = 1f
    private var settle: ValueAnimator? = null
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val pressDelay = ViewConfiguration.getTapTimeout()
    private val flingSpeed = 300f * density
    private var velocity: VelocityTracker? = null
    private var downX = 0f
    private var downY = 0f
    private var dragFrom = 0f
    private var dragging = false
    private var swipeable = false
    private var slider: LockWidgetTileView? = null

    init {
        clipChildren = false
        clipToPadding = false
        setWillNotDraw(true)
    }

    private val interactive: Boolean
        get() = interactionListener != null && !currentStyle.isAodOutline && doze == 0f

    private val isRtl: Boolean
        get() = layoutDirection == LAYOUT_DIRECTION_RTL

    fun setTileInteractionListener(listener: TileInteractionListener?) {
        interactionListener = listener
        syncTiles()
    }

    fun tile(key: String): LockWidgetTileView? = tiles[key]

    fun ownsTouch(x: Float, y: Float): Boolean =
        interactive && (pageCount > 1 || tileAt(x, y) != null)

    fun cancelAnimations() {
        settle?.end()
        for (tile in tiles.values) tile.cancelAnimations()
    }

    fun setEffectiveBlurAlpha(alpha: Float) {
        if (blurAlpha == alpha) return
        blurAlpha = alpha
        syncTiles()
    }

    fun setDozeAmount(amount: Float) {
        val next = amount.coerceIn(0f, 1f)
        if (doze == next) return
        if (doze == 0f) endDrag()
        doze = next
        if (next == 1f && page != 0) showPage(0, false)
        syncTiles()
        if (pageCount > 1) invalidate()
    }

    fun refreshPalette() {
        for (tile in tiles.values) tile.refreshPalette()
    }

    fun showPage(target: Int, animate: Boolean) {
        val next = target.coerceIn(0, pageCount - 1)
        val changed = next != page
        page = next
        settle?.cancel()
        settle = null
        if (
            animate &&
                offset != next.toFloat() &&
                ValueAnimator.areAnimatorsEnabled() &&
                isAttachedToWindow &&
                isShown
        ) {
            settle =
                ValueAnimator.ofFloat(offset, next.toFloat()).apply {
                    duration = SETTLE_MS
                    interpolator = SETTLE
                    addUpdateListener { setOffset(it.animatedValue as Float) }
                    addListener(
                        object : AnimatorListenerAdapter() {
                            override fun onAnimationEnd(animation: Animator) {
                                if (settle === animation) settle = null
                            }
                        }
                    )
                    start()
                }
        } else {
            setOffset(next.toFloat())
        }
        if (changed) onPageChanged?.invoke(next)
    }

    private fun setOffset(value: Float) {
        offset = value
        syncTiles()
        invalidate()
    }

    fun update(specs: List<LockWidgetSpec>, style: LockWidgetStyleConfig) {
        val shown = specs.filter { it.visible }
        currentSpecs = shown
        currentStyle = style
        val pages = ((shown.maxOfOrNull { it.page } ?: 0) + 1).coerceAtLeast(1)
        if (pages == 1 && pageCount > 1) for (tile in tiles.values) tile.translationX = 0f
        pageCount = pages
        if (page >= pageCount) {
            page = pageCount - 1
            offset = page.toFloat()
        }

        val keys = shown.mapTo(HashSet()) { it.key }
        val gone = tiles.keys.filter { it !in keys }
        for (key in gone) tiles.remove(key)?.let(::removeView)
        for (spec in shown) {
            val tile = tiles.getOrPut(spec.key) { createTile() }
            tile.bind(spec, style)
        }
        syncTiles()

        val key =
            shown.joinToString(";", prefix = "${style.size}|") { "${it.page}/${it.key}:${it.size}" }
        if (key != layoutKey) {
            layoutKey = key
            requestLayout()
            invalidate()
        }
    }

    private fun createTile(): LockWidgetTileView =
        tileFactory(context).also { tile ->
            tile.setOnClickListener { v ->
                val spec = tile.spec
                if (interactive && spec.visible) {
                    interactionListener?.onTileClick(spec, tile.touchedPart, v)
                }
            }
            tile.setOnLongClickListener { v ->
                interactive &&
                    tile.spec.visible &&
                    interactionListener?.onTileLongClick(tile.spec, v) == true
            }
            tile.levelListener = { spec, level, done ->
                if (interactive) interactionListener?.onTileLevel(spec, level, done)
            }
            tile.partListener = { spec, part ->
                if (interactive) interactionListener?.onTileClick(spec, part, tile)
            }
            addView(tile, LayoutParams(0, 0))
        }

    private fun syncTiles() {
        val touch = interactive
        for (tile in tiles.values) {
            val spec = tile.spec
            val away = abs(offset - spec.page)
            val stays = spec.info && spec.page == 0
            val alpha = (1f - away).coerceIn(0f, 1f) * (if (stays) 1f else 1f - doze)
            val here = touch && spec.page == page
            tile.isClickable = here
            tile.isLongClickable = here
            tile.isFocusable = here
            tile.setDozeAmount(if (stays) doze else 0f)
            tile.alpha = alpha
            tile.setEffectiveBlurAlpha(blurAlpha * alpha * (1f - doze))
            tile.visibility = if (alpha > 0f) VISIBLE else INVISIBLE
            if (pageCount > 1) {
                val shift = (spec.page - offset) * stride()
                tile.translationX = if (isRtl) -shift else shift
            }
        }
    }

    private fun stride(): Float =
        width - paddingLeft - paddingRight + 2f * LockWidgetsGeometry.ROW_INSET_DP * density

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val sides = paddingLeft + paddingRight
        val natural = (LockWidgetsGeometry.ROW_WIDTH_DP * density).roundToInt() + sides
        val rowWidth =
            when (MeasureSpec.getMode(widthMeasureSpec)) {
                MeasureSpec.EXACTLY -> MeasureSpec.getSize(widthMeasureSpec)
                MeasureSpec.AT_MOST -> minOf(natural, MeasureSpec.getSize(widthMeasureSpec))
                else -> natural
            }
        resolveFrames(rowWidth - sides)
        for ((key, tile) in tiles) {
            val frame = frames[key] ?: continue
            tile.measure(
                MeasureSpec.makeMeasureSpec(frame.width().roundToInt(), MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(frame.height().roundToInt(), MeasureSpec.EXACTLY),
            )
        }
        val dots = if (pageCount > 1) LockWidgetsGeometry.DOTS_HEIGHT_DP * density else 0f
        val height = if (tiles.isEmpty()) 0 else (boardHeight + dots).roundToInt()
        setMeasuredDimension(rowWidth.coerceAtLeast(0), resolveSize(height, heightMeasureSpec))
    }

    private fun resolveFrames(rowWidth: Int) {
        val key = "$layoutKey@$rowWidth"
        if (key == framesKey) return
        framesKey = key
        frames.clear()
        boardHeight = 0f
        val widthDp = rowWidth / density
        for ((_, specs) in currentSpecs.groupBy { it.page }) {
            val pack = LockWidgetBoard.pack(specs.map { LockBoardItem(it.key, it.size) })
            val board = LockWidgetsGeometry.frames(pack, widthDp, currentStyle.size)
            for ((index, cell) in board.cells) {
                frames[specs[index].key] =
                    RectF(
                        cell.left * density,
                        cell.top * density,
                        cell.right * density,
                        cell.bottom * density,
                    )
            }
            boardHeight = maxOf(boardHeight, board.height * density)
        }
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val rowWidth = r - l - paddingLeft - paddingRight
        for ((key, tile) in tiles) {
            val frame = frames[key] ?: continue
            val left =
                paddingLeft + (if (isRtl) rowWidth - frame.right else frame.left).roundToInt()
            val top = frame.top.roundToInt()
            val from = Rect(tile.left, tile.top, tile.right, tile.bottom)
            tile.layout(left, top, left + tile.measuredWidth, top + tile.measuredHeight)
            if (animateMoves && !from.isEmpty) glide(tile, from)
        }
        if (changed) syncTiles()
    }

    private fun glide(tile: View, from: Rect) {
        val dx = from.exactCenterX() - (tile.left + tile.right) / 2f
        val dy = from.exactCenterY() - (tile.top + tile.bottom) / 2f
        if ((dx == 0f && dy == 0f) || !ValueAnimator.areAnimatorsEnabled()) return
        tile.translationX += dx
        tile.translationY += dy
        tile
            .animate()
            .translationX(0f)
            .translationY(0f)
            .setDuration(MOVE_MS)
            .setInterpolator(SETTLE)
            .start()
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        if (pageCount < 2 || doze >= 1f || currentStyle.isAodOutline) return
        val h = 6.5f * density
        val gap = 6f * density
        val grow = 12.1f * density
        val total = pageCount * h + (pageCount - 1) * gap + grow
        val top = boardHeight + LockWidgetsGeometry.DOTS_CENTER_DP * density - h / 2f
        var x = (width - total) / 2f
        for (i in 0 until pageCount) {
            val index = if (isRtl) pageCount - 1 - i else i
            val on = (1f - abs(offset - index)).coerceIn(0f, 1f)
            val w = h + grow * on
            dotPaint.color =
                LockWidgetPalette.withAlpha(0xFFFFFF, (0.45f + 0.55f * on) * (1f - doze))
            canvas.drawRoundRect(x, top, x + w, top + h, h / 2f, h / 2f, dotPaint)
            x += w + gap
        }
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> beginTouch(ev)
            MotionEvent.ACTION_MOVE -> {
                velocity?.addMovement(ev)
                return swipeStarts(ev)
            }
            MotionEvent.ACTION_UP,
            MotionEvent.ACTION_CANCEL -> endVelocity()
        }
        return false
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        if (!swipeable) return super.onTouchEvent(ev)
        velocity?.addMovement(ev)
        when (ev.actionMasked) {
            MotionEvent.ACTION_MOVE ->
                if ((dragging || swipeStarts(ev)) && pageCount > 1) {
                    val dx = (if (isRtl) downX - ev.x else ev.x - downX) / stride()
                    val raw = dragFrom - dx
                    val last = pageCount - 1f
                    setOffset(
                        when {
                            raw < 0f -> raw * 0.25f
                            raw > last -> last + (raw - last) * 0.25f
                            else -> raw
                        }
                    )
                }
            MotionEvent.ACTION_UP -> if (dragging) release() else endVelocity()
            MotionEvent.ACTION_CANCEL -> endDrag()
        }
        return true
    }

    private fun beginTouch(ev: MotionEvent) {
        endVelocity()
        dragging = false
        downX = ev.x
        downY = ev.y
        dragFrom = offset
        val tile = tileAt(ev.x, ev.y)
        slider = tile?.takeIf { it.isSlider }
        slider?.slides = pageCount == 1
        swipeable = interactive && (pageCount > 1 || (tile != null && !tile.isSlider))
        if (swipeable) velocity = VelocityTracker.obtain().also { it.addMovement(ev) }
    }

    private fun tileAt(x: Float, y: Float): LockWidgetTileView? =
        tiles.values.firstOrNull {
            it.spec.page == page &&
                x >= it.x &&
                x < it.x + it.width &&
                y >= it.y &&
                y < it.y + it.height
        }

    private fun swipeStarts(ev: MotionEvent): Boolean {
        if (!swipeable || dragging) return dragging
        if (!moved(ev.x, ev.y)) return false
        slider?.let {
            slider = null
            if (movedAt(ev) - ev.downTime >= pressDelay) {
                it.slides = true
                swipeable = false
                endVelocity()
                return false
            }
        }
        val dx = abs(ev.x - downX)
        if (dx <= slop || dx <= abs(ev.y - downY) * 1.2f) return false
        dragging = true
        settle?.cancel()
        dragFrom = offset
        if (pageCount > 1) parent?.requestDisallowInterceptTouchEvent(true)
        return true
    }

    private fun moved(x: Float, y: Float): Boolean =
        abs(x - downX) > slop || abs(y - downY) > slop

    private fun movedAt(ev: MotionEvent): Long {
        val first =
            (0 until ev.historySize).firstOrNull {
                moved(ev.getHistoricalX(it), ev.getHistoricalY(it))
            }
        return if (first == null) ev.eventTime else ev.getHistoricalEventTime(first)
    }

    private fun release() {
        val speed =
            velocity?.let {
                it.computeCurrentVelocity(1000)
                if (isRtl) -it.xVelocity else it.xVelocity
            } ?: 0f
        dragging = false
        endVelocity()
        val shift = offset - page
        val target =
            when {
                speed < -flingSpeed -> page + 1
                speed > flingSpeed -> page - 1
                shift > TURN -> page + 1
                shift < -TURN -> page - 1
                else -> page
            }
        showPage(target, true)
    }

    private fun endDrag() {
        if (dragging) {
            dragging = false
            showPage(page, true)
        }
        endVelocity()
    }

    private fun endVelocity() {
        velocity?.recycle()
        velocity = null
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        if (pageCount < 2 || !interactive) return
        info.isScrollable = true
        if (page < pageCount - 1) {
            info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD)
        }
        if (page > 0) {
            info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD)
        }
    }

    override fun performAccessibilityAction(action: Int, arguments: Bundle?): Boolean {
        val step =
            when (action) {
                AccessibilityNodeInfo.ACTION_SCROLL_FORWARD -> 1
                AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD -> -1
                else -> 0
            }
        if (step != 0 && interactive && page + step in 0 until pageCount) {
            showPage(page + step, true)
            return true
        }
        return super.performAccessibilityAction(action, arguments)
    }

    override fun onDetachedFromWindow() {
        endDrag()
        settle?.end()
        super.onDetachedFromWindow()
    }

    private companion object {
        const val SETTLE_MS = 320L
        const val MOVE_MS = 260L
        const val TURN = 0.25f
        val SETTLE = PathInterpolator(0.3f, 0.7f, 0.2f, 1f)
    }
}
