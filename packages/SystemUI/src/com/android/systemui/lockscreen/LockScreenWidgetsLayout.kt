/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.systemui.lockscreen

import android.content.Context
import android.os.UserHandle
import android.provider.Settings
import com.android.systemui.rr.nowbar.NowBarSettings
import kotlin.math.ceil
import kotlin.math.min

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
    const val DEFAULT_LAYOUT = 2
    const val DEFAULT_POSITION = 0
    const val DEFAULT_TINT = 0
    const val DEFAULT_TRANSPARENCY = 60
    const val DEFAULT_SIZE = 1

    const val LAYOUT_CIRCLES = 0
    const val LAYOUT_PILLS = 1
    const val LAYOUT_PILLS_CIRCLES = 2
    const val LAYOUT_GRID = 3

    const val POSITION_UNDER_CLOCK = 0
    const val POSITION_ABOVE_FINGERPRINT = 1

    const val ROW_INSET_DP = 28f
    const val ROW_CLOCK_GAP_DP = 12f
    const val ROW_SENSOR_GAP_DP = 16f
    const val ROW_NOWBAR_GAP_DP = 12f
    const val ROW_GAP_DP = 12f
    const val PILL_GAP_DP = 10f
    const val ROW_WIDTH_DP = 307f
    const val CIRC_MIN_GAP_DP = 6f

    private val PILL_HEIGHTS_DP = floatArrayOf(52f, 58f, 64f)
    private val CIRCLE_SIZES_DP = floatArrayOf(40f, 44f, 48f)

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
                .coerceIn(0, PILL_HEIGHTS_DP.lastIndex)
        val slots = readSlots(context)
        val slotLimit =
            when (layout) {
                LAYOUT_PILLS -> 2
                LAYOUT_GRID -> 4
                else -> 6
            }
        val hideMedia = NowBarSettings.hidesLockscreenMedia(context)
        var pills = 0
        var circles = 0
        for (i in 0 until min(slotLimit, slots.size)) {
            val id = slots[i]
            if (id.isEmpty() || id == "none" || (id == "media" && hideMedia)) continue
            when (layout) {
                LAYOUT_CIRCLES -> circles++
                LAYOUT_PILLS_CIRCLES -> if (i < 2) pills++ else circles++
                else -> pills++
            }
        }
        if (pills == 0 && circles == 0) return 0
        val pillRows = ceil(pills / 2.0).toInt()
        var heightDp =
            if (pillRows > 0) {
                pillRows * PILL_HEIGHTS_DP[sizeIdx] + (pillRows - 1) * PILL_GAP_DP
            } else {
                0f
            }
        if (circles > 0) {
            val maxCircle =
                ((ROW_WIDTH_DP - (circles - 1) * CIRC_MIN_GAP_DP) / circles).toInt().toFloat()
            val circleDp = min(CIRCLE_SIZES_DP[sizeIdx], maxCircle)
            heightDp += (if (pillRows > 0) ROW_GAP_DP else 0f) + circleDp
        }
        val density = context.resources.displayMetrics.density
        return (heightDp * density).toInt()
    }
}
