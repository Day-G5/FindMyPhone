package com.dextral.findphone.ui

import android.app.Activity
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import android.os.SystemClock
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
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
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.dextral.findphone.AppContainer
import com.dextral.findphone.BuildConfig
import com.dextral.findphone.R
import com.dextral.findphone.data.AlarmSound
import com.dextral.findphone.permissions.openFullScreenIntentSettings
import com.dextral.findphone.service.AlarmController
import com.dextral.findphone.service.ListenState
import com.dextral.findphone.service.OWN_SOUND_TAIL_MS

@Composable
internal fun ToggleRow(title: String, note: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    // The whole row is the switch, so a screen reader reads the setting's name with its state.
    Row(
        Modifier.fillMaxWidth().toggleable(value = checked, role = Role.Switch, onValueChange = onChange)
            .heightIn(min = 48.dp).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 8.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (note.isNotEmpty()) Text(note, style = MaterialTheme.typography.bodySmall)
        }
        Switch(checked = checked, onCheckedChange = null)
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
    // While the preview plays, a running listener must ignore it: the siren is close enough to a whistle.
    fun endPreview() {
        alarm.stop()
        if (previewing) {
            previewing = false
            ListenState.ownSoundUntil = SystemClock.elapsedRealtime() + OWN_SOUND_TAIL_MS
        }
    }
    DisposableEffect(Unit) { onDispose { endPreview() } }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK) {
            @Suppress("DEPRECATION")
            val uri: Uri? = r.data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
            c.prefs.update { it.copy(alarmSound = AlarmSound.SYSTEM, alarmUri = uri?.toString() ?: "") }
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Text(stringResource(R.string.alarm_title), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(bottom = 8.dp))

        Text(stringResource(R.string.alarm_sound), style = MaterialTheme.typography.titleMedium)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (a in listOf(AlarmSound.SIREN, AlarmSound.BEEPS, AlarmSound.TWO_TONE)) {
                FilterChip(selected = s.alarmSound == a, onClick = { c.prefs.update { it.copy(alarmSound = a) } }, label = { Text(stringResource(a.label)) })
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            FilterChip(selected = s.alarmSound == AlarmSound.SYSTEM, onClick = {
                picker.launch(Intent(RingtoneManager.ACTION_RINGTONE_PICKER).putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM))
            }, label = { Text(stringResource(R.string.sound_system_pick)) })
        }
        Button(onClick = {
            if (previewing) endPreview()
            else {
                previewing = true
                ListenState.ownSoundUntil = Long.MAX_VALUE
                alarm.start(s, 4) { endPreview() }
            }
        }, modifier = Modifier.padding(top = 8.dp)) { Text(stringResource(if (previewing) R.string.preview_stop else R.string.preview_alarm)) }

        Text(
            pluralStringResource(R.plurals.rings_for, s.alarmSeconds, s.alarmSeconds),
            Modifier.padding(top = 16.dp), style = MaterialTheme.typography.bodyLarge,
        )
        val lengthDescription = stringResource(R.string.alarm_length)
        Slider(
            value = s.alarmSeconds.toFloat(), valueRange = 10f..120f,
            onValueChange = { v -> c.prefs.update { it.copy(alarmSeconds = (v / 5).toInt() * 5) } },
            modifier = Modifier.semantics { contentDescription = lengthDescription },
        )

        ToggleRow(stringResource(R.string.max_volume), stringResource(R.string.max_volume_note), s.maxVolume) { v -> c.prefs.update { it.copy(maxVolume = v) } }
        ToggleRow(stringResource(R.string.flashlight), "", s.flash) { v -> c.prefs.update { it.copy(flash = v) } }
        ToggleRow(stringResource(R.string.vibration), "", s.vibrate) { v -> c.prefs.update { it.copy(vibrate = v) } }
        Text(
            stringResource(R.string.alarm_dnd_note),
            style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(bottom = 8.dp),
        )

        Text(stringResource(R.string.ads), Modifier.padding(top = 16.dp), style = MaterialTheme.typography.titleMedium)
        if (adsRemoved) Text(stringResource(R.string.ads_removed))
        else Button(onClick = { c.billing.purchase(activity) }) {
            Text(price?.let { stringResource(R.string.remove_ads_price, it) } ?: stringResource(R.string.remove_ads))
        }
        if (privacyOptions) OutlinedButton(onClick = { c.ads.showPrivacyOptions(activity) }, modifier = Modifier.padding(top = 8.dp)) { Text(stringResource(R.string.ad_privacy)) }
        Text(
            stringResource(R.string.privacy_policy),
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
            OutlinedButton(onClick = onBack) { Text(stringResource(R.string.back)) }
            Text(stringResource(R.string.settings), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(start = 12.dp))
        }
        TabRow(selectedTabIndex = tab) {
            val tabs = listOf(R.string.tab_test, R.string.tab_alarm, R.string.tab_battery, R.string.tab_access)
            tabs.forEachIndexed { i, name ->
                Tab(selected = tab == i, onClick = { tab = i }, text = { Text(stringResource(name)) })
            }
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

@Composable
fun PermissionsContent(mic: PermUi, notifications: PermUi) {
    val ctx = LocalContext.current
    val fullScreen = fullScreenAllowed(ctx)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Text(stringResource(R.string.permissions_title), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(bottom = 8.dp))
        Text(
            stringResource(R.string.permissions_intro),
            style = MaterialTheme.typography.bodySmall,
        )

        PermissionRow(
            stringResource(R.string.perm_microphone), stringResource(R.string.perm_mic_note),
            mic, stringResource(R.string.perm_allow_mic),
        )
        PermissionRow(
            stringResource(R.string.perm_notifications), stringResource(R.string.perm_notif_note),
            notifications, stringResource(R.string.perm_allow_notif),
        )

        Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
            Text(stringResource(R.string.perm_fullscreen), style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(if (fullScreen) R.string.perm_allowed else R.string.perm_not_allowed),
                style = MaterialTheme.typography.bodyLarge,
                color = if (fullScreen) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
            )
            Text(
                stringResource(R.string.perm_fullscreen_note),
                style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 2.dp),
            )
            if (!fullScreen) {
                Button(onClick = { openFullScreenIntentSettings(ctx) }, modifier = Modifier.padding(top = 4.dp)) {
                    Text(stringResource(R.string.open_settings))
                }
            }
        }

        Text(
            stringResource(R.string.permissions_battery_hint),
            style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 16.dp),
        )
    }
}
