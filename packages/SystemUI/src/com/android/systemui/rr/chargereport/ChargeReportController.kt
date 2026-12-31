/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.systemui.rr.chargereport

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.UserHandle
import android.provider.Settings
import android.util.Log
import com.android.settingslib.utils.StringUtil
import com.android.systemui.CoreStartable
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.res.R
import com.android.systemui.statusbar.policy.BatteryController
import java.io.PrintWriter
import java.util.concurrent.Executor
import javax.inject.Inject
import kotlin.math.abs
import kotlin.math.roundToInt
import org.json.JSONArray
import org.json.JSONObject

/**
 * Charge report: while plugged in, the battery's current, voltage and temperature are read every
 * 30 seconds. On unplugging, a notification sums it up with the curve, and the session joins the
 * history in charge_report_history (charge_report_keep days), which Remixer lists.
 */
@SysUISingleton
class ChargeReportController
@Inject
constructor(
    private val context: Context,
    private val batteryController: BatteryController,
    @Background private val bgExecutor: Executor,
) : CoreStartable, BatteryController.BatteryStateChangeCallback {

    private val handler = Handler(Looper.getMainLooper())
    private var pluggedIn = false
    private var level = -1
    private var sessionId = 0
    private var startLevel = 0
    private var startTime = 0L
    private var peakWatts = 0f
    private var wattSum = 0f
    private var samples = 0
    private var maxTemp = 0f
    private var plugged = 0
    private var curve = JSONArray()
    /** Every stride-th sample goes in the curve; doubles when the curve fills up. */
    private var stride = 1
    private var tick = 0
    private var inMicroamps = false
    private var previous: SampleReading? = null
    private var chargeByCurrent = 0.0
    private var chargeByCounter = 0.0

    private val sampler = object : Runnable {
        override fun run() {
            val activeSession = sessionId
            val currentLevel = level
            bgExecutor.execute {
                val enabled = Settings.System.getIntForUser(
                    context.contentResolver, KEY_ENABLED, 1, UserHandle.USER_CURRENT) == 1
                val reading = if (enabled) readSample() else null
                handler.post {
                    if (!pluggedIn || sessionId != activeSession) return@post
                    if (reading != null) recordSample(reading, currentLevel)
                    handler.postDelayed(this, SAMPLE_MS)
                }
            }
        }
    }

    private data class SampleReading(
        val millivolts: Int,
        val temp: Float,
        val current: Int,
        val counter: Int,
        val at: Long,
    )

    override fun start() {
        batteryController.addCallback(this)
    }

    override fun dump(pw: PrintWriter, args: Array<out String>) {
        pw.println("ChargeReport: pluggedIn=$pluggedIn from=$startLevel samples=$samples peak=$peakWatts " +
            "cells=${cells()}")
    }

    override fun onBatteryLevelChanged(level: Int, pluggedIn: Boolean, charging: Boolean) {
        val first = this.level < 0
        this.level = level
        if (pluggedIn == this.pluggedIn) return
        this.pluggedIn = pluggedIn
        if (pluggedIn) {
            val activeSession = ++sessionId
            startLevel = level
            startTime = System.currentTimeMillis()
            maxTemp = 0f
            plugged = 0
            clearSamples()
            bgExecutor.execute {
                val p = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                    ?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
                handler.post {
                    if (!pluggedIn || sessionId != activeSession) return@post
                    plugged = p
                    handler.post(sampler)
                }
            }
        } else {
            sessionId++
            handler.removeCallbacks(sampler)
            if (!first) finish()
        }
    }

    private fun clearSamples() {
        peakWatts = 0f
        wattSum = 0f
        samples = 0
        curve = JSONArray()
        stride = 1
        tick = 0
        previous = null
        chargeByCurrent = 0.0
        chargeByCounter = 0.0
    }

    private fun readSample(): SampleReading? {
        val battery = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            ?: return null
        val millivolts = battery.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0)
        val temp = battery.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10f
        val manager = context.getSystemService(BatteryManager::class.java) ?: return null
        return SampleReading(
            millivolts,
            temp,
            manager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW),
            manager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER),
            SystemClock.elapsedRealtime(),
        )
    }

    private fun recordSample(reading: SampleReading, currentLevel: Int) {
        val millivolts = reading.millivolts
        val temp = reading.temp
        // Some drivers report mA, most µA.
        if (!inMicroamps && abs(reading.current) > 20_000) {
            inMicroamps = true
            clearSamples()
        }
        previous?.let { addCharge(it, reading) }
        previous = reading
        val watts = abs(amps(reading)) * millivolts / 1000f
        if (watts in 0.1f..300f) {
            peakWatts = maxOf(peakWatts, watts)
            wattSum += watts
            samples++
            if (tick++ % stride == 0) {
                curve.put(JSONArray().put(((System.currentTimeMillis() - startTime) / 1000))
                    .put(Math.round(watts * 10) / 10.0).put(currentLevel).put(Math.round(temp * 10) / 10.0))
                if (curve.length() >= MAX_POINTS) {
                    val kept = JSONArray()
                    for (i in 0 until curve.length() step 2) kept.put(curve.get(i))
                    curve = kept
                    stride *= 2
                }
            }
        }
        if (temp > 0) maxTemp = maxOf(maxTemp, temp)
    }

    private fun amps(reading: SampleReading): Float =
        reading.current / (if (inMicroamps) 1_000_000f else 1_000f)

    private fun addCharge(from: SampleReading, to: SampleReading) {
        val elapsed = to.at - from.at
        if (elapsed > MAX_GAP_MS) return
        chargeByCurrent += (amps(from) + amps(to)) / 2.0 * elapsed / HOUR_MS
        chargeByCounter += (to.counter.toLong() - from.counter) / 1_000_000.0
    }

    /** Oplus reports one cell's current, but counts the charge of both. 0 when not known yet. */
    private fun cells(): Int {
        val current = abs(chargeByCurrent)
        if (current < MIN_CHARGE_AH || chargeByCounter < MIN_CHARGE_AH) return 0
        return (chargeByCounter / current).roundToInt().coerceIn(1, MAX_CELLS)
    }

    private fun chargerLabel(pluggedType: Int) = context.getString(when (pluggedType) {
        BatteryManager.BATTERY_PLUGGED_WIRELESS -> R.string.charge_report_wireless
        BatteryManager.BATTERY_PLUGGED_USB -> R.string.charge_report_usb
        BatteryManager.BATTERY_PLUGGED_DOCK -> R.string.charge_report_dock
        else -> R.string.charge_report_wired
    })

    /** Watts as a filled curve in the accent, battery level as a line, for the expanded report. */
    private fun curveBitmap(points: JSONArray): Bitmap? {
        val n = points.length()
        if (n < 2) return null
        val w = 1024f
        val h = 512f
        val pad = 24f
        val bitmap = Bitmap.createBitmap(w.toInt(), h.toInt(), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val accent = context.getColor(android.R.color.system_accent1_400)
        val end = maxOf(1.0, points.getJSONArray(n - 1).optDouble(0))
        var peak = 1.0
        for (i in 0 until n) peak = maxOf(peak, points.getJSONArray(i).optDouble(1))
        fun x(i: Int) = (pad + (w - 2 * pad) * points.getJSONArray(i).optDouble(0) / end).toFloat()
        fun y(value: Double, max: Double) = (h - pad - (h - 2 * pad) * value / max).toFloat()
        val area = Path().apply {
            moveTo(x(0), h - pad)
            for (i in 0 until n) lineTo(x(i), y(points.getJSONArray(i).optDouble(1), peak))
            lineTo(x(n - 1), h - pad)
            close()
        }
        canvas.drawPath(area, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = (accent and 0x00FFFFFF) or 0x40000000
        })
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 6f
            strokeJoin = Paint.Join.ROUND
            color = accent
        }
        canvas.drawPath(Path().apply {
            for (i in 0 until n) {
                val py = y(points.getJSONArray(i).optDouble(1), peak)
                if (i == 0) moveTo(x(i), py) else lineTo(x(i), py)
            }
        }, line)
        line.strokeWidth = 4f
        line.color = context.getColor(android.R.color.system_neutral1_400)
        canvas.drawPath(Path().apply {
            for (i in 0 until n) {
                val py = y(points.getJSONArray(i).optDouble(2), 100.0)
                if (i == 0) moveTo(x(i), py) else lineTo(x(i), py)
            }
        }, line)
        return bitmap
    }

    private fun finish() {
        val endLevel = level
        val fromLevel = startLevel
        val added = endLevel - fromLevel
        val began = startTime
        val minutes = (System.currentTimeMillis() - began) / 60000L
        if (added <= 0 || minutes < 1) return
        val cellPeak = peakWatts
        val temp = maxTemp
        val cellAverage = if (samples > 0) wattSum / samples else 0f
        val pluggedType = plugged
        val points = curve
        val knownCells = cells()
        bgExecutor.execute {
            val resolver = context.contentResolver
            if (Settings.System.getIntForUser(resolver, KEY_ENABLED, 1, UserHandle.USER_CURRENT) != 1) return@execute
            val minimum = Settings.System.getIntForUser(resolver, KEY_MINIMUM, 10, UserHandle.USER_CURRENT)
            if (added < minimum) return@execute
            val old = readHistory()
            val cells = if (knownCells > 0) knownCells
                else old.optJSONObject(0)?.optInt(ENTRY_CELLS) ?: 0
            val peak = cellPeak * maxOf(cells, 1)
            val average = cellAverage * maxOf(cells, 1)
            multiplyWatts(points, cells)
            saveHistory(old, began, fromLevel, endLevel, minutes, peak, average, temp, pluggedType,
                points, cells)
            val duration = StringUtil.formatElapsedTime(context, minutes * 60_000.0, false, true)
            val summary = context.getString(R.string.charge_report_summary, added, duration,
                String.format("%.1f", peak), String.format("%.0f", temp))
            val details = context.getString(R.string.charge_report_details, chargerLabel(pluggedType), fromLevel,
                endLevel, String.format("%.1f", average))
            val manager = context.getSystemService(NotificationManager::class.java) ?: return@execute
            manager.createNotificationChannel(NotificationChannel(CHANNEL,
                context.getString(R.string.charge_report_channel), NotificationManager.IMPORTANCE_DEFAULT))
            val open = Intent(ACTION_REPORTS).setPackage(SETTINGS)
                .putExtra(EXTRA_START, began)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val graph = curveBitmap(points)
            try {
                val style = if (graph != null) {
                    Notification.BigPictureStyle().bigPicture(graph).setSummaryText("$summary\n$details")
                } else {
                    Notification.BigTextStyle().bigText("$summary\n$details")
                }
                manager.notifyAsUser(TAG, NOTIFICATION_ID, Notification.Builder(context, CHANNEL)
                    .setSmallIcon(R.drawable.rr_nowbar_bolt)
                    .setContentTitle(context.getString(R.string.charge_report_title))
                    .setContentText(summary)
                    .setStyle(style)
                    .setContentIntent(PendingIntent.getActivityAsUser(context, 0, open,
                        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT, null,
                        UserHandle.CURRENT))
                    .setAutoCancel(true)
                    .setTimeoutAfter(TIMEOUT_MS)
                    .build(), UserHandle.CURRENT)
            } finally {
                graph?.recycle()
            }
        }
    }

    private fun readHistory(): JSONArray = try {
        JSONArray(Settings.System.getStringForUser(
            context.contentResolver, KEY_HISTORY, UserHandle.USER_CURRENT) ?: "[]")
    } catch (e: Exception) {
        JSONArray()
    }

    private fun multiplyWatts(points: JSONArray, cells: Int) {
        if (cells <= 1) return
        for (i in 0 until points.length()) {
            val point = points.optJSONArray(i) ?: continue
            point.put(1, Math.round(point.optDouble(1, 0.0) * cells * 10) / 10.0)
        }
    }

    private fun correctOldEntry(entry: JSONObject, cells: Int) {
        if (cells == 0 || entry.has(ENTRY_CELLS)) return
        entry.put(ENTRY_CELLS, cells)
        for (key in arrayOf("peak", "avg")) {
            entry.put(key, Math.round(entry.optDouble(key, 0.0) * cells * 10) / 10.0)
        }
        entry.optJSONArray("curve")?.let { multiplyWatts(it, cells) }
    }

    private fun saveHistory(
        old: JSONArray,
        began: Long,
        fromLevel: Int,
        endLevel: Int,
        minutes: Long,
        peak: Float,
        average: Float,
        temp: Float,
        pluggedType: Int,
        points: JSONArray,
        cells: Int,
    ) {
        val resolver = context.contentResolver
        val days = Settings.System.getIntForUser(resolver, KEY_KEEP, 7, UserHandle.USER_CURRENT)
        val cutoff = System.currentTimeMillis() - days.coerceIn(1, 30) * DAY_MS
        val history = JSONArray()
        val session = JSONObject()
            .put("start", began).put("from", fromLevel).put("to", endLevel)
            .put("minutes", minutes).put("peak", Math.round(peak * 10) / 10.0)
            .put("avg", Math.round(average * 10) / 10.0).put("temp", Math.round(temp * 10) / 10.0)
            .put("plugged", pluggedType).put("curve", thinned(points))
        if (cells > 0) session.put(ENTRY_CELLS, cells)
        history.put(session)
        for (i in 0 until old.length()) {
            val entry = old.optJSONObject(i) ?: continue
            if (entry.optLong("start") < cutoff || history.length() >= MAX_SESSIONS) continue
            correctOldEntry(entry, cells)
            entry.optJSONArray("curve")?.let { entry.put("curve", thinned(it)) }
            history.put(entry)
        }
        // The settings provider throws past 32K chars a value and 40K bytes a package: the
        // history stays well under, oldest sessions out first.
        var json = history.toString()
        while (json.length > MAX_CHARS && history.length() > 1) {
            history.remove(history.length() - 1)
            json = history.toString()
        }
        try {
            Settings.System.putStringForUser(resolver, KEY_HISTORY, json, UserHandle.USER_CURRENT)
        } catch (e: RuntimeException) {
            Log.w(TAG, "Charge history not saved, keeping this session only", e)
            runCatching {
                Settings.System.putStringForUser(resolver, KEY_HISTORY,
                    JSONArray().put(history.get(0)).toString(), UserHandle.USER_CURRENT)
            }
        }
    }

    /** At most [STORED_POINTS] of [points], spread evenly; the notification draws them all. */
    private fun thinned(points: JSONArray): JSONArray {
        val n = points.length()
        if (n <= STORED_POINTS) return points
        val out = JSONArray()
        for (i in 0 until STORED_POINTS) out.put(points.opt(i * (n - 1) / (STORED_POINTS - 1)))
        return out
    }

    companion object {
        private const val TAG = "ChargeReport"
        private const val CHANNEL = "charge_report"
        private const val NOTIFICATION_ID = 0x5252
        const val KEY_ENABLED = "charge_report"
        /** Only report charges that added at least this many percent. */
        const val KEY_MINIMUM = "charge_report_min"
        /** JSON, newest first, for Remixer. */
        const val KEY_HISTORY = "charge_report_history"
        /** Days of history to keep. */
        const val KEY_KEEP = "charge_report_keep"
        private const val ACTION_REPORTS = "com.resurrection.settings.CHARGE_REPORTS"
        private const val SETTINGS = "com.android.settings"
        private const val EXTRA_START = "charge_report_start"
        private const val SAMPLE_MS = 30_000L
        private const val MAX_GAP_MS = 5 * 60 * 1000L
        private const val HOUR_MS = 60 * 60 * 1000.0
        private const val MIN_CHARGE_AH = 0.05
        private const val MAX_CELLS = 2
        private const val ENTRY_CELLS = "cells"
        private const val TIMEOUT_MS = 6 * 60 * 60 * 1000L
        private const val DAY_MS = 24 * 60 * 60 * 1000L
        private const val MAX_SESSIONS = 10
        /** Points sampled while charging; the history keeps [STORED_POINTS] of them. */
        private const val MAX_POINTS = 160
        private const val STORED_POINTS = 40
        private const val MAX_CHARS = 12_000
    }
}
