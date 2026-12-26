package com.dextral.findphone.ui

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.os.SystemClock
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
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.dextral.findphone.AppContainer
import com.dextral.findphone.R
import com.dextral.findphone.audio.CustomSoundMatcher
import com.dextral.findphone.audio.SAMPLE_RATE
import com.dextral.findphone.audio.Segmenter
import com.dextral.findphone.audio.Sensitivity
import com.dextral.findphone.data.SampleStore
import com.dextral.findphone.permissions.hasMic
import com.dextral.findphone.service.ListenState
import com.dextral.findphone.service.OWN_SOUND_TAIL_MS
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

/**
 * Plays a recording back so the user can hear what the app is matching against. A running listener is told to ignore
 * it, otherwise the phone would ring at its own playback. Returns null if the phone refuses to play it.
 */
private fun playSample(pcm: FloatArray): AudioTrack? = try {
    val data = ShortArray(pcm.size) { (pcm[it].coerceIn(-1f, 1f) * Short.MAX_VALUE).toInt().toShort() }
    val track = AudioTrack.Builder()
        .setAudioAttributes(
            AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build(),
        )
        .setAudioFormat(
            AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(SAMPLE_RATE)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build(),
        )
        .setBufferSizeInBytes(data.size * 2)
        .setTransferMode(AudioTrack.MODE_STATIC)
        .build()
    track.write(data, 0, data.size)
    ListenState.ownSoundUntil = maxOf(
        ListenState.ownSoundUntil,
        SystemClock.elapsedRealtime() + data.size * 1000L / SAMPLE_RATE + OWN_SOUND_TAIL_MS,
    )
    track.play()
    track
} catch (e: Exception) { null }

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
    var message by remember { mutableStateOf<Int?>(null) }
    val player = remember { arrayOfNulls<AudioTrack>(1) }
    val listening = ListenState.run.collectAsState().value !is RunState.Idle
    @Suppress("UNUSED_EXPRESSION") version

    fun stopPlayback() {
        player[0]?.release()
        player[0] = null
    }
    DisposableEffect(Unit) { onDispose { stopPlayback() } }

    Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp)) {
        OutlinedButton(onClick = onBack, enabled = recording < 0) { Text(stringResource(R.string.back)) }
        Text(stringResource(R.string.samples_title), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(vertical = 8.dp))
        Text(stringResource(R.string.samples_intro, RECORD_SECONDS), style = MaterialTheme.typography.bodySmall)
        if (listening) Text(stringResource(R.string.samples_stop_first), color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 8.dp))
        if (!hasMic(ctx)) {
            PermissionRow(
                stringResource(R.string.perm_mic_needed), stringResource(R.string.samples_mic_note),
                mic, stringResource(R.string.perm_allow_mic),
            )
        }

        for (i in 0 until SampleStore.SLOTS) {
            val recorded = c.samples.has(i)
            Row(Modifier.fillMaxWidth().padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(
                        when {
                            recording == i -> R.string.sample_recording
                            recorded -> R.string.sample_recorded
                            else -> R.string.sample_empty
                        },
                        i + 1,
                    ),
                    Modifier.weight(1f), style = MaterialTheme.typography.titleMedium,
                )
                if (recorded) {
                    val playDescription = stringResource(R.string.play_sample, i + 1)
                    TextButton(
                        enabled = recording < 0,
                        onClick = { stopPlayback(); player[0] = c.samples.load(i)?.let { playSample(it) } },
                        modifier = Modifier.semantics { contentDescription = playDescription },
                    ) { Text(stringResource(R.string.play)) }
                }
                val recordDescription = stringResource(if (recorded) R.string.redo_sample else R.string.record_sample, i + 1)
                Button(
                    modifier = Modifier.semantics { contentDescription = recordDescription },
                    enabled = recording < 0 && !listening && hasMic(ctx),
                    onClick = {
                        stopPlayback() // or the recording would pick it up
                        recording = i; message = null
                        scope.launch {
                            when (val take = recordSample { level = it }) {
                                Take.NoMic -> message = R.string.error_mic_busy
                                Take.Unclear -> message = R.string.samples_unclear
                                is Take.Ok -> when {
                                    !matchesExisting(c, take.pcm, i) -> message = R.string.samples_different
                                    else -> {
                                        val wasComplete = c.samples.count() >= SampleStore.SLOTS
                                        c.samples.save(i, take.pcm)
                                        // Turned on once, when the set is first complete; redoing a sample
                                        // leaves the user's choice alone.
                                        if (!wasComplete && c.samples.count() >= SampleStore.SLOTS) {
                                            c.prefs.update { it.copy(custom = true) }
                                            message = R.string.samples_complete
                                        }
                                    }
                                }
                            }
                            recording = -1; level = 0f; version++
                        }
                    },
                ) { Text(stringResource(if (recorded) R.string.redo else R.string.record)) }
            }
        }
        if (recording >= 0) LinearProgressIndicator(progress = { level }, modifier = Modifier.fillMaxWidth().padding(top = 12.dp))
        message?.let { Text(stringResource(it), modifier = Modifier.padding(top = 12.dp)) }
        OutlinedButton(
            onClick = { stopPlayback(); c.samples.deleteAll(); c.prefs.update { it.copy(custom = false) }; message = null; version++ },
            enabled = recording < 0 && c.samples.count() > 0, modifier = Modifier.padding(top = 24.dp),
        ) { Text(stringResource(R.string.samples_delete)) }
    }
}
