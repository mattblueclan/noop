package com.noop.ui

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DirectionsRun
import androidx.compose.ui.graphics.vector.ImageVector
import com.noop.analytics.Calories
import com.noop.analytics.StrainScorer
import com.noop.data.HrSample
import com.noop.data.WhoopRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId

/**
 * Fork (Target): the figures behind Today's "Burned" and "Activity" Key Metrics tiles
 * ([KeyMetric.BURNED], [KeyMetric.ACTIVITY]), both from the day's strap heart rate.
 *
 * - **Burned**: calories above resting. Upstream's day calorie estimate ([Calories.estimateDayEnergy],
 *   the Calories tile's figure) is already resting energy plus an "above resting" part, counted only
 *   while heart rate is at or above 50% of heart-rate reserve. Burned is that part, from the same
 *   function with the same inputs, so Calories − Burned is the resting share and the two can't drift.
 * - **Activity**: time with heart rate at or above 40% of heart-rate reserve (Karvonen:
 *   resting + 0.40 × (max − resting), the usual start of "moderate"), counted in sustained bouts of at
 *   least 2 minutes; dips under the line of up to 2 minutes (rest between sets or points) stay in the
 *   bout, and a gap of over a minute with no readings (strap off) ends it. Shown as decimal hours.
 *   The 40% line sits under Burned's 50%, so every minute that adds to Burned is also Activity time.
 *
 * Max HR is the Settings override, else Tanaka from age, else 220, and resting HR is the day's
 * measured resting HR, else 60: the same inputs upstream's calorie estimate uses.
 */
object TargetDayActivity {

    const val ACTIVITY_HRR_FRACTION = 0.40
    const val MIN_BOUT_S = 120L
    const val MAX_DIP_S = 120L
    const val MAX_GAP_S = 60L

    /** The Activity tile's glyph. */
    val icon: ImageVector get() = Icons.Filled.DirectionsRun

    data class Figures(val burnedKcal: Double?, val activeSeconds: Long?, val thresholdBpm: Int)

    /** The Activity line, bpm. */
    fun thresholdBpm(restingHr: Double, maxHr: Double): Double =
        restingHr + ACTIVITY_HRR_FRACTION * (maxHr - restingHr)

    /** 1 h 30 min → "1.50". */
    fun formatHours(seconds: Long): String = String.format(java.util.Locale.US, "%.2f", seconds / 3600.0)

    /**
     * Seconds of sustained activity in [samples] (any order; (ts seconds, bpm)) at or above [threshold].
     * A bout runs from its first reading at/above the line to its last, plus one sample interval; it
     * counts when that is at least [MIN_BOUT_S].
     */
    fun activeSeconds(samples: List<Pair<Long, Int>>, threshold: Double): Long {
        if (samples.isEmpty()) return 0
        val sorted = samples.sortedBy { it.first }
        val gaps = sorted.zipWithNext { a, b -> b.first - a.first }.filter { it > 0 }.sorted()
        val cadence = if (gaps.isEmpty()) 1L else minOf(gaps[gaps.size / 2], MAX_GAP_S)
        var total = 0L
        var boutStart = -1L
        var lastActive = -1L
        var lastTs = Long.MIN_VALUE
        fun close() {
            if (boutStart >= 0) {
                val len = lastActive - boutStart + cadence
                if (len >= MIN_BOUT_S) total += len
            }
            boutStart = -1L
        }
        for ((ts, bpm) in sorted) {
            if (boutStart >= 0 && ts - lastTs > MAX_GAP_S) close()
            if (bpm >= threshold) {
                if (boutStart < 0) boutStart = ts
                lastActive = ts
            } else if (boutStart >= 0 && ts - lastActive > MAX_DIP_S) {
                close()
            }
            lastTs = ts
        }
        close()
        return total
    }

