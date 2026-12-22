package com.dextral.findphone.ui

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.dextral.findphone.AppContainer
import com.dextral.findphone.audio.CustomSoundMatcher
import com.dextral.findphone.audio.SAMPLE_RATE
import com.dextral.findphone.audio.Segmenter
import com.dextral.findphone.audio.Sensitivity
import com.dextral.findphone.data.SampleStore
import com.dextral.findphone.permissions.hasMic
import com.dextral.findphone.service.ListenState
import com.dextral.findphone.service.RunState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.sqrt

private const val RECORD_SECONDS = 3

/** What one recording attempt produced: a usable clip, a microphone that would not open, or an unclear clip. */
private sealed interface Take {
    class Ok(val pcm: FloatArray) : Take

    /** The recorder could not be opened at all: another app holds the microphone, or the permission went away. */
    data object NoMic : Take

    /** The recorder worked, but the clip was too quiet, too short, or had no quiet moment around the sound. */
    data object Unclear : Take
}

/** Records 2.5-3 s of audio and trims silence. */
@SuppressLint("MissingPermission")
private suspend fun recordSample(onLevel: (Float) -> Unit): Take = withContext(Dispatchers.IO) {
    val total = SAMPLE_RATE * RECORD_SECONDS
    val minBuf = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
    val out = FloatArray(total)
    var n = 0
    var rec: AudioRecord? = null
    try {
        rec = AudioRecord(MediaRecorder.AudioSource.MIC, SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(minBuf, 16384))
        if (rec.state != AudioRecord.STATE_INITIALIZED) return@withContext Take.NoMic
        val buf = ShortArray(1600)
        rec.startRecording()
        while (n < total) {
            val got = rec.read(buf, 0, minOf(buf.size, total - n))
            if (got <= 0) break
            var e = 0f
            for (i in 0 until got) { out[n + i] = buf[i] / 32768f; e += out[n + i] * out[n + i] }
            onLevel((sqrt(e / got) * 6f).coerceIn(0f, 1f))
            n += got
        }
    } catch (e: Exception) {
        return@withContext Take.NoMic // microphone busy or unavailable
    } finally {
        try { rec?.stop() } catch (_: Exception) {}
        rec?.release()
    }
    val trimmed = Segmenter.trim(out.copyOf(n))
    var peak = 0f
    for (v in trimmed) if (kotlin.math.abs(v) > peak) peak = kotlin.math.abs(v)
    when {
        trimmed.size < SAMPLE_RATE / 4 || peak < 0.02f -> Take.Unclear
        // No quiet moment before/after: this is steady background noise, not a distinct sound.
        trimmed.size >= (n * 0.95f).toInt() -> Take.Unclear
        else -> Take.Ok(trimmed)
    }
}

/** True when [candidate] is close enough to the samples already recorded to be the same sound. */
private suspend fun matchesExisting(c: AppContainer, candidate: FloatArray, slot: Int): Boolean =
    withContext(Dispatchers.IO) {
        val others = (0 until SampleStore.SLOTS).filter { it != slot }.mapNotNull { c.samples.load(it) }
        if (others.isEmpty()) true
        else {
            val matcher = CustomSoundMatcher(others, Sensitivity.customFactor(c.prefs.settings.value.customSens))
            matcher.distanceToNearest(candidate) <= CustomSoundMatcher.MAX_TEMPLATE_DISTANCE
        }
    }

@Composable
fun SamplesScreen(c: AppContainer, mic: PermUi, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var version by remember { mutableIntStateOf(0) } // bump to refresh the slot list
    var recording by remember { mutableIntStateOf(-1) }
    var level by remember { mutableStateOf(0f) }
    var message by remember { mutableStateOf("") }
    val listening = ListenState.run.collectAsState().value !is RunState.Idle
    @Suppress("UNUSED_EXPRESSION") version

    Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp)) {
        OutlinedButton(onClick = onBack, enabled = recording < 0) { Text("Back") }
        Text("Record my sound", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(vertical = 8.dp))
        Text(
            "Record the same sound or phrase 3 times (a word, a whistle tune, a song snippet from another speaker). " +
                "Each recording lasts $RECORD_SECONDS seconds: start it, then make your sound once. Recordings stay on this phone and are never uploaded.",
            style = MaterialTheme.typography.bodySmall,
        )
        if (listening) Text("Stop listening on the home screen first: the microphone can only be used for one thing at a time.", color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 8.dp))
        if (!hasMic(ctx)) {
            PermissionRow(
                "Microphone permission needed",
                "Recording your sound needs the microphone. Audio is analysed on this phone and never leaves it.",
                mic, "Allow microphone",
            )
        }

        for (i in 0 until SampleStore.SLOTS) {
            Row(Modifier.fillMaxWidth().padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Sample ${i + 1}: " + when {
                        recording == i -> "recording... say it now"
                        c.samples.has(i) -> "recorded"
                        else -> "empty"
                    },
                    Modifier.weight(1f), style = MaterialTheme.typography.titleMedium,
                )
                Button(
                    enabled = recording < 0 && !listening && hasMic(ctx),
                    onClick = {
                        recording = i; message = ""
                        scope.launch {
                            when (val take = recordSample { level = it }) {
                                Take.NoMic -> message =
                                    "The microphone could not be opened. Another app may be using it (a call, a recorder or the assistant). Close it and try again."
                                Take.Unclear -> message =
                                    "No clear sound was recorded. Make your sound once, close to the microphone, in a quiet moment."
                                is Take.Ok -> when {
                                    !matchesExisting(c, take.pcm, i) -> message =
                                        "That does not sound like your other recordings. Record the same sound or phrase again, or delete all recordings and start over."
                                    else -> {
                                        c.samples.save(i, take.pcm)
                                        if (c.samples.count() >= 3) message = "All 3 recorded. Turn on \"My own sound\" on the home screen."
                                    }
                                }
                            }
                            recording = -1; level = 0f; version++
                        }
                    },
                ) { Text(if (c.samples.has(i)) "Redo" else "Record") }
            }
        }
        if (recording >= 0) LinearProgressIndicator(progress = { level }, modifier = Modifier.fillMaxWidth().padding(top = 12.dp))
        if (message.isNotEmpty()) Text(message, modifier = Modifier.padding(top = 12.dp))
        OutlinedButton(
            onClick = { c.samples.deleteAll(); c.prefs.update { it.copy(custom = false) }; version++ },
            enabled = recording < 0 && c.samples.count() > 0, modifier = Modifier.padding(top = 24.dp),
        ) { Text("Delete my recordings") }
    }
}
