package io.github.timofiedler.sleepalarm.alarm

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import io.github.timofiedler.sleepalarm.R
import io.github.timofiedler.sleepalarm.log
import io.github.timofiedler.sleepalarm.ui.MainActivity
import io.github.timofiedler.sleepalarm.ui.RingActivity
import io.github.timofiedler.sleepalarm.ui.formatTime

object Notifications {
    const val RING_ID = 1
    const val NIGHT_ID = 2
    private const val RING_CHANNEL = "alarm"
    private const val NIGHT_CHANNEL = "night"
    private const val BEDTIME_ID = 3
    private const val BEDTIME_CHANNEL = "bedtime"

    fun createChannels(c: Context) {
        val ring = NotificationChannel(RING_CHANNEL, c.getString(R.string.channel_ring), NotificationManager.IMPORTANCE_HIGH)
        // Ton und Vibration macht der RingService. Der Kanal muss trotzdem vibrieren dürfen,
        // sonst gilt die Meldung unter Wear OS als still und der Weckbildschirm öffnet sich nicht.
        ring.setSound(null, null)
        ring.enableVibration(true)
        ring.vibrationPattern = longArrayOf(0, 200)
        ring.lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        val bedtime = NotificationChannel(BEDTIME_CHANNEL, c.getString(R.string.channel_bedtime), NotificationManager.IMPORTANCE_DEFAULT)
        bedtime.enableVibration(true)
        val night = NotificationChannel(NIGHT_CHANNEL, c.getString(R.string.channel_night), NotificationManager.IMPORTANCE_LOW)
        c.getSystemService(NotificationManager::class.java).createNotificationChannels(listOf(ring, night, bedtime))
    }

    @SuppressLint("MissingPermission") // Ohne Berechtigung verwirft Android die Meldung einfach.
    fun showBedtime(c: Context, deadline: Long?) {
        val goodNight = PendingIntent.getBroadcast(
            c, 5, Intent(c, AlarmReceiver::class.java).setAction(AlarmReceiver.ACTION_GOOD_NIGHT), PendingIntent.FLAG_IMMUTABLE,
        )
        val n = NotificationCompat.Builder(c, BEDTIME_CHANNEL)
            .setSmallIcon(R.drawable.ic_pix)
            .setContentTitle("Zeit fürs Bett")
            .setContentText(deadline?.let { "Pix weckt spätestens um ${formatTime(it)}" })
            .setContentIntent(openApp(c))
            .addAction(R.drawable.ic_bedtime, "Gute Nacht", goodNight)
            .setAutoCancel(true)
            .setTimeoutAfter(2 * 60 * 60_000)
            .build()
        c.getSystemService(NotificationManager::class.java).notify(BEDTIME_ID, n)
        log("BEDTIME_SHOWN")
    }

    fun cancelBedtime(c: Context) = c.getSystemService(NotificationManager::class.java).cancel(BEDTIME_ID)

    private fun openApp(c: Context): PendingIntent =
        PendingIntent.getActivity(c, 4, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)

    fun night(c: Context): Notification = NotificationCompat.Builder(c, NIGHT_CHANNEL)
        .setSmallIcon(R.drawable.ic_pix)
        .setContentTitle(c.getString(R.string.night_running))
        .setOngoing(true)
        .setContentIntent(openApp(c))
        .build()

    fun ringActivityIntent(c: Context): Intent = Intent(c, RingActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION)

    fun ringing(c: Context): Notification {
        val open = PendingIntent.getActivity(
            c, 1, ringActivityIntent(c), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        fun action(a: String, code: Int) = PendingIntent.getService(
            c, code, Intent(c, RingService::class.java).setAction(a), PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(c, RING_CHANNEL)
            .setSmallIcon(R.drawable.ic_pix)
            .setContentTitle(c.getString(R.string.wake_up))
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setContentIntent(open)
            .setFullScreenIntent(open, true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(R.drawable.ic_snooze, c.getString(R.string.snooze), action(RingService.ACTION_SNOOZE, 2))
            .addAction(R.drawable.ic_alarm_on, c.getString(R.string.stop), action(RingService.ACTION_DISMISS, 3))
            .build()
    }
}
