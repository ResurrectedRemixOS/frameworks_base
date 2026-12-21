/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.systemui.lockscreen

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.util.AttributeSet
import android.util.SparseArray
import android.view.View
import com.android.internal.util.catalyxx.GlassSettings
import com.android.systemui.animation.LaunchableView
import com.android.systemui.animation.LaunchableViewDelegate
import com.android.systemui.glass.data.repository.GlassRim
import com.android.systemui.res.R
import com.android.systemui.rr.lockwidgets.render.LockWidgetSpec
import com.android.systemui.rr.lockwidgets.render.LockWidgetStyleConfig
import com.android.systemui.rr.lockwidgets.render.LockWidgetTileView
import com.android.systemui.rr.lockwidgets.render.LockWidgetsGeometry
import com.android.systemui.rr.lockwidgets.render.LockWidgetsRowView
import com.android.systemui.rr.lockwidgets.render.TileInteractionListener

data class WidgetTileState(
    val type: String,
    val active: Boolean,
    val iconRes: Int,
    val iconDrawable: Drawable? = null,
    val iconKey: String = type,
    val label: String,
    val stateText: String = "",
    val longClickable: Boolean = false,
)

data class GlassRenderState(
    val material: Int = GlassSettings.DEFAULT_MATERIAL,
    val placeOn: Boolean = false,
    val blurScale: Float = 1f,
    val rim: GlassRim? = null,
    val powerSaveMode: Boolean = false,
    val solidInBatterySaver: Boolean = true,
)

interface WidgetTileActionHandler {
    fun onTileClick(slotIndex: Int, type: String, view: View)
    fun onTileLongClick(slotIndex: Int, type: String, view: View): Boolean
}

