/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.systemui.lockscreen

import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.util.AttributeSet
import android.view.View
import android.widget.LinearLayout
import com.android.settingslib.Utils
import com.android.systemui.animation.view.LaunchableFAB
import com.android.systemui.animation.view.LaunchableImageView
import com.android.systemui.res.R

data class WidgetTileState(
    val type: String,
    val active: Boolean,
    val iconRes: Int,
    val iconDrawable: Drawable? = null,
    val label: String,
    val stateText: String = "",
    val longClickable: Boolean = false,
)

interface WidgetTileActionHandler {
    fun onTileClick(slotIndex: Int, type: String, view: View)
    fun onTileLongClick(slotIndex: Int, type: String, view: View): Boolean
}

interface WidgetVisualFeedback {
    fun onTileToggled(slotIndex: Int, type: String, newActive: Boolean)
    fun onTileBlocked(slotIndex: Int, type: String)
}

class LockScreenWidgets(context: Context, attrs: AttributeSet) : LinearLayout(context, attrs) {

    private var mainContainer: View? = null
    private var secondaryContainer: View? = null
    private var mainViews: Array<LaunchableFAB?> = emptyArray()
    private var secondaryViews: Array<LaunchableImageView?> = emptyArray()
    private var actionHandler: WidgetTileActionHandler? = null
    private var visualFeedback: WidgetVisualFeedback? = null

    private var lastSettings: LockScreenWidgetsController.SettingsState? = null
    private var lastStates: Map<String, WidgetTileState> = emptyMap()
    private var isDozing = false
    private var isMinMode = false
    private var rootAlpha = 1f
    private var transitionAlpha = 1f
    private var dozeFadeAlpha = 1f
    private var effectiveAlpha = 1f
    private var blurActive = false
    private var onBlurStateChangedListener: ((Boolean, Float) -> Unit)? = null

    fun isInteractiveAlpha(): Boolean = effectiveAlpha >= INTERACTIVE_ALPHA_THRESHOLD

    fun isBlurActive(): Boolean = blurActive

    fun getEffectiveAlpha(): Float = effectiveAlpha

    fun setOnBlurStateChangedListener(listener: ((Boolean, Float) -> Unit)?) {
        onBlurStateChangedListener = listener
        listener?.invoke(blurActive, effectiveAlpha)
    }

    fun setRootAlpha(alpha: Float) {
        val clamped = alpha.coerceIn(0f, 1f)
        if (rootAlpha == clamped) return
        rootAlpha = clamped
        updateEffectiveAlpha()
    }

    fun setTransitionAlpha(alpha: Float) {
        val clamped = alpha.coerceIn(0f, 1f)
        if (transitionAlpha == clamped) return
        transitionAlpha = clamped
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
        onBlurStateChangedListener?.invoke(blurActive, effectiveAlpha)
    }

    private fun updateEffectiveAlpha() {
        val showOnAod = isDozing && !isMinMode && lastSettings?.hideAod == false
        val next =
            if (showOnAod) {
                rootAlpha.coerceIn(0f, 1f)
            } else {
                (rootAlpha * transitionAlpha * dozeFadeAlpha).coerceIn(0f, 1f)
            }
        effectiveAlpha = next
        alpha = next
        onBlurStateChangedListener?.invoke(blurActive, effectiveAlpha)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        rootAlpha = (parent as? View)?.alpha?.coerceIn(0f, 1f) ?: 1f
        updateEffectiveAlpha()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        setBlurActive(false)
    }

    fun setActionHandler(handler: WidgetTileActionHandler?) {
        actionHandler = handler
    }

    fun setVisualFeedback(feedback: WidgetVisualFeedback?) {
        visualFeedback = feedback
    }

    fun notifyTileToggled(slotIndex: Int, type: String, newActive: Boolean) {
        visualFeedback?.onTileToggled(slotIndex, type, newActive)
    }

    fun notifyTileBlocked(slotIndex: Int, type: String) {
        visualFeedback?.onTileBlocked(slotIndex, type)
    }

    override fun onFinishInflate() {
        super.onFinishInflate()
        mainContainer = findViewById(R.id.main_widgets_container)
        secondaryContainer = findViewById(R.id.secondary_widgets_container)
        mainViews =
            arrayOf(
                findViewById(R.id.main_kg_item_placeholder1),
                findViewById(R.id.main_kg_item_placeholder2),
            )
        secondaryViews =
            arrayOf(
                findViewById(R.id.kg_item_placeholder1),
                findViewById(R.id.kg_item_placeholder2),
                findViewById(R.id.kg_item_placeholder3),
                findViewById(R.id.kg_item_placeholder4),
            )
        render()
    }

    fun updateState(
        settings: LockScreenWidgetsController.SettingsState,
        states: Map<String, WidgetTileState>,
        dozing: Boolean,
        minMode: Boolean = false,
    ) {
        lastSettings = settings
        lastStates = states
        isDozing = dozing
        isMinMode = minMode
        updateEffectiveAlpha()
        render()
    }

    fun refreshTheme() {
        render()
    }