    /** Effective max HR exactly as upstream's day scoring resolves it. */
    fun maxHr(profile: ProfileStore): Double =
        profile.hrMaxOverride.takeIf { it > 0 }?.toDouble()
            ?: profile.toUserProfile().age.takeIf { it > 0 }?.let { StrainScorer.tanakaHRmax(it) }
            ?: 220.0

    /** Both figures for [dayKey] (local yyyy-MM-dd), or nulls when the strap has no HR that day. */
    suspend fun compute(context: Context, repo: WhoopRepository, strapId: String, dayKey: String, restingHr: Int?): Figures {
        val profileStore = ProfileStore.from(context)
        val max = maxHr(profileStore)
        val rest = restingHr?.toDouble() ?: 60.0
        val line = thresholdBpm(rest, max)
        val zone = ZoneId.systemDefault()
        val day = runCatching { LocalDate.parse(dayKey) }.getOrNull() ?: return Figures(null, null, line.toInt())
        val from = day.atStartOfDay(zone).toEpochSecond()
        val to = day.plusDays(1).atStartOfDay(zone).toEpochSecond() - 1
        val hr: List<HrSample> = repo.hrSamplesUnion(strapId, from, to).filter { it.ts in from..to }
        if (hr.isEmpty()) return Figures(null, null, line.toInt())
        val energy = Calories.estimateDayEnergy(
            hrSamples = hr,
            profile = profileStore.toUserProfile(),
            hrmax = max,
            restingHR = restingHr?.toDouble(),
        )
        val active = activeSeconds(hr.map { it.ts to it.bpm }, line)
        return Figures(energy.activeKcal, active, line.toInt())
    }
}

/**
 * The selected day's Burned / Activity figures, re-read when the day's stored metrics change and,
 * for today, every five minutes as heart rate keeps arriving.
 */
@Composable
fun rememberTargetDayActivity(dayKey: String?, restingHr: Int?, isToday: Boolean, refreshKey: Any?): TargetDayActivity.Figures? {
    val context = LocalContext.current
    var figures by remember(dayKey) { mutableStateOf<TargetDayActivity.Figures?>(null) }
    LaunchedEffect(dayKey, restingHr, isToday, refreshKey) {
        if (dayKey == null) return@LaunchedEffect
        while (true) {
            figures = withContext(Dispatchers.IO) {
                runCatching {
                    val app = context.applicationContext as com.noop.NoopApplication
                    val strap = app.sourceCoordinator.activeDeviceId.value ?: app.activeDeviceId
                    TargetDayActivity.compute(context, WhoopRepository.from(context), strap, dayKey, restingHr)
                }.getOrNull()
            }
            if (!isToday) break
            delay(5 * 60_000L)
        }
    }
    return figures
}

/** Fork switch: the Calories tile and its detail prefer the strap's whole-day total over an imported
 *  Health Connect / Apple Health figure (which is ACTIVE energy only, e.g. Oura's), so Calories always
 *  means resting + active when the strap has the day. false = upstream's imported-first order. */
const val TARGET_CALORIES_STRAP_FIRST = true

/** Fork switch: Today's Key Metrics grid opens with every tile shown (upstream collapses past six). */
const val TARGET_KEY_METRICS_EXPANDED = true

/**
 * Fork: one-time placement of the Burned, Activity and Weight tiles in an existing saved layout:
 * Burned under Calories, Activity under Steps, Weight under Body Fat. Runs once per install (pref
 * `target.keyTiles.v1`); after that the layout is the user's to change in Edit metrics.
 */
object TargetKeyTiles {
    private const val DONE = "target.keyTiles.v1"

    /** Return the stored layout string, rewritten (and saved) the first time. */
    fun migrate(context: Context, raw: String?): String? {
        val prefs = NoopPrefs.of(context)
        if (prefs.getBoolean(DONE, false)) return raw
        val edit = prefs.edit().putBoolean(DONE, true)
        if (raw.isNullOrBlank()) { edit.apply(); return raw }
        val updated = KeyMetricPrefs.encode(place(KeyMetricPrefs.decodeEnabled(raw)))
        edit.putString("today.keyMetrics", updated).apply()
        return updated
    }

