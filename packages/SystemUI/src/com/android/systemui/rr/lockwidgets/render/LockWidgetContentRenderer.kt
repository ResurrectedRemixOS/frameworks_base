/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.systemui.rr.lockwidgets.render

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import android.text.TextUtils
import android.util.TypedValue
import com.android.internal.graphics.ColorUtils
import com.android.systemui.rr.lockwidgets.render.LockWidgetPalette.Companion.withAlpha
import com.android.systemui.rr.lockwidgets.render.TileInteractionListener.Companion.PART_BODY
import com.android.systemui.rr.lockwidgets.render.TileInteractionListener.Companion.PART_ICON
import com.android.systemui.rr.lockwidgets.render.TileInteractionListener.Companion.PART_NEXT
import com.android.systemui.rr.lockwidgets.render.TileInteractionListener.Companion.PART_PLAY
import com.android.systemui.rr.lockwidgets.render.TileInteractionListener.Companion.PART_PREVIOUS
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

internal class LockWidgetContentRenderer(context: Context) {

    class Ink {
        var content = Color.WHITE
        var accent = Color.WHITE
        var onAccent = Color.BLACK
        var chips = 1f

        fun set(content: Int, accent: Int, onAccent: Int, chips: Float): Ink {
            this.content = content
            this.accent = accent
            this.onAccent = onAccent
            this.chips = chips
            return this
        }
    }

    private val metrics = context.resources.displayMetrics
    private val d = metrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val faces = HashMap<Int, Typeface>()
    private val rect = RectF()
    private val source = Rect()
    private val path = Path()
    private var scrimHeight = -1f
    private var scrim: LinearGradient? = null

    private lateinit var canvas: Canvas
    private lateinit var spec: LockWidgetSpec
    private lateinit var style: LockWidgetStyleConfig
    private lateinit var ink: Ink
    private var icon: Drawable? = null
    private var w = 0f
    private var h = 0f
    private var rtl = false
    private var k = 1f

    fun draw(
        canvas: Canvas,
        spec: LockWidgetSpec,
        style: LockWidgetStyleConfig,
        w: Float,
        h: Float,
        rtl: Boolean,
        ink: Ink,
        icon: Drawable?,
        level: Float,
    ) {
        this.canvas = canvas
        this.spec = spec
        this.style = style
        this.ink = ink
        this.icon = icon
        this.w = w
        this.h = h
        this.rtl = rtl
        k = LockWidgetsGeometry.pillHeightDp(style.size) / 58f
        when (val content = spec.content) {
            is LockWidgetContent.Ring -> drawRing(content)
            is LockWidgetContent.Stat -> drawStat(content)
            is LockWidgetContent.Headline -> drawHeadline(content)
            is LockWidgetContent.Arc -> drawArc(content)
            is LockWidgetContent.Agenda -> drawAgenda()
            is LockWidgetContent.Devices -> drawDevices(content)
            is LockWidgetContent.Forecast -> drawForecast(content)
            is LockWidgetContent.Slider -> drawSlider(if (level >= 0f) level else content.fraction)
            is LockWidgetContent.Segments -> drawSegments(content)
            is LockWidgetContent.Music -> drawMusic(content)
            LockWidgetContent.Plain -> drawPlain()
        }
        this.icon = null
    }

    fun partAt(
        spec: LockWidgetSpec,
        x: Float,
        y: Float,
        w: Float,
        h: Float,
        rtl: Boolean,
    ): Int {
        val px = if (rtl) w - x else x
        return when (val content = spec.content) {
            is LockWidgetContent.Slider -> if (px < SLIDER_ICON_DP * d) PART_ICON else PART_BODY
            is LockWidgetContent.Segments ->
                (px / (w / content.iconKeys.size)).toInt().coerceIn(content.iconKeys.indices)
            is LockWidgetContent.Music ->
                when (spec.size) {
                    LockWidgetBoard.WIDE -> {
                        val play = w - (13f + 20.5f + 5.6f + 19.5f) * d
                        when {
                            px > play + 22f * d -> if (rtl) PART_PREVIOUS else PART_NEXT
                            px > play - 22f * d -> PART_PLAY
                            px > play - 58f * d -> if (rtl) PART_NEXT else PART_PREVIOUS
                            else -> PART_BODY
                        }
                    }
                    LockWidgetBoard.CARD ->
                        if (px > w - 60f * d && y > h - 60f * d) PART_PLAY else PART_BODY
                    else -> PART_PLAY
                }
            else -> PART_BODY
        }
    }

