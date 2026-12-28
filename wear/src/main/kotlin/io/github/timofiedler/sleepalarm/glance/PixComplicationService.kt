package io.github.timofiedler.sleepalarm.glance

import android.app.PendingIntent
import android.content.Intent
import android.graphics.drawable.Icon
import androidx.wear.watchface.complications.data.ComplicationData
import androidx.wear.watchface.complications.data.ComplicationText
import androidx.wear.watchface.complications.data.ComplicationType
import androidx.wear.watchface.complications.data.LongTextComplicationData
import androidx.wear.watchface.complications.data.MonochromaticImage
import androidx.wear.watchface.complications.data.MonochromaticImageComplicationData
import androidx.wear.watchface.complications.data.PlainComplicationText
import androidx.wear.watchface.complications.data.ShortTextComplicationData
import androidx.wear.watchface.complications.datasource.ComplicationDataSourceService
import androidx.wear.watchface.complications.datasource.ComplicationRequest
import io.github.timofiedler.sleepalarm.R
import io.github.timofiedler.sleepalarm.alarm.AlarmEngine
import io.github.timofiedler.sleepalarm.ui.MainActivity
import io.github.timofiedler.sleepalarm.ui.formatTime
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Kurzer Wochentag, wenn die Weckzeit mehr als einen Tag entfernt ist; sonst sähe sie nach morgen aus. */
fun farDay(at: Long, now: Long): String? =
    if (at - now > 24 * 3_600_000L) Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("EEE", Locale.GERMAN)).removeSuffix(".") else null

/** Nächste Weckzeit auf dem Zifferblatt. */
class PixComplicationService : ComplicationDataSourceService() {
    override fun onComplicationRequest(request: ComplicationRequest, listener: ComplicationRequestListener) {
        val s = AlarmEngine.preview(this)
        listener.onComplicationData((s.snooze ?: s.deadline).let { data(request.complicationType, it?.let(::formatTime), it?.let { t -> farDay(t, System.currentTimeMillis()) }) })
    }

    override fun getPreviewData(type: ComplicationType): ComplicationData? = data(type, "06:30", null)

    private fun data(type: ComplicationType, time: String?, day: String?): ComplicationData? {
        val description = text(if (time == null) "Kein Wecker" else listOfNotNull("Wecker", day, time).joinToString(" "))
        val icon = MonochromaticImage.Builder(Icon.createWithResource(this, R.drawable.ic_pix)).build()
        val tap = PendingIntent.getActivity(this, 6, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        return when (type) {
            ComplicationType.SHORT_TEXT -> ShortTextComplicationData.Builder(text(time ?: "aus"), description)
                .setMonochromaticImage(icon).setTitle(day?.let(::text)).setTapAction(tap).build()
            ComplicationType.LONG_TEXT -> LongTextComplicationData.Builder(text(if (time == null) "Kein Wecker" else listOfNotNull("Weckt", day, "bis", time).joinToString(" ")), description)
                .setMonochromaticImage(icon).setTapAction(tap).build()
            ComplicationType.MONOCHROMATIC_IMAGE -> MonochromaticImageComplicationData.Builder(icon, description).setTapAction(tap).build()
            else -> null
        }
    }

    private fun text(s: String): ComplicationText = PlainComplicationText.Builder(s).build()
}
