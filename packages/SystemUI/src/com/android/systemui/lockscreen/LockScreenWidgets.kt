/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-FileCopyrightText: 2024 the risingOS Android Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.systemui.lockscreen

import android.content.Context
import android.graphics.Color
import android.util.AttributeSet
import android.view.View
import com.android.internal.util.catalyxx.GlassSettings
import com.android.systemui.animation.LaunchableView
import com.android.systemui.animation.LaunchableViewDelegate
import com.android.systemui.glass.data.repository.GlassRim
import com.android.systemui.res.R
import com.android.systemui.rr.lockwidgets.render.LockWidgetSpec
import com.android.systemui.rr.lockwidgets.render.LockWidgetStyleConfig
import com.android.systemui.rr.lockwidgets.render.LockWidgetTileView
import com.android.systemui.rr.lockwidgets.render.LockWidgetsRowView

data class GlassRenderState(
    val material: Int = GlassSettings.DEFAULT_MATERIAL,
    val placeOn: Boolean = false,
    val blurScale: Float = 1f,
    val rim: GlassRim? = null,
    val powerSaveMode: Boolean = false,
    val solidInBatterySaver: Boolean = true,
)

private class LaunchableLockWidgetTileView(context: Context) :
    LockWidgetTileView(context), LaunchableView {

    private val delegate =
        LaunchableViewDelegate(
            this,
            superSetVisibility = { super.setVisibility(it) },
        )

    override fun setShouldBlockVisibilityChanges(block: Boolean) {
        delegate.setShouldBlockVisibilityChanges(block)
    }

    override fun setVisibility(visibility: Int) {
        delegate.setVisibility(visibility)
    }
}

