/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.systemui.lockscreen

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.graphics.drawable.Drawable
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionLegacyHelper
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.os.UserHandle
import android.os.UserManager
import android.os.Vibrator
import android.provider.Settings
import android.telephony.SubscriptionManager
import android.view.KeyEvent
import android.view.View
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.Observer
import androidx.lifecycle.repeatOnLifecycle
import com.android.internal.jank.InteractionJankMonitor
import com.android.internal.util.android.OmniJawsClient
import com.android.internal.util.catalyxx.GlassSettings
import com.android.settingslib.satellite.SatelliteDialogUtils.TYPE_IS_BLUETOOTH
import com.android.settingslib.satellite.SatelliteDialogUtils.mayStartSatelliteWarningDialog
import com.android.systemui.animation.DialogCuj
import com.android.systemui.animation.Expandable
import com.android.systemui.bluetooth.ui.viewModel.BluetoothDetailsContentViewModel
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.dagger.qualifiers.Main
import com.android.systemui.glass.data.repository.GlassRepository
import com.android.systemui.glass.data.repository.GlassRim
import com.android.systemui.keyguard.domain.interactor.KeyguardInteractor
import com.android.systemui.keyguard.domain.interactor.KeyguardTransitionInteractor
import com.android.systemui.keyguard.shared.model.DozeStateModel
import com.android.systemui.keyguard.shared.model.KeyguardState
import com.android.systemui.keyguard.ui.viewmodel.KeyguardQuickAffordancesCombinedViewModel
import com.android.systemui.keyguard.ui.viewmodel.KeyguardQuickAffordancesCombinedViewModelModule.Companion.LOCKSCREEN_INSTANCE
import com.android.systemui.lifecycle.repeatWhenAttached
import com.android.systemui.media.dialog.MediaOutputDialogManager
import com.android.systemui.minmode.MinModeManager
import com.android.systemui.plugins.ActivityStarter
import com.android.systemui.plugins.FalsingManager
import com.android.systemui.qs.shared.QSSettingsPackageRepository
import com.android.systemui.qs.tiles.dialog.InternetDialogManager
import com.android.systemui.res.R
import com.android.systemui.rr.nowbar.NowBarSettings
import com.android.systemui.settings.UserTracker
import com.android.systemui.statusbar.KeyguardIndicationController
import com.android.systemui.statusbar.connectivity.AccessPointController
import com.android.systemui.statusbar.pipeline.mobile.data.repository.MobileConnectionsRepository
import com.android.systemui.statusbar.pipeline.wifi.data.repository.WifiRepository
import com.android.systemui.statusbar.pipeline.wifi.shared.model.WifiNetworkModel
import com.android.systemui.statusbar.policy.BluetoothController
import com.android.systemui.statusbar.policy.ConfigurationController
import com.android.systemui.statusbar.policy.DataSaverController
import com.android.systemui.statusbar.policy.FlashlightController
import com.android.systemui.statusbar.policy.HotspotController
import com.android.systemui.statusbar.policy.KeyguardStateController
import com.android.systemui.statusbar.policy.domain.interactor.ZenModeInteractor
import com.android.systemui.statusbar.policy.ui.dialog.ModesDialogDelegate
import com.android.systemui.util.RingerModeTracker
import com.android.systemui.window.domain.interactor.WindowRootViewBlurInteractor
import com.google.android.msdl.data.model.MSDLToken
import com.google.android.msdl.domain.MSDLPlayer
import dagger.Lazy
import java.util.Locale
import java.util.Optional
import javax.inject.Inject
import javax.inject.Named
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.DisposableHandle
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class LockScreenWidgetsController(
    private val context: Context,
    private val accessPointController: AccessPointController,
    private val activityStarter: ActivityStarter,
    private val bluetoothController: BluetoothController,
    private val bluetoothDetailsContentViewModel: Lazy<BluetoothDetailsContentViewModel>,
    private val configurationController: ConfigurationController,
    private val dataSaverController: DataSaverController,
    private val falsingManager: FalsingManager,
    private val flashlightController: FlashlightController,
    private val hotspotController: HotspotController,
    private val indicationController: KeyguardIndicationController,
    private val internetDialogManager: InternetDialogManager,
    private val keyguardStateController: KeyguardStateController,
    private val mediaOutputDialogManager: MediaOutputDialogManager,
    private val wifiRepository: WifiRepository,
    private val mobileConnectionsRepository: MobileConnectionsRepository,
    private val ringerModeTracker: RingerModeTracker,
    private val audioManager: AudioManager,
    private val zenModeInteractor: ZenModeInteractor,
    private val modesDialogDelegate: Lazy<ModesDialogDelegate>,
    private val settingsPackageRepository: QSSettingsPackageRepository,
    private val keyguardInteractor: KeyguardInteractor,
    private val keyguardTransitionInteractor: KeyguardTransitionInteractor,
    private val keyguardQuickAffordancesCombinedViewModel: KeyguardQuickAffordancesCombinedViewModel,
    private val windowRootViewBlurInteractor: WindowRootViewBlurInteractor,
    private val glassRepository: GlassRepository,
    private val minModeManager: Optional<MinModeManager>,
    private val activityLauncherUtils: ActivityLauncherUtils,
    private val msdlPlayer: MSDLPlayer,
    private val userManager: UserManager,
    private val userTracker: UserTracker,
    private val bgDispatcher: CoroutineDispatcher,
    private val mainDispatcher: CoroutineDispatcher,
) : WidgetTileActionHandler, WidgetVisualFeedback {

    @SysUISingleton
    class Factory
    @Inject
    constructor(
        private val accessPointController: AccessPointController,
        private val activityStarter: ActivityStarter,
        private val bluetoothController: BluetoothController,
        private val bluetoothDetailsContentViewModel: Lazy<BluetoothDetailsContentViewModel>,
        private val configurationController: ConfigurationController,
        private val dataSaverController: DataSaverController,
        private val falsingManager: FalsingManager,
        private val flashlightController: FlashlightController,
        private val hotspotController: HotspotController,
        private val indicationController: KeyguardIndicationController,
        private val internetDialogManager: InternetDialogManager,
        private val keyguardStateController: KeyguardStateController,
        private val mediaOutputDialogManager: MediaOutputDialogManager,
        private val wifiRepository: WifiRepository,
        private val mobileConnectionsRepository: MobileConnectionsRepository,
        private val ringerModeTracker: RingerModeTracker,
        private val audioManager: AudioManager,
        private val zenModeInteractor: ZenModeInteractor,
        private val modesDialogDelegate: Lazy<ModesDialogDelegate>,
        private val settingsPackageRepository: QSSettingsPackageRepository,
        private val keyguardInteractor: KeyguardInteractor,
        private val keyguardTransitionInteractor: KeyguardTransitionInteractor,
        @Named(LOCKSCREEN_INSTANCE)
        private val keyguardQuickAffordancesCombinedViewModel:
            KeyguardQuickAffordancesCombinedViewModel,
        private val windowRootViewBlurInteractor: WindowRootViewBlurInteractor,
        private val glassRepository: GlassRepository,
        private val minModeManager: Optional<MinModeManager>,
        private val activityLauncherUtils: ActivityLauncherUtils,
        private val msdlPlayer: MSDLPlayer,
        private val userManager: UserManager,
        private val userTracker: UserTracker,
        @Background private val bgDispatcher: CoroutineDispatcher,
        @Main private val mainDispatcher: CoroutineDispatcher,
    ) {
        fun create(context: Context): LockScreenWidgetsController =
            LockScreenWidgetsController(
                context = context,
                accessPointController = accessPointController,
                activityStarter = activityStarter,
                bluetoothController = bluetoothController,
                bluetoothDetailsContentViewModel = bluetoothDetailsContentViewModel,
                configurationController = configurationController,
                dataSaverController = dataSaverController,
                falsingManager = falsingManager,
                flashlightController = flashlightController,
                hotspotController = hotspotController,
                indicationController = indicationController,
                internetDialogManager = internetDialogManager,
                keyguardStateController = keyguardStateController,
                mediaOutputDialogManager = mediaOutputDialogManager,
                wifiRepository = wifiRepository,
                mobileConnectionsRepository = mobileConnectionsRepository,
                ringerModeTracker = ringerModeTracker,
                audioManager = audioManager,
                zenModeInteractor = zenModeInteractor,
                modesDialogDelegate = modesDialogDelegate,
                settingsPackageRepository = settingsPackageRepository,
                keyguardInteractor = keyguardInteractor,
                keyguardTransitionInteractor = keyguardTransitionInteractor,
                keyguardQuickAffordancesCombinedViewModel =
                    keyguardQuickAffordancesCombinedViewModel,
                windowRootViewBlurInteractor = windowRootViewBlurInteractor,
                glassRepository = glassRepository,
                minModeManager = minModeManager,
                activityLauncherUtils = activityLauncherUtils,
                msdlPlayer = msdlPlayer,
                userManager = userManager,
                userTracker = userTracker,
                bgDispatcher = bgDispatcher,
                mainDispatcher = mainDispatcher,
            )
    }

    data class SettingsState(
        val enabled: Boolean = false,
        val mainSlots: List<String> =
            LockScreenWidgetsLayout.parseSlots(LockScreenWidgetsLayout.DEFAULT_MAIN, 2),
        val secondarySlots: List<String> =
            LockScreenWidgetsLayout.parseSlots(LockScreenWidgetsLayout.DEFAULT_EXTRAS, 4),
        val layout: Int = LockScreenWidgetsLayout.DEFAULT_LAYOUT,
        val position: Int = LockScreenWidgetsLayout.DEFAULT_POSITION,
        val tint: Int = LockScreenWidgetsLayout.DEFAULT_TINT,
        val size: Int = LockScreenWidgetsLayout.DEFAULT_SIZE,
        val transparency: Int = LockScreenWidgetsLayout.DEFAULT_TRANSPARENCY,
        val glassMaterial: Int = GlassSettings.DEFAULT_MATERIAL,
        val solidInBatterySaver: Boolean = true,
        val hideAod: Boolean = true,
        val secure: Boolean = true,
        val haptics: Boolean = true,
        val nowBarEnabled: Boolean = true,
        val nowBarMusicEnabled: Boolean = true,
        val nowBarAboveFingerprint: Boolean = false,
    ) {
        val nowBarShowsMusic: Boolean
            get() = nowBarEnabled && nowBarMusicEnabled

        val allSlots: List<String>
            get() = mainSlots + secondarySlots

        fun activeSlotTypes(): Set<String> {
            val limit =
                when (layout) {
                    LockScreenWidgetsLayout.LAYOUT_PILLS -> 2
                    LockScreenWidgetsLayout.LAYOUT_GRID -> 4
                    else -> 6
                }
            return allSlots
                .take(limit)
                .filter {
                    it.isNotEmpty() && it != "none" && !(it == "media" && nowBarShowsMusic)
                }
                .toSet()
        }

        fun layoutKey(): LayoutKey =
            LayoutKey(
                enabled = enabled,
                mainSlots = mainSlots,
                secondarySlots = secondarySlots,
                layout = layout,
                position = position,
                size = size,
                hideAod = hideAod,
                nowBarEnabled = nowBarEnabled,
                nowBarMusicEnabled = nowBarMusicEnabled,
                nowBarAboveFingerprint = nowBarAboveFingerprint,
            )
    }

    data class LayoutKey(
        val enabled: Boolean,
        val mainSlots: List<String>,
        val secondarySlots: List<String>,
        val layout: Int,
        val position: Int,
        val size: Int,
        val hideAod: Boolean,
        val nowBarEnabled: Boolean,
        val nowBarMusicEnabled: Boolean,
        val nowBarAboveFingerprint: Boolean,
    )

    private data class ListeningSpec(
        val listening: Boolean,
        val activeTypes: Set<String>,
    )

    private data class WeatherSnapshot(
        val text: String,
        val icon: Drawable?,
    )

    private val hasVibrator: Boolean =
        context.getSystemService(Vibrator::class.java)?.hasVibrator() == true

    private var boundView: LockScreenWidgets? = null
    private var activeScope: CoroutineScope? = null
    private var onLayoutChangedListener: (() -> Unit)? = null

    private var settings = SettingsState()
    private var glassPlaceOn = false
    private var glassBlurScale = 1f
    private var glassRim: GlassRim? = null
    private var powerSaveMode =
        context.getSystemService(PowerManager::class.java)?.isPowerSaveMode == true
    private var dozing = false
    private var inMinMode = false
    private var torchEnabled = false
    private var wifiEnabled = false
    private var wifiSsid: String? = null
    private var mobileSubId: Int? = null
    private var mobileDataEnabled = false
    private var mobileNetworkName: String? = null
    private var btEnabled = false
    private var btDeviceName: String? = null
    private var ringerMode = AudioManager.RINGER_MODE_NORMAL
    private var hotspotEnabled = false
    private var dataSaverEnabled = false
    private var dndActive = false
    private var weatherSnapshot: WeatherSnapshot? = null
    private var activeMediaController: MediaController? = null
    private var mediaPlaying = false
    private var mediaTitle: String? = null
    private var mediaArtist: String? = null
    private var mediaPackage: String? = null
    private var btClickJob: Job? = null

    fun setOnLayoutChangedListener(listener: (() -> Unit)?) {
        onLayoutChangedListener = listener
    }

    fun bind(view: LockScreenWidgets): DisposableHandle {
        boundView = view
        view.setActionHandler(this)
        view.setVisualFeedback(this)
        val handle =
            view.repeatWhenAttached {
                repeatOnLifecycle(Lifecycle.State.STARTED) {
                    activeScope = this
                    val settingsFlow =
                        observeSettings()
                            .shareIn(this, SharingStarted.WhileSubscribed(), replay = 1)
                    val minModeForegroundFlow =
                        if (minModeManager.isPresent) {
                            minModeManager.get().isMinModeInForegroundFlow
                        } else {
                            flowOf(false)
                        }
                    val minModeFlow =
                        combine(
                                minModeForegroundFlow,
                                keyguardInteractor.dozeTransitionModel.map {
                                    it.to == DozeStateModel.DOZE_AOD_MINMODE
                                },
                            ) { foreground, dozeMinMode ->
                                foreground || dozeMinMode
                            }
                            .distinctUntilChanged()
                    var previousLayoutKey: LayoutKey? = null

                    launch {
                        settingsFlow.collect { next ->
                            settings = next
                            val nextLayoutKey = next.layoutKey()
                            val layoutChanged =
                                previousLayoutKey != null && previousLayoutKey != nextLayoutKey
                            previousLayoutKey = nextLayoutKey
                            pushStateToView()
                            if (layoutChanged) {
                                onLayoutChangedListener?.invoke()
                            }
                        }
                    }

                    launch {
                        combine(keyguardInteractor.isDozing, minModeFlow) { isDozing, minMode ->
                                isDozing to minMode
                            }
                            .distinctUntilChanged()
                            .collect { (isDozing, minMode) ->
                                dozing = isDozing
                                inMinMode = minMode
                                pushStateToView()
                            }
                    }

                    launch {
                        combine(keyguardInteractor.dozeAmount, settingsFlow) { amount, cur ->
                                val clamped = amount.coerceIn(0f, 1f)
                                val fade = if (cur.hideAod) (1f - clamped).coerceIn(0f, 1f) else 1f
                                clamped to fade
                            }
                            .distinctUntilChanged()
                            .collect { (amount, fade) ->
                                view.setDozeAmount(amount)
                                view.setDozeFadeAlpha(fade)
                            }
                    }

                    launch {
                        keyguardQuickAffordancesCombinedViewModel.transitionAlpha.collect { alpha ->
                            view.setWidgetsTransitionAlpha(alpha)
                        }
                    }

                    launch {
                        combine(
                                glassRepository.isOn(GlassSettings.PLACE_LOCKSCREEN),
                                glassRepository.blurScale(GlassSettings.PLACE_LOCKSCREEN),
                                glassRepository.rim(GlassSettings.PLACE_LOCKSCREEN),
                            ) { isOn, scale, rim ->
                                Triple(isOn, scale, rim)
                            }
                            .distinctUntilChanged()
                            .collect { (isOn, scale, rim) ->
                                glassPlaceOn = isOn
                                glassBlurScale = scale
                                glassRim = rim
                                pushStateToView()
                            }
                    }

                    launch {
                        val transitionAllowsBlur =
                            keyguardTransitionInteractor.startedKeyguardTransitionStep.map { step ->
                                step.to != KeyguardState.GONE &&
                                    step.to != KeyguardState.OCCLUDED &&
                                    step.to != KeyguardState.DREAMING &&
                                    step.to != KeyguardState.AOD &&
                                    step.to != KeyguardState.DOZING
                            }
                        combine(
                                windowRootViewBlurInteractor.isBlurCurrentlySupported,
                                glassRepository.isOn(GlassSettings.PLACE_LOCKSCREEN),
                                transitionAllowsBlur,
                                keyguardInteractor.isDozing,
                                minModeFlow,
                            ) { supported, placeOn, transitionAllows, isDozing, minMode ->
                                supported && placeOn && transitionAllows && !isDozing && !minMode
                            }
                            .distinctUntilChanged()
                            .collect { active -> view.setBlurActive(active) }
                    }

                    launch {
                        combine(
                                keyguardInteractor.isKeyguardVisible,
                                keyguardInteractor.isDozing,
                                settingsFlow,
                            ) { visible, isDozing, curSettings ->
                                val active =
                                    if (visible && !isDozing && curSettings.enabled) {
                                        curSettings.activeSlotTypes()
                                    } else {
                                        emptySet()
                                    }
                                ListeningSpec(
                                    listening = visible && !isDozing && curSettings.enabled,
                                    activeTypes = active,
                                )
                            }
                            .distinctUntilChanged()
                            .collectLatest { spec ->
                                if (!spec.listening) return@collectLatest
                                coroutineScope {
                                    launch { observeConfiguration() }
                                    launch { observePowerSaveMode() }
                                    if ("torch" in spec.activeTypes) {
                                        launch { observeTorch() }
                                    }
                                    if ("wifi" in spec.activeTypes) {
                                        launch { observeWifi() }
                                    }
                                    if ("data" in spec.activeTypes) {
                                        launch { observeMobileData() }
                                    }
                                    if ("bt" in spec.activeTypes) {
                                        launch { observeBluetooth() }
                                    }
                                    if ("ringer" in spec.activeTypes) {
                                        launch { observeRinger() }
                                    }
                                    if ("hotspot" in spec.activeTypes) {
                                        launch { observeHotspot() }
                                    }
                                    if ("dnd" in spec.activeTypes) {
                                        launch { observeDnd() }
                                    }
                                    if ("weather" in spec.activeTypes) {
                                        launch { observeWeather() }
                                    }
                                    if ("media" in spec.activeTypes) {
                                        launch { observeMedia() }
                                    }
                                }
                            }
                    }
                }
            }
        return DisposableHandle {
            handle.dispose()
            activeScope = null
            if (boundView === view) {
                view.setActionHandler(null)
                view.setVisualFeedback(null)
                boundView = null
            }
        }
    }

    private fun observeSettings(): Flow<SettingsState> =
        callbackFlow<Unit> {
                val observer =
                    object : ContentObserver(null) {
                        override fun onChange(selfChange: Boolean) {
                            trySend(Unit)
                        }
                    }
                val resolver = context.contentResolver
                for (key in OBSERVED_KEYS) {
                    resolver.registerContentObserver(
                        Settings.System.getUriFor(key),
                        false,
                        observer,
                        UserHandle.USER_ALL,
                    )
                }
                val userCallback =
                    object : UserTracker.Callback {
                        override fun onUserChanged(newUser: Int, userContext: Context) {
                            trySend(Unit)
                        }
                    }
                userTracker.addCallback(userCallback, context.mainExecutor)
                trySend(Unit)
                awaitClose {
                    resolver.unregisterContentObserver(observer)
                    userTracker.removeCallback(userCallback)
                }
            }
            .conflate()
            .map { readSettingsBlocking() }
            .flowOn(bgDispatcher)
            .distinctUntilChanged()

    private fun readSettingsBlocking(): SettingsState {
        val resolver = context.contentResolver
        val enabled =
            Settings.System.getIntForUser(
                resolver,
                LockScreenWidgetsLayout.KEY_ENABLED,
                0,
                UserHandle.USER_CURRENT,
            ) == 1
        val mainRaw =
            Settings.System.getStringForUser(
                resolver,
                LockScreenWidgetsLayout.KEY_MAIN,
                UserHandle.USER_CURRENT,
            )
        val extrasRaw =
            Settings.System.getStringForUser(
                resolver,
                LockScreenWidgetsLayout.KEY_EXTRAS,
                UserHandle.USER_CURRENT,
            )
        val layout =
            Settings.System.getIntForUser(
                resolver,
                LockScreenWidgetsLayout.KEY_LAYOUT,
                LockScreenWidgetsLayout.DEFAULT_LAYOUT,
                UserHandle.USER_CURRENT,
            )
        val position =
            Settings.System.getIntForUser(
                resolver,
                LockScreenWidgetsLayout.KEY_POSITION,
                LockScreenWidgetsLayout.DEFAULT_POSITION,
                UserHandle.USER_CURRENT,
            )
        val tint =
            Settings.System.getIntForUser(
                resolver,
                LockScreenWidgetsLayout.KEY_TINT,
                LockScreenWidgetsLayout.DEFAULT_TINT,
                UserHandle.USER_CURRENT,
            )
        val size =
            Settings.System.getIntForUser(
                resolver,
                LockScreenWidgetsLayout.KEY_SIZE,
                LockScreenWidgetsLayout.DEFAULT_SIZE,
                UserHandle.USER_CURRENT,
            )
        val transparency =
            Settings.System.getIntForUser(
                resolver,
                LockScreenWidgetsLayout.KEY_TRANSPARENCY,
                LockScreenWidgetsLayout.DEFAULT_TRANSPARENCY,
                UserHandle.USER_CURRENT,
            )
        val glassMaterial =
            Settings.System.getIntForUser(
                resolver,
                GlassSettings.MATERIAL,
                GlassSettings.DEFAULT_MATERIAL,
                UserHandle.USER_CURRENT,
            )
        val solidInBatterySaver =
            Settings.System.getIntForUser(
                resolver,
                GlassSettings.SOLID_IN_BATTERY_SAVER,
                1,
                UserHandle.USER_CURRENT,
            ) == 1
        val hideAod =
            Settings.System.getIntForUser(
                resolver,
                LockScreenWidgetsLayout.KEY_HIDE_AOD,
                1,
                UserHandle.USER_CURRENT,
            ) == 1
        val secure =
            Settings.System.getIntForUser(
                resolver,
                LockScreenWidgetsLayout.KEY_SECURE,
                0,
                UserHandle.USER_CURRENT,
            ) == 1
        val haptics =
            Settings.System.getIntForUser(
                resolver,
                LockScreenWidgetsLayout.KEY_HAPTICS,
                1,
                UserHandle.USER_CURRENT,
            ) == 1
        val nowBarEnabled =
            Settings.System.getIntForUser(
                resolver,
                NowBarSettings.KEY_ENABLED,
                1,
                UserHandle.USER_CURRENT,
            ) == 1
        val nowBarMusicEnabled =
            Settings.System.getIntForUser(
                resolver,
                NowBarSettings.KEY_MUSIC,
                1,
                UserHandle.USER_CURRENT,
            ) == 1
        val nowBarAbove =
            Settings.System.getIntForUser(
                resolver,
                NowBarSettings.KEY_ABOVE_FINGERPRINT,
                0,
                UserHandle.USER_CURRENT,
            ) == 1
        val mainSlots =
            LockScreenWidgetsLayout.parseSlots(
                mainRaw ?: LockScreenWidgetsLayout.DEFAULT_MAIN,
                2,
            )
        val secondarySlots =
            LockScreenWidgetsLayout.parseSlots(
                extrasRaw ?: LockScreenWidgetsLayout.DEFAULT_EXTRAS,
                4,
            )
        return SettingsState(
            enabled = enabled,
            mainSlots = mainSlots,
            secondarySlots = secondarySlots,
            layout = layout,
            position = position,
            tint = tint,
            size = size,
            transparency = transparency,
            glassMaterial = glassMaterial,
            solidInBatterySaver = solidInBatterySaver,
            hideAod = hideAod,
            secure = secure,
            haptics = haptics,
            nowBarEnabled = nowBarEnabled,
            nowBarMusicEnabled = nowBarMusicEnabled,
            nowBarAboveFingerprint = nowBarAbove,
        )
    }

    private suspend fun observeConfiguration() {
        val listener =
            object : ConfigurationController.ConfigurationListener {
                override fun onUiModeChanged() {
                    boundView?.refreshTheme()
                }

                override fun onThemeChanged() {
                    boundView?.refreshTheme()
                }
            }
        configurationController.addCallback(listener)
        try {
            awaitCancellation()
        } finally {
            configurationController.removeCallback(listener)
        }
    }

    private suspend fun observePowerSaveMode() {
        val powerManager = context.getSystemService(PowerManager::class.java)
        val receiver =
            object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    val next = powerManager?.isPowerSaveMode == true
                    if (powerSaveMode != next) {
                        powerSaveMode = next
                        pushStateToView()
                    }
                }
            }
        context.registerReceiver(
            receiver,
            IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED),
        )
        try {
            val current = powerManager?.isPowerSaveMode == true
            if (powerSaveMode != current) {
                powerSaveMode = current
                pushStateToView()
            }
            awaitCancellation()
        } finally {
            context.unregisterReceiver(receiver)
        }
    }

    private suspend fun observeTorch(): Nothing = coroutineScope {
        val listener =
            object : FlashlightController.FlashlightListener {
                override fun onFlashlightChanged(enabled: Boolean) {
                    launch(mainDispatcher) {
                        torchEnabled = enabled
                        pushStateToView()
                    }
                }

                override fun onFlashlightError() {
                    launch(mainDispatcher) {
                        torchEnabled = false
                        pushStateToView()
                    }
                }

                override fun onFlashlightAvailabilityChanged(available: Boolean) {
                    launch(mainDispatcher) {
                        torchEnabled = flashlightController.isEnabled && available
                        pushStateToView()
                    }
                }
            }
        flashlightController.addCallback(listener)
        try {
            torchEnabled = flashlightController.isEnabled && flashlightController.isAvailable
            pushStateToView()
            awaitCancellation()
        } finally {
            flashlightController.removeCallback(listener)
        }
    }

    private suspend fun observeWifi() {
        combine(wifiRepository.isWifiEnabled, wifiRepository.wifiNetwork) { enabled, network ->
                val ssid =
                    if (enabled && network is WifiNetworkModel.Active && network.hasValidSsid()) {
                        removeDoubleQuotes(network.ssid)
                    } else {
                        null
                    }
                enabled to ssid
            }
            .distinctUntilChanged()
            .collect { (enabled, ssid) ->
                wifiEnabled = enabled
                wifiSsid = ssid
                pushStateToView()
            }
    }

    private suspend fun observeMobileData() {
        mobileConnectionsRepository.defaultDataSubId
            .flatMapLatest { subId ->
                mobileSubId = subId
                if (subId == null || !SubscriptionManager.isValidSubscriptionId(subId)) {
                    flowOf(false to null)
                } else {
                    val repo = mobileConnectionsRepository.getRepoForSubId(subId)
                    combine(repo.dataEnabled, repo.networkName) { enabled, nameModel ->
                        enabled to nameModel.name.takeIf { it.isNotBlank() }
                    }
                }
            }
            .distinctUntilChanged()
            .collect { (enabled, name) ->
                mobileDataEnabled = enabled
                mobileNetworkName = name
                pushStateToView()
            }
    }

    private suspend fun observeBluetooth(): Nothing = coroutineScope {
        val callback =
            object : BluetoothController.Callback {
                override fun onBluetoothStateChange(enabled: Boolean) {
                    launch(mainDispatcher) { syncBluetooth() }
                }

                override fun onBluetoothDevicesChanged() {
                    launch(mainDispatcher) { syncBluetooth() }
                }
            }
        bluetoothController.addCallback(callback)
        try {
            syncBluetooth()
            awaitCancellation()
        } finally {
            bluetoothController.removeCallback(callback)
        }
    }

    private fun syncBluetooth() {
        btEnabled = bluetoothController.isBluetoothEnabled
        btDeviceName =
            if (btEnabled) bluetoothController.connectedDeviceName?.takeIf { it.isNotBlank() }
            else null
        pushStateToView()
    }

    private suspend fun observeRinger() {
        val observer =
            Observer<Int> { mode ->
                if (mode != null) {
                    ringerMode = mode
                    pushStateToView()
                }
            }
        val liveData = ringerModeTracker.ringerModeInternal
        liveData.observeForever(observer)
        try {
            liveData.value?.let {
                ringerMode = it
                pushStateToView()
            }
            awaitCancellation()
        } finally {
            liveData.removeObserver(observer)
        }
    }

    private suspend fun observeHotspot(): Nothing = coroutineScope {
        val callback =
            object : HotspotController.Callback {
                override fun onHotspotChanged(enabled: Boolean, numDevices: Int) {
                    launch(mainDispatcher) {
                        hotspotEnabled = enabled
                        pushStateToView()
                    }
                }

                override fun onHotspotAvailabilityChanged(available: Boolean) {}
            }
        val dataSaverListener =
            DataSaverController.Listener { saving ->
                launch(mainDispatcher) { dataSaverEnabled = saving }
            }
        hotspotController.addCallback(callback)
        dataSaverController.addCallback(dataSaverListener)
        try {
            hotspotEnabled = hotspotController.isHotspotEnabled
            dataSaverEnabled = withContext(bgDispatcher) { dataSaverController.isDataSaverEnabled }
            pushStateToView()
            awaitCancellation()
        } finally {
            hotspotController.removeCallback(callback)
            dataSaverController.removeCallback(dataSaverListener)
        }
    }

    private suspend fun observeDnd() {
        zenModeInteractor.dndMode
            .map { it?.isActive == true }
            .distinctUntilChanged()
            .collect { active ->
                dndActive = active
                pushStateToView()
            }
    }

    private suspend fun observeMedia() = coroutineScope {
        val sessionManager = context.getSystemService(MediaSessionManager::class.java) ?: return@coroutineScope
        val mainHandler = Handler(Looper.getMainLooper())
        val controllers = ArrayList<MediaController>()

        fun updateMediaSnapshot() {
            val selected =
                controllers.firstOrNull { it.playbackState?.isActive == true }
                    ?: controllers.firstOrNull {
                        it.playbackState?.state == PlaybackState.STATE_PAUSED
                    }
                    ?: controllers.firstOrNull { it.metadata != null }
            activeMediaController = selected
            mediaPlaying = selected?.playbackState?.isActive == true
            mediaPackage = selected?.packageName
            val meta = selected?.metadata
            mediaTitle =
                meta?.getString(MediaMetadata.METADATA_KEY_TITLE)?.takeIf { it.isNotBlank() }
                    ?: meta?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)?.takeIf {
                        it.isNotBlank()
                    }
            mediaArtist =
                meta?.getString(MediaMetadata.METADATA_KEY_ARTIST)?.takeIf { it.isNotBlank() }
                    ?: meta?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)?.takeIf {
                        it.isNotBlank()
                    }
                    ?: meta?.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE)?.takeIf {
                        it.isNotBlank()
                    }
            pushStateToView()
        }

        lateinit var mediaCallback: MediaController.Callback
        fun replaceSessions(sessions: List<MediaController>) {
            controllers.forEach { it.unregisterCallback(mediaCallback) }
            controllers.clear()
            controllers.addAll(sessions)
            controllers.forEach { it.registerCallback(mediaCallback, mainHandler) }
            updateMediaSnapshot()
        }

        mediaCallback =
            object : MediaController.Callback() {
                override fun onMetadataChanged(metadata: MediaMetadata?) {
                    updateMediaSnapshot()
                }

                override fun onPlaybackStateChanged(state: PlaybackState?) {
                    updateMediaSnapshot()
                }

                override fun onSessionDestroyed() {
                    launch {
                        val sessions =
                            withContext(bgDispatcher) {
                                try {
                                    sessionManager.getActiveSessions(null)
                                } catch (_: SecurityException) {
                                    emptyList()
                                }
                            }
                        replaceSessions(sessions)
                    }
                }
            }

        val sessionsListener =
            MediaSessionManager.OnActiveSessionsChangedListener { sessions ->
                replaceSessions(sessions ?: emptyList())
            }

        sessionManager.addOnActiveSessionsChangedListener(sessionsListener, null, mainHandler)
        try {
            val initial =
                withContext(bgDispatcher) {
                    try {
                        sessionManager.getActiveSessions(null)
                    } catch (_: SecurityException) {
                        emptyList()
                    }
                }
            replaceSessions(initial)
            awaitCancellation()
        } finally {
            sessionManager.removeOnActiveSessionsChangedListener(sessionsListener)
            controllers.forEach { it.unregisterCallback(mediaCallback) }
            controllers.clear()
            activeMediaController = null
        }
    }

    private suspend fun observeWeather(): Nothing = coroutineScope {
        val client = OmniJawsClient.get()
        val refreshWeather: () -> Unit = {
            launch {
                val snapshot = withContext(bgDispatcher) { queryWeatherBlocking(client) }
                weatherSnapshot = snapshot
                pushStateToView()
            }
        }
        val observer =
            object : OmniJawsClient.OmniJawsObserver {
                override fun weatherUpdated() {
                    refreshWeather()
                }

                override fun weatherError(errorReason: Int) {
                    if (errorReason == OmniJawsClient.EXTRA_ERROR_DISABLED) {
                        launch(mainDispatcher) {
                            weatherSnapshot = null
                            pushStateToView()
                        }
                    }
                }

                override fun updateSettings() {
                    refreshWeather()
                }
            }
        client.addObserver(context, observer)
        try {
            refreshWeather()
            awaitCancellation()
        } finally {
            client.removeObserver(context, observer)
        }
    }

    private fun queryWeatherBlocking(client: OmniJawsClient): WeatherSnapshot? {
        return try {
            if (!client.isOmniJawsEnabled(context)) return null
            client.queryWeather(context)
            val info = client.weatherInfo ?: return null
            val rawCondition = info.condition.orEmpty()
            val lower = rawCondition.lowercase(Locale.ROOT)
            var formatted =
                when {
                    lower.contains("clouds") -> context.getString(R.string.weather_condition_clouds)
                    lower.contains("rain") -> context.getString(R.string.weather_condition_rain)
                    lower.contains("clear") -> context.getString(R.string.weather_condition_clear)
                    lower.contains("storm") -> context.getString(R.string.weather_condition_storm)
                    lower.contains("snow") -> context.getString(R.string.weather_condition_snow)
                    lower.contains("wind") -> context.getString(R.string.weather_condition_wind)
                    lower.contains("mist") -> context.getString(R.string.weather_condition_mist)
                    else -> rawCondition
                }
            if (formatted.contains('_')) {
                formatted =
                    formatted
                        .split('_')
                        .filter { it.isNotEmpty() }
                        .joinToString(" ") { word ->
                            word.replaceFirstChar { it.titlecase(Locale.getDefault()) }
                        }
            }
            val icon = client.getWeatherConditionImage(context, info.conditionCode)
            val text = "${info.temp}${info.tempUnits} \u2022 $formatted"
            WeatherSnapshot(text = text, icon = icon)
        } catch (_: Exception) {
            null
        }
    }

    private fun buildTileStates(): Map<String, WidgetTileState> {
        val map = HashMap<String, WidgetTileState>(13)
        val onText = context.getString(R.string.switch_bar_on)
        val offText = context.getString(R.string.switch_bar_off)

        val wifiLabel = context.getString(R.string.quick_settings_wifi_label)
        map["wifi"] =
            WidgetTileState(
                type = "wifi",
                active = wifiEnabled,
                iconRes = if (wifiEnabled) R.drawable.ic_wifi_24 else R.drawable.ic_wifi_off_24,
                iconKey = if (wifiEnabled) "wifi" else "wifi_off",
                label = wifiLabel,
                stateText = if (wifiEnabled) (wifiSsid ?: onText) else offText,
                longClickable = true,
            )

        val dataLabel = context.getString(R.string.quick_settings_data_label)
        map["data"] =
            WidgetTileState(
                type = "data",
                active = mobileDataEnabled,
                iconRes =
                    if (mobileDataEnabled) R.drawable.ic_signal_cellular_alt_24
                    else R.drawable.ic_mobiledata_off_24,
                iconKey = if (mobileDataEnabled) "data" else "data_off",
                label = dataLabel,
                stateText =
                    if (mobileDataEnabled) {
                        mobileNetworkName?.takeIf { it.isNotEmpty() } ?: onText
                    } else {
                        offText
                    },
                longClickable = true,
            )

        val btLabel = context.getString(R.string.quick_settings_bluetooth_label)
        map["bt"] =
            WidgetTileState(
                type = "bt",
                active = btEnabled,
                iconRes =
                    if (btEnabled) R.drawable.qs_bluetooth_icon_on
                    else R.drawable.qs_bluetooth_icon_off,
                iconKey = if (btEnabled) "bt" else "bt_off",
                label = btLabel,
                stateText =
                    if (btEnabled) {
                        btDeviceName?.takeIf { it.isNotEmpty() } ?: onText
                    } else {
                        offText
                    },
                longClickable = true,
            )

        map["torch"] =
            WidgetTileState(
                type = "torch",
                active = torchEnabled,
                iconRes =
                    if (torchEnabled) R.drawable.ic_flashlight_on else R.drawable.ic_flashlight_off,
                iconKey = "torch",
                label = context.getString(R.string.quick_settings_flashlight_label),
                stateText = if (torchEnabled) onText else offText,
            )

        val ringerLabel = context.getString(R.string.quick_settings_ringer_label)
        val ringerActive = ringerMode != AudioManager.RINGER_MODE_SILENT
        val ringerIcon =
            when (ringerMode) {
                AudioManager.RINGER_MODE_VIBRATE -> R.drawable.ic_volume_ringer_vibrate
                AudioManager.RINGER_MODE_SILENT -> R.drawable.ic_volume_ringer_mute
                else -> R.drawable.ic_volume_ringer
            }
        val ringerIconKey =
            when (ringerMode) {
                AudioManager.RINGER_MODE_VIBRATE -> "vibrate"
                AudioManager.RINGER_MODE_SILENT -> "belloff"
                else -> "bell"
            }
        val ringerState =
            when (ringerMode) {
                AudioManager.RINGER_MODE_VIBRATE -> context.getString(R.string.qs_sound_tile_vibrate)
                AudioManager.RINGER_MODE_SILENT -> context.getString(R.string.qs_sound_tile_silent)
                else -> context.getString(R.string.qs_sound_tile_ring)
            }
        map["ringer"] =
            WidgetTileState(
                type = "ringer",
                active = ringerActive,
                iconRes = ringerIcon,
                iconKey = ringerIconKey,
                label = ringerLabel,
                stateText = ringerState,
            )

        val hotspotLabel = context.getString(R.string.quick_settings_hotspot_label)
        map["hotspot"] =
            WidgetTileState(
                type = "hotspot",
                active = hotspotEnabled,
                iconRes =
                    if (hotspotEnabled) R.drawable.qs_hotspot_icon_on
                    else R.drawable.qs_hotspot_icon_off,
                iconKey = "hotspot",
                label = hotspotLabel,
                stateText = if (hotspotEnabled) onText else offText,
                longClickable = true,
            )

        val dndLabel = context.getString(R.string.quick_settings_dnd_label)
        map["dnd"] =
            WidgetTileState(
                type = "dnd",
                active = dndActive,
                iconRes =
                    if (dndActive) R.drawable.qs_dnd_icon_on else R.drawable.qs_dnd_icon_off,
                iconKey = "dnd",
                label = dndLabel,
                stateText = if (dndActive) onText else offText,
                longClickable = true,
            )

        if (!settings.nowBarShowsMusic) {
            val defaultMediaLabel =
                context.getString(
                    if (mediaPlaying) R.string.controls_media_button_pause
                    else R.string.controls_media_button_play
                )
            map["media"] =
                WidgetTileState(
                    type = "media",
                    active = mediaPlaying,
                    iconRes =
                        if (mediaPlaying) R.drawable.ic_media_pause else R.drawable.ic_media_play,
                    iconKey = if (mediaPlaying) "pause" else "play",
                    label = mediaTitle ?: defaultMediaLabel,
                    stateText = mediaArtist.orEmpty(),
                    longClickable = true,
                )
        }

        val weather = weatherSnapshot
        map["weather"] =
            WidgetTileState(
                type = "weather",
                active = false,
                iconRes = R.drawable.ic_weather,
                iconDrawable = weather?.icon,
                iconKey = "weather",
                label = context.getString(R.string.lockscreen_widgets_weather_label),
                stateText = weather?.text ?: context.getString(R.string.weather_data_unavailable),
            )

        map["timer"] =
            WidgetTileState(
                type = "timer",
                active = false,
                iconRes = R.drawable.ic_alarm,
                iconKey = "timer",
                label = context.getString(R.string.clock_timer),
            )

        map["calculator"] =
            WidgetTileState(
                type = "calculator",
                active = false,
                iconRes = R.drawable.ic_calculator,
                iconKey = "calculator",
                label = context.getString(R.string.calculator),
            )

        map["wallet"] =
            WidgetTileState(
                type = "wallet",
                active = false,
                iconRes = R.drawable.ic_wallet_lockscreen,
                iconKey = "wallet",
                label = context.getString(R.string.wallet_title),
            )

        map["qrscanner"] =
            WidgetTileState(
                type = "qrscanner",
                active = false,
                iconRes = R.drawable.ic_qr_code_scanner,
                iconKey = "qrscanner",
                label = context.getString(R.string.qr_code_scanner_title),
            )

        return map
    }

    private fun pushStateToView() {
        val view = boundView ?: return
        val glass =
            GlassRenderState(
                material = settings.glassMaterial,
                placeOn = glassPlaceOn,
                blurScale = glassBlurScale,
                rim = glassRim,
                powerSaveMode = powerSaveMode,
                solidInBatterySaver = settings.solidInBatterySaver,
            )
        view.updateState(settings, buildTileStates(), glass, dozing, inMinMode)
    }

    private fun canHandleTap(longTap: Boolean): Boolean {
        if (dozing) return false
        val view = boundView ?: return false
        if (!view.isInteractiveAlpha()) return false
        return if (longTap) {
            !falsingManager.isFalseLongTap(FalsingManager.LOW_PENALTY)
        } else {
            !falsingManager.isFalseTap(FalsingManager.LOW_PENALTY)
        }
    }

    private fun requiresUnlock(): Boolean =
        settings.secure &&
            keyguardStateController.isMethodSecure &&
            !keyguardStateController.canDismissLockScreen()

    private fun runConnectivityAction(slotIndex: Int, type: String, action: () -> Unit) {
        if (requiresUnlock()) {
            boundView?.notifyTileBlocked(slotIndex, type)
            unlockIndicationRes(type)?.let { indicationController.showTransientIndication(it) }
            activityStarter.dismissKeyguardThenExecute(
                {
                    action()
                    false
                },
                null,
                true,
            )
            return
        }
        action()
    }

    private fun unlockIndicationRes(type: String): Int? =
        when (type) {
            "wifi" -> R.string.lockscreen_widgets_unlock_wifi
            "data" -> R.string.lockscreen_widgets_unlock_data
            "bt" -> R.string.lockscreen_widgets_unlock_bt
            "hotspot" -> R.string.lockscreen_widgets_unlock_hotspot
            else -> null
        }

    private fun runBluetoothWithSatelliteCheck(action: () -> Unit) {
        val scope = activeScope ?: return
        if (btClickJob?.isCompleted == false) return
        btClickJob =
            mayStartSatelliteWarningDialog(context, scope, TYPE_IS_BLUETOOTH) { allowed ->
                if (allowed) {
                    action()
                }
            }
    }

    private fun toggleHotspot(slotIndex: Int) {
        val turningOn = !hotspotEnabled
        if (turningOn && dataSaverEnabled) {
            boundView?.notifyTileBlocked(slotIndex, "hotspot")
            return
        }
        val scope = activeScope ?: return
        scope.launch {
            val unlocked =
                withContext(bgDispatcher) {
                    userManager.isUserUnlockingOrUnlocked(userTracker.userId)
                }
            if (turningOn && !unlocked) {
                activityStarter.postQSRunnableDismissingKeyguard {
                    runBackground {
                        if (!dataSaverController.isDataSaverEnabled) {
                            hotspotController.setHotspotEnabled(true)
                        }
                    }
                }
                return@launch
            }
            withContext(bgDispatcher) { hotspotController.setHotspotEnabled(turningOn) }
            boundView?.notifyTileToggled(slotIndex, "hotspot", turningOn)
        }
    }

    private fun toggleDnd(slotIndex: Int) {
        val dnd = zenModeInteractor.dndMode.value ?: return
        val scope = activeScope ?: return
        scope.launch {
            if (!dnd.isActive) {
                if (zenModeInteractor.shouldAskForZenDuration(dnd)) {
                    withContext(mainDispatcher) {
                        modesDialogDelegate.get().makeDndDurationDialog().show()
                    }
                } else {
                    withContext(bgDispatcher) { zenModeInteractor.activateMode(dnd) }
                    boundView?.notifyTileToggled(slotIndex, "dnd", true)
                }
            } else {
                withContext(bgDispatcher) { zenModeInteractor.deactivateMode(dnd) }
                boundView?.notifyTileToggled(slotIndex, "dnd", false)
            }
        }
    }

    private fun openDndSettings() {
        val dnd = zenModeInteractor.dndMode.value
        val intent =
            if (dnd != null) {
                Intent(Settings.ACTION_AUTOMATIC_ZEN_RULE_SETTINGS)
                    .putExtra(Settings.EXTRA_AUTOMATIC_ZEN_RULE_ID, dnd.id)
                    .setPackage(settingsPackageRepository.getSettingsPackageName())
            } else {
                Intent(Settings.ACTION_ZEN_MODE_SETTINGS)
            }
        activityStarter.postStartActivityDismissingKeyguard(intent, 0)
    }

    private fun toggleMedia(slotIndex: Int) {
        val controller = activeMediaController
        val nextPlaying = !mediaPlaying
        runBackground {
            if (controller != null) {
                if (nextPlaying) {
                    controller.transportControls.play()
                } else {
                    controller.transportControls.pause()
                }
            } else {
                val helper = MediaSessionLegacyHelper.getHelper(context) ?: return@runBackground
                val now = SystemClock.uptimeMillis()
                val keycode =
                    if (nextPlaying) KeyEvent.KEYCODE_MEDIA_PLAY else KeyEvent.KEYCODE_MEDIA_PAUSE
                val down = KeyEvent(now, now, KeyEvent.ACTION_DOWN, keycode, 0)
                helper.sendMediaButtonEvent(down, true)
                helper.sendMediaButtonEvent(KeyEvent.changeAction(down, KeyEvent.ACTION_UP), true)
            }
        }
        boundView?.notifyTileToggled(slotIndex, "media", nextPlaying)
    }

    private fun showMediaOutputDialog(view: View) {
        val pkg = mediaPackage?.takeIf { it.isNotEmpty() } ?: return
        val controller =
            Expandable.fromView(view)
                .dialogTransitionController(
                    cuj =
                        DialogCuj(
                            InteractionJankMonitor.CUJ_SHADE_DIALOG_OPEN,
                            MediaOutputDialogManager.INTERACTION_JANK_TAG,
                        )
                )
        mediaOutputDialogManager.createAndShowWithController(pkg, true, controller)
    }

    override fun onTileClick(slotIndex: Int, type: String, view: View) {
        if (!canHandleTap(longTap = false)) return
        when (type) {
            "torch" -> {
                val next = !torchEnabled
                torchEnabled = next
                pushStateToView()
                flashlightController.setFlashlight(next)
                boundView?.notifyTileToggled(slotIndex, type, next)
            }
            "wifi" ->
                runConnectivityAction(slotIndex, type) {
                    val next = !wifiEnabled
                    runBackground {
                        if (next) wifiRepository.enableWifi() else wifiRepository.disableWifi()
                    }
                    boundView?.notifyTileToggled(slotIndex, type, next)
                }
            "data" ->
                runConnectivityAction(slotIndex, type) {
                    val subId = mobileSubId
                    if (subId == null || !SubscriptionManager.isValidSubscriptionId(subId)) {
                        boundView?.notifyTileBlocked(slotIndex, type)
                        return@runConnectivityAction
                    }
                    val next = !mobileDataEnabled
                    runBackground {
                        mobileConnectionsRepository.getRepoForSubId(subId).setDataEnabled(next)
                    }
                    boundView?.notifyTileToggled(slotIndex, type, next)
                }
            "bt" ->
                runConnectivityAction(slotIndex, type) {
                    runBluetoothWithSatelliteCheck {
                        if (!bluetoothController.canConfigBluetooth()) {
                            activityStarter.postStartActivityDismissingKeyguard(
                                Intent(Settings.ACTION_BLUETOOTH_SETTINGS),
                                0,
                            )
                            return@runBluetoothWithSatelliteCheck
                        }
                        val next = !btEnabled
                        runBackground { bluetoothController.setBluetoothEnabled(next) }
                        boundView?.notifyTileToggled(slotIndex, type, next)
                    }
                }
            "ringer" -> {
                val next =
                    when (ringerMode) {
                        AudioManager.RINGER_MODE_NORMAL ->
                            if (hasVibrator) AudioManager.RINGER_MODE_VIBRATE
                            else AudioManager.RINGER_MODE_SILENT
                        AudioManager.RINGER_MODE_VIBRATE -> AudioManager.RINGER_MODE_SILENT
                        else -> AudioManager.RINGER_MODE_NORMAL
                    }
                runBackground { audioManager.setRingerModeInternal(next) }
                boundView?.notifyTileToggled(
                    slotIndex,
                    type,
                    next != AudioManager.RINGER_MODE_SILENT,
                )
            }
            "hotspot" ->
                runConnectivityAction(slotIndex, type) { toggleHotspot(slotIndex) }
            "dnd" -> toggleDnd(slotIndex)
            "media" -> toggleMedia(slotIndex)
            "timer" -> activityLauncherUtils.launchTimer()
            "calculator" -> activityLauncherUtils.launchCalculator()
            "weather" -> activityLauncherUtils.launchWeatherApp()
            "wallet" -> activityLauncherUtils.launchWalletApp(view)
            "qrscanner" -> activityLauncherUtils.launchQrScanner()
        }
    }

    override fun onTileLongClick(slotIndex: Int, type: String, view: View): Boolean {
        if (!canHandleTap(longTap = true)) return true
        return when (type) {
            "wifi",
            "data" -> {
                runConnectivityAction(slotIndex, type) {
                    internetDialogManager.create(
                        true,
                        accessPointController.canConfigMobileData(),
                        accessPointController.canConfigWifi(),
                        Expandable.fromView(view),
                    )
                }
                true
            }
            "hotspot" -> {
                runConnectivityAction(slotIndex, type) {
                    activityStarter.postStartActivityDismissingKeyguard(
                        Intent(Settings.ACTION_WIFI_TETHER_SETTING),
                        0,
                    )
                }
                true
            }
            "bt" -> {
                runConnectivityAction(slotIndex, type) {
                    runBluetoothWithSatelliteCheck {
                        bluetoothDetailsContentViewModel.get().showDialog(Expandable.fromView(view))
                    }
                }
                true
            }
            "dnd" -> {
                openDndSettings()
                true
            }
            "media" -> {
                showMediaOutputDialog(view)
                true
            }
            else -> true
        }
    }

    override fun onTileToggled(slotIndex: Int, type: String, newActive: Boolean) {
        if (!settings.haptics) return
        msdlPlayer.playToken(if (newActive) MSDLToken.SWITCH_ON else MSDLToken.SWITCH_OFF)
    }

    override fun onTileBlocked(slotIndex: Int, type: String) {
        if (!settings.haptics) return
        msdlPlayer.playToken(MSDLToken.FAILURE)
    }

    private fun runBackground(block: () -> Unit) {
        activeScope?.launch(bgDispatcher) { block() }
    }

    companion object {
        private val OBSERVED_KEYS =
            arrayOf(
                LockScreenWidgetsLayout.KEY_ENABLED,
                LockScreenWidgetsLayout.KEY_MAIN,
                LockScreenWidgetsLayout.KEY_EXTRAS,
                LockScreenWidgetsLayout.KEY_TRANSPARENCY,
                LockScreenWidgetsLayout.KEY_LAYOUT,
                LockScreenWidgetsLayout.KEY_POSITION,
                LockScreenWidgetsLayout.KEY_SIZE,
                LockScreenWidgetsLayout.KEY_TINT,
                LockScreenWidgetsLayout.KEY_HIDE_AOD,
                LockScreenWidgetsLayout.KEY_SECURE,
                LockScreenWidgetsLayout.KEY_HAPTICS,
                GlassSettings.MATERIAL,
                GlassSettings.SOLID_IN_BATTERY_SAVER,
                NowBarSettings.KEY_ENABLED,
                NowBarSettings.KEY_MUSIC,
                NowBarSettings.KEY_ABOVE_FINGERPRINT,
            )

        private fun removeDoubleQuotes(value: String?): String? {
            if (value == null) return null
            val len = value.length
            return if (len > 1 && value[0] == '"' && value[len - 1] == '"') {
                value.substring(1, len - 1)
            } else {
                value
            }
        }
    }
}
