package com.williamsfyi.clock

import androidx.test.core.app.ApplicationProvider
import com.williamsfyi.clock.sync.CAlarm
import com.williamsfyi.clock.sync.ClockApi
import com.williamsfyi.clock.sync.ClockJson
import com.williamsfyi.clock.sync.ClockRepo
import com.williamsfyi.clock.sync.ClockSession
import com.williamsfyi.clock.sync.ClockTime
import com.williamsfyi.clock.sync.Section
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.ZoneId
import java.time.ZonedDateTime

/** Post Clock's side of the sync: the clock's JSON, the Worker's time arithmetic, and saving like the Clock page. */
@RunWith(RobolectricTestRunner::class)
class SyncTest {
    private val sample = """
        {"state":{"v":1,"rev":7,"tz":"America/Chicago","user":"chris@example.com",
          "cities":[{"id":"c1","tz":"Europe/London","name":"London"}],
          "alarms":[{"id":"aaaaaaaaaaaaaaaaaaaaaaaa","h":6,"m":30,"label":"Gym","repeat":[1,3,5],"sound":"Radar","snooze":true,"enabled":true,"lastFired":1,"snoozeUntil":null}],
          "timer":{"duration":600,"sound":"Radiance","state":"running","endsAt":2000000,"remaining":null,"firedAt":null},
          "stopwatch":{"running":false,"startedAt":null,"elapsed":61234,"laps":[30000,31234]},
          "bedtime":{"setup":true,"enabled":true,"bed":{"h":22,"m":30},"wake":{"h":6,"m":30},"days":[1,2,3,4,5],"reminder":30,"sound":"Early Riser","volume":0.7,
            "history":[{"bed":0,"wake":28800000}],"lastWake":null,"lastRemind":null,"snoozeUntil":null},
          "ringing":[{"key":"alarm:aaaaaaaaaaaaaaaaaaaaaaaa","kind":"alarm","label":"Gym","at":5,"snooze":true,"sound":"Radar","title":"Gym","body":"6:30 AM · Alarm"}]},
         "upcoming":[{"key":"timer","kind":"timer","at":2000000,"label":"Timer","snoozed":false}],"offsets":{"America/Chicago":-360,"Europe/London":0},"now":1000000}
    """.trimIndent()

    @Test fun parsesTheWorkersClock() {
        val snap = ClockJson.snapshot(JSONObject(sample), receivedAt = 400_000)!!
        val s = snap.state
        assertEquals(7, s.rev)
        assertEquals("Gym", s.alarms[0].label)
        assertEquals(listOf(1, 3, 5), s.alarms[0].repeat)
        assertEquals(2000000L, s.timer.endsAt)
        assertEquals(listOf(30000L, 31234L), s.stopwatch.laps)
        assertEquals(480, s.bedtime.sleepMinutes)
        assertEquals(480, s.bedtime.history[0].minutes)
        assertEquals("alarm:aaaaaaaaaaaaaaaaaaaaaaaa", s.ringing[0].key)
        assertEquals(600_000L, snap.skew)
        assertEquals(-360, snap.offsets["America/Chicago"])
    }

    @Test fun keepsTheWholeClockOnThePhone() {
        val snap = ClockJson.snapshot(JSONObject(sample), receivedAt = 400_000)!!
        val back = ClockJson.fromCache(ClockJson.toJson(snap))!!
        assertEquals(snap.state, back.state)
        assertEquals(snap.skew, back.skew)
        // The parts sent to the Worker are the ones the Clock page sends.
        val alarms = ClockJson.section(snap.state, Section.ALARMS) as org.json.JSONArray
        assertEquals(setOf("id", "h", "m", "label", "repeat", "sound", "snooze", "enabled"), alarms.getJSONObject(0).keys().asSequence().toSet())
    }

    @Test fun nextAlarmLikeTheWorker() {
        val tz = "America/Chicago"
        val zone = ZoneId.of(tz)
        val mon0800 = ZonedDateTime.of(2026, 12, 14, 8, 0, 0, 0, zone).toInstant().toEpochMilli() // a Monday
        val next = ClockTime.nextAt(6, 30, listOf(1, 3, 5), tz, mon0800)!!
        assertEquals(ZonedDateTime.of(2026, 12, 16, 6, 30, 0, 0, zone).toInstant().toEpochMilli(), next) // Wednesday
        val once = ClockTime.nextAt(9, 0, emptyList(), tz, mon0800)!!
        assertEquals(ZonedDateTime.of(2026, 12, 14, 9, 0, 0, 0, zone).toInstant().toEpochMilli(), once)
        // The night DST ends: 1:30 comes twice; the later one, like the Worker.
        val before = ZonedDateTime.of(2026, 11, 1, 0, 0, 0, 0, zone).toInstant().toEpochMilli()
        val dst = ClockTime.nextAt(1, 30, emptyList(), tz, before)!!
        assertEquals(ZonedDateTime.ofLocal(java.time.LocalDateTime.of(2026, 11, 1, 1, 30), zone, null).withLaterOffsetAtOverlap().toInstant().toEpochMilli(), dst)
    }

