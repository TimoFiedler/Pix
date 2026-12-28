package io.github.timofiedler.sleepalarm.mobile

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import io.github.timofiedler.sleepalarm.core.NightStats

/** Startbildschirm: nächste bestätigte Weckzeit und die letzte Nacht. */
class PixWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val done = goAsync()
        Repo.IO.execute { try { manager.updateAppWidget(ids, views(context)) } finally { done.finish() } }
    }

    companion object {
        fun update(c: Context) {
            val m = AppWidgetManager.getInstance(c) ?: return
            val ids = m.getAppWidgetIds(ComponentName(c, PixWidget::class.java))
            if (ids.isNotEmpty()) m.updateAppWidget(ids, views(c))
        }

        fun views(c: Context, now: Long = System.currentTimeMillis()): RemoteViews {
            val repo = Repo(c)
            val next = repo.watchDeadline.takeIf { it > now }
            val last = repo.nights().firstOrNull { !it.plan.isTest }?.let(NightStats::of)
            return RemoteViews(c.packageName, R.layout.widget).apply {
                setTextViewText(R.id.time, next?.let { format(it, "HH:mm") } ?: "--:--")
                setTextViewText(R.id.day, next?.let(::formatDay) ?: "Kein Wecker")
                setTextViewText(R.id.night, last?.let { "Letzte Nacht: " + listOfNotNull(formatDuration(it.minutes), it.calmPercent?.let { p -> "$p % ruhig" }).joinToString(" · ") } ?: "Noch keine Nacht gemessen")
                setOnClickPendingIntent(android.R.id.background, PendingIntent.getActivity(c, 0, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
            }
        }
    }
}
