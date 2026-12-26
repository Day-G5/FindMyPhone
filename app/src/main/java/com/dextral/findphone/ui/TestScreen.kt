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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import com.dextral.findphone.AppContainer
import com.dextral.findphone.audio.CustomSoundMatcher
import com.dextral.findphone.audio.Sensitivity
import com.dextral.findphone.permissions.hasMic
import com.dextral.findphone.service.DetectionSession
import com.dextral.findphone.service.ListenState
import com.dextral.findphone.service.RunState
import kotlinx.coroutines.delay

@Composable
private fun Indicator(label: String, lit: Boolean, detail: String = "") {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(24.dp).clip(CircleShape).background(if (lit) Color(0xFF2E7D32) else Color(0xFF9E9E9E)))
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
        Text("Test and tune", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(bottom = 8.dp))
        if (!hasMic(ctx)) {
            PermissionRow(
                "Microphone permission needed",
                "The meter and the detection lights need the microphone. Audio is analysed on this phone and never leaves it.",
                mic, "Allow microphone",
            )
        }
        if (micFailed) {
            Text(
                "The microphone could not be opened. Another app may be using it (a call, a recorder or the assistant).",
                color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(bottom = 8.dp),
            )
        }
        val problem = listenError
        if (problem != null) {
            Text(problem, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
        when {
            !hasMic(ctx) && own -> Text("Allow the microphone above to see the meter.")
            !own -> Text("Using the running listener. Changes to sensitivity apply immediately.", style = MaterialTheme.typography.bodySmall)
            else -> Text("Nothing will ring while you test. Make your sound and watch the lights.", style = MaterialTheme.typography.bodySmall)
        }
        Text("Level", Modifier.padding(top = 16.dp), style = MaterialTheme.typography.labelLarge)
        LinearProgressIndicator(progress = { live.level }, modifier = Modifier.fillMaxWidth().height(16.dp))
        Text(if (live.gateOpen) "Sound detected (analysing)" else "Quiet (analysis idle, saves battery)", style = MaterialTheme.typography.bodySmall)

        Column(Modifier.padding(top = 16.dp)) {
            if (s.whistle) {
                Indicator("Whistle", lit(live.whistleAt), if (live.whistleHz > 0) "${live.whistleHz.toInt()} Hz  ${(live.whistleProgress * 100).toInt()}%" else "")
                SensitivitySlider(s.whistleSens) { v -> c.prefs.update { it.copy(whistleSens = v) } }
            }
            if (s.clap) {
                Indicator("Clap x${s.clapCount}", lit(live.clapAt), if (lit(live.clapHeardAt)) "clap heard" else "")
                SensitivitySlider(s.clapSens) { v -> c.prefs.update { it.copy(clapSens = v) } }
            }
            if (s.custom && templates.size >= 3) {
                Indicator(
                    "My sound", lit(live.customAt),
                    if (live.customDistance.isNaN()) "" else "distance %.1f / %.1f".format(live.customDistance, customLimit),
                )
                SensitivitySlider(s.customSens) { v -> c.prefs.update { it.copy(customSens = v) } }
            }
            if (!s.anyMode) Text("Turn on at least one mode on the home screen.")
        }
        Text(
            "Tip: if it triggers on its own, lower the sensitivity. If it misses you, raise it. Test from the distance you will really use.",
            style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 16.dp),
        )
    }
}
