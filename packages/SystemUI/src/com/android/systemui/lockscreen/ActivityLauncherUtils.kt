/*
 * Copyright (C) 2023-2025 the risingOS Android Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.android.systemui.lockscreen

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.AlarmClock
import android.view.View
import android.widget.Toast
import androidx.annotation.StringRes
import com.android.systemui.animation.Expandable
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.plugins.ActivityStarter
import com.android.systemui.res.R
import com.android.systemui.wallet.controller.QuickAccessWalletController
import javax.inject.Inject

@SysUISingleton
class ActivityLauncherUtils
@Inject
constructor(
    private val context: Context,
    private val activityStarter: ActivityStarter,
    private val walletController: QuickAccessWalletController,
) {

    companion object {
        private const val SERVICE_PACKAGE = "org.omnirom.omnijaws"
    }

    private val packageManager: PackageManager = context.packageManager

    fun launchAppIfAvailable(launchIntent: Intent, @StringRes appTypeResId: Int) {
        val apps =
            packageManager.queryIntentActivities(launchIntent, PackageManager.MATCH_DEFAULT_ONLY)
        if (apps.isNotEmpty()) {
            activityStarter.startActivity(launchIntent, true)
        } else {
            showNoDefaultAppFoundToast(appTypeResId)
        }
    }

    fun launchTimer() {
        val launchIntent = Intent(AlarmClock.ACTION_SET_TIMER)
        launchAppIfAvailable(launchIntent, R.string.clock_timer)
    }

    fun launchCalculator() {
        val launchIntent =
            Intent(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_APP_CALCULATOR) }
        launchAppIfAvailable(launchIntent, R.string.calculator)
    }

    fun launchWeatherApp() {
        val launchIntent =
            Intent(Intent.ACTION_MAIN).apply {
                setClassName(SERVICE_PACKAGE, "$SERVICE_PACKAGE.WeatherActivity")
            }
        launchAppIfAvailable(launchIntent, R.string.omnijaws_weather)
    }

    fun launchWalletApp(view: View? = null) {
        val controller = view?.let { Expandable.fromView(it).activityTransitionController() }
        walletController.startQuickAccessUiIntent(activityStarter, controller, true)
    }

    fun launchQrScanner() {
        val qrScannerComponent =
            context.resources.getString(com.android.internal.R.string.config_defaultQrCodeComponent)
        val component =
            if (qrScannerComponent.isNotEmpty()) {
                ComponentName.unflattenFromString(qrScannerComponent)
            } else {
                null
            }
        if (component == null) {
            Toast.makeText(context, R.string.qr_scanner_unavailable, Toast.LENGTH_SHORT).show()
            return
        }
        val intent =
            Intent().apply {
                this.component = component
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        activityStarter.startActivity(intent, true)
    }

    private fun showNoDefaultAppFoundToast(@StringRes appTypeResId: Int) {
        Toast.makeText(
                context,
                context.getString(R.string.no_default_app_found, context.getString(appTypeResId)),
                Toast.LENGTH_SHORT,
            )
            .show()
    }
}
