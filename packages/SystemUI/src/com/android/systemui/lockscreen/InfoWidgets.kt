/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.systemui.lockscreen

import android.app.AlarmManager
import android.app.usage.NetworkStatsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageEventsQuery
import android.app.usage.UsageStatsManager
import android.bluetooth.BluetoothClass
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener2
import android.hardware.SensorManager
import android.icu.text.TimeZoneNames
import android.net.NetworkTemplate
import android.os.BatteryManager
import android.os.PowerManager
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.Settings
import android.text.format.DateFormat
import android.text.format.Formatter
import android.view.View
import com.android.internal.util.android.OmniJawsClient
import com.android.settingslib.bluetooth.CachedBluetoothDevice
import com.android.systemui.res.R
import com.android.systemui.rr.charging.RrChargingStyles
import com.android.systemui.rr.island.IslandBluetoothMeta
import com.android.systemui.rr.lockwidgets.render.LockWidgetBoard
import com.android.systemui.rr.lockwidgets.render.LockWidgetContent
import com.android.systemui.rr.lockwidgets.render.LockWidgetSpec
import com.android.systemui.settings.UserTracker
import com.android.systemui.statusbar.NotificationLockscreenUserManager
import com.android.systemui.statusbar.policy.BatteryController
import com.android.systemui.statusbar.policy.BluetoothController
import com.android.systemui.statusbar.policy.NextAlarmController
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.time.DateTimeException
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

private val HOUR = TimeUnit.HOURS.toMillis(1)

private fun startOfDay(): Long =
    LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

private fun batteryIntent(context: Context): Intent? =
    context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))

private fun Context.clock(millis: Long): String =
    DateFormat.getTimeFormat(this).format(Date(millis))

internal class BatteryWidget(host: LockWidgetHost, private val controller: BatteryController) :
    LockWidget("battery", host) {

    private var level = 0
    private var plugged = false
    private var charging = false
    private var watts = 0
    private var degrees = 0
    private var full = -1L
    private var left: String? = null

    override val reloadMinutes = 1

    override val trigger: Boolean
        get() = plugged

    override suspend fun load() {
        host.io {
            val sticky = batteryIntent(context) ?: return@io
            val scale = sticky.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
            level = sticky.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) * 100 / scale
            plugged = sticky.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
            charging =
                sticky.getIntExtra(BatteryManager.EXTRA_STATUS, 0) ==
                    BatteryManager.BATTERY_STATUS_CHARGING
            degrees = sticky.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10
            watts = if (plugged) RrChargingStyles.watts(sticky) else 0
            full =
                if (!charging) {
                    -1L
                } else {
                    context.getSystemService(BatteryManager::class.java)?.computeChargeTimeRemaining()
                        ?: -1L
                }
        }
        changed()
    }

    override suspend fun listen(): Unit = coroutineScope {
        val callback =
            object : BatteryController.BatteryStateChangeCallback {
                override fun onBatteryLevelChanged(
                    level: Int,
                    pluggedIn: Boolean,
                    charging: Boolean,
                ) {
                    launch { load() }
                }
            }
        controller.addCallback(callback)
        controller.getEstimatedTimeRemainingString {
            launch {
                left = it
                changed()
            }
        }
        try {
            awaitCancellation()
        } finally {
            controller.removeCallback(callback)
        }
    }

    override fun state(size: Int): LockWidgetSpec {
        val percent = text(R.string.lock_widgets_percent, level)
        val status =
            when {
                level >= 100 && plugged -> text(R.string.lock_widgets_charged)
                charging && full > 0L -> text(R.string.lock_widgets_full_in, duration(full))
                charging -> text(R.string.lock_widgets_charging)
                plugged -> text(R.string.lock_widgets_plugged_in)
                else -> left?.takeIf { it.isNotBlank() } ?: text(R.string.lock_widgets_on_battery)
            }
        val power = if (watts > 0) text(R.string.lock_widgets_watts, watts) else ""
        val heat = if (degrees > 0) text(R.string.lock_widgets_celsius, degrees) else ""
        val fraction = level / 100f
        val icon = if (plugged) "bolt" else "battery"
        return when (size) {
            LockWidgetBoard.CIRCLE ->
                tile(
                    size,
                    text(R.string.lock_widgets_battery),
                    percent,
                    content = LockWidgetContent.Ring(fraction, center = level.toString()),
                )
            LockWidgetBoard.CARD ->
                tile(
                    size,
                    percent,
                    status,
                    iconKey = icon,
                    content =
                        LockWidgetContent.Ring(
                            fraction,
                            value = level.toString(),
                            unit = " %",
                            side = listOf(power, heat).filter { it.isNotEmpty() },
                        ),
                )
            LockWidgetBoard.WIDE ->
                tile(
                    size,
                    if (charging && full > 0L) {
                        text(R.string.lock_widgets_battery_full_in, level, duration(full))
                    } else {
                        text(R.string.lock_widgets_joined, percent, status)
                    },
                    power,
                    iconKey = icon,
                    trailing = heat,
                    content = LockWidgetContent.Ring(fraction),
                )
            else ->
                tile(
                    size,
                    percent,
                    status,
                    iconKey = icon,
                    content = LockWidgetContent.Ring(fraction),
                )
        }
    }

    override fun onClick(part: Int, view: View) = host.open(Intent(Intent.ACTION_POWER_USAGE_SUMMARY))
}