class LockScreenWidgets(context: Context, attrs: AttributeSet) :
    LockWidgetsRowView(context, attrs, { LaunchableLockWidgetTileView(it) }) {

    private var settings = LockWidgetSettings()
    private var specs: List<LockWidgetSpec> = emptyList()
    private var glass = GlassRenderState()
    private var shouldBeVisible = false
    private var isDozing = false
    private var isMinMode = false
    private var rootAlpha = 1f
    private var transitionAlpha = 1f
    private var dozeAmount = 0f
    private var effectiveAlpha = 1f
    private var blurActive = false
    private var onBurnInVisibilityChangedListener: ((Boolean) -> Unit)? = null

    init {
        val side =
            (LockScreenWidgetsLayout.ROW_INSET_DP * resources.displayMetrics.density).toInt()
        setPadding(side, 0, side, 0)
    }

    private val showsOnAod: Boolean
        get() =
            settings.enabled &&
                settings.infoOnAod &&
                !isMinMode &&
                specs.any { it.info && it.page == 0 }

    fun isInteractiveAlpha(): Boolean = effectiveAlpha >= INTERACTIVE_ALPHA_THRESHOLD

    fun setOnBurnInVisibilityChangedListener(listener: ((Boolean) -> Unit)?) {
        onBurnInVisibilityChangedListener = listener
    }

    override fun setVisibility(visibility: Int) {
        val resolved = if (!shouldBeVisible && visibility == VISIBLE) GONE else visibility
        val changed = this.visibility != resolved
        super.setVisibility(resolved)
        if (changed) {
            onBurnInVisibilityChangedListener?.invoke(resolved == VISIBLE && isAttachedToWindow)
        }
    }

    fun setRootAlpha(alpha: Float) {
        val clamped = alpha.coerceIn(0f, 1f)
        if (rootAlpha == clamped) return
        rootAlpha = clamped
        updateEffectiveAlpha()
    }

    fun setWidgetsTransitionAlpha(alpha: Float) {
        val clamped = alpha.coerceIn(0f, 1f)
        if (transitionAlpha == clamped) return
        transitionAlpha = clamped
        updateEffectiveAlpha()
    }

    fun setKeyguardDozeAmount(amount: Float) {
        val clamped = amount.coerceIn(0f, 1f)
        if (dozeAmount == clamped) return
        dozeAmount = clamped
        updateEffectiveAlpha()
    }

    fun setBlurActive(active: Boolean) {
        if (blurActive == active) return
        blurActive = active
        updateEffectiveAlpha()
        render()
    }

    private fun updateEffectiveAlpha() {
        val onAod = showsOnAod
        val next =
            when {
                onAod && isDozing -> rootAlpha
                onAod -> rootAlpha * (transitionAlpha + (1f - transitionAlpha) * dozeAmount)
                else -> rootAlpha * transitionAlpha * (1f - dozeAmount)
            }.coerceIn(0f, 1f)
        effectiveAlpha = next
        alpha = next
        setDozeAmount(if (onAod) dozeAmount else 0f)
        setEffectiveBlurAlpha(if (blurActive && !isDozing && !isMinMode) next else 0f)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        rootAlpha = (parent as? View)?.alpha?.coerceIn(0f, 1f) ?: 1f
        updateEffectiveAlpha()
        render()
        onBurnInVisibilityChangedListener?.invoke(visibility == VISIBLE)
    }

    override fun onDetachedFromWindow() {
        cancelAnimations()
        setBlurActive(false)
        setEffectiveBlurAlpha(0f)
        onBurnInVisibilityChangedListener?.invoke(false)
        super.onDetachedFromWindow()
    }

    fun animateToggled(id: String, active: Boolean) = each(id) { it.animateToggle(active) }

    fun animateBlocked(id: String) = each(id) { it.animateBlocked() }

    private fun each(id: String, action: (LockWidgetTileView) -> Unit) {
        for (spec in currentSpecs) if (spec.type == id) tile(spec.key)?.let(action)
    }

    fun updateState(
        settings: LockWidgetSettings,
        specs: List<LockWidgetSpec>,
        glass: GlassRenderState,
        dozing: Boolean,
        minMode: Boolean,
    ) {
        if (dozing && !isDozing) cancelAnimations()
        this.settings = settings
        this.specs = specs
        this.glass = glass
        isDozing = dozing
        isMinMode = minMode
        updateEffectiveAlpha()
        render()
    }

    fun refreshTheme() {
        refreshPalette()
        render()
    }

    private fun render() {
        val aodOutline = isDozing && showsOnAod
        val shown = settings.enabled && !isMinMode && specs.isNotEmpty() && (!isDozing || aodOutline)
        shouldBeVisible = shown
        if (!shown) {
            cancelAnimations()
            setEffectiveBlurAlpha(0f)
            update(
                emptyList(),
                currentStyle.copy(surfaceBlurEnabled = false, isAodOutline = isDozing),
            )
            visibility = GONE
            return
        }
        if (visibility != VISIBLE) visibility = VISIBLE

        val surfaceBlur =
            !aodOutline &&
                blurActive &&
                glass.placeOn &&
                glass.material != GlassSettings.MATERIAL_SOLID &&
                !(glass.powerSaveMode && glass.solidInBatterySaver)
        val radius = resources.getDimensionPixelSize(R.dimen.keyguard_shortcuts_blur_radius)
        setEffectiveBlurAlpha(if (surfaceBlur) effectiveAlpha else 0f)
        update(
            specs,
            LockWidgetStyleConfig(
                size = settings.size,
                shape = settings.shape,
                tint = settings.tint,
                opacity = settings.transparency,
                material = glass.material,
                isAodOutline = aodOutline,
                surfaceBlurEnabled = surfaceBlur,
                blurRadiusPx =
                    if (surfaceBlur) GlassSettings.scaleBlurRadius(radius, glass.blurScale) else 0,
                glassLook = if (surfaceBlur) glass.rim?.look(context, Color.TRANSPARENT) else null,
            ),
        )
    }

    companion object {
        const val INTERACTIVE_ALPHA_THRESHOLD = 0.95f
    }
}
