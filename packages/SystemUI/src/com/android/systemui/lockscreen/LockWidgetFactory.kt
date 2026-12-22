/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.systemui.lockscreen

import android.app.usage.UsageStatsManager
import android.content.Intent
import android.hardware.SensorManager
import android.media.AudioManager
import android.os.UserManager
import android.os.Vibrator
import com.android.systemui.bluetooth.ui.viewModel.BluetoothDetailsContentViewModel
import com.android.systemui.brightness.domain.interactor.BrightnessPolicyEnforcementInteractor
import com.android.systemui.brightness.domain.interactor.ScreenBrightnessInteractor
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.flashlight.domain.interactor.FlashlightInteractor
import com.android.systemui.flashlight.ui.dialog.FlashlightDialogDelegate
import com.android.systemui.keyguard.data.quickaffordance.HomeControlsKeyguardQuickAffordanceConfig
import com.android.systemui.keyguard.data.quickaffordance.NewNoteQuickAffordanceConfig
import com.android.systemui.keyguard.data.quickaffordance.SoundRecorderQuickAffordanceConfig
import com.android.systemui.keyguard.data.quickaffordance.VideoCameraQuickAffordanceConfig
import com.android.systemui.media.dialog.MediaOutputDialogManager
import com.android.systemui.plugins.ActivityStarter
import com.android.systemui.qs.pipeline.domain.interactor.CurrentTilesInteractor
import com.android.systemui.qs.shared.QSSettingsPackageRepository
import com.android.systemui.qs.tiles.dialog.InternetDialogManager
import com.android.systemui.res.R
import com.android.systemui.rr.lockwidgets.render.LockWidgetBoard
import com.android.systemui.settings.UserTracker
import com.android.systemui.statusbar.NotificationLockscreenUserManager
import com.android.systemui.statusbar.connectivity.AccessPointController
import com.android.systemui.statusbar.pipeline.airplane.domain.interactor.AirplaneModeInteractor
import com.android.systemui.statusbar.pipeline.mobile.data.repository.MobileConnectionsRepository
import com.android.systemui.statusbar.pipeline.wifi.data.repository.WifiRepository
import com.android.systemui.statusbar.policy.BatteryController
import com.android.systemui.statusbar.policy.BluetoothController
import com.android.systemui.statusbar.policy.DataSaverController
import com.android.systemui.statusbar.policy.FlashlightController
import com.android.systemui.statusbar.policy.HotspotController
import com.android.systemui.statusbar.policy.NextAlarmController
import com.android.systemui.statusbar.policy.domain.interactor.ZenModeInteractor
import com.android.systemui.statusbar.policy.ui.dialog.ModesDialogDelegate
import com.android.systemui.util.RingerModeTracker
import dagger.Lazy
import javax.inject.Inject

