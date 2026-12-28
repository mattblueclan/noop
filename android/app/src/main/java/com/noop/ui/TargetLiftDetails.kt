package com.noop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.noop.data.LiftSessionRow
import com.noop.data.TargetRoutineLine
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** Fork-only (Target): a routine at a glance ("5 exercises · about 48 min · Last done 3 days ago"). */
object TargetRoutineInfo {
    private const val SET_SEC = 45L
    private const val MIN_SEC = 5 * 60L
    private const val MAX_SEC = 4 * 3_600L

    /** Minutes a routine takes: the median of its past sessions, else its sets at 45 s each plus their rests. */
    fun minutes(lines: List<TargetRoutineLine>, past: List<LiftSessionRow>, defaultRestSec: Int): Int? {
        val took = past.mapNotNull { s -> s.endTs?.minus(s.startTs) }.filter { it in MIN_SEC..MAX_SEC }.sorted()
        val sec = if (took.isNotEmpty()) took[took.size / 2]
        else lines.sumOf { it.sets * (SET_SEC + (it.restSec ?: defaultRestSec)) }
        return if (sec <= 0) null else ((sec + 30) / 60).toInt().coerceAtLeast(1)
    }

    fun lastDone(last: LocalDate?, today: LocalDate): String {
        if (last == null) return "Not done yet"
        val days = ChronoUnit.DAYS.between(last, today)
        return when {
            days <= 0 -> "Last done today"
            days == 1L -> "Last done yesterday"
            days < 14 -> "Last done $days days ago"
            days < 60 -> "Last done ${days / 7} weeks ago"
            else -> "Last done ${days / 30} months ago"
        }
    }

    fun line(lines: List<TargetRoutineLine>, minutes: Int?, lastDone: String): String = listOfNotNull(
        "${lines.size} ${if (lines.size == 1) "exercise" else "exercises"}",
        minutes?.let { "about $it min" },
        lastDone,
    ).joinToString(" · ")
}

/** One segment per exercise, each filling as its sets are logged; the first unfinished one has a taller track. */
@Composable
fun TargetSessionProgress(lines: List<TargetLiftController.Line>, modifier: Modifier = Modifier) {
    if (lines.isEmpty()) return
    val fractions = lines.map { l -> if (l.slots.isEmpty()) 0f else l.slots.count { it.done != null } / l.slots.size.toFloat() }
    val current = fractions.indexOfFirst { it < 1f }
    val finished = fractions.count { it >= 1f }
    Row(
        modifier.fillMaxWidth().height(8.dp).semantics { contentDescription = "$finished of ${lines.size} exercises finished" },
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
    ) {
        fractions.forEachIndexed { i, f ->
            Box(Modifier.weight(1f).height(if (i == current) 8.dp else 5.dp).clip(CircleShape).background(Palette.hairlineStrong)) {
                if (f > 0f) Box(Modifier.fillMaxWidth(f).fillMaxHeight().clip(CircleShape).background(if (f >= 1f) Palette.statusPositive else Palette.accent))
            }
        }
    }
}
