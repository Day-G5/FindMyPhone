package com.dextral.findphone.audio

import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max

/**
 * Detects individual claps: a sharp, broadband energy transient that decays quickly.
 *
 * Energy is tracked in 4 ms sub-blocks (64 samples), cheap enough to run on every frame even when the energy gate
 * is closed. A sub-block is an onset when its energy is at least attackRatio^2 times the mean of the previous 6
 * sub-blocks and its level exceeds [ClapParams.minPeak]. The FFT is only taken at an onset: the spectrum (300 Hz-6 kHz)
 * must be noise-like (spectral flatness), which rejects whistles and voiced speech. 36-48 ms later the energy must have
 * fallen below 25% of the peak (sustained sounds are rejected). Counting several claps is [ClapSequence]'s job.
 */
class ClapDetector(private val params: ClapParams) {
    private val sub = FloatArray(HISTORY)
    private var subPos = 0
    private val samples = FloatArray(RING)
    private var samplePos = 0
    private val fft = Fft(FFT_N)
    private val win = Fft.hann(FFT_N)
    private val re = FloatArray(FFT_N)
    private val im = FloatArray(FFT_N)

    private var pendingAge = -1
    private var pendingPeak = 0f
    private var decaySum = 0f
    private var refractory = 0
    private var warmup = WARMUP_SUBS

    /** Approximate time (ms, stream clock) of the last confirmed clap's onset. */
    var lastClapMs = -1L
        private set

    fun reset() {
        // Keep the history; skip onsets briefly so stale/zeroed history cannot look like a sudden attack.
        pendingAge = -1; refractory = 0; warmup = WARMUP_SUBS
    }

    /** Feed one [HOP] block starting at [frameStartMs]; returns true if a clap was confirmed during this block. */
    fun process(frame: FloatArray, frameStartMs: Long): Boolean {
        var clap = false
        val minPeakE = params.minPeak * params.minPeak
        val ratioE = params.attackRatio * params.attackRatio
        for (b in 0 until HOP / SUB) {
            var e = 0f
            for (i in b * SUB until (b + 1) * SUB) {
                val x = frame[i]
                e += x * x
                samples[samplePos] = x
                samplePos = (samplePos + 1) % RING
            }
            e /= SUB
            val prev = histMean(6)
            sub[subPos] = e
            subPos = (subPos + 1) % HISTORY
            if (refractory > 0) refractory--
            if (warmup > 0) warmup--

            if (pendingAge >= 0) {
                pendingAge++
                if (pendingAge <= 3) pendingPeak = max(pendingPeak, e)
                if (pendingAge in 9..12) decaySum += e
                if (pendingAge == 12) {
                    val decayed = decaySum / 4 < DECAY_LIMIT * pendingPeak
                    pendingAge = -1
                    if (decayed) {
                        clap = true
                        lastClapMs = frameStartMs + (b + 1) * SUB_MS - 12 * SUB_MS
                        refractory = REFRACTORY_SUBS
                    }
                }
            } else if (refractory == 0 && warmup == 0 && e >= minPeakE && e > ratioE * (prev + FLOOR_E) && isBroadband()) {
                pendingAge = 0; pendingPeak = e; decaySum = 0f
            }
        }
        return clap
    }

    private fun histMean(n: Int): Float {
        var s = 0f
        for (i in 1..n) s += sub[(subPos - i + HISTORY * 2) % HISTORY]
        return s / n
    }

    /** Spectral flatness of the 256 samples ending now, over 300 Hz-6 kHz. */
    private fun isBroadband(): Boolean {
        for (i in 0 until FFT_N) {
            re[i] = samples[(samplePos - FFT_N + i + RING * 2) % RING] * win[i]; im[i] = 0f
        }
        fft.transform(re, im)
        var logSum = 0.0
        var sum = 0.0
        val lo = 300 * FFT_N / SAMPLE_RATE
        val hi = 6000 * FFT_N / SAMPLE_RATE
        for (k in lo..hi) {
            val p = (re[k] * re[k] + im[k] * im[k]).toDouble() + 1e-12
            logSum += ln(p); sum += p
        }
        val n = hi - lo + 1
        return exp(logSum / n) / (sum / n) >= FLATNESS_MIN
    }

    private companion object {
        const val SUB = 64
        const val SUB_MS = SUB * 1000L / SAMPLE_RATE
        const val HISTORY = 16
        const val RING = 1024
        const val FFT_N = 256
        const val FLOOR_E = 1e-8f
        const val DECAY_LIMIT = 0.25f
        const val FLATNESS_MIN = 0.12
        const val REFRACTORY_SUBS = 25
        const val WARMUP_SUBS = 8
    }
}