    private fun drawPlain() {
        if (spec.size == LockWidgetBoard.CIRCLE) {
            if (spec.label.isNotEmpty() && spec.iconKey.isEmpty() && icon == null) {
                centered(spec.label, w / 2f, h / 2f, 13f, 700)
                return
            }
            glyph(w / 2f, h / 2f, LockWidgetsGeometry.circleGlyphSizeDp(style.size) * d)
            return
        }
        val size = LockWidgetsGeometry.pillChipSizeDp(style.size) * d
        val cx = x(PAD_DP * d + size / 2f)
        chip(cx, h / 2f, size)
        glyph(cx, h / 2f, LockWidgetsGeometry.pillGlyphSizeDp(style.size) * d)
        lines(PAD_DP * d + size + GAP_DP * d, trailing())
    }

    private fun drawRing(ring: LockWidgetContent.Ring) {
        when (spec.size) {
            LockWidgetBoard.CIRCLE -> {
                ring(w / 2f, h / 2f, w - 7.4f * d, 3.35f * d, ring.fraction)
                if (ring.center.isNotEmpty()) {
                    centered(ring.center, w / 2f, h / 2f, 12.1f, 700)
                } else {
                    glyph(w / 2f, h / 2f, 17.7f * k * d, 1.6f)
                }
            }
            LockWidgetBoard.CARD -> {
                val pad = CARD_PAD_DP * d
                val size = (if (k < 1f) 47f else 54f * k) * d
                val cx = x(pad + size / 2f)
                ring(cx, pad + size / 2f, size, 5.6f * k * d, ring.fraction)
                glyph(cx, pad + size / 2f, 22.3f * k * d)
                if (ring.side.isNotEmpty()) {
                    val step = 11.6f * 1.35f
                    var y = pad + size / 2f - (ring.side.size - 1) * sp(step) / 2f
                    for (item in ring.side) {
                        single(item, 0f, w - pad, y, 11.6f, 600, 1f, toEnd = true)
                        y += sp(step)
                    }
                }
                footer(ring.value, ring.unit, spec.stateText, 25.1f, 13f)
            }
            else -> {
                val size = 37.2f * k * d
                val cx = x(PAD_DP * d + size / 2f)
                ring(cx, h / 2f, size, 3.7f * k * d, ring.fraction)
                glyph(cx, h / 2f, 15.8f * k * d)
                lines(PAD_DP * d + size + GAP_DP * d, trailing())
            }
        }
    }

    private fun drawStat(stat: LockWidgetContent.Stat) {
        val pad = 13f * d
        val size = 43f * k * d
        val cx = x(pad + size / 2f)
        chip(cx, pad + size / 2f, size)
        glyph(cx, pad + size / 2f, 24f * k * d)
        footer(stat.value, stat.unit, spec.stateText, 25.1f, 13f)
    }

    private fun drawHeadline(headline: LockWidgetContent.Headline) {
        val pad = CARD_PAD_DP * d
        face(35.4f, 700, ink.content)
        text.letterSpacing = -0.03f
        val shown = fit(headline.value, w - 2f * pad - 40f * d)
        val width = text.measureText(shown)
        val top = pad - text.ascent() * 0.86f
        canvas.drawText(shown, if (rtl) w - pad - width else pad, top, text)
        text.letterSpacing = 0f
        val size = 31.6f * k * d
        glyph(x(w - pad - size / 2f), pad + size / 2f, size, 1.6f)
        val state = 11.6f
        val y = h - pad - sp(state) * 0.62f
        single(spec.stateText, pad, w - pad, y, state, 500, SECOND_ALPHA)
        single(spec.label, pad, w - pad, y - sp(16.5f), 13f, 650, 1f)
    }

