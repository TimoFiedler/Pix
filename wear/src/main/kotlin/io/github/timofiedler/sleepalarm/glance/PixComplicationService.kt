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

/** Nächste Weckzeit auf dem Zifferblatt. */
class PixComplicationService : ComplicationDataSourceService() {
    override fun onComplicationRequest(request: ComplicationRequest, listener: ComplicationRequestListener) {
        val s = AlarmEngine.preview(this)
        listener.onComplicationData(data(request.complicationType, (s.snooze ?: s.deadline)?.let(::formatTime)))
    }

    override fun getPreviewData(type: ComplicationType): ComplicationData? = data(type, "06:30")

    private fun data(type: ComplicationType, time: String?): ComplicationData? {
        val description = text(if (time == null) "Kein Wecker" else "Wecker $time")
        val icon = MonochromaticImage.Builder(Icon.createWithResource(this, R.drawable.ic_pix)).build()
        val tap = PendingIntent.getActivity(this, 6, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        return when (type) {
            ComplicationType.SHORT_TEXT -> ShortTextComplicationData.Builder(text(time ?: "aus"), description)
                .setMonochromaticImage(icon).setTapAction(tap).build()
            ComplicationType.LONG_TEXT -> LongTextComplicationData.Builder(text(if (time == null) "Kein Wecker" else "Weckt bis $time"), description)
                .setMonochromaticImage(icon).setTapAction(tap).build()
            ComplicationType.MONOCHROMATIC_IMAGE -> MonochromaticImageComplicationData.Builder(icon, description).setTapAction(tap).build()
            else -> null
        }
    }

    private fun text(s: String): ComplicationText = PlainComplicationText.Builder(s).build()
}
