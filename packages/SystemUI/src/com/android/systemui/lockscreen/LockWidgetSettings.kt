/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.systemui.lockscreen

import android.content.ContentResolver
import android.os.UserHandle
import android.provider.Settings
import com.android.internal.util.catalyxx.GlassSettings
import com.android.systemui.rr.lockwidgets.render.LockBoardItem
import com.android.systemui.rr.lockwidgets.render.LockWidgetBoard
import com.android.systemui.rr.lockwidgets.render.LockWidgetsGeometry
import com.android.systemui.rr.nowbar.NowBarSettings

data class LockWidgetSettings(
    val enabled: Boolean = false,
    val pages: List<List<LockBoardItem>> = LockWidgetBoard.parse(LockWidgetBoard.DEFAULT),
    val shape: Int = LockWidgetsGeometry.SHAPE_PILL,
    val position: Int = LockScreenWidgetsLayout.DEFAULT_POSITION,
    val tint: Int = LockScreenWidgetsLayout.DEFAULT_TINT,
    val size: Int = LockScreenWidgetsLayout.DEFAULT_SIZE,
    val transparency: Int = LockScreenWidgetsLayout.DEFAULT_TRANSPARENCY,
    val glassMaterial: Int = GlassSettings.DEFAULT_MATERIAL,
    val solidInBatterySaver: Boolean = true,
    val smart: Boolean = true,
    val infoOnAod: Boolean = true,
    val secure: Boolean = false,
    val haptics: Boolean = true,
    val worldZone: String = LockScreenWidgetsLayout.DEFAULT_WORLD,
    val countDate: String? = null,
    val countLabel: String? = null,
    val stepGoal: Int = LockScreenWidgetsLayout.DEFAULT_STEP_GOAL,
    val nowBarEnabled: Boolean = true,
    val nowBarMusicEnabled: Boolean = true,
    val nowBarAboveFingerprint: Boolean = false,
) {
    val nowBarShowsMusic: Boolean
        get() = nowBarEnabled && nowBarMusicEnabled

    fun layoutKey(): List<Any> =
        listOf(
            enabled,
            pages,
            position,
            size,
            infoOnAod,
            nowBarEnabled,
            nowBarMusicEnabled,
            nowBarAboveFingerprint,
        )

    companion object {
        val KEYS =
            arrayOf(
                LockScreenWidgetsLayout.KEY_ENABLED,
                LockScreenWidgetsLayout.KEY_BOARD,
                LockScreenWidgetsLayout.KEY_PAGES,
                LockScreenWidgetsLayout.KEY_MAIN,
                LockScreenWidgetsLayout.KEY_EXTRAS,
                LockScreenWidgetsLayout.KEY_LAYOUT,
                LockScreenWidgetsLayout.KEY_SHAPE,
                LockScreenWidgetsLayout.KEY_SMART,
                LockScreenWidgetsLayout.KEY_WORLD,
                LockScreenWidgetsLayout.KEY_COUNT_DATE,
                LockScreenWidgetsLayout.KEY_COUNT_LABEL,
                LockScreenWidgetsLayout.KEY_STEP_GOAL,
                LockScreenWidgetsLayout.KEY_TRANSPARENCY,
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

        fun read(resolver: ContentResolver): LockWidgetSettings {
            fun int(key: String, default: Int) =
                Settings.System.getIntForUser(resolver, key, default, UserHandle.USER_CURRENT)
            fun flag(key: String, default: Int) = int(key, default) == 1
            fun string(key: String) =
                Settings.System.getStringForUser(resolver, key, UserHandle.USER_CURRENT)
            return LockWidgetSettings(
                enabled = flag(LockScreenWidgetsLayout.KEY_ENABLED, 0),
                pages = LockScreenWidgetsLayout.readPages(resolver),
                shape =
                    int(LockScreenWidgetsLayout.KEY_SHAPE, LockWidgetsGeometry.SHAPE_PILL),
                position =
                    int(
                        LockScreenWidgetsLayout.KEY_POSITION,
                        LockScreenWidgetsLayout.DEFAULT_POSITION,
                    ),
                tint =
                    int(LockScreenWidgetsLayout.KEY_TINT, LockScreenWidgetsLayout.DEFAULT_TINT),
                size =
                    int(LockScreenWidgetsLayout.KEY_SIZE, LockScreenWidgetsLayout.DEFAULT_SIZE),
                transparency =
                    int(
                        LockScreenWidgetsLayout.KEY_TRANSPARENCY,
                        LockScreenWidgetsLayout.DEFAULT_TRANSPARENCY,
                    ),
                glassMaterial = int(GlassSettings.MATERIAL, GlassSettings.DEFAULT_MATERIAL),
                solidInBatterySaver = flag(GlassSettings.SOLID_IN_BATTERY_SAVER, 1),
                smart = flag(LockScreenWidgetsLayout.KEY_SMART, 1),
                infoOnAod = !flag(LockScreenWidgetsLayout.KEY_HIDE_AOD, 0),
                secure = flag(LockScreenWidgetsLayout.KEY_SECURE, 0),
                haptics = flag(LockScreenWidgetsLayout.KEY_HAPTICS, 1),
                worldZone =
                    string(LockScreenWidgetsLayout.KEY_WORLD)
                        ?: LockScreenWidgetsLayout.DEFAULT_WORLD,
                countDate = string(LockScreenWidgetsLayout.KEY_COUNT_DATE),
                countLabel = string(LockScreenWidgetsLayout.KEY_COUNT_LABEL),
                stepGoal =
                    int(
                        LockScreenWidgetsLayout.KEY_STEP_GOAL,
                        LockScreenWidgetsLayout.DEFAULT_STEP_GOAL,
                    ),
                nowBarEnabled = flag(NowBarSettings.KEY_ENABLED, 1),
                nowBarMusicEnabled = flag(NowBarSettings.KEY_MUSIC, 1),
                nowBarAboveFingerprint = flag(NowBarSettings.KEY_ABOVE_FINGERPRINT, 0),
            )
        }
    }
}
