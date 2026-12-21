/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.systemui.lockscreen

import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.service.quicksettings.Tile
import android.view.View
import com.android.systemui.animation.Expandable
import com.android.systemui.plugins.qs.QSTile
import com.android.systemui.qs.pipeline.domain.interactor.CurrentTilesInteractor
import com.android.systemui.qs.pipeline.shared.TileSpec
import com.android.systemui.qs.tileimpl.SubtitleArrayMapping
import com.android.systemui.rr.lockwidgets.render.LockWidgetBoard
import com.android.systemui.rr.lockwidgets.render.LockWidgetIcons
import com.android.systemui.rr.lockwidgets.render.LockWidgetSpec
import com.android.systemui.settings.UserTracker
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

internal class QsTileWidget(
    id: String,
    host: LockWidgetHost,
    private val tiles: CurrentTilesInteractor,
    private val users: UserTracker,
) : LockWidget(id, host) {

    private val name = id.removePrefix(LockWidgetBoard.QS_PREFIX)
    private val spec = TileSpec.create(name)
    private var owned: QSTile? = null
    private var tile: QSTile? = null
    private var state: QSTile.State? = null
    private var icon: Drawable? = null
    private var missing = spec is TileSpec.Invalid
    private var clicked = 0L
    private var dropping: Job? = null

    override suspend fun listen(): Unit = coroutineScope {
        if (spec is TileSpec.Invalid) return@coroutineScope
        dropping?.cancel()
        try {
            tiles.currentTiles
                .map { list -> list.firstOrNull { it.spec == spec }?.tile }
                .distinctUntilChanged()
                .collectLatest { shared ->
                    if (shared != null) drop()
                    follow(shared ?: own())
                }
        } finally {
            if (spec is TileSpec.CustomTileSpec) {
                dropping =
                    host.launch {
                        delay(DROP_MILLIS)
                        drop()
                    }
            }
        }
    }

    private suspend fun follow(next: QSTile?): Unit = coroutineScope {
        tile = next
        missing = next == null
        if (next == null) {
            changed()
            return@coroutineScope
        }
        val callback =
            QSTile.Callback { source ->
                val copy = source.copy()
                launch { update(copy) }
            }
        next.addCallback(callback)
        next.setListening(this@QsTileWidget, true)
        try {
            awaitCancellation()
        } finally {
            next.removeCallback(callback)
            next.setListening(this@QsTileWidget, false)
        }
    }

    private fun update(next: QSTile.State) {
        val before = state?.state
        state = next
        icon =
            if (LockWidgetIcons.has(id)) null
            else (next.icon ?: next.iconSupplier?.get())?.getInvisibleDrawable(context)
        changed()
        val active = next.state == Tile.STATE_ACTIVE
        val flipped = before != null && (before == Tile.STATE_ACTIVE) != active
        if (flipped && SystemClock.uptimeMillis() - clicked < FLIP_MILLIS) {
            clicked = 0L
            host.toggled(this, active)
        }
    }

    private fun own(): QSTile? {
        val now = owned
        if (now != null && !now.isDestroyed && now.currentTileUser == users.userId) return now
        drop()
        val next = tiles.createTileSync(spec) ?: return null
        if (!next.isAvailable) {
            next.destroy()
            return null
        }
        owned = next
        return next
    }

    private fun drop() {
        val old = owned ?: return
        owned = null
        if (tile === old) tile = null
        old.removeCallbacks()
        old.destroy()
    }

    override fun release() {
        dropping?.cancel()
        drop()
    }

    override fun state(size: Int): LockWidgetSpec? {
        if (missing) return null
        val now = state ?: return tile(size, "", iconKey = id)
        val active = now.state == Tile.STATE_ACTIVE
        val detail =
            now.getSecondaryLabel(
                    now.getStateText(SubtitleArrayMapping.getSubtitleId(name), context.resources)
                )
                ?.toString()
                .orEmpty()
        return tile(
            size,
            now.label?.toString().orEmpty(),
            detail.ifBlank { onOff(active) },
            active = active,
            available = now.state != Tile.STATE_UNAVAILABLE,
            iconKey = if (icon == null) id else "",
            icon = icon,
        )
    }

    override fun onClick(part: Int, view: View) {
        val target = tile ?: return
        if (state?.state == Tile.STATE_UNAVAILABLE) {
            host.blocked(this)
            return
        }
        host.unlocked(this, always = name in ASK_FIRST) {
            clicked = SystemClock.uptimeMillis()
            target.click(Expandable.fromView(view))
        }
    }

    override fun onLongClick(view: View): Boolean {
        val target = tile ?: return false
        if (state?.handlesLongClick != true) return false
        target.longClick(Expandable.fromView(view))
        return true
    }

    private companion object {
        val ASK_FIRST = setOf("airplane", "location", "nfc", "vpn")
        const val DROP_MILLIS = 10_000L
        const val FLIP_MILLIS = 2_000L
    }
}
