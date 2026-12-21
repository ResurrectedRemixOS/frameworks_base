/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-FileCopyrightText: 2024 the risingOS Android Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.systemui.lockscreen

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.os.PowerManager
import android.os.SystemClock
import android.os.UserHandle
import android.provider.Settings
import android.view.View
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.android.internal.util.catalyxx.GlassSettings
import com.android.internal.widget.LockPatternUtils
import com.android.internal.widget.LockPatternUtils.StrongAuthTracker.STRONG_AUTH_REQUIRED_AFTER_BOOT
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.glass.data.repository.GlassRepository
import com.android.systemui.glass.data.repository.GlassRim
import com.android.systemui.keyguard.domain.interactor.KeyguardInteractor
import com.android.systemui.keyguard.domain.interactor.KeyguardTransitionInteractor
import com.android.systemui.keyguard.shared.model.DozeStateModel
import com.android.systemui.keyguard.shared.model.KeyguardState
import com.android.systemui.keyguard.ui.viewmodel.KeyguardQuickAffordancesCombinedViewModel
import com.android.systemui.keyguard.ui.viewmodel.KeyguardQuickAffordancesCombinedViewModelModule.Companion.LOCKSCREEN_INSTANCE
import com.android.systemui.lifecycle.repeatWhenAttached
import com.android.systemui.minmode.MinModeManager
import com.android.systemui.plugins.ActivityStarter
import com.android.systemui.plugins.FalsingManager
import com.android.systemui.rr.lockwidgets.render.LockBoardItem
import com.android.systemui.rr.lockwidgets.render.LockWidgetBoard
import com.android.systemui.rr.lockwidgets.render.LockWidgetSpec
import com.android.systemui.rr.lockwidgets.render.TileInteractionListener
import com.android.systemui.settings.UserTracker
import com.android.systemui.statusbar.KeyguardIndicationController
import com.android.systemui.statusbar.policy.ConfigurationController
import com.android.systemui.statusbar.policy.KeyguardStateController
import com.android.systemui.window.domain.interactor.WindowRootViewBlurInteractor
import com.google.android.msdl.data.model.MSDLToken
import com.google.android.msdl.domain.MSDLPlayer
import java.util.Optional
import java.util.concurrent.TimeUnit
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
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class LockScreenWidgetsController
private constructor(private val context: Context, private val deps: Factory) {

    @SysUISingleton
    class Factory
    @Inject
    constructor(
        internal val activityStarter: ActivityStarter,
        internal val configurationController: ConfigurationController,
        internal val falsingManager: FalsingManager,
        internal val glassRepository: GlassRepository,
        internal val indicationController: KeyguardIndicationController,
        internal val keyguardInteractor: KeyguardInteractor,
        @Named(LOCKSCREEN_INSTANCE)
        internal val quickAffordances: KeyguardQuickAffordancesCombinedViewModel,
        internal val keyguardStateController: KeyguardStateController,
        internal val keyguardTransitionInteractor: KeyguardTransitionInteractor,
        internal val lockPatternUtils: LockPatternUtils,
        internal val minModeManager: Optional<MinModeManager>,
        internal val msdlPlayer: MSDLPlayer,
        internal val userTracker: UserTracker,
        internal val widgets: LockWidgetFactory,
        internal val windowRootViewBlurInteractor: WindowRootViewBlurInteractor,
        @Application internal val scope: CoroutineScope,
        @Background internal val background: CoroutineDispatcher,
    ) {
        fun create(context: Context) = LockScreenWidgetsController(context, this)
    }

    private data class Listening(val awake: Boolean, val ids: Set<String>)

    private val power = context.getSystemService(PowerManager::class.java)
    private val widgets = HashMap<String, LockWidget>()
    private val states = HashMap<LockBoardItem, LockWidgetSpec?>()
    private val triggered = HashMap<String, Long>()

    private var boundView: LockScreenWidgets? = null
    private var onLayoutChangedListener: (() -> Unit)? = null
    private var settings = LockWidgetSettings()
    private var glassPlaceOn = false
    private var glassBlurScale = 1f
    private var glassRim: GlassRim? = null
    private var powerSaveMode = power?.isPowerSaveMode == true
    private var dozing = false
    private var inMinMode = false

    private val host =
        object : LockWidgetHost {
            override val context = this@LockScreenWidgetsController.context

            override val settings: LockWidgetSettings
                get() = this@LockScreenWidgetsController.settings

            override fun changed(widget: LockWidget) {
                if (widgets[widget.id] !== widget) return
                states.keys.removeAll { it.id == widget.id }
                pushStateToView()
            }

            override fun toggled(widget: LockWidget, active: Boolean) {
                boundView?.animateToggled(widget.id, active)
                play(if (active) MSDLToken.SWITCH_ON else MSDLToken.SWITCH_OFF)
            }

            override fun blocked(widget: LockWidget) {
                boundView?.animateBlocked(widget.id)
                play(MSDLToken.FAILURE)
            }

            override fun tick() = play(MSDLToken.TAP_MEDIUM_EMPHASIS)

            override fun locked(): Boolean =
                deps.keyguardStateController.isMethodSecure &&
                    !deps.keyguardStateController.canDismissLockScreen()

            override fun unlocked(widget: LockWidget, always: Boolean, action: () -> Unit) {
                if (!(always || settings.secure) || !locked()) {
                    action()
                    return
                }
                blocked(widget)
                deps.indicationController.showTransientIndication(widget.unlockHint)
                dismissed(action)
            }

            override fun dismissed(action: () -> Unit) =
                deps.activityStarter.dismissKeyguardThenExecute(
                    {
                        action()
                        false
                    },
                    null,
                    true,
                )

            override fun open(intent: Intent, overLockscreen: Boolean) {
                val firstUnlock =
                    deps.lockPatternUtils.getStrongAuthForUser(deps.userTracker.userId) ==
                        STRONG_AUTH_REQUIRED_AFTER_BOOT
                if (overLockscreen && !firstUnlock) {
                    deps.activityStarter.startActivity(intent, true, null, true)
                } else {
                    deps.activityStarter.postStartActivityDismissingKeyguard(intent, 0)
                }
            }

            override fun open(intent: PendingIntent) =
                deps.activityStarter.postStartActivityDismissingKeyguard(intent)

            override fun launch(block: suspend CoroutineScope.() -> Unit): Job =
                deps.scope.launch(block = block)

            override fun background(block: () -> Unit) {
                deps.scope.launch(deps.background) { block() }
            }

            override suspend fun <T> io(block: () -> T): T =
                withContext(deps.background) { block() }
        }

    private val interactions =
        object : TileInteractionListener {
            override fun onTileClick(spec: LockWidgetSpec, part: Int, view: View) {
                if (!canHandleTap(longTap = false)) return
                widgets[spec.type]?.onClick(part, view)
            }

            override fun onTileLongClick(spec: LockWidgetSpec, view: View): Boolean {
                if (!canHandleTap(longTap = true)) return true
                play(MSDLToken.LONG_PRESS)
                if (widgets[spec.type]?.onLongClick(view) != true) {
                    host.open(deps.widgets.settingsPage(LockWidgetFactory.ACTION_LOCK_WIDGETS))
                }
                return true
            }

            override fun onTileLevel(spec: LockWidgetSpec, level: Float, done: Boolean) {
                if (!done && (dozing || boundView?.isInteractiveAlpha() != true)) return
                widgets[spec.type]?.onLevel(level, done)
            }
        }

    fun setOnLayoutChangedListener(listener: (() -> Unit)?) {
        onLayoutChangedListener = listener
    }

    fun bind(view: LockScreenWidgets): DisposableHandle {
        boundView = view
        view.setTileInteractionListener(interactions)
        val handle =
            view.repeatWhenAttached { repeatOnLifecycle(Lifecycle.State.STARTED) { collect(view) } }
        return DisposableHandle {
            handle.dispose()
            if (boundView === view) {
                view.setTileInteractionListener(null)
                boundView = null
            }
            context.mainExecutor.execute { if (boundView == null) syncWidgets(emptySet()) }
        }
    }

    private fun CoroutineScope.collect(view: LockScreenWidgets) {
        val keyguard = deps.keyguardInteractor
        val settingsFlow = observeSettings().shareIn(this, SharingStarted.WhileSubscribed(), 1)
        val foreground =
            if (deps.minModeManager.isPresent) {
                deps.minModeManager.get().isMinModeInForegroundFlow
            } else {
                flowOf(false)
            }
        val minMode =
            combine(
                    foreground,
                    keyguard.dozeTransitionModel.map { it.to == DozeStateModel.DOZE_AOD_MINMODE },
                ) { inForeground, dozeMinMode ->
                    inForeground || dozeMinMode
                }
                .distinctUntilChanged()

        launch {
            var layoutKey: List<Any>? = null
            settingsFlow.collect { next ->
                settings = next
                states.clear()
                syncWidgets(if (next.enabled) next.ids() else emptySet())
                pushStateToView()
                val nextKey = next.layoutKey()
                if (layoutKey != null && layoutKey != nextKey) onLayoutChangedListener?.invoke()
                layoutKey = nextKey
            }
        }

        launch {
            combine(keyguard.isDozing, minMode, ::Pair).distinctUntilChanged().collect {
                (isDozing, isMinMode) ->
                if (isDozing && !dozing) {
                    widgets.values.forEach { it.onDoze() }
                    view.showPage(0, false)
                }
                if (isDozing != dozing) states.clear()
                dozing = isDozing
                inMinMode = isMinMode
                pushStateToView()
            }
        }

        launch { keyguard.dozeAmount.collect { view.setKeyguardDozeAmount(it) } }

        launch { deps.quickAffordances.transitionAlpha.collect { view.setWidgetsTransitionAlpha(it) } }

        launch {
            combine(
                    deps.glassRepository.isOn(GlassSettings.PLACE_LOCKSCREEN),
                    deps.glassRepository.blurScale(GlassSettings.PLACE_LOCKSCREEN),
                    deps.glassRepository.rim(GlassSettings.PLACE_LOCKSCREEN),
                    ::Triple,
                )
                .distinctUntilChanged()
                .collect { (isOn, scale, rim) ->
                    glassPlaceOn = isOn
                    glassBlurScale = scale
                    glassRim = rim
                    pushStateToView()
                }
        }

        launch {
            combine(
                    deps.windowRootViewBlurInteractor.isBlurCurrentlySupported,
                    deps.glassRepository.isOn(GlassSettings.PLACE_LOCKSCREEN),
                    deps.keyguardTransitionInteractor.startedKeyguardTransitionStep.map {
                        it.to !in NO_BLUR
                    },
                    keyguard.isDozing,
                    minMode,
                ) { supported, placeOn, allowed, isDozing, isMinMode ->
                    supported && placeOn && allowed && !isDozing && !isMinMode
                }
                .distinctUntilChanged()
                .collect { view.setBlurActive(it) }
        }

        launch {
            val lit =
                combine(keyguard.isAodAvailable, keyguard.isPulsing) { aod, pulse -> aod || pulse }
            combine(
                    keyguard.isKeyguardVisible,
                    keyguard.isDozing,
                    minMode,
                    lit,
                    settingsFlow,
                ) { visible, isDozing, isMinMode, isLit, current ->
                    when {
                        !visible || !current.enabled || isMinMode -> Listening(false, emptySet())
                        !isDozing -> Listening(true, current.ids())
                        current.infoOnAod && isLit -> Listening(false, current.aodIds())
                        else -> Listening(false, emptySet())
                    }
                }
                .distinctUntilChanged()
                .collectLatest { if (it.ids.isNotEmpty()) listen(it) }
        }
    }

    private fun LockWidgetSettings.ids(): Set<String> =
        pages.flatten().mapTo(HashSet()) { it.id }.apply { if (hasSmartSlot()) addAll(SMART) }

    private fun LockWidgetSettings.aodIds(): Set<String> =
        pages.first().mapTo(HashSet()) { it.id }.apply {
            if (hasSmartSlot()) addAll(SMART)
            retainAll(LockWidgetBoard::isInfo)
        }

    private fun LockWidgetSettings.hasSmartSlot(): Boolean =
        smart && pages.first().any { it.size == LockWidgetBoard.WIDE }

    private fun syncWidgets(ids: Set<String>) {
        val dropped = widgets.keys - ids
        for (id in dropped) {
            widgets.remove(id)?.release()
            triggered.remove(id)
            states.keys.removeAll { it.id == id }
        }
        ids.forEach(::widget)
    }

    private fun widget(id: String): LockWidget? =
        widgets[id] ?: deps.widgets.create(id, host)?.also { widgets[id] = it }

    private suspend fun listen(listening: Listening) = coroutineScope {
        refreshStates()
        launch { observeUnlocked() }
        if (listening.awake) {
            launch { observeConfiguration() }
            launch { observePowerSaveMode() }
        }
        for (id in listening.ids) {
            val widget = widget(id) ?: continue
            launch { widget.listen() }
            launch { widget.load() }
        }
        launch {
            minutes(listening.awake).collect { minute ->
                refreshStates()
                for (id in listening.ids) {
                    val widget = widgets[id] ?: continue
                    val every =
                        if (listening.awake) widget.reloadMinutes
                        else widget.reloadMinutes.coerceAtLeast(AOD_RELOAD_MINUTES)
                    if (widget.reloadMinutes > 0 && minute % every == 0L) launch { widget.load() }
                }
            }
        }
        Unit
    }

    private fun minutes(awake: Boolean): Flow<Long> {
        val ticks =
            if (awake) {
                callbackFlow<Unit> {
                    val receiver =
                        object : BroadcastReceiver() {
                            override fun onReceive(context: Context, intent: Intent) {
                                trySend(Unit)
                            }
                        }
                    val filter = IntentFilter(Intent.ACTION_TIME_TICK)
                    filter.addAction(Intent.ACTION_TIME_CHANGED)
                    filter.addAction(Intent.ACTION_TIMEZONE_CHANGED)
                    context.registerReceiver(receiver, filter)
                    awaitClose { context.unregisterReceiver(receiver) }
                }
            } else {
                deps.keyguardInteractor.dozeTimeTick.map {}
            }
        return ticks.map { TimeUnit.MILLISECONDS.toMinutes(System.currentTimeMillis()) }
    }

    private fun observeSettings(): Flow<LockWidgetSettings> =
        callbackFlow<Unit> {
                val observer =
                    object : ContentObserver(null) {
                        override fun onChange(selfChange: Boolean) {
                            trySend(Unit)
                        }
                    }
                val resolver = context.contentResolver
                for (key in LockWidgetSettings.KEYS) {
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
                deps.userTracker.addCallback(userCallback, context.mainExecutor)
                trySend(Unit)
                awaitClose {
                    resolver.unregisterContentObserver(observer)
                    deps.userTracker.removeCallback(userCallback)
                }
            }
            .conflate()
            .map { LockWidgetSettings.read(context.contentResolver) }
            .flowOn(deps.background)
            .distinctUntilChanged()

    private suspend fun observeConfiguration() {
        val listener =
            object : ConfigurationController.ConfigurationListener {
                override fun onUiModeChanged() = refresh()

                override fun onThemeChanged() = refresh()

                override fun onLocaleListChanged() = refreshStates()

                private fun refresh() {
                    boundView?.refreshTheme()
                }
            }
        deps.configurationController.addCallback(listener)
        try {
            awaitCancellation()
        } finally {
            deps.configurationController.removeCallback(listener)
        }
    }

    private suspend fun observeUnlocked() {
        val callback =
            object : KeyguardStateController.Callback {
                override fun onUnlockedChanged() = refreshStates()
            }
        deps.keyguardStateController.addCallback(callback)
        try {
            awaitCancellation()
        } finally {
            deps.keyguardStateController.removeCallback(callback)
        }
    }

    private suspend fun observePowerSaveMode() {
        fun sync() {
            val next = power?.isPowerSaveMode == true
            if (powerSaveMode == next) return
            powerSaveMode = next
            pushStateToView()
        }
        val receiver =
            object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) = sync()
            }
        context.registerReceiver(
            receiver,
            IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED),
        )
        try {
            sync()
            awaitCancellation()
        } finally {
            context.unregisterReceiver(receiver)
        }
    }

    private fun refreshStates() {
        states.clear()
        pushStateToView()
    }

    private fun stateOf(item: LockBoardItem): LockWidgetSpec? {
        if (item !in states) states[item] = widgets[item.id]?.state(item.size)
        return states[item]
    }

    private fun smartSource(page: List<LockBoardItem>): String? {
        val now = SystemClock.uptimeMillis()
        for (id in SMART) {
            if (widgets[id]?.trigger == true) triggered.putIfAbsent(id, now) else triggered.remove(id)
        }
        return SMART.filter { id ->
                id in triggered &&
                    page.none { it.id == id } &&
                    (!dozing || LockWidgetBoard.isInfo(id))
            }
            .maxByOrNull { triggered.getValue(it) }
    }

    private fun buildSpecs(): List<LockWidgetSpec> {
        val out = ArrayList<LockWidgetSpec>()
        settings.pages.forEachIndexed { page, items ->
            val smart =
                if (page == 0 && settings.hasSmartSlot()) {
                    items.indexOfFirst { it.size == LockWidgetBoard.WIDE }
                } else {
                    -1
                }
            val source = if (smart >= 0) smartSource(items) else null
            items.forEachIndexed { index, item ->
                val swapped =
                    if (index == smart && source != null) {
                        stateOf(LockBoardItem(source, LockWidgetBoard.WIDE))
                    } else {
                        null
                    }
                val spec = swapped ?: stateOf(item) ?: return@forEachIndexed
                out.add(spec.copy(slotIndex = out.size, key = "$page/${item.id}", page = page))
            }
        }
        return out
    }

    private fun pushStateToView() {
        val view = boundView ?: return
        val specs = if (settings.enabled) buildSpecs() else emptyList()
        val glass =
            GlassRenderState(
                material = settings.glassMaterial,
                placeOn = glassPlaceOn,
                blurScale = glassBlurScale,
                rim = glassRim,
                powerSaveMode = powerSaveMode,
                solidInBatterySaver = settings.solidInBatterySaver,
            )
        view.updateState(settings, specs, glass, dozing, inMinMode)
        syncLayout(specs)
    }

    private fun syncLayout(specs: List<LockWidgetSpec>) {
        val shown = specs.mapTo(HashSet()) { it.key }
        val hidden = HashSet<String>()
        var rows = 0
        settings.pages.forEachIndexed { page, items ->
            val (visible, gone) = items.partition { "$page/${it.id}" in shown }
            gone.mapTo(hidden) { it.id }
            rows = maxOf(rows, LockWidgetBoard.pack(visible).rows.size)
        }
        val changed = LockScreenWidgetsLayout.hiddenIds != hidden
        LockScreenWidgetsLayout.hiddenIds = hidden
        LockScreenWidgetsLayout.smallClock.value =
            settings.enabled && rows >= LockWidgetBoard.MAX_ROWS
        if (changed && settings.enabled) onLayoutChangedListener?.invoke()
    }

    private fun canHandleTap(longTap: Boolean): Boolean {
        if (dozing || boundView?.isInteractiveAlpha() != true) return false
        return if (longTap) {
            !deps.falsingManager.isFalseLongTap(FalsingManager.LOW_PENALTY)
        } else {
            !deps.falsingManager.isFalseTap(FalsingManager.LOW_PENALTY)
        }
    }

    private fun play(token: MSDLToken) {
        if (settings.haptics) deps.msdlPlayer.playToken(token)
    }

    private companion object {
        val SMART = listOf("media", "battery", "devices", "event", "alarm")
        val NO_BLUR =
            setOf(
                KeyguardState.GONE,
                KeyguardState.OCCLUDED,
                KeyguardState.DREAMING,
                KeyguardState.AOD,
                KeyguardState.DOZING,
            )
        const val AOD_RELOAD_MINUTES = 5
    }
}
