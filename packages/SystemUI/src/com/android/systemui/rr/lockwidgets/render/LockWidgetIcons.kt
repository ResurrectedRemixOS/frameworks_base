/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.systemui.rr.lockwidgets.render

import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable
import kotlin.math.min

object LockWidgetIcons {

    private val strokePaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
    private val fillPaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }
    private val arcRect = RectF()
    private val scratchPath = Path()

    @JvmStatic
    fun defaultLabel(type: String): String =
        when (type) {
            "torch" -> "Torch"
            "wifi" -> "Wi-Fi"
            "data" -> "Mobile data"
            "bt" -> "Bluetooth"
            "ringer" -> "Ringer"
            "hotspot" -> "Hotspot"
            "dnd" -> "DND"
            "calculator" -> "Calculator"
            "timer" -> "Timer"
            "weather" -> "Weather"
            "wallet" -> "Wallet"
            "qrscanner" -> "QR scanner"
            "media" -> "Media"
            else -> "None"
        }

    @JvmStatic
    fun createDrawable(key: String, intrinsicSizePx: Int): Drawable =
        VectorGlyphDrawable(key, intrinsicSizePx)

    @JvmStatic
    fun draw(
        canvas: Canvas,
        key: String,
        cx: Float,
        cy: Float,
        sizePx: Float,
        color: Int,
    ) {
        if (sizePx <= 0f) return
        val save = canvas.save()
        val scale = sizePx / 24f
        canvas.translate(cx - sizePx / 2f, cy - sizePx / 2f)
        canvas.scale(scale, scale)

        strokePaint.color = color
        strokePaint.strokeWidth = 1.8f
        fillPaint.color = color
        scratchPath.rewind()

        when (key) {
            "wifi",
            "wifi_off" -> {
                arcRect.set(-2f, 5.2f, 26f, 33.2f)
                canvas.drawArc(arcRect, 224f, 92f, false, strokePaint)
                arcRect.set(2.6f, 9.8f, 21.4f, 28.6f)
                canvas.drawArc(arcRect, 224f, 92f, false, strokePaint)
                arcRect.set(7.2f, 14.4f, 16.8f, 24f)
                canvas.drawArc(arcRect, 224f, 92f, false, strokePaint)
                canvas.drawCircle(12f, 19f, 1.3f, fillPaint)
                if (key == "wifi_off") {
                    canvas.drawLine(4f, 4f, 20f, 20f, strokePaint)
                }
            }
            "torch" -> {
                scratchPath.moveTo(8f, 3f)
                scratchPath.lineTo(16f, 3f)
                scratchPath.lineTo(16f, 7f)
                scratchPath.lineTo(13.8f, 10.5f)
                scratchPath.lineTo(13.8f, 21f)
                scratchPath.lineTo(10.2f, 21f)
                scratchPath.lineTo(10.2f, 10.5f)
                scratchPath.lineTo(8f, 7f)
                scratchPath.close()
                canvas.drawPath(scratchPath, strokePaint)
                canvas.drawLine(12f, 13.2f, 12f, 15.6f, strokePaint)
            }
            "data",
            "data_off" -> {
                canvas.drawLine(8f, 20f, 8f, 5f, strokePaint)
                scratchPath.moveTo(4.5f, 8.5f)
                scratchPath.lineTo(8f, 5f)
                scratchPath.lineTo(11.5f, 8.5f)
                canvas.drawPath(scratchPath, strokePaint)
                scratchPath.rewind()
                canvas.drawLine(16f, 4f, 16f, 19f, strokePaint)
                scratchPath.moveTo(12.5f, 15.5f)
                scratchPath.lineTo(16f, 19f)
                scratchPath.lineTo(19.5f, 15.5f)
                canvas.drawPath(scratchPath, strokePaint)
                if (key == "data_off") {
                    canvas.drawLine(4f, 4f, 20f, 20f, strokePaint)
                }
            }
            "bt",
            "bt_off" -> {
                scratchPath.moveTo(7f, 7.5f)
                scratchPath.lineTo(17f, 16.5f)
                scratchPath.lineTo(12f, 21f)
                scratchPath.lineTo(12f, 3f)
                scratchPath.lineTo(17f, 7.5f)
                scratchPath.lineTo(7f, 16.5f)
                canvas.drawPath(scratchPath, strokePaint)
                if (key == "bt_off") {
                    canvas.drawLine(4f, 4f, 20f, 20f, strokePaint)
                }
            }
            "ringer",
            "bell" -> {
                scratchPath.moveTo(6f, 16.5f)
                scratchPath.lineTo(6f, 10.5f)
                arcRect.set(6f, 4.5f, 18f, 16.5f)
                scratchPath.arcTo(arcRect, 180f, 180f, false)
                scratchPath.lineTo(18f, 16.5f)
                scratchPath.lineTo(19.5f, 18f)
                scratchPath.lineTo(4.5f, 18f)
                scratchPath.close()
                canvas.drawPath(scratchPath, strokePaint)
                arcRect.set(9.9f, 18.4f, 14.1f, 22.6f)
                canvas.drawArc(arcRect, 0f, 180f, false, strokePaint)
            }
            "belloff" -> {
                canvas.drawLine(4f, 4f, 20f, 20f, strokePaint)
                arcRect.set(6f, 4.5f, 18f, 16.5f)
                canvas.drawArc(arcRect, 220f, 140f, false, strokePaint)
                canvas.drawLine(18f, 10.5f, 18f, 14.8f, strokePaint)
                scratchPath.moveTo(16.4f, 18f)
                scratchPath.lineTo(4.5f, 18f)
                scratchPath.lineTo(6f, 16.5f)
                scratchPath.lineTo(6f, 10.5f)
                canvas.drawPath(scratchPath, strokePaint)
                arcRect.set(9.9f, 18.4f, 14.1f, 22.6f)
                canvas.drawArc(arcRect, 0f, 180f, false, strokePaint)
            }
            "vibrate" -> {
                arcRect.set(8f, 4.5f, 16f, 19.5f)
                canvas.drawRoundRect(arcRect, 2f, 2f, strokePaint)
                canvas.drawLine(4.8f, 9f, 4.8f, 15f, strokePaint)
                canvas.drawLine(19.2f, 9f, 19.2f, 15f, strokePaint)
                canvas.drawLine(2f, 10.8f, 2f, 13.2f, strokePaint)
                canvas.drawLine(22f, 10.8f, 22f, 13.2f, strokePaint)
            }
            "hotspot" -> {
                canvas.drawCircle(12f, 13f, 1.4f, fillPaint)
                arcRect.set(7.2f, 8.2f, 16.8f, 17.8f)
                canvas.drawArc(arcRect, 135f, 270f, false, strokePaint)
                arcRect.set(3.2f, 4.2f, 20.8f, 21.8f)
                canvas.drawArc(arcRect, 135f, 270f, false, strokePaint)
            }
            "dnd" -> {
                canvas.drawCircle(12f, 12f, 8.5f, strokePaint)
                canvas.drawLine(8f, 12f, 16f, 12f, strokePaint)
            }
            "calculator",
            "calc" -> {
                arcRect.set(5f, 3f, 19f, 21f)
                canvas.drawRoundRect(arcRect, 2.5f, 2.5f, strokePaint)
                arcRect.set(8.5f, 7f, 15.5f, 10f)
                canvas.drawRect(arcRect, strokePaint)
                val dotRadius = 1.05f
                canvas.drawCircle(9f, 14f, dotRadius, fillPaint)
                canvas.drawCircle(12f, 14f, dotRadius, fillPaint)
                canvas.drawCircle(15f, 14f, dotRadius, fillPaint)
                canvas.drawCircle(9f, 17.5f, dotRadius, fillPaint)
                canvas.drawCircle(12f, 17.5f, dotRadius, fillPaint)
                canvas.drawCircle(15f, 17.5f, dotRadius, fillPaint)
            }
            "timer" -> {
                canvas.drawCircle(12f, 13.5f, 7.5f, strokePaint)
                canvas.drawLine(9.5f, 3f, 14.5f, 3f, strokePaint)
                scratchPath.moveTo(12f, 9.5f)
                scratchPath.lineTo(12f, 13.5f)
                scratchPath.lineTo(14.5f, 15.5f)
                canvas.drawPath(scratchPath, strokePaint)
            }
            "weather" -> {
                arcRect.set(6f, 5.5f, 12f, 11.5f)
                canvas.drawArc(arcRect, 155f, 215f, false, strokePaint)
                canvas.drawLine(9f, 2.6f, 9f, 3.7f, strokePaint)
                canvas.drawLine(3.9f, 8.5f, 2.8f, 8.5f, strokePaint)
                canvas.drawLine(5.3f, 4.8f, 6.1f, 5.6f, strokePaint)
                canvas.drawLine(12.7f, 4.8f, 11.9f, 5.6f, strokePaint)
                arcRect.set(5.2f, 12.5f, 20.5f, 19.5f)
                canvas.drawRoundRect(arcRect, 3.5f, 3.5f, strokePaint)
            }
            "wallet" -> {
                arcRect.set(4f, 5f, 20f, 19.5f)
                canvas.drawRoundRect(arcRect, 2.5f, 2.5f, strokePaint)
                canvas.drawLine(4f, 10f, 20f, 10f, strokePaint)
                canvas.drawCircle(16f, 14.8f, 1.25f, fillPaint)
            }
            "qrscanner",
            "qr" -> {
                scratchPath.moveTo(4f, 8f)
                scratchPath.lineTo(4f, 5.5f)
                scratchPath.quadTo(4f, 4f, 5.5f, 4f)
                scratchPath.lineTo(8f, 4f)
                scratchPath.moveTo(16f, 4f)
                scratchPath.lineTo(18.5f, 4f)
                scratchPath.quadTo(20f, 4f, 20f, 5.5f)
                scratchPath.lineTo(20f, 8f)
                scratchPath.moveTo(20f, 16f)
                scratchPath.lineTo(20f, 18.5f)
                scratchPath.quadTo(20f, 20f, 18.5f, 20f)
                scratchPath.lineTo(16f, 20f)
                scratchPath.moveTo(8f, 20f)
                scratchPath.lineTo(5.5f, 20f)
                scratchPath.quadTo(4f, 20f, 4f, 18.5f)
                scratchPath.lineTo(4f, 16f)
                canvas.drawPath(scratchPath, strokePaint)
                canvas.drawRect(8.5f, 8.5f, 11.5f, 11.5f, strokePaint)
                canvas.drawRect(12.5f, 12.5f, 15.5f, 15.5f, strokePaint)
            }
            "media",
            "music" -> {
                scratchPath.moveTo(9f, 18f)
                scratchPath.lineTo(9f, 6f)
                scratchPath.lineTo(19f, 4f)
                scratchPath.lineTo(19f, 16f)
                canvas.drawPath(scratchPath, strokePaint)
                canvas.drawCircle(6.5f, 18f, 2.5f, strokePaint)
                canvas.drawCircle(16.5f, 16f, 2.5f, strokePaint)
            }
            "play" -> {
                scratchPath.moveTo(8f, 5.5f)
                scratchPath.lineTo(8f, 18.5f)
                scratchPath.lineTo(18.5f, 12f)
                scratchPath.close()
                canvas.drawPath(scratchPath, fillPaint)
            }
            "pause" -> {
                strokePaint.strokeWidth = 3f
                canvas.drawLine(8.5f, 6f, 8.5f, 18f, strokePaint)
                canvas.drawLine(15.5f, 6f, 15.5f, 18f, strokePaint)
            }
            "plus" -> {
                canvas.drawLine(12f, 5.5f, 12f, 18.5f, strokePaint)
                canvas.drawLine(5.5f, 12f, 18.5f, 12f, strokePaint)
            }
            "finger" -> {
                arcRect.set(8.6f, 8.4f, 15.4f, 15.2f)
                canvas.drawArc(arcRect, 180f, 180f, false, strokePaint)
                canvas.drawLine(8.6f, 11.8f, 8.6f, 18.5f, strokePaint)
                canvas.drawLine(12f, 11.6f, 12f, 19.5f, strokePaint)
                canvas.drawLine(15.4f, 11.8f, 15.4f, 18.2f, strokePaint)
                arcRect.set(5.3f, 5.1f, 18.7f, 18.5f)
                canvas.drawArc(arcRect, 180f, 180f, false, strokePaint)
            }
            else -> {
                canvas.drawCircle(12f, 12f, 8.5f, strokePaint)
                canvas.drawLine(6f, 6f, 18f, 18f, strokePaint)
            }
        }
        canvas.restoreToCount(save)
    }

    private class VectorGlyphDrawable(
        private val key: String,
        private val sizePx: Int,
    ) : Drawable() {
        private var tintList: ColorStateList? = null
        private var alphaValue: Int = 255
        private var customColorFilter: ColorFilter? = null

        override fun getIntrinsicWidth(): Int = sizePx

        override fun getIntrinsicHeight(): Int = sizePx

        override fun draw(canvas: Canvas) {
            val b = bounds
            val s = min(b.width(), b.height()).toFloat()
            if (s <= 0f) return
            val baseColor = tintList?.getColorForState(state, Color.WHITE) ?: Color.WHITE
            val effectiveAlpha = (Color.alpha(baseColor) * alphaValue) / 255
            val color = (effectiveAlpha shl 24) or (baseColor and 0x00FFFFFF)
            draw(canvas, key, b.exactCenterX(), b.exactCenterY(), s, color)
        }

        override fun setAlpha(alpha: Int) {
            alphaValue = alpha.coerceIn(0, 255)
            invalidateSelf()
        }

        override fun setColorFilter(colorFilter: ColorFilter?) {
            customColorFilter = colorFilter
            invalidateSelf()
        }

        override fun setTintList(tint: ColorStateList?) {
            tintList = tint
            invalidateSelf()
        }

        override fun setTint(tintColor: Int) {
            tintList = ColorStateList.valueOf(tintColor)
            invalidateSelf()
        }

        override fun mutate(): Drawable = this

        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }
}