    private fun drawArc(arc: LockWidgetContent.Arc) {
        val u = k * d / 1.0744f
        val left = PAD_DP * d
        val top = h / 2f - 17f * u
        val r = 22f * u
        val cx = x(left + 26f * u)
        val cy = top + 30f * u
        rect.set(cx - r, cy - r, cx + r, cy + r)
        line.strokeWidth = 3f * u
        line.color = 0x42FFFFFF
        canvas.drawArc(rect, 180f, 180f, false, line)
        val f = arc.fraction.coerceIn(0f, 1f)
        line.color = ink.accent
        if (f > 0f) canvas.drawArc(rect, 180f, 180f * f, false, line)
        val angle = Math.PI * (1f + f)
        fill.color = ink.content
        canvas.drawCircle(
            cx + r * cos(angle).toFloat(),
            cy + r * sin(angle).toFloat(),
            4.5f * u,
            fill,
        )
        lines(left + 52f * u + GAP_DP * d, w - PAD_DP * d)
    }

    private fun drawAgenda() {
        val pad = 16.8f * d
        val bar = 3.7f * d
        val half = 15.8f * k * d
        val left = if (rtl) w - pad - bar else pad
        fill.color = ink.accent
        canvas.drawRoundRect(left, h / 2f - half, left + bar, h / 2f + half, bar / 2f, bar / 2f, fill)
        lines(pad + bar + GAP_DP * d, trailing())
    }

    private fun drawDevices(devices: LockWidgetContent.Devices) {
        val items = devices.items
        if (items.isEmpty()) {
            drawPlain()
            return
        }
        if (spec.size != LockWidgetBoard.WIDE) {
            val item = items.getOrNull(1) ?: items[0]
            val size = 37.2f * k * d
            val cx = x(PAD_DP * d + size / 2f)
            ring(cx, h / 2f, size, 3.7f * k * d, item.fraction)
            symbol(item.iconKey, cx, h / 2f, 16.8f * k * d)
            pair(item.value, item.label, PAD_DP * d + size + GAP_DP * d, w - PAD_DP * d, 14f, 12f)
            return
        }
        val pad = CARD_PAD_DP * d
        val gap = 8.4f * d
        val cell = (w - 2f * pad - (items.size - 1) * gap) / items.size
        val size = 35.4f * k * d
        items.forEachIndexed { i, item ->
            val left = pad + i * (cell + gap)
            val cx = x(left + size / 2f)
            ring(cx, h / 2f, size, 3.35f * k * d, item.fraction)
            symbol(item.iconKey, cx, h / 2f, 16.8f * k * d)
            pair(item.value, item.label, left + size + 7.4f * d, left + cell, 13f, 11.2f)
        }
    }

    private fun drawForecast(forecast: LockWidgetContent.Forecast) {
        val hours = forecast.hours
        if (hours.isEmpty()) {
            drawPlain()
            return
        }
        val pad = 7.4f * d
        val cell = (w - 2f * pad) / hours.size
        val glyph = 16.8f * k * d
        val top = sp(10.7f) * 1.2f
        val bottom = sp(11.6f) * 1.1f
        val gap = 1.9f * d
        val start = h / 2f - (top + glyph + bottom + 2f * gap) / 2f
        hours.forEachIndexed { i, hour ->
            val cx = x(pad + (i + 0.5f) * cell)
            centered(hour.time, cx, start + top / 2f, 10.7f, 550, SECOND_ALPHA)
            symbol(hour.iconKey, cx, start + top + gap + glyph / 2f, glyph)
            centered(hour.value, cx, start + top + 2f * gap + glyph + bottom / 2f, 11.6f, 650)
        }
    }

