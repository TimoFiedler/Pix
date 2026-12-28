package io.github.timofiedler.sleepalarm.ui

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material.Text
import io.github.timofiedler.sleepalarm.alarm.AlarmEngine
import io.github.timofiedler.sleepalarm.alarm.Store
import io.github.timofiedler.sleepalarm.core.Phase
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Weckbildschirm. Schließt sich selbst, sobald nicht mehr geklingelt wird. */
class RingActivity : ComponentActivity() {
    private val refresh: () -> Unit = { runOnUiThread { closeIfQuiet() } }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent {
            // Zurück-Geste darf den Wecker nicht verstecken.
            BackHandler {}
            RingScreen(onSnooze = { AlarmEngine.snooze(this) }, onDismiss = { AlarmEngine.dismiss(this) })
        }
    }

    override fun onResume() { super.onResume(); AlarmEngine.addListener(refresh); closeIfQuiet() }
    override fun onPause() { AlarmEngine.removeListener(refresh); super.onPause() }

    private fun closeIfQuiet() {
        if (Store(this).state.phase != Phase.RINGING) finishAndRemoveTask()
    }
}

private const val HOLD_MS = 1000

@Composable
fun RingScreen(onSnooze: () -> Unit, onDismiss: () -> Unit) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(1000) } }
    Column(
        Modifier.fillMaxSize().background(Color.Black).padding(horizontal = 26.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
    ) {
        Text(formatTime(now), fontSize = 34.sp, fontWeight = FontWeight.Medium)
        Pill("Schlummern", Night, Modifier.pointerInput(Unit) { detectTapGestures(onTap = { onSnooze() }) }
            .semantics { onClick("Schlummern") { onSnooze(); true } })
        HoldPill(onDismiss)
    }
}

@Composable
private fun Pill(text: String, color: Color, modifier: Modifier = Modifier, progress: Float = 0f) {
    Box(modifier.fillMaxWidth().height(50.dp).clip(RoundedCornerShape(25.dp)).background(color), Alignment.CenterStart) {
        Box(Modifier.fillMaxWidth(progress).fillMaxHeight().background(Color.White.copy(alpha = .35f)))
        Text(text, Modifier.align(Alignment.Center), fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
    }
}

/** Ausschalten nur durch Halten, damit eine schlaftrunkene Berührung nicht reicht. */
@Composable
private fun HoldPill(onDismiss: () -> Unit) {
    val progress = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val done by rememberUpdatedState(onDismiss)
    Pill(
        "Aus (halten)", Alarm,
        Modifier.pointerInput(Unit) {
            detectTapGestures(onPress = {
                val job = scope.launch {
                    progress.animateTo(1f, tween(HOLD_MS, easing = LinearEasing))
                    done()
                }
                tryAwaitRelease()
                job.cancel()
                scope.launch { progress.snapTo(0f) }
            })
        }.semantics { onClick("Wecker ausschalten") { done(); true } },
        progress.value,
    )
}
