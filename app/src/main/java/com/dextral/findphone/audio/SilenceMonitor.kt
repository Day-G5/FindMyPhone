package com.dextral.findphone.audio

/**
 * Spots a microphone that opens fine but only delivers digital silence: switched off by the system privacy toggle,
 * or handed to another app (Android 10+). A working microphone always picks up some noise, so a long run of exact
 * zeros means the app cannot hear.
 */
class SilenceMonitor(private val limitMs: Long = LIMIT_MS) {
    private var silentSamples = 0L

    var silent = false
        private set

    /** Feed one block; returns true when [silent] has just changed. */
    fun process(pcm: ShortArray): Boolean {
        silentSamples = if (pcm.all { it.toInt() == 0 }) silentSamples + pcm.size else 0L
        val now = silentSamples * 1000 / SAMPLE_RATE >= limitMs
        if (now == silent) return false
        silent = now
        return true
    }

    companion object {
        const val LIMIT_MS = 10_000L
    }
}
