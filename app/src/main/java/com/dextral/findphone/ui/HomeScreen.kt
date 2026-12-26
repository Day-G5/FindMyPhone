package com.dextral.findphone.ui

import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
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
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.dextral.findphone.AppContainer
import com.dextral.findphone.R
import com.dextral.findphone.data.formatMinuteOfDay
import com.dextral.findphone.permissions.PermState
import com.dextral.findphone.service.ListenService
import com.dextral.findphone.service.ListenState
import com.dextral.findphone.service.RunState

/** [mode] names the slider for screen readers, which would otherwise hear several identical "Sensitivity" sliders. */
@Composable
fun SensitivitySlider(mode: String, value: Int, onChange: (Int) -> Unit) {
    val description = stringResource(R.string.sensitivity_for, mode)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.sensitivity), style = MaterialTheme.typography.labelMedium)
        Slider(
            value = value.toFloat(), onValueChange = { onChange(it.toInt()) }, valueRange = 0f..100f,
            modifier = Modifier.weight(1f).padding(horizontal = 8.dp).semantics { contentDescription = description },
        )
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
            // The whole header is the switch, so a screen reader reads the mode's name with its state.
            Row(
                Modifier.toggleable(value = enabled, enabled = canEnable, role = Role.Switch, onValueChange = onEnabled)
                    .heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(subtitle, style = MaterialTheme.typography.bodySmall)
                }
                Switch(checked = enabled, onCheckedChange = null, enabled = canEnable)
            }
            if (enabled) content()
            footer()
        }
    }
}

@Composable
fun HomeScreen(
    c: AppContainer, run: RunState, error: Int?, onToggle: () -> Unit, onNav: (Screen) -> Unit,
    mic: PermUi, notifications: PermUi, fullScreen: PermUi,
) {
    val ctx = LocalContext.current
    val s by c.prefs.settings.collectAsState()
    val micUnavailable by ListenState.micUnavailable.collectAsState()
    val quietNow by ListenState.quiet.collectAsState()
    val deaf = run is RunState.Listening && micUnavailable
    val quiet = run is RunState.Listening && !deaf && quietNow
    val samples = c.samples.count()
    Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            TextButton(onClick = { onNav(Screen.SETTINGS) }) { Text(stringResource(R.string.settings)) }
        }

        if (mic.state != PermState.GRANTED) {
            PermissionCard(
                title = stringResource(R.string.perm_mic_needed),
                body = stringResource(
                    if (mic.state == PermState.BLOCKED) R.string.perm_mic_home_blocked else R.string.perm_mic_home,
                ),
                allowLabel = stringResource(R.string.perm_allow_mic), perm = mic, urgent = true,
            )
        }
        // Only once listening is on: the notification is how the user sees it and stops it from the shade.
        if (mic.state == PermState.GRANTED && notifications.state != PermState.GRANTED && run !is RunState.Idle) {
            PermissionCard(
                title = stringResource(R.string.perm_notif_off),
                body = stringResource(R.string.perm_notif_home),
                allowLabel = stringResource(R.string.perm_allow_notif), perm = notifications, urgent = false,
            )
        }

        if (mic.state == PermState.GRANTED && fullScreen.state != PermState.GRANTED) {
            PermissionCard(
                title = stringResource(R.string.perm_fullscreen_off),
                body = stringResource(R.string.perm_fullscreen_home),
                allowLabel = stringResource(R.string.open_settings), perm = fullScreen, urgent = false,
            )
        }

        Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
            Column(Modifier.padding(16.dp)) {
                val status = when {
                    run is RunState.Paused ->
                        stringResource(R.string.status_paused, DateFormat.getTimeFormat(ctx).format(run.untilMs))
                    run is RunState.Idle -> stringResource(R.string.status_idle)
                    deaf -> stringResource(R.string.status_deaf)
                    quiet -> stringResource(R.string.status_quiet, formatMinuteOfDay(ctx, s.quietEnd))
                    else -> stringResource(R.string.listening_for, s.modeSummary(ctx))
                }
                Text(
                    status, style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
                Text(
                    stringResource(
                        when {
                            run is RunState.Idle -> R.string.hint_idle
                            run is RunState.Paused -> R.string.hint_paused
                            deaf -> R.string.hint_deaf
                            quiet -> R.string.hint_quiet
                            else -> R.string.hint_listening
                        }
                    ),
                    style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 4.dp),
                )
                if (error != null) {
                    Text(stringResource(error), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
                Button(onClick = onToggle, enabled = s.anyMode || run !is RunState.Idle, modifier = Modifier.fillMaxWidth().height(56.dp)) {
                    Text(stringResource(if (run is RunState.Idle) R.string.start_listening else R.string.stop_listening))
                }
                // Also in the notification, but that is not there for someone who turned notifications off.
                if (run !is RunState.Idle) {
                    OutlinedButton(
                        onClick = { if (run is RunState.Paused) ListenService.resume(ctx) else ListenService.pause(ctx) },
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    ) { Text(stringResource(if (run is RunState.Paused) R.string.action_resume else R.string.action_pause)) }
                }
            }
        }

        val whistleName = stringResource(R.string.whistle_title)
        ModeCard(whistleName, stringResource(R.string.whistle_subtitle), s.whistle, true, { v -> c.prefs.update { it.copy(whistle = v) } }) {
            SensitivitySlider(whistleName, s.whistleSens) { v -> c.prefs.update { it.copy(whistleSens = v) } }
        }
        val clapName = stringResource(R.string.clap_title)
        ModeCard(clapName, pluralStringResource(R.plurals.clap_subtitle, s.clapCount, s.clapCount), s.clap, true, { v -> c.prefs.update { it.copy(clap = v) } }) {
            SensitivitySlider(clapName, s.clapSens) { v -> c.prefs.update { it.copy(clapSens = v) } }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (n in 2..3) FilterChip(
                    selected = s.clapCount == n, onClick = { c.prefs.update { it.copy(clapCount = n) } },
                    label = { Text(pluralStringResource(R.plurals.clap_count, n, n)) },
                )
            }
        }
        val customName = stringResource(R.string.custom_title)
        ModeCard(
            customName,
            if (samples >= 3) stringResource(R.string.custom_subtitle_ready) else stringResource(R.string.custom_subtitle_missing, samples),
            s.custom && samples >= 3, samples >= 3, { v -> c.prefs.update { it.copy(custom = v) } },
            footer = {
                OutlinedButton(
                    onClick = { onNav(Screen.SAMPLES) },
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                ) { Text(stringResource(if (samples >= 3) R.string.rerecord_my_sound else R.string.record_my_sound)) }
            },
        ) {
            SensitivitySlider(customName, s.customSens) { v -> c.prefs.update { it.copy(customSens = v) } }
        }
        Text(
            stringResource(R.string.home_privacy_note),
            style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(16.dp),
        )
    }
}
