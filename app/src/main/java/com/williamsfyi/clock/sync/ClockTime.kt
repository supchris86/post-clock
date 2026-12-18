package com.williamsfyi.clock.sync

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/** The Worker's time arithmetic (nextAt), so the phone shows the same "next" times even offline. */
object ClockTime {
    fun zone(tz: String): ZoneId = runCatching { ZoneId.of(tz) }.getOrDefault(ZoneId.systemDefault())

    /** Next time after [after] (ms) that h:m comes round in tz on one of [days] (0 = Sunday; empty = any day). */
    fun nextAt(h: Int, m: Int, days: List<Int>, tz: String, after: Long): Long? {
        val zone = zone(tz)
        val start = Instant.ofEpochMilli(after).atZone(zone).toLocalDate()
        for (k in 0..8) {
            val day: LocalDate = start.plusDays(k.toLong())
            val wd = day.dayOfWeek.value % 7 // Monday 1 … Sunday 7 → Sunday 0
            if (days.isNotEmpty() && wd !in days) continue
            // The later one when a DST change repeats the time (as the Worker does).
            val t = ZonedDateTime.ofLocal(day.atTime(LocalTime.of(h, m)), zone, null).withLaterOffsetAtOverlap().toInstant().toEpochMilli()
            if (t > after) return t
        }
        return null
    }

    /** When an alarm next rings, on the Worker's clock, or null when it is off. */
    fun nextRing(a: CAlarm, tz: String, now: Long): Long? = when {
        !a.enabled -> null
        a.snoozeUntil != null -> a.snoozeUntil
        else -> nextAt(a.h, a.m, a.repeat, tz, maxOf(now, a.lastFired ?: 0))
    }

    fun nextWake(b: CBedtime, tz: String, now: Long): Long? = when {
        !b.setup || !b.enabled -> null
        b.snoozeUntil != null -> b.snoozeUntil
        else -> nextAt(b.wake.h, b.wake.m, b.days, tz, maxOf(now, b.lastWake ?: 0))
    }

    /** The bedtime reminder before the next night that leads to a wake-up day. */
    fun nextReminder(b: CBedtime, tz: String, now: Long): Long? {
        if (!b.setup || !b.enabled) return null
        val lead = (b.sleepMinutes + b.reminder) * 60_000L
        val w = nextAt(b.wake.h, b.wake.m, b.days, tz, now + lead) ?: return null
        return w - lead
    }

    /** Elapsed stopwatch time at [now]. */
    fun elapsed(w: CStopwatch, now: Long): Long = w.elapsed + if (w.running && w.startedAt != null) (now - w.startedAt).coerceAtLeast(0) else 0

    /** Remaining timer time at [now]. */
    fun remaining(t: CTimer, now: Long): Long = when (t.state) {
        "running" -> ((t.endsAt ?: now) - now).coerceAtLeast(0)
        "paused" -> t.remaining ?: 0
        else -> t.duration * 1000L
    }
}
