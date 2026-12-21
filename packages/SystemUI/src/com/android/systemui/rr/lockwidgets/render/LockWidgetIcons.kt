/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.systemui.rr.lockwidgets.render

import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.util.PathParser
import kotlin.math.min

object LockWidgetIcons {

    private const val STROKE = 1.8f
    private const val HEAVY_STROKE = 2.6f

    private val paint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
    private val paths = HashMap<String, Path>()

    @JvmStatic fun has(key: String): Boolean = resolve(key) in GLYPHS

    @JvmStatic fun resolve(key: String): String = ALIASES[key] ?: key

    @JvmStatic
    fun createDrawable(key: String, intrinsicSizePx: Int): Drawable =
        VectorGlyphDrawable(key, intrinsicSizePx)

    @JvmStatic
    @JvmOverloads
    fun draw(
        canvas: Canvas,
        key: String,
        cx: Float,
        cy: Float,
        sizePx: Float,
        color: Int,
        stroke: Float = 0f,
    ) {
        if (sizePx <= 0f) return
        val name = resolve(key)
        val path =
            paths.getOrPut(name) {
                PathParser.createPathFromPathData(GLYPHS[name] ?: GLYPHS.getValue("none"))
            }
        val scale = sizePx / 24f
        val save = canvas.save()
        canvas.translate(cx - sizePx / 2f, cy - sizePx / 2f)
        canvas.scale(scale, scale)
        paint.color = color
        paint.strokeWidth =
            when {
                stroke > 0f -> stroke
                name == "play" || name == "pause" -> HEAVY_STROKE
                else -> STROKE
            }
        canvas.drawPath(path, paint)
        canvas.restoreToCount(save)
    }

    private val ALIASES =
        mapOf(
            "ringer" to "bell",
            "belloff" to "mute",
            "silent" to "mute",
            "vibrate" to "vib",
            "calculator" to "calc",
            "qrscanner" to "qr",
            "media" to "music",
            "brightness" to "bright",
            "volume" to "vol",
            "devices" to "buds",
            "event" to "cal",
            "sunset" to "sun",
            "datause" to "data",
            "screentime" to "screen",
            "world" to "globe",
            "countdown" to "flag",
            "torchlevel" to "torch",
            "sound" to "bell",
            "tool/home" to "home",
            "tool/video" to "video",
            "tool/recorder" to "wave",
            "tool/notes" to "note",
            "tool/songs" to "music",
            "qs/airplane" to "plane",
            "qs/rotation" to "rotate",
            "qs/battery" to "leaf",
            "qs/dark" to "dark",
            "qs/night" to "moon",
            "qs/reduce_brightness" to "bright",
            "qs/location" to "pin",
            "qs/nfc" to "nfc",
            "qs/vpn" to "vpn",
            "qs/dns" to "dns",
            "qs/caffeine" to "cup",
            "qs/bypass_charge" to "bypass",
            "qs/powershare" to "bolt",
            "qs/screenrecord" to "rec",
            "qs/cast" to "cast",
            "qs/mictoggle" to "mic",
            "qs/cameratoggle" to "camoff",
            "qs/rrlook" to "star",
            "qs/reading_mode" to "book",
            "qs/sync" to "sync",
            "qs/controls" to "home",
            "qs/saver" to "saver",
            "qs/work" to "work",
            "qs/onehanded" to "onehand",
            "qs/color_correction" to "palette",
            "qs/font_scaling" to "font",
            "qs/hearing_devices" to "hearing",
            "qs/notes" to "note",
            "qs/ambient_display" to "ambient",
            "qs/aod" to "clock",
            "qs/circadian" to "circadian",
            "qs/heads_up" to "headsup",
            "qs/profiles" to "profile",
            "qs/usb_tether" to "usb",
            "qs/clear_voice" to "voice",
            "qs/rrfocus" to "focus",
            "qs/rrusb" to "usb",
            "qs/preferred_network" to "signal",
            "qs/alarm" to "alarm",
            "qs/inversion" to "invert",
            "qs/rrnetwork" to "signal",
            "qs/rrworkbench" to "wrench",
            "qs/internet" to "wifi",
            "qs/wifi" to "wifi",
            "qs/bt" to "bt",
            "qs/flashlight" to "torch",
            "qs/hotspot" to "hotspot",
            "qs/cell" to "data",
            "qs/dnd" to "dnd",
            "qs/modes_dnd" to "dnd",
            "qs/wallet" to "wallet",
            "qs/qr_code_scanner" to "qr",
            "qs/record_issue" to "rec",
            "qs/desktopeffects" to "app",
            "qs/reverse" to "bolt",
            "qs/rrmedia" to "music",
            "qs/rrvolume" to "vol",
            "qs/rrbrightness" to "bright",
            "qs/rrsound" to "bell",
        )

