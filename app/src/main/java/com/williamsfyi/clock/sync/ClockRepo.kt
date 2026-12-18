package com.williamsfyi.clock.sync

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.SecureRandom

/**
 * Post Clock's copy of the person's clock, kept in step with Mailflare's ClockStore.
 *
 * Edits show at once (and reach the alarm engine at once), then are saved the way the Clock page saves: only the
 * part that changed, with the revision it was based on. If another device saved first (409) the newest clock is taken
 * and the same change applied to it again, so nothing is lost. Offline, edits and Stop/Snooze wait and go out when the
 * phone is back online (ClockWorker).
 *
 * Without a Mailflare sign-in Post Clock is a clock on this phone alone: the same screens and the same alarm engine,
 * with the clock kept only here. Signing in later adds it to Mailflare's clock.
 */
object ClockRepo {
    private const val TAG = "PostClock"

    enum class Status { IDLE, SYNCING, OFFLINE, SIGNED_OUT }

    private val _snapshot = MutableStateFlow<Snapshot?>(null)
    val snapshot: StateFlow<Snapshot?> = _snapshot
    private val _status = MutableStateFlow(Status.IDLE)
    val status: StateFlow<Status> = _status

    lateinit var app: Context
        private set
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()

    private class Edit(val section: Section, val change: (ClockState) -> ClockState?)
    private val edits = mutableListOf<Edit>()

    /** For the screenshots: no Worker, no engine. */
    @Volatile var offlineDemo = false

    /** Where the copy kept on the phone lives (and the edits and actions still to send). */
    private val cacheFile get() = File(app.filesDir, "post-clock.json")
    private val pendingFile get() = File(app.filesDir, "post-clock-pending.json")

    fun init(context: Context) {
        if (::app.isInitialized) return
        app = context.applicationContext
        runCatching { ClockJson.fromCache(JSONObject(cacheFile.readText())) }.getOrNull()?.let { _snapshot.value = it }
        if (!ClockSession.signedIn(app)) {
            _status.value = Status.SIGNED_OUT
            if (_snapshot.value == null) _snapshot.value = Snapshot(ClockState(tz = java.util.TimeZone.getDefault().id))
        }
    }

    /** True when the clock lives on this phone only (not signed in to Mailflare). */
    val local: Boolean get() = !offlineDemo && ::app.isInitialized && !ClockSession.signedIn(app)

    /** For the tests: start again with [context]'s app. */
    @androidx.annotation.VisibleForTesting
    fun resetForTests(context: Context) {
        app = context.applicationContext
        synchronized(edits) { edits.clear() }
        offlineDemo = false
        _snapshot.value = null
        _status.value = if (ClockSession.signedIn(app)) Status.IDLE else Status.SIGNED_OUT
        if (!ClockSession.signedIn(app)) _snapshot.value = Snapshot(ClockState(tz = java.util.TimeZone.getDefault().id))
    }

    /** Puts a clock in place without the Worker (screenshots and tests). */
    fun setForDemo(snap: Snapshot) { offlineDemo = true; _snapshot.value = snap; _status.value = Status.IDLE }

    private fun api(): ClockApi? {
        val token = ClockSession.token(app) ?: return null
        return ClockApi(ClockSession.host(app), token)
    }

    private fun adopt(snap: Snapshot, mirror: Boolean = true) {
        _snapshot.value = snap
        runCatching { cacheFile.writeText(ClockJson.toJson(snap).toString()) }
        if (mirror && !offlineDemo) ClockMirror.apply(app, snap)
    }

    /** Mailflare ended the session: the clock carries on, on this phone only, until the person signs in again. */
    private fun signedOut() {
        ClockSession.forget(app)
        ClockSession.chooseLocal(app)
        ClockSession.setExpired(app, true)
        synchronized(edits) { edits.clear() }
        _status.value = Status.SIGNED_OUT
        ClockNotify.signInAgain(app)
    }

    /** Asks the Worker for the clock (sending anything still waiting first). True when it worked. */
    suspend fun refresh(): Boolean {
        if (offlineDemo) return true
        if (local) { _status.value = Status.SIGNED_OUT; return true }
        val api = api() ?: run { _status.value = Status.SIGNED_OUT; return false }
        return lock.withLock {
            _status.value = Status.SYNCING
            try {
                sendPendingLocked(api)
                adopt(api.get())
                _status.value = Status.IDLE
                true
            } catch (e: SignedOutException) { signedOut(); false }
            catch (e: IOException) { Log.i(TAG, "refresh: ${e.message}"); _status.value = Status.OFFLINE; false }
        }
    }

