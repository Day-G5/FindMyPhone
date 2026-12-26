package com.dextral.findphone.service

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Process
import android.os.SystemClock
import com.dextral.findphone.audio.DetectionEngine
import com.dextral.findphone.audio.EngineConfig
import com.dextral.findphone.audio.FrameResult
import com.dextral.findphone.audio.HOP
import com.dextral.findphone.audio.SAMPLE_RATE
import com.dextral.findphone.audio.SilenceMonitor
import kotlinx.coroutines.flow.MutableStateFlow

sealed interface RunState {
    data object Idle : RunState
    data object Listening : RunState
    data class Paused(val untilMs: Long) : RunState
}

/** What the test screen shows. Timestamps are SystemClock.elapsedRealtime() of the last event. */
data class Live(
    val level: Float = 0f,
    val gateOpen: Boolean = false,
    val whistleProgress: Float = 0f,
    val whistleHz: Float = 0f,
    val whistleAt: Long = 0,
    val clapAt: Long = 0,
    val clapHeardAt: Long = 0,
    val customAt: Long = 0,
    val customDistance: Double = Double.NaN,
    val active: Boolean = false,
    /** The microphone is only delivering digital silence, see [SilenceMonitor]. */
    val silent: Boolean = false,
)

/** Process-wide state shared by the service, the alarm screen and the UI. */
object ListenState {
    val run = MutableStateFlow<RunState>(RunState.Idle)
    val ringing = MutableStateFlow(false)
    val live = MutableStateFlow(Live())

    /**
     * Why listening could not start (permission missing, microphone busy), as a string resource. Without it a failed
     * start is indistinguishable from "the user never pressed Start". Cleared on the next attempt.
     */
    val error = MutableStateFlow<Int?>(null)

    /** Listening is on but it is quiet hours, so sounds are ignored. */
    val quiet = MutableStateFlow(false)

    /** Listening is on but the microphone cannot be used right now; the service keeps retrying. */
    val micUnavailable = MutableStateFlow(false)

    /**
     * Detection ignores audio until this SystemClock.elapsedRealtime(), so the app does not react to its own alarm
     * preview.
     */
    @Volatile var ownSoundUntil = 0L
}

/** How long after the app stops making noise it keeps ignoring the microphone. */
const val OWN_SOUND_TAIL_MS = 2500L

/**
 * Reads the microphone (16 kHz mono PCM16, 32 ms blocks) on its own thread and runs the [DetectionEngine].
 * Used by the service and by the test screen. While [shouldProcess] is false the audio is discarded and the engine reset,
 * which is how charging / screen-on / alarm-ringing are ignored.
 */
class DetectionSession(
    config: EngineConfig,
    private val shouldProcess: () -> Boolean = { true },
    private val onTrigger: (FrameResult) -> Unit = {},
    private val onError: () -> Unit = {},
    private val onSilence: (Boolean) -> Unit = {},
) {
    private val engine = DetectionEngine(config)
    @Volatile private var running = false
    private var thread: Thread? = null

    @SuppressLint("MissingPermission") // callers check RECORD_AUDIO first
    fun start(): Boolean {
        if (running) return true
        val minBuf = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (minBuf <= 0) return false
        val record = try {
            AudioRecord(
                MediaRecorder.AudioSource.MIC, SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT, maxOf(minBuf, HOP * 2 * 4),
            )
        } catch (e: Exception) { return false }
        if (record.state != AudioRecord.STATE_INITIALIZED) { record.release(); return false }
        try { record.startRecording() } catch (e: Exception) { record.release(); return false }
        running = true
        thread = Thread({ loop(record) }, "detect").also { it.start() }
        return true
    }

    private fun loop(record: AudioRecord) {
        Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
        val buf = ShortArray(HOP)
        var frames = 0
        var failed = false
        val silence = SilenceMonitor()
        try {
            while (running) {
                var got = 0
                while (got < HOP && running) {
                    val n = record.read(buf, got, HOP - got)
                    if (n < 0) { failed = true; running = false; break }
                    got += n
                }
                if (!running) break
                if (silence.process(buf)) onSilence(silence.silent)
                if (!shouldProcess()) {
                    engine.reset()
                    if (frames++ % 8 == 0) ListenState.live.value = Live(active = false, silent = silence.silent)
                    continue
                }
                val r = engine.process(buf)
                if (!running) break // stopped while this block was being analysed: do not report a stale trigger
                val now = SystemClock.elapsedRealtime()
                if (r.triggered != null) onTrigger(r)
                // Publish the meter at ~10 Hz, events immediately.
                val prev = ListenState.live.value
                val event = r.whistle || r.clap || r.custom || r.clapHeard
                if (event || frames++ % 3 == 0) {
                    ListenState.live.value = prev.copy(
                        level = r.level, gateOpen = r.gateOpen, whistleProgress = r.whistleProgress, whistleHz = r.whistleHz,
                        whistleAt = if (r.whistle) now else prev.whistleAt,
                        clapAt = if (r.clap) now else prev.clapAt,
                        clapHeardAt = if (r.clapHeard) now else prev.clapHeardAt,
                        customAt = if (r.custom) now else prev.customAt,
                        customDistance = if (!r.customDistance.isNaN()) r.customDistance else prev.customDistance,
                        active = true,
                        silent = silence.silent,
                    )
                }
            }
        } finally {
            try { record.stop() } catch (_: Exception) {}
            record.release()
            ListenState.live.value = Live()
            if (failed) onError()
        }
    }

    fun stop() {
        running = false
        thread?.let { if (it !== Thread.currentThread()) it.join(500) }
        thread = null
    }
}
