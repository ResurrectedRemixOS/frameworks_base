/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.systemui.rr.island

import android.content.Context
import android.graphics.Color
import com.android.internal.graphics.drawable.BackgroundBlurDrawable
import com.android.internal.util.catalyxx.GlassLook
import com.android.internal.util.catalyxx.GlassSettings
import com.android.systemui.rr.island.render.IslandTint
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * RR Island on Liquid Glass: real blur behind the pill, the bubble and the card while the
 * surface theme is Liquid Glass, glass is on for it (Remixer › Theme › Liquid Glass › Island)
 * and the system can blur. Halo and Neon keep their own crisp colored rims over frosted blur;
 * the Glass look uses Liquid Glass's curved refracting rim.
 */
class IslandGlass(private val context: Context) {
    /** The system blurs windows now; WindowManager says when that changes. */
    var blurEnabled = false

    /** Real glass sits behind the island. */
    var live = false
        private set

    /** The glass has a curved, lit rim of its own (Liquid), so the island draws none. */
    var rimmed = false
        private set

    private var pillLook: GlassLook? = null
    private var cardLook: GlassLook? = null
    private var pillBlur = 0
    private var cardBlur = 0

    /**
     * Reads Liquid Glass again for the island's [look], [surface] and [rimStrengthScale].
     * Returns whether anything changed.
     */
    @JvmOverloads
    fun read(
        look: Int,
        surface: Int = IslandSettings.SURFACE_GLASS,
        rimStrengthScale: Float = 1f,
    ): Boolean {
        val resolver = context.contentResolver
        val density = context.resources.displayMetrics.density
        val wantsBlur = surface == IslandSettings.SURFACE_GLASS &&
            look != IslandSettings.LOOK_GHOST
        val on = wantsBlur && blurEnabled &&
            GlassSettings.isOn(resolver, GlassSettings.PLACE_ISLAND)
        val base = if (on) GlassSettings.readableLook(context, GlassSettings.PLACE_ISLAND, 0) else null
        val nowRimmed = base != null && look == IslandSettings.LOOK_GLASS &&
            GlassSettings.style(resolver) != GlassSettings.STYLE_FLAT
        val tint = GlassSettings.getInt(resolver, GlassSettings.TINT, GlassSettings.DEFAULT_TINT)
        val rimBoost = rimStrengthScale.coerceIn(0.4f, 1.6f)
        val pill = base?.let {
            island(
                it,
                if (nowRimmed) PILL_LIQUID else PILL_FROSTED,
                tint,
                rimmed = nowRimmed,
                rim = if (nowRimmed) PILL_RIM_DP * density else MIN_FROSTED_RIM_DP * density,
                rimLight = if (nowRimmed) (it.rimLight * rimBoost).coerceIn(0f, 2f) else 0f,
                shadow = false,
                minSmokeAlpha = PILL_MIN_SMOKE_ALPHA,
            )
        }
        val card = base?.let {
            island(
                it,
                if (nowRimmed) CARD_LIQUID else CARD_FROSTED,
                tint,
                rimmed = nowRimmed,
                rim = if (nowRimmed) it.rimWidth else MIN_FROSTED_RIM_DP * density,
                rimLight = if (nowRimmed) (it.rimLight * rimBoost).coerceIn(0f, 2f) else 0f,
                shadow = true,
                minSmokeAlpha = CARD_MIN_SMOKE_ALPHA,
            )
        }
        val scale = GlassSettings.blurScale(resolver, GlassSettings.PLACE_ISLAND)
        val pb = GlassSettings.scaleBlurRadius((PILL_BLUR_DP * density).roundToInt(), scale)
        val cb = GlassSettings.scaleBlurRadius((CARD_BLUR_DP * density).roundToInt(), scale)
        val nowLive = base != null
        if (nowLive == live && nowRimmed == rimmed && pill == pillLook && card == cardLook &&
            pb == pillBlur && cb == cardBlur) {
            return false
        }
        live = nowLive
        rimmed = nowRimmed
        pillLook = pill
        cardLook = card
        pillBlur = pb
        cardBlur = cb
        return true
    }

    /** Puts the pill's glass on [d], the pill's or the bubble's, in the cover's [tint]. */
    fun dressPill(d: BackgroundBlurDrawable, tint: Int = 0) {
        d.setBlurRadius(pillBlur)
        d.setGlass(tinted(pillLook, tint))
        d.setColor(Color.TRANSPARENT)
        d.setGlassFixedLight(true)
    }

