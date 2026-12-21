/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.systemui.rr.lockwidgets.render

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RippleDrawable
import android.text.TextPaint
import android.text.TextUtils
import android.util.AttributeSet
import android.util.TypedValue
import android.view.View
import android.view.ViewOutlineProvider
import com.android.internal.graphics.drawable.BackgroundBlurDrawable
import com.android.internal.util.catalyxx.GlassSettings
import kotlin.math.min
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
    var isPill: Boolean = true
        private set

    private var palette: LockWidgetPalette =
        LockWidgetPalette.resolve(context, LockWidgetsGeometry.TINT_MONET)

    private val density = resources.displayMetrics.density
    private val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val chipPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
        }
    private val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private val labelPaint =
        TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(Typeface.DEFAULT, 650, false)
            letterSpacing = -0.01f
        }
    private val statePaint =
        TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(Typeface.DEFAULT, 500, false)
        }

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
    private val drawRect = RectF()
    private val strokeRect = RectF()

    private var cachedShaderW = -1
    private var cachedShaderH = -1
    private var frostedRimShader: LinearGradient? = null
    private var liquidFallbackRimShader: LinearGradient? = null
    private var liquidFallbackSheenShader: LinearGradient? = null

    private var cachedTextKeyLabel: String? = null
    private var cachedTextKeyState: String? = null
    private var cachedTextAvailWidth = -1f
    private var ellipsizedLabel = ""
    private var ellipsizedState = ""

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
                        outline.setRoundRect(0, 0, w, h, min(w, h) / 2f)
                    }
                }
            }
        clipToOutline = true
        updateTextMetrics()
    }

    fun bind(
        nextSpec: LockWidgetSpec,
        nextStyle: LockWidgetStyleConfig,
        pillShape: Boolean,
    ) {
        val tintChanged = style.tint != nextStyle.tint
        if (boundIconSource !== nextSpec.icon) {
            boundIconSource = nextSpec.icon
            boundIconDrawable = nextSpec.icon?.constantState?.newDrawable(resources)?.mutate()
                ?: nextSpec.icon?.mutate()
        }
        spec = nextSpec
        style = nextStyle
        isPill = pillShape
        if (tintChanged) {
            palette = LockWidgetPalette.resolve(context, nextStyle.tint)
        }
        updateRippleAndElevation()
        syncBlurDrawable()
        contentDescription =
            when {
                nextSpec.label.isNotEmpty() && nextSpec.stateText.isNotEmpty() ->
                    "${nextSpec.label}, ${nextSpec.stateText}"
                nextSpec.label.isNotEmpty() -> nextSpec.label
                else -> nextSpec.stateText
            }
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

    fun iconCenterX(viewWidth: Float = width.toFloat()): Float {
        if (!isPill) return viewWidth / 2f
        val sidePad = LockWidgetsGeometry.PILL_SIDE_PADDING_DP * density
        val chipSize = LockWidgetsGeometry.pillChipSizeDp(style.size) * density
        val offset = sidePad + chipSize / 2f
        return if (layoutDirection == LAYOUT_DIRECTION_RTL) viewWidth - offset else offset
    }

    override fun setPressed(pressed: Boolean) {
        super.setPressed(pressed)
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
        dropBlurDrawable()
        super.onDetachedFromWindow()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (visibility != VISIBLE) {
            blurDrawable?.setVisible(false, false)
        } else {
            syncBlurDrawable()
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val radius = min(w, h) / 2f
        surfaceShape.cornerRadius = radius
        rippleMask.cornerRadius = radius
        blurDrawable?.setCornerRadius(radius)
        invalidateOutline()
        cachedTextAvailWidth = -1f
        if (w != cachedShaderW || h != cachedShaderH) {
            cachedShaderW = w
            cachedShaderH = h
            rebuildShaders(w.toFloat(), h.toFloat())
        }
    }

    private fun updateTextMetrics() {
        val dm = resources.displayMetrics
        labelPaint.textSize =
            TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_SP,
                LockWidgetsGeometry.LABEL_TEXT_SP,
                dm,
            )
        statePaint.textSize =
            TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_SP,
                LockWidgetsGeometry.STATE_TEXT_SP,
                dm,
            )
    }

    private fun updateRippleAndElevation() {
        val showRipple = !style.isAodOutline
        val nextRippleColor = if (showRipple) palette.rippleColor else Color.TRANSPARENT
        if (lastAppliedRippleColor != nextRippleColor && !isPressed) {
            lastAppliedRippleColor = nextRippleColor
            rippleDrawable.setColor(ColorStateList.valueOf(nextRippleColor))
        }
        val targetElevation =
            if (style.isAodOutline || style.previewGlassFallback) 0f else 4f * density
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
            val radius = min(width, height) / 2f
            if (radius > 0f) {
                blur.setCornerRadius(radius)
            }
            blurDrawable = blur
            background = LayerDrawable(arrayOf(blur, rippleDrawable))
        }
        val radius = min(width, height) / 2f
        if (radius > 0f) {
            blur.setCornerRadius(radius)
        }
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
        val radius = min(w, h) / 2f
        drawRect.set(0f, 0f, w, h)

        val needsCanvasClip = !canvas.isHardwareAccelerated
        val rootSave = if (needsCanvasClip) {
            val s = canvas.save()
            clipPath.rewind()
            clipPath.addRoundRect(drawRect, radius, radius, Path.Direction.CW)
            canvas.clipPath(clipPath)
            s
        } else {
            -1
        }

        if (style.isAodOutline) {
            drawAodOutline(canvas, w, h, radius)
        } else {
            drawInteractiveTile(canvas, w, h, radius)
        }

        if (style.selectedSlotIndex >= 0 && style.selectedSlotIndex == spec.slotIndex) {
            val selStroke = 2.2f * density
            val half = selStroke / 2f
            strokeRect.set(half, half, w - half, h - half)
            strokePaint.shader = null
            strokePaint.strokeWidth = selStroke
            strokePaint.color = Color.WHITE
            canvas.drawRoundRect(strokeRect, radius - half, radius - half, strokePaint)
        }

        if (rootSave >= 0) {
            canvas.restoreToCount(rootSave)
        }
    }

    private fun drawAodOutline(canvas: Canvas, w: Float, h: Float, radius: Float) {
        val contentColor =
            if (spec.active) {
                LockWidgetPalette.AOD_ACTIVE_CONTENT
            } else {
                LockWidgetPalette.AOD_INACTIVE_CONTENT
            }
        drawTileContent(
            canvas = canvas,
            w = w,
            h = h,
            contentColor = contentColor,
            drawChip = false,
            forceMonochromeIcon = true,
        )
        val strokePx = LockWidgetsGeometry.AOD_STROKE_DP * density
        val half = strokePx / 2f
        strokeRect.set(half, half, w - half, h - half)
        strokePaint.shader = null
        strokePaint.strokeWidth = strokePx
        strokePaint.color =
            if (spec.active) {
                LockWidgetPalette.AOD_ACTIVE_STROKE
            } else {
                LockWidgetPalette.AOD_INACTIVE_STROKE
            }
        canvas.drawRoundRect(strokeRect, radius - half, radius - half, strokePaint)
    }

    private fun drawInteractiveTile(canvas: Canvas, w: Float, h: Float, radius: Float) {
        val effMaterial = style.effectiveMaterial
        val clampedOpacity = style.opacity.coerceIn(20, 100) / 100f

        when (effMaterial) {
            GlassSettings.MATERIAL_SOLID -> {
                bodyPaint.color = palette.solidBody
                canvas.drawRoundRect(drawRect, radius, radius, bodyPaint)
            }
            GlassSettings.MATERIAL_LIQUID -> {
                bodyPaint.color = LockWidgetPalette.withAlpha(palette.glassBody, clampedOpacity * 0.34f)
                canvas.drawRoundRect(drawRect, radius, radius, bodyPaint)
                if (!style.surfaceBlurEnabled && liquidFallbackSheenShader != null) {
                    sheenPaint.shader = liquidFallbackSheenShader
                    canvas.drawRoundRect(drawRect, radius, radius, sheenPaint)
                }
            }
            else -> {
                bodyPaint.color = LockWidgetPalette.withAlpha(palette.glassBody, clampedOpacity * 0.78f)
                canvas.drawRoundRect(drawRect, radius, radius, bodyPaint)
            }
        }

        if (spec.active) {
            val fillAlpha =
                when (effMaterial) {
                    GlassSettings.MATERIAL_FROSTED -> 0.94f
                    GlassSettings.MATERIAL_LIQUID -> 0.84f
                    else -> 1.0f
                }
            fillPaint.color = LockWidgetPalette.withAlpha(palette.activeFill, fillAlpha)
            canvas.drawRoundRect(drawRect, radius, radius, fillPaint)
        }

        val contentColor = if (spec.active) palette.activeContent else palette.inactiveContent
        drawTileContent(
            canvas = canvas,
            w = w,
            h = h,
            contentColor = contentColor,
            drawChip = isPill,
            forceMonochromeIcon = false,
        )

        val strokePx = LockWidgetsGeometry.GLASS_STROKE_DP * density
        val half = strokePx / 2f
        strokeRect.set(half, half, w - half, h - half)
        strokePaint.strokeWidth = strokePx
        when (effMaterial) {
            GlassSettings.MATERIAL_SOLID -> {
                strokePaint.shader = null
                strokePaint.color = 0x14FFFFFF
                canvas.drawRoundRect(strokeRect, radius - half, radius - half, strokePaint)
            }
            GlassSettings.MATERIAL_FROSTED -> {
                strokePaint.color = Color.WHITE
                strokePaint.shader = frostedRimShader
                canvas.drawRoundRect(strokeRect, radius - half, radius - half, strokePaint)
                strokePaint.shader = null
            }
            GlassSettings.MATERIAL_LIQUID -> {
                if (!style.surfaceBlurEnabled) {
                    strokePaint.color = Color.WHITE
                    strokePaint.shader = liquidFallbackRimShader
                    canvas.drawRoundRect(strokeRect, radius - half, radius - half, strokePaint)
                    strokePaint.shader = null
                }
            }
        }
    }

    private fun drawTileContent(
        canvas: Canvas,
        w: Float,
        h: Float,
        contentColor: Int,
        drawChip: Boolean,
        forceMonochromeIcon: Boolean,
    ) {
        val cy = h / 2f
        if (!isPill) {
            val glyphPx = LockWidgetsGeometry.circleGlyphSizeDp(style.size) * density
            drawGlyph(canvas, w / 2f, cy, glyphPx, contentColor, forceMonochromeIcon)
            return
        }

        val sidePad = LockWidgetsGeometry.PILL_SIDE_PADDING_DP * density
        val gap = LockWidgetsGeometry.PILL_CONTENT_GAP_DP * density
        val chipSize = LockWidgetsGeometry.pillChipSizeDp(style.size) * density
        val glyphPx = LockWidgetsGeometry.pillGlyphSizeDp(style.size) * density
        val rtl = layoutDirection == LAYOUT_DIRECTION_RTL
        val chipCx = if (rtl) w - sidePad - chipSize / 2f else sidePad + chipSize / 2f

        if (drawChip) {
            chipPaint.color = LockWidgetPalette.withAlpha(contentColor, 0.13f)
            canvas.drawCircle(chipCx, cy, chipSize / 2f, chipPaint)
        }
        drawGlyph(canvas, chipCx, cy, glyphPx, contentColor, forceMonochromeIcon)

        val textStart = if (rtl) sidePad else sidePad + chipSize + gap
        val textEnd = if (rtl) w - sidePad - chipSize - gap else w - sidePad
        val avail = (textEnd - textStart).coerceAtLeast(0f)
        if (avail <= 1f) return

        ensureEllipsizedText(avail)
        if (ellipsizedLabel.isEmpty() && ellipsizedState.isEmpty()) return

        labelPaint.color = contentColor
        val labelAscent = labelPaint.ascent()
        val labelDescent = labelPaint.descent()
        val labelHeight = labelDescent - labelAscent

        if (ellipsizedState.isEmpty()) {
            val baseline = cy - (labelAscent + labelDescent) / 2f
            val x = if (rtl) textEnd - labelPaint.measureText(ellipsizedLabel) else textStart
            canvas.drawText(ellipsizedLabel, x, baseline, labelPaint)
            return
        }

        statePaint.color =
            LockWidgetPalette.withAlpha(
                contentColor,
                (Color.alpha(contentColor) / 255f) * 0.84f,
            )
        val stateAscent = statePaint.ascent()
        val stateDescent = statePaint.descent()
        val stateHeight = stateDescent - stateAscent
        val lineGap = 1f * density
        val totalHeight = labelHeight + lineGap + stateHeight
        val topY = cy - totalHeight / 2f

        val labelBaseline = topY - labelAscent
        val stateBaseline = topY + labelHeight + lineGap - stateAscent
        val labelX = if (rtl) textEnd - labelPaint.measureText(ellipsizedLabel) else textStart
        val stateX = if (rtl) textEnd - statePaint.measureText(ellipsizedState) else textStart
        canvas.drawText(ellipsizedLabel, labelX, labelBaseline, labelPaint)
        canvas.drawText(ellipsizedState, stateX, stateBaseline, statePaint)
    }

    private fun drawGlyph(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        sizePx: Float,
        color: Int,
        forceMonochrome: Boolean,
    ) {
        val d = boundIconDrawable
        if (d != null) {
            val half = (sizePx / 2f).roundToInt()
            val ix = cx.roundToInt()
            val iy = cy.roundToInt()
            d.setBounds(ix - half, iy - half, ix + half, iy + half)
            if (spec.preserveIconColor && !forceMonochrome) {
                d.setTintList(null)
            } else {
                d.setTint(color)
            }
            d.alpha = Color.alpha(color)
            d.draw(canvas)
        } else {
            LockWidgetIcons.draw(canvas, spec.iconKey, cx, cy, sizePx, color)
        }
    }

    private fun ensureEllipsizedText(availWidth: Float) {
        if (
            cachedTextAvailWidth == availWidth &&
                cachedTextKeyLabel == spec.label &&
                cachedTextKeyState == spec.stateText
        ) {
            return
        }
        cachedTextAvailWidth = availWidth
        cachedTextKeyLabel = spec.label
        cachedTextKeyState = spec.stateText
        ellipsizedLabel =
            if (spec.label.isEmpty()) {
                ""
            } else {
                TextUtils.ellipsize(spec.label, labelPaint, availWidth, TextUtils.TruncateAt.END)
                    .toString()
            }
        ellipsizedState =
            if (spec.stateText.isEmpty()) {
                ""
            } else {
                TextUtils.ellipsize(
                        spec.stateText,
                        statePaint,
                        availWidth,
                        TextUtils.TruncateAt.END,
                    )
                    .toString()
            }
    }
}
