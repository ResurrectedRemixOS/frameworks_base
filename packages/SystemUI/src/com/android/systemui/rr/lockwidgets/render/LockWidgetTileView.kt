/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.systemui.rr.lockwidgets.render

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.Keyframe
import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Bundle
import android.os.SystemClock
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewOutlineProvider
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction
import android.view.animation.PathInterpolator
import android.widget.Button
import android.widget.SeekBar
import com.android.internal.graphics.drawable.BackgroundBlurDrawable
import com.android.internal.util.catalyxx.GlassSettings
import com.android.systemui.rr.lockwidgets.render.LockWidgetPalette.Companion.blendArgb
import com.android.systemui.rr.lockwidgets.render.LockWidgetPalette.Companion.withAlpha
import com.android.systemui.rr.lockwidgets.render.TileInteractionListener.Companion.PART_BODY
import com.android.systemui.rr.lockwidgets.render.TileInteractionListener.Companion.PART_ICON
import com.android.systemui.rr.lockwidgets.render.TileInteractionListener.Companion.PART_NEXT
import com.android.systemui.rr.lockwidgets.render.TileInteractionListener.Companion.PART_PLAY
import com.android.systemui.rr.lockwidgets.render.TileInteractionListener.Companion.PART_PREVIOUS
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt

open class LockWidgetTileView
@JvmOverloads
constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    var spec: LockWidgetSpec = LockWidgetSpec(slotIndex = 0, type = "none", visible = false)
        private set
    var style: LockWidgetStyleConfig = LockWidgetStyleConfig()
        private set
    var levelListener: ((LockWidgetSpec, Float, Boolean) -> Unit)? = null
    var partListener: ((LockWidgetSpec, Int) -> Unit)? = null
    var slides = true

    val isSlider: Boolean
        get() = spec.content is LockWidgetContent.Slider

    val touchedPart: Int
        get() =
            if (touchX < 0f) defaultPart()
            else renderer.partAt(spec, touchX, touchY, width.toFloat(), height.toFloat(), isRtl)

    private val isRtl: Boolean
        get() = layoutDirection == LAYOUT_DIRECTION_RTL

    private var palette: LockWidgetPalette =
        LockWidgetPalette.resolve(context, LockWidgetsGeometry.TINT_MONET)

    private val density = resources.displayMetrics.density
    private val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
        }
    private val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private val renderer = LockWidgetContentRenderer(context)
    private val ink = LockWidgetContentRenderer.Ink()
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop

    private val surfaceShape =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            setColor(Color.TRANSPARENT)
        }
    private val rippleMask =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            setColor(Color.WHITE)
        }
    private val rippleDrawable =
        RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), surfaceShape, rippleMask)

    private var blurDrawable: BackgroundBlurDrawable? = null
    private var pendingBlurWrap = false
    private var effectiveBlurAlpha = 1f
    private var lastAppliedRippleColor = 0x33FFFFFF

    private val clipPath = Path()
    private val revealPath = Path()
    private val shapePath = Path()
    private var radius = 0f
    private var cut = 0f
    private var doze = 0f
    private var touchX = -1f
    private var touchY = -1f
    private var dragging = false
    private var dragStartX = 0f
    private var dragStartLevel = 0f
    private var dragLevel = -1f
    private val releaseLevel = Runnable {
        dragLevel = -1f
        invalidate()
    }

    private var hasInitialBind = false
    private var targetRevealActive = false
    private var revealProgress = 0f
    private var toggleHoldUntilMs = 0L
    private var pressAnimator: ValueAnimator? = null
    private var revealAnimator: ValueAnimator? = null
    private var blockedAnimator: ObjectAnimator? = null
    private var swapAnimator: ValueAnimator? = null
    private var swapProgress = 1f

    private var cachedShaderW = -1
    private var cachedShaderH = -1
    private var frostedRimShader: LinearGradient? = null
    private var liquidFallbackRimShader: LinearGradient? = null
    private var liquidFallbackSheenShader: LinearGradient? = null

    private var boundIconSource: Drawable? = null
    private var boundIconDrawable: Drawable? = null

    init {
        background = rippleDrawable
        outlineProvider =
            object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    val w = view.width
                    val h = view.height
                    if (w > 0 && h > 0) {
                        LockWidgetShapes.outline(outline, w, h, radius, cut, shapePath)
                    }
                }
            }
        clipToOutline = true
    }

    fun bind(
        nextSpec: LockWidgetSpec,
        nextStyle: LockWidgetStyleConfig,
    ) {
        if (
            !nextStyle.isAodOutline &&
                nextSpec.active == targetRevealActive &&
                nextSpec == spec &&
                nextStyle == style
        ) {
            toggleHoldUntilMs = 0L
            updateRippleAndElevation()
            syncBlurDrawable()
            return
        }
        val prevType = spec.type
        val prevAod = style.isAodOutline
        val reshaped = style.shape != nextStyle.shape || spec.size != nextSpec.size
        val tintChanged = style.tint != nextStyle.tint
        if (boundIconSource !== nextSpec.icon) {
            boundIconSource = nextSpec.icon
            boundIconDrawable = nextSpec.icon?.constantState?.newDrawable(resources)?.mutate()
                ?: nextSpec.icon?.mutate()
        }
        spec = nextSpec
        style = nextStyle
        if (reshaped) updateShape(width, height)
        if (tintChanged) {
            palette = LockWidgetPalette.resolve(context, nextStyle.tint)
        }
        if (nextStyle.isAodOutline) {
            cancelAnimations()
            hasInitialBind = true
        } else if (!hasInitialBind || prevType != nextSpec.type || prevAod || !nextSpec.visible) {
            revealAnimator?.cancel()
            revealAnimator = null
            toggleHoldUntilMs = 0L
            targetRevealActive = nextSpec.active
            revealProgress = if (nextSpec.active) 1f else 0f
            if (hasInitialBind && prevType != nextSpec.type && !prevAod) startSwapAnimation()
            hasInitialBind = nextSpec.visible
        } else if (nextSpec.active != targetRevealActive) {
            val now = SystemClock.uptimeMillis()
            if (now >= toggleHoldUntilMs) {
                startRevealAnimation(nextSpec.active)
            }
        } else {
            toggleHoldUntilMs = 0L
        }
        updateRippleAndElevation()
        syncBlurDrawable()
        contentDescription =
            listOf(nextSpec.label, nextSpec.stateText, nextSpec.trailing)
                .filter { it.isNotEmpty() }
                .joinToString(", ")
        invalidate()
    }

    fun refreshPalette() {
        palette = LockWidgetPalette.resolve(context, style.tint)
        updateRippleAndElevation()
        invalidate()
    }

    fun setEffectiveBlurAlpha(alpha: Float) {
        val clamped = alpha.coerceIn(0f, 1f)
        if (effectiveBlurAlpha == clamped) return
        effectiveBlurAlpha = clamped
        blurDrawable?.alpha = (clamped * 255f).roundToInt()
    }

    fun setDozeAmount(amount: Float) {
        val clamped = amount.coerceIn(0f, 1f)
        if (doze == clamped) return
        doze = clamped
        updateRippleAndElevation()
        invalidate()
    }

    private fun iconCenterX(viewWidth: Float): Float {
        if (spec.size == LockWidgetBoard.CIRCLE) return viewWidth / 2f
        val offset =
            (LockWidgetContentRenderer.PAD_DP +
                LockWidgetsGeometry.pillChipSizeDp(style.size) / 2f) * density
        return if (isRtl) viewWidth - offset else offset
    }

    fun animateToggle(newActive: Boolean) {
        if (style.isAodOutline || !spec.visible) return
        toggleHoldUntilMs = SystemClock.uptimeMillis() + TOGGLE_HOLD_MS
        if (targetRevealActive == newActive && revealAnimator?.isRunning == true) return
        startRevealAnimation(newActive)
    }

    fun animateBlocked() {
        if (style.isAodOutline || !spec.visible) return
        blockedAnimator?.cancel()
        blockedAnimator = null
        if (!ValueAnimator.areAnimatorsEnabled() || !isAttachedToWindow || !isShown) {
            translationX = 0f
            return
        }
        val d = density
        val pvh =
            PropertyValuesHolder.ofKeyframe(
                TRANSLATION_X,
                Keyframe.ofFloat(0f, 0f),
                Keyframe.ofFloat(0.22f, -5f * d),
                Keyframe.ofFloat(0.48f, 4f * d),
                Keyframe.ofFloat(0.74f, -2f * d),
                Keyframe.ofFloat(1f, 0f),
            )
        blockedAnimator =
            ObjectAnimator.ofPropertyValuesHolder(this, pvh).apply {
                duration = BLOCKED_DURATION_MS
                interpolator = BLOCKED_INTERPOLATOR
                addListener(
                    object : AnimatorListenerAdapter() {
                        override fun onAnimationEnd(animation: Animator) {
                            translationX = 0f
                            if (blockedAnimator === animation) blockedAnimator = null
                        }

                        override fun onAnimationCancel(animation: Animator) {
                            translationX = 0f
                        }
                    }
                )
                start()
            }
    }

    fun cancelAnimations() {
        pressAnimator?.cancel()
        pressAnimator = null
        revealAnimator?.cancel()
        revealAnimator = null
        blockedAnimator?.cancel()
        blockedAnimator = null
        swapAnimator?.cancel()
        swapAnimator = null
        swapProgress = 1f
        removeCallbacks(releaseLevel)
        dragLevel = -1f
        toggleHoldUntilMs = 0L
        scaleX = 1f
        scaleY = 1f
        translationX = 0f
        targetRevealActive = spec.active
        revealProgress = if (spec.active) 1f else 0f
        invalidate()
    }

    private fun startRevealAnimation(toActive: Boolean) {
        targetRevealActive = toActive
        val end = if (toActive) 1f else 0f
        revealAnimator?.cancel()
        revealAnimator = null
        if (
            !ValueAnimator.areAnimatorsEnabled() ||
                !isAttachedToWindow ||
                !isShown ||
                width <= 0 ||
                height <= 0
        ) {
            revealProgress = end
            invalidate()
            return
        }
        val start = revealProgress.coerceIn(0f, 1f)
        if (start == end) {
            invalidate()
            return
        }
        revealAnimator =
            ValueAnimator.ofFloat(start, end).apply {
                duration = REVEAL_DURATION_MS
                interpolator = REVEAL_INTERPOLATOR
                addUpdateListener { anim ->
                    revealProgress = (anim.animatedValue as Float).coerceIn(0f, 1f)
                    invalidate()
                }
                addListener(
                    object : AnimatorListenerAdapter() {
                        override fun onAnimationEnd(animation: Animator) {
                            if (revealAnimator === animation) {
                                revealProgress = end
                                revealAnimator = null
                                invalidate()
                            }
                        }
                    }
                )
                start()
            }
    }

    private fun startSwapAnimation() {
        swapAnimator?.cancel()
        swapAnimator = null
        swapProgress = 1f
        if (!ValueAnimator.areAnimatorsEnabled() || !isAttachedToWindow || !isShown) return
        swapAnimator =
            ValueAnimator.ofFloat(0f, 1f).apply {
                duration = SWAP_DURATION_MS
                interpolator = REVEAL_INTERPOLATOR
                addUpdateListener { anim ->
                    swapProgress = anim.animatedValue as Float
                    invalidate()
                }
                addListener(
                    object : AnimatorListenerAdapter() {
                        override fun onAnimationEnd(animation: Animator) {
                            if (swapAnimator === animation) swapAnimator = null
                            swapProgress = 1f
                            invalidate()
                        }
                    }
                )
                start()
            }
    }

    private fun animatePressState(pressed: Boolean) {
        val target = if (pressed && !style.isAodOutline && isClickable) PRESS_SCALE else 1f
        pressAnimator?.cancel()
        pressAnimator = null
        if (
            !ValueAnimator.areAnimatorsEnabled() ||
                style.isAodOutline ||
                !isAttachedToWindow ||
                !isShown
        ) {
            scaleX = 1f
            scaleY = 1f
            return
        }
        val start = scaleX
        if (start == target) return
        pressAnimator =
            ValueAnimator.ofFloat(start, target).apply {
                duration = PRESS_DURATION_MS
                interpolator = PRESS_INTERPOLATOR
                addUpdateListener { anim ->
                    val s = anim.animatedValue as Float
                    scaleX = s
                    scaleY = s
                }
                addListener(
                    object : AnimatorListenerAdapter() {
                        override fun onAnimationEnd(animation: Animator) {
                            if (pressAnimator === animation) {
                                scaleX = target
                                scaleY = target
                                pressAnimator = null
                            }
                        }
                    }
                )
                start()
            }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                touchX = event.x
                touchY = event.y
                dragging = false
            }
            MotionEvent.ACTION_MOVE ->
                if (dragging) {
                    dragTo(event.x, false)
                    return true
                } else if (slides && isSlider && isClickable) {
                    val dx = event.x - touchX
                    if (abs(dx) > touchSlop && abs(dx) > abs(event.y - touchY)) {
                        startDrag(event)
                        return true
                    }
                }
            MotionEvent.ACTION_UP ->
                if (dragging) {
                    dragTo(event.x, true)
                    dragging = false
                    return true
                }
            MotionEvent.ACTION_CANCEL ->
                if (dragging) {
                    dragTo(event.x, true)
                    dragging = false
                    return true
                }
        }
        return super.onTouchEvent(event)
    }

    private fun startDrag(event: MotionEvent) {
        val content = spec.content as? LockWidgetContent.Slider ?: return
        parent?.requestDisallowInterceptTouchEvent(true)
        val cancel = MotionEvent.obtain(event)
        cancel.action = MotionEvent.ACTION_CANCEL
        super.onTouchEvent(cancel)
        cancel.recycle()
        removeCallbacks(releaseLevel)
        dragging = true
        dragStartX = event.x
        dragStartLevel =
            if (spec.size == LockWidgetBoard.WIDE || spec.active) content.fraction else 0f
        dragTo(event.x, false)
    }

    private fun dragTo(x: Float, done: Boolean) {
        val dx = if (isRtl) dragStartX - x else x - dragStartX
        val next = (dragStartLevel + dx / width.coerceAtLeast(1)).coerceIn(0f, 1f)
        val changed = next != dragLevel
        dragLevel = next
        if (changed || done) levelListener?.invoke(spec, next, done)
        if (done) postDelayed(releaseLevel, LEVEL_HOLD_MS)
        invalidate()
    }

    private fun defaultPart(): Int =
        when (val content = spec.content) {
            is LockWidgetContent.Music -> PART_PLAY
            is LockWidgetContent.Slider -> PART_ICON
            is LockWidgetContent.Segments -> (content.selected + 1) % content.iconKeys.size
            else -> PART_BODY
        }

    private fun partLabels(): List<Pair<Int, String>> =
        when (val content = spec.content) {
            is LockWidgetContent.Segments ->
                content.labels.mapIndexedNotNull { i, label ->
                    if (i == content.selected) null else i to label
                }
            is LockWidgetContent.Music ->
                listOf(PART_PREVIOUS, PART_PLAY, PART_NEXT).zip(content.labels)
            else -> emptyList()
        }

    override fun getAccessibilityClassName(): CharSequence =
        if (isSlider) SeekBar::class.java.name else Button::class.java.name

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        if (!isClickable) return
        val content = spec.content
        if (content is LockWidgetContent.Slider) {
            info.rangeInfo =
                AccessibilityNodeInfo.RangeInfo(
                    AccessibilityNodeInfo.RangeInfo.RANGE_TYPE_PERCENT,
                    0f,
                    100f,
                    content.fraction * 100f,
                )
            info.addAction(AccessibilityAction.ACTION_SET_PROGRESS)
            info.addAction(AccessibilityAction.ACTION_SCROLL_FORWARD)
            info.addAction(AccessibilityAction.ACTION_SCROLL_BACKWARD)
        }
        for ((part, label) in partLabels()) {
            info.addAction(AccessibilityAction(PART_ACTION + part, label))
        }
    }

    override fun performAccessibilityAction(action: Int, arguments: Bundle?): Boolean {
        val content = spec.content
        if (content is LockWidgetContent.Slider && isClickable) {
            val next =
                when (action) {
                    AccessibilityAction.ACTION_SET_PROGRESS.id ->
                        (arguments?.getFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE)
                            ?: return false) / 100f
                    AccessibilityNodeInfo.ACTION_SCROLL_FORWARD -> content.fraction + LEVEL_STEP
                    AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD -> content.fraction - LEVEL_STEP
                    else -> -1f
                }
            if (action == AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD || next >= 0f) {
                levelListener?.invoke(spec, next.coerceIn(0f, 1f), true)
                return true
            }
        }
        val part = partLabels().firstOrNull { PART_ACTION + it.first == action }?.first
        if (part != null && isClickable) {
            partListener?.invoke(spec, part)
            return true
        }
        if (action == AccessibilityNodeInfo.ACTION_CLICK) touchX = -1f
        return super.performAccessibilityAction(action, arguments)
    }

    override fun setPressed(pressed: Boolean) {
        val changed = isPressed != pressed
        super.setPressed(pressed)
        if (changed) {
            animatePressState(pressed)
        }
        if (!pressed && pendingBlurWrap) {
            pendingBlurWrap = false
            syncBlurDrawable()
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        syncBlurDrawable()
    }

    override fun onDetachedFromWindow() {
        cancelAnimations()
        dropBlurDrawable()
        super.onDetachedFromWindow()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (visibility != VISIBLE) {
            cancelAnimations()
            blurDrawable?.setVisible(false, false)
        } else {
            syncBlurDrawable()
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        updateShape(w, h)
        if (w != cachedShaderW || h != cachedShaderH) {
            cachedShaderW = w
            cachedShaderH = h
            rebuildShaders(w.toFloat(), h.toFloat())
        }
    }

    private fun updateShape(w: Int, h: Int) {
        cut =
            if (style.shape == LockWidgetsGeometry.SHAPE_CUT) {
                LockWidgetShapes.cutDp(spec.size) * density
            } else {
                0f
            }
        radius =
            LockWidgetShapes.radiusDp(style.shape, spec.size, w / density, h / density) * density
        surfaceShape.cornerRadius = radius
        rippleMask.cornerRadius = radius
        blurDrawable?.let(::shapeBlur)
        invalidateOutline()
    }

    private fun shapeBlur(blur: BackgroundBlurDrawable) {
        if (cut > 0f) {
            val r = LockWidgetShapes.blurCutRadius(cut)
            blur.setCornerRadius(r, 0f, 0f, r)
        } else {
            blur.setCornerRadius(radius)
        }
    }

    private fun updateRippleAndElevation() {
        val showRipple = !style.isAodOutline && doze == 0f
        val nextRippleColor = if (showRipple) palette.rippleColor else Color.TRANSPARENT
        if (lastAppliedRippleColor != nextRippleColor && !isPressed) {
            lastAppliedRippleColor = nextRippleColor
            rippleDrawable.setColor(ColorStateList.valueOf(nextRippleColor))
        }
        val targetElevation =
            if (style.isAodOutline || style.previewGlassFallback) 0f
            else 4f * density * (1f - doze)
        if (elevation != targetElevation) {
            elevation = targetElevation
            outlineAmbientShadowColor = 0x33000000
            outlineSpotShadowColor = 0x33000000
        }
    }

    private fun syncBlurDrawable() {
        val wantsBlur =
            isAttachedToWindow &&
                visibility == VISIBLE &&
                isShown &&
                style.surfaceBlurEnabled &&
                !style.isAodOutline &&
                style.material != GlassSettings.MATERIAL_SOLID &&
                style.blurRadiusPx > 0
        if (!wantsBlur) {
            blurDrawable?.setVisible(false, false)
            blurDrawable?.alpha = 0
            return
        }
        var blur = blurDrawable
        if (blur == null) {
            val vri = viewRootImpl ?: return
            if (isPressed) {
                pendingBlurWrap = true
                return
            }
            blur = vri.createBackgroundBlurDrawable() ?: return
            blurDrawable = blur
            background = LayerDrawable(arrayOf(blur, rippleDrawable))
        }
        shapeBlur(blur)
        blur.setBlurRadius(style.blurRadiusPx)
        blur.setGlass(style.glassLook)
        blur.alpha = (effectiveBlurAlpha * 255f).roundToInt()
        blur.setVisible(true, false)
    }

    private fun dropBlurDrawable() {
        pendingBlurWrap = false
        blurDrawable?.setVisible(false, false)
        blurDrawable = null
        if (background is LayerDrawable) {
            background = rippleDrawable
        }
    }

    private fun rebuildShaders(w: Float, h: Float) {
        if (w <= 0f || h <= 0f) {
            frostedRimShader = null
            liquidFallbackRimShader = null
            liquidFallbackSheenShader = null
            return
        }
        frostedRimShader =
            LinearGradient(
                0f,
                0f,
                0f,
                h,
                intArrayOf(0x47FFFFFF, 0x21FFFFFF, 0x21FFFFFF),
                floatArrayOf(0f, 0.28f, 1f),
                Shader.TileMode.CLAMP,
            )
        liquidFallbackRimShader =
            LinearGradient(
                0f,
                0f,
                w * 0.55f,
                h,
                intArrayOf(0xB3FFFFFF.toInt(), 0x42FFFFFF, 0x73FFFFFF),
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP,
            )
        liquidFallbackSheenShader =
            LinearGradient(
                0f,
                0f,
                w * 0.55f,
                h,
                intArrayOf(0x38FFFFFF, 0x0AFFFFFF, 0x00FFFFFF, 0x1AFFFFFF),
                floatArrayOf(0f, 0.28f, 0.68f, 1f),
                Shader.TileMode.CLAMP,
            )
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val save = if (canvas.isHardwareAccelerated) -1 else canvas.save()
        if (save >= 0) {
            clipPath.rewind()
            if (cut > 0f) {
                LockWidgetShapes.cutPath(clipPath, 0f, 0f, w, h, cut)
            } else {
                clipPath.addRoundRect(0f, 0f, w, h, radius, radius, Path.Direction.CW)
            }
            canvas.clipPath(clipPath)
        }
        drawTile(canvas, w, h, if (style.isAodOutline) 1f else doze)
        if (save >= 0) canvas.restoreToCount(save)
    }

    private fun drawTile(canvas: Canvas, w: Float, h: Float, aod: Float) {
        val lit = 1f - aod
        val material = style.effectiveMaterial
        val opacity = style.opacity.coerceIn(20, 100) / 100f
        if (lit > 0f) {
            bodyPaint.color =
                when (material) {
                    GlassSettings.MATERIAL_SOLID -> withAlpha(palette.solidBody, lit)
                    GlassSettings.MATERIAL_LIQUID ->
                        withAlpha(palette.glassBody, opacity * 0.34f * lit)
                    else -> withAlpha(palette.glassBody, opacity * 0.78f * lit)
                }
            shape(canvas, w, h, 0f, bodyPaint)
            if (material == GlassSettings.MATERIAL_LIQUID && !style.surfaceBlurEnabled) {
                sheenPaint.shader = liquidFallbackSheenShader
                sheenPaint.alpha = (255f * lit).roundToInt()
                shape(canvas, w, h, 0f, sheenPaint)
            }
        }

        val contentAlpha = if (spec.available) 1f else UNAVAILABLE_ALPHA
        val rest =
            ink.set(
                withAlpha(
                    blendArgb(palette.inactiveContent, LockWidgetPalette.AOD_CONTENT, aod),
                    contentAlpha,
                ),
                blendArgb(palette.activeFill, LockWidgetPalette.AOD_ACCENT, aod),
                palette.activeContent,
                lit,
            )
        val progress = if (isSlider) 0f else revealProgress.coerceIn(0f, 1f) * lit
        val layer =
            if (swapProgress < 1f) {
                canvas.saveLayerAlpha(0f, 0f, w, h, (swapProgress * 255f).roundToInt())
            } else {
                -1
            }
        if (progress < 1f) content(canvas, w, h, rest)
        if (progress > 0f) {
            val save = canvas.save()
            if (progress < 1f) {
                val cx = iconCenterX(w)
                val reach = hypot(max(cx, w - cx), h / 2f)
                revealPath.rewind()
                revealPath.addCircle(cx, h / 2f, reach * progress, Path.Direction.CW)
                canvas.clipPath(revealPath)
            }
            fillPaint.color =
                withAlpha(
                    palette.activeFill,
                    when (material) {
                        GlassSettings.MATERIAL_FROSTED -> 0.94f
                        GlassSettings.MATERIAL_LIQUID -> 0.84f
                        else -> 1f
                    },
                )
            shape(canvas, w, h, 0f, fillPaint)
            content(
                canvas,
                w,
                h,
                ink.set(
                    withAlpha(palette.activeContent, contentAlpha),
                    palette.activeContent,
                    palette.activeFill,
                    1f,
                ),
            )
            canvas.restoreToCount(save)
        }
        if (layer >= 0) canvas.restoreToCount(layer)

        if (lit > 0f) drawRim(canvas, w, h, material, lit)
        if (aod > 0f) {
            strokePaint.shader = null
            strokePaint.color =
                withAlpha(
                    LockWidgetPalette.AOD_STROKE,
                    Color.alpha(LockWidgetPalette.AOD_STROKE) / 255f * aod,
                )
            stroke(canvas, w, h, LockWidgetsGeometry.AOD_STROKE_DP)
        }
    }

    private fun drawRim(canvas: Canvas, w: Float, h: Float, material: Int, lit: Float) {
        when (material) {
            GlassSettings.MATERIAL_SOLID -> {
                strokePaint.shader = null
                strokePaint.color = withAlpha(Color.WHITE, 0.08f * lit)
            }
            GlassSettings.MATERIAL_FROSTED -> {
                strokePaint.shader = frostedRimShader
                strokePaint.color = withAlpha(Color.WHITE, lit)
            }
            else -> {
                if (style.surfaceBlurEnabled && cut == 0f) return
                strokePaint.shader = liquidFallbackRimShader
                strokePaint.color = withAlpha(Color.WHITE, lit)
            }
        }
        stroke(canvas, w, h, LockWidgetsGeometry.GLASS_STROKE_DP)
        strokePaint.shader = null
    }

    private fun stroke(canvas: Canvas, w: Float, h: Float, widthDp: Float) {
        strokePaint.strokeWidth = widthDp * density
        shape(canvas, w, h, widthDp * density / 2f, strokePaint)
    }

    private fun shape(canvas: Canvas, w: Float, h: Float, inset: Float, paint: Paint) =
        LockWidgetShapes.draw(canvas, w, h, radius, cut, inset, paint, shapePath)

    private fun content(canvas: Canvas, w: Float, h: Float, ink: LockWidgetContentRenderer.Ink) {
        val slider = spec.content as? LockWidgetContent.Slider
        val level =
            when {
                slider == null -> -1f
                dragLevel >= 0f -> dragLevel
                spec.size == LockWidgetBoard.WIDE -> slider.fraction
                else -> slider.fraction * revealProgress
            }
        renderer.draw(canvas, spec, style, w, h, isRtl, ink, boundIconDrawable, level)
    }

    companion object {
        const val PRESS_SCALE = 0.955f
        const val PRESS_DURATION_MS = 120L
        const val REVEAL_DURATION_MS = 220L
        const val BLOCKED_DURATION_MS = 300L
        private const val SWAP_DURATION_MS = 240L
        private const val TOGGLE_HOLD_MS = 350L
        private const val LEVEL_HOLD_MS = 500L
        private const val LEVEL_STEP = 0.05f
        private const val UNAVAILABLE_ALPHA = 0.38f
        private const val PART_ACTION = 0x02000100

        private val PRESS_INTERPOLATOR = PathInterpolator(0.2f, 0.8f, 0.2f, 1f)
        private val REVEAL_INTERPOLATOR = PathInterpolator(0.3f, 0.7f, 0.2f, 1f)
        private val BLOCKED_INTERPOLATOR = PathInterpolator(0.42f, 0f, 0.58f, 1f)
    }
}
