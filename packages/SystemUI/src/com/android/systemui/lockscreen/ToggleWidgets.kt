/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-FileCopyrightText: 2024 the risingOS Android Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.systemui.lockscreen

import android.content.Intent
import android.media.AudioManager
import android.os.UserManager
import android.provider.Settings
import android.telephony.SubscriptionManager
import android.view.View
import androidx.lifecycle.Observer
import com.android.settingslib.satellite.SatelliteDialogUtils.TYPE_IS_BLUETOOTH
import com.android.settingslib.satellite.SatelliteDialogUtils.mayStartSatelliteWarningDialog
import com.android.systemui.animation.Expandable
import com.android.systemui.bluetooth.ui.viewModel.BluetoothDetailsContentViewModel
import com.android.systemui.flashlight.domain.interactor.FlashlightInteractor
import com.android.systemui.flashlight.shared.model.FlashlightModel
import com.android.systemui.flashlight.ui.dialog.FlashlightDialogDelegate
import com.android.systemui.plugins.ActivityStarter
import com.android.systemui.qs.shared.QSSettingsPackageRepository
import com.android.systemui.qs.tiles.dialog.InternetDialogManager
import com.android.systemui.res.R
import com.android.systemui.rr.lockwidgets.render.LockWidgetSpec
import com.android.systemui.settings.UserTracker
import com.android.systemui.statusbar.connectivity.AccessPointController
import com.android.systemui.statusbar.pipeline.airplane.domain.interactor.AirplaneModeInteractor
import com.android.systemui.statusbar.pipeline.mobile.data.repository.MobileConnectionsRepository
import com.android.systemui.statusbar.pipeline.wifi.data.repository.WifiRepository
import com.android.systemui.statusbar.pipeline.wifi.shared.model.WifiNetworkModel
import com.android.systemui.statusbar.policy.BluetoothController
import com.android.systemui.statusbar.policy.DataSaverController
import com.android.systemui.statusbar.policy.FlashlightController
import com.android.systemui.statusbar.policy.HotspotController
import com.android.systemui.statusbar.policy.domain.interactor.ZenModeInteractor
import com.android.systemui.statusbar.policy.ui.dialog.ModesDialogDelegate
import com.android.systemui.util.RingerModeTracker
import dagger.Lazy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

internal class TorchWidget(
    host: LockWidgetHost,
    private val controller: FlashlightController,
    private val interactor: FlashlightInteractor,
    private val dialog: Lazy<FlashlightDialogDelegate>,
) : LockWidget("torch", host) {

    private var on = false

    override suspend fun listen(): Unit = coroutineScope {
        val listener =
            object : FlashlightController.FlashlightListener {
                override fun onFlashlightChanged(enabled: Boolean) = set(enabled)

                override fun onFlashlightError() = set(false)

                override fun onFlashlightAvailabilityChanged(available: Boolean) =
                    set(controller.isEnabled && available)

                private fun set(enabled: Boolean) {
                    launch {
                        on = enabled
                        changed()
                    }
                }
            }
        controller.addCallback(listener)
        try {
            on = controller.isEnabled && controller.isAvailable
            changed()
            awaitCancellation()
        } finally {
            controller.removeCallback(listener)
        }
    }

    override fun state(size: Int): LockWidgetSpec =
        tile(size, text(R.string.quick_settings_flashlight_label), onOff(on), active = on)

    override fun onClick(part: Int, view: View) {
        on = !on
        changed()
        controller.setFlashlight(on)
        host.toggled(this, on)
    }

    override fun onLongClick(view: View): Boolean {
        if (interactor.state.value !is FlashlightModel.Available.Level) return false
        host.launch { dialog.get().showDialog(Expandable.fromView(view)) }
        return true
    }
}