    fun refreshSoon() { scope.launch { refresh() } }

    /**
     * Changes one part of the clock: shown and handed to the alarm engine straight away, then saved. [change] returns
     * the new clock, or null for no change; it runs again on a newer clock if another device saved first.
     */
    fun edit(section: Section, change: (ClockState) -> ClockState?) {
        val cur = _snapshot.value ?: Snapshot(ClockState())
        val next = change(cur.state) ?: return
        if (local || offlineDemo) { adopt(cur.copy(state = next)); return }
        synchronized(edits) { edits += Edit(section, change) }
        adopt(cur.copy(state = next))
        savePending()
        scope.launch { lock.withLock { api()?.let { runCatching { sendPendingLocked(it) }.onFailure { e -> if (e is SignedOutException) signedOut() else _status.value = Status.OFFLINE } } } }
    }

    /** Sends the edits waiting, newest clock first if another device saved in between. Holds [lock]. */
    private fun sendPendingLocked(api: ClockApi) {
        sendPendingActionsLocked(api)
        var tries = 0
        while (true) {
            val batch = synchronized(edits) { edits.toList() }
            if (batch.isEmpty()) {
                // Edits made before Post Clock was closed: the parts as they were then.
                val stored = runCatching { JSONObject(pendingFile.readText()).optJSONObject("sections") }.getOrNull()
                if (stored != null && stored.length() > 0) {
                    val base = _snapshot.value?.state?.rev ?: 0
                    val a = api.put(stored, base)
                    a.snapshot?.let { adopt(it) }
                    if (a.status == 409 && tries++ < 1) { api.put(stored, a.snapshot?.state?.rev ?: base).snapshot?.let { adopt(it) } }
                    writePending(null)
                }
                return
            }
            val cur = _snapshot.value ?: return
            val sections = JSONObject()
            batch.map { it.section }.distinct().forEach { sections.put(it.key, ClockJson.section(cur.state, it)) }
            val a = api.put(sections, cur.state.rev)
            val server = a.snapshot ?: throw IOException("Clock sent no clock")
            synchronized(edits) { edits.removeAll(batch) }
            if (a.status == 409) {
                if (tries++ >= 3) { adopt(server); savePending(); return }
                // Another device saved first: take its clock and make the same changes to it.
                var s = server.state
                for (e in batch) e.change(s)?.let { s = it }
                synchronized(edits) { edits.addAll(0, batch) }
                adopt(server.copy(state = s.copy(rev = server.state.rev)))
                continue
            }
            // Edits made while this one was on its way are applied again on top of the saved clock.
            var s = server.state
            synchronized(edits) { edits.toList() }.forEach { e -> e.change(s)?.let { s = it } }
            adopt(server.copy(state = s.copy(rev = server.state.rev)))
            savePending()
            if (synchronized(edits) { edits.isEmpty() }) return
        }
    }

    // ----- Stop, Snooze and the other one-tap actions -----

    private fun pendingActions(): JSONArray = runCatching { JSONObject(pendingFile.readText()).optJSONArray("actions") }.getOrNull() ?: JSONArray()

    private fun sendPendingActionsLocked(api: ClockApi) {
        val list = pendingActions()
        if (list.length() == 0) return
        for (i in 0 until list.length()) {
            val a = list.optJSONObject(i) ?: continue
            // A Stop or Snooze that couldn't go out for over an hour is no longer what anyone means.
            if (System.currentTimeMillis() - a.optLong("_at") > 3600_000) continue
            val body = JSONObject(a.toString()).apply { remove("_at") }
            api.action(body)?.let { adopt(it) }
        }
        writeActions(JSONArray())
    }

    /**
     * Stop, snooze, toggle, delete, timer, timer-cancel: shown at once and sent; kept for later when offline.
     * [optimistic] is the clock as it will be.
     */
    fun action(body: JSONObject, optimistic: ((ClockState) -> ClockState)? = null) {
        optimistic?.let { f -> _snapshot.value?.let { adopt(it.copy(state = f(it.state))) } }
        if (offlineDemo || local) return
        val list = pendingActions().put(JSONObject(body.toString()).put("_at", System.currentTimeMillis()))
        writeActions(list)
        scope.launch {
            lock.withLock {
                val api = api() ?: return@withLock
                try { sendPendingActionsLocked(api); _status.value = Status.IDLE }
                catch (e: SignedOutException) { signedOut() }
                catch (e: IOException) { _status.value = Status.OFFLINE; ClockWorker.soon(app) }
            }
        }
    }

