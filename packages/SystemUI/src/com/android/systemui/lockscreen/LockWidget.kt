/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.systemui.lockscreen

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Drawable
import android.view.View
import androidx.annotation.StringRes
import com.android.systemui.res.R
import com.android.systemui.rr.lockwidgets.render.LockWidgetBoard
import com.android.systemui.rr.lockwidgets.render.LockWidgetContent
import com.android.systemui.rr.lockwidgets.render.LockWidgetSpec
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job

internal interface LockWidgetHost {
    val context: Context
    val settings: LockWidgetSettings

    fun changed(widget: LockWidget)

    fun toggled(widget: LockWidget, active: Boolean)

    fun blocked(widget: LockWidget)

    fun tick()

    fun locked(): Boolean

    fun unlocked(widget: LockWidget, always: Boolean = false, action: () -> Unit)

    fun dismissed(action: () -> Unit)

    fun open(intent: Intent, overLockscreen: Boolean = false)

    fun open(intent: PendingIntent)

    fun launch(block: suspend CoroutineScope.() -> Unit): Job?

    fun background(block: () -> Unit)

    suspend fun <T> io(block: () -> T): T
}

internal abstract class LockWidget(val id: String, protected val host: LockWidgetHost) {

    protected val context: Context
        get() = host.context

    open val reloadMinutes: Int
        get() = 0

    open val trigger: Boolean
        get() = false

    @get:StringRes
    open val unlockHint: Int
        get() = R.string.lockscreen_widgets_unlock_other

    abstract fun state(size: Int): LockWidgetSpec?

    open suspend fun load() {}

    open suspend fun listen() {}

    open fun onDoze() {}

    open fun onClick(part: Int, view: View) {}

    open fun onLongClick(view: View): Boolean = false

    open fun onLevel(level: Float, done: Boolean) {}

    open fun release() {}

    protected fun changed() = host.changed(this)

    protected fun text(@StringRes id: Int, vararg args: Any): String = context.getString(id, *args)

    protected fun onOff(on: Boolean): String =
        text(if (on) R.string.switch_bar_on else R.string.switch_bar_off)

    protected fun duration(millis: Long): String {
        val minutes = TimeUnit.MILLISECONDS.toMinutes(millis + 59_999L).coerceAtLeast(1L)
        val hours = minutes / 60
        val rest = minutes % 60
        return when {
            hours == 0L -> text(R.string.lock_widgets_minutes, minutes)
            rest == 0L -> text(R.string.lock_widgets_hours, hours)
            else -> text(R.string.lock_widgets_hours_minutes, hours, rest)
        }
    }

    protected fun tile(
        size: Int,
        label: String,
        state: String = "",
        active: Boolean = false,
        available: Boolean = true,
        iconKey: String = id,
        icon: Drawable? = null,
        preserveIconColor: Boolean = false,
        trailing: String = "",
        content: LockWidgetContent = LockWidgetContent.Plain,
    ) =
        LockWidgetSpec(
            slotIndex = 0,
            type = id,
            size = size,
            label = label,
            stateText = state,
            trailing = trailing,
            active = active,
            available = available,
            icon = icon,
            iconKey = iconKey,
            preserveIconColor = preserveIconColor,
            info = LockWidgetBoard.isInfo(id),
            content = content,
            visible = true,
        )
}