internal class WifiWidget(
    host: LockWidgetHost,
    private val repository: WifiRepository,
    private val dialog: InternetDialogManager,
    private val access: AccessPointController,
) : LockWidget("wifi", host) {

    private var on = false
    private var ssid: String? = null

    override val unlockHint = R.string.lockscreen_widgets_unlock_wifi

    override suspend fun listen() {
        combine(repository.isWifiEnabled, repository.wifiNetwork) { enabled, network ->
                val name =
                    (network as? WifiNetworkModel.Active)
                        ?.takeIf { enabled && it.hasValidSsid() }
                        ?.ssid
                        ?.removeSurrounding("\"")
                enabled to name
            }
            .distinctUntilChanged()
            .collect { (enabled, name) ->
                on = enabled
                ssid = name
                changed()
            }
    }

    override fun state(size: Int): LockWidgetSpec =
        tile(
            size,
            text(R.string.quick_settings_wifi_label),
            if (on) ssid ?: onOff(true) else onOff(false),
            active = on,
            iconKey = if (on) "wifi" else "wifi_off",
        )

    override fun onClick(part: Int, view: View) =
        host.unlocked(this) {
            val next = !on
            host.background { if (next) repository.enableWifi() else repository.disableWifi() }
            host.toggled(this, next)
        }

    override fun onLongClick(view: View): Boolean {
        host.unlocked(this) { dialog.show(access, view) }
        return true
    }
}

private fun InternetDialogManager.show(access: AccessPointController, view: View) =
    create(
        true,
        access.canConfigMobileData(),
        access.canConfigWifi(),
        Expandable.fromView(view),
    )

internal class MobileDataWidget(
    host: LockWidgetHost,
    private val repository: MobileConnectionsRepository,
    private val airplaneMode: AirplaneModeInteractor,
    private val dialog: InternetDialogManager,
    private val access: AccessPointController,
) : LockWidget("data", host) {

    private data class DataState(
        val subId: Int,
        val on: Boolean,
        val network: String?,
        val airplane: Boolean,
    )

    private var subId = SubscriptionManager.INVALID_SUBSCRIPTION_ID
    private var on = false
    private var airplane = false
    private var network: String? = null

    private val hasSim: Boolean
        get() = SubscriptionManager.isValidSubscriptionId(subId)

    override val unlockHint = R.string.lockscreen_widgets_unlock_data

    override suspend fun listen() {
        val dataFlow =
            repository.defaultDataSubId.flatMapLatest { id ->
                val sub = id ?: SubscriptionManager.INVALID_SUBSCRIPTION_ID
                if (!SubscriptionManager.isValidSubscriptionId(sub)) {
                    flowOf(Triple(sub, false, null))
                } else {
                    val repo = repository.getRepoForSubId(sub)
                    combine(repo.dataEnabled, repo.networkName) { enabled, name ->
                        Triple(sub, enabled, name.name.takeIf { it.isNotBlank() })
                    }
                }
            }
        combine(dataFlow, airplaneMode.isAirplaneMode) { (id, enabled, name), inAirplane ->
                DataState(id, enabled, name, inAirplane)
            }
            .distinctUntilChanged()
            .collect { state ->
                subId = state.subId
                on = state.on
                network = state.network
                airplane = state.airplane
                changed()
            }
    }

    override fun state(size: Int): LockWidgetSpec {
        val available = hasSim && !airplane
        val active = on && available
        return tile(
            size,
            text(R.string.quick_settings_data_label),
            when {
                airplane -> onOff(false)
                !hasSim -> text(R.string.lock_widgets_no_sim)
                on -> network ?: onOff(true)
                else -> onOff(false)
            },
            active = active,
            available = available,
            iconKey = if (active) "data" else "data_off",
        )
    }

    override fun onClick(part: Int, view: View) {
        if (!hasSim || airplane) {
            host.blocked(this)
            return
        }
        host.unlocked(this) {
            val next = !on
            val sub = subId
            host.background { repository.getRepoForSubId(sub).setDataEnabled(next) }
            host.toggled(this, next)
        }
    }

    override fun onLongClick(view: View): Boolean {
        host.unlocked(this) { dialog.show(access, view) }
        return true
    }
}