    private val GLYPHS =
        mapOf(
            "alarm" to
                "M5 13a7 7 0 1 0 14 0a7 7 0 1 0 -14 0zM12 9v4l2.6 1.8M4.2 6.6l3-2.6M19.8 6.6l-3" +
                "-2.6",
            "ambient" to
                "M9 3h6a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2H9a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2zM10 9.5h" +
                "4M10.8 12.5h2.4",
            "app" to "M5 5h5v5H5zM14 5h5v5h-5zM5 14h5v5H5zM14 14h5v5h-5z",
            "battery" to
                "M9.5 4.5h5M8.5 4.5h7A1.5 1.5 0 0 1 17 6v13a1.5 1.5 0 0 1-1.5 1.5h-7A1.5 1.5 0 " +
                "0 1 7 19V6a1.5 1.5 0 0 1 1.5-1.5zM10 2.8h4M10 16.5h4M10 13h4",
            "bell" to "M6 16.5v-6a6 6 0 0 1 12 0v6l1.5 1.5h-15zM10 20.5a2.1 2.1 0 0 0 4 0",
            "bolt" to "M13 2.8L5.5 13.5H11l-1 7.7 7.5-10.7H12z",
            "book" to
                "M12 6.5C10 5 7 4.5 4 5v13c3-0.5 6 0 8 1.5 2-1.5 5-2 8-1.5V5c-3-0.5-6 0-8 1.5zM" +
                "12 6.5v13",
            "bright" to
                "M7.8 12a4.2 4.2 0 1 0 8.4 0a4.2 4.2 0 1 0 -8.4 0zM12 2.8v2M12 19.2v2M2.8 12h2M" +
                "19.2 12h2M5.5 5.5l1.4 1.4M17.1 17.1l1.4 1.4M18.5 5.5l-1.4 1.4M6.9 17.1l-1.4 1." +
                "4",
            "bt" to "M7 7.5l10 9-5 4.5V3l5 4.5-10 9",
            "bt_off" to "M7 7.5l10 9-5 4.5V3l5 4.5-10 9M4 4l16 16",
            "buds" to
                "M8.5 4A3.5 3.5 0 0 0 5 7.5 3.5 3.5 0 0 0 8 11v7.5a1.5 1.5 0 0 0 3 0v-11A3.5 3." +
                "5 0 0 0 8.5 4zM16.5 4A3.5 3.5 0 0 1 20 7.5a3.5 3.5 0 0 1-3 3.5v7.5a1.5 1.5 0 0" +
                " 1-3 0v-11A3.5 3.5 0 0 1 16.5 4z",
            "bypass" to
                "M5 7h12.5A1.5 1.5 0 0 1 19 8.5v7a1.5 1.5 0 0 1-1.5 1.5H5a1.5 1.5 0 0 1-1.5-1.5" +
                "v-7A1.5 1.5 0 0 1 5 7zM21.3 10.5v3M12 8.8l-2.5 3.7h3.5l-1.5 3",
            "cal" to
                "M6.5 5.5h11A2.5 2.5 0 0 1 20 8v9a2.5 2.5 0 0 1-2.5 2.5h-11A2.5 2.5 0 0 1 4 17V" +
                "8a2.5 2.5 0 0 1 2.5-2.5zM4 10h16M8.5 3.5v4M15.5 3.5v4",
            "calc" to
                "M7.5 3h9A2.5 2.5 0 0 1 19 5.5v13a2.5 2.5 0 0 1-2.5 2.5h-9A2.5 2.5 0 0 1 5 18.5" +
                "v-13A2.5 2.5 0 0 1 7.5 3zM8.5 7h7v3h-7zM9 14h0.01M12 14h0.01M15 14h0.01M9 17.5" +
                "h0.01M12 17.5h0.01M15 17.5h0.01",
            "camera" to
                "M4 8h3.2L9 5.5h6L16.8 8H20v11H4zM8.7 13.3a3.3 3.3 0 1 0 6.6 0a3.3 3.3 0 1 0 -6" +
                ".6 0z",
            "camoff" to "M4 4l16 16M8.5 5.5H15L16.8 8H20v9.5M17 19H4V8h3",
            "cast" to
                "M4 9V7a1.5 1.5 0 0 1 1.5-1.5h13A1.5 1.5 0 0 1 20 7v10a1.5 1.5 0 0 1-1.5 1.5H14" +
                "M4 18.5h0.01M4 15.2a3.3 3.3 0 0 1 3.3 3.3M4 12a6.5 6.5 0 0 1 6.5 6.5",
            "check" to "M5 12.5l4.5 4.5L19 7.5",
            "circadian" to
                "M3.5 12a8.5 8.5 0 1 0 17 0a8.5 8.5 0 1 0 -17 0zM12 3.5a5 5 0 0 0 0 8.5 5 5 0 0" +
                " 1 0 8.5",
            "clock" to "M3.5 12a8.5 8.5 0 1 0 17 0a8.5 8.5 0 1 0 -17 0zM12 7.5V12l3 2",
            "cloud" to "M7.5 18.5h9.5a4 4 0 0 0 0.4-8 6 6 0 0 0-11.3 1.6 3.3 3.3 0 0 0 1.4 6.4z",
            "cup" to
                "M5 9h11v5.5a4 4 0 0 1-4 4H9a4 4 0 0 1-4-4zM16 10.5h1.5a2.2 2.2 0 0 1 0 4.5H16M" +
                "8.5 3.5v2.5M12.5 3.5v2.5",
            "dark" to
                "M3.5 12a8.5 8.5 0 1 0 17 0a8.5 8.5 0 1 0 -17 0zM12 3.5v17M12 7h5M12 11h8M12 15" +
                "h7",
            "data" to "M8 20V5M4.5 8.5L8 5l3.5 3.5M16 4v15M12.5 15.5L16 19l3.5-3.5",
            "data_off" to "M8 20V5M4.5 8.5L8 5l3.5 3.5M16 4v15M12.5 15.5L16 19l3.5-3.5M4 4l16 16",
            "dice" to
                "M7 4h10a3 3 0 0 1 3 3v10a3 3 0 0 1-3 3H7a3 3 0 0 1-3-3V7a3 3 0 0 1 3-3zM8.5 8." +
                "5h0.01M15.5 8.5h0.01M12 12h0.01M8.5 15.5h0.01M15.5 15.5h0.01",
            "dnd" to "M3.5 12a8.5 8.5 0 1 0 17 0a8.5 8.5 0 1 0 -17 0zM8 12h8",
            "dns" to "M5 5h14v5H5zM5 14h14v5H5zM8 7.5h0.01M8 16.5h0.01",
            "finger" to
                "M7.2 20.2c1-1.9 1.4-4 1.4-6.4v-2a3.4 3.4 0 0 1 6.8 0v1.6c0 2.6-0.4 5-1.3 7.2M1" +
                "2 11.6v2.2c0 2.5-0.5 4.7-1.5 6.9M4.7 16.6c0.4-1.30.6-2.60.6-4.1v-0.9a6.7 6.7 0" +
                " 0 1 13.4 0v1.9c0 1.4-0.1 2.7-0.4 4M7 4.3a9.6 9.6 0 0 1 10 0",
            "flag" to "M6 21V4M6 5c4-2.2 7 2 12 0v8.5c-5 2-8-2.2-12 0",
            "focus" to
                "M9 12a3 3 0 1 0 6 0a3 3 0 1 0 -6 0zM4 8.5V6a2 2 0 0 1 2-2h2.5M15.5 4H18a2 2 0 " +
                "0 1 2 2v2.5M20 15.5V18a2 2 0 0 1-2 2h-2.5M8.5 20H6a2 2 0 0 1-2-2v-2.5",
            "fog" to
                "M7.5 13h9.5a3.7 3.7 0 0 0 0.4-7.4 6 6 0 0 0-11.3 1.5A3 3 0 0 0 7.5 13zM5 16.5h" +
                "14M7.5 20h9",
            "font" to "M4 18.5L8.5 6 13 18.5M5.5 14.5h6M14.5 18.5l3-8 3 8M15.5 16h4",
            "globe" to
                "M3.5 12a8.5 8.5 0 1 0 17 0a8.5 8.5 0 1 0 -17 0zM3.5 12h17M12 3.5c2.5 2.4 3.7 5" +
                ".3 3.7 8.5s-1.2 6.1-3.7 8.5c-2.5-2.4-3.7-5.3-3.7-8.5s1.2-6.1 3.7-8.5z",
            "headsup" to
                "M5.5 4.5h13A1.5 1.5 0 0 1 20 6v5a1.5 1.5 0 0 1-1.5 1.5h-13A1.5 1.5 0 0 1 4 11V" +
                "6a1.5 1.5 0 0 1 1.5-1.5zM8 8.5h8M8 16.5h8M10 20h4",
            "hearing" to
                "M8 9.5a5 5 0 0 1 10 0c0 3.5-3.5 4.3-3.8 7.2-0.2 2-1.3 3.3-3 3.3a3 3 0 0 1-2.9-" +
                "2.2M10.8 9.5a2.2 2.2 0 0 1 4.4 0c0 1.5-1.7 2-2 3.5",
            "home" to "M4 11l8-7 8 7M6 9.5V20h12V9.5M10 20v-5.5h4V20",
            "hotspot" to "M12 13h0.01M8.6 16.4a4.8 4.8 0 1 1 6.8 0M5.8 19.2a8.8 8.8 0 1 1 12.4 0",
            "invert" to
                "M3.5 12a8.5 8.5 0 1 0 17 0a8.5 8.5 0 1 0 -17 0zM12 3.5v17M14.5 6.5v11M17 8.5v7",
            "leaf" to "M5 19c0-9 5-14 14.5-14C19.5 14 15 19 8.5 18.5M5 20.5c1-4 3.5-7 7.5-9",
            "link" to
                "M10 14l4-4M8.5 11.5l-2 2a3.2 3.2 0 0 0 4.5 4.5l2-2M15.5 12.5l2-2A3.2 3.2 0 0 0" +
                " 13 6l-2 2",
            "mic" to
                "M12 3.5a2.5 2.5 0 0 1 2.5 2.5v5a2.5 2.5 0 0 1-5 0V6A2.5 2.5 0 0 1 12 3.5zM6.5 " +
                "11a5.5 5.5 0 0 0 11 0M12 16.5v4",
            "mic_off" to
                "M12 3.5a2.5 2.5 0 0 1 2.5 2.5v5a2.5 2.5 0 0 1-5 0V6A2.5 2.5 0 0 1 12 3.5zM6.5 " +
                "11a5.5 5.5 0 0 0 11 0M12 16.5v4M4 4l16 16",
            "moon" to "M19.5 14.2A8 8 0 0 1 9.8 4.5a8 8 0 1 0 9.7 9.7z",
            "music" to
                "M9 18V6l10-2v12M9 18a2.5 2.5 0 1 1-5 0 2.5 2.5 0 0 1 5 0zM19 16a2.5 2.5 0 1 1-" +
                "5 0 2.5 2.5 0 0 1 5 0z",
            "mute" to
                "M4 4l16 16M8.2 6.1A6 6 0 0 1 18 10.5v4.3M16.4 18H4.5L6 16.5v-6c0-0.50.1-1 0.2-" +
                "1.5M10 20.5a2.1 2.1 0 0 0 4 0",
            "next" to "M6 6.5v11l8-5.5zM17.5 6.5v11",
            "nfc" to
                "M6.5 6.5v11M10 8.5a7 7 0 0 1 0 7M13.5 6.5a11 11 0 0 1 0 11M17 4.5a15 15 0 0 1 " +
                "0 15",
            "none" to "M3.5 12a8.5 8.5 0 1 0 17 0a8.5 8.5 0 1 0 -17 0zM6 6l12 12",
            "note" to "M6 4h12v11l-5 5H6zM18 15h-5v5M9 8.5h6M9 12h4",
            "onehand" to
                "M9 3h6a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2H9a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2zM12 9v7M" +
                "9.5 13.5L12 16l2.5-2.5",
            "palette" to
                "M12 3.5a8.5 8.5 0 0 0 0 17c1.5 0 2-1 1.7-2.2-0.4-1.50.5-2.6 2-2.6h2A2.9 2.9 0 " +
                "0 0 20.5 12.8C20.5 7.5 16.7 3.5 12 3.5zM8 12.5h0.01M9.5 8.5h0.01M14 7.8h0.01M1" +
                "7 10.8h0.01",
            "pause" to "M8.5 6v12M15.5 6v12",
            "phone" to
                "M9 3h6a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2H9a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2zM10.8 18" +
                ".3h2.4",
            "pin" to
                "M12 21c4.5-4.7 6.5-8 6.5-11a6.5 6.5 0 0 0-13 0c0 3 2 6.3 6.5 11zM9.7 10a2.3 2." +
                "3 0 1 0 4.6 0a2.3 2.3 0 1 0 -4.6 0z",
            "plane" to
                "M12 3a1.5 1.5 0 0 1 1.5 1.5V9l7 4.5v2l-7-2.2V18l2 1.5V21L12 20l-3.5 1v-1.5l2-1" +
                ".5v-4.7l-7 2.2v-2l7-4.5V4.5A1.5 1.5 0 0 1 12 3z",
            "play" to "M8 5.5v13l10.5-6.5z",
            "plus" to "M12 5.5v13M5.5 12h13",
            "prev" to "M18 6.5v11l-8-5.5zM6.5 6.5v11",
            "profile" to
                "M6 9a3 3 0 1 0 6 0a3 3 0 1 0 -6 0zM14.2 10a2.3 2.3 0 1 0 4.6 0a2.3 2.3 0 1 0 -" +
                "4.6 0zM3.5 19a5.5 5.5 0 0 1 11 0M16.5 15a4.5 4.5 0 0 1 4 4",
            "qr" to
                "M4 8V5.5A1.5 1.5 0 0 1 5.5 4H8M16 4h2.5A1.5 1.5 0 0 1 20 5.5V8M20 16v2.5a1.5 1" +
                ".5 0 0 1-1.5 1.5H16M8 20H5.5A1.5 1.5 0 0 1 4 18.5V16M8.5 8.5h3v3h-3zM12.5 12.5" +
                "h3v3h-3z",
            "rain" to
                "M7.5 15.5h9.5a3.8 3.8 0 0 0 0.4-7.6 6 6 0 0 0-11.3 1.5 3.1 3.1 0 0 0 1.4 6.1zM" +
                "8.5 18.5l-0.8 2M12.5 18.5l-0.8 2M16.5 18.5l-0.8 2",
            "rec" to
                "M3.5 12a8.5 8.5 0 1 0 17 0a8.5 8.5 0 1 0 -17 0zM8.8 12a3.2 3.2 0 1 0 6.4 0a3.2" +
                " 3.2 0 1 0 -6.4 0z",
            "resize" to "M14.5 19H19v-4.5M19 19l-6-6M9.5 5H5v4.5M5 5l6 6",
            "rotate" to
                "M9 5.5L18.5 15 15 18.5 5.5 9zM14.5 3.5A8.5 8.5 0 0 1 20.5 9.5M9.5 20.5A8.5 8.5" +
                " 0 0 1 3.5 14.5",
            "saver" to "M3.5 12a8.5 8.5 0 1 0 17 0a8.5 8.5 0 1 0 -17 0zM12 8v8M8 12h8",
            "screen" to
                "M9 3h6a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2H9a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2zM12 8v4l" +
                "2 1.3",
            "selfie" to "M8.5 9a3.5 3.5 0 1 0 7 0a3.5 3.5 0 1 0 -7 0zM5 20a7 7 0 0 1 14 0",
            "signal" to "M4.8 20v-4M9.9 20v-7.5M15 20V8.5M20.1 20V4.5",
            "sim" to "M7 3.5h7l4 4V20.5H6V4.5zM9 12h6v5H9z",
            "snow" to
                "M7.5 15h9.5a3.8 3.8 0 0 0 0.4-7.6 6 6 0 0 0-11.3 1.5 3.1 3.1 0 0 0 1.4 6.1zM8." +
                "5 18.5h0.01M12.5 18.5h0.01M16.5 18.5h0.01M10.5 21h0.01M14.5 21h0.01",
            "star" to "M12 4l2.4 5 5.60.7-4.1 3.8 1.1 5.5-5-2.8-5 2.8 1.1-5.5L4 9.7 9.6 9z",
            "steps" to
                "M7.6 4.2c1.8 0 2.6 2 2.5 4.2-0.1 1.7-0.7 2.6-0.8 4H6c-0.1-1.5-0.9-2.6-1-4.3C4." +
                "9 5.8 6 4.2 7.6 4.2zM6 15h3.3c0.2 1.7-0.5 3-1.7 3S5.9 16.7 6 15zM16.4 7.2c-1.8" +
                " 0-2.6 2-2.5 4.20.1 1.70.7 2.60.8 4H18c0.1-1.50.9-2.6 1-4.30.1-2.3-1-3.9-2.6-3" +
                ".9zM18 18h-3.3c-0.2 1.70.5 3 1.7 3s1.7-1.3 1.6-3z",
            "storm" to
                "M7.5 14.5h1.5M15.5 14.5h1.5a3.8 3.8 0 0 0 0.4-7.6 6 6 0 0 0-11.3 1.5 3.1 3.1 0" +
                " 0 0 1.4 6.1M12.8 11l-2.8 5h3.5l-1.8 4.5",
            "sun" to
                "M8 12a4 4 0 1 0 8 0a4 4 0 1 0 -8 0zM12 2.8v2M12 19.2v2M2.8 12h2M19.2 12h2M5.5 " +
                "5.5l1.4 1.4M17.1 17.1l1.4 1.4M18.5 5.5l-1.4 1.4M6.9 17.1l-1.4 1.4",
            "sync" to
                "M19.5 12a7.5 7.5 0 0 1-13.3 4.8M4.5 12a7.5 7.5 0 0 1 13.3-4.8M18 3.5v4h-4M6 20" +
                ".5v-4h4",
            "timer" to "M4.5 13.5a7.5 7.5 0 1 0 15 0a7.5 7.5 0 1 0 -15 0zM9.5 3h5M12 9.5v4l2.5 2",
            "torch" to "M8 3h8v4l-2.2 3.5V21h-3.6V10.5L8 7zM12 13.2v2.4",
            "usb" to
                "M12 21V4M9.5 6.5L12 3.5l2.5 3M12 17l-4.5-2.5V11.5M12 14.5l4.5-2.5V9.5M7.5 11h0" +
                ".01M16.5 9h0.01",
            "vib" to
                "M10 4.5h4a2 2 0 0 1 2 2v11a2 2 0 0 1-2 2h-4a2 2 0 0 1-2-2v-11a2 2 0 0 1 2-2zM4" +
                ".8 9v6M19.2 9v6M2 10.8v2.4M22 10.8v2.4",
            "video" to "M4 7h10.5v10H4zM14.5 11l5.5-3v8l-5.5-3z",
            "voice" to
                "M4 10v4h2.5l3.5 3V7l-3.5 3zM14 9.5a4 4 0 0 1 0 5M17 7.5c2.5 2.5 2.5 6.5 0 9M20" +
                ".5 4.5v3M19 6h3",
            "vol_off" to "M4 9.5v5h3.5L12 18.5v-13L7.5 9.5zM15.5 9.5l5 5M20.5 9.5l-5 5",
            "vol" to
                "M4 9.5v5h3.5L12 18.5v-13L7.5 9.5zM15.5 9a4.3 4.3 0 0 1 0 6M18 6.5a7.8 7.8 0 0 " +
                "1 0 11",
            "vpn" to "M12 3l7 2.8v5.7c0 4.3-2.8 7.5-7 9.5-4.2-2-7-5.2-7-9.5V5.8zM9.5 12l2 2 3.5-4",
            "wallet" to
                "M18 8.5V5H6.5a2.5 2.5 0 0 0 0 5H20v9.5H6.5A2.5 2.5 0 0 1 4 17V7.5M16 14.8h0.01",
            "watch" to
                "M6.5 12a5.5 5.5 0 1 0 11 0a5.5 5.5 0 1 0 -11 0zM9 7l0.6-4h4.8l0.6 4M9 17l0.6 4" +
                "h4.8l0.6-4M12 9.8V12l1.5 1",
            "wave" to "M4 10v4M8 7v10M12 4v16M16 8v8M20 10.5v3",
            "weather" to
                "M6 8.5a3 3 0 1 0 6 0a3 3 0 1 0 -6 0zM9 2.6v1.1M3.9 8.5H2.8M5.3 4.8l0.80.8M12.7" +
                " 4.8l-0.80.8M8 19.5h9a3.5 3.5 0 0 0 0.3-7 5 5 0 0 0-9.4 1.3A2.9 2.9 0 0 0 8 19" +
                ".5z",
            "wifi" to
                "M2.5 9.2a14 14 0 0 1 19 0M5.6 12.6a9.4 9.4 0 0 1 12.8 0M8.8 16a4.8 4.8 0 0 1 6" +
                ".4 0M12 19h0.01",
            "wifi_off" to
                "M2.5 9.2a14 14 0 0 1 19 0M5.6 12.6a9.4 9.4 0 0 1 12.8 0M8.8 16a4.8 4.8 0 0 1 6" +
                ".4 0M12 19h0.01M4 4l16 16",
            "wind" to
                "M3.5 9.5h10a2.5 2.5 0 1 0-2.5-2.5M3.5 13h14.5a2.5 2.5 0 1 1-2.5 2.5M3.5 16.5h6" +
                ".5a2 2 0 1 1-2 2",
            "work" to
                "M5.5 8h13A1.5 1.5 0 0 1 20 9.5v8a1.5 1.5 0 0 1-1.5 1.5h-13A1.5 1.5 0 0 1 4 17." +
                "5v-8A1.5 1.5 0 0 1 5.5 8zM9 8V6a1.5 1.5 0 0 1 1.5-1.5h3A1.5 1.5 0 0 1 15 6v2M4" +
                " 13h16",
            "wrench" to
                "M14.5 6.5a4 4 0 0 1 5-1l-2.7 2.7 1 1L20.5 6.5a4 4 0 0 1-5.5 5L8 18.5a1.8 1.8 0" +
                " 0 1-2.5-2.5l7-7a4 4 0 0 1 2-2.5z",
            "x" to "M6 6l12 12M18 6L6 18",
        )

