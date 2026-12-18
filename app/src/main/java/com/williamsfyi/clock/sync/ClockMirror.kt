package com.williamsfyi.clock.sync

import android.content.ContentResolver
import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.best.deskclock.DeskClockApplication
import com.best.deskclock.R
import com.best.deskclock.alarms.AlarmStateManager
import com.best.deskclock.controller.HandleApiCalls
import com.best.deskclock.data.DataModel
import com.best.deskclock.data.SettingsDAO
import com.best.deskclock.data.Timer
import com.best.deskclock.data.Weekdays
import com.best.deskclock.provider.Alarm
import com.best.deskclock.provider.AlarmInstance
import com.best.deskclock.settings.PreferencesDefaultValues.ALARM_SNOOZE_DURATION_DISABLED
import com.best.deskclock.utils.CategoryUtils
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.util.Calendar
import java.util.concurrent.Executors
import kotlin.math.abs

/**
 * Hands the synced clock to Clock's own alarm engine, so the phone rings by itself (offline too) with Clock's alarm
 * screen and its ways to stop (flip, shake, buttons, math). Every alarm in Mailflare's clock, and Bedtime's wake-up,
 * is one of Clock's alarms on the phone; the timer is one of Clock's timers. Stop and Snooze on the phone reach
 * Mailflare through [ClockHooks]; Stop and Snooze anywhere else quiet the phone here.
 *
 * Alarms made on the phone outside Post Clock (the Google Assistant, other apps' "set an alarm") are added to
 * Mailflare's clock too, so they show everywhere.
 */
object ClockMirror {
    private const val TAG = "PostClockMirror"
    const val BEDTIME = "bedtime"
    const val TIMER = "timer"
    private const val SNOOZE_MINUTES = 9 // like Clock on the web (and iOS)

