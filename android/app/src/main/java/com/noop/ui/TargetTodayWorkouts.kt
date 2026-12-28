package com.noop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.noop.data.TargetLift
import com.noop.data.TargetLiftStore
import com.noop.data.TargetPriority
import com.noop.data.WorkoutRow
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlin.math.roundToInt

/** Today switch (2026-12-05): true replaces upstream's 14-day "Latest Workouts" cards with this list. */
const val TARGET_TODAY_WORKOUTS = true

/** The `source` Health Connect workouts are stored under (HealthConnectImporter.HC_WORKOUT_SOURCE). */
private const val HC_WORKOUTS = "health-connect"

/**
 * Fork-only (Target): "Today's Sessions", every activity and workout that started on the day on screen,
 * newest first, as compact one-line rows (sport, time, duration, calories) instead of upstream's tall
 * cards. A tap opens the same read-only workout detail the old cards did. Rename rules apply, as on the
 * Workouts screen. Hooked into TodayScreen's Workouts section by one `// fork` line.
 */
@Composable
fun TargetTodayWorkouts(recent: List<WorkoutRow>, day: LocalDate, isToday: Boolean, onSelect: (WorkoutRow) -> Unit) {
    val context = LocalContext.current
    val zone = ZoneId.systemDefault()
    val primary = TargetPriority.primary(context, TargetPriority.Metric.WORKOUTS)
    val rows = remember(recent, day, primary) {
        val all = TargetSportRenames.apply(context, WorkoutEditing.dedupCrossSource(recent))
            .filter { Instant.ofEpochSecond(it.startTs).atZone(zone).toLocalDate() == day }
            .sortedByDescending { it.startTs }
        // Every session of the day. Source priority decides which copy wins when WHOOP/Target and Health
        // Connect both recorded the same time; anything only one of them has is listed too.
        val (app, whoop) = all.partition { it.source == HC_WORKOUTS }
        TargetPriority.mergeSessions(primary, whoop, app).sortedByDescending { it.startTs }
    }
    // A lifting session is listed under its routine's name ("Upper A"), looked up by its start time.
    val liftNames by produceState(emptyMap<Long, String>(), recent, day) {
        val from = day.atStartOfDay(zone).toEpochSecond()
        value = runCatching {
            TargetLiftStore.from(context).sessionsBetween(rows.firstOrNull { it.sport == TargetLift.SPORT }?.deviceId ?: return@runCatching emptyMap(), from, from + 86_400L + 7_200L)
                .mapNotNull { s -> s.programName?.let { s.startTs to it } }.toMap()
        }.getOrDefault(emptyMap())
    }
    val timeFmt = remember { DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withZone(zone) }

    // Sits under the Start grids (8dp apart in their column) and above Data sources (the list's row gap):
    // pad both sides up to the section gap.
    Column(
        Modifier.padding(top = TARGET_SECTION_GAP - Metrics.space8, bottom = TARGET_SECTION_GAP - TODAY_ROW_GAP),
        verticalArrangement = Arrangement.spacedBy(Metrics.space8),
    ) {
        Text(if (isToday) "Today's Sessions" else "Sessions", style = NoopType.headline, color = Palette.textPrimary)
        if (rows.isEmpty()) {
            Text(
                if (isToday) "Nothing logged yet today." else "Nothing logged this day.",
                style = NoopType.subhead, color = Palette.textSecondary,
            )
        }
        rows.forEach { w ->
            val shape = RoundedCornerShape(Metrics.cornerSm)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
                    .background(Palette.surfaceRaised, shape)
                    .border(1.dp, Palette.hairline, shape)
                    .clickable(onClickLabel = "Show workout") { onSelect(w) }
                    .padding(horizontal = Metrics.space12, vertical = Metrics.space8),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val sport = WorkoutEditing.displaySport(w.sport)
                Icon(quickStartIcon(sport), contentDescription = null, tint = Palette.accent, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(Metrics.space10))
                Column(Modifier.weight(1f)) {
                    TargetFitText(liftNames.entries.firstOrNull { w.sport == TargetLift.SPORT && kotlin.math.abs(it.key - w.startTs) <= 120 }?.value ?: sport, style = NoopType.body, color = Palette.textPrimary)
                    val start = timeFmt.format(Instant.ofEpochSecond(w.startTs))
                    val span = if (w.endTs > w.startTs) "$start - ${timeFmt.format(Instant.ofEpochSecond(w.endTs))}" else start
                    val from = if (w.source == HC_WORKOUTS) " · ${TargetSources.HEALTH_CONNECT}" else ""
                    Text("${duration(w)} · $span$from", style = NoopType.caption, color = Palette.textSecondary)
                }
                w.energyKcal?.let {
                    Spacer(Modifier.width(Metrics.space8))
                    Text("${it.roundToInt()} kcal", style = NoopType.subhead, color = Palette.metricAmber)
                }
            }
        }
    }
}

private fun duration(w: WorkoutRow): String {
    val seconds = w.durationS ?: (w.endTs - w.startTs).coerceAtLeast(0L).toDouble()
    val minutes = (seconds / 60.0).roundToInt()
    return if (minutes >= 60) "${minutes / 60}h ${minutes % 60}m" else "${minutes}m"
}