    private fun render() {
        val settings = lastSettings
        if (settings == null || !settings.enabled || isMinMode || (isDozing && settings.hideAod)) {
            mainContainer?.visibility = View.GONE
            secondaryContainer?.visibility = View.GONE
            visibility = View.GONE
            return
        }

        val mainSlots = settings.mainSlots
        val secondarySlots = settings.secondarySlots
        val visibleMainCount =
            mainSlots.count { it.isNotEmpty() && it != "none" && lastStates.containsKey(it) }
        val visibleSecondaryCount =
            secondarySlots.count { it.isNotEmpty() && it != "none" && lastStates.containsKey(it) }

        for (i in mainViews.indices) {
            val fab = mainViews[i] ?: continue
            val type = mainSlots.getOrNull(i) ?: "none"
            val tile = lastStates[type]
            if (type.isEmpty() || type == "none" || tile == null) {
                fab.visibility = View.GONE
                fab.setOnClickListener(null)
                fab.setOnLongClickListener(null)
                continue
            }
            fab.visibility = View.VISIBLE
            fab.elevation = 0f
            applyTileLook(null, fab, tile, settings)
            fab.icon = tile.iconDrawable ?: context.getDrawable(tile.iconRes)
            fab.text = if (tile.type == "media") tile.label else tile.stateText.ifEmpty { tile.label }
            fab.setOnClickListener { actionHandler?.onTileClick(i, type, it) }
            fab.setOnLongClickListener {
                if (tile.longClickable) {
                    actionHandler?.onTileLongClick(i, type, it) ?: true
                } else {
                    true
                }
            }
            val lp = fab.layoutParams as? LinearLayout.LayoutParams
            if (lp != null) {
                if (visibleMainCount == 1) {
                    lp.width = context.resources.getDimensionPixelSize(R.dimen.kg_widget_main_width)
                    lp.height =
                        context.resources.getDimensionPixelSize(R.dimen.kg_widget_main_height)
                    lp.weight = 0f
                } else {
                    lp.width = 0
                    lp.weight = 1f
                }
                fab.layoutParams = lp
            }
        }

        for (i in secondaryViews.indices) {
            val iv = secondaryViews[i] ?: continue
            val type = secondarySlots.getOrNull(i) ?: "none"
            val tile = lastStates[type]
            if (type.isEmpty() || type == "none" || tile == null) {
                iv.visibility = View.GONE
                iv.setOnClickListener(null)
                iv.setOnLongClickListener(null)
                continue
            }
            val slotIndex = i + 2
            iv.visibility = View.VISIBLE
            applyTileLook(iv, null, tile, settings)
            if (tile.iconDrawable != null) {
                iv.setImageDrawable(tile.iconDrawable)
            } else {
                iv.setImageResource(tile.iconRes)
            }
            iv.setOnClickListener { actionHandler?.onTileClick(slotIndex, type, it) }
            iv.setOnLongClickListener {
                if (tile.longClickable) {
                    actionHandler?.onTileLongClick(slotIndex, type, it) ?: true
                } else {
                    true
                }
            }
        }

        mainContainer?.visibility = if (visibleMainCount > 0) View.VISIBLE else View.GONE
        secondaryContainer?.visibility = if (visibleSecondaryCount > 0) View.VISIBLE else View.GONE
        visibility =
            if (visibleMainCount > 0 || visibleSecondaryCount > 0) View.VISIBLE else View.GONE
    }

    private fun applyTileLook(
        iv: LaunchableImageView?,
        fab: LaunchableFAB?,
        tile: WidgetTileState,
        settings: LockScreenWidgetsController.SettingsState,
    ) {
        val isSquare = settings.style == 1 || settings.style == 2
        val bgRes =
            if (isDozing) {
                if (isSquare) R.drawable.lockscreen_widget_background_square_aod
                else R.drawable.lockscreen_widget_background_circle_aod
            } else {
                if (isSquare) R.drawable.lockscreen_widget_background_square
                else R.drawable.lockscreen_widget_background_circle
            }
        if (iv != null && iv.getTag(R.id.keyguard_widgets) != bgRes) {
            iv.setBackgroundResource(bgRes)
            iv.setTag(R.id.keyguard_widgets, bgRes)
        }
        if (fab != null && fab.getTag(R.id.keyguard_widgets) != bgRes) {
            fab.background = context.getDrawable(bgRes)
            fab.setTag(R.id.keyguard_widgets, bgRes)
        }
        val preserveIconColor = tile.type == "weather" && tile.iconDrawable != null
        if (isDozing) {
            iv?.backgroundTintList = null
            iv?.imageTintList = if (preserveIconColor) null else ColorStateList.valueOf(Color.WHITE)
            fab?.backgroundTintList = null
            fab?.iconTint = if (preserveIconColor) null else ColorStateList.valueOf(Color.WHITE)
            fab?.setTextColor(Color.WHITE)
            return
        }
        val res = context.resources
        val night =
            (res.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES
        val darkBg = res.getColor(R.color.lockscreen_widget_background_color_dark, context.theme)
        val lightBg = res.getColor(R.color.lockscreen_widget_background_color_light, context.theme)
        val darkActive = res.getColor(R.color.lockscreen_widget_active_color_dark, context.theme)
        val lightActive = res.getColor(R.color.lockscreen_widget_active_color_light, context.theme)
        val bgTint: Int
        val fgTint: Int
        if (settings.style == 2 || settings.style == 3) {
            val alpha = settings.transparency / 100f
            bgTint =
                if (tile.active) Utils.applyAlpha(alpha, darkActive)
                else Utils.applyAlpha(alpha, Color.WHITE)
            fgTint = if (tile.active) darkActive else Color.WHITE
        } else {
            bgTint =
                if (tile.active) (if (night) darkActive else lightActive)
                else (if (night) darkBg else lightBg)
            fgTint =
                if (tile.active) (if (night) darkBg else lightBg)
                else (if (night) lightBg else darkBg)
        }
        iv?.backgroundTintList = ColorStateList.valueOf(bgTint)
        iv?.imageTintList = if (preserveIconColor) null else ColorStateList.valueOf(fgTint)
        fab?.backgroundTintList = ColorStateList.valueOf(bgTint)
        fab?.iconTint = if (preserveIconColor) null else ColorStateList.valueOf(fgTint)
        fab?.setTextColor(fgTint)
    }

    companion object {
        const val INTERACTIVE_ALPHA_THRESHOLD = 0.95f
    }
}