    /**
     * In the 3-column grid, "under X" is three places after X. When Calories, Steps and Body Fat sit
     * side by side the three new tiles go in as the row beneath them; otherwise each goes in right
     * after its partner (or at the end if that tile isn't shown). Weight moves if it was elsewhere.
     */
    fun place(current: List<KeyMetric>): List<KeyMetric> {
        val adds = listOf(KeyMetric.BURNED, KeyMetric.ACTIVITY, KeyMetric.WEIGHT)
        val list = current.filter { it !in adds }.toMutableList()
        val anchors = listOf(KeyMetric.CALORIES, KeyMetric.STEPS, KeyMetric.BODY_FAT)
        val i = list.indexOf(KeyMetric.CALORIES)
        if (i >= 0 && list.getOrNull(i + 1) == KeyMetric.STEPS && list.getOrNull(i + 2) == KeyMetric.BODY_FAT) {
            list.addAll(i + 3, adds)
            return list
        }
        for ((anchor, add) in anchors.zip(adds)) {
            val at = list.indexOf(anchor)
            if (at >= 0) list.add(at + 1, add) else list.add(add)
        }
        return list
    }
}

/** Marks the Body Fat check in [TargetTileInfo]'s dialog state (not a title anyone sees). */
private const val CHECK_BODY_FAT = "\u0000bodyFatCheck"

/**
 * Fork: the explanation a tap on the Body Fat, Burned or Activity tile shows. These tiles carry no
 * second line under the value (it made them taller than their neighbours), so the "why" and "how"
 * live here instead.
 */
class TargetTileInfo internal constructor(private val state: androidx.compose.runtime.MutableState<Pair<String, String>?>) {
    fun tapFor(metric: KeyMetric, bodyFat: TargetBodyFatTile, day: TargetDayActivity.Figures?): (() -> Unit)? = when (metric) {
        // No reading: run the on-phone check (TargetBodyFatCheck.kt), which also saves any readings it finds.
        KeyMetric.BODY_FAT -> if (bodyFat.percent == null) ({ state.value = CHECK_BODY_FAT to "" })
            else bodyFat.caption?.let { c -> { state.value = "Body Fat" to c } }
                ?: { state.value = "Body Fat" to "The newest smart-scale reading shared to Health Connect, from today." }
        KeyMetric.BURNED -> { {
            state.value = "Burned" to ("Calories burned above resting today: the extra from activity, counted while your heart " +
                "rate is at or above 50% of your heart-rate reserve. Calories minus Burned is your resting burn.")
        } }
        KeyMetric.ACTIVITY -> { {
            val bpm = day?.thresholdBpm
            state.value = "Activity" to ("Time today with your heart rate " + (bpm?.let { "at or above $it bpm " } ?: "") +
                "(40% of your heart-rate reserve), in stretches of 2 minutes or more. Short dips, like rests between sets, " +
                "still count. Shown in hours: 1.50 is 1 hour 30 minutes.")
        } }
        else -> null
    }
}

@Composable
fun rememberTargetTileInfo(): TargetTileInfo {
    val state = remember { mutableStateOf<Pair<String, String>?>(null) }
    if (state.value?.first == CHECK_BODY_FAT) {
        TargetBodyFatCheckDialog(onDismiss = { state.value = null })
    } else state.value?.let { (title, text) ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { state.value = null },
            title = { androidx.compose.material3.Text(title) },
            text = { androidx.compose.material3.Text(text) },
            confirmButton = { androidx.compose.material3.TextButton(onClick = { state.value = null }) { androidx.compose.material3.Text("OK") } },
        )
    }
    return remember(state) { TargetTileInfo(state) }
}
