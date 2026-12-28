package io.github.timofiedler.sleepalarm.glance

import android.content.Context
import androidx.concurrent.futures.CallbackToFutureAdapter
import androidx.wear.protolayout.ActionBuilders
import androidx.wear.protolayout.DeviceParametersBuilders.DeviceParameters
import androidx.wear.protolayout.LayoutElementBuilders
import androidx.wear.protolayout.LayoutElementBuilders.LayoutElement
import androidx.wear.protolayout.ModifiersBuilders.Clickable
import androidx.wear.protolayout.ResourceBuilders
import androidx.wear.protolayout.TimelineBuilders
import androidx.wear.protolayout.material3.Typography
import androidx.wear.protolayout.material3.materialScope
import androidx.wear.protolayout.material3.primaryLayout
import androidx.wear.protolayout.material3.text
import androidx.wear.protolayout.material3.textEdgeButton
import androidx.wear.protolayout.types.layoutString
import androidx.wear.tiles.RequestBuilders
import androidx.wear.tiles.TileBuilders
import androidx.wear.tiles.TileService
import com.google.common.util.concurrent.ListenableFuture
import io.github.timofiedler.sleepalarm.alarm.AlarmEngine
import io.github.timofiedler.sleepalarm.core.Planner
import io.github.timofiedler.sleepalarm.core.Schedule
import io.github.timofiedler.sleepalarm.log
import io.github.timofiedler.sleepalarm.ui.MainActivity
import io.github.timofiedler.sleepalarm.ui.formatDay
import io.github.timofiedler.sleepalarm.ui.formatDuration
import io.github.timofiedler.sleepalarm.ui.formatTime

/** Kachel: nächste Weckzeit, empfohlene Schlafenszeit und "Gute Nacht". */
class PixTileService : TileService() {
    override fun onTileRequest(request: RequestBuilders.TileRequest): ListenableFuture<TileBuilders.Tile> = ready(
        TileBuilders.Tile.Builder()
            .setResourcesVersion("1")
            // Die Restzeit altert; das System darf die Kachel alle 15 Minuten neu holen.
            .setFreshnessIntervalMillis(15 * 60_000)
            .setTileTimeline(TimelineBuilders.Timeline.fromLayoutElement(
                pixTile(this, request.deviceConfiguration, AlarmEngine.preview(this), System.currentTimeMillis()),
            ))
            .build().also { log("TILE_SHOWN") },
    )

    override fun onTileResourcesRequest(request: RequestBuilders.ResourcesRequest): ListenableFuture<ResourceBuilders.Resources> =
        ready(ResourceBuilders.Resources.Builder().setVersion("1").build())

    private fun <T> ready(value: T): ListenableFuture<T> = CallbackToFutureAdapter.getFuture { it.set(value); "pix" }
}

fun pixTile(c: Context, device: DeviceParameters, s: Schedule, now: Long): LayoutElement = materialScope(c, device) {
    val next = s.snooze ?: s.deadline
    fun open(goodNight: Boolean) = Clickable.Builder().setId(if (goodNight) "night" else "open").setOnClick(
        ActionBuilders.LaunchAction.Builder().setAndroidActivity(
            ActionBuilders.AndroidActivity.Builder().setPackageName(c.packageName).setClassName(MainActivity::class.java.name)
                .addKeyToExtraMapping(MainActivity.EXTRA_GOOD_NIGHT, ActionBuilders.booleanExtra(goodNight)).build(),
        ).build(),
    ).build()
    primaryLayout(
        titleSlot = { text((next?.let { "Pix · ${formatDay(it, now)}" } ?: "Pix").layoutString) },
        mainSlot = {
            LayoutElementBuilders.Column.Builder()
                .addContent(text((next?.let(::formatTime) ?: "--:--").layoutString, typography = Typography.NUMERAL_MEDIUM, color = colorScheme.primary))
                .addContent(text(tileLine(s, now).layoutString, typography = Typography.BODY_SMALL, color = colorScheme.onSurfaceVariant, maxLines = 2))
                .build()
        },
        bottomSlot = {
            val night = Planner.nightPossible(s, now)
            textEdgeButton(onClick = open(night)) { text((if (night) "Gute Nacht" else "Öffnen").layoutString) }
        },
        onClick = open(false),
    )
}

fun tileLine(s: Schedule, now: Long): String {
    val deadline = s.deadline
    val bedtime = s.bedtime
    return when {
        s.snooze != null -> "Schlummert"
        deadline == null -> "Kein Wecker gestellt"
        s.track != null -> "Pix misst deinen Schlaf"
        deadline - now > Planner.NIGHT_MAX -> "Weckt erst ${formatDay(deadline, now)}"
        bedtime != null && bedtime > now -> "Ins Bett um ${formatTime(bedtime)}"
        else -> "Noch ${formatDuration(((deadline - now) / 60_000).toInt())} Schlaf"
    }
}
