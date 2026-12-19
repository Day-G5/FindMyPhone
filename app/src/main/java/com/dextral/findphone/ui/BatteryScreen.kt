package com.dextral.findphone.ui

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.dextral.findphone.AppContainer

/** Known vendor "autostart / app launch" screens; the first one that resolves on this phone is opened. */
private val AUTOSTART = listOf(
    ComponentName("com.coloros.safecenter", "com.coloros.safecenter.permission.startup.StartupAppListActivity"),
    ComponentName("com.coloros.safecenter", "com.coloros.safecenter.startupapp.StartupAppListActivity"),
    ComponentName("com.oppo.safe", "com.oppo.safe.permission.startup.StartupAppListActivity"),
    ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"),
    ComponentName("com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"),
    ComponentName("com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity"),
    ComponentName("com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.AddWhiteListActivity"),
    ComponentName("com.samsung.android.lool", "com.samsung.android.sm.ui.battery.BatteryActivity"),
)

private fun tryStart(c: Context, i: Intent): Boolean = try {
    c.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true
} catch (e: Exception) { false }

private fun openAutostart(c: Context): Boolean =
    AUTOSTART.any { tryStart(c, Intent().setComponent(it)) } ||
        tryStart(c, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${c.packageName}")))

@Composable
fun BatteryContent(c: AppContainer) {
    val ctx = LocalContext.current
    val s by c.prefs.settings.collectAsState()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Text("Keep it running", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(bottom = 8.dp))

        Text("Listening", style = MaterialTheme.typography.titleMedium)
        ToggleRow("Not while charging", "Ignore sounds while the phone is plugged in", s.skipWhenCharging) { v -> c.prefs.update { it.copy(skipWhenCharging = v) } }
        ToggleRow("Not while in use", "Ignore sounds while the screen is on", s.skipWhenScreenOn) { v -> c.prefs.update { it.copy(skipWhenScreenOn = v) } }
        ToggleRow("Keep CPU awake", "Helps listening continue with the screen off; uses more battery", s.keepCpuAwake) { v -> c.prefs.update { it.copy(keepCpuAwake = v) } }
        ToggleRow(
            "Offer to resume after restart",
            if (Build.VERSION.SDK_INT <= 29) "Listening restarts by itself after a reboot" else "Android 11+ needs you to open the app once after a reboot; a notification reminds you when notifications are allowed",
            s.resumeAfterBoot,
        ) { v ->
            c.prefs.update { it.copy(resumeAfterBoot = v) }
            if (!v) c.prefs.resumePending = false
        }

        Text("Battery help", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 24.dp))
        Text(
            "Some phones (Oppo/ColorOS, Xiaomi/MIUI, Vivo, Huawei, Samsung) stop background apps to save battery. " +
                "If listening stops after the screen has been off for a while, do these steps once:",
            style = MaterialTheme.typography.bodyMedium,
        )
        Step("1. Don't optimise battery for this app", "Choose \"Don't optimise\" / \"Unrestricted\" for Find My Phone.") {
            tryStart(ctx, Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) ||
                tryStart(ctx, Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS))
        }
        Step(
            "2. Allow auto-start / background activity",
            "Oppo/ColorOS: Settings > Apps > Auto-start (or Phone Manager > Privacy permissions > Startup manager), switch Find My Phone on. " +
                "Xiaomi/MIUI: Security > Permissions > Autostart. Also set Battery saver to \"No restrictions\".",
        ) { openAutostart(ctx) }
        Step("3. Lock the app in Recents", "Open the Recents screen, pull down or long-press the Find My Phone card and tap the lock icon so \"Clean all\" skips it.") {
            tryStart(ctx, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}")))
        }
        Step("4. Allow notifications", "The listening notification must stay visible; it is what keeps Android from stopping the microphone service.") {
            tryStart(ctx, Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName))
        }
        Text(
            "Android may still end listening on very aggressive phones. Test it: start listening, lock the phone for 30 minutes, then whistle.",
            style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 16.dp),
        )
    }
}

@Composable
private fun Step(title: String, body: String, action: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 16.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Text(body, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 4.dp))
        Button(onClick = { action() }) { Text("Open settings") }
    }
}