@SysUISingleton
class LockWidgetFactory
@Inject
constructor(
    private val accessPoints: AccessPointController,
    private val activityStarter: ActivityStarter,
    private val airplaneMode: Lazy<AirplaneModeInteractor>,
    private val alarms: Lazy<NextAlarmController>,
    private val audio: AudioManager,
    private val battery: Lazy<BatteryController>,
    private val bluetooth: BluetoothController,
    private val bluetoothDetails: Lazy<BluetoothDetailsContentViewModel>,
    private val brightness: Lazy<ScreenBrightnessInteractor>,
    private val brightnessPolicy: Lazy<BrightnessPolicyEnforcementInteractor>,
    private val dataSaver: Lazy<DataSaverController>,
    private val flashlight: FlashlightController,
    private val flashlightDialog: Lazy<FlashlightDialogDelegate>,
    private val flashlightInteractor: Lazy<FlashlightInteractor>,
    private val homeControls: Lazy<HomeControlsKeyguardQuickAffordanceConfig>,
    private val hotspot: Lazy<HotspotController>,
    private val internetDialog: Lazy<InternetDialogManager>,
    private val launchers: Lazy<ActivityLauncherUtils>,
    private val mediaOutput: Lazy<MediaOutputDialogManager>,
    private val mobile: Lazy<MobileConnectionsRepository>,
    private val newNote: Lazy<NewNoteQuickAffordanceConfig>,
    private val privacy: Lazy<NotificationLockscreenUserManager>,
    private val recorder: Lazy<SoundRecorderQuickAffordanceConfig>,
    private val ringer: RingerModeTracker,
    private val sensors: Lazy<SensorManager>,
    private val settingsPackage: QSSettingsPackageRepository,
    private val tiles: Lazy<CurrentTilesInteractor>,
    private val usage: Lazy<UsageStatsManager>,
    private val userManager: UserManager,
    private val userTracker: UserTracker,
    private val vibrator: Vibrator?,
    private val videoCamera: Lazy<VideoCameraQuickAffordanceConfig>,
    private val wifi: Lazy<WifiRepository>,
    private val zen: Lazy<ZenModeInteractor>,
    private val zenDialog: Lazy<ModesDialogDelegate>,
) {

    internal fun create(id: String, host: LockWidgetHost): LockWidget? =
        when (id) {
            "torch" -> TorchWidget(host, flashlight, flashlightInteractor.get(), flashlightDialog)
            "wifi" -> WifiWidget(host, wifi.get(), internetDialog.get(), accessPoints)
            "data" ->
                MobileDataWidget(
                    host,
                    mobile.get(),
                    airplaneMode.get(),
                    internetDialog.get(),
                    accessPoints,
                )
            "bt" -> BluetoothWidget(host, bluetooth, bluetoothDetails)
            "ringer",
            "silent" -> RingerWidget(id, host, ringer, audio, vibrator?.hasVibrator() == true)
            "hotspot" ->
                HotspotWidget(
                    host,
                    hotspot.get(),
                    dataSaver.get(),
                    userManager,
                    userTracker,
                    activityStarter,
                )
            "dnd" -> DndWidget(host, zen.get(), zenDialog, settingsPackage)
            "media" -> MediaWidget(host, mediaOutput.get())
            "sound" -> SoundWidget(host, ringer, audio, vibrator?.hasVibrator() == true)
            "brightness" -> BrightnessWidget(host, brightness.get(), brightnessPolicy.get())
            "volume" -> VolumeWidget(host, audio)
            "torchlevel" -> TorchLevelWidget(host, flashlightInteractor.get(), flashlight)
            "battery" -> BatteryWidget(host, battery.get())
            "devices" -> DevicesWidget(host, bluetooth)
            "alarm" -> AlarmWidget(host, alarms.get())
            "weather",
            "sunset" -> WeatherWidget(id, host)
            "event" -> EventWidget(host, userTracker, privacy.get())
            "steps" -> StepsWidget(host, sensors.get())
            "datause" -> DataUseWidget(host)
            "screentime" -> ScreenTimeWidget(host, usage.get(), userTracker)
            "world" -> WorldClockWidget(host)
            "countdown" -> CountdownWidget(host)
            "timer" ->
                ToolWidget(id, host, R.string.clock_timer) { launchers.get().launchTimer() }
            "calculator" ->
                ToolWidget(id, host, R.string.calculator) { launchers.get().launchCalculator() }
            "wallet" ->
                ToolWidget(id, host, R.string.wallet_title) { launchers.get().launchWalletApp(it) }
            "qrscanner" ->
                ToolWidget(id, host, R.string.qr_code_scanner_title) {
                    launchers.get().launchQrScanner()
                }
            "tool/home" ->
                ToolWidget(id, host, R.string.lock_widgets_home, host.trigger(homeControls))
            "tool/video" ->
                ToolWidget(id, host, R.string.lock_widgets_video, host.trigger(videoCamera))
            "tool/recorder" ->
                ToolWidget(id, host, R.string.lock_widgets_recorder, host.trigger(recorder))
            "tool/notes" -> ToolWidget(id, host, R.string.lock_widgets_notes, host.trigger(newNote))
            "tool/songs" ->
                ToolWidget(id, host, R.string.lock_widgets_songs) {
                    host.open(settingsPage(ACTION_NOW_PLAYING))
                }
            else ->
                when {
                    id.startsWith(LockWidgetBoard.QS_PREFIX) ->
                        QsTileWidget(id, host, tiles.get(), userTracker)
                    id.startsWith(LockWidgetBoard.APP_PREFIX) -> AppWidget(id, host, userTracker)
                    id.startsWith(LockWidgetBoard.SHORTCUT_PREFIX) ->
                        ShortcutWidget(id, host, userTracker)
                    else -> null
                }
        }

    internal fun settingsPage(action: String): Intent =
        Intent(action).setPackage(settingsPackage.getSettingsPackageName())

    internal companion object {
        const val ACTION_LOCK_WIDGETS = "com.resurrection.settings.LOCK_WIDGETS"
        const val ACTION_NOW_PLAYING = "com.resurrection.settings.NOW_PLAYING"
    }
}