internal class DevicesWidget(host: LockWidgetHost, private val controller: BluetoothController) :
    LockWidget("devices", host) {

    private var items = emptyList<LockWidgetContent.Device>()
    private var known: Set<String>? = null
    private var fresh = false

    override val reloadMinutes = 5

    override val trigger: Boolean
        get() = fresh

    override suspend fun load() {
        val devices = controller.connectedDevices
        var audio = emptySet<String>()
        items = host.io {
            audio = devices.filter { it.kind() == "buds" }.mapNotNull { it.address }.toSet()
            buildList {
                val sticky = batteryIntent(context)
                val level = sticky?.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) ?: 0
                val scale = sticky?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
                add(device("phone", level * 100 / scale, text(R.string.lock_widgets_phone)))
                for (item in devices) {
                    val charge = IslandBluetoothMeta.readBattery(item).summaryLevel() ?: continue
                    val kind = item.kind()
                    val name =
                        when (kind) {
                            "buds" -> text(R.string.lock_widgets_buds)
                            "watch" -> text(R.string.lock_widgets_watch)
                            else -> item.name.orEmpty()
                        }
                    add(device(kind, charge, name))
                }
            }
        }
        val before = known
        known = audio
        if (before != null && audio.any { it !in before }) fresh = true
        if (audio.isEmpty()) fresh = false
        changed()
    }

    private fun device(kind: String, level: Int, name: String) =
        LockWidgetContent.Device(
            kind,
            level / 100f,
            text(R.string.lock_widgets_percent, level),
            name,
        )

    private fun CachedBluetoothDevice.kind(): String =
        when (device?.bluetoothClass?.majorDeviceClass) {
            BluetoothClass.Device.Major.AUDIO_VIDEO -> "buds"
            BluetoothClass.Device.Major.WEARABLE -> "watch"
            else -> "bt"
        }

    override suspend fun listen(): Unit = coroutineScope {
        val callback =
            object : BluetoothController.Callback {
                override fun onBluetoothStateChange(enabled: Boolean) {
                    launch { load() }
                }

                override fun onBluetoothDevicesChanged() {
                    launch { load() }
                }
            }
        controller.addCallback(callback)
        try {
            awaitCancellation()
        } finally {
            controller.removeCallback(callback)
        }
    }

    override fun onDoze() {
        fresh = false
    }

    override fun state(size: Int): LockWidgetSpec =
        tile(
            size,
            text(R.string.lock_widgets_devices),
            items.joinToString(", ") { "${it.label} ${it.value}" },
            content = LockWidgetContent.Devices(items.take(3)),
        )

    override fun onClick(part: Int, view: View) =
        host.open(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
}

