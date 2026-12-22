package com.dextral.findphone.ui

import android.app.Activity
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.app.NotificationManager
import android.provider.Settings as AndroidSettings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.dextral.findphone.AppContainer
import com.dextral.findphone.BuildConfig
import com.dextral.findphone.data.AlarmSound
import com.dextral.findphone.service.AlarmController

@Composable
internal fun ToggleRow(title: String, note: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 8.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (note.isNotEmpty()) Text(note, style = MaterialTheme.typography.bodySmall)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
fun AlarmSettingsContent(c: AppContainer, activity: ComponentActivity) {
    val ctx = LocalContext.current
    val s by c.prefs.settings.collectAsState()
    val adsRemoved by c.billing.adsRemoved.collectAsState()
    val price by c.billing.price.collectAsState()
    val privacyOptions by c.ads.privacyOptionsRequired.collectAsState()
    val alarm = remember { AlarmController(ctx) }
    var previewing by remember { mutableStateOf(false) }
    DisposableEffect(Unit) { onDispose { alarm.stop() } }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK) {
            @Suppress("DEPRECATION")
            val uri: Uri? = r.data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
            c.prefs.update { it.copy(alarmSound = AlarmSound.SYSTEM, alarmUri = uri?.toString() ?: "") }
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Text("Alarm and settings", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(bottom = 8.dp))

        Text("Alarm sound", style = MaterialTheme.typography.titleMedium)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (a in listOf(AlarmSound.SIREN, AlarmSound.BEEPS, AlarmSound.TWO_TONE)) {
                FilterChip(selected = s.alarmSound == a, onClick = { c.prefs.update { it.copy(alarmSound = a) } }, label = { Text(a.label) })
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            FilterChip(selected = s.alarmSound == AlarmSound.SYSTEM, onClick = {
                picker.launch(Intent(RingtoneManager.ACTION_RINGTONE_PICKER).putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM))
            }, label = { Text("Phone alarm tone...") })
        }
        Button(onClick = {
            if (previewing) { alarm.stop(); previewing = false }
            else { previewing = true; alarm.start(s, 4) { previewing = false } }
        }, modifier = Modifier.padding(top = 8.dp)) { Text(if (previewing) "Stop preview" else "Preview alarm (4 s)") }

        Text("Rings for ${s.alarmSeconds} seconds", Modifier.padding(top = 16.dp), style = MaterialTheme.typography.bodyLarge)
        Slider(value = s.alarmSeconds.toFloat(), onValueChange = { v -> c.prefs.update { it.copy(alarmSeconds = (v / 5).toInt() * 5) } }, valueRange = 10f..120f)

        ToggleRow("Maximum volume", "Sets the alarm volume to the maximum while ringing, then restores it", s.maxVolume) { v -> c.prefs.update { it.copy(maxVolume = v) } }
        ToggleRow("Flashlight blinking", "", s.flash) { v -> c.prefs.update { it.copy(flash = v) } }
        ToggleRow("Vibration", "", s.vibrate) { v -> c.prefs.update { it.copy(vibrate = v) } }
        Text(
            "The alarm uses the alarm volume, so it rings even in silent or vibrate mode. Do Not Disturb set to \"Total silence\" or \"Alarms off\" is respected and will mute it.",
            style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(bottom = 8.dp),
        )

        Text("Ads", Modifier.padding(top = 16.dp), style = MaterialTheme.typography.titleMedium)
        if (adsRemoved) Text("Ads removed. Thank you!")
        else Button(onClick = { c.billing.purchase(activity) }) { Text("Remove ads" + (price?.let { " ($it)" } ?: "")) }
        if (privacyOptions) OutlinedButton(onClick = { c.ads.showPrivacyOptions(activity) }, modifier = Modifier.padding(top = 8.dp)) { Text("Ad privacy choices") }
        Text(
            "Privacy policy",
            Modifier.padding(top = 16.dp).clickable { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(BuildConfig.PRIVACY_POLICY_URL))) },
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

@Composable
fun SettingsScreen(
    c: AppContainer, activity: ComponentActivity, onBack: () -> Unit,
    mic: PermUi, notifications: PermUi,
) {
    var tab by rememberSaveable { mutableStateOf(0) }
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedButton(onClick = onBack) { Text("Back") }
            Text("Settings", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(start = 12.dp))
        }
        TabRow(selectedTabIndex = tab) {
            Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("Test") })
            Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("Alarm") })
            Tab(selected = tab == 2, onClick = { tab = 2 }, text = { Text("Battery") })
            Tab(selected = tab == 3, onClick = { tab = 3 }, text = { Text("Access") })
        }
        Box(Modifier.weight(1f)) {
            when (tab) {
                0 -> TestContent(c, mic)
                1 -> AlarmSettingsContent(c, activity)
                2 -> BatteryContent(c)
                else -> PermissionsContent(mic, notifications)
            }
        }
    }
}

/** Full-screen-intent state: an Android 14+ permission the app cannot request, only link to. */
@Composable
private fun fullScreenAllowed(ctx: android.content.Context): Boolean {
    if (Build.VERSION.SDK_INT < 34) return true
    val manager = ctx.getSystemService(NotificationManager::class.java)
    var allowed by remember { mutableStateOf(manager.canUseFullScreenIntent()) }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) allowed = manager.canUseFullScreenIntent()
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    return allowed
}

@Composable
fun PermissionsContent(mic: PermUi, notifications: PermUi) {
    val ctx = LocalContext.current
    val fullScreen = fullScreenAllowed(ctx)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Text("Permissions", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(bottom = 8.dp))
        Text(
            "Android only shows each request a limited number of times. When it stops asking, the button below opens the app settings instead.",
            style = MaterialTheme.typography.bodySmall,
        )

        PermissionRow(
            "Microphone",
            "Hears your whistle, claps or recorded sound. Nothing can start without it. Audio is analysed on this phone and never leaves it.",
            mic, "Allow microphone",
        )
        PermissionRow(
            "Notifications",
            "Shows what listening is doing and lets you stop or pause it from the shade. Listening still works without them, but you cannot see it is on.",
            notifications, "Allow notifications",
        )

        Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
            Text("Full-screen alert", style = MaterialTheme.typography.titleMedium)
            Text(
                if (fullScreen) "Allowed" else "Not allowed",
                style = MaterialTheme.typography.bodyLarge,
                color = if (fullScreen) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
            )
            Text(
                "Lets the \"Found it!\" screen appear over the lock screen when the alarm rings.",
                style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 2.dp),
            )
            if (!fullScreen) {
                Button(
                    onClick = {
                        ctx.startActivity(Intent(AndroidSettings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:${ctx.packageName}")))
                    },
                    modifier = Modifier.padding(top = 4.dp),
                ) { Text("Open settings") }
            }
        }

        Text(
            "Battery and autostart options are in the Battery tab.",
            style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 16.dp),
        )
    }
}
