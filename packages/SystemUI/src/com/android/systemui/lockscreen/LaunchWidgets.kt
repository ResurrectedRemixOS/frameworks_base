/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-FileCopyrightText: 2024 the risingOS Android Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.systemui.lockscreen

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.content.pm.ShortcutInfo
import android.net.Uri
import android.view.View
import androidx.annotation.StringRes
import com.android.systemui.animation.Expandable
import com.android.systemui.keyguard.data.quickaffordance.KeyguardQuickAffordanceConfig
import com.android.systemui.keyguard.data.quickaffordance.KeyguardQuickAffordanceConfig.OnTriggeredResult
import com.android.systemui.res.R
import com.android.systemui.rr.lockwidgets.render.LockWidgetAppIcon
import com.android.systemui.rr.lockwidgets.render.LockWidgetBoard
import com.android.systemui.rr.lockwidgets.render.LockWidgetSpec
import com.android.systemui.settings.UserTracker
import dagger.Lazy

internal class ToolWidget(
    id: String,
    host: LockWidgetHost,
    @StringRes private val label: Int,
    private val run: (View) -> Unit,
) : LockWidget(id, host) {

    override fun state(size: Int): LockWidgetSpec = tile(size, text(label))

    override fun onClick(part: Int, view: View) {
        host.tick()
        run(view)
    }
}

internal fun LockWidgetHost.trigger(
    config: Lazy<out KeyguardQuickAffordanceConfig>
): (View) -> Unit = { view ->
    val result = config.get().onTriggered(Expandable.fromView(view))
    if (result is OnTriggeredResult.StartActivity) open(result.intent, result.canShowWhileLocked)
}

internal class AppWidget(id: String, host: LockWidgetHost, private val users: UserTracker) :
    LockWidget(id, host) {

    private val component =
        ComponentName.unflattenFromString(id.removePrefix(LockWidgetBoard.APP_PREFIX))
    private var source: String? = null
    private var name = ""
    private var icon: LockWidgetAppIcon? = null
    private var missing = component == null

    override suspend fun load() {
        val target = component ?: return
        val before = source
        val found = host.io {
            val manager = users.userContext.packageManager
            try {
                val info = manager.getActivityInfo(target, 0)
                val path = info.applicationInfo.sourceDir
                if (path == before) null
                else
                    Triple(
                        path,
                        info.loadLabel(manager).toString(),
                        LockWidgetAppIcon.of(info.loadIcon(manager)),
                    )
            } catch (_: PackageManager.NameNotFoundException) {
                Triple(null, "", null)
            }
        }
        if (found == null) return
        source = found.first
        name = found.second
        icon = found.third
        missing = icon == null
        changed()
    }

    override fun state(size: Int): LockWidgetSpec? {
        if (missing) return null
        return tile(
            size,
            name,
            iconKey = "app",
            icon = icon?.drawable,
            preserveIconColor = icon?.colored == true,
        )
    }

    override fun onClick(part: Int, view: View) {
        val target = component ?: return
        host.tick()
        host.open(
            Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)
                .setComponent(target)
                .addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
                )
        )
    }
}

internal class ShortcutWidget(id: String, host: LockWidgetHost, private val users: UserTracker) :
    LockWidget(id, host) {

    private val path = id.removePrefix(LockWidgetBoard.SHORTCUT_PREFIX)
    private val app = path.substringBefore('/')
    private val shortcutId = Uri.decode(path.substringAfter('/'))
    private val launcher = context.getSystemService(LauncherApps::class.java)
    private var shortcut: ShortcutInfo? = null
    private var icon: LockWidgetAppIcon? = null
    private var loaded = false

    override suspend fun load() {
        val before = shortcut
        var next = icon
        val found = host.io {
            val info = query()
            if (info != null && info.lastChangedTimestamp != before?.lastChangedTimestamp) {
                next =
                    launcher
                        ?.getShortcutIconDrawable(info, context.resources.displayMetrics.densityDpi)
                        ?.let(LockWidgetAppIcon::of)
            }
            info
        }
        if (loaded && found?.lastChangedTimestamp == before?.lastChangedTimestamp) return
        loaded = true
        shortcut = found
        icon = next
        changed()
    }

    private fun query(): ShortcutInfo? =
        try {
            launcher
                ?.getShortcuts(
                    LauncherApps.ShortcutQuery()
                        .setPackage(app)
                        .setShortcutIds(listOf(shortcutId))
                        .setQueryFlags(
                            LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or
                                LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST or
                                LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED
                        ),
                    users.userHandle,
                )
                ?.firstOrNull { it.isEnabled }
        } catch (_: RuntimeException) {
            null
        }

    override fun state(size: Int): LockWidgetSpec? {
        val info = shortcut
        if (info == null && loaded) return null
        return tile(
            size,
            info?.shortLabel?.toString().orEmpty(),
            iconKey = "link",
            icon = icon?.drawable,
            preserveIconColor = icon?.colored == true,
        )
    }

    override fun onClick(part: Int, view: View) {
        val info = shortcut ?: return
        host.tick()
        host.dismissed {
            try {
                launcher?.startShortcut(info, null, null)
            } catch (_: RuntimeException) {
                host.blocked(this)
            }
        }
    }
}
