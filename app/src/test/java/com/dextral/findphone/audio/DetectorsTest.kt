package com.dextral.findphone.audio

import com.dextral.findphone.audio.TestSignals.plus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DetectorsTest {
    private fun whistleCfg(s: Int = 50) = EngineConfig(whistle = true, whistleSens = s)
    private fun clapCfg(count: Int = 2, s: Int = 50) = EngineConfig(whistle = false, clap = true, clapSens = s, clapCount = count)

    private fun whistles(x: FloatArray, s: Int = 50) = TestSignals.run(DetectionEngine(whistleCfg(s)), x).count { it.whistle }
    private fun claps(x: FloatArray, count: Int = 2, s: Int = 50) = TestSignals.run(DetectionEngine(clapCfg(count, s)), x).count { it.clap }
    private fun singleClaps(x: FloatArray, s: Int = 50) = TestSignals.run(DetectionEngine(clapCfg(2, s)), x).count { it.clapHeard }

    // ---- FFT ----
    @Test fun fftFindsSinePeak() {
        val fft = Fft(1024)
        val re = FloatArray(1024) { kotlin.math.sin(2 * Math.PI * 2000 * it / SAMPLE_RATE).toFloat() }
        val im = FloatArray(1024)
        fft.transform(re, im)
        var best = 0
        var bestP = 0f
        for (k in 1 until 512) { val p = re[k] * re[k] + im[k] * im[k]; if (p > bestP) { bestP = p; best = k } }
        assertEquals(2000.0, best * SAMPLE_RATE / 1024.0, 16.0)
    }

    // ---- whistle: should detect ----
    @Test fun whistleSteadyTone() {
        val x = TestSignals.pad(TestSignals.sine(0.8, 2200.0, 0.2f), 0.5, 0.5)
        assertEquals(1, whistles(x))
    }

    @Test fun whistleSlowSweepAndLowAndHighEdges() {
        assertTrue(whistles(TestSignals.pad(TestSignals.sweep(1.0, 1800.0, 2600.0, 0.2f), 0.3, 0.3)) >= 1)
        assertTrue(whistles(TestSignals.pad(TestSignals.sine(0.8, 1200.0, 0.2f), 0.3, 0.3)) >= 1)
        assertTrue(whistles(TestSignals.pad(TestSignals.sine(0.8, 3600.0, 0.2f), 0.3, 0.3)) >= 1)
    }

    @Test fun whistleOverBackgroundNoise() {
        val x = TestSignals.mix(TestSignals.noise(2.0, 0.01f), TestSignals.pad(TestSignals.sine(0.8, 2500.0, 0.15f), 0.6, 0.6))
        assertTrue(whistles(x) >= 1)
    }

    @Test fun whistleNeedsMinimumDuration() {
        val x = TestSignals.pad(TestSignals.sine(0.15, 2200.0, 0.2f), 0.5, 0.5)
        assertEquals(0, whistles(x))
    }

    // ---- whistle: should NOT detect ----
    @Test fun whistleRejectsNoiseSilenceAndImpulses() {
        assertEquals(0, whistles(TestSignals.noise(3.0, 0.1f)))
        assertEquals(0, whistles(TestSignals.noise(3.0, 0.5f, seed = 4)))
        assertEquals(0, whistles(TestSignals.silence(2.0)))
        assertEquals(0, whistles(TestSignals.impulses(3.0, 0.4, 0.8f)))
    }

    @Test fun whistleRejectsSpeechLike() {
        assertEquals(0, whistles(TestSignals.speechLike(6.0, 0.4f)))
    }

    @Test fun whistleRejectsOutOfBandTones() {
        assertEquals(0, whistles(TestSignals.pad(TestSignals.sine(1.0, 500.0, 0.3f), 0.3, 0.3)))
        assertEquals(0, whistles(TestSignals.pad(TestSignals.sine(1.0, 6000.0, 0.3f), 0.3, 0.3)))
    }

    @Test fun whistleRejectsTooQuietAtLowSensitivity() {
        val x = TestSignals.pad(TestSignals.sine(0.8, 2200.0, 0.004f), 0.3, 0.3) // about -48 dBFS rms
        assertEquals(0, whistles(x, s = 10))
        assertTrue(whistles(x, s = 100) >= 1)
    }

    @Test fun whistleRejectsClaps() {
        assertEquals(0, whistles(TestSignals.claps(4.0, listOf(1.0, 1.4, 2.5, 2.9), 0.7f)))
    }

    // ---- clap: should detect ----
    @Test fun twoClapsTrigger() {
        assertEquals(1, claps(TestSignals.claps(3.0, listOf(1.0, 1.5), 0.6f)))
    }

    @Test fun threeClapsRequiredForCountThree() {
        assertEquals(0, claps(TestSignals.claps(3.0, listOf(1.0, 1.5), 0.6f), count = 3))
        assertEquals(1, claps(TestSignals.claps(3.0, listOf(1.0, 1.4, 1.8), 0.6f), count = 3))
    }

    @Test fun quieterClapsDetectedAtHighSensitivity() {
        assertEquals(1, claps(TestSignals.claps(3.0, listOf(1.0, 1.4), 0.04f), s = 90))
    }

    // ---- clap: should NOT detect ----
    @Test fun singleClapDoesNotTrigger() {
        val x = TestSignals.claps(3.0, listOf(1.0), 0.6f)
        assertEquals(0, claps(x))
        assertEquals(1, singleClaps(x))
    }

    @Test fun clapsTooFarApartDoNotTrigger() {
        assertEquals(0, claps(TestSignals.claps(5.0, listOf(1.0, 3.0), 0.6f)))
    }

    @Test fun clapRejectsSteadyNoiseTonesAndSpeech() {
        assertEquals(0, singleClaps(TestSignals.noise(4.0, 0.2f)))
        assertEquals(0, singleClaps(TestSignals.noise(4.0, 0.05f, 9)))
        assertEquals(0, singleClaps(TestSignals.sine(3.0, 2200.0, 0.4f)))
        assertEquals(0, singleClaps(TestSignals.speechLike(8.0, 0.5f)))
        assertEquals(0, singleClaps(TestSignals.silence(2.0)))
    }

    @Test fun clapRejectsSlowOnsetNoiseBurst() {
        // Noise that swells over ~150 ms and lasts 400 ms: speech-like envelope, not a clap.
        val n = TestSignals.noise(3.0, 0.0005f, 2)
        val burst = TestSignals.noise(0.4, 0.4f, 6)
        for (i in burst.indices) {
            val env = minOf(1f, i / (0.15f * SAMPLE_RATE)) * minOf(1f, (burst.size - i) / (0.1f * SAMPLE_RATE))
            n[SAMPLE_RATE + i] += burst[i] * env
        }
        assertEquals(0, singleClaps(n))
    }

    @Test fun clapRejectsWhistleWithSharpStart() {
        val x = TestSignals.pad(TestSignals.sine(0.8, 2200.0, 0.4f), 1.0, 1.0)
        assertEquals(0, singleClaps(x))
    }

    @Test fun impulseTrainCountsAsClapsOrNothingButNeverCrashes() {
        // Single-sample spikes carry very little energy; just make sure nothing throws and no whistle is reported.
        val x = TestSignals.impulses(4.0, 0.3, 0.9f)
        claps(x)
        assertEquals(0, whistles(x))
    }

    // ---- gate / cost ----
    @Test fun quietRoomKeepsGateClosed() {
        val r = TestSignals.run(DetectionEngine(whistleCfg()), TestSignals.noise(3.0, 0.0005f))
        assertTrue(r.drop(20).none { it.gateOpen })
    }

    @Test fun levelMeterTracksAmplitude() {
        val r = TestSignals.run(DetectionEngine(whistleCfg()), TestSignals.sine(0.5, 1000.0, 0.5f) + TestSignals.sine(0.5, 1000.0, 0.005f))
        assertTrue(r[5].level > r.last().level)
    }

    @Test fun sensitivityMappingIsMonotonic() {
        assertTrue(Sensitivity.whistle(0).peakRatio > Sensitivity.whistle(100).peakRatio)
        assertTrue(Sensitivity.whistle(0).minLevel > Sensitivity.whistle(100).minLevel)
        assertTrue(Sensitivity.clap(0, 2).attackRatio > Sensitivity.clap(100, 2).attackRatio)
        assertTrue(Sensitivity.customFactor(0) < Sensitivity.customFactor(100))
    }

    @Test fun engineResetsAfterReset() {
        val e = DetectionEngine(whistleCfg())
        TestSignals.run(e, TestSignals.sine(0.2, 2000.0, 0.3f))
        e.reset()
        assertFalse(TestSignals.run(e, TestSignals.silence(0.5)).any { it.whistle })
    }
}
