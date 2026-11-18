package com.dextral.findphone.ui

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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.dextral.findphone.AppContainer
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
fun ModeCard(title: String, subtitle: String, enabled: Boolean, canEnable: Boolean, onEnabled: (Boolean) -> Unit, content: @Composable () -> Unit) {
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
        }
    }
}

@Composable
fun HomeScreen(c: AppContainer, run: RunState, onToggle: () -> Unit, onNav: (Screen) -> Unit) {
    val s by c.prefs.settings.collectAsState()
    val samples = c.samples.count()
    Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
        Text("Find My Phone", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, modifier = Modifier.padding(16.dp))

        Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
            Column(Modifier.padding(16.dp)) {
                val status = when (run) {
                    RunState.Idle -> "Not listening"
                    RunState.Listening -> "Listening for: ${s.modeSummary()}"
                    is RunState.Paused -> "Paused (resumes in about an hour)"
                }
                Text(status, style = MaterialTheme.typography.titleMedium)
                Text(
                    if (run is RunState.Idle) "Choose how to call your phone, then start listening." else "Whistle, clap or play your sound and the phone rings.",
                    style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 4.dp),
                )
                Button(onClick = onToggle, enabled = s.anyMode || run !is RunState.Idle, modifier = Modifier.fillMaxWidth().height(56.dp)) {
                    Text(if (run is RunState.Idle) "Start listening" else "Stop listening")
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
        ) {
            SensitivitySlider(s.customSens) { v -> c.prefs.update { it.copy(customSens = v) } }
        }
        OutlinedButton(onClick = { onNav(Screen.SAMPLES) }, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
            Text(if (samples >= 3) "Re-record my sound" else "Record my sound")
        }
        OutlinedButton(onClick = { onNav(Screen.TEST) }, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) { Text("Test and tune detection") }
        OutlinedButton(onClick = { onNav(Screen.SETTINGS) }, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) { Text("Alarm and settings") }
        OutlinedButton(onClick = { onNav(Screen.BATTERY) }, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) { Text("Keep it running (battery help)") }
        Text(
            "Audio is analysed on this phone as it is heard. It is never recorded, stored or sent anywhere.",
            style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(16.dp),
        )
    }
}
