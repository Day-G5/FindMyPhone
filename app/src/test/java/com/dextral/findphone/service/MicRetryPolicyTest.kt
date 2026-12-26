package com.dextral.findphone.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MicRetryPolicyTest {
    private val policy = MicRetryPolicy()

    private fun fail(times: Int, atMs: Long = 0L) = repeat(times) { policy.onFailure(atMs) }

    @Test fun briefGlitchIsRetriedQuicklyAndNotReported() {
        fail(2)
        assertFalse(policy.unavailable)
        assertEquals(1_000L, policy.delayMs)
    }

    @Test fun repeatedFailureIsReportedAndRetriedLessOften() {
        fail(MicRetryPolicy.QUICK_TRIES)
        assertTrue(policy.unavailable)
        assertEquals(5_000L, policy.delayMs)
        fail(MicRetryPolicy.MEDIUM_TRIES)
        assertEquals(15_000L, policy.delayMs) // and never stops retrying
    }

    @Test fun userIsAlertedOnceAfterAMinute() {
        fail(1, atMs = 10_000L)
        assertFalse(policy.takeAlert(10_000L + MicRetryPolicy.ALERT_AFTER_MS - 1))
        assertTrue(policy.takeAlert(10_000L + MicRetryPolicy.ALERT_AFTER_MS))
        assertFalse(policy.takeAlert(10_000L + 2 * MicRetryPolicy.ALERT_AFTER_MS))
    }

    @Test fun resetStartsANewOutage() {
        fail(5, atMs = 0L)
        assertTrue(policy.takeAlert(MicRetryPolicy.ALERT_AFTER_MS))
        policy.reset()
        assertFalse(policy.unavailable)
        assertFalse(policy.takeAlert(10 * MicRetryPolicy.ALERT_AFTER_MS))
        fail(1, atMs = 500_000L)
        assertTrue(policy.takeAlert(500_000L + MicRetryPolicy.ALERT_AFTER_MS))
    }
}
