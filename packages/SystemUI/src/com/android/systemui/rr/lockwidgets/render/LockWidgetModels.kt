/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.systemui.rr.lockwidgets.render

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.view.View
import com.android.internal.util.catalyxx.GlassLook
import com.android.internal.util.catalyxx.GlassSettings
import kotlin.math.roundToInt

sealed interface LockWidgetContent {
    data object Plain : LockWidgetContent

    data class Ring(
        val fraction: Float,
        val center: String = "",
        val value: String = "",
        val unit: String = "",
        val side: List<String> = emptyList(),
    ) : LockWidgetContent

    data class Stat(val value: String, val unit: String = "") : LockWidgetContent

    data class Headline(val value: String) : LockWidgetContent

    data class Arc(val fraction: Float) : LockWidgetContent

    data object Agenda : LockWidgetContent

    data class Device(
        val iconKey: String,
        val fraction: Float,
        val value: String,
        val label: String,
    )

    data class Devices(val items: List<Device>) : LockWidgetContent

    data class Hour(val time: String, val iconKey: String, val value: String)

    data class Forecast(val hours: List<Hour>) : LockWidgetContent

    data class Slider(val fraction: Float) : LockWidgetContent

    data class Segments(val iconKeys: List<String>, val labels: List<String>, val selected: Int) :
        LockWidgetContent

    data class Music(
        val art: Bitmap?,
        val playing: Boolean,
        val labels: List<String> = emptyList(),
    ) : LockWidgetContent
}

data class LockWidgetSpec(
    val slotIndex: Int,
    val type: String,
    val key: String = type,
    val page: Int = 0,
    val size: Int = LockWidgetBoard.PILL,
    val label: String = "",
    val stateText: String = "",
    val trailing: String = "",
    val active: Boolean = false,
    val available: Boolean = true,
    val icon: Drawable? = null,
    val iconKey: String = type,
    val preserveIconColor: Boolean = false,
    val info: Boolean = false,
    val content: LockWidgetContent = LockWidgetContent.Plain,
    val visible: Boolean = type.isNotEmpty() && type != "none",
)

data class LockWidgetStyleConfig(
    val size: Int = LockWidgetsGeometry.SIZE_M,
    val shape: Int = LockWidgetsGeometry.SHAPE_PILL,
    val tint: Int = LockWidgetsGeometry.TINT_MONET,
    val opacity: Int = 60,
    val material: Int = GlassSettings.MATERIAL_FROSTED,
    val isAodOutline: Boolean = false,
    val surfaceBlurEnabled: Boolean = false,
    val blurRadiusPx: Int = 0,
    val glassLook: GlassLook? = null,
    val previewGlassFallback: Boolean = false,
) {
    val effectiveMaterial: Int
        get() =
            when {
                isAodOutline -> GlassSettings.MATERIAL_SOLID
                material == GlassSettings.MATERIAL_SOLID -> GlassSettings.MATERIAL_SOLID
                surfaceBlurEnabled || previewGlassFallback -> material
                else -> GlassSettings.MATERIAL_SOLID
            }
}

interface TileInteractionListener {
    fun onTileClick(spec: LockWidgetSpec, part: Int, view: View)

    fun onTileLongClick(spec: LockWidgetSpec, view: View): Boolean = false

    fun onTileLevel(spec: LockWidgetSpec, level: Float, done: Boolean) {}

    companion object {
        const val PART_BODY = 0
        const val PART_ICON = 1
        const val PART_PREVIOUS = 1
        const val PART_PLAY = 2
        const val PART_NEXT = 3
    }
}

data class LockWidgetPalette(
    val activeFill: Int,
    val activeContent: Int,
    val inactiveContent: Int,
    val glassBody: Int,
    val solidBody: Int,
    val rippleColor: Int,
) {
    companion object {
        const val AOD_CONTENT = 0xFFE6DDDF.toInt()
        const val AOD_ACCENT = 0x9EFFFFFF.toInt()
        const val AOD_STROKE = 0x4DFFFFFF

        private const val NEUTRAL_ACTIVE_FILL = 0xFFF6F1F2.toInt()
        private const val NEUTRAL_ACTIVE_CONTENT = 0xFF1B1517.toInt()
        private const val NEUTRAL_GLASS_BODY = 0xFF242225.toInt()
        private const val NEUTRAL_SOLID_BODY = 0xFF2B292C.toInt()

        @JvmStatic
        fun resolve(context: Context, tint: Int): LockWidgetPalette {
            if (tint == LockWidgetsGeometry.TINT_NEUTRAL) {
                return LockWidgetPalette(
                    activeFill = NEUTRAL_ACTIVE_FILL,
                    activeContent = NEUTRAL_ACTIVE_CONTENT,
                    inactiveContent = Color.WHITE,
                    glassBody = NEUTRAL_GLASS_BODY,
                    solidBody = NEUTRAL_SOLID_BODY,
                    rippleColor = 0x33FFFFFF,
                )
            }
            val vividAccent = context.getColor(android.R.color.system_accent1_300)
            val darkAccentInk = context.getColor(android.R.color.system_accent1_900)
            val pastelAccent = context.getColor(android.R.color.system_accent1_100)
            val neutral900 = context.getColor(android.R.color.system_neutral1_900)
            val accent800 = context.getColor(android.R.color.system_accent1_800)
            val accent2800 = context.getColor(android.R.color.system_accent2_800)
            return LockWidgetPalette(
                activeFill = vividAccent,
                activeContent = darkAccentInk,
                inactiveContent = pastelAccent,
                glassBody = blendRgb(neutral900, accent800, 0.32f),
                solidBody = blendRgb(neutral900, accent2800, 0.28f),
                rippleColor = withAlpha(pastelAccent, 0.24f),
            )
        }

        @JvmStatic
        fun withAlpha(color: Int, alphaFraction: Float): Int {
            val a = (alphaFraction.coerceIn(0f, 1f) * 255f).roundToInt()
            return (a shl 24) or (color and 0x00FFFFFF)
        }

        @JvmStatic
        fun blendRgb(c1: Int, c2: Int, ratio: Float): Int {
            val t = ratio.coerceIn(0f, 1f)
            val inv = 1f - t
            val r = (Color.red(c1) * inv + Color.red(c2) * t).roundToInt()
            val g = (Color.green(c1) * inv + Color.green(c2) * t).roundToInt()
            val b = (Color.blue(c1) * inv + Color.blue(c2) * t).roundToInt()
            return Color.rgb(r, g, b)
        }

        @JvmStatic
        fun blendArgb(c1: Int, c2: Int, ratio: Float): Int {
            val t = ratio.coerceIn(0f, 1f)
            val inv = 1f - t
            val a = (Color.alpha(c1) * inv + Color.alpha(c2) * t).roundToInt()
            val r = (Color.red(c1) * inv + Color.red(c2) * t).roundToInt()
            val g = (Color.green(c1) * inv + Color.green(c2) * t).roundToInt()
            val b = (Color.blue(c1) * inv + Color.blue(c2) * t).roundToInt()
            return Color.argb(a, r, g, b)
        }
    }
}
