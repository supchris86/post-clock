package com.williamsfyi.clock.sync

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.best.deskclock.R
import com.williamsfyi.clock.ui.ClockActivity

/** Post Clock's own notifications: Bedtime's reminder, and "sign in again" when Mailflare ends the session. */
object ClockNotify {
    private const val CH_BEDTIME = "post_clock_bedtime"
    private const val CH_ACCOUNT = "post_clock_account"
    private const val ID_BEDTIME = 0x5c01
    private const val ID_SIGN_IN = 0x5c02

    private fun channels(c: Context) {
        val nm = c.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH_BEDTIME, c.getString(R.string.post_bedtime_reminders), NotificationManager.IMPORTANCE_HIGH))
        nm.createNotificationChannel(NotificationChannel(CH_ACCOUNT, c.getString(R.string.post_account_channel), NotificationManager.IMPORTANCE_DEFAULT))
    }

    private fun allowed(c: Context) = ContextCompat.checkSelfPermission(c, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun open(c: Context, tab: String) = PendingIntent.getActivity(c, tab.hashCode(),
        Intent(c, ClockActivity::class.java).putExtra(ClockActivity.EXTRA_TAB, tab).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    fun signInAgain(c: Context) {
        if (!allowed(c)) return
        channels(c)
        val n = NotificationCompat.Builder(c, CH_ACCOUNT)
            .setSmallIcon(R.drawable.ic_notifications)
            .setContentTitle(c.getString(R.string.post_signed_out_title))
            .setContentText(c.getString(R.string.post_signed_out_text))
            .setStyle(NotificationCompat.BigTextStyle().bigText(c.getString(R.string.post_signed_out_text)))
            .setContentIntent(open(c, "alarm")).setAutoCancel(true).build()
        runCatching { NotificationManagerCompat.from(c).notify(ID_SIGN_IN, n) }
    }

    fun clearSignIn(c: Context) = NotificationManagerCompat.from(c).cancel(ID_SIGN_IN)

    // ----- Bedtime's reminder (on the phone, so it comes offline too) -----

    private fun reminderIntent(c: Context) = PendingIntent.getBroadcast(c, ID_BEDTIME,
        Intent(c, BedtimeReminderReceiver::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    fun scheduleReminder(c: Context, snap: Snapshot) {
        val am = c.getSystemService(AlarmManager::class.java)
        val at = ClockTime.nextReminder(snap.state.bedtime, snap.state.tz, snap.now())
        val pi = reminderIntent(c)
        if (at == null) { am.cancel(pi); return }
        val local = snap.local(at)
        c.getSharedPreferences("post_clock_mirror", Context.MODE_PRIVATE).edit().putLong("reminderAt", local).apply()
        if (android.os.Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, local, pi)
        else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, local, pi)
    }

    fun showReminder(c: Context) {
        ClockRepo.init(c)
        val snap = ClockRepo.snapshot.value ?: return
        val b = snap.state.bedtime
        if (!b.setup || !b.enabled || !allowed(c)) return
        channels(c)
        val hours = Math.round(b.sleepMinutes / 6.0) / 10.0
        val text = if (b.reminder > 0) c.getString(R.string.post_bedtime_reminder_in, b.reminder, hours.toString().removeSuffix(".0"))
        else c.getString(R.string.post_bedtime_reminder_now, hours.toString().removeSuffix(".0"))
        val n = NotificationCompat.Builder(c, CH_BEDTIME)
            .setSmallIcon(R.drawable.ic_bedtime)
            .setContentTitle(c.getString(R.string.post_tab_bedtime))
            .setContentText(text)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setContentIntent(open(c, "bedtime")).setAutoCancel(true).build()
        runCatching { NotificationManagerCompat.from(c).notify(ID_BEDTIME, n) }
        scheduleReminder(c, snap.copy())
    }
}

class BedtimeReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        ClockNotify.showReminder(context.applicationContext)
    }
}