    private class VectorGlyphDrawable(
        private val key: String,
        private val sizePx: Int,
    ) : Drawable() {
        private var tintList: ColorStateList? = null
        private var alphaValue: Int = 255

        override fun getIntrinsicWidth(): Int = sizePx

        override fun getIntrinsicHeight(): Int = sizePx

        override fun draw(canvas: Canvas) {
            val b = bounds
            val s = min(b.width(), b.height()).toFloat()
            if (s <= 0f) return
            val baseColor = tintList?.getColorForState(state, Color.WHITE) ?: Color.WHITE
            val effectiveAlpha = (Color.alpha(baseColor) * alphaValue) / 255
            val color = (effectiveAlpha shl 24) or (baseColor and 0x00FFFFFF)
            draw(canvas, key, b.exactCenterX(), b.exactCenterY(), s, color)
        }

        override fun setAlpha(alpha: Int) {
            alphaValue = alpha.coerceIn(0, 255)
            invalidateSelf()
        }

        override fun setColorFilter(colorFilter: ColorFilter?) {}

        override fun setTintList(tint: ColorStateList?) {
            tintList = tint
            invalidateSelf()
        }

        override fun setTint(tintColor: Int) {
            tintList = ColorStateList.valueOf(tintColor)
            invalidateSelf()
        }

        override fun mutate(): Drawable = this

        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }
}