    private fun drawSlider(level: Float) {
        val f = level.coerceIn(0f, 1f)
        if (spec.size == LockWidgetBoard.WIDE) {
            val edge = max(SLIDER_ICON_DP * d, w * f)
            val r = min(LockWidgetShapes.radiusDp(style.shape, spec.size, w / d, h / d) * d, h / 2f)
            rect.set(if (rtl) w - edge else 0f, 0f, if (rtl) w else edge, h)
            fill.color = ink.accent
            canvas.drawRoundRect(rect, r, r, fill)
            glyph(x(SLIDER_ICON_DP * d / 2f), h / 2f, 21.4f * k * d, color = ink.onAccent)
            twoTone(ink.onAccent) { single(spec.stateText, 0f, w - CARD_PAD_DP * d, h / 2f, 13f, 650, 1f, true, it) }
            return
        }
        val edge = w * f
        rect.set(if (rtl) w - edge else 0f, 0f, if (rtl) w else edge, h)
        fill.color = withAlpha(ink.accent, 0.92f)
        canvas.drawRect(rect, fill)
        val size = LockWidgetsGeometry.pillChipSizeDp(style.size) * d
        val cx = x(PAD_DP * d + size / 2f)
        fill.color = 0x47000000
        canvas.drawCircle(cx, h / 2f, size / 2f, fill)
        glyph(cx, h / 2f, LockWidgetsGeometry.pillGlyphSizeDp(style.size) * d, color = Color.WHITE)
        twoTone(onLevel()) {
            pair(
                spec.label,
                spec.stateText,
                PAD_DP * d + size + GAP_DP * d,
                w - PAD_DP * d,
                14f,
                12f,
                it,
            )
        }
    }

    private inline fun twoTone(over: Int, content: (Int) -> Unit) {
        content(ink.content)
        if (rect.width() <= 0f) return
        val save = canvas.save()
        canvas.clipRect(rect)
        content(over)
        canvas.restoreToCount(save)
    }

    private fun onLevel(): Int {
        val accent = withAlpha(ink.accent, 1f)
        return if (ColorUtils.calculateContrast(Color.WHITE, accent) >= 3.0) Color.WHITE
        else ink.onAccent
    }

    private fun drawSegments(segments: LockWidgetContent.Segments) {
        val pad = 5.6f * d
        val count = segments.iconKeys.size
        val cell = (w - 2f * pad) / count
        val half = min(23.25f * k * d, h / 2f - 4f * d)
        val r = LockWidgetShapes.radiusDp(style.shape, spec.size, w / d, h / d) * d
        for (i in 0 until count) {
            val left = pad + i * cell
            val cx = x(left + cell / 2f)
            val on = i == segments.selected
            if (on) {
                fill.color = ink.accent
                val save = canvas.save()
                canvas.translate(cx - cell / 2f, h / 2f - half)
                LockWidgetShapes.draw(
                    canvas,
                    cell,
                    half * 2f,
                    min(max(r - pad, 0f), half),
                    if (style.shape == LockWidgetsGeometry.SHAPE_CUT) 10f * d else 0f,
                    0f,
                    fill,
                    path,
                )
                canvas.restoreToCount(save)
            }
            val color = if (on) ink.onAccent else ink.content
            symbol(segments.iconKeys[i], cx, h / 2f, 20.5f * k * d, color)
        }
    }

    private fun drawMusic(music: LockWidgetContent.Music) {
        when (spec.size) {
            LockWidgetBoard.WIDE -> {
                val size = 41f * k * d
                val left = 8.4f * d
                val start = if (rtl) w - left - size else left
                val art = music.art
                rect.set(start, h / 2f - size / 2f, start + size, h / 2f + size / 2f)
                val r = 13f * d
                if (art != null) {
                    val save = canvas.save()
                    path.rewind()
                    path.addRoundRect(rect, r, r, Path.Direction.CW)
                    canvas.clipPath(path)
                    crop(art, rect)
                    canvas.restoreToCount(save)
                } else {
                    fill.color = withAlpha(ink.content, CHIP_ALPHA)
                    canvas.drawRoundRect(rect, r, r, fill)
                    symbol("music", rect.centerX(), rect.centerY(), 20.5f * k * d)
                }
                val end = w - 13f * d
                val side = 20.5f * k * d
                val button = 39f * k * d
                val gap = 5.6f * d
                symbol(if (rtl) "prev" else "next", x(end - side / 2f), h / 2f, side)
                val play = end - side - gap - button / 2f
                playButton(x(play), h / 2f, button, music.playing)
                symbol(
                    if (rtl) "next" else "prev",
                    x(play - button / 2f - gap - side / 2f),
                    h / 2f,
                    side,
                )
                lines(left + size + GAP_DP * d, play - button / 2f - gap - side - GAP_DP * d)
            }
            LockWidgetBoard.CARD -> {
                val art = music.art
                val color: Int
                if (art != null) {
                    rect.set(0f, 0f, w, h)
                    crop(art, rect)
                    if (scrimHeight != h) {
                        scrimHeight = h
                        scrim =
                            LinearGradient(
                                0f,
                                0f,
                                0f,
                                h,
                                0x0D14080C,
                                0xC714080C.toInt(),
                                Shader.TileMode.CLAMP,
                            )
                    }
                    fill.shader = scrim
                    canvas.drawRect(0f, 0f, w, h, fill)
                    fill.shader = null
                    color = Color.WHITE
                } else {
                    val size = 43f * k * d
                    val c = 13f * d + size / 2f
                    chip(x(c), c, size)
                    symbol("music", x(c), c, 24f * k * d)
                    color = ink.content
                }
                val pad = CARD_PAD_DP * d
                val button = 39f * k * d
                val cy = h - pad - button / 2f
                playButton(x(w - pad - button / 2f), cy, button, music.playing)
                pair(
                    spec.label,
                    spec.stateText,
                    pad,
                    w - pad - button - 7.4f * d,
                    14f,
                    12f,
                    color,
                    cy,
                )
            }
            else -> drawPlain()
        }
    }

