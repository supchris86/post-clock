package com.williamsfyi.clock.ui

import android.content.Context
import android.text.format.DateFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Times the way the phone shows them (12- or 24-hour, as set in Android). */
object Fmt {
    var is24: Boolean = false

    fun init(c: Context) { is24 = DateFormat.is24HourFormat(c) }

    /** "7:05" and "AM" (empty in 24-hour time). */
    fun hm(h: Int, m: Int): Pair<String, String> =
        if (is24) "%d:%02d".format(h, m) to ""
        else "%d:%02d".format(if (h % 12 == 0) 12 else h % 12, m) to (if (h < 12) "AM" else "PM")

    fun hmText(h: Int, m: Int): String = hm(h, m).let { (t, ap) -> if (ap.isEmpty()) t else "$t $ap" }

    fun at(ms: Long, zone: ZoneId = ZoneId.systemDefault()): String {
        val t = Instant.ofEpochMilli(ms).atZone(zone)
        return hmText(t.hour, t.minute)
    }

    fun day(ms: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        Instant.ofEpochMilli(ms).atZone(zone).format(DateTimeFormatter.ofPattern("EEEE, MMMM d", Locale.getDefault()))

    /** "7 hr 12 min", "12 min", "less than a minute". */
    fun until(ms: Long): String {
        val mins = ((ms + 59_999) / 60_000).toInt()
        if (mins <= 0) return "less than a minute"
        val d = mins / 1440; val h = (mins % 1440) / 60; val m = mins % 60
        return buildList {
            if (d > 0) add("$d day" + if (d > 1) "s" else "")
            if (h > 0) add("$h hr")
            if (m > 0 && d == 0) add("$m min")
        }.joinToString(" ")
    }

    /** "1:02:03" or "02:03" for the timer. */
    fun clock(ms: Long): String {
        val s = ((ms + 999) / 1000).coerceAtLeast(0)
        val h = s / 3600; val m = (s % 3600) / 60; val sec = s % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%02d:%02d".format(m, sec)
    }

    /** "02:03.45" for the stopwatch. */
    fun lap(ms: Long): String {
        val cs = (ms / 10).coerceAtLeast(0)
        val h = cs / 360000; val m = (cs % 360000) / 6000; val s = (cs % 6000) / 100; val c = cs % 100
        return if (h > 0) "%d:%02d:%02d.%02d".format(h, m, s, c) else "%02d:%02d.%02d".format(m, s, c)
    }

    /** Hours and minutes of sleep: "8 hr", "7 hr 30 min". */
    fun sleep(mins: Int): String = (mins / 60).let { h -> (mins % 60).let { m -> if (m == 0) "$h hr" else if (h == 0) "$m min" else "$h hr $m min" } }

    private val dayShort = listOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")
    val dayLetters = listOf("S", "M", "T", "W", "T", "F", "S")

    /** Repeat days the iOS way: Never, Every day, Weekdays, Weekends, or "Mon Wed Fri". */
    fun repeat(days: List<Int>): String {
        val d = days.toSortedSet()
        return when {
            d.isEmpty() -> "Never"
            d.size == 7 -> "Every day"
            d == sortedSetOf(1, 2, 3, 4, 5) -> "Weekdays"
            d == sortedSetOf(0, 6) -> "Weekends"
            else -> d.joinToString(" ") { dayShort[it] }
        }
    }
}
