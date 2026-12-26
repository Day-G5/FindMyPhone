package com.dextral.findphone.ui

import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import com.dextral.findphone.AppContainer
import com.dextral.findphone.R
import com.dextral.findphone.audio.CustomSoundMatcher
import com.dextral.findphone.audio.Sensitivity
import com.dextral.findphone.permissions.hasMic
import com.dextral.findphone.service.DetectionSession
import com.dextral.findphone.service.ListenState
import com.dextral.findphone.service.RunState
import kotlinx.coroutines.delay

/** A detection light. A tick and a spoken state go with the colour, so it can be read without seeing green. */
@Composable
private fun Indicator(label: String, lit: Boolean, detail: String = "") {
    val state = label + ": " + stringResource(if (lit) R.string.test_heard else R.string.test_not_heard)
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(24.dp).clip(CircleShape).background(if (lit) Color(0xFF2E7D32) else Color(0xFF9E9E9E))
                .clearAndSetSemantics { contentDescription = state; liveRegion = LiveRegionMode.Polite },
            contentAlignment = Alignment.Center,
        ) {
            if (lit) Text("\u2713", color = Color.White, style = MaterialTheme.typography.titleMedium)
        }
        Text(label, Modifier.padding(start = 12.dp).weight(1f), style = MaterialTheme.typography.titleMedium)
        Text(detail, style = MaterialTheme.typography.bodySmall)
    }
}

/**
 * Live level meter and detection lights. If the listening service is running it shows the service's own data;
 * otherwise it opens the microphone itself (only while this tab is open, nothing rings).
 */
@Composable
fun TestContent(c: AppContainer, mic: PermUi) {
    val ctx = LocalContext.current
    val s by c.prefs.settings.collectAsState()
    val run by ListenState.run.collectAsState()
    val live by ListenState.live.collectAsState()
    val listenError by ListenState.error.collectAsState()
    val micUnavailable by ListenState.micUnavailable.collectAsState()
    var micFailed by remember { mutableStateOf(false) }
    val now by produceState(SystemClock.elapsedRealtime()) { while (true) { value = SystemClock.elapsedRealtime(); delay(100) } }
    val templates = remember { c.samples.loadAll() }
    val customLimit = remember(templates, s.customSens) {
        if (templates.size >= 3) CustomSoundMatcher(templates, Sensitivity.customFactor(s.customSens)).threshold else Double.NaN
    }
    val own = run is RunState.Idle || run is RunState.Paused

    // Tied to start/stop, not just composition: leaving the app (Home button) must release the microphone.
    LifecycleStartEffect(own, s.detectionKey(), hasMic(ctx)) {
        var session: DetectionSession? = null
        micFailed = false
        if (own && hasMic(ctx)) {
            val detector = DetectionSession(s.toEngineConfig(templates))
            if (detector.start()) session = detector else micFailed = true
        }
        onStopOrDispose { session?.stop() }
    }

    fun lit(at: Long) = at != 0L && now - at < 1500

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Text(stringResource(R.string.test_title), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(bottom = 8.dp))
        if (!hasMic(ctx)) {
            PermissionRow(
                stringResource(R.string.perm_mic_needed), stringResource(R.string.test_mic_note),
                mic, stringResource(R.string.perm_allow_mic),
            )
        }
        val problem = when {
            micFailed -> R.string.test_mic_failed
            live.silent -> R.string.test_mic_silent
            else -> listenError
        }
        if (problem != null) {
            Text(
                stringResource(problem), color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(bottom = 8.dp),
            )
        }
        if (!own && !live.active && !micUnavailable) {
            Text(
                stringResource(R.string.test_ignoring), color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(bottom = 8.dp),
            )
        }
        when {
            !hasMic(ctx) && own -> Text(stringResource(R.string.test_allow_mic))
            !own -> Text(stringResource(R.string.test_using_service), style = MaterialTheme.typography.bodySmall)
            else -> Text(stringResource(R.string.test_nothing_rings), style = MaterialTheme.typography.bodySmall)
        }
        Text(stringResource(R.string.test_level), Modifier.padding(top = 16.dp), style = MaterialTheme.typography.labelLarge)
        LinearProgressIndicator(progress = { live.level }, modifier = Modifier.fillMaxWidth().height(16.dp))
        Text(
            stringResource(if (live.gateOpen) R.string.test_gate_open else R.string.test_gate_closed),
            style = MaterialTheme.typography.bodySmall,
        )

        Column(Modifier.padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (s.whistle) {
                val name = stringResource(R.string.whistle_title)
                Indicator(
                    name, lit(live.whistleAt),
                    if (live.whistleHz > 0) {
                        stringResource(R.string.test_whistle_detail, live.whistleHz.toInt(), (live.whistleProgress * 100).toInt())
                    } else "",
                )
                SensitivitySlider(name, s.whistleSens) { v -> c.prefs.update { it.copy(whistleSens = v) } }
            }
            if (s.clap) {
                Indicator(
                    stringResource(R.string.test_clap_indicator, s.clapCount), lit(live.clapAt),
                    if (lit(live.clapHeardAt)) stringResource(R.string.test_clap_heard) else "",
                )
                SensitivitySlider(stringResource(R.string.clap_title), s.clapSens) { v -> c.prefs.update { it.copy(clapSens = v) } }
            }
            if (s.custom && templates.size >= 3) {
                val name = stringResource(R.string.custom_title)
                Indicator(
                    name, lit(live.customAt),
                    if (live.customDistance.isNaN()) "" else stringResource(R.string.test_distance, live.customDistance, customLimit),
                )
                SensitivitySlider(name, s.customSens) { v -> c.prefs.update { it.copy(customSens = v) } }
            }
            if (!s.anyMode) Text(stringResource(R.string.test_no_mode))
        }
        Text(
            stringResource(R.string.test_tip),
            style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 16.dp),
        )
    }
}