    private fun playButton(cx: Float, cy: Float, size: Float, playing: Boolean) {
        fill.color = Color.WHITE
        canvas.drawCircle(cx, cy, size / 2f, fill)
        symbol(if (playing) "pause" else "play", cx, cy, size * 0.525f, 0xFF1B1517.toInt())
    }

    private fun crop(art: Bitmap, into: RectF) {
        val scale = max(into.width() / art.width, into.height() / art.height)
        val sw = into.width() / scale
        val sh = into.height() / scale
        val left = (art.width - sw) / 2f
        val top = (art.height - sh) / 2f
        source.set(
            left.roundToInt(),
            top.roundToInt(),
            (left + sw).roundToInt(),
            (top + sh).roundToInt(),
        )
        canvas.drawBitmap(art, source, into, bitmapPaint)
    }

    private fun footer(value: String, unit: String, state: String, valueSp: Float, unitSp: Float) {
        val pad = CARD_PAD_DP * d
        val stateY = h - pad - sp(11.6f) * 0.62f
        single(state, pad, w - pad, stateY, 11.6f, 500, SECOND_ALPHA)
        face(unitSp, 600, ink.content, SECOND_ALPHA)
        val unitW = if (unit.isEmpty()) 0f else text.measureText(unit)
        val base = stateY - sp(11.6f) * 0.62f - 5.6f * d
        face(valueSp * min(k, 1f), 700, ink.content)
        text.letterSpacing = -0.03f
        val shown = fit(value, w - 2f * pad - unitW)
        val valueW = text.measureText(shown)
        val left = if (rtl) w - pad - valueW - unitW else pad
        val unitFirst = TextDirectionHeuristics.ANYRTL_LTR.isRtl(unit, 0, unit.length)
        canvas.drawText(shown, if (unitFirst) left + unitW else left, base, text)
        text.letterSpacing = 0f
        if (unitW > 0f) {
            face(unitSp, 600, ink.content, SECOND_ALPHA)
            canvas.drawText(unit, if (unitFirst) left else left + valueW, base, text)
        }
    }

    private fun trailing(): Float {
        val end = w - PAD_DP * d
        if (spec.trailing.isEmpty() || spec.size != LockWidgetBoard.WIDE) return end
        val right = w - 16.8f * d
        face(11.6f, 650, ink.content)
        val width = text.measureText(spec.trailing)
        single(spec.trailing, 0f, right, h / 2f, 11.6f, 650, 1f, toEnd = true)
        return right - width - GAP_DP * d
    }

    private fun lines(start: Float, end: Float) =
        pair(spec.label, spec.stateText, start, end, LABEL_SP, STATE_SP)

    private fun pair(
        first: String,
        second: String,
        start: Float,
        end: Float,
        firstSp: Float,
        secondSp: Float,
        color: Int = ink.content,
        cy: Float = h / 2f,
    ) {
        if (second.isEmpty()) {
            single(first, start, end, cy, firstSp, 650, 1f, color = color)
            return
        }
        val top = sp(firstSp) * 1.2f
        val bottom = sp(secondSp) * 1.25f
        val y = cy - (top + bottom) / 2f
        single(first, start, end, y + top / 2f, firstSp, 650, 1f, color = color)
        single(second, start, end, y + top + bottom / 2f, secondSp, 500, SECOND_ALPHA, color = color)
    }

