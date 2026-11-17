package com.dextral.findphone.audio

import kotlin.math.log10
import kotlin.math.max
import kotlin.math.sqrt

/** Which detection modes are active and how sensitive each is. */
data class EngineConfig(
    val whistle: Boolean = true,
    val clap: Boolean = false,
    val custom: Boolean = false,
    val whistleSens: Int = 50,
    val clapSens: Int = 50,
    val customSens: Int = 50,
    val clapCount: Int = 2,
    /** Recorded sample audio (16 kHz mono floats) for the custom mode; needs >= 2 entries to be used. */
    val customTemplates: List<FloatArray> = emptyList(),
)

enum class Mode { WHISTLE, CLAP, CUSTOM }

/** Result of processing one hop. Events are true only for the hop in which they occur. */
data class FrameResult(
    val levelDb: Float,
    /** 0..1 meter position (-70 dBFS..0 dBFS). */
    val level: Float,
    val gateOpen: Boolean,
    val whistleProgress: Float,
    val whistleHz: Float,
    val whistle: Boolean,
    val clap: Boolean,
    /** A single clap was heard but the required count has not been reached. */
    val clapHeard: Boolean,
    val custom: Boolean,
    val customDistance: Double,
) {
    val triggered: Mode? get() = when {
        whistle -> Mode.WHISTLE
        clap -> Mode.CLAP
        custom -> Mode.CUSTOM
        else -> null
    }
}

/**
 * The whole detection pipeline for 16 kHz mono PCM, one [HOP] block at a time. Pure Kotlin (no Android) so the
 * JVM tests drive it with synthetic signals.
 *
 * Cost control: per hop only a sum of squares and 4 ms sub-block energies are computed. An adaptive noise floor drives an
 * "energy gate"; the FFT-based whistle analysis and custom-sound segmenting only run while the gate is open. Clap FFTs only
 * happen at a transient onset. Quiet rooms therefore cost almost nothing.
 */
class DetectionEngine(private val config: EngineConfig) {
    private val whistle: WhistleDetector? = if (config.whistle) WhistleDetector(Sensitivity.whistle(config.whistleSens)) else null
    private val clapParams: ClapParams = Sensitivity.clap(config.clapSens, config.clapCount.coerceIn(2, 3))
    private val clapDet: ClapDetector? = if (config.clap) ClapDetector(clapParams) else null
    private val clapSeq = ClapSequence(clapParams.count)
    private val matcher: CustomSoundMatcher? =
        if (config.custom && config.customTemplates.size >= 2) {
            CustomSoundMatcher(config.customTemplates, Sensitivity.customFactor(config.customSens))
        } else null

    private val gateAbs: Float = run {
        var m = 1f
        if (config.whistle) m = minOf(m, Sensitivity.whistle(config.whistleSens).minLevel)
        if (config.custom) m = minOf(m, dbToLinear(-45.0))
        m * 0.6f
    }
    private var floor = 0.002f
    private var gateOpen = false
    private var holdLeft = 0
    private var timeMs = 0L

    // Custom-sound segment capture.
    private val segment = FloatArray(MAX_SEGMENT)
    private var segLen = 0
    private val preRoll = FloatArray(HOP)
    private var segActive = false

    fun reset() {
        whistle?.reset(); clapDet?.reset(); clapSeq.reset()
        gateOpen = false; holdLeft = 0; segLen = 0; segActive = false
    }

    fun process(pcm: ShortArray): FrameResult = process(FloatArray(HOP) { pcm[it] / 32768f })

    fun process(x: FloatArray): FrameResult {
        var s = 0f
        for (v in x) s += v * v
        val rms = sqrt(s / HOP)
        updateGate(rms)

        val wEvent = whistle?.process(x, gateOpen) ?: false
        var clapEvent = false
        var clapHeard = false
        if (clapDet?.process(x, timeMs) == true) {
            clapHeard = true
            clapEvent = clapSeq.onClap(clapDet!!.lastClapMs)
        }
        var customEvent = false
        var customDist = Double.NaN
        if (matcher != null) {
            val seg = trackSegment(x)
            if (seg != null) {
                customDist = matcher.distance(seg)
                customEvent = customDist <= matcher.threshold
            }
        }
        timeMs += HOP_MS
        val db = if (rms > 1e-6f) 20f * log10(rms) else -120f
        return FrameResult(
            levelDb = db,
            level = ((db + 70f) / 70f).coerceIn(0f, 1f),
            gateOpen = gateOpen,
            whistleProgress = whistle?.progress ?: 0f,
            whistleHz = whistle?.currentFreq ?: 0f,
            whistle = wEvent,
            clap = clapEvent,
            clapHeard = clapHeard,
            custom = customEvent,
            customDistance = customDist,
        )
    }

    private fun updateGate(rms: Float) {
        // Floor falls quickly to quiet, rises slowly (about 15 s) so steady noise stops opening the gate.
        floor += if (rms < floor) 0.2f * (rms - floor) else 0.002f * (rms - floor)
        floor = max(floor, 1e-4f)
        val open = rms > max(gateAbs, floor * GATE_RATIO)
        if (open) {
            gateOpen = true; holdLeft = HOLD_HOPS
        } else if (holdLeft > 0) {
            holdLeft--
        } else gateOpen = false
    }

    /** Collects audio while the gate is open; returns the finished segment (trimmed later) when it closes. */
    private fun trackSegment(x: FloatArray): FloatArray? {
        if (gateOpen) {
            if (!segActive) {
                segActive = true; segLen = 0
                append(preRoll, HOP)
            }
            if (!append(x, HOP)) { // far too long to be a phrase: abandon until quiet
                segLen = MAX_SEGMENT + 1
            }
        } else if (segActive) {
            segActive = false
            val len = segLen
            segLen = 0
            if (len in MIN_SEGMENT..MAX_SEGMENT) return segment.copyOf(len)
        }
        System.arraycopy(x, 0, preRoll, 0, HOP)
        return null
    }

    private fun append(src: FloatArray, n: Int): Boolean {
        if (segLen > MAX_SEGMENT) return false
        if (segLen + n > MAX_SEGMENT) { segLen = MAX_SEGMENT + 1; return false }
        System.arraycopy(src, 0, segment, segLen, n)
        segLen += n
        return true
    }

    private companion object {
        const val GATE_RATIO = 3f
        const val HOLD_HOPS = 8
        const val MIN_SEGMENT = SAMPLE_RATE / 4
        const val MAX_SEGMENT = SAMPLE_RATE * 3
    }
}