interface WidgetVisualFeedback {
    fun onTileToggled(slotIndex: Int, type: String, newActive: Boolean)
    fun onTileBlocked(slotIndex: Int, type: String)
}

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

    private val iconCache = SparseArray<Drawable>()
    private var actionHandler: WidgetTileActionHandler? = null
    private var visualFeedback: WidgetVisualFeedback? = null

    private var lastSettings: LockScreenWidgetsController.SettingsState? = null
    private var lastStates: Map<String, WidgetTileState> = emptyMap()
    private var aodFrozenStates: Map<String, WidgetTileState>? = null
    private var lastGlass: GlassRenderState = GlassRenderState()
    private var shouldBeVisible = false
    private var isDozing = false
    private var isMinMode = false
    private var rootAlpha = 1f
    private var transitionAlpha = 1f
    private var dozeAmount = 0f
    private var dozeFadeAlpha = 1f
    private var effectiveAlpha = 1f
    private var blurActive = false
    private var onBlurStateChangedListener: ((Boolean, Float) -> Unit)? = null
    private var onBurnInVisibilityChangedListener: ((Boolean) -> Unit)? = null

    init {
        setTileInteractionListener(
            object : TileInteractionListener {
                override fun onTileClick(slotIndex: Int, type: String, view: View) {
                    actionHandler?.onTileClick(slotIndex, type, view)
                }

                override fun onTileLongClick(slotIndex: Int, type: String, view: View): Boolean {
                    return actionHandler?.onTileLongClick(slotIndex, type, view) ?: true
                }
            }
        )
    }

    fun isInteractiveAlpha(): Boolean = effectiveAlpha >= INTERACTIVE_ALPHA_THRESHOLD

    fun isBlurActive(): Boolean = blurActive

    fun getEffectiveAlpha(): Float = effectiveAlpha

    fun setOnBlurStateChangedListener(listener: ((Boolean, Float) -> Unit)?) {
        onBlurStateChangedListener = listener
        listener?.invoke(blurActive && !isDozing && !isMinMode, effectiveAlpha)
    }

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

    fun setDozeAmount(amount: Float) {
        val clamped = amount.coerceIn(0f, 1f)
        if (dozeAmount == clamped) return
        dozeAmount = clamped
        updateEffectiveAlpha()
    }

    fun setDozeFadeAlpha(alpha: Float) {
        val clamped = alpha.coerceIn(0f, 1f)
        if (dozeFadeAlpha == clamped) return
        dozeFadeAlpha = clamped
        updateEffectiveAlpha()
    }

    fun setBlurActive(active: Boolean) {
        if (blurActive == active) return
        blurActive = active
        val allowBlur = blurActive && !isDozing && !isMinMode
        setEffectiveBlurAlpha(if (allowBlur) effectiveAlpha else 0f)
        onBlurStateChangedListener?.invoke(allowBlur, effectiveAlpha)
        render()
    }

    private fun updateEffectiveAlpha() {
        val settings = lastSettings
        val showOnAod = settings != null && settings.enabled && !settings.hideAod && !isMinMode
        val next =
            when {
                showOnAod && isDozing -> rootAlpha.coerceIn(0f, 1f)
                showOnAod && dozeAmount > 0f -> {
                    val blendedTransition = transitionAlpha + (1f - transitionAlpha) * dozeAmount
                    (rootAlpha * blendedTransition).coerceIn(0f, 1f)
                }
                else -> (rootAlpha * transitionAlpha * dozeFadeAlpha).coerceIn(0f, 1f)
            }
        effectiveAlpha = next
        alpha = next
        val allowBlur = blurActive && !isDozing && !isMinMode
        setEffectiveBlurAlpha(if (allowBlur) next else 0f)
        onBlurStateChangedListener?.invoke(allowBlur, effectiveAlpha)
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

    fun setActionHandler(handler: WidgetTileActionHandler?) {
        actionHandler = handler
    }

    fun setVisualFeedback(feedback: WidgetVisualFeedback?) {
        visualFeedback = feedback
    }

    fun notifyTileToggled(slotIndex: Int, type: String, newActive: Boolean) {
        animateTileToggle(slotIndex, newActive)
        visualFeedback?.onTileToggled(slotIndex, type, newActive)
    }

    fun notifyTileBlocked(slotIndex: Int, type: String) {
        animateTileBlocked(slotIndex)
        visualFeedback?.onTileBlocked(slotIndex, type)
    }

    fun updateState(
        settings: LockScreenWidgetsController.SettingsState,
        states: Map<String, WidgetTileState>,
        glass: GlassRenderState,
        dozing: Boolean,
        minMode: Boolean = false,
    ) {
        val enteringDoze = dozing && !isDozing
        if (enteringDoze) {
            val source = if (lastStates.isNotEmpty()) lastStates else states
            aodFrozenStates = HashMap(source)
            cancelAnimations()
        } else if (!dozing) {
            aodFrozenStates = null
        }
        lastSettings = settings
        if (!dozing || aodFrozenStates == null) {
            lastStates = states
        }
        lastGlass = glass
        isDozing = dozing
        isMinMode = minMode
        updateEffectiveAlpha()
        render()
    }

    fun refreshTheme() {
        iconCache.clear()
        refreshPalette()
        render()
    }

    private fun resolveDrawable(resId: Int): Drawable? {
        if (resId == 0) return null
        iconCache.get(resId)?.let { return it }
        val loaded = context.getDrawable(resId) ?: return null
        iconCache.put(resId, loaded)
        return loaded
    }

    private fun render() {
        val settings = lastSettings
        if (settings == null || !settings.enabled || isMinMode || (isDozing && settings.hideAod)) {
            shouldBeVisible = false
            cancelAnimations()
            setEffectiveBlurAlpha(0f)
            update(
                emptyList(),
                currentStyle.copy(surfaceBlurEnabled = false, isAodOutline = isDozing),
            )
            visibility = GONE
            return
        }

        val aodOutline = isDozing && !settings.hideAod
        val stateSource = if (aodOutline) (aodFrozenStates ?: lastStates) else lastStates
        val allSlots = settings.allSlots
        val limit = LockWidgetsGeometry.slotCountForLayout(settings.layout)
        val specs = ArrayList<LockWidgetSpec>(MAX_SLOTS)
        var anyVisible = false

        for (i in 0 until MAX_SLOTS) {
            val type = allSlots.getOrNull(i).orEmpty()
            val tile =
                if (i < limit && type.isNotEmpty() && type != "none") stateSource[type] else null
            if (tile == null) {
                specs.add(LockWidgetSpec(slotIndex = i, type = "none", visible = false))
                continue
            }
            anyVisible = true
            specs.add(
                LockWidgetSpec(
                    slotIndex = i,
                    type = tile.type,
                    label = tile.label,
                    stateText = tile.stateText,
                    active = tile.active,
                    icon = tile.iconDrawable ?: resolveDrawable(tile.iconRes),
                    iconKey = tile.iconKey,
                    preserveIconColor =
                        !aodOutline && tile.type == "weather" && tile.iconDrawable != null,
                    longClickable = !aodOutline && tile.longClickable,
                    visible = true,
                )
            )
        }

        if (!anyVisible) {
            shouldBeVisible = false
            cancelAnimations()
            setEffectiveBlurAlpha(0f)
            update(
                specs,
                currentStyle.copy(surfaceBlurEnabled = false, isAodOutline = aodOutline),
            )
            visibility = GONE
            return
        }

        shouldBeVisible = true
        if (visibility != VISIBLE) {
            visibility = VISIBLE
        }

        if (aodOutline) {
            cancelAnimations()
        }

        val glass = lastGlass
        val batteryBlocksGlass = glass.powerSaveMode && glass.solidInBatterySaver
        val surfaceBlur =
            !aodOutline &&
                blurActive &&
                glass.placeOn &&
                glass.material != GlassSettings.MATERIAL_SOLID &&
                !batteryBlocksGlass
        val baseRadius =
            context.resources.getDimensionPixelSize(R.dimen.keyguard_shortcuts_blur_radius)
        val scaledRadius =
            if (surfaceBlur) GlassSettings.scaleBlurRadius(baseRadius, glass.blurScale) else 0
        val glassLook =
            if (surfaceBlur) glass.rim?.look(context, Color.TRANSPARENT) else null

        val styleConfig =
            LockWidgetStyleConfig(
                layout = settings.layout,
                size = settings.size,
                tint = settings.tint,
                opacity = settings.transparency,
                material = glass.material,
                isAodOutline = aodOutline,
                surfaceBlurEnabled = surfaceBlur,
                blurRadiusPx = scaledRadius,
                glassLook = glassLook,
            )

        setEffectiveBlurAlpha(if (surfaceBlur) effectiveAlpha else 0f)
        update(specs, styleConfig)
    }

    companion object {
        const val INTERACTIVE_ALPHA_THRESHOLD = 0.95f
    }
}
