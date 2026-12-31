/*
 * Copyright (C) 2025 the RisingOS Revived Android Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.android.systemui.keyguard.ui.view.layout.sections

import android.content.Context
import android.content.res.Configuration
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.constraintlayout.widget.Barrier
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.constraintlayout.widget.ConstraintSet
import com.android.systemui.keyguard.domain.interactor.KeyguardBlueprintInteractor
import com.android.systemui.keyguard.shared.model.KeyguardSection
import com.android.systemui.keyguard.ui.view.layout.blueprints.transitions.IntraBlueprintTransition
import com.android.systemui.keyguard.ui.viewmodel.DeviceEntryIconViewModel
import com.android.systemui.keyguard.ui.viewmodel.KeyguardClockViewModel
import com.android.systemui.lockscreen.LockScreenWidgets
import com.android.systemui.lockscreen.LockScreenWidgetsController
import com.android.systemui.lockscreen.LockScreenWidgetsLayout
import com.android.systemui.plugins.keyguard.ui.clocks.ClockViewIds
import com.android.systemui.res.R
import com.android.systemui.rr.nowbar.NowBarRepository
import com.android.systemui.shade.domain.interactor.ShadeModeInteractor
import com.android.systemui.shared.R as sharedR
import dagger.Lazy
import javax.inject.Inject
import kotlinx.coroutines.DisposableHandle

class KeyguardWidgetViewSection
@Inject
constructor(
    private val context: Context,
    private val controllerFactory: LockScreenWidgetsController.Factory,
    private val keyguardClockViewModel: KeyguardClockViewModel,
    private val nowBarRepository: NowBarRepository,
    private val deviceEntryIconViewModel: Lazy<DeviceEntryIconViewModel>,
    private val keyguardBlueprintInteractor: Lazy<KeyguardBlueprintInteractor>,
    private val shadeModeInteractor: ShadeModeInteractor,
) : KeyguardSection() {

    private var widgetView: LockScreenWidgets? = null
    private var controller: LockScreenWidgetsController? = null
    private var bindHandle: DisposableHandle? = null

    override fun addViews(constraintLayout: ConstraintLayout) {
        val existing = constraintLayout.findViewById<View?>(R.id.keyguard_widgets)
        if (existing is LockScreenWidgets) {
            widgetView = existing
            existing.setOnBurnInVisibilityChangedListener { visible ->
                syncBurnInLayer(constraintLayout, existing, visible)
            }
            syncBurnInLayer(constraintLayout, existing)
            return
        }
        val view =
            widgetView?.also { (it.parent as? ViewGroup)?.removeView(it) }
                ?: (LayoutInflater.from(context)
                    .inflate(R.layout.keyguard_clock_widgets, constraintLayout, false)
                    as LockScreenWidgets)
                    .apply { id = R.id.keyguard_widgets }
        widgetView = view
        view.setOnBurnInVisibilityChangedListener { visible ->
            syncBurnInLayer(constraintLayout, view, visible)
        }
        constraintLayout.addView(view)
        syncBurnInLayer(constraintLayout, view)
    }

    override fun bindData(constraintLayout: ConstraintLayout) {
        val view =
            (constraintLayout.findViewById<View?>(R.id.keyguard_widgets) as? LockScreenWidgets)
                ?: widgetView
                ?: return
        widgetView = view
        bindHandle?.dispose()
        val ctrl =
            controller
                ?: controllerFactory.create(context).also {
                    it.setOnLayoutChangedListener {
                        keyguardBlueprintInteractor
                            .get()
                            .refreshBlueprint(IntraBlueprintTransition.Type.DefaultTransition)
                    }
                    controller = it
                }
        bindHandle = ctrl.bind(view)
        view.setOnBurnInVisibilityChangedListener { visible ->
            syncBurnInLayer(constraintLayout, view, visible)
        }
        syncBurnInLayer(constraintLayout, view)
    }

    override fun applyConstraints(constraintSet: ConstraintSet) {
        if (widgetView == null) return
        val density = context.resources.displayMetrics.density
        val endTarget =
            if (
                !shadeModeInteractor.isFullWidthShade.value &&
                    constraintSet.getConstraint(R.id.split_shade_guideline) != null
            ) {
                R.id.split_shade_guideline
            } else {
                ConstraintSet.PARENT_ID
            }
        val isCustomClock = LockScreenWidgetsLayout.isCustomClockEnabled(context)
        val placeUnderClock =
            LockScreenWidgetsLayout.isPlacedUnderClock(
                context,
                keyguardClockViewModel.isLargeClockVisible.value,
            )

        constraintSet.apply {
            constrainWidth(R.id.keyguard_widgets, ConstraintSet.MATCH_CONSTRAINT)
            constrainMaxWidth(
                R.id.keyguard_widgets,
                (LockScreenWidgetsLayout.MAX_WIDTH_DP * density).toInt(),
            )
            constrainHeight(R.id.keyguard_widgets, ConstraintSet.WRAP_CONTENT)
            setVisibilityMode(R.id.keyguard_widgets, ConstraintSet.VISIBILITY_MODE_IGNORE)
            connect(
                R.id.keyguard_widgets,
                ConstraintSet.START,
                ConstraintSet.PARENT_ID,
                ConstraintSet.START,
            )
            connect(R.id.keyguard_widgets, ConstraintSet.END, endTarget, ConstraintSet.END)

            if (placeUnderClock) {
                val anchorCandidates =
                    if (isCustomClock) {
                        intArrayOf(
                            R.id.clock_ls,
                            R.id.aod_ls,
                            R.id.keyguard_slice_view,
                            R.id.keyguard_weather,
                            R.id.default_weather_image,
                            R.id.default_weather_text,
                        )
                    } else {
                        intArrayOf(
                            ClockViewIds.LOCKSCREEN_CLOCK_VIEW_SMALL,
                            R.id.lockscreen_clock_view,
                            sharedR.id.bc_smartspace_view,
                            sharedR.id.date_smartspace_view,
                            R.id.aod_ls,
                            R.id.keyguard_slice_view,
                            R.id.keyguard_weather,
                            R.id.default_weather_image,
                            R.id.default_weather_text,
                        )
                    }
                val anchorIds =
                    anchorCandidates
                        .filter {
                            constraintSet.getConstraint(it) != null ||
                                (!isCustomClock && it == ClockViewIds.LOCKSCREEN_CLOCK_VIEW_SMALL)
                        }
                        .toIntArray()
                if (anchorIds.isNotEmpty()) {
                    createBarrier(R.id.rr_widgets_anchor, Barrier.BOTTOM, 0, *anchorIds)
                    clear(R.id.keyguard_widgets, ConstraintSet.BOTTOM)
                    connect(
                        R.id.keyguard_widgets,
                        ConstraintSet.TOP,
                        R.id.rr_widgets_anchor,
                        ConstraintSet.BOTTOM,
                        (LockScreenWidgetsLayout.ROW_CLOCK_GAP_DP * density).toInt(),
                    )
                }
            } else {
                clear(R.id.keyguard_widgets, ConstraintSet.TOP)
                val sensorGapPx = (LockScreenWidgetsLayout.ROW_SENSOR_GAP_DP * density).toInt()
                val nowBarAbove =
                    nowBarRepository.settings.enabled &&
                        nowBarRepository.settings.look.aboveFingerprint &&
                        isUdfpsPlaced()
                if (nowBarAbove) {
                    connect(
                        R.id.keyguard_widgets,
                        ConstraintSet.BOTTOM,
                        R.id.now_bar,
                        ConstraintSet.TOP,
                        (LockScreenWidgetsLayout.ROW_NOWBAR_GAP_DP * density).toInt(),
                    )
                    setGoneMargin(R.id.keyguard_widgets, ConstraintSet.BOTTOM, sensorGapPx)
                } else {
                    connect(
                        R.id.keyguard_widgets,
                        ConstraintSet.BOTTOM,
                        R.id.device_entry_icon_view,
                        ConstraintSet.TOP,
                        sensorGapPx,
                    )
                }
                createBarrier(
                    R.id.nssl_placeholder_barrier_bottom,
                    Barrier.TOP,
                    0,
                    *intArrayOf(
                        R.id.device_entry_icon_view,
                        R.id.ambient_indication_container,
                        R.id.now_bar,
                        R.id.keyguard_widgets,
                    ),
                )
                if (endTarget == ConstraintSet.PARENT_ID) keepIconsAboveWidgets()
            }
        }
    }

    private fun ConstraintSet.keepIconsAboveWidgets() {
        val iconsId = R.id.aod_notification_icon_container
        val icons = getConstraint(iconsId)?.layout ?: return
        createBarrier(
            R.id.rr_widgets_icons_bottom,
            Barrier.BOTTOM,
            icons.topMargin + icons.mHeight,
            AodPromotedNotificationSection.viewId,
        )
        createBarrier(
            R.id.rr_widgets_icons_limit,
            Barrier.TOP,
            0,
            R.id.rr_widgets_icons_bottom,
            R.id.keyguard_widgets,
        )
        clear(iconsId, ConstraintSet.TOP)
        connect(iconsId, ConstraintSet.BOTTOM, R.id.rr_widgets_icons_limit, ConstraintSet.TOP)
        setGoneMargin(iconsId, ConstraintSet.BOTTOM, 0)
    }

    override fun removeViews(constraintLayout: ConstraintLayout) {
        bindHandle?.dispose()
        bindHandle = null
        widgetView?.let { view ->
            view.setOnBurnInVisibilityChangedListener(null)
            syncBurnInLayer(constraintLayout, view, false)
            constraintLayout.removeView(view)
        }
        widgetView = null
        controller = null
    }

    private fun syncBurnInLayer(
        constraintLayout: ConstraintLayout,
        view: LockScreenWidgets,
        visible: Boolean = view.visibility == View.VISIBLE && view.isAttachedToWindow,
    ) {
        val layer =
            keyguardClockViewModel.burnInLayer
                ?: constraintLayout.findViewById(R.id.burn_in_layer)
                ?: return
        if (visible) {
            layer.addView(view)
        } else {
            layer.removeView(view)
            view.translationX = 0f
            view.translationY = 0f
        }
        layer.updatePostLayout(constraintLayout)
    }

    private fun isUdfpsPlaced(): Boolean {
        val viewModel = deviceEntryIconViewModel.get()
        return viewModel.isUdfpsSupported.value &&
            viewModel.udfpsLocation.value != null &&
            context.resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT
    }
}
