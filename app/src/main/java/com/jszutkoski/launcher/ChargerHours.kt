package com.jszutkoski.launcher

import android.content.Context
import android.text.format.DateFormat
import java.util.Calendar
import java.util.Locale

/** When the clock on the charger may come. Stored by position, so new ones go last. */
enum class ChargerSchedule(val label: Int) {
    ALL_DAY(R.string.hours_all_day),
    NIGHT(R.string.hours_night),
    CUSTOM(R.string.hours_custom),
}

/** A stretch of the day in minutes since midnight, [to] left out; past midnight when it ends before it starts. */
data class DayHours(val from: Int, val to: Int) {
    /** The same start and end is the whole day. */
    operator fun contains(minute: Int) = when {
        from == to -> true
        from < to -> minute in from until to
        else -> minute >= from || minute < to
    }

    fun isNow(now: Calendar = Calendar.getInstance()) = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE) in this

    companion object {
        val ALL_DAY = DayHours(0, 0)
        val NIGHT = DayHours(20 * 60, 8 * 60)
    }
}

/** "20:00" or "8:00 PM", as the phone writes the time. */
fun timeOfDay(context: Context, minute: Int): String {
    val time = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, minute / 60)
        set(Calendar.MINUTE, minute % 60)
    }
    val skeleton = if (DateFormat.is24HourFormat(context)) "Hm" else "hm"
    return DateFormat.format(DateFormat.getBestDateTimePattern(Locale.getDefault(), skeleton), time).toString()
}
