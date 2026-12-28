/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.systemui.lockscreen

import android.content.ContentResolver
import android.content.Context
import android.os.UserHandle
import android.provider.Settings
import com.android.systemui.rr.lockwidgets.render.LockBoardItem
import com.android.systemui.rr.lockwidgets.render.LockWidgetBoard
import com.android.systemui.rr.lockwidgets.render.LockWidgetsGeometry
import kotlinx.coroutines.flow.MutableStateFlow

object LockScreenWidgetsLayout {

    const val KEY_ENABLED = "lockscreen_widgets_enabled"
    const val KEY_BOARD = "lockscreen_widgets_board"
    const val KEY_PAGES = "lockscreen_widgets_pages"
    const val KEY_SHAPE = "lockscreen_widgets_shape"
    const val KEY_SMART = "lockscreen_widgets_smart"
    const val KEY_WORLD = "lockscreen_widgets_world"
    const val KEY_COUNT_DATE = "lockscreen_widgets_count_date"
    const val KEY_COUNT_LABEL = "lockscreen_widgets_count_label"
    const val KEY_STEP_GOAL = "lockscreen_widgets_step_goal"
    const val KEY_MAIN = "lockscreen_widgets"
    const val KEY_EXTRAS = "lockscreen_widgets_extras"
    const val KEY_LAYOUT = "lockscreen_widgets_layout"
    const val KEY_POSITION = "lockscreen_widgets_position"
    const val KEY_TINT = "lockscreen_widgets_tint"
    const val KEY_TRANSPARENCY = "lockscreen_widgets_transparency"
    const val KEY_SIZE = "lockscreen_widgets_size"
    const val KEY_HIDE_AOD = "lockscreen_widgets_hide_aod"
    const val KEY_SECURE = "lockscreen_widgets_secure"
    const val KEY_HAPTICS = "lockscreen_widgets_haptics"

    const val DEFAULT_POSITION = LockWidgetsGeometry.POSITION_UNDER_CLOCK
    const val DEFAULT_TINT = LockWidgetsGeometry.TINT_MONET
    const val DEFAULT_TRANSPARENCY = 60
    const val DEFAULT_SIZE = LockWidgetsGeometry.SIZE_M
    const val DEFAULT_WORLD = "Asia/Tokyo"
    const val DEFAULT_STEP_GOAL = 10_000

    const val POSITION_UNDER_CLOCK = LockWidgetsGeometry.POSITION_UNDER_CLOCK
    const val POSITION_ABOVE_FINGERPRINT = LockWidgetsGeometry.POSITION_ABOVE_FINGERPRINT

    const val ROW_INSET_DP = LockWidgetsGeometry.ROW_INSET_DP
    const val ROW_CLOCK_GAP_DP = LockWidgetsGeometry.ROW_CLOCK_GAP_DP
    const val ROW_SENSOR_GAP_DP = LockWidgetsGeometry.ROW_SENSOR_GAP_DP
    const val ROW_NOWBAR_GAP_DP = LockWidgetsGeometry.ROW_NOWBAR_GAP_DP
    const val MAX_WIDTH_DP = 420f + 2 * ROW_INSET_DP

    val smallClock = MutableStateFlow(false)

    @Volatile var hiddenIds: Set<String> = emptySet()

    fun isEnabled(context: Context): Boolean =
        Settings.System.getIntForUser(
            context.contentResolver,
            KEY_ENABLED,
            0,
            UserHandle.USER_CURRENT,
        ) == 1

    fun isCustomClockEnabled(context: Context): Boolean =
        Settings.Secure.getIntForUser(
            context.contentResolver,
            Settings.Secure.LOCK_SCREEN_CUSTOM_CLOCK_STYLE,
            0,
            UserHandle.USER_CURRENT,
        ) != 0

    fun getPosition(context: Context): Int =
        Settings.System.getIntForUser(
            context.contentResolver,
            KEY_POSITION,
            DEFAULT_POSITION,
            UserHandle.USER_CURRENT,
        )

    fun isPlacedUnderClock(context: Context, isLargeClockVisible: Boolean): Boolean {
        val customClock = isCustomClockEnabled(context)
        if (isLargeClockVisible && !customClock) return false
        return getPosition(context) == POSITION_UNDER_CLOCK
    }

    fun readPages(resolver: ContentResolver): List<List<LockBoardItem>> {
        fun string(key: String) =
            Settings.System.getStringForUser(resolver, key, UserHandle.USER_CURRENT)
        fun int(key: String, default: Int) =
            Settings.System.getIntForUser(resolver, key, default, UserHandle.USER_CURRENT)
        val raw =
            string(KEY_BOARD)
                ?: LockWidgetBoard.fromSlots(
                    string(KEY_MAIN),
                    string(KEY_EXTRAS),
                    int(KEY_LAYOUT, LockWidgetsGeometry.LAYOUT_PILLS_CIRCLES),
                )
        val pages = LockWidgetBoard.parse(raw)
        return if (int(KEY_PAGES, 1) == 1) pages else pages.take(1)
    }

    fun estimateHeightPx(context: Context): Int {
        if (!isEnabled(context)) return 0
        val resolver = context.contentResolver
        return LockWidgetsGeometry.heightPx(
            density = context.resources.displayMetrics.density,
            pages = readPages(resolver),
            size =
                Settings.System.getIntForUser(
                    resolver,
                    KEY_SIZE,
                    DEFAULT_SIZE,
                    UserHandle.USER_CURRENT,
                ),
            hidden = hiddenIds,
        )
    }
}
