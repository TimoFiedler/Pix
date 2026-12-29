package io.github.timofiedler.sleepalarm.ui

import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import io.github.timofiedler.sleepalarm.R
import io.github.timofiedler.sleepalarm.alarm.AlarmEngine
import io.github.timofiedler.sleepalarm.alarm.Store
import io.github.timofiedler.sleepalarm.core.Mood
import io.github.timofiedler.sleepalarm.core.NightStats
import io.github.timofiedler.sleepalarm.core.Phase
import io.github.timofiedler.sleepalarm.design.CookieShape
import io.github.timofiedler.sleepalarm.night.NightStore
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Weckbildschirm und danach die kurze Morgenansicht. Schließt sich selbst, sobald nicht mehr geklingelt wird. */
class RingActivity : ComponentActivity() {
    private var morning by mutableStateOf<NightStats?>(null)
    private val refresh: () -> Unit = { runOnUiThread { closeIfQuiet() } }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent {
            // Zurück-Geste darf den Wecker nicht verstecken.
            BackHandler(morning == null) {}
            PixTheme {
                val stats = morning
                if (stats == null) RingScreen(Store(this).config.snoozeMinutes, onSnooze = { AlarmEngine.snooze(this) }, onDismiss = ::dismiss)
                else MorningScreen(stats) { mood ->
                    if (mood != null) AlarmEngine.rateNight(this, stats.deadline, mood)
                    finishAndRemoveTask()
                }
            }
        }
    }

    /** Wieder geklingelt, während noch die Morgenansicht offen war. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (Store(this).state.phase == Phase.RINGING) morning = null
    }

    override fun onResume() { super.onResume(); AlarmEngine.addListener(refresh); closeIfQuiet() }
    override fun onPause() { AlarmEngine.removeListener(refresh); super.onPause() }

    private fun dismiss() {
        val state = Store(this).state
        // Vor dem Ausschalten setzen, sonst schließt sich die Anzeige; Fehler dürfen es nie verhindern.
        if (!state.activeIsTest) morning = runCatching {
            NightStore(this).read(state.activeDeadline)?.takeIf { it.epochs.isNotEmpty() }?.let(NightStats::of)
        }.getOrNull()
        AlarmEngine.dismiss(this)
    }

    private fun closeIfQuiet() {
        if (Store(this).state.phase != Phase.RINGING && morning == null) finishAndRemoveTask()
    }
}

private const val HOLD_MS = 900

@Composable
fun RingScreen(snoozeMinutes: Int, onSnooze: () -> Unit, onDismiss: () -> Unit) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(1000) } }
    val hold = remember { Animatable(0f) }
    val pulse by rememberInfiniteTransition(label = "Puls").animateFloat(
        .94f, 1.06f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "Größe",
    )
    Box(Modifier.fillMaxSize().background(Color.Black), Alignment.Center) {
        // Der Ring am Rand füllt sich, solange "Aus" gehalten wird.
        val ring = MaterialTheme.colorScheme.tertiary
        Canvas(Modifier.fillMaxSize().padding(6.dp)) {
            if (hold.value > 0f) drawArc(ring, -90f, 360 * hold.value, false, style = Stroke(8.dp.toPx(), cap = StrokeCap.Round))
        }
        val small = smallWatch()
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(if (small) 4.dp else 8.dp)) {
            Box(contentAlignment = Alignment.Center) {
                Box(
                    Modifier.size(if (small) 88.dp else 104.dp).graphicsLayer { scaleX = pulse; scaleY = pulse; rotationZ = (pulse - 1) * 120 }
                        .clip(CookieShape()).background(MaterialTheme.colorScheme.primaryContainer),
                )
                Text(formatTime(now), fontSize = if (small) 32.sp else 38.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onPrimaryContainer)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val h = LocalHapticFeedback.current
                BigButton(
                    R.drawable.ic_snooze, "$snoozeMinutes min", MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.onSecondaryContainer,
                    Modifier.clickable(role = Role.Button, onClickLabel = "Schlummern") { h.performHapticFeedback(HapticFeedbackType.Confirm); onSnooze() }
                        .semantics { contentDescription = "Schlummern" },
                )
                BigButton(
                    R.drawable.ic_alarm_on, "Halten", MaterialTheme.colorScheme.tertiary, MaterialTheme.colorScheme.onTertiary,
                    Modifier.holdToConfirm(hold, onDismiss),
                )
            }
        }
    }
}

@Composable
private fun BigButton(icon: Int, label: String, container: Color, content: Color, modifier: Modifier) = Column(
    (if (smallWatch()) Modifier.size(68.dp, 56.dp) else Modifier.size(80.dp, 62.dp)).clip(RoundedCornerShape(24.dp)).background(container).then(modifier),
    Arrangement.Center, Alignment.CenterHorizontally,
) {
    Icon(painterResource(icon), null, Modifier.size(26.dp), tint = content)
    Text(label, style = MaterialTheme.typography.labelMedium, color = content)
}

/** Ausschalten nur durch Halten, damit eine schlaftrunkene Berührung nicht reicht. */
@Composable
private fun Modifier.holdToConfirm(progress: Animatable<Float, *>, onDone: () -> Unit): Modifier {
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val done by rememberUpdatedState(onDone)
    return pointerInput(Unit) {
        detectTapGestures(onPress = {
            val job = scope.launch {
                haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                progress.animateTo(1f, tween(HOLD_MS, easing = LinearEasing))
                haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                done()
            }
            tryAwaitRelease()
            job.cancel()
            scope.launch { progress.animateTo(0f, tween(150)) }
        })
    }.semantics {
        contentDescription = "Wecker ausschalten"
        role = Role.Button
        onClick("Ausschalten") { done(); true }
    }
}

/** Kurzer Gruß mit den Zahlen der Nacht. Die Bewertung hilft, die Erkennung später abzustimmen. */
@Composable
fun MorningScreen(s: NightStats, onDone: (Mood?) -> Unit) {
    LaunchedEffect(Unit) { delay(60_000); onDone(null) }
    val h = LocalHapticFeedback.current
    val small = smallWatch()
    Column(
        Modifier.fillMaxSize().background(Color.Black).padding(horizontal = 14.dp),
        Arrangement.spacedBy(if (small) 1.dp else 4.dp, Alignment.CenterVertically), Alignment.CenterHorizontally,
    ) {
        Text("Guten Morgen", style = if (small) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
        Text(nightLine(s), style = MaterialTheme.typography.bodySmall)
        Text("Wie fühlst du dich?", style = MaterialTheme.typography.bodySmall)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for ((mood, icon, label) in MOODS) Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    Modifier.size(if (small) 46.dp else 52.dp).clip(CookieShape(7, .05f)).background(MaterialTheme.colorScheme.primaryContainer)
                        .clickable(role = Role.Button) { h.performHapticFeedback(HapticFeedbackType.Confirm); onDone(mood) }
                        .semantics { contentDescription = label },
                    Alignment.Center,
                ) { Icon(painterResource(icon), null, Modifier.size(26.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer) }
                Text(label, style = MaterialTheme.typography.labelSmall)
            }
        }
        Box(Modifier.height(if (small) 24.dp else 30.dp).width(90.dp).clip(RoundedCornerShape(15.dp)).clickable(role = Role.Button) { onDone(null) }, Alignment.Center) {
            Text("Weiter", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

val MOODS = listOf(
    Triple(Mood.TIRED, R.drawable.ic_battery_low, "müde"),
    Triple(Mood.OKAY, R.drawable.ic_wb_twilight, "okay"),
    Triple(Mood.FRESH, R.drawable.ic_bolt, "fit"),
)