internal class AlarmWidget(host: LockWidgetHost, private val controller: NextAlarmController) :
    LockWidget("alarm", host) {

    private var time = 0L

    private val left: Long
        get() = time - System.currentTimeMillis()

    override val trigger: Boolean
        get() = left in 1..HOUR

    override suspend fun listen() {
        val callback =
            object : NextAlarmController.NextAlarmChangeCallback {
                override fun onNextAlarmChanged(alarm: AlarmManager.AlarmClockInfo?) {
                    time = alarm?.triggerTime ?: 0L
                    changed()
                }
            }
        controller.addCallback(callback)
        try {
            awaitCancellation()
        } finally {
            controller.removeCallback(callback)
        }
    }

    override fun state(size: Int): LockWidgetSpec? {
        val wait = left
        if (time == 0L || wait <= 0L) return null
        val state =
            if (wait < 24 * HOUR) {
                text(R.string.lock_widgets_in, duration(wait))
            } else {
                SimpleDateFormat("EEEE", Locale.getDefault()).format(Date(time))
            }
        return tile(size, context.clock(time), state)
    }

    override fun onClick(part: Int, view: View) = host.open(Intent(AlarmClock.ACTION_SHOW_ALARMS))
}

internal class WeatherWidget(id: String, host: LockWidgetHost) : LockWidget(id, host) {

    private var info: OmniJawsClient.WeatherInfo? = null

    override val reloadMinutes = 30

    override suspend fun load() {
        info = host.io {
            try {
                val client = OmniJawsClient.get()
                if (client.isOmniJawsEnabled(context)) {
                    client.queryWeather(context)
                    client.weatherInfo
                } else {
                    null
                }
            } catch (_: RuntimeException) {
                null
            }
        }
        changed()
    }

    override suspend fun listen(): Unit = coroutineScope {
        val client = OmniJawsClient.get()
        val observer =
            object : OmniJawsClient.OmniJawsObserver {
                override fun weatherUpdated() = refresh()

                override fun updateSettings() = refresh()

                override fun weatherError(errorReason: Int) {
                    if (errorReason == OmniJawsClient.EXTRA_ERROR_DISABLED) refresh()
                }

                private fun refresh() {
                    launch { load() }
                }
            }
        client.addObserver(context, observer)
        try {
            awaitCancellation()
        } finally {
            client.removeObserver(context, observer)
        }
    }

    override fun state(size: Int): LockWidgetSpec {
        val now = info
        if (now == null) {
            return tile(
                size,
                text(R.string.lockscreen_widgets_weather_label),
                text(R.string.lock_widgets_no_weather),
                available = false,
            )
        }
        if (id == "sunset") return sun(size, now)
        val temp = text(R.string.lock_widgets_degrees, now.temp.orEmpty())
        val sky = weatherName(context, now.conditionCode, now.condition.orEmpty())
        val glyph = weatherGlyph(now.conditionCode, night(now, System.currentTimeMillis()))
        val today = now.forecasts?.firstOrNull()
        val high = today?.high.orEmpty()
        val low = today?.low.orEmpty()
        val known = high.isNotEmpty() && low.isNotEmpty() && high != "-" && low != "-"
        return when (size) {
            LockWidgetBoard.CIRCLE -> tile(size, temp, sky, iconKey = "")
            LockWidgetBoard.CARD ->
                tile(
                    size,
                    sky,
                    if (known) text(R.string.lock_widgets_high_low, high, low)
                    else now.city.orEmpty(),
                    iconKey = glyph,
                    content = LockWidgetContent.Headline(temp),
                )
            LockWidgetBoard.WIDE ->
                tile(
                    size,
                    text(R.string.lock_widgets_joined, temp, sky),
                    iconKey = glyph,
                    content = LockWidgetContent.Forecast(hours(now, temp, glyph)),
                )
            else ->
                tile(
                    size,
                    text(R.string.lock_widgets_temp_sky, temp, sky),
                    if (known) text(R.string.lock_widgets_range, low, high)
                    else now.city.orEmpty(),
                    iconKey = glyph,
                )
        }
    }

    private fun hours(
        now: OmniJawsClient.WeatherInfo,
        temp: String,
        glyph: String,
    ): List<LockWidgetContent.Hour> {
        val first = LockWidgetContent.Hour(text(R.string.lock_widgets_now), glyph, temp)
        val time = System.currentTimeMillis()
        val hourly =
            now.hourlyForecasts
                .orEmpty()
                .filter { it.timestamp > time + HOUR / 2 }
                .filterIndexed { i, _ -> i % 2 == 1 }
                .take(COLUMNS - 1)
        if (hourly.size == COLUMNS - 1) {
            val format =
                SimpleDateFormat(
                    if (DateFormat.is24HourFormat(context)) "H" else "h a",
                    Locale.getDefault(),
                )
            return listOf(first) +
                hourly.map {
                    LockWidgetContent.Hour(
                        format.format(Date(it.timestamp)),
                        weatherGlyph(it.conditionCode, night(now, it.timestamp)),
                        text(R.string.lock_widgets_degrees, Math.round(it.temperature).toString()),
                    )
                }
        }
        val today = LocalDate.now()
        return listOf(first) +
            now.forecasts.orEmpty().drop(1).take(COLUMNS - 1).mapIndexed { i, day ->
                LockWidgetContent.Hour(
                    today
                        .plusDays(i + 1L)
                        .dayOfWeek
                        .getDisplayName(TextStyle.SHORT, Locale.getDefault()),
                    weatherGlyph(day.conditionCode, false),
                    text(R.string.lock_widgets_degrees, day.high.orEmpty()),
                )
            }
    }

