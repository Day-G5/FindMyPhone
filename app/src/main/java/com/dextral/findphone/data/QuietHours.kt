package com.dextral.findphone.data

import android.content.Context
import android.text.format.DateFormat
import java.util.Calendar

/**
 * True when [minute] (of the day) falls in the quiet hours from [start] up to, not including, [end]. The range may
 * cross midnight. An empty range (start == end) is never quiet.
 */
fun inQuietHours(minute: Int, start: Int, end: Int): Boolean =
    if (start <= end) minute >= start && minute < end else minute >= start || minute < end

fun Settings.isQuietNow(now: Calendar = Calendar.getInstance()): Boolean = quietHours &&
    inQuietHours(now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE), quietStart, quietEnd)

/** A minute of the day in the user's 12/24 hour format. */
fun formatMinuteOfDay(context: Context, minute: Int): String {
    val time = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, minute / 60)
        set(Calendar.MINUTE, minute % 60)
    }
    return DateFormat.getTimeFormat(context).format(time.time)
}
