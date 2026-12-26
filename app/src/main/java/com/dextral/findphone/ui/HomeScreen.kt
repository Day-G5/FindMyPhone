package com.dextral.findphone.ui

import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.dextral.findphone.AppContainer
import com.dextral.findphone.permissions.PermState
import com.dextral.findphone.service.ListenService
import com.dextral.findphone.service.ListenState
import com.dextral.findphone.service.RunState

@Composable
fun SensitivitySlider(value: Int, onChange: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Sensitivity", style = MaterialTheme.typography.labelMedium)
        Slider(value = value.toFloat(), onValueChange = { onChange(it.toInt()) }, valueRange = 0f..100f, modifier = Modifier.weight(1f).padding(horizontal = 8.dp))
        Text("$value", style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
fun ModeCard(
    title: String, subtitle: String, enabled: Boolean, canEnable: Boolean, onEnabled: (Boolean) -> Unit,
    footer: @Composable () -> Unit = {},
    content: @Composable () -> Unit,
) {
    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(subtitle, style = MaterialTheme.typography.bodySmall)
                }
                Switch(checked = enabled, onCheckedChange = onEnabled, enabled = canEnable)
            }
            if (enabled) content()
            footer()
        }
    }
}

@Composable
fun HomeScreen(
    c: AppContainer, run: RunState, error: String?, onToggle: () -> Unit, onNav: (Screen) -> Unit,
    mic: PermUi, notifications: PermUi, fullScreen: PermUi,
) {
    val ctx = LocalContext.current
    val s by c.prefs.settings.collectAsState()
    val micUnavailable by ListenState.micUnavailable.collectAsState()
    val deaf = run is RunState.Listening && micUnavailable
    val samples = c.samples.count()
    Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Find My Phone", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            TextButton(onClick = { onNav(Screen.SETTINGS) }) { Text("Settings") }
        }

        if (mic.state != PermState.GRANTED) {
            PermissionCard(
                title = "Microphone permission needed",
                body = if (mic.state == PermState.BLOCKED)
                    "Android will not show the permission request again. Allow the microphone in the app settings, then come back: listening starts by itself."
                else "Find My Phone listens for your whistle, your claps or the sound you recorded. Audio is analysed on this phone and never leaves it.",
                allowLabel = "Allow microphone", perm = mic, urgent = true,
            )
        }
        // Only once listening is on: the notification is how the user sees it and stops it from the shade.
        if (mic.state == PermState.GRANTED && notifications.state != PermState.GRANTED && run !is RunState.Idle) {
            PermissionCard(
                title = "Notifications are off",
                body = "Without them you cannot see that listening is on, and you cannot stop or pause it from the notification shade.",
                allowLabel = "Allow notifications", perm = notifications, urgent = false,
            )
        }

        if (mic.state == PermState.GRANTED && fullScreen.state != PermState.GRANTED) {
            PermissionCard(
                title = "Full-screen alert is off",
                body = "Android will not let the \"Found it!\" screen appear over the lock screen. The alarm still rings, vibrates and flashes, but you have to tap the notification to see it.",
                allowLabel = "Open settings", perm = fullScreen, urgent = false,
            )
        }

        Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
            Column(Modifier.padding(16.dp)) {
                val status = when (run) {
                    RunState.Idle -> "Not listening"
                    RunState.Listening -> if (deaf) "Microphone unavailable" else "Listening for: ${s.modeSummary()}"
                    is RunState.Paused -> "Paused until ${DateFormat.getTimeFormat(ctx).format(run.untilMs)}"
                }
                Text(status, style = MaterialTheme.typography.titleMedium)
                Text(
                    when {
                        run is RunState.Idle -> "Choose how to call your phone, then start listening."
                        run is RunState.Paused -> "The phone will not ring until listening resumes."
                        deaf -> "Another app may be using it. Still trying: listening resumes by itself once it is free."
                        else -> "Whistle, clap or play your sound and the phone rings."
                    },
                    style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 4.dp),
                )
                if (error != null) {
                    Text(error, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
                Button(onClick = onToggle, enabled = s.anyMode || run !is RunState.Idle, modifier = Modifier.fillMaxWidth().height(56.dp)) {
                    Text(if (run is RunState.Idle) "Start listening" else "Stop listening")
                }
                // Also in the notification, but that is not there for someone who turned notifications off.
                if (run !is RunState.Idle) {
                    OutlinedButton(
                        onClick = { if (run is RunState.Paused) ListenService.resume(ctx) else ListenService.pause(ctx) },
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    ) { Text(if (run is RunState.Paused) "Resume now" else "Pause 1 hour") }
                }
            }
        }

        ModeCard("Whistle", "A steady whistle of about half a second", s.whistle, true, { v -> c.prefs.update { it.copy(whistle = v) } }) {
            SensitivitySlider(s.whistleSens) { v -> c.prefs.update { it.copy(whistleSens = v) } }
        }
        ModeCard("Clap", "Clap ${s.clapCount} times quickly", s.clap, true, { v -> c.prefs.update { it.copy(clap = v) } }) {
            SensitivitySlider(s.clapSens) { v -> c.prefs.update { it.copy(clapSens = v) } }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (n in 2..3) FilterChip(selected = s.clapCount == n, onClick = { c.prefs.update { it.copy(clapCount = n) } }, label = { Text("$n claps") })
            }
        }
        ModeCard(
            "My own sound", if (samples >= 3) "Matches the sound or phrase you recorded" else "Record 3 samples first ($samples/3)",
            s.custom && samples >= 3, samples >= 3, { v -> c.prefs.update { it.copy(custom = v) } },
            footer = {
                OutlinedButton(
                    onClick = { onNav(Screen.SAMPLES) },
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                ) { Text(if (samples >= 3) "Re-record my sound" else "Record my sound") }
            },
        ) {
            SensitivitySlider(s.customSens) { v -> c.prefs.update { it.copy(customSens = v) } }
        }
        Text(
            "Audio is analysed on this phone as it is heard. It is never recorded, stored or sent anywhere.",
            style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(16.dp),
        )
    }
}