    private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "post-clock-mirror") }
    private val main = Handler(Looper.getMainLooper())

    /** True while the mirror itself changes Clock's engine, so the hooks don't send that change back. */
    private val remote = ThreadLocal.withInitial { false }
    fun isRemote(): Boolean = remote.get() == true

    private fun <T> asRemote(block: () -> T): T {
        val was = remote.get()
        remote.set(true)
        try { return block() } finally { remote.set(was) }
    }

    private fun maps(c: Context) = c.getSharedPreferences("post_clock_mirror", Context.MODE_PRIVATE)
    private fun prefs(c: Context): SharedPreferences = DeskClockApplication.getDefaultSharedPreferences(c)

    // ----- which of Clock's alarms is which -----

    private fun keyMap(c: Context): JSONObject = runCatching { JSONObject(maps(c).getString("keys", "{}")!!) }.getOrDefault(JSONObject())
    private fun saveKeyMap(c: Context, o: JSONObject) = maps(c).edit().putString("keys", o.toString()).apply()

    /** The Mailflare key ("alarm:ID" or "bedtime") of one of Clock's alarms, or null when it isn't synced. */
    @JvmStatic
    fun keyFor(c: Context, alarmId: Long?): String? {
        if (alarmId == null) return null
        val m = keyMap(c)
        return m.keys().asSequence().firstOrNull { m.optLong(it, -1) == alarmId }
    }

    fun localIdFor(c: Context, key: String): Long? = keyMap(c).optLong(key, -1).takeIf { it >= 0 }

    // ----- what the phone already did, so a ring isn't started again -----

    private fun stamp(c: Context, name: String, key: String, value: JSONObject?) {
        val o = runCatching { JSONObject(maps(c).getString(name, "{}")!!) }.getOrDefault(JSONObject())
        if (value == null) o.remove(key) else o.put(key, value)
        maps(c).edit().putString(name, o.toString()).apply()
    }
    private fun stamped(c: Context, name: String, key: String): JSONObject? =
        runCatching { JSONObject(maps(c).getString(name, "{}")!!).optJSONObject(key) }.getOrNull()

    /** The phone started ringing [key] (phone time). */
    fun markFired(c: Context, key: String) = stamp(c, "fired", key, JSONObject().put("at", System.currentTimeMillis()))
    /** Stop or Snooze was pressed on the phone for [key]. */
    fun markHandled(c: Context, key: String, what: String) = stamp(c, "handled", key, JSONObject().put("at", System.currentTimeMillis()).put("do", what))

    // ----- applying the clock -----

    /** Brings Clock's alarms and timer in line with [snap] (in the background). */
    fun apply(c: Context, snap: Snapshot) {
        val app = c.applicationContext
        // Clock's engine only works from the main thread (its alarms and DataModel check), so the mirror runs there.
        main.post { runCatching { asRemote { applyAlarms(app, snap) } }.onFailure { Log.e(TAG, "alarms", it) } }
        main.post { runCatching { asRemote { applyTimer(app, snap) } }.onFailure { Log.e(TAG, "timer", it) } }
        io.execute { runCatching { ClockNotify.scheduleReminder(app, snap) } }
    }

    private class Want(val key: String, val h: Int, val m: Int, val days: List<Int>, val enabled: Boolean, val label: String, val snooze: Boolean)

    private fun wanted(s: ClockState): List<Want> {
        val out = s.alarms.map { Want("alarm:" + it.id, it.h, it.m, it.repeat, it.enabled, it.label.ifBlank { "Alarm" }, it.snooze) }.toMutableList()
        val b = s.bedtime
        if (b.setup) out += Want(BEDTIME, b.wake.h, b.wake.m, b.days, b.enabled, "Wake Up", true)
        return out
    }

    private fun weekdays(days: List<Int>): Weekdays = Weekdays.fromCalendarDays(*days.map { it + 1 }.toIntArray()) // 0 = Sunday → Calendar.SUNDAY (1)
    private fun days(w: Weekdays): List<Int> = (0..6).filter { w.isBitOn(it + 1) }

    private fun applyAlarms(c: Context, snap: Snapshot) {
        val cr = c.contentResolver
        val prefs = prefs(c)
        val map = keyMap(c)
        val want = wanted(snap.state)
        val wantKeys = want.map { it.key }.toSet()

        // Gone from Mailflare: gone from the phone.
        for (key in map.keys().asSequence().toList()) {
            if (key in wantKeys) continue
            val id = map.optLong(key, -1)
            if (id >= 0) {
                AlarmStateManager.deleteAllInstances(c, prefs, id)
                Alarm.deleteAlarm(cr, id)
            }
            map.remove(key)
        }

        for (w in want) {
            val id = map.optLong(w.key, -1)
            var alarm = if (id >= 0) Alarm.getAlarm(cr, id) else null
            if (alarm == null) {
                alarm = Alarm()
                HandleApiCalls.applyAlarmSettings(c, prefs, alarm)
                fill(alarm, w)
                alarm = alarm.addAlarm(cr)
                map.put(w.key, alarm.id)
                if (alarm.enabled) schedule(c, prefs, alarm)
                continue
            }
            val major = alarm.hour != w.h || alarm.minutes != w.m || days(alarm.daysOfWeek) != w.days.sorted() || alarm.enabled != w.enabled
            val minor = alarm.label != w.label || (alarm.snoozeDuration == ALARM_SNOOZE_DURATION_DISABLED) == w.snooze
            if (!major && !minor) continue
            val active = AlarmInstance.getFiredOrSnoozedInstanceForAlarm(cr, alarm.id)
            // Don't take an alarm away while it rings or is snoozed; the next sync brings the change.
            if (major && active != null && active.mAlarmState == AlarmInstance.FIRED_STATE) continue
            fill(alarm, w)
            alarm.updateAlarm(cr)
            if (major) {
                AlarmStateManager.deleteAllInstances(c, prefs, alarm.id)
                if (alarm.enabled) schedule(c, prefs, alarm)
            } else {
                for (inst in AlarmInstance.getInstancesByAlarmId(cr, alarm.id)) {
                    inst.mLabel = alarm.label
                    inst.mSnoozeDuration = alarm.snoozeDuration
                    inst.updateInstance(cr)
                }
            }
        }
        saveKeyMap(c, map)

        adoptPhoneAlarms(c, cr, map)
        reconcileRinging(c, snap)
    }

    private fun fill(a: Alarm, w: Want) {
        a.hour = w.h
        a.minutes = w.m
        a.daysOfWeek = weekdays(w.days)
        a.enabled = w.enabled
        a.label = w.label
        a.snoozeDuration = if (w.snooze) SNOOZE_MINUTES else ALARM_SNOOZE_DURATION_DISABLED
        // Mailflare turns a one-time alarm off once it has rung; it is never deleted.
        a.deleteAfterUse = false
        val now = Calendar.getInstance()
        a.year = now.get(Calendar.YEAR); a.month = now.get(Calendar.MONTH); a.day = now.get(Calendar.DAY_OF_MONTH)
    }

    private fun schedule(c: Context, prefs: SharedPreferences, alarm: Alarm) {
        val inst = alarm.createInstanceAfter(Calendar.getInstance(alarm.getTimeZone()))
        inst.addInstance(c.contentResolver)
        AlarmStateManager.registerInstance(c, prefs, inst, true)
    }

    /** Alarms made on the phone by other apps or the Assistant join Mailflare's clock. */
    private fun adoptPhoneAlarms(c: Context, cr: ContentResolver, map: JSONObject) {
        val mapped = map.keys().asSequence().map { map.optLong(it, -1) }.toSet()
        val loose = Alarm.getAlarms(cr, null).filter { it.id !in mapped }
        if (loose.isEmpty()) return
        val adds = loose.map { a ->
            val id = ClockRepo.newId()
            map.put("alarm:$id", a.id)
            CAlarm(id = id, h = a.hour, m = a.minutes, label = a.label.ifBlank { "Alarm" }, repeat = days(a.daysOfWeek),
                snooze = a.snoozeDuration != ALARM_SNOOZE_DURATION_DISABLED, enabled = a.enabled)
        }
        saveKeyMap(c, map)
        ClockRepo.edit(Section.ALARMS) { s -> s.copy(alarms = s.alarms + adds.filter { n -> s.alarms.none { it.id == n.id } }) }
    }

    /**
     * Rings that started or stopped elsewhere:
     * - Something the phone rings that Mailflare has rung and no longer rings was stopped or snoozed on another
     *   device: do the same here.
     * - Something Mailflare rings that the phone already stopped or snoozed: send that again.
     * - Something Mailflare rings that the phone never rang (made elsewhere while the phone was offline): ring it.
     */
    private fun reconcileRinging(c: Context, snap: Snapshot) {
        val cr = c.contentResolver
        val prefs = prefs(c)
        val s = snap.state
        val map = keyMap(c)
        val ringing = s.ringing.associateBy { it.key }
        // Remember what Mailflare was seen ringing (and when it started), to tell "stopped elsewhere" from "not yet".
        for (r in s.ringing) stamp(c, "seen", r.key, JSONObject().put("at", snap.local(r.at)).put("seenAt", snap.fetchedAt))

        for (key in map.keys()) {
            if (key == TIMER) continue
            val id = map.optLong(key, -1).takeIf { it >= 0 } ?: continue
            val inst = AlarmInstance.getFiredOrSnoozedInstanceForAlarm(cr, id) ?: continue
            if (inst.mAlarmState != AlarmInstance.FIRED_STATE) continue
            if (key in ringing) continue
            val firedAt = stamped(c, "fired", key)?.optLong("at") ?: continue
            // Stopped elsewhere means: Mailflare rang this same alarm (within a few minutes of the phone), a later
            // copy of the clock says it no longer rings, and nothing here stopped it.
            val seen = stamped(c, "seen", key) ?: continue
            if (abs(seen.optLong("at") - firedAt) > 5 * 60_000) continue
            if (snap.fetchedAt <= seen.optLong("seenAt")) continue
            val snoozed = if (key == BEDTIME) s.bedtime.snoozeUntil != null else s.alarms.firstOrNull { "alarm:" + it.id == key }?.snoozeUntil != null
            Log.i(TAG, "$key was ${if (snoozed) "snoozed" else "stopped"} on another device")
            if (snoozed) AlarmStateManager.setSnoozeState(c, prefs, inst, false)
            else AlarmStateManager.deleteInstanceAndUpdateParent(c, prefs, inst, false)
        }

        for (r in s.ringing) {
            if (r.kind == "timer") continue
            val ringAt = snap.local(r.at)
            val handled = stamped(c, "handled", r.key)
            if (handled != null && abs(handled.optLong("at") - ringAt) < 15 * 60_000 && handled.optLong("at") > ringAt - 5 * 60_000) {
                // Stopped or snoozed here before Mailflare heard: say it again (at most every 20 s).
                if (System.currentTimeMillis() - handled.optLong("sent") > 20_000) {
                    stamp(c, "handled", r.key, JSONObject(handled.toString()).put("sent", System.currentTimeMillis()))
                    if (handled.optString("do") == "snooze") ClockRepo.snooze(r.key) else ClockRepo.stop(r.key)
                }
                continue
            }
            val id = map.optLong(r.key, -1).takeIf { it >= 0 } ?: continue
            val active = AlarmInstance.getFiredOrSnoozedInstanceForAlarm(cr, id)
            if (active != null && active.mAlarmState == AlarmInstance.FIRED_STATE) continue
            val fired = stamped(c, "fired", r.key)?.optLong("at") ?: 0
            if (abs(fired - ringAt) < 5 * 60_000) continue
            if (System.currentTimeMillis() - ringAt > 10 * 60_000) continue
            // The phone's own copy is due within a minute or so: it rings by itself.
            val dueHere = AlarmInstance.getInstancesByAlarmId(cr, id).any { abs(it.alarmTime.timeInMillis - ringAt) < 90_000 && it.mAlarmState != AlarmInstance.DISMISSED_STATE }
            if (dueHere && System.currentTimeMillis() - ringAt < 90_000) continue
            Log.i(TAG, "${r.key} rings in Mailflare: ringing here too")
            val alarm = Alarm.getAlarm(cr, id) ?: continue
            if (active != null) { markFired(c, r.key); ringSoon(c, prefs, active); continue }
            AlarmInstance(Calendar.getInstance(), alarm.id).also {
                it.mLabel = alarm.label; it.mVibrate = alarm.vibrate; it.mVibrationPattern = alarm.vibrationPattern
                it.mRingtone = alarm.alert; it.mSnoozeDuration = alarm.snoozeDuration; it.mAutoSilenceDuration = alarm.autoSilenceDuration
                it.mCrescendoDuration = alarm.crescendoDuration; it.mAlarmVolume = alarm.alarmVolume; it.mFlash = alarm.flash
                it.mMissedAlarmRepeatLimit = alarm.missedAlarmRepeatLimit; it.mTimeZone = alarm.timeZone
                it.addInstance(cr)
                markFired(c, r.key)
                ringSoon(c, prefs, it)
            }
        }
    }

    /**
     * Rings [inst] in a second, through AlarmManager as an alarm clock, the way Clock rings any alarm: only an alarm
     * clock may bring up the alarm screen and its sound from the background.
     */
    private fun ringSoon(c: Context, prefs: SharedPreferences, inst: AlarmInstance) {
        val intent = AlarmStateManager.createStateChangeIntent(c, inst, "post-clock", AlarmInstance.FIRED_STATE, SettingsDAO.getGlobalIntentId(prefs))
            .addFlags(android.content.Intent.FLAG_RECEIVER_FOREGROUND)
        val pi = android.app.PendingIntent.getBroadcast(c, ("post-clock" + inst.mId).hashCode(), intent,
            android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE)
        val am = c.getSystemService(android.app.AlarmManager::class.java)
        val at = System.currentTimeMillis() + 1000
        val show = android.app.PendingIntent.getActivity(c, 0, android.content.Intent(c, com.williamsfyi.clock.ui.ClockActivity::class.java),
            android.app.PendingIntent.FLAG_IMMUTABLE)
        am.setAlarmClock(android.app.AlarmManager.AlarmClockInfo(at, show), pi)
    }

    /** A wake-up said these keys ring now: anything else ringing here that Mailflare rang is checked at once. */
    fun quietIfNotRinging(c: Context, ringing: List<String>) {
        // The next clock decides; this only makes sure it is fetched promptly (ClockPush does that).
    }

    // ----- the timer -----

    private fun timerId(c: Context) = maps(c).getInt("timer", -1)
    private fun setTimerId(c: Context, id: Int) = maps(c).edit().putInt("timer", id).apply()

    @JvmStatic
    fun isPostTimer(c: Context, timer: Timer?): Boolean = timer != null && timer.id == timerId(c)

    private fun applyTimer(c: Context, snap: Snapshot) {
        val dm = DataModel.getDataModel()
        val t = snap.state.timer
        val local = timerId(c).takeIf { it >= 0 }?.let { dm.getTimer(it) }
        val ringing = snap.state.ringing.any { it.kind == "timer" }
        fun remove() { local?.let { dm.removeTimer(it, 0) }; setTimerId(c, -1) }
        when (t.state) {
            "running" -> {
                val end = snap.local(t.endsAt ?: return)
                if (local != null && (local.isExpired || local.isMissed)) return
                if (local != null && local.isRunning && abs(local.wallClockExpirationTime - end) < 1500) return
                remove()
                val left = end - System.currentTimeMillis()
                if (left <= 0) return
                val n = add(c, dm, left)
                dm.startTimer(n)
            }
            "paused" -> {
                val left = t.remaining ?: return
                if (local != null && local.isPaused && abs(local.remainingTime - left) < 1500) return
                remove()
                val n = add(c, dm, left)
                dm.startTimer(n)
                dm.getTimer(n.id)?.let { dm.pauseTimer(it) }
            }
            else -> {
                if (local == null) return
                if ((local.isExpired || local.isMissed) && ringing) return
                remove()
            }
        }
    }

    private fun add(c: Context, dm: DataModel, length: Long): Timer {
        val prefs = prefs(c)
        val timer = dm.addTimer(length, c.getString(R.string.timer_title_post), SettingsDAO.getDefaultTimeToAddToTimer(prefs).toString(),
            SettingsDAO.getDefaultTimeToRemoveToTimer(prefs).toString(), dm.timerRingtoneUri, SettingsDAO.getTimerAutoSilenceDuration(prefs),
            SettingsDAO.getTimerVolumeCrescendoDuration(prefs), SettingsDAO.isTimerVibrate(prefs), SettingsDAO.getTimerVibrationPattern(prefs),
            SettingsDAO.shouldTurnOnBackFlashForExpiredTimer(prefs), false, false, longArrayOf(CategoryUtils.DEFAULT_CATEGORY_ID))
        setTimerId(c, timer.id)
        return timer
    }

    /** Signing out: the synced alarms and the timer leave the phone. */
    fun clear(c: Context) {
        val app = c.applicationContext
        main.post {
            asRemote {
                val map = keyMap(app)
                for (key in map.keys()) {
                    val id = map.optLong(key, -1)
                    if (id >= 0) { AlarmStateManager.deleteAllInstances(app, prefs(app), id); Alarm.deleteAlarm(app.contentResolver, id) }
                }
                maps(app).edit().clear().apply()
            }
        }
        main.post { asRemote { timerId(app).takeIf { it >= 0 }?.let { id -> DataModel.getDataModel().getTimer(id)?.let { DataModel.getDataModel().removeTimer(it, 0) } } } }
    }
}

