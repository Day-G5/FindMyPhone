package com.dextral.findphone.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QuietHoursTest {
    private fun at(hour: Int, minute: Int = 0) = hour * 60 + minute

    @Test fun overnightRangeCrossesMidnight() {
        val start = at(22)
        val end = at(7)
        assertTrue(inQuietHours(at(22), start, end))
        assertTrue(inQuietHours(at(0), start, end))
        assertTrue(inQuietHours(at(6, 59), start, end))
        assertFalse(inQuietHours(at(7), start, end))
        assertFalse(inQuietHours(at(21, 59), start, end))
    }

    @Test fun daytimeRange() {
        assertTrue(inQuietHours(at(13), at(12), at(14)))
        assertFalse(inQuietHours(at(14), at(12), at(14)))
        assertFalse(inQuietHours(at(11), at(12), at(14)))
    }

    @Test fun emptyRangeIsNeverQuiet() {
        assertFalse(inQuietHours(at(9), at(9), at(9)))
    }
}