    private fun sun(size: Int, now: OmniJawsClient.WeatherInfo): LockWidgetSpec {
        if (now.sunrise <= 0L || now.sunset <= now.sunrise) {
            return tile(
                size,
                text(R.string.lock_widgets_sunset),
                text(R.string.lock_widgets_no_weather),
                available = false,
            )
        }
        val day = 24 * HOUR
        val shift = Math.floorDiv(System.currentTimeMillis() - now.sunrise, day)
        val rise = now.sunrise + shift * day
        val set = now.sunset + shift * day
        val time = System.currentTimeMillis()
        val up = time < set
        return tile(
            size,
            context.clock(if (up) set else rise + day),
            text(if (up) R.string.lock_widgets_sunset else R.string.lock_widgets_sunrise),
            content =
                LockWidgetContent.Arc(
                    if (up) (time - rise).toFloat() / (set - rise) else 0f
                ),
        )
    }

    private fun night(now: OmniJawsClient.WeatherInfo, time: Long): Boolean {
        if (now.sunrise <= 0L || now.sunset <= now.sunrise) return false
        val at = Math.floorMod(time - now.sunrise, 24 * HOUR)
        return at > now.sunset - now.sunrise
    }

    override fun onClick(part: Int, view: View) {
        host.background {
            val intent = OmniJawsClient.get().getWeatherActivityIntent(context)
            host.launch { host.open(intent) }
        }
    }

    override fun onLongClick(view: View): Boolean {
        host.open(OmniJawsClient.get().settingsIntent)
        return true
    }

    private companion object {
        const val COLUMNS = 6
    }
}

private fun weatherGlyph(code: Int, night: Boolean): String =
    when (code) {
        in 0..4, in 37..39, 45, 47 -> "storm"
        in 5..12, 35, 40 -> "rain"
        in 13..18, in 41..43, 46 -> "snow"
        in 19..22 -> "fog"
        in 23..25 -> "wind"
        26 -> "cloud"
        31, 33 -> "moon"
        32, 34, 36 -> if (night) "moon" else "sun"
        else -> if (night) "cloud" else "weather"
    }

private fun weatherName(context: Context, code: Int, raw: String): String {
    val res =
        when (code) {
            in 0..4, in 37..39, 45, 47 -> R.string.lock_widgets_sky_storm
            in 5..12, 35, 40 -> R.string.lock_widgets_sky_rain
            in 13..18, in 41..43, 46 -> R.string.lock_widgets_sky_snow
            in 19..22 -> R.string.lock_widgets_sky_fog
            in 23..25 -> R.string.lock_widgets_sky_wind
            in 26..28 -> R.string.lock_widgets_sky_cloudy
            29, 30, 44 -> R.string.lock_widgets_sky_partly
            in 31..34, 36 -> R.string.lock_widgets_sky_clear
            else -> 0
        }
    return if (res != 0) context.getString(res) else raw
}

