package com.dextral.findphone.audio

/**
 * Timing window for clap counting: fires when [required] claps fall within [windowMs]. Claps closer than
 * [minGapMs] to the previous one are treated as the same clap (echo/double detection).
 */
class ClapSequence(private val required: Int, private val windowMs: Long = 1500, private val minGapMs: Long = 120) {
    private val times = ArrayDeque<Long>()

    /** Registers a clap at [timeMs]; returns true when the required count was reached (and resets). */
    fun onClap(timeMs: Long): Boolean {
        val last = times.lastOrNull()
        if (last != null && timeMs - last < minGapMs) return false
        times.addLast(timeMs)
        while (times.isNotEmpty() && timeMs - times.first() > windowMs) times.removeFirst()
        if (times.size >= required) {
            times.clear()
            return true
        }
        return false
    }

    fun reset() = times.clear()
}
