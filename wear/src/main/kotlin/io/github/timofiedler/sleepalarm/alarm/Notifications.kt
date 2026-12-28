package io.github.timofiedler.sleepalarm.alarm

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import io.github.timofiedler.sleepalarm.R
import io.github.timofiedler.sleepalarm.ui.MainActivity
import io.github.timofiedler.sleepalarm.ui.RingActivity

object Notifications {
    const val RING_ID = 1
    const val NIGHT_ID = 2
    private const val RING_CHANNEL = "alarm"
    private const val NIGHT_CHANNEL = "night"

    fun createChannels(c: Context) {
        val ring = NotificationChannel(RING_CHANNEL, c.getString(R.string.channel_ring), NotificationManager.IMPORTANCE_HIGH)
        // Ton und Vibration macht der RingService. Der Kanal muss trotzdem vibrieren dürfen,
        // sonst gilt die Meldung unter Wear OS als still und der Weckbildschirm öffnet sich nicht.
        ring.setSound(null, null)
        ring.enableVibration(true)
        ring.vibrationPattern = longArrayOf(0, 200)
        ring.lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        val night = NotificationChannel(NIGHT_CHANNEL, c.getString(R.string.channel_night), NotificationManager.IMPORTANCE_LOW)
        c.getSystemService(NotificationManager::class.java).createNotificationChannels(listOf(ring, night))
    }

    fun night(c: Context): Notification = NotificationCompat.Builder(c, NIGHT_CHANNEL)
        .setSmallIcon(R.drawable.ic_alarm)
        .setContentTitle(c.getString(R.string.night_running))
        .setOngoing(true)
        .setContentIntent(PendingIntent.getActivity(c, 4, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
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
            .setSmallIcon(R.drawable.ic_alarm)
            .setContentTitle(c.getString(R.string.wake_up))
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setContentIntent(open)
            .setFullScreenIntent(open, true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(0, c.getString(R.string.snooze), action(RingService.ACTION_SNOOZE, 2))
            .addAction(0, c.getString(R.string.stop), action(RingService.ACTION_DISMISS, 3))
            .build()
    }
}
