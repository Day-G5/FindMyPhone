package com.dextral.findphone.service

/**
 * When to try the microphone again after it fails, and when to tell the user. The service never gives up: once
 * stopped, a microphone foreground service cannot be started again from the background, so it keeps trying instead.
 * No Android imports, so it is unit tested.
 */
class MicRetryPolicy {
    private var failures = 0
    private var sinceMs = 0L
    private var alerted = false

    /** True once quick retries have not helped: the UI and notification should stop saying "listening". */
    val unavailable: Boolean get() = failures >= QUICK_TRIES

    /** Quick at first (a brief glitch), then slower so a long phone call does not burn battery. */
    val delayMs: Long
        get() = when {
            failures < QUICK_TRIES -> 1_000L
            failures < MEDIUM_TRIES -> 5_000L
            else -> 15_000L
        }

    fun onFailure(nowMs: Long) {
        if (failures == 0) sinceMs = nowMs
        failures++
    }

    /** True once per outage, when it has lasted long enough to be worth interrupting the user. */
    fun takeAlert(nowMs: Long): Boolean {
        if (alerted || failures == 0 || nowMs - sinceMs < ALERT_AFTER_MS) return false
        alerted = true
        return true
    }

    fun reset() {
        failures = 0; sinceMs = 0L; alerted = false
    }

    companion object {
        const val QUICK_TRIES = 3
        const val MEDIUM_TRIES = 10
        const val ALERT_AFTER_MS = 60_000L
    }
}
