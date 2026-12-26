package com.dextral.findphone.audio

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SilenceMonitorTest {
    private val monitor = SilenceMonitor(limitMs = 1_000L)
    private val dead = ShortArray(HOP)
    private val faintNoise = ShortArray(HOP).also { it[100] = 1 }

    /** Blocks of 32 ms: 32 of them pass one second. */
    private fun feed(block: ShortArray, times: Int): Int = (1..times).count { monitor.process(block) }

    @Test fun reportsOnceAfterTheLimitAndAgainOnRecovery() {
        assertTrue(feed(dead, 31) == 0)
        assertFalse(monitor.silent)
        assertTrue(feed(dead, 100) == 1)
        assertTrue(monitor.silent)
        assertTrue(monitor.process(faintNoise))
        assertFalse(monitor.silent)
    }

    @Test fun aQuietRoomIsNotSilence() {
        assertTrue(feed(faintNoise, 1_000) == 0)
        assertFalse(monitor.silent)
    }

    @Test fun anySoundRestartsTheCount() {
        feed(dead, 20)
        feed(faintNoise, 1)
        feed(dead, 20)
        assertFalse(monitor.silent)
    }
}
