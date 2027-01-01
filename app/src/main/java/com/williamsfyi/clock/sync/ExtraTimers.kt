package com.williamsfyi.clock.sync

import android.content.Context
import com.best.deskclock.data.DataModel
import com.best.deskclock.data.SettingsDAO
import com.best.deskclock.data.Timer
import com.best.deskclock.data.TimerListener
import com.best.deskclock.utils.CategoryUtils
import com.best.deskclock.DeskClockApplication
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * More timers after the first. Mailflare keeps one timer (the one that syncs with the web app and Pebble); any
 * more you start run on this phone in Clock's own timer engine, so they ring here like any of Clock's timers, with
 * their notification, Stop and +1:00. Remembered by id, in the order you started them.
 */
object ExtraTimers {
    private val _list = MutableStateFlow<List<Timer>>(emptyList())
    val list: StateFlow<List<Timer>> = _list
    private var ctx: Context? = null
    private var listening = false

    private fun prefs(c: Context) = c.getSharedPreferences("post_extra_timers", Context.MODE_PRIVATE)
    private fun ids(c: Context) = prefs(c).getString("ids", "").orEmpty().split(',').mapNotNull { it.toIntOrNull() }
    private fun setIds(c: Context, ids: List<Int>) = prefs(c).edit().putString("ids", ids.joinToString(",")).apply()

    /** Starts following Clock's timers (call on the main thread). */
    fun init(c: Context) {
        ctx = c.applicationContext
        if (!listening) {
            listening = true
            DataModel.getDataModel().addTimerListener(object : TimerListener {
                override fun timerAdded(timer: Timer) = refresh()
                override fun timerUpdated(before: Timer, after: Timer) = refresh()
                override fun timerRemoved(timer: Timer) = refresh()
            })
        }
        refresh()
    }

    fun refresh() {
        val c = ctx ?: return
        val dm = DataModel.getDataModel()
        val kept = ids(c).mapNotNull { dm.getTimer(it) }
        if (kept.size != ids(c).size) setIds(c, kept.map { it.id })
        _list.value = kept
    }

    fun isExtra(c: Context, timer: Timer?) = timer != null && timer.id in ids(c)

    /** A new timer of [seconds], started at once. */
    fun start(c: Context, seconds: Int, name: String) {
        val app = c.applicationContext
        val dm = DataModel.getDataModel()
        val p = DeskClockApplication.getDefaultSharedPreferences(app)
        val t = dm.addTimer(seconds * 1000L, name, "60", SettingsDAO.getDefaultTimeToRemoveToTimer(p).toString(), dm.timerRingtoneUri,
            SettingsDAO.getTimerAutoSilenceDuration(p), SettingsDAO.getTimerVolumeCrescendoDuration(p), SettingsDAO.isTimerVibrate(p),
            SettingsDAO.getTimerVibrationPattern(p), SettingsDAO.shouldTurnOnBackFlashForExpiredTimer(p), false, false,
            longArrayOf(CategoryUtils.DEFAULT_CATEGORY_ID))
        setIds(app, ids(app) + t.id)
        dm.startTimer(t)
        refresh()
    }

    private fun current(t: Timer) = DataModel.getDataModel().getTimer(t.id)

    fun toggle(t: Timer) {
        val x = current(t) ?: return
        val dm = DataModel.getDataModel()
        if (x.isRunning) dm.pauseTimer(x) else if (x.isPaused || x.isReset) dm.startTimer(x)
        refresh()
    }

    fun addMinute(t: Timer) { current(t)?.let { DataModel.getDataModel().addCustomTimeToTimer(it) }; refresh() }

    fun restart(t: Timer) {
        val x = current(t) ?: return
        val dm = DataModel.getDataModel()
        val wasRunning = x.isRunning
        dm.resetTimer(x, 0)
        if (wasRunning) dm.getTimer(x.id)?.let { dm.startTimer(it) }
        refresh()
    }

    /** Time's up: Stop silences it and puts it back to its full length, ready to start again. */
    fun stop(t: Timer) { current(t)?.let { DataModel.getDataModel().resetTimer(it, 0) }; refresh() }

    fun remove(t: Timer) {
        val c = ctx ?: return
        current(t)?.let { DataModel.getDataModel().removeTimer(it, 0) }
        setIds(c, ids(c) - t.id)
        refresh()
    }
}
