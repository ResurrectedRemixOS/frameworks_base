/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.systemui.lockscreen

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionLegacyHelper
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.KeyEvent
import android.view.View
import androidx.lifecycle.Observer
import com.android.internal.jank.InteractionJankMonitor
import com.android.systemui.animation.DialogCuj
import com.android.systemui.animation.Expandable
import com.android.systemui.brightness.domain.interactor.BrightnessPolicyEnforcementInteractor
import com.android.systemui.brightness.domain.interactor.ScreenBrightnessInteractor
import com.android.systemui.brightness.domain.model.GammaBrightness
import com.android.systemui.flashlight.domain.interactor.FlashlightInteractor
import com.android.systemui.flashlight.shared.model.FlashlightModel
import com.android.systemui.media.dialog.MediaOutputDialogManager
import com.android.systemui.res.R
import com.android.systemui.rr.lockwidgets.render.LockWidgetBoard
import com.android.systemui.rr.lockwidgets.render.LockWidgetContent
import com.android.systemui.rr.lockwidgets.render.LockWidgetSpec
import com.android.systemui.rr.lockwidgets.render.LockWidgetTileView
import com.android.systemui.rr.lockwidgets.render.TileInteractionListener.Companion.PART_ICON
import com.android.systemui.rr.lockwidgets.render.TileInteractionListener.Companion.PART_NEXT
import com.android.systemui.rr.lockwidgets.render.TileInteractionListener.Companion.PART_PLAY
import com.android.systemui.rr.lockwidgets.render.TileInteractionListener.Companion.PART_PREVIOUS
import com.android.systemui.rr.media.MediaArt
import com.android.systemui.statusbar.policy.FlashlightController
import com.android.systemui.util.RingerModeTracker
import com.android.systemui.util.policy.PolicyRestriction
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

