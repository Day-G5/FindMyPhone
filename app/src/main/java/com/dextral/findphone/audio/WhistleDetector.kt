package com.dextral.findphone.audio

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.sqrt

/**
 * Detects a sustained, narrow, dominant spectral peak between 1 and 4 kHz (a whistle).
 *
 * Fed one [HOP] (512-sample) block at a time; analyses the last 1024 samples (64 ms, 15.6 Hz bins) with a Hann window.
 * A window "looks like a whistle" when: loud enough, the strongest bin in 1-4 kHz carries at least
 * [WhistleParams.peakRatio] of the 100 Hz-7.5 kHz energy (within +-3 bins), and there is no strong energy at half the
 * frequency (voice harmonics). Consecutive whistle-like windows whose pitch moves less than 300 Hz per hop
 * build a run; one dropped window is tolerated. A run lasting [WhistleParams.minDurationMs] triggers.
 */
class WhistleDetector(private val params: WhistleParams) {
    private val fft = Fft(WIN)
    private val window = Fft.hann(WIN)
    private val buf = FloatArray(WIN)
    private val re = FloatArray(WIN)
    private val im = FloatArray(WIN)
    private val power = FloatArray(WIN / 2)

    private var runHops = 0
    private var misses = 0
    private var lastFreq = 0f
    private var latched = false

    /** Current frequency of the candidate whistle in Hz, or 0 when none (for the test screen). */
    var currentFreq = 0f
        private set

    /** 0..1 progress towards the required duration. */
    val progress: Float get() = if (runHops == 0) 0f else (runHops * HOP_MS / params.minDurationMs.toFloat()).coerceAtMost(1f)

    fun reset() {
        runHops = 0; misses = 0; lastFreq = 0f; currentFreq = 0f; latched = false
    }

    /**
     * @param analyze false while the energy gate is closed: the window is still advanced (cheap) but no FFT is done.
     * @return true when a whistle has lasted long enough.
     */
    fun process(frame: FloatArray, analyze: Boolean): Boolean {
        System.arraycopy(buf, HOP, buf, 0, WIN - HOP)
        System.arraycopy(frame, 0, buf, WIN - HOP, HOP)
        if (!analyze) {
            reset(); return false
        }
        val freq = analyzeWindow()
        if (latched) { // already fired: wait until the whistle stops before another trigger
            if (freq == 0f) latched = false
            return false
        }
        if (freq > 0f && (runHops == 0 || abs(freq - lastFreq) <= MAX_STEP_HZ)) {
            runHops++; misses = 0; lastFreq = freq; currentFreq = freq
        } else if (runHops > 0 && misses < 1) {
            misses++
        } else {
            runHops = if (freq > 0f) 1 else 0
            misses = 0; lastFreq = freq; currentFreq = freq
        }
        if (runHops * HOP_MS >= params.minDurationMs) {
            runHops = 0; misses = 0; lastFreq = 0f; currentFreq = 0f; latched = true
            return true
        }
        return false
    }

    /** Returns the interpolated peak frequency if the window is whistle-like, else 0. */
    private fun analyzeWindow(): Float {
        var sumSq = 0.0
        for (i in 0 until WIN) {
            sumSq += buf[i] * buf[i]
            re[i] = buf[i] * window[i]; im[i] = 0f
        }
        if (sqrt(sumSq / WIN) < params.minLevel) return 0f
        fft.transform(re, im)
        for (k in 0 until WIN / 2) power[k] = re[k] * re[k] + im[k] * im[k]

        var total = 0f
        for (k in BIN_TOTAL_LO..BIN_TOTAL_HI) total += power[k]
        if (total <= 0f) return 0f
        var pk = BIN_LO
        for (k in BIN_LO..BIN_HI) if (power[k] > power[pk]) pk = k
        val peakE = bandEnergy(pk)
        if (peakE / total < params.peakRatio) return 0f
        if (bandEnergy(pk / 2) > HARMONIC_LIMIT * peakE) return 0f
        val a = ln(power[pk - 1].toDouble() + 1e-12)
        val b = ln(power[pk].toDouble() + 1e-12)
        val c = ln(power[pk + 1].toDouble() + 1e-12)
        val denom = a - 2 * b + c
        val delta = if (denom < 0) (0.5 * (a - c) / denom).coerceIn(-0.5, 0.5) else 0.0
        return ((pk + delta) * SAMPLE_RATE / WIN).toFloat()
    }

    private fun bandEnergy(center: Int): Float {
        var e = 0f
        for (k in (center - 3).coerceAtLeast(1)..(center + 3).coerceAtMost(WIN / 2 - 1)) e += power[k]
        return e
    }

    private companion object {
        const val WIN = 1024
        const val BIN_HZ = SAMPLE_RATE.toFloat() / WIN
        val BIN_LO = (1000 / BIN_HZ).toInt()
        val BIN_HI = (4000 / BIN_HZ).toInt()
        val BIN_TOTAL_LO = (100 / BIN_HZ).toInt()
        val BIN_TOTAL_HI = (7500 / BIN_HZ).toInt()
        const val MAX_STEP_HZ = 300f
        const val HARMONIC_LIMIT = 0.25f
    }
}
