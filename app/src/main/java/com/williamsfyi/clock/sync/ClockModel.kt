package com.williamsfyi.clock.sync

import org.json.JSONArray
import org.json.JSONObject

/**
 * The clock as Mailflare's ClockStore keeps it (the same one clock.williamsfyi.com and Clock for Pebble use). Times are
 * milliseconds on the Worker's clock; [Snapshot.skew] turns them into this phone's.
 */
data class CAlarm(
    val id: String,
    val h: Int,
    val m: Int,
    val label: String = "Alarm",
    /** Weekdays it repeats on, 0 = Sunday; empty = once. */
    val repeat: List<Int> = emptyList(),
    val sound: String = "Radar",
    val snooze: Boolean = true,
    val enabled: Boolean = true,
    val snoozeUntil: Long? = null,
    val lastFired: Long? = null,
)

data class CCity(val id: String, val tz: String, val name: String)

data class CTimer(
    val duration: Int = 15 * 60,
    val sound: String = "Radiance",
    /** idle, running or paused. */
    val state: String = "idle",
    val endsAt: Long? = null,
    val remaining: Long? = null,
    val firedAt: Long? = null,
)

data class CStopwatch(
    val running: Boolean = false,
    val startedAt: Long? = null,
    val elapsed: Long = 0,
    val laps: List<Long> = emptyList(),
)

data class CNight(val bed: Long, val wake: Long) {
    val minutes: Int get() = ((wake - bed) / 60000).toInt()
}

data class HM(val h: Int, val m: Int) {
    val minutes: Int get() = h * 60 + m
}

data class CBedtime(
    val setup: Boolean = false,
    val enabled: Boolean = false,
    val bed: HM = HM(23, 0),
    val wake: HM = HM(7, 0),
    val days: List<Int> = listOf(0, 1, 2, 3, 4, 5, 6),
    /** Minutes before bedtime for the reminder: 0, 15, 30, 45 or 60. */
    val reminder: Int = 15,
    val sound: String = "Early Riser",
    val volume: Double = 0.7,
    val history: List<CNight> = emptyList(),
    val snoozeUntil: Long? = null,
    val lastWake: Long? = null,
) {
    /** Hours of sleep from bedtime to wake-up. */
    val sleepMinutes: Int get() = ((wake.minutes - bed.minutes) + 1440) % 1440 ifZero 1440
}

private infix fun Int.ifZero(v: Int) = if (this == 0) v else this

data class CRing(
    val key: String,
    val kind: String,
    val label: String,
    val at: Long,
    val snooze: Boolean,
    val sound: String,
    val title: String,
)

data class ClockState(
    val rev: Int = 0,
    val tz: String = "America/Chicago",
    val cities: List<CCity> = emptyList(),
    val alarms: List<CAlarm> = emptyList(),
    val timer: CTimer = CTimer(),
    val stopwatch: CStopwatch = CStopwatch(),
    val bedtime: CBedtime = CBedtime(),
    val ringing: List<CRing> = emptyList(),
)

data class Upcoming(val key: String, val kind: String, val at: Long, val label: String, val snoozed: Boolean)

/** One answer from the Worker: the clock, what rings next, each zone's offset from UTC now, and the Worker's time. */
data class Snapshot(
    val state: ClockState,
    val upcoming: List<Upcoming> = emptyList(),
    val offsets: Map<String, Int> = emptyMap(),
    /** Worker time minus phone time, in ms. */
    val skew: Long = 0,
    /** Phone time this copy came from the Worker (0: made on the phone). */
    val fetchedAt: Long = 0,
) {
    /** Now, on the Worker's clock. */
    fun now(): Long = System.currentTimeMillis() + skew

    /** A Worker time as phone time. */
    fun local(at: Long): Long = at - skew
}

/** The parts of the clock a person edits, as the Clock page sends them. */
enum class Section(val key: String) { CITIES("cities"), ALARMS("alarms"), TIMER("timer"), STOPWATCH("stopwatch"), BEDTIME("bedtime") }