    fun stop(key: String) = action(JSONObject().put("do", "stop").put("id", key)) { s ->
        s.copy(ringing = s.ringing.filterNot { it.key == key }, timer = if (key == "timer") s.timer.copy(state = "idle", endsAt = null, remaining = null) else s.timer)
    }
    fun snooze(key: String) = action(JSONObject().put("do", "snooze").put("id", key)) { s -> s.copy(ringing = s.ringing.filterNot { it.key == key }) }

    private fun savePending() {
        val cur = _snapshot.value ?: return
        val sections = JSONObject()
        synchronized(edits) { edits.map { it.section }.distinct() }.forEach { sections.put(it.key, ClockJson.section(cur.state, it)) }
        writePending(sections)
    }

    @Synchronized private fun writePending(sections: JSONObject?) {
        val o = runCatching { JSONObject(pendingFile.readText()) }.getOrDefault(JSONObject())
        if (sections == null || sections.length() == 0) o.remove("sections") else o.put("sections", sections)
        runCatching { pendingFile.writeText(o.toString()) }
        if (o.has("sections") || (o.optJSONArray("actions")?.length() ?: 0) > 0) ClockWorker.soon(app)
    }

    @Synchronized private fun writeActions(list: JSONArray) {
        val o = runCatching { JSONObject(pendingFile.readText()) }.getOrDefault(JSONObject())
        if (list.length() == 0) o.remove("actions") else o.put("actions", list)
        runCatching { pendingFile.writeText(o.toString()) }
    }

    fun hasPending(): Boolean = runCatching { JSONObject(pendingFile.readText()).length() > 0 }.getOrDefault(false) || synchronized(edits) { edits.isNotEmpty() }

    /** Signing out: the session ends; the clock stays on this phone (and in Mailflare), just no longer synced. */
    fun signOut() {
        val host = ClockSession.host(app)
        val token = ClockSession.token(app)
        scope.launch {
            ClockPush.remove(app)
            if (token != null) MailflareSignIn.signOut(host, token)
        }
        ClockSession.forget(app)
        ClockSession.chooseLocal(app)
        synchronized(edits) { edits.clear() }
        runCatching { pendingFile.delete() }
        _status.value = Status.SIGNED_OUT
    }

    /**
     * Just signed in: Mailflare's clock becomes the phone's, keeping what was made on the phone alone — its alarms and
     * cities are added, and its Bedtime if Mailflare has none.
     */
    suspend fun signedIn(): Boolean {
        val before = _snapshot.value?.state
        ClockSession.setExpired(app, false)
        val api = api() ?: return false
        return lock.withLock {
            _status.value = Status.SYNCING
            try {
                val cloud = api.get()
                val merged = before?.let { merge(cloud.state, it) }
                if (merged != null) {
                    val sections = JSONObject()
                    merged.second.forEach { sections.put(it.key, ClockJson.section(merged.first, it)) }
                    val a = api.put(sections, cloud.state.rev)
                    adopt(a.snapshot ?: cloud)
                } else adopt(cloud)
                _status.value = Status.IDLE
                true
            } catch (e: SignedOutException) { signedOut(); false }
            catch (e: IOException) { _status.value = Status.OFFLINE; false }
        }
    }

    /** Mailflare's clock with what was made on the phone alone added; null when there is nothing to add. */
    internal fun merge(cloud: ClockState, phone: ClockState): Pair<ClockState, List<Section>>? {
        val parts = mutableListOf<Section>()
        fun same(a: CAlarm, b: CAlarm) = a.id == b.id || (a.h == b.h && a.m == b.m && a.repeat.sorted() == b.repeat.sorted() && a.label == b.label)
        val newAlarms = phone.alarms.filter { p -> cloud.alarms.none { same(it, p) } }
        val newCities = phone.cities.filter { p -> cloud.cities.none { it.tz == p.tz && it.name == p.name } }
        var s = cloud
        if (newAlarms.isNotEmpty()) { s = s.copy(alarms = s.alarms + newAlarms); parts += Section.ALARMS }
        if (newCities.isNotEmpty()) { s = s.copy(cities = s.cities + newCities); parts += Section.CITIES }
        if (phone.bedtime.setup && !cloud.bedtime.setup) { s = s.copy(bedtime = phone.bedtime.copy(history = cloud.bedtime.history)); parts += Section.BEDTIME }
        return if (parts.isEmpty()) null else s to parts
    }

    /** Ids like the Clock page makes (24 hex digits). */
    fun newId(): String = ByteArray(12).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
}