    @Test fun anEditMadeWhileAnotherDeviceSavedIsAppliedAgain() {
        val server = MockWebServer()
        server.start()
        try {
            ClockApi.base = { server.url("").toString().trimEnd('/') }
            val app = ApplicationProvider.getApplicationContext<android.content.Context>()
            ClockSession.save(app, "example.com", "chris@example.com", "session")
            ClockRepo.resetForTests(app)
            // The phone has rev 7; the web added an alarm (rev 8) before the phone saved.
            val web = JSONObject(sample).apply {
                getJSONObject("state").put("rev", 8).getJSONArray("alarms").put(JSONObject().put("id", "bbbbbbbbbbbbbbbbbbbbbbbb").put("h", 7).put("m", 0).put("label", "Web").put("repeat", org.json.JSONArray()).put("snooze", true).put("enabled", true))
            }
            server.enqueue(MockResponse().setBody(sample))                 // GET
            server.enqueue(MockResponse().setResponseCode(409).setBody(web.toString())) // PUT based on rev 7
            server.enqueue(MockResponse().setBody(web.apply { getJSONObject("state").put("rev", 9) }.toString())) // PUT again
            runBlocking { ClockRepo.refresh() }
            assertEquals(7, ClockRepo.snapshot.value!!.state.rev)
            ClockRepo.edit(Section.ALARMS) { s -> s.copy(alarms = s.alarms.map { it.copy(enabled = false) }) }
            Thread.sleep(1500)
            server.takeRequest() // GET
            server.takeRequest() // first PUT
            val again = JSONObject(server.takeRequest().body.readUtf8())
            assertEquals(8, again.getInt("baseRev"))
            val sent = again.getJSONObject("state").getJSONArray("alarms")
            assertEquals(2, sent.length()) // the web's alarm is kept…
            assertTrue((0 until 2).all { !sent.getJSONObject(it).getBoolean("enabled") }) // …and the change applied to both
            assertNotNull(ClockRepo.snapshot.value)
        } finally { server.shutdown() }
    }

    /** 1.0.0 built the phone's alarms off the main thread, which Clock's engine refuses: none ever rang. */
    @Test fun aClockOnThisPhoneOnlyRingsThroughClocksEngine() {
        val app = ApplicationProvider.getApplicationContext<android.content.Context>()
        ClockSession.forget(app)
        ClockRepo.resetForTests(app)
        assertTrue(ClockRepo.local)
        ClockRepo.edit(Section.ALARMS) { s -> s.copy(alarms = s.alarms + CAlarm("cccccccccccccccccccccccc", 6, 30, "Gym", listOf(1, 3, 5))) }
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        val alarms = com.best.deskclock.provider.Alarm.getAlarms(app.contentResolver, null)
        assertEquals(1, alarms.size)
        assertEquals(6, alarms[0].hour); assertEquals(30, alarms[0].minutes); assertEquals("Gym", alarms[0].label)
        assertTrue(alarms[0].enabled)
        assertTrue(com.best.deskclock.provider.AlarmInstance.getInstancesByAlarmId(app.contentResolver, alarms[0].id).isNotEmpty())
        // Turned off here: no instance left to ring.
        ClockRepo.edit(Section.ALARMS) { s -> s.copy(alarms = s.alarms.map { it.copy(enabled = false) }) }
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        assertTrue(com.best.deskclock.provider.AlarmInstance.getInstancesByAlarmId(app.contentResolver, alarms[0].id).isEmpty())
    }

    @Test fun signingInKeepsWhatWasMadeOnThePhone() {
        val cloud = ClockJson.snapshot(JSONObject(sample))!!.state
        val phone = com.williamsfyi.clock.sync.ClockState(
            alarms = listOf(CAlarm("dddddddddddddddddddddddd", 7, 0, "Phone"), cloud.alarms[0].copy(id = "eeeeeeeeeeeeeeeeeeeeeeee")),
            cities = listOf(com.williamsfyi.clock.sync.CCity("x", "Asia/Tokyo", "Tokyo")),
        )
        val (merged, parts) = ClockRepo.merge(cloud, phone)!!
        assertEquals(listOf("aaaaaaaaaaaaaaaaaaaaaaaa", "dddddddddddddddddddddddd"), merged.alarms.map { it.id }) // the same Gym alarm isn't doubled
        assertEquals(listOf("London", "Tokyo"), merged.cities.map { it.name })
        assertEquals(listOf(Section.ALARMS, Section.CITIES), parts)
        assertEquals(null, ClockRepo.merge(cloud, cloud))
    }

    @Test fun alarmsLookTheSameEverywhere() {
        val a = CAlarm("x", 7, 5, repeat = listOf(1, 2, 3, 4, 5))
        assertEquals("Weekdays", com.williamsfyi.clock.ui.Fmt.repeat(a.repeat))
        assertEquals("Every day", com.williamsfyi.clock.ui.Fmt.repeat((0..6).toList()))
        assertEquals("7 hr 30 min", com.williamsfyi.clock.ui.Fmt.sleep(450))
        assertEquals("01:02.34", com.williamsfyi.clock.ui.Fmt.lap(62_345))
    }
}