internal class EventWidget(
    host: LockWidgetHost,
    private val users: UserTracker,
    private val privacy: NotificationLockscreenUserManager,
) : LockWidget("event", host) {

    private class Event(val id: Long, val title: String, val place: String, val from: Long, val to: Long)

    private var event: Event? = null

    override val reloadMinutes = 10

    override val trigger: Boolean
        get() = event?.let { it.from - System.currentTimeMillis() in 1..HOUR } == true

    override suspend fun load() {
        event = host.io { query() }
        changed()
    }

    private fun query(): Event? {
        val now = System.currentTimeMillis()
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon()
        ContentUris.appendId(uri, now)
        ContentUris.appendId(uri, startOfDay() + 24 * HOUR - 1)
        return try {
            users.userContentResolver
                .query(uri.build(), PROJECTION, SELECTION, null, CalendarContract.Instances.BEGIN)
                ?.use { cursor ->
                    var ongoing: Event? = null
                    while (cursor.moveToNext()) {
                        val item =
                            Event(
                                cursor.getLong(0),
                                cursor.getString(1).orEmpty(),
                                cursor.getString(2).orEmpty(),
                                cursor.getLong(3),
                                cursor.getLong(4),
                            )
                        if (item.from > now) return item
                        if (item.to > now) ongoing = item
                    }
                    ongoing
                }
        } catch (_: RuntimeException) {
            null
        }
    }

    override suspend fun listen(): Unit = coroutineScope {
        val observer =
            object : ContentObserver(null) {
                override fun onChange(selfChange: Boolean) {
                    launch { load() }
                }
            }
        val resolver = users.userContentResolver
        try {
            resolver.registerContentObserver(CalendarContract.CONTENT_URI, true, observer)
            awaitCancellation()
        } catch (_: SecurityException) {
            awaitCancellation()
        } finally {
            resolver.unregisterContentObserver(observer)
        }
    }

    override fun state(size: Int): LockWidgetSpec {
        val now = System.currentTimeMillis()
        val next = event?.takeIf { it.to > now }
        val content =
            if (size == LockWidgetBoard.WIDE) LockWidgetContent.Agenda
            else LockWidgetContent.Plain
        if (next == null) {
            return tile(
                size,
                text(R.string.lock_widgets_no_events),
                text(R.string.lock_widgets_today),
                content = content,
            )
        }
        val open = !host.locked() || privacy.userAllowsPrivateNotificationsInPublic(users.userId)
        val title =
            next.title.takeIf { open && it.isNotBlank() } ?: text(R.string.lock_widgets_event)
        if (size != LockWidgetBoard.WIDE) return tile(size, title, context.clock(next.from))
        val time =
            text(R.string.lock_widgets_span, context.clock(next.from), context.clock(next.to))
        return tile(
            size,
            title,
            if (open && next.place.isNotBlank()) {
                text(R.string.lock_widgets_joined, time, next.place)
            } else {
                time
            },
            trailing =
                if (next.from > now) text(R.string.lock_widgets_in, duration(next.from - now))
                else text(R.string.lock_widgets_now),
            content = content,
        )
    }

    override fun onClick(part: Int, view: View) {
        val next = event
        val uri =
            if (next != null) {
                ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, next.id)
            } else {
                CalendarContract.CONTENT_URI.buildUpon()
                    .appendPath("time")
                    .appendPath(System.currentTimeMillis().toString())
                    .build()
            }
        val intent = Intent(Intent.ACTION_VIEW).setData(uri)
        if (next != null) {
            intent.putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, next.from)
            intent.putExtra(CalendarContract.EXTRA_EVENT_END_TIME, next.to)
        }
        host.open(intent)
    }

    private companion object {
        val PROJECTION =
            arrayOf(
                CalendarContract.Instances.EVENT_ID,
                CalendarContract.Instances.TITLE,
                CalendarContract.Instances.EVENT_LOCATION,
                CalendarContract.Instances.BEGIN,
                CalendarContract.Instances.END,
            )
        const val SELECTION =
            "${CalendarContract.Instances.VISIBLE}=1" +
                " AND ${CalendarContract.Instances.ALL_DAY}=0" +
                " AND ${CalendarContract.Instances.SELF_ATTENDEE_STATUS}!=" +
                "${CalendarContract.Attendees.ATTENDEE_STATUS_DECLINED}"
    }
}

