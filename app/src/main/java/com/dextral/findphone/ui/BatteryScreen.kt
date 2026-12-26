package com.dextral.findphone.ui

import android.app.TimePickerDialog
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dextral.findphone.AppContainer
import com.dextral.findphone.R
import com.dextral.findphone.data.formatMinuteOfDay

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

private fun pickTime(c: Context, minute: Int, onPicked: (Int) -> Unit) {
    TimePickerDialog(
        c, { _, hour, min -> onPicked(hour * 60 + min) }, minute / 60, minute % 60, DateFormat.is24HourFormat(c),
    ).show()
}

@Composable
fun BatteryContent(c: AppContainer) {
    val ctx = LocalContext.current
    val s by c.prefs.settings.collectAsState()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Text(stringResource(R.string.battery_title), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(bottom = 8.dp))

        Text(stringResource(R.string.battery_listening), style = MaterialTheme.typography.titleMedium)
        ToggleRow(stringResource(R.string.skip_charging), stringResource(R.string.skip_charging_note), s.skipWhenCharging) { v -> c.prefs.update { it.copy(skipWhenCharging = v) } }
        ToggleRow(stringResource(R.string.skip_screen), stringResource(R.string.skip_screen_note), s.skipWhenScreenOn) { v -> c.prefs.update { it.copy(skipWhenScreenOn = v) } }
        ToggleRow(stringResource(R.string.quiet_hours), stringResource(R.string.quiet_hours_note), s.quietHours) { v -> c.prefs.update { it.copy(quietHours = v) } }
        if (s.quietHours) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { pickTime(ctx, s.quietStart) { m -> c.prefs.update { it.copy(quietStart = m) } } }) {
                    Text(stringResource(R.string.quiet_from, formatMinuteOfDay(ctx, s.quietStart)))
                }
                OutlinedButton(onClick = { pickTime(ctx, s.quietEnd) { m -> c.prefs.update { it.copy(quietEnd = m) } } }) {
                    Text(stringResource(R.string.quiet_to, formatMinuteOfDay(ctx, s.quietEnd)))
                }
            }
        }
        ToggleRow(stringResource(R.string.keep_cpu), stringResource(R.string.keep_cpu_note), s.keepCpuAwake) { v -> c.prefs.update { it.copy(keepCpuAwake = v) } }
        ToggleRow(
            stringResource(R.string.resume_boot),
            stringResource(if (Build.VERSION.SDK_INT <= 29) R.string.resume_boot_auto else R.string.resume_boot_manual),
            s.resumeAfterBoot,
        ) { v -> c.prefs.update { it.copy(resumeAfterBoot = v) } }

        Text(stringResource(R.string.battery_help), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 24.dp))
        Text(stringResource(R.string.battery_help_intro), style = MaterialTheme.typography.bodyMedium)
        Step(stringResource(R.string.step_optimise_title), stringResource(R.string.step_optimise_body)) {
            tryStart(ctx, Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) ||
                tryStart(ctx, Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS))
        }
        Step(stringResource(R.string.step_autostart_title), stringResource(R.string.step_autostart_body)) { openAutostart(ctx) }
        Step(stringResource(R.string.step_lock_title), stringResource(R.string.step_lock_body)) {
            tryStart(ctx, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}")))
        }
        Step(stringResource(R.string.step_notif_title), stringResource(R.string.step_notif_body)) {
            tryStart(ctx, Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName))
        }
        Text(
            stringResource(R.string.battery_test_hint),
            style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 16.dp),
        )
    }
}

@Composable
private fun Step(title: String, body: String, action: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 16.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Text(body, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 4.dp))
        Button(onClick = { action() }) { Text(stringResource(R.string.open_settings)) }
    }
}
