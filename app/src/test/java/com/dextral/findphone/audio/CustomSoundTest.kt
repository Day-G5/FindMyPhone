package com.dextral.findphone.audio

import com.dextral.findphone.audio.TestSignals.plus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CustomSoundTest {
    private val wordA = listOf(500.0, 1500.0, 700.0, 2200.0)
    private val wordB = listOf(1800.0, 600.0, 2400.0, 900.0)
    private val wordC = listOf(500.0, 1500.0, 2200.0, 700.0) // same pieces as A, different order

    private fun templatesFor(pattern: List<Double>) = listOf(
        TestSignals.word(pattern, 0.18, 1.0, 0.005f, seed = 1),
        TestSignals.word(pattern, 0.18, 1.1, 0.005f, seed = 2),
        TestSignals.word(pattern, 0.18, 0.92, 0.005f, seed = 3),
    )

    @Test fun dtwOfIdenticalIsZeroAndWarpIsCheap() {
        val m = Mfcc()
        val a = m.compute(TestSignals.word(wordA, 0.18))
        assertEquals(0.0, Dtw.distance(a, a), 1e-6)
        val warped = m.compute(TestSignals.word(wordA, 0.18, stretch = 1.25))
        val other = m.compute(TestSignals.word(wordB, 0.18))
        assertTrue(Dtw.distance(a, warped) < Dtw.distance(a, other))
    }

    @Test fun dtwRejectsWildlyDifferentLengths() {
        val m = Mfcc()
        val a = m.compute(TestSignals.word(wordA, 0.1))
        val b = m.compute(TestSignals.word(wordA, 0.4))
        assertTrue(Dtw.distance(a, b).isInfinite())
    }

    @Test fun matcherAcceptsRepetitionsOfTheSameSound() {
        val matcher = CustomSoundMatcher(templatesFor(wordA), Sensitivity.customFactor(50))
        for ((i, stretch) in listOf(1.0, 1.05, 0.95, 1.12).withIndex()) {
            val probe = TestSignals.word(wordA, 0.18, stretch, 0.005f, seed = 20 + i, amp = 0.2f + 0.1f * i)
            val d = matcher.distance(probe)
            assertTrue("stretch $stretch distance $d threshold ${matcher.threshold}", matcher.matches(probe))
        }
    }

    @Test fun matcherRejectsDifferentSoundsAndNoise() {
        val matcher = CustomSoundMatcher(templatesFor(wordA), Sensitivity.customFactor(50))
        assertFalse("B d=${matcher.distance(TestSignals.word(wordB, 0.18))} t=${matcher.threshold}", matcher.matches(TestSignals.word(wordB, 0.18)))
        assertFalse("C d=${matcher.distance(TestSignals.word(wordC, 0.18))} t=${matcher.threshold}", matcher.matches(TestSignals.word(wordC, 0.18)))
        assertFalse(matcher.matches(TestSignals.noise(0.8, 0.2f)))
        assertFalse(matcher.matches(TestSignals.speechLike(0.8, 0.4f)))
        assertFalse(matcher.matches(TestSignals.sine(0.8, 2200.0, 0.3f)))
    }

    @Test fun oneBadRecordingDoesNotMakeUnrelatedSoundsMatch() {
        val good = templatesFor(wordA)
        val withBad = CustomSoundMatcher(good + TestSignals.speechLike(1.0, 0.3f, 7), Sensitivity.customFactor(50))
        assertTrue(withBad.threshold <= CustomSoundMatcher.MAX_SPREAD * Sensitivity.customFactor(50) + 1e-6)
        assertFalse(withBad.matches(TestSignals.speechLike(0.8, 0.3f, 8)))
        assertFalse(withBad.matches(TestSignals.noise(0.8, 0.05f, 9)))
        assertTrue(withBad.matches(TestSignals.word(wordA, 0.18, 1.02, 0.005f, 21)))
    }

    @Test fun inconsistentRecordingsCannotOpenTheThreshold() {
        val matcher = CustomSoundMatcher(
            listOf(
                TestSignals.word(wordA, 0.18),
                TestSignals.word(wordB, 0.18),
                TestSignals.noise(1.0, 0.1f, 3),
            ),
            Sensitivity.customFactor(100),
        )
        assertTrue(matcher.threshold <= CustomSoundMatcher.MAX_SPREAD * Sensitivity.customFactor(100) + 1e-6)
        assertFalse(matcher.matches(TestSignals.speechLike(0.8, 0.3f, 4)))
    }

    @Test fun nearestDistanceFindsTheClosestRecording() {
        val matcher = CustomSoundMatcher(templatesFor(wordA), Sensitivity.customFactor(50))
        val probe = TestSignals.word(wordA, 0.18, 1.05, 0.005f, seed = 30)
        assertTrue(matcher.distanceToNearest(probe) <= matcher.distance(probe) + 1e-9)
        assertTrue(matcher.distanceToNearest(probe) <= CustomSoundMatcher.MAX_TEMPLATE_DISTANCE)
        assertTrue(matcher.distanceToNearest(TestSignals.word(wordB, 0.18)) > CustomSoundMatcher.MAX_TEMPLATE_DISTANCE)
    }

    @Test fun engineTriggersAgainAfterReset() {
        val cfg = EngineConfig(whistle = false, custom = true, customSens = 50, customTemplates = templatesFor(wordA))
        val engine = DetectionEngine(cfg)
        val clip = TestSignals.silence(1.0) + TestSignals.word(wordA, 0.18, 1.0, 0f, 40) + TestSignals.silence(1.5)
        assertTrue(TestSignals.run(engine, clip).any { it.custom })
        engine.reset() // what the service does while the alarm rings and during the cool-down
        assertTrue(TestSignals.run(engine, clip).any { it.custom })
    }

    @Test fun engineFindsTheSoundInAContinuousStream() {
        val cfg = EngineConfig(whistle = false, custom = true, customSens = 50, customTemplates = templatesFor(wordA))
        val bg = 0.0004f
        val stream = TestSignals.mix(
            TestSignals.noise(9.0, bg),
            TestSignals.silence(1.0) + TestSignals.word(wordB, 0.18, 1.0, 0f, 31) + TestSignals.silence(1.5) +
                TestSignals.word(wordA, 0.18, 1.08, 0f, 32) + TestSignals.silence(1.5) + TestSignals.speechLike(1.0, 0.3f),
        )
        val results = TestSignals.run(DetectionEngine(cfg), stream)
        val hits = results.withIndex().filter { it.value.custom }.map { it.index * HOP_MS }
        val dists = results.withIndex().filter { !it.value.customDistance.isNaN() }.map { "${it.index * HOP_MS}ms d=${it.value.customDistance}" }
        assertEquals("hits at $hits dists $dists thr?", 1, hits.size)
        assertTrue("hit time ${hits[0]}", hits[0] in 3000L..4800L)
    }
}
