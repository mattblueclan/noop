package com.noop.ui

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.noop.analytics.AutoWorkoutDetector
import com.noop.analytics.Sport
import com.noop.analytics.WorkoutSport
import com.noop.data.TargetSmartPick
import com.noop.data.WorkoutRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId

/**
 * Target (fork): the "Looks like a workout" card asks what it was instead of saving a generic "Workout".
 * It offers the three most likely activities for that bout (TargetSmartPick.rankForBout: your history at
 * the bout's weekday and time of day, how long you usually do each, and the place when the bout ended in
 * the last hour and location is on), plus "Other…" for the full list, and "Not a workout". A tap saves it
 * under that name, so its strain and calories are scored from the strap's heart rate straight away.
 * Set false for upstream's Save / Not a workout buttons.
 */
const val TARGET_SMART_BOUT = true

object TargetBout {
    const val CHOICES = 3

    /** Extra history the scan reads before its two days, so a bout near the edge is seen whole. */
    const val EDGE_SEC = 12 * 3_600L

    /**
     * Whether a detected bout may be suggested. It must START inside the scan's two days: the scan's edge
     * moves with the clock, so a bout lying across it had a new start on every scan, and neither a dismissal
     * nor the workout already saved for it matched. And it must not mostly overlap a span the user dismissed:
     * a bout's ends move as more heart rate syncs, and upstream only matched the exact same seconds.
     */
    fun offer(startSec: Long, endSec: Long, scanFromSec: Long, dismissedTokens: Set<String>): Boolean {
        if (startSec < scanFromSec) return false
        return dismissedTokens.none { t ->
            val s = t.substringBefore(':').toLongOrNull() ?: return@none false
            val e = t.substringAfter(':').toLongOrNull() ?: return@none false
            val overlap = minOf(e, endSec) - maxOf(s, startSec)
            overlap > 0 && overlap * 2 >= minOf(e - s, endSec - startSec)
        }
    }

    fun suggestions(
        context: Context,
        workouts: List<WorkoutRow>,
        startSec: Long,
        endSec: Long,
        here: TargetSmartPick.Place?,
        places: List<TargetPlaces.Entry>,
    ): List<QuickPick> {
        val hidden = TargetActivityCatalog.hidden(context)
        val ok = { s: Sport -> s.name != WorkoutSport.default.name && s.name !in hidden && s.name != "Workout" }
        val events = workouts.mapNotNull { w ->
            QuickStartPrefs.catalogueSport(w.sport)?.takeIf(ok)?.let {
                TargetSmartPick.Event(it.name, w.startTs, durSec = (w.endTs - w.startTs).takeIf { d -> d > 0 })
            }
        }
        val start = Instant.ofEpochSecond(startSec).atZone(ZoneId.systemDefault())
        val ranked = TargetSmartPick.rankForBout(TargetPlaces.attach(events, places) { it.name }, start, endSec - startSec, here)
            .mapNotNull { p -> TargetActivityCatalog.all.firstOrNull { it.name == p.name }?.let { QuickPick(it, p.reason, false, p.detail) } }
        val starters = QuickStartKind.ACTIVITY.starters.mapNotNull { n -> TargetActivityCatalog.all.firstOrNull { it.name == n } }
            .filter(ok).map { QuickPick(it, null, false) }
        return (ranked + starters).distinctBy { it.sport.name }.take(CHOICES)
    }
}

/** The card's answer row: likely activities, Other…, and Not a workout. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TargetBoutChoices(viewModel: AppViewModel, w: AutoWorkoutDetector.DetectedWorkout, onSaved: () -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val workouts by viewModel.workouts.collectAsStateWithLifecycle()
    remember { TargetActivityCatalog.load(context) }
    val recent = System.currentTimeMillis() / 1000 - w.endSec < 3_600L
    val picks by produceState(emptyList<QuickPick>(), workouts, w) {
        val (here, places) = withContext(Dispatchers.IO) {
            (if (recent) TargetPlaces.current(context) else null) to TargetPlaces.load(context)
        }
        value = withContext(Dispatchers.Default) { TargetBout.suggestions(context, workouts, w.startSec, w.endSec, here, places) }
    }
    var picking by remember { mutableStateOf(false) }

    fun save(sport: Sport) {
        val durMin = ((w.endSec - w.startSec) / 60L).toInt().coerceAtLeast(1)
        val row = WorkoutEditing.buildManualRow(
            deviceId = viewModel.deviceId, startSeconds = w.startSec, durationMin = durMin,
            sport = sport.name, avgHr = w.avgBpm, energyKcal = null,
        )
        if (row == null) {
            // Upstream dropped this case silently and the card still vanished.
            Toast.makeText(context, "Couldn't save this one. Add it from Workouts instead.", Toast.LENGTH_LONG).show()
            return
        }
        viewModel.saveManualWorkout(row)
        if (recent) TargetPlaces.record(context, sport.name, w.startSec)
        Toast.makeText(context, "Saved as ${sport.name}", Toast.LENGTH_SHORT).show()
        onSaved()
    }

    Column(verticalArrangement = Arrangement.spacedBy(Metrics.space8)) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Metrics.space8),
            verticalArrangement = Arrangement.spacedBy(Metrics.space8),
            maxItemsInEachRow = 2,
        ) {
            picks.forEach { p ->
                QuickStartTile(quickStartLabel(p.sport.name), quickStartIcon(p.sport.name), false, Modifier.weight(1f), caption = p.reason, detail = p.detail) { save(p.sport) }
            }
            QuickStartTile("Other…", Icons.Filled.Search, false, Modifier.weight(1f)) { picking = true }
        }
        TextButton(onClick = onDismiss) { Text("Not a workout", color = Palette.textSecondary) }
    }
    if (picking) QuickStartPicker(null, onDismiss = { picking = false }, onPick = { picking = false; save(it) })
}