internal class BluetoothWidget(
    host: LockWidgetHost,
    private val controller: BluetoothController,
    private val details: Lazy<BluetoothDetailsContentViewModel>,
) : LockWidget("bt", host) {

    private var on = false
    private var device: String? = null
    private var job: Job? = null

    override val unlockHint = R.string.lockscreen_widgets_unlock_bt

    override suspend fun listen(): Unit = coroutineScope {
        val callback =
            object : BluetoothController.Callback {
                override fun onBluetoothStateChange(enabled: Boolean) {
                    launch { sync() }
                }

                override fun onBluetoothDevicesChanged() {
                    launch { sync() }
                }
            }
        controller.addCallback(callback)
        try {
            sync()
            awaitCancellation()
        } finally {
            controller.removeCallback(callback)
        }
    }

    private fun sync() {
        on = controller.isBluetoothEnabled
        device = if (on) controller.connectedDeviceName?.takeIf { it.isNotBlank() } else null
        changed()
    }

    override fun state(size: Int): LockWidgetSpec =
        tile(
            size,
            text(R.string.quick_settings_bluetooth_label),
            device ?: onOff(on),
            active = on,
            iconKey = if (on) "bt" else "bt_off",
        )

    override fun onClick(part: Int, view: View) =
        host.unlocked(this) {
            withSatelliteCheck {
                if (!controller.canConfigBluetooth()) {
                    host.open(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
                    return@withSatelliteCheck
                }
                val next = !on
                host.background { controller.setBluetoothEnabled(next) }
                host.toggled(this, next)
            }
        }

    override fun onLongClick(view: View): Boolean {
        host.unlocked(this) {
            withSatelliteCheck { details.get().showDialog(Expandable.fromView(view)) }
        }
        return true
    }

    private fun withSatelliteCheck(action: () -> Unit) {
        if (job?.isCompleted == false) return
        host.launch { job = check(this, action) }
    }

    private fun check(scope: CoroutineScope, action: () -> Unit): Job =
        mayStartSatelliteWarningDialog(context, scope, TYPE_IS_BLUETOOTH) { if (it) action() }
}

internal class RingerWidget(
    id: String,
    host: LockWidgetHost,
    private val tracker: RingerModeTracker,
    private val audio: AudioManager,
    private val hasVibrator: Boolean,
) : LockWidget(id, host) {

    private var mode = AudioManager.RINGER_MODE_NORMAL
    private val silentOnly = id == "silent"

    override suspend fun listen() {
        val observer = Observer<Int> {
            mode = it
            changed()
        }
        val live = tracker.ringerModeInternal
        live.observeForever(observer)
        try {
            awaitCancellation()
        } finally {
            live.removeObserver(observer)
        }
    }

    override fun state(size: Int): LockWidgetSpec {
        val silent = mode == AudioManager.RINGER_MODE_SILENT
        if (silentOnly) {
            return tile(size, text(R.string.lock_widgets_silent), onOff(silent), active = silent)
        }
        return tile(
            size,
            text(R.string.quick_settings_ringer_label),
            text(ringerName(mode)),
            active = !silent,
            iconKey = ringerGlyph(mode),
        )
    }

    override fun onClick(part: Int, view: View) {
        val next =
            when {
                silentOnly ->
                    if (mode == AudioManager.RINGER_MODE_SILENT) AudioManager.RINGER_MODE_NORMAL
                    else AudioManager.RINGER_MODE_SILENT
                mode == AudioManager.RINGER_MODE_NORMAL && hasVibrator ->
                    AudioManager.RINGER_MODE_VIBRATE
                mode == AudioManager.RINGER_MODE_SILENT -> AudioManager.RINGER_MODE_NORMAL
                else -> AudioManager.RINGER_MODE_SILENT
            }
        host.background { audio.ringerModeInternal = next }
        host.toggled(this, silentOnly == (next == AudioManager.RINGER_MODE_SILENT))
    }

    override fun onLongClick(view: View): Boolean {
        host.background { audio.showVolumePanel() }
        return true
    }
}

internal fun ringerName(mode: Int): Int =
    when (mode) {
        AudioManager.RINGER_MODE_VIBRATE -> R.string.qs_sound_tile_vibrate
        AudioManager.RINGER_MODE_SILENT -> R.string.qs_sound_tile_silent
        else -> R.string.qs_sound_tile_ring
    }

internal fun ringerGlyph(mode: Int): String =
    when (mode) {
        AudioManager.RINGER_MODE_VIBRATE -> "vib"
        AudioManager.RINGER_MODE_SILENT -> "mute"
        else -> "bell"
    }

internal fun AudioManager.showVolumePanel() =
    adjustSuggestedStreamVolume(
        AudioManager.ADJUST_SAME,
        AudioManager.USE_DEFAULT_STREAM_TYPE,
        AudioManager.FLAG_SHOW_UI,
    )

internal class HotspotWidget(
    host: LockWidgetHost,
    private val controller: HotspotController,
    private val dataSaver: DataSaverController,
    private val users: UserManager,
    private val userTracker: UserTracker,
    private val starter: ActivityStarter,
) : LockWidget("hotspot", host) {

    private var on = false
    private var saving = false

    override val unlockHint = R.string.lockscreen_widgets_unlock_hotspot

    override suspend fun listen(): Unit = coroutineScope {
        val callback =
            object : HotspotController.Callback {
                override fun onHotspotChanged(enabled: Boolean, numDevices: Int) {
                    launch {
                        on = enabled
                        changed()
                    }
                }

                override fun onHotspotAvailabilityChanged(available: Boolean) {}
            }
        val saver = DataSaverController.Listener { launch { saving = it } }
        controller.addCallback(callback)
        dataSaver.addCallback(saver)
        try {
            on = controller.isHotspotEnabled
            saving = host.io { dataSaver.isDataSaverEnabled }
            changed()
            awaitCancellation()
        } finally {
            controller.removeCallback(callback)
            dataSaver.removeCallback(saver)
        }
    }

    override fun state(size: Int): LockWidgetSpec =
        tile(size, text(R.string.quick_settings_hotspot_label), onOff(on), active = on)

    override fun onClick(part: Int, view: View) = host.unlocked(this) { toggle() }

    private fun toggle() {
        val next = !on
        if (next && saving) {
            host.blocked(this)
            return
        }
        host.launch {
            if (next && !host.io { users.isUserUnlockingOrUnlocked(userTracker.userId) }) {
                starter.postQSRunnableDismissingKeyguard {
                    host.background {
                        if (!dataSaver.isDataSaverEnabled) controller.setHotspotEnabled(true)
                    }
                }
                return@launch
            }
            host.io { controller.setHotspotEnabled(next) }
            host.toggled(this@HotspotWidget, next)
        }
    }

    override fun onLongClick(view: View): Boolean {
        host.unlocked(this) { host.open(Intent(Settings.ACTION_WIFI_TETHER_SETTING)) }
        return true
    }
}

internal class DndWidget(
    host: LockWidgetHost,
    private val zen: ZenModeInteractor,
    private val dialog: Lazy<ModesDialogDelegate>,
    private val settingsPackage: QSSettingsPackageRepository,
) : LockWidget("dnd", host) {

    private var on = false

    override suspend fun listen() {
        zen.dndMode
            .map { it?.isActive == true }
            .distinctUntilChanged()
            .collect {
                on = it
                changed()
            }
    }

    override fun state(size: Int): LockWidgetSpec =
        tile(size, text(R.string.quick_settings_dnd_label), onOff(on), active = on)

    override fun onClick(part: Int, view: View) {
        val mode = zen.dndMode.value ?: return
        host.launch {
            if (mode.isActive) {
                host.io { zen.deactivateMode(mode) }
                host.toggled(this@DndWidget, false)
            } else if (zen.shouldAskForZenDuration(mode)) {
                dialog.get().makeDndDurationDialog().show()
            } else {
                host.io { zen.activateMode(mode) }
                host.toggled(this@DndWidget, true)
            }
        }
    }

    override fun onLongClick(view: View): Boolean {
        val mode = zen.dndMode.value
        host.open(
            if (mode != null) {
                Intent(Settings.ACTION_AUTOMATIC_ZEN_RULE_SETTINGS)
                    .putExtra(Settings.EXTRA_AUTOMATIC_ZEN_RULE_ID, mode.id)
                    .setPackage(settingsPackage.getSettingsPackageName())
            } else {
                Intent(Settings.ACTION_ZEN_MODE_SETTINGS)
            }
        )
        return true
    }
}
