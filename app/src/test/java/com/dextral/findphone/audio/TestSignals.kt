package com.dextral.findphone.audio

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

/** Synthetic 16 kHz signals for the detector tests. */
object TestSignals {
    const val SR = SAMPLE_RATE

    fun silence(sec: Double) = FloatArray((sec * SR).toInt())

    fun noise(sec: Double, amp: Float, seed: Int = 1): FloatArray {
        val r = Random(seed)
        return FloatArray((sec * SR).toInt()) { (r.nextFloat() * 2 - 1) * amp }
    }

    fun sine(sec: Double, hz: Double, amp: Float): FloatArray =
        FloatArray((sec * SR).toInt()) { (amp * sin(2 * PI * hz * it / SR)).toFloat() }

    /** Linear sweep f0 -> f1 over [sec]. */
    fun sweep(sec: Double, f0: Double, f1: Double, amp: Float): FloatArray {
        val n = (sec * SR).toInt()
        var phase = 0.0
        return FloatArray(n) {
            val f = f0 + (f1 - f0) * it / n
            phase += 2 * PI * f / SR
            (amp * sin(phase)).toFloat()
        }
    }

    /** A clap: a very short noise burst with exponential decay (time constant [tauMs]). */
    fun clapAt(total: FloatArray, atSec: Double, amp: Float, tauMs: Double = 8.0, seed: Int = 7) {
        val r = Random(seed + (atSec * 1000).toInt())
        val start = (atSec * SR).toInt()
        val len = (tauMs * 8 / 1000 * SR).toInt()
        for (i in 0 until len) {
            if (start + i >= total.size) break
            total[start + i] += (r.nextFloat() * 2 - 1) * amp * exp(-i / (tauMs / 1000 * SR)).toFloat()
        }
    }

    /** Several claps on a quiet background. */
    fun claps(sec: Double, times: List<Double>, amp: Float, bg: Float = 0.0005f): FloatArray {
        val x = noise(sec, bg, 3)
        for (t in times) clapAt(x, t, amp)
        return x
    }

    /** Impulse train: single-sample spikes, [periodSec] apart. */
    fun impulses(sec: Double, periodSec: Double, amp: Float): FloatArray {
        val x = FloatArray((sec * SR).toInt())
        var t = 0.1
        while (t < sec) { x[(t * SR).toInt()] = amp; t += periodSec }
        return x
    }

    /**
     * Speech-like noise: a buzzy glottal pulse train (~120 Hz) shaped by three moving formants, with a 4 Hz syllable envelope.
     * Voiced, harmonic, slow onsets - what a TV or a conversation looks like to the detectors.
     */
    fun speechLike(sec: Double, amp: Float, seed: Int = 5): FloatArray {
        val n = (sec * SR).toInt()
        val r = Random(seed)
        val out = FloatArray(n)
        val f0 = 120.0
        val formants = doubleArrayOf(600.0, 1400.0, 2600.0)
        for (i in 0 until n) {
            val t = i.toDouble() / SR
            val env = (0.5 + 0.5 * sin(2 * PI * 4.0 * t)).let { it * it }
            var v = 0.0
            // harmonics of f0 weighted by distance to (slowly moving) formants
            var h = 1
            while (h * f0 < 4000) {
                val f = h * f0
                var w = 0.0
                for ((k, fc) in formants.withIndex()) {
                    val c = fc * (1 + 0.25 * sin(2 * PI * (0.7 + 0.3 * k) * t))
                    w += exp(-((f - c) * (f - c)) / (2 * 150.0 * 150.0))
                }
                v += w * sin(2 * PI * f * t)
                h++
            }
            out[i] = (amp * env * v * 0.4 + amp * 0.05 * (r.nextFloat() * 2 - 1)).toFloat()
        }
        return out
    }

    /**
     * A "word": a sequence of segments each made of up to 3 tones (formant-like), optional time stretch and additive noise.
     * [pattern] lists the base frequency (Hz) of each segment; each segment has partials at 1x, 2.1x and 3.3x.
     */
    fun word(pattern: List<Double>, segSec: Double, stretch: Double = 1.0, noiseAmp: Float = 0f, seed: Int = 11, amp: Float = 0.3f): FloatArray {
        val r = Random(seed)
        val parts = ArrayList<FloatArray>()
        for (f in pattern) {
            val n = (segSec * stretch * SR).toInt()
            parts += FloatArray(n) {
                val t = it.toDouble() / SR
                val env = minOf(1f, minOf(it, n - 1 - it) / (0.12f * n))
                (amp * env * (sin(2 * PI * f * t) + 0.6 * sin(2 * PI * f * 2.1 * t) + 0.3 * sin(2 * PI * f * 3.3 * t)) / 1.9 +
                    noiseAmp * (r.nextFloat() * 2 - 1)).toFloat()
            }
        }
        return parts.reduce { a, b -> a + b }
    }

    /** Pads [x] with silence before and after. */
    fun pad(x: FloatArray, beforeSec: Double, afterSec: Double) =
        silence(beforeSec) + x + silence(afterSec)

    operator fun FloatArray.plus(o: FloatArray): FloatArray = copyOf(size + o.size).also { System.arraycopy(o, 0, it, size, o.size) }

    fun mix(a: FloatArray, b: FloatArray): FloatArray {
        val n = maxOf(a.size, b.size)
        return FloatArray(n) { (if (it < a.size) a[it] else 0f) + (if (it < b.size) b[it] else 0f) }
    }

    /** Runs the engine over [x] in hops; returns all frame results. */
    fun run(engine: DetectionEngine, x: FloatArray): List<FrameResult> {
        val out = ArrayList<FrameResult>()
        var i = 0
        while (i + HOP <= x.size) {
            out += engine.process(x.copyOfRange(i, i + HOP))
            i += HOP
        }
        return out
    }
}