/** Called by Clock's engine (Java) when something rings, is snoozed or is stopped on the phone. */
object ClockHooks {
    @JvmStatic
    fun alarmFired(c: Context, instance: AlarmInstance) {
        val key = ClockMirror.keyFor(c, instance.mAlarmId) ?: return
        ClockMirror.markFired(c, key)
        watchWhileRinging(c, instance.mId)
    }

    /**
     * While an alarm rings here, ask Mailflare every 10 seconds whether it was stopped or snoozed somewhere else (the
     * web, Chrome, the Pebble), on top of the instant wake-ups, which a phone without Firebase doesn't get.
     */
    private fun watchWhileRinging(c: Context, instanceId: Long) {
        if (!ClockSession.signedIn(c)) return
        ClockRepo.init(c)
        ClockRepo.scope.launch {
            val until = System.currentTimeMillis() + 60 * 60_000
            while (System.currentTimeMillis() < until) {
                kotlinx.coroutines.delay(10_000)
                val inst = AlarmInstance.getInstance(c.contentResolver, instanceId)
                if (inst == null || inst.mAlarmState != AlarmInstance.FIRED_STATE) break
                ClockRepo.refresh()
            }
        }
    }

    @JvmStatic
    fun alarmSnoozed(c: Context, instance: AlarmInstance) {
        if (ClockMirror.isRemote()) return
        val key = ClockMirror.keyFor(c, instance.mAlarmId) ?: return
        ClockMirror.markHandled(c, key, "snooze")
        ClockRepo.init(c)
        ClockRepo.snooze(key)
    }