internal class StepsWidget(host: LockWidgetHost, private val sensors: SensorManager) :
    LockWidget("steps", host) {

    private val sensor = sensors.getDefaultSensor(Sensor.TYPE_STEP_COUNTER)
    private val prefs = context.getSharedPreferences("rr_lock_steps", Context.MODE_PRIVATE)
    private var day = prefs.getLong("day", -1L)
    private var steps = prefs.getFloat("steps", 0f)
    private var last = prefs.getFloat("last", -1f)
    private var lastAt = prefs.getLong("at", 0L)
    private var low = -1f
    private var following = false
    private var flushed: CompletableDeferred<Unit>? = null

    private val listener =
        object : SensorEventListener2 {
            override fun onSensorChanged(event: SensorEvent) {
                val value = event.values[0]
                val at = event.timestamp
                host.launch { count(value, at) }
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

            override fun onFlushCompleted(sensor: Sensor?) {
                flushed?.complete(Unit)
            }
        }

    override val reloadMinutes = 1

    init {
        if (sensor != null) {
            sensors.registerListener(
                listener,
                sensor,
                SensorManager.SENSOR_DELAY_NORMAL,
                BATCH_MICROS,
            )
        }
    }

    private fun count(value: Float, at: Long) {
        val today = LocalDate.now().toEpochDay()
        if (today != day) {
            day = today
            steps = 0f
            if (!following) last = -1f
        }
        following = true
        if (value < last && (low < 0f || value <= low)) {
            low = value
            return
        }
        val from = if (value < last) low else last
        low = -1f
        if (value == last) return
        if (from >= 0f && value - from <= mostSteps(at)) steps += value - from
        last = value
        lastAt = at
        prefs
            .edit()
            .putLong("day", day)
            .putFloat("steps", steps)
            .putFloat("last", last)
            .putLong("at", lastAt)
            .apply()
        changed()
    }

    private fun mostSteps(at: Long): Long =
        TimeUnit.NANOSECONDS.toSeconds(if (at < lastAt) at else at - lastAt) * STEPS_PER_SECOND +
            STEPS_AT_ONCE

    override suspend fun load() {
        if (sensor == null) return
        val done = CompletableDeferred<Unit>()
        flushed = done
        if (sensors.flush(listener)) withTimeoutOrNull(FLUSH_MILLIS) { done.await() }
        changed()
    }

    override fun release() {
        if (sensor != null) sensors.unregisterListener(listener)
    }

    override fun state(size: Int): LockWidgetSpec {
        if (sensor == null) {
            return tile(
                size,
                text(R.string.lock_widgets_steps),
                text(R.string.lock_widgets_no_sensor),
                available = false,
            )
        }
        val today = LocalDate.now().toEpochDay() == day
        val count = if (today) steps.toInt() else 0
        val numbers = NumberFormat.getIntegerInstance()
        val goal = host.settings.stepGoal.coerceAtLeast(1)
        val value = numbers.format(count)
        val fraction = count.toFloat() / goal
        return tile(
            size,
            value,
            text(
                if (size == LockWidgetBoard.CARD) R.string.lock_widgets_of_steps
                else R.string.lock_widgets_of,
                numbers.format(goal),
            ),
            content =
                LockWidgetContent.Ring(
                    fraction,
                    value = if (size == LockWidgetBoard.CARD) value else "",
                ),
        )
    }

    private companion object {
        const val BATCH_MICROS = 300_000_000
        const val FLUSH_MILLIS = 400L
        const val STEPS_PER_SECOND = 5
        const val STEPS_AT_ONCE = 100
    }
}

internal class DataUseWidget(host: LockWidgetHost) : LockWidget("datause", host) {

    private val stats = context.getSystemService(NetworkStatsManager::class.java)
    private var bytes = -1L

    override val reloadMinutes = 5

    override suspend fun load() {
        bytes = host.io {
            try {
                val template = NetworkTemplate.Builder(NetworkTemplate.MATCH_MOBILE).build()
                val bucket =
                    stats?.querySummaryForDevice(template, startOfDay(), System.currentTimeMillis())
                if (bucket != null) bucket.rxBytes + bucket.txBytes else 0L
            } catch (_: RuntimeException) {
                -1L
            }
        }
        changed()
    }

    override fun state(size: Int): LockWidgetSpec =
        tile(
            size,
            if (bytes < 0L) text(R.string.lock_widgets_no_value)
            else Formatter.formatShortFileSize(context, bytes),
            text(R.string.lock_widgets_data_today),
        )

    override fun onClick(part: Int, view: View) = host.open(Intent(Settings.ACTION_DATA_USAGE_SETTINGS))
}

internal class ScreenTimeWidget(
    host: LockWidgetHost,
    private val usage: UsageStatsManager,
    private val users: UserTracker,
) : LockWidget("screentime", host) {

    private var millis = 0L
    private var unlocks = 0

    override val reloadMinutes = 5

    override suspend fun load() {
        val (time, count) = host.io { query() }
        millis = time
        unlocks = count
        changed()
    }

    private fun query(): Pair<Long, Int> {
        val start = startOfDay()
        val now = System.currentTimeMillis()
        val request =
            UsageEventsQuery.Builder(start, now)
                .setUserId(users.userId)
                .setEventTypes(
                    UsageEvents.Event.SCREEN_INTERACTIVE,
                    UsageEvents.Event.SCREEN_NON_INTERACTIVE,
                    UsageEvents.Event.KEYGUARD_HIDDEN,
                )
                .build()
        val events =
            try {
                usage.queryEvents(request)
            } catch (_: RuntimeException) {
                null
            } ?: return 0L to 0
        val event = UsageEvents.Event()
        var total = 0L
        var count = 0
        var since = -1L
        var first = true
        while (events.getNextEvent(event)) {
            when (event.eventType) {
                UsageEvents.Event.SCREEN_INTERACTIVE -> {
                    if (since < 0L) since = event.timeStamp
                    first = false
                }
                UsageEvents.Event.SCREEN_NON_INTERACTIVE -> {
                    val from = if (since >= 0L) since else if (first) start else event.timeStamp
                    total += event.timeStamp - from
                    since = -1L
                    first = false
                }
                UsageEvents.Event.KEYGUARD_HIDDEN -> count++
            }
        }
        if (since >= 0L) {
            total += now - since
        } else if (first && context.getSystemService(PowerManager::class.java)?.isInteractive == true) {
            total = now - start
        }
        return total to count
    }

    override fun state(size: Int): LockWidgetSpec =
        tile(
            size,
            duration(millis),
            context.resources.getQuantityString(R.plurals.lock_widgets_unlocks, unlocks, unlocks),
        )

    override fun onClick(part: Int, view: View) = host.open(Intent(Settings.ACTION_APP_USAGE_SETTINGS))
}

internal class WorldClockWidget(host: LockWidgetHost) : LockWidget("world", host) {

    override fun state(size: Int): LockWidgetSpec {
        val zone =
            try {
                ZoneId.of(host.settings.worldZone)
            } catch (_: DateTimeException) {
                ZoneId.of(LockScreenWidgetsLayout.DEFAULT_WORLD)
            }
        val now = ZonedDateTime.now(zone)
        val locale = Locale.getDefault()
        val pattern =
            DateFormat.getBestDateTimePattern(
                locale,
                if (DateFormat.is24HourFormat(context)) "Hm" else "hm",
            )
        return tile(
            size,
            now.format(DateTimeFormatter.ofPattern(pattern, locale)),
            text(
                R.string.lock_widgets_joined,
                TimeZoneNames.getInstance(locale).getExemplarLocationName(zone.id)
                    ?: zone.id.substringAfterLast('/').replace('_', ' '),
                now.dayOfWeek.getDisplayName(TextStyle.FULL, locale),
            ),
        )
    }

    override fun onClick(part: Int, view: View) = host.open(Intent(AlarmClock.ACTION_SHOW_ALARMS))
}

internal class CountdownWidget(host: LockWidgetHost) : LockWidget("countdown", host) {

    override fun state(size: Int): LockWidgetSpec {
        val today = LocalDate.now()
        val picked =
            try {
                host.settings.countDate?.takeIf { it.isNotBlank() }?.let(LocalDate::parse)
            } catch (_: DateTimeException) {
                null
            }
        val date = picked ?: LocalDate.of(today.year + 1, 1, 1)
        val label =
            host.settings.countLabel?.takeIf { it.isNotBlank() }
                ?: if (picked == null) {
                    text(R.string.lock_widgets_new_year)
                } else {
                    date.format(
                        DateTimeFormatter.ofPattern(
                            DateFormat.getBestDateTimePattern(Locale.getDefault(), "dMMMM"),
                            Locale.getDefault(),
                        )
                    )
                }
        val days = ChronoUnit.DAYS.between(today, date).toInt()
        if (days <= 0) return tile(size, text(R.string.lock_widgets_today), label)
        val value =
            context.resources.getQuantityString(R.plurals.lock_widgets_days, days, days)
        if (size != LockWidgetBoard.CARD) return tile(size, value, label)
        val number = days.toString()
        return tile(
            size,
            value,
            label,
            content = LockWidgetContent.Stat(number, value.removePrefix(number)),
        )
    }
}