    /**
     * Puts the card's glass on [d], [p] of the way from the pill's (0) to its own (1): the card
     * grows out of the pill and folds back into it, so its rim, shadow, tint and blur go along.
     */
    fun dressCard(d: BackgroundBlurDrawable, p: Float, tint: Int = 0) {
        val k = p.coerceIn(0f, 1f)
        d.setBlurRadius((pillBlur + (cardBlur - pillBlur) * k).roundToInt())
        d.setGlass(tinted(mix(pillLook, cardLook, k), tint))
        d.setColor(Color.TRANSPARENT)
        d.setGlassFixedLight(true)
    }

    /** [look] in the cover's [tint], over dark content and over light. */
    private fun tinted(look: GlassLook?, tint: Int): GlassLook? {
        if (look == null || Color.alpha(tint) == 0) return look
        return GlassLook(look.rimWidth, look.bend, look.frost, look.rimLight, look.dispersion,
            look.shadow,
            IslandTint.over(look.tintOverDark, tint, IslandTint.GLASS, IslandTint.GLASS_ALPHA),
            IslandTint.over(look.tintOverLight, tint, IslandTint.SMOKE, IslandTint.SMOKE_ALPHA),
            look.adaptPoint, look.lensEdge)
    }

    private fun mix(a: GlassLook?, b: GlassLook?, k: Float): GlassLook? {
        if (a == null || b == null || k >= 1f) return b
        if (k <= 0f) return a
        fun f(x: Float, y: Float) = x + (y - x) * k
        return GlassLook(
            f(a.rimWidth, b.rimWidth),
            f(a.bend, b.bend),
            f(a.frost, b.frost),
            f(a.rimLight, b.rimLight),
            f(a.dispersion, b.dispersion),
            f(a.shadow, b.shadow),
            blend(a.tintOverDark, b.tintOverDark, k),
            blend(a.tintOverLight, b.tintOverLight, k),
            f(a.adaptPoint, b.adaptPoint),
            if (k < 0.5f) a.lensEdge else b.lensEdge,
        )
    }

    private fun blend(x: Int, y: Int, k: Float): Int {
        fun ch(shift: Int): Int {
            val a = (x ushr shift) and 0xFF
            val b = (y ushr shift) and 0xFF
            return (a + (b - a) * k).roundToInt() shl shift
        }
        return ch(24) or ch(16) or ch(8) or ch(0)
    }

    private fun island(
        look: GlassLook,
        dark: Int,
        tint: Int,
        rimmed: Boolean,
        rim: Float,
        rimLight: Float,
        shadow: Boolean,
        minSmokeAlpha: Int,
    ) = GlassLook(
        // SurfaceFlinger only runs the adaptive-smoke glass shader while rimWidth > 0.
        // Rimless frosted glass keeps a minimal rimWidth with bend/light/dispersion/shadow
        // zeroed so it stays flat while still smoking up over white backgrounds.
        min(look.rimWidth, rim).coerceAtLeast(1f),
        if (rimmed) look.bend else 0f,
        if (rimmed) look.frost else 1f,
        if (rimmed) rimLight else 0f,
        if (rimmed) look.dispersion else 0f,
        if (rimmed && shadow) look.shadow else 0f,
        GlassSettings.tintColor(context, GlassSettings.COLOR_ANDROID, tint, dark),
        ensureSmoke(look.tintOverLight, minSmokeAlpha),
        if (look.adaptPoint > 0f) look.adaptPoint else GlassSettings.DEFAULT_SWITCH_POINT / 100f,
        if (rimmed) look.lensEdge else false,
    )

    private fun ensureSmoke(color: Int, minAlpha: Int): Int {
        val alpha = max(Color.alpha(color), minAlpha)
        return (alpha shl 24) or (color and 0x00FFFFFF)
    }

    companion object {
        private const val PILL_BLUR_DP = 15f
        private const val CARD_BLUR_DP = 24f
        private const val PILL_RIM_DP = 5f
        private const val MIN_FROSTED_RIM_DP = GlassSettings.MIN_RIM_WIDTH.toFloat()

        private const val PILL_MIN_SMOKE_ALPHA = 0xA8
        private const val CARD_MIN_SMOKE_ALPHA = 0xB4

        private const val PILL_LIQUID = 0x52180E12
        private const val PILL_FROSTED = 0x75180E12
        private const val CARD_LIQUID = 0x66180E12
        private const val CARD_FROSTED = 0x80180E12.toInt()
    }
}