    /** [previousState]: the instance's state before it was dismissed. */
    @JvmStatic
    fun alarmDismissed(c: Context, instance: AlarmInstance, previousState: Int) {
        if (ClockMirror.isRemote()) return
        val key = ClockMirror.keyFor(c, instance.mAlarmId) ?: return
        ClockRepo.init(c)
        if (ClockRepo.local && previousState in setOf(AlarmInstance.FIRED_STATE, AlarmInstance.MISSED_STATE, AlarmInstance.SNOOZE_STATE)) {
            // On this phone only, Post Clock does what Mailflare would: a one-time alarm turns off once it has rung,
            // and Bedtime's wake-up records the night.
            if (key == ClockMirror.BEDTIME) ClockRepo.edit(Section.BEDTIME) { s ->
                val b = s.bedtime
                val now = System.currentTimeMillis()
                s.copy(bedtime = b.copy(history = (b.history + CNight(now - b.sleepMinutes * 60_000L, now)).takeLast(60)))
            } else {
                val id = key.removePrefix("alarm:")
                ClockRepo.edit(Section.ALARMS) { s -> if (s.alarms.none { it.id == id && it.repeat.isEmpty() && it.enabled }) null else s.copy(alarms = s.alarms.map { if (it.id == id) it.copy(enabled = false) else it }) }
            }
            return
        }
        when (previousState) {
            AlarmInstance.FIRED_STATE, AlarmInstance.MISSED_STATE -> {
                ClockMirror.markHandled(c, key, "stop")
                ClockRepo.stop(key)
            }
            AlarmInstance.SNOOZE_STATE -> {
                // Dismissed while snoozed: Mailflare's alarm stops waiting for the snooze too.
                ClockMirror.markHandled(c, key, "stop")
                ClockRepo.stop(key)
                val id = key.removePrefix("alarm:")
                if (key != ClockMirror.BEDTIME) ClockRepo.action(JSONObject().put("do", "toggle").put("id", id)) { s -> s }
                if (key != ClockMirror.BEDTIME) ClockRepo.action(JSONObject().put("do", "toggle").put("id", id)) { s -> s }
            }
        }
    }

    /** The synced timer was stopped, reset or removed on the phone (its notification or Clock's timer screen). */
    @JvmStatic
    fun timerChanged(c: Context, timer: Timer?, wasExpired: Boolean) {
        if (ClockMirror.isRemote() || !ClockMirror.isPostTimer(c, timer)) return
        ClockRepo.init(c)
        val now = DataModel.getDataModel().getTimer(timer!!.id)
        when {
            wasExpired && (now == null || !now.isExpired) -> {
                ClockMirror.markHandled(c, ClockMirror.TIMER, "stop")
                ClockRepo.stop(ClockMirror.TIMER)
                if (now != null && now.isRunning) ClockRepo.action(JSONObject().put("do", "timer").put("seconds", (now.remainingTime / 1000).coerceAtLeast(1)))
            }
            now == null || now.isReset -> ClockRepo.action(JSONObject().put("do", "timer-cancel")) { s -> s.copy(timer = s.timer.copy(state = "idle", endsAt = null, remaining = null)) }
        }
    }
}