    private fun single(
        value: String,
        start: Float,
        end: Float,
        cy: Float,
        size: Float,
        weight: Int,
        alpha: Float,
        toEnd: Boolean = false,
        color: Int = ink.content,
    ) {
        if (value.isEmpty() || end - start <= d) return
        face(size, weight, color, alpha)
        val shown = fit(value, end - start)
        val width = text.measureText(shown)
        val left =
            when {
                toEnd && rtl -> w - end
                toEnd -> end - width
                rtl -> w - start - width
                else -> start
            }
        canvas.drawText(shown, left, cy - (text.ascent() + text.descent()) / 2f, text)
    }

    private fun centered(
        value: String,
        cx: Float,
        cy: Float,
        size: Float,
        weight: Int,
        alpha: Float = 1f,
    ) {
        face(size, weight, ink.content, alpha)
        val width = text.measureText(value)
        canvas.drawText(value, cx - width / 2f, cy - (text.ascent() + text.descent()) / 2f, text)
    }

    private fun ring(cx: Float, cy: Float, size: Float, stroke: Float, fraction: Float) {
        val r = (size - stroke) / 2f
        line.strokeWidth = stroke
        line.color = 0x2EFFFFFF
        canvas.drawCircle(cx, cy, r, line)
        val f = fraction.coerceIn(0f, 1f)
        if (f <= 0f) return
        line.color = ink.accent
        rect.set(cx - r, cy - r, cx + r, cy + r)
        canvas.drawArc(rect, -90f, 360f * f, false, line)
    }

    private fun chip(cx: Float, cy: Float, size: Float) {
        if (ink.chips <= 0f) return
        fill.color =
            withAlpha(ink.content, CHIP_ALPHA * ink.chips * Color.alpha(ink.content) / 255f)
        canvas.drawCircle(cx, cy, size / 2f, fill)
    }

    private fun glyph(
        cx: Float,
        cy: Float,
        size: Float,
        stroke: Float = 0f,
        color: Int = ink.content,
    ) {
        val drawable = icon
        if (drawable == null) {
            LockWidgetIcons.draw(canvas, spec.iconKey, cx, cy, size, color, stroke)
            return
        }
        val half = (if (spec.preserveIconColor) size * 0.68f else size / 2f).roundToInt()
        val ix = cx.roundToInt()
        val iy = cy.roundToInt()
        drawable.setBounds(ix - half, iy - half, ix + half, iy + half)
        if (spec.preserveIconColor) drawable.setTintList(null) else drawable.setTint(color)
        drawable.alpha = Color.alpha(color)
        drawable.draw(canvas)
    }

    private fun symbol(
        key: String,
        cx: Float,
        cy: Float,
        size: Float,
        color: Int = ink.content,
    ) = LockWidgetIcons.draw(canvas, key, cx, cy, size, color)

    private fun x(value: Float): Float = if (rtl) w - value else value

    private fun sp(value: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, value, metrics)

    private fun face(size: Float, weight: Int, color: Int, alpha: Float = 1f) {
        text.typeface =
            faces.getOrPut(weight) { Typeface.create(Typeface.DEFAULT, weight, false) }
        text.textSize = sp(size)
        text.color = withAlpha(color, Color.alpha(color) / 255f * alpha)
    }

    private fun fit(value: String, width: Float): String {
        if (text.measureText(value) <= width + 0.5f) return value
        return TextUtils.ellipsize(value, text, abs(width), TextUtils.TruncateAt.END).toString()
    }

    companion object {
        const val PAD_DP = 10f
        private const val GAP_DP = 8f
        private const val CARD_PAD_DP = 12.1f
        private const val SLIDER_ICON_DP = 57.7f
        private const val LABEL_SP = 14f
        private const val STATE_SP = 12f
        private const val SECOND_ALPHA = 0.86f
        private const val CHIP_ALPHA = 0.13f
    }
}