object ClockJson {
    private fun JSONObject.longOrNull(k: String): Long? = if (isNull(k) || !has(k)) null else optDouble(k).takeIf { !it.isNaN() }?.toLong()
    private fun ints(a: JSONArray?): List<Int> = a?.let { (0 until it.length()).map { i -> it.optInt(i) } } ?: emptyList()
    private fun hm(o: JSONObject?, d: HM) = o?.let { HM(it.optInt("h", d.h), it.optInt("m", d.m)) } ?: d

    fun state(o: JSONObject): ClockState {
        val alarms = o.optJSONArray("alarms") ?: JSONArray()
        val cities = o.optJSONArray("cities") ?: JSONArray()
        val ringing = o.optJSONArray("ringing") ?: JSONArray()
        val t = o.optJSONObject("timer") ?: JSONObject()
        val w = o.optJSONObject("stopwatch") ?: JSONObject()
        val b = o.optJSONObject("bedtime") ?: JSONObject()
        val dB = CBedtime()
        return ClockState(
            rev = o.optInt("rev"),
            tz = o.optString("tz", "America/Chicago"),
            cities = (0 until cities.length()).mapNotNull { cities.optJSONObject(it) }.map { CCity(it.optString("id"), it.optString("tz"), it.optString("name")) },
            alarms = (0 until alarms.length()).mapNotNull { alarms.optJSONObject(it) }.map {
                CAlarm(
                    id = it.optString("id"), h = it.optInt("h"), m = it.optInt("m"), label = it.optString("label", "Alarm"),
                    repeat = ints(it.optJSONArray("repeat")), sound = it.optString("sound", "Radar"), snooze = it.optBoolean("snooze", true),
                    enabled = it.optBoolean("enabled"), snoozeUntil = it.longOrNull("snoozeUntil"), lastFired = it.longOrNull("lastFired"),
                )
            },
            timer = CTimer(
                duration = t.optInt("duration", 900), sound = t.optString("sound", "Radiance"), state = t.optString("state", "idle"),
                endsAt = t.longOrNull("endsAt"), remaining = t.longOrNull("remaining"), firedAt = t.longOrNull("firedAt"),
            ),
            stopwatch = CStopwatch(
                running = w.optBoolean("running"), startedAt = w.longOrNull("startedAt"), elapsed = w.optDouble("elapsed", 0.0).toLong(),
                laps = w.optJSONArray("laps")?.let { a -> (0 until a.length()).map { a.optDouble(it).toLong() } } ?: emptyList(),
            ),
            bedtime = CBedtime(
                setup = b.optBoolean("setup"), enabled = b.optBoolean("enabled"), bed = hm(b.optJSONObject("bed"), dB.bed),
                wake = hm(b.optJSONObject("wake"), dB.wake), days = if (b.has("days")) ints(b.optJSONArray("days")) else dB.days,
                reminder = b.optInt("reminder", 15), sound = b.optString("sound", dB.sound), volume = b.optDouble("volume", 0.7),
                history = b.optJSONArray("history")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) }.map { CNight(it.optLong("bed"), it.optLong("wake")) } } ?: emptyList(),
                snoozeUntil = b.longOrNull("snoozeUntil"), lastWake = b.longOrNull("lastWake"),
            ),
            ringing = (0 until ringing.length()).mapNotNull { ringing.optJSONObject(it) }.map {
                CRing(it.optString("key"), it.optString("kind"), it.optString("label"), it.optLong("at"), it.optBoolean("snooze"), it.optString("sound"), it.optString("title"))
            },
        )
    }

    /** The answer of GET/PUT state and POST action: { state, upcoming, offsets, now }. */
    fun snapshot(o: JSONObject, receivedAt: Long = System.currentTimeMillis()): Snapshot? {
        val s = o.optJSONObject("state") ?: return null
        val up = o.optJSONArray("upcoming") ?: JSONArray()
        val off = o.optJSONObject("offsets") ?: JSONObject()
        val now = o.optLong("now", 0)
        return Snapshot(
            state = state(s),
            upcoming = (0 until up.length()).mapNotNull { up.optJSONObject(it) }.map { Upcoming(it.optString("key"), it.optString("kind"), it.optLong("at"), it.optString("label"), it.optBoolean("snoozed")) },
            offsets = off.keys().asSequence().associateWith { off.optInt(it) },
            skew = if (now > 0) now - receivedAt else 0,
            fetchedAt = receivedAt,
        )
    }

    private fun days(d: List<Int>) = JSONArray().apply { d.sorted().distinct().forEach { put(it) } }
    private fun hmJson(t: HM) = JSONObject().put("h", t.h).put("m", t.m)

    fun section(s: ClockState, section: Section): Any = when (section) {
        Section.CITIES -> JSONArray().apply { s.cities.forEach { put(JSONObject().put("id", it.id).put("tz", it.tz).put("name", it.name)) } }
        Section.ALARMS -> JSONArray().apply {
            s.alarms.forEach {
                put(JSONObject().put("id", it.id).put("h", it.h).put("m", it.m).put("label", it.label).put("repeat", days(it.repeat))
                    .put("sound", it.sound).put("snooze", it.snooze).put("enabled", it.enabled))
            }
        }
        Section.TIMER -> s.timer.let {
            JSONObject().put("duration", it.duration).put("sound", it.sound).put("state", it.state)
                .put("endsAt", it.endsAt ?: JSONObject.NULL).put("remaining", it.remaining ?: JSONObject.NULL)
        }
        Section.STOPWATCH -> s.stopwatch.let {
            JSONObject().put("running", it.running).put("startedAt", it.startedAt ?: JSONObject.NULL).put("elapsed", it.elapsed)
                .put("laps", JSONArray().apply { it.laps.forEach { l -> put(l) } })
        }
        Section.BEDTIME -> s.bedtime.let {
            JSONObject().put("setup", it.setup).put("enabled", it.enabled).put("bed", hmJson(it.bed)).put("wake", hmJson(it.wake))
                .put("days", days(it.days)).put("reminder", it.reminder).put("sound", it.sound).put("volume", it.volume)
        }
    }

    /** The whole clock, for the copy kept on the phone. */
    fun toJson(snap: Snapshot): JSONObject {
        val s = snap.state
        val state = JSONObject().put("rev", s.rev).put("tz", s.tz)
        Section.entries.forEach { state.put(it.key, section(s, it)) }
        // What only the Worker writes, so the copy on the phone is complete.
        val alarms = state.getJSONArray("alarms")
        s.alarms.forEachIndexed { i, a -> alarms.getJSONObject(i).put("snoozeUntil", a.snoozeUntil ?: JSONObject.NULL).put("lastFired", a.lastFired ?: JSONObject.NULL) }
        state.getJSONObject("timer").put("firedAt", s.timer.firedAt ?: JSONObject.NULL)
        state.getJSONObject("bedtime").put("snoozeUntil", s.bedtime.snoozeUntil ?: JSONObject.NULL).put("lastWake", s.bedtime.lastWake ?: JSONObject.NULL)
            .put("history", JSONArray().apply { s.bedtime.history.forEach { put(JSONObject().put("bed", it.bed).put("wake", it.wake)) } })
        state.put("ringing", JSONArray().apply {
            s.ringing.forEach { put(JSONObject().put("key", it.key).put("kind", it.kind).put("label", it.label).put("at", it.at).put("snooze", it.snooze).put("sound", it.sound).put("title", it.title)) }
        })
        return JSONObject()
            .put("state", state)
            .put("upcoming", JSONArray().apply { snap.upcoming.forEach { put(JSONObject().put("key", it.key).put("kind", it.kind).put("at", it.at).put("label", it.label).put("snoozed", it.snoozed)) } })
            .put("offsets", JSONObject(snap.offsets as Map<*, *>))
            .put("skew", snap.skew).put("fetchedAt", snap.fetchedAt)
    }

    fun fromCache(o: JSONObject): Snapshot? {
        val snap = snapshot(o, 0) ?: return null
        return snap.copy(skew = o.optLong("skew"), fetchedAt = o.optLong("fetchedAt"))
    }
}
