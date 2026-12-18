package com.williamsfyi.clock.sync

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit

/**
 * Keeps the clock fresh without the app open: every 15 minutes, and as soon as the phone is online when an edit or a
 * Stop is waiting. Firebase wake-ups do the rest at once.
 */
class ClockWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        ClockRepo.init(applicationContext)
        if (!ClockSession.signedIn(applicationContext)) return Result.success() // on this phone only: nothing to sync
        runCatching { ClockPush.ensure(applicationContext) }
        val ok = ClockRepo.refresh()
        return if (ok || !ClockRepo.hasPending()) Result.success() else Result.retry()
    }

    companion object {
        private val online = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

        fun start(c: Context) {
            WorkManager.getInstance(c).enqueueUniquePeriodicWork("post-clock-sync", ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<ClockWorker>(15, TimeUnit.MINUTES).setConstraints(online).build())
        }

        fun soon(c: Context) {
            runCatching {
                WorkManager.getInstance(c).enqueueUniqueWork("post-clock-now", ExistingWorkPolicy.REPLACE,
                    OneTimeWorkRequestBuilder<ClockWorker>().setConstraints(online).setInitialDelay(5, TimeUnit.SECONDS).build())
            }
        }
    }
}

/** After a restart or an update: the clock is checked again (Clock's engine reschedules its own alarms). */
class ClockBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val c = context.applicationContext
        ClockRepo.init(c)
        ClockRepo.snapshot.value?.let { ClockNotify.scheduleReminder(c, it) }
        if (!ClockSession.signedIn(c)) return
        ClockWorker.start(c)
        ClockWorker.soon(c)
    }
}

/** Starts Post Clock's sync when the app starts. */
object PostClock {
    @JvmStatic
    fun start(c: Context) {
        ClockRepo.init(c)
        if (ClockSession.signedIn(c)) ClockWorker.start(c)
    }
}
