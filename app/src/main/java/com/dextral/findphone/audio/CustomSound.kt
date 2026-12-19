package com.dextral.findphone.audio

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * MFCC features: 16 kHz, 512-sample Hann frames, 256 hop (16 ms), pre-emphasis, 24 mel bands (100 Hz-7 kHz),
 * 12 cepstral coefficients (c1..c12), cepstral mean normalisation over the utterance (removes volume and microphone/room tilt).
 */
class Mfcc {
    private val fft = Fft(FRAME)
    private val window = Fft.hann(FRAME)
    private val re = FloatArray(FRAME)
    private val im = FloatArray(FRAME)
    private val filters: Array<FloatArray> = buildFilters()
    private val dct = Array(N_COEF) { c -> FloatArray(N_MEL) { m -> cos(PI * (c + 1) * (m + 0.5) / N_MEL).toFloat() } }

    fun compute(x: FloatArray): Array<FloatArray> {
        if (x.size < FRAME) return emptyArray()
        val frames = (x.size - FRAME) / HOP_F + 1
        val out = Array(frames) { FloatArray(N_COEF) }
        val melE = Array(frames) { FloatArray(N_MEL) }
        var maxE = 1e-9f
        for (f in 0 until frames) {
            val s = f * HOP_F
            for (i in 0 until FRAME) {
                val cur = x[s + i]
                val prev = if (s + i > 0) x[s + i - 1] else 0f
                re[i] = (cur - 0.97f * prev) * window[i]; im[i] = 0f
            }
            fft.transform(re, im)
            for (m in 0 until N_MEL) {
                var e = 0f
                val fl = filters[m]
                for (k in 0 until FRAME / 2) if (fl[k] != 0f) e += fl[k] * (re[k] * re[k] + im[k] * im[k])
                melE[f][m] = e
                if (e > maxE) maxE = e
            }
        }
        // Floor every band 40 dB below the loudest one: empty bands then look alike whatever the background noise was.
        val floorE = maxE * 1e-4f
        val mel = FloatArray(N_MEL)
        for (f in 0 until frames) {
            for (m in 0 until N_MEL) mel[m] = ln(max(melE[f][m], floorE))
            for (c in 0 until N_COEF) {
                var s2 = 0f
                for (m in 0 until N_MEL) s2 += dct[c][m] * mel[m]
                out[f][c] = s2
            }
        }
        for (c in 0 until N_COEF) {
            var mean = 0f
            for (f in 0 until frames) mean += out[f][c]
            mean /= frames
            for (f in 0 until frames) out[f][c] -= mean
        }
        return out
    }

    private fun buildFilters(): Array<FloatArray> {
        fun mel(hz: Double) = 2595.0 * Math.log10(1 + hz / 700.0)
        fun inv(m: Double) = 700.0 * (Math.pow(10.0, m / 2595.0) - 1)
        val lo = mel(100.0); val hi = mel(7000.0)
        val pts = DoubleArray(N_MEL + 2) { inv(lo + (hi - lo) * it / (N_MEL + 1)) * FRAME / SAMPLE_RATE }
        return Array(N_MEL) { m ->
            FloatArray(FRAME / 2) { k ->
                val a = pts[m]; val b = pts[m + 1]; val c = pts[m + 2]
                when {
                    k <= a || k >= c -> 0f
                    k <= b -> ((k - a) / (b - a)).toFloat()
                    else -> ((c - k) / (c - b)).toFloat()
                }
            }
        }
    }

    companion object {
        const val FRAME = 512
        const val HOP_F = 256
        const val N_MEL = 24
        const val N_COEF = 12
    }
}