internal class MediaWidget(
    host: LockWidgetHost,
    private val outputDialog: MediaOutputDialogManager,
) : LockWidget("media", host) {

    private var controller: MediaController? = null
    private var playing = false
    private var title: String? = null
    private var artist: String? = null
    private var art: Bitmap? = null
    private var artKey: String? = null

    override val trigger: Boolean
        get() = playing && !host.settings.nowBarShowsMusic

    override suspend fun listen(): Unit = coroutineScope {
        val manager =
            context.getSystemService(MediaSessionManager::class.java) ?: return@coroutineScope
        val handler = Handler(Looper.getMainLooper())
        val controllers = ArrayList<MediaController>()

        fun update() {
            val selected =
                controllers.firstOrNull { it.playbackState?.isActive == true }
                    ?: controllers.firstOrNull {
                        it.playbackState?.state == PlaybackState.STATE_PAUSED
                    }
                    ?: controllers.firstOrNull { it.metadata != null }
            controller = selected
            playing = selected?.playbackState?.isActive == true
            val meta = selected?.metadata
            title =
                meta.first(MediaMetadata.METADATA_KEY_TITLE, MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
            artist =
                meta.first(
                    MediaMetadata.METADATA_KEY_ARTIST,
                    MediaMetadata.METADATA_KEY_ALBUM_ARTIST,
                    MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE,
                )
            val raw =
                meta?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
                    ?: meta?.getBitmap(MediaMetadata.METADATA_KEY_ART)
                    ?: meta?.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
            val key = if (raw != null) MediaArt.key(selected?.packageName, meta!!, raw) else null
            if (key == null) {
                art = null
                artKey = null
            } else if (key != artKey) {
                artKey = key
                launch {
                    val scaled = host.io { scale(raw!!) }
                    if (artKey == key) {
                        art = scaled
                        changed()
                    }
                }
            }
            changed()
        }

        lateinit var callback: MediaController.Callback
        fun replace(sessions: List<MediaController>) {
            controllers.forEach { it.unregisterCallback(callback) }
            controllers.clear()
            controllers.addAll(sessions)
            controllers.forEach { it.registerCallback(callback, handler) }
            update()
        }

        suspend fun sessions(): List<MediaController> =
            host.io {
                try {
                    manager.getActiveSessions(null)
                } catch (_: SecurityException) {
                    emptyList()
                }
            }

        callback =
            object : MediaController.Callback() {
                override fun onMetadataChanged(metadata: MediaMetadata?) = update()

                override fun onPlaybackStateChanged(state: PlaybackState?) = update()

                override fun onSessionDestroyed() {
                    launch { replace(sessions()) }
                }
            }
        val listener =
            MediaSessionManager.OnActiveSessionsChangedListener { replace(it ?: emptyList()) }
        manager.addOnActiveSessionsChangedListener(listener, null, handler)
        try {
            replace(sessions())
            awaitCancellation()
        } finally {
            manager.removeOnActiveSessionsChangedListener(listener)
            controllers.forEach { it.unregisterCallback(callback) }
            controllers.clear()
        }
    }

    private fun MediaMetadata?.first(vararg keys: String): String? =
        keys.firstNotNullOfOrNull { key -> this?.getString(key)?.takeIf { it.isNotBlank() } }

    private fun scale(raw: Bitmap): Bitmap =
        try {
            val factor = ART_PX.toFloat() / max(raw.width, raw.height)
            if (factor >= 1f) {
                raw
            } else {
                Bitmap.createScaledBitmap(
                    raw,
                    (raw.width * factor).roundToInt().coerceAtLeast(1),
                    (raw.height * factor).roundToInt().coerceAtLeast(1),
                    true,
                )
            }
        } catch (_: RuntimeException) {
            raw
        }

    override fun state(size: Int): LockWidgetSpec? {
        if (host.settings.nowBarShowsMusic) return null
        val action =
            text(
                if (playing) R.string.controls_media_button_pause
                else R.string.controls_media_button_play
            )
        if (size == LockWidgetBoard.CIRCLE || size == LockWidgetBoard.PILL) {
            return tile(
                size,
                title ?: action,
                artist.orEmpty(),
                active = playing,
                iconKey = if (playing) "pause" else "play",
            )
        }
        return tile(
            size,
            title ?: text(R.string.lock_widgets_no_music),
            artist.orEmpty(),
            iconKey = "music",
            content =
                LockWidgetContent.Music(
                    art,
                    playing,
                    listOf(
                        text(R.string.controls_media_button_prev),
                        action,
                        text(R.string.controls_media_button_next),
                    ),
                ),
        )
    }

    override fun onClick(part: Int, view: View) {
        val player = (view as? LockWidgetTileView)?.spec?.content is LockWidgetContent.Music
        when {
            !player || part == PART_PLAY -> toggle()
            part == PART_PREVIOUS -> send(KeyEvent.KEYCODE_MEDIA_PREVIOUS) { it.skipToPrevious() }
            part == PART_NEXT -> send(KeyEvent.KEYCODE_MEDIA_NEXT) { it.skipToNext() }
            else -> openPlayer()
        }
    }

    private fun toggle() {
        val next = !playing
        send(if (next) KeyEvent.KEYCODE_MEDIA_PLAY else KeyEvent.KEYCODE_MEDIA_PAUSE) {
            if (next) it.play() else it.pause()
        }
        host.toggled(this, next)
    }

    private fun send(keycode: Int, action: (MediaController.TransportControls) -> Unit) {
        val target = controller
        host.background {
            if (target != null) {
                action(target.transportControls)
                return@background
            }
            val helper = MediaSessionLegacyHelper.getHelper(context) ?: return@background
            val now = SystemClock.uptimeMillis()
            val down = KeyEvent(now, now, KeyEvent.ACTION_DOWN, keycode, 0)
            helper.sendMediaButtonEvent(down, true)
            helper.sendMediaButtonEvent(KeyEvent.changeAction(down, KeyEvent.ACTION_UP), true)
        }
    }

    private fun openPlayer() {
        val target = controller ?: return
        host.background {
            val pending = target.sessionActivity
            val intent = context.packageManager.getLaunchIntentForPackage(target.packageName)
            host.launch {
                if (pending != null) host.open(pending) else if (intent != null) host.open(intent)
            }
        }
    }

    override fun onLongClick(view: View): Boolean {
        val pkg = controller?.packageName?.takeIf { it.isNotEmpty() } ?: return false
        val transition =
            Expandable.fromView(view)
                .dialogTransitionController(
                    cuj =
                        DialogCuj(
                            InteractionJankMonitor.CUJ_SHADE_DIALOG_OPEN,
                            MediaOutputDialogManager.INTERACTION_JANK_TAG,
                        )
                )
        outputDialog.createAndShowWithController(pkg, true, transition)
        return true
    }

    private companion object {
        const val ART_PX = 480
    }
}

internal class SoundWidget(
    host: LockWidgetHost,
    private val tracker: RingerModeTracker,
    private val audio: AudioManager,
    hasVibrator: Boolean,
) : LockWidget("sound", host) {

    private val modes =
        listOfNotNull(
            AudioManager.RINGER_MODE_NORMAL,
            AudioManager.RINGER_MODE_VIBRATE.takeIf { hasVibrator },
            AudioManager.RINGER_MODE_SILENT,
        )
    private var mode = AudioManager.RINGER_MODE_NORMAL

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

    override fun state(size: Int): LockWidgetSpec =
        tile(
            size,
            text(R.string.qs_sound_tile_label),
            text(ringerName(mode)),
            content =
                LockWidgetContent.Segments(
                    modes.map(::ringerGlyph),
                    modes.map { text(ringerName(it)) },
                    modes.indexOf(mode),
                ),
        )

    override fun onClick(part: Int, view: View) {
        val next = modes.getOrNull(part) ?: return
        if (next == mode) return
        mode = next
        changed()
        host.background { audio.ringerModeInternal = next }
        host.tick()
    }

    override fun onLongClick(view: View): Boolean {
        host.background { audio.showVolumePanel() }
        return true
    }
}

internal class BrightnessWidget(
    host: LockWidgetHost,
    private val interactor: ScreenBrightnessInteractor,
    private val policy: BrightnessPolicyEnforcementInteractor,
) : LockWidget("brightness", host) {

    private val low = interactor.minGammaBrightness.value
    private val high = interactor.maxGammaBrightness.value
    private var fraction = 0f
    private var auto = false
    private var restricted = false

    override suspend fun listen() {
        combine(
                interactor.gammaBrightness,
                interactor.isAutoBrightnessEnabledFlow,
                policy.brightnessPolicyRestriction,
            ) { value, automatic, restriction ->
                Triple(value.value, automatic, restriction is PolicyRestriction.Restricted)
            }
            .collect { (value, automatic, blocked) ->
                fraction = (value - low).toFloat() / (high - low)
                auto = automatic
                restricted = blocked
                changed()
            }
    }

    override fun state(size: Int): LockWidgetSpec {
        val percent = text(R.string.lock_widgets_percent, (fraction * 100f).roundToInt())
        return tile(
            size,
            text(R.string.lock_widgets_brightness),
            if (auto) text(R.string.lock_widgets_auto, percent) else percent,
            available = !restricted,
            iconKey = "bright",
            content = LockWidgetContent.Slider(fraction),
        )
    }

    override fun onClick(part: Int, view: View) {
        if (part != PART_ICON) return
        if (restricted) {
            host.blocked(this)
            return
        }
        interactor.toggleBrightnessMode()
        host.tick()
    }

    override fun onLevel(level: Float, done: Boolean) {
        if (restricted) return
        fraction = level
        changed()
        val value = GammaBrightness((low + level * (high - low)).roundToInt())
        host.launch {
            if (done) interactor.setBrightness(value) else interactor.setTemporaryBrightness(value)
        }
    }

    override fun onLongClick(view: View): Boolean {
        host.open(Intent(Settings.ACTION_DISPLAY_SETTINGS))
        return true
    }
}

internal class VolumeWidget(host: LockWidgetHost, private val audio: AudioManager) :
    LockWidget("volume", host) {

    private var level = 0
    private var top = 1
    private var muted = false
    private var wanted = -1
    private var writing: Job? = null

    override suspend fun load() {
        val (now, most, silent) =
            host.io {
                Triple(
                    audio.getStreamVolume(STREAM),
                    audio.getStreamMaxVolume(STREAM),
                    audio.isStreamMute(STREAM),
                )
            }
        level = now
        top = most.coerceAtLeast(1)
        muted = silent
        changed()
    }

    override suspend fun listen(): Unit = coroutineScope {
        val receiver =
            object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    val stream = intent.getIntExtra(AudioManager.EXTRA_VOLUME_STREAM_TYPE, STREAM)
                    if (stream == STREAM) launch { load() }
                }
            }
        val filter = IntentFilter(AudioManager.ACTION_VOLUME_CHANGED)
        filter.addAction(AudioManager.STREAM_MUTE_CHANGED_ACTION)
        filter.addAction(AudioManager.STREAM_DEVICES_CHANGED_ACTION)
        context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        try {
            awaitCancellation()
        } finally {
            context.unregisterReceiver(receiver)
        }
    }

    override fun state(size: Int): LockWidgetSpec {
        val fraction = if (muted) 0f else level.toFloat() / top
        return tile(
            size,
            text(R.string.lock_widgets_volume),
            if (muted) text(R.string.lock_widgets_muted)
            else text(R.string.lock_widgets_percent, (fraction * 100f).roundToInt()),
            iconKey = if (muted || level == 0) "vol_off" else "vol",
            content = LockWidgetContent.Slider(fraction),
        )
    }

    override fun onClick(part: Int, view: View) {
        if (part != PART_ICON) return
        muted = !muted
        changed()
        host.tick()
        host.background { audio.adjustStreamVolume(STREAM, AudioManager.ADJUST_TOGGLE_MUTE, 0) }
    }

    override fun onLevel(level: Float, done: Boolean) {
        val next = (level * top).roundToInt()
        val busy = writing?.isActive == true
        if (next == this.level && !muted && !busy) return
        this.level = next
        muted = false
        changed()
        wanted = next
        if (busy) return
        writing =
            host.launch {
                while (wanted >= 0) {
                    val value = wanted
                    wanted = -1
                    host.io { audio.setStreamVolume(STREAM, value, 0) }
                }
            }
    }

    override fun onLongClick(view: View): Boolean {
        host.background { audio.showVolumePanel() }
        return true
    }

    private companion object {
        const val STREAM = AudioManager.STREAM_MUSIC
    }
}

