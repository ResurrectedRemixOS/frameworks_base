/*
 * Copyright (C) 2016 The Android Open Source Project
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
package com.android.systemui.statusbar.policy

import android.app.StatusBarManager
import android.content.Context
import android.content.res.Configuration
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.os.UserHandle
import android.provider.Settings
import com.android.systemui.CoreStartable
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.rr.SecureLockscreen
import com.android.systemui.scene.shared.flag.SceneContainerFlag
import com.android.systemui.shade.ShadeDisplayAware
import com.android.systemui.shade.domain.interactor.ShadeModeInteractor
import com.android.systemui.shade.shared.model.ShadeMode
import com.android.systemui.statusbar.CommandQueue
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Controls whether the disable flag [StatusBarManager.DISABLE2_QUICK_SETTINGS] should be set. This
 * would happen when a [RemoteInputView] is active, the device is in landscape and not using split
 * shade.
 */
@SysUISingleton
class RemoteInputQuickSettingsDisabler
@Inject
constructor(
    @ShadeDisplayAware private val context: Context,
    private val commandQueue: CommandQueue,
    private val splitShadeStateController: SplitShadeStateController,
    private val shadeModeInteractor: ShadeModeInteractor,
    configController: ConfigurationController,
    @Background private val backgroundScope: CoroutineScope,
    private val keyguardStateController: KeyguardStateController,
) : ConfigurationController.ConfigurationListener, CoreStartable {

    private var remoteInputActive = false
    private var qsLocked = false
    private var isLandscape: Boolean
    private var shouldUseSplitNotificationShade: Boolean =
        if (SceneContainerFlag.isEnabled) shadeModeInteractor.shadeMode.value is ShadeMode.Split
        else splitShadeStateController.shouldUseSplitNotificationShade(context.resources)

    init {
        isLandscape =
            context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        configController.addCallback(this)
        keyguardStateController.addCallback(
            object : KeyguardStateController.Callback {
                override fun onKeyguardShowingChanged() = updateQsLocked()

                override fun onUnlockedChanged() = updateQsLocked()
            }
        )
        context.contentResolver.registerContentObserver(
            Settings.Secure.getUriFor(SecureLockscreen.QS_DISABLED),
            false,
            object : ContentObserver(Handler(Looper.getMainLooper())) {
                override fun onChange(selfChange: Boolean) = updateQsLocked()
            },
            UserHandle.USER_ALL,
        )
    }

    override fun start() {
        if (SceneContainerFlag.isEnabled) {
            observeSplitShadeState()
        }
    }

    private fun observeSplitShadeState() {
        backgroundScope.launch {
            shadeModeInteractor.shadeMode.collect { shadeMode ->
                shouldUseSplitNotificationShade = shadeMode is ShadeMode.Split
                recomputeDisableFlags()
            }
        }
    }

    fun adjustDisableFlags(state: Int): Int {
        var mutableState = state
        if (remoteInputActive && isLandscape && !shouldUseSplitNotificationShade) {
            mutableState = state or StatusBarManager.DISABLE2_QUICK_SETTINGS
        }
        // QS only, so lockscreen notifications still expand
        qsLocked = isQsLocked()
        if (qsLocked) {
            mutableState = mutableState or StatusBarManager.DISABLE2_QUICK_SETTINGS
        }
        return mutableState
    }

    private fun isQsLocked() =
        !keyguardStateController.isUnlocked &&
            SecureLockscreen.isEnabled(context, SecureLockscreen.QS_DISABLED)

    private fun updateQsLocked() {
        if (isQsLocked() != qsLocked) recomputeDisableFlags()
    }

    fun setRemoteInputActive(active: Boolean) {
        if (remoteInputActive != active) {
            remoteInputActive = active
            recomputeDisableFlags()
        }
    }

    override fun onConfigChanged(newConfig: Configuration) {
        var needToRecompute = false

        val newIsLandscape = newConfig.orientation == Configuration.ORIENTATION_LANDSCAPE
        if (newIsLandscape != isLandscape) {
            isLandscape = newIsLandscape
            needToRecompute = true
        }

        if (!SceneContainerFlag.isEnabled) {
            val newSplitShadeFlag =
                splitShadeStateController.shouldUseSplitNotificationShade(context.resources)
            if (newSplitShadeFlag != shouldUseSplitNotificationShade) {
                shouldUseSplitNotificationShade = newSplitShadeFlag
                needToRecompute = true
            }
        }
        if (needToRecompute) {
            recomputeDisableFlags()
        }
    }

    /**
     * Called in order to trigger a refresh of the disable flags after a relevant configuration
     * change or when a [RemoteInputView] has changed its active state. The method
     * [adjustDisableFlags] will be invoked to modify the disable flags according to
     * [remoteInputActive], [isLandscape] and [shouldUseSplitNotificationShade].
     */
    private fun recomputeDisableFlags() {
        commandQueue.recomputeDisableFlags(context.displayId, true)
    }
}
