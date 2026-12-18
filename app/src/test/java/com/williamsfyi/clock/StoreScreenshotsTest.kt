package com.williamsfyi.clock

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import com.williamsfyi.clock.sync.CAlarm
import com.williamsfyi.clock.sync.CBedtime
import com.williamsfyi.clock.sync.CCity
import com.williamsfyi.clock.sync.CNight
import com.williamsfyi.clock.sync.CStopwatch
import com.williamsfyi.clock.sync.CTimer
import com.williamsfyi.clock.sync.ClockRepo
import com.williamsfyi.clock.sync.ClockState
import com.williamsfyi.clock.sync.HM
import com.williamsfyi.clock.sync.Snapshot
import com.williamsfyi.clock.ui.HomeScreen
import com.williamsfyi.clock.ui.PostClockTheme
import com.williamsfyi.clock.ui.SignInScreen
import com.williamsfyi.clock.ui.Tab
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Post Clock's screens with a sample clock, drawn for the Play Store listing (build/store-screenshots, 1080×2400). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w360dp-h800dp-xxhdpi")
class StoreScreenshotsTest {
    @get:org.junit.Rule val compose = createComposeRule()

    private fun sample(): Snapshot {
        val now = System.currentTimeMillis()
        val day = 86_400_000L
        val nights = (1..7).map { k -> val wake = now - k * day; CNight(wake - (7 * 60 + listOf(10, 45, 20, 55, 0, 35, 25)[k - 1]) * 60_000L, wake) }.reversed()
        return Snapshot(ClockState(
            rev = 42, tz = java.util.TimeZone.getDefault().id,
            cities = listOf(CCity("c1", "America/Los_Angeles", "Los Angeles"), CCity("c2", "America/New_York", "New York"), CCity("c3", "Europe/London", "London"),
                CCity("c4", "Europe/Paris", "Paris"), CCity("c5", "Asia/Tokyo", "Tokyo"), CCity("c6", "Australia/Sydney", "Sydney")),
            alarms = listOf(
                CAlarm("a1", 6, 15, "Gym", listOf(1, 3, 5)), CAlarm("a2", 6, 45, "Wake up", listOf(1, 2, 3, 4, 5)),
                CAlarm("a3", 8, 30, "Weekend", listOf(0, 6)), CAlarm("a4", 15, 20, "School pickup", listOf(1, 2, 3, 4, 5), enabled = false),
                CAlarm("a5", 21, 0, "Take out the bins", listOf(2), snooze = false),
            ),
            timer = CTimer(duration = 25 * 60, state = "running", endsAt = now + 17 * 60_000 + 42_000),
            stopwatch = CStopwatch(running = false, elapsed = 3 * 60_000 + 25_670, laps = listOf(51_230, 49_870, 53_410)),
            bedtime = CBedtime(setup = true, enabled = true, bed = HM(22, 45), wake = HM(6, 30), days = listOf(1, 2, 3, 4, 5), reminder = 30, history = nights),
        ))
    }

    private fun shoot(name: String, dark: Boolean = false, tab: Tab? = null) {
        // On a real phone Post Clock asks for notifications at sign-in.
        org.robolectric.Shadows.shadowOf(androidx.test.core.app.ApplicationProvider.getApplicationContext<android.app.Application>())
            .grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        ClockRepo.setForDemo(sample())
        compose.mainClock.autoAdvance = false
        compose.setContent {
            PostClockTheme(dark = dark) {
                if (tab == null) SignInScreen() else HomeScreen(mutableStateOf(tab), onSettings = {})
            }
        }
        compose.mainClock.advanceTimeBy(1200)
        compose.onRoot().captureRoboImage("build/store-screenshots/$name.png")
    }

    @Test fun alarms() = shoot("1-alarms", tab = Tab.ALARM)
    @Test fun world() = shoot("2-world-clock", tab = Tab.WORLD)
    @Test fun bedtime() = shoot("3-bedtime", tab = Tab.BEDTIME)
    @Test fun stopwatch() = shoot("4-stopwatch-dark", dark = true, tab = Tab.STOPWATCH)
    @Test fun timer() = shoot("5-timer", tab = Tab.TIMER)
    @Test fun signIn() = shoot("6-sign-in", dark = true)
}
