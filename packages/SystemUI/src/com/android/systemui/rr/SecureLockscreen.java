/*
 * Copyright (C) 2026 Resurrection Remix
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.rr;

import android.app.ActivityManager;
import android.app.KeyguardManager;
import android.content.Context;
import android.provider.Settings;

import java.util.Arrays;
import java.util.Set;

/** Lockscreen security options from Remixer > Lockscreen > Security. */
public final class SecureLockscreen {

    public static final String QS_DISABLED = "rr_lockscreen_qs_disabled";
    public static final String TILES_REQUIRE_UNLOCK = "rr_qs_tiles_require_unlock";
    public static final String POWER_MENU_REQUIRE_UNLOCK = "rr_power_menu_require_unlock";
    public static final String SENSITIVE_TILES_KEY = "rr_qs_sensitive_tiles";
    public static final String TILE_CATALOG_KEY = "rr_qs_tile_catalog";

    private static final Set<String> DEFAULT_SENSITIVE_TILES = Set.of(
            "internet", "wifi", "cell", "bt", "airplane", "hotspot", "location", "nfc",
            "rrnetwork");

    private SecureLockscreen() {}

    public static boolean isEnabled(Context context, String key) {
        final int def = QS_DISABLED.equals(key) ? 0 : 1;
        return Settings.Secure.getIntForUser(context.getContentResolver(), key, def,
                ActivityManager.getCurrentUser()) != 0;
    }

    private static boolean isSensitive(Context context, String tileSpec) {
        final String list = Settings.Secure.getStringForUser(context.getContentResolver(),
                SENSITIVE_TILES_KEY, ActivityManager.getCurrentUser());
        if (list == null) return DEFAULT_SENSITIVE_TILES.contains(tileSpec);
        return Arrays.asList(list.split(",")).contains(tileSpec);
    }

    public static boolean isDeviceLocked(Context context) {
        final KeyguardManager km = context.getSystemService(KeyguardManager.class);
        return km != null && km.isDeviceLocked(ActivityManager.getCurrentUser());
    }

    public static boolean tileNeedsUnlock(Context context, String tileSpec) {
        return tileSpec != null && isEnabled(context, TILES_REQUIRE_UNLOCK)
                && isSensitive(context, tileSpec) && isDeviceLocked(context);
    }

    public static boolean powerMenuNeedsUnlock(Context context) {
        return isEnabled(context, POWER_MENU_REQUIRE_UNLOCK) && isDeviceLocked(context);
    }
}
