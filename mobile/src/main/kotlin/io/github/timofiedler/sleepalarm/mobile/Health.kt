package io.github.timofiedler.sleepalarm.mobile

import android.content.Context
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.unit.dp
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import io.github.timofiedler.sleepalarm.core.NightStats
import io.github.timofiedler.sleepalarm.core.Phase4
import io.github.timofiedler.sleepalarm.core.PhaseBlock
import io.github.timofiedler.sleepalarm.core.Planner
import io.github.timofiedler.sleepalarm.core.SleepPhases
import java.time.Instant

enum class HealthState { UNAVAILABLE, NOT_ALLOWED, ALLOWED }

/** Liest Schlafphasen, die die Health-App (z. B. Google Health) in Health Connect ablegt. Pix schreibt dort nichts. */
class Health(private val context: Context) {
    companion object {
        val PERMISSIONS = setOf(HealthPermission.getReadPermission(SleepSessionRecord::class))
        private const val DAY = 24 * 60 * Planner.MINUTE

        fun phase(stage: Int): Phase4? = when (stage) {
            SleepSessionRecord.STAGE_TYPE_DEEP -> Phase4.DEEP
            SleepSessionRecord.STAGE_TYPE_LIGHT -> Phase4.LIGHT
            SleepSessionRecord.STAGE_TYPE_REM -> Phase4.REM
            SleepSessionRecord.STAGE_TYPE_AWAKE, SleepSessionRecord.STAGE_TYPE_AWAKE_IN_BED, SleepSessionRecord.STAGE_TYPE_OUT_OF_BED -> Phase4.AWAKE
            else -> null // "schläft" ohne Phase hilft nicht weiter
        }

        /** Aus mehreren Aufzeichnungen (Uhr, andere Apps) die mit der längsten Überschneidung zur Pix-Nacht. */
        fun best(records: List<SleepPhases>, start: Long, end: Long): SleepPhases? = records.filter { it.blocks.isNotEmpty() }
            .maxByOrNull { r -> r.blocks.sumOf { (minOf(it.end, end) - maxOf(it.start, start)).coerceAtLeast(0) } }
            ?.takeIf { r -> r.blocks.any { it.end > start && it.start < end } }
    }

    suspend fun state(): HealthState = try {
        when {
            HealthConnectClient.getSdkStatus(context) != HealthConnectClient.SDK_AVAILABLE -> HealthState.UNAVAILABLE
            client().permissionController.getGrantedPermissions().containsAll(PERMISSIONS) -> HealthState.ALLOWED
            else -> HealthState.NOT_ALLOWED
        }
    } catch (e: Exception) { Log.w(Repo.TAG, "Health Connect", e); HealthState.UNAVAILABLE }

    /** Holt fehlende Phasen nach. Junge Nächte noch einmal, weil die Health-App sie nachträglich verfeinert. */
    suspend fun sync(repo: Repo, now: Long = System.currentTimeMillis()) {
        for (n in repo.nights().filter { !it.plan.isTest && it.plan.deadline > now - 30 * DAY }) {
            if (repo.phases(n.plan.deadline) != null && n.plan.deadline < now - 2 * DAY) continue
            val s = NightStats.of(n)
            if (s.minutes < 20) continue
            try {
                // Weit zurück: Ohne "Gute Nacht" misst Pix erst gegen Morgen, die Health-App aber seit dem Abend.
                val found = read(n.plan.deadline - DAY, n.plan.deadline + DAY / 2)
                best(found, s.start, s.end)?.let { repo.savePhases(n.plan.deadline, it) }
            } catch (e: Exception) { Log.w(Repo.TAG, "Schlafphasen lesen", e); return }
        }
    }

    private suspend fun read(from: Long, to: Long): List<SleepPhases> =
        client().readRecords(ReadRecordsRequest(SleepSessionRecord::class, TimeRangeFilter.between(Instant.ofEpochMilli(from), Instant.ofEpochMilli(to))))
            .records.map { r ->
                SleepPhases(r.stages.mapNotNull { st -> phase(st.stage)?.let { PhaseBlock(st.startTime.toEpochMilli(), st.endTime.toEpochMilli(), it) } }.sortedBy { it.start })
            }

    private fun client() = HealthConnectClient.getOrCreate(context)
}

/** Von Health Connect verlangte Erklärung, wofür Pix die Daten nutzt. */
class PrivacyActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            PixTheme {
                Surface {
                    Page("Deine Schlafdaten", PaddingValues(top = 24.dp)) {
                        item {
                            PixCard {
                                Text("Pix liest deine Schlafphasen aus Health Connect, um sie neben der eigenen Messung zu zeigen und die Empfindlichkeit des Weckers für dich vorzuschlagen.")
                                Text("Die Daten bleiben auf diesem Handy. Pix hat keinen Internetzugriff, gibt nichts weiter und schreibt nichts in Health Connect. Den Zugriff kannst du dort jederzeit entziehen.")
                            }
                        }
                    }
                }
            }
        }
    }
}