/** Dynamic time warping between two MFCC sequences with a Sakoe-Chiba style band. */
object Dtw {
    /** Mean Euclidean frame distance along the best warping path (normalised by n+m); infinity if lengths differ >2x. */
    fun distance(a: Array<FloatArray>, b: Array<FloatArray>, bandFraction: Double = 0.35): Double {
        val n = a.size; val m = b.size
        if (n == 0 || m == 0) return Double.POSITIVE_INFINITY
        if (n > 2.0 * m || m > 2.0 * n) return Double.POSITIVE_INFINITY
        val band = max(abs(n - m) + 2.0, bandFraction * max(n, m))
        val inf = Double.POSITIVE_INFINITY
        var prev = DoubleArray(m + 1) { inf }
        var cur = DoubleArray(m + 1) { inf }
        prev[0] = 0.0
        for (i in 1..n) {
            java.util.Arrays.fill(cur, inf)
            val center = i.toDouble() * m / n
            val jLo = max(1, (center - band).toInt()); val jHi = min(m, (center + band).toInt() + 1)
            for (j in jLo..jHi) {
                val d = frameDist(a[i - 1], b[j - 1])
                val best = min(prev[j - 1], min(prev[j], cur[j - 1]))
                cur[j] = d + best
            }
            val t = prev; prev = cur; cur = t
        }
        return prev[m] / (n + m)
    }

    private fun frameDist(x: FloatArray, y: FloatArray): Double {
        var s = 0.0
        for (i in x.indices) { val d = (x[i] - y[i]).toDouble(); s += d * d }
        return sqrt(s)
    }
}

/** Trims leading/trailing silence from a recorded or detected segment (same routine for templates and live audio). */
object Segmenter {
    fun trim(x: FloatArray): FloatArray {
        val blk = 256
        val n = x.size / blk
        if (n < 2) return x
        val rms = FloatArray(n) { b ->
            var s = 0f
            for (i in b * blk until (b + 1) * blk) s += x[i] * x[i]
            sqrt(s / blk)
        }
        val peak = rms.max()
        if (peak <= 0f) return x
        val thr = 0.12f * peak
        var first = rms.indexOfFirst { it >= thr }
        var last = rms.indexOfLast { it >= thr }
        if (first < 0) return x
        first = max(0, first - 1); last = min(n - 1, last + 1)
        return x.copyOfRange(first * blk, (last + 1) * blk)
    }
}

/**
 * Matches an utterance against the user's recorded templates.
 * Calibration: the closest pair of templates says how much the user's own repetitions vary; the accept threshold is
 * that spread (floored at [MIN_SPREAD]) times a sensitivity factor, capped at [MAX_THRESHOLD]. Using the closest pair
 * instead of the mean keeps one bad recording (noise, a different sound) from loosening the threshold for the whole set,
 * which would make unrelated sounds match and ring the alarm at random.
 */
class CustomSoundMatcher(templates: List<FloatArray>, factor: Float, private val mfcc: Mfcc = Mfcc()) {
    private val feats = templates.map { mfcc.compute(Segmenter.trim(it)) }
    val threshold: Double

    init {
        var spread = Double.POSITIVE_INFINITY
        for (i in feats.indices) for (j in i + 1 until feats.size) {
            val d = Dtw.distance(feats[i], feats[j])
            if (d < spread) spread = d
        }
        if (!spread.isFinite()) spread = MIN_SPREAD
        threshold = (max(spread, MIN_SPREAD) * factor).coerceAtMost(MAX_THRESHOLD)
    }

    /** Distance of [segment] to the templates (mean of the best two, or the best one with fewer templates). */
    fun distance(segment: FloatArray): Double {
        val ds = distances(segment)
        if (ds.isEmpty()) return Double.POSITIVE_INFINITY
        return if (ds.size >= 3) (ds[0] + ds[1]) / 2 else ds[0]
    }

    /** Distance of [segment] to the closest template; used to reject a recording that is a different sound. */
    fun distanceToNearest(segment: FloatArray): Double =
        distances(segment).firstOrNull() ?: Double.POSITIVE_INFINITY

    private fun distances(segment: FloatArray): List<Double> {
        val f = mfcc.compute(Segmenter.trim(segment))
        return feats.map { Dtw.distance(f, it) }.sorted()
    }

    fun matches(segment: FloatArray): Boolean = distance(segment) <= threshold

    companion object {
        const val MIN_SPREAD = 1.5

        /** Safety cap: unrelated sounds sit far above this, so an inconsistent recording set cannot accept them. */
        const val MAX_THRESHOLD = 6.0

        /** A new recording farther than this from the nearest existing one is a different sound, not a repetition. */
        const val MAX_TEMPLATE_DISTANCE = 10.0
    }
}
