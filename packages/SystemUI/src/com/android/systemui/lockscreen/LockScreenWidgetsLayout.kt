/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.systemui.lockscreen

import android.content.Context
import android.os.UserHandle
import android.provider.Settings
import com.android.systemui.rr.lockwidgets.render.LockWidgetsGeometry
import com.android.systemui.rr.nowbar.NowBarSettings

object LockScreenWidgetsLayout {

    const val KEY_ENABLED = "lockscreen_widgets_enabled"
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

    const val DEFAULT_MAIN = "wifi,bt"
    const val DEFAULT_EXTRAS = "torch,data,ringer,hotspot"
    const val DEFAULT_LAYOUT = LockWidgetsGeometry.LAYOUT_PILLS_CIRCLES
    const val DEFAULT_POSITION = LockWidgetsGeometry.POSITION_UNDER_CLOCK
    const val DEFAULT_TINT = LockWidgetsGeometry.TINT_MONET
    const val DEFAULT_TRANSPARENCY = 60
    const val DEFAULT_SIZE = LockWidgetsGeometry.SIZE_M

    const val LAYOUT_CIRCLES = LockWidgetsGeometry.LAYOUT_CIRCLES
    const val LAYOUT_PILLS = LockWidgetsGeometry.LAYOUT_PILLS
    const val LAYOUT_PILLS_CIRCLES = LockWidgetsGeometry.LAYOUT_PILLS_CIRCLES
    const val LAYOUT_GRID = LockWidgetsGeometry.LAYOUT_GRID

    const val POSITION_UNDER_CLOCK = LockWidgetsGeometry.POSITION_UNDER_CLOCK
    const val POSITION_ABOVE_FINGERPRINT = LockWidgetsGeometry.POSITION_ABOVE_FINGERPRINT

    const val ROW_INSET_DP = LockWidgetsGeometry.ROW_INSET_DP
    const val ROW_CLOCK_GAP_DP = LockWidgetsGeometry.ROW_CLOCK_GAP_DP
    const val ROW_SENSOR_GAP_DP = LockWidgetsGeometry.ROW_SENSOR_GAP_DP
    const val ROW_NOWBAR_GAP_DP = LockWidgetsGeometry.ROW_NOWBAR_GAP_DP
    const val ROW_GAP_DP = LockWidgetsGeometry.ROW_GAP_DP
    const val PILL_GAP_DP = LockWidgetsGeometry.PILL_GAP_DP
    const val ROW_WIDTH_DP = LockWidgetsGeometry.ROW_WIDTH_DP
    const val CIRC_MIN_GAP_DP = LockWidgetsGeometry.CIRC_MIN_GAP_DP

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

    fun readSlots(context: Context): List<String> {
        val resolver = context.contentResolver
        val mainRaw = Settings.System.getStringForUser(resolver, KEY_MAIN, UserHandle.USER_CURRENT)
        val extrasRaw =
            Settings.System.getStringForUser(resolver, KEY_EXTRAS, UserHandle.USER_CURRENT)
        val main = parseSlots(mainRaw ?: DEFAULT_MAIN, 2)
        val extras = parseSlots(extrasRaw ?: DEFAULT_EXTRAS, 4)
        return main + extras
    }

    fun parseSlots(raw: String, expected: Int): List<String> {
        val parts =
            if (raw.isBlank()) emptyList()
            else raw.split(',').map { it.trim().ifEmpty { "none" } }
        return List(expected) { index -> parts.getOrElse(index) { "none" } }
    }

    fun estimateHeightPx(context: Context): Int {
        if (!isEnabled(context)) return 0
        val resolver = context.contentResolver
        val layout =
            Settings.System.getIntForUser(
                resolver,
                KEY_LAYOUT,
                DEFAULT_LAYOUT,
                UserHandle.USER_CURRENT,
            )
        val sizeIdx =
            Settings.System.getIntForUser(
                    resolver,
                    KEY_SIZE,
                    DEFAULT_SIZE,
                    UserHandle.USER_CURRENT,
                )
                .coerceIn(0, 2)
        return LockWidgetsGeometry.estimateHeightPx(
            density = context.resources.displayMetrics.density,
            layout = layout,
            size = sizeIdx,
            slotTypes = readSlots(context),
            hideMedia = NowBarSettings.hidesLockscreenMedia(context),
        )
    }
}
