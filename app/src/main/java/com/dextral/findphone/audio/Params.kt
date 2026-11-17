package com.dextral.findphone.audio

import kotlin.math.pow

const val SAMPLE_RATE = 16_000

/** Samples per processing hop: 32 ms at 16 kHz. */
const val HOP = 512
const val HOP_MS = HOP * 1000L / SAMPLE_RATE

fun dbToLinear(db: Double): Float = 10.0.pow(db / 20.0).toFloat()
private fun lerp(a: Double, b: Double, t: Double) = a + (b - a) * t

/** Sensitivity sliders are 0..100 (higher = more sensitive). These map them to detector thresholds. */
object Sensitivity {
    private fun t(s: Int) = s.coerceIn(0, 100) / 100.0

    fun whistle(s: Int) = WhistleParams(
        peakRatio = lerp(0.60, 0.25, t(s)).toFloat(),
        minLevel = dbToLinear(lerp(-30.0, -52.0, t(s))),
        minDurationMs = lerp(500.0, 320.0, t(s)).toLong(),
    )

    fun clap(s: Int, count: Int) = ClapParams(
        attackRatio = lerp(16.0, 5.0, t(s)).toFloat(),
        minPeak = dbToLinear(lerp(-18.0, -40.0, t(s))),
        count = count,
    )

    /** Multiplier on the calibrated template spread: larger accepts more variation. */
    fun customFactor(s: Int) = lerp(1.15, 2.4, t(s)).toFloat()
}

data class WhistleParams(val peakRatio: Float, val minLevel: Float, val minDurationMs: Long)

data class ClapParams(val attackRatio: Float, val minPeak: Float, val count: Int)