internal class TorchLevelWidget(
    host: LockWidgetHost,
    private val interactor: FlashlightInteractor,
    private val controller: FlashlightController,
) : LockWidget("torchlevel", host) {

    private var model: FlashlightModel = interactor.state.value

    override suspend fun listen() {
        interactor.state.collect {
            model = it
            changed()
        }
    }

    override fun state(size: Int): LockWidgetSpec {
        val label = text(R.string.quick_settings_flashlight_label)
        val now = model
        if (now !is FlashlightModel.Available.Level) {
            val on = (now as? FlashlightModel.Available)?.enabled ?: controller.isEnabled
            return tile(size, label, onOff(on), active = on)
        }
        val fraction = now.level.toFloat() / now.max.coerceAtLeast(1)
        return tile(
            size,
            label,
            if (now.enabled) text(R.string.lock_widgets_percent, (fraction * 100f).roundToInt())
            else onOff(false),
            active = now.enabled,
            content = LockWidgetContent.Slider(fraction),
        )
    }

    override fun onClick(part: Int, view: View) {
        val next = !((model as? FlashlightModel.Available)?.enabled ?: controller.isEnabled)
        controller.setFlashlight(next)
        host.toggled(this, next)
    }

    override fun onLevel(level: Float, done: Boolean) {
        val now = model as? FlashlightModel.Available.Level ?: return
        val next = (level * now.max).roundToInt()
        if (next == 0) {
            if (!now.enabled) return
            model = now.copy(enabled = false)
            changed()
            controller.setFlashlight(false)
            return
        }
        if (!done && now.enabled && next == now.level) return
        model = now.copy(enabled = true, level = next)
        changed()
        val real = interactor.state.value as? FlashlightModel.Available.Level ?: return
        when {
            !real.enabled && next == real.level -> controller.setFlashlight(true)
            done -> interactor.setLevel(next)
            else -> interactor.setTemporaryLevel(next)
        }
    }
}
