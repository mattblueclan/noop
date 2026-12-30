package com.noop.data

import android.content.Context
import com.noop.analytics.ManualWorkoutRescore
import com.noop.ui.NoopPrefs
import com.noop.ui.ProfileStore
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Fork-only (Target): changing the times of a finished activity or workout (Matt, 2026-12-29). Upstream's edit
 * form kept the old heart rate, strain and calories whatever the new times were; here they are worked out
 * again from the strap's stored heart rate for the new times.
 *
 * When the strap has readings for less than half of the new time, the old numbers stay. Any edit whose time
 * is not fully covered is remembered for three days and scored again once more readings have arrived.
 */
object TargetRetime {
    private const val PENDING = "target.retimePending"
    private const val PENDING_SEC = 3 * 86_400L
    private const val ENOUGH = 0.5
    private const val FULL = 0.95
    private const val MAX_SAMPLES = 90_000
    const val MIN_SEC = 60L
    const val MAX_SEC = 24 * 3_600L

    /** What the strap's readings give for a stretch of time. [scored] is null when they cover too little of it. */
    data class Reading(val samples: Int, val coverage: Double, val scored: ManualWorkoutRescore.Scored?) {
        val full: Boolean get() = coverage >= FULL
    }

    /** Why these times can't be saved, or null when they can. */
    fun problem(startTs: Long, endTs: Long, nowTs: Long): String? = when {
        endTs > nowTs -> "The end is in the future."
        endTs - startTs < MIN_SEC -> "The end has to be after the start."
        endTs - startTs > MAX_SEC -> "That is longer than 24 hours."
        else -> null
    }

    fun coverage(samples: Int, startTs: Long, endTs: Long): Double =
        if (endTs <= startTs) 0.0 else (samples.toDouble() / (endTs - startTs)).coerceAtMost(1.0)

    suspend fun read(context: Context, repo: WhoopRepository, deviceId: String, startTs: Long, endTs: Long, restingHr: Int?): Reading =
        withContext(Dispatchers.Default) {
            val hr = repo.hrSamplesUnion(deviceId, startTs, endTs, MAX_SAMPLES)
            val covered = coverage(hr.size, startTs, endTs)
            val profile = ProfileStore.from(context)
            Reading(
                hr.size, covered,
                if (covered < ENOUGH) null else ManualWorkoutRescore.scored(
                    hr, profile.toUserProfile(), profile.hrMax.toDouble(), restingHr?.toDouble(), NoopPrefs.effortMethod(context),
                ),
            )
        }

    fun sameTimes(a: WorkoutRow, b: WorkoutRow) = a.startTs == b.startTs && a.endTs == b.endTs

    /** True when the user typed a different calorie or average heart rate figure in upstream's form. */
    fun typedKcal(row: WorkoutRow, old: WorkoutRow) = row.energyKcal?.roundToInt() != old.energyKcal?.roundToInt()
    fun typedAvg(row: WorkoutRow, old: WorkoutRow) = row.avgHr != old.avgHr

    /** [row] (the edit) with its length and, where the strap can score it, its numbers put right. */
    fun retimed(row: WorkoutRow, old: WorkoutRow, scored: ManualWorkoutRescore.Scored?): WorkoutRow {
        val span = row.endTs - row.startTs
        val oldSpan = old.endTs - old.startTs
        // Time spent paused stays out of the length, as it was when the session was saved.
        val paused = old.durationS?.let { (oldSpan - it).coerceIn(0.0, oldSpan.toDouble()) } ?: 0.0
        val timed = row.copy(durationS = (span - paused).coerceAtLeast(MIN_SEC.toDouble()).coerceAtMost(span.toDouble()), zonesJSON = null)
        if (scored == null) return timed
        return timed.copy(
            energyKcal = if (typedKcal(row, old)) row.energyKcal else scored.kcal,
            avgHr = if (typedAvg(row, old)) row.avgHr else scored.avgHr,
            maxHr = scored.maxHr,
            strain = scored.strain,
        )
    }

    /** Store the edit, move the lifting session that belongs to it, and remember it if readings are missing. */
    suspend fun save(context: Context, repo: WhoopRepository, row: WorkoutRow, old: WorkoutRow, reading: Reading?) {
        repo.saveManualWorkout(row, old)
        if (old.sport == TargetLift.SPORT) {
            val dao = WhoopDatabase.get(context).targetLiftDao()
            dao.sessionsBetween(old.deviceId, old.startTs - 120, old.startTs + 121)
                .filter { it.endTs != null }.minByOrNull { abs(it.startTs - old.startTs) }
                ?.let { dao.setSessionTimes(it.id, row.startTs, row.endTs) }
        }
        val typed = typedKcal(row, old) && row.energyKcal != reading?.scored?.kcal
        val rest = pending(context).filterNot { it.matches(old) || it.matches(row) }
        write(context, if (reading == null || reading.full || typed) rest else rest + Pending(row.startTs, reading.samples, row.deviceId, row.sport))
    }

    /** Score edits again whose time was not fully covered, once the strap has sent more. Called as workouts load. */
    suspend fun settle(context: Context, repo: WhoopRepository, deviceId: String, restingHr: Int?, nowTs: Long = System.currentTimeMillis() / 1000L) {
        val waiting = pending(context)
        if (waiting.isEmpty()) return
        val keep = waiting.mapNotNull { p ->
            val row = repo.workouts(p.deviceId, p.startTs, p.startTs).firstOrNull { p.matches(it) } ?: return@mapNotNull null
            val r = read(context, repo, deviceId, row.startTs, row.endTs, restingHr)
            if (r.samples > p.samples && r.scored != null) {
                repo.upsertWorkouts(listOf(row.copy(energyKcal = r.scored.kcal, avgHr = r.scored.avgHr, maxHr = r.scored.maxHr, strain = r.scored.strain)))
            }
            if (r.full || nowTs - row.endTs > PENDING_SEC) null else p.copy(samples = r.samples)
        }
        if (keep != waiting) write(context, keep)
    }

    internal data class Pending(val startTs: Long, val samples: Int, val deviceId: String, val sport: String) {
        fun matches(r: WorkoutRow) = r.startTs == startTs && r.deviceId == deviceId && r.sport == sport
        fun encode() = "$startTs|$samples|$deviceId|$sport"
    }

    internal fun decode(s: String): Pending? = s.split("|", limit = 4).takeIf { it.size == 4 }?.let { (ts, n, dev, sport) ->
        Pending(ts.toLongOrNull() ?: return null, n.toIntOrNull() ?: return null, dev, sport)
    }

    private fun pending(context: Context): List<Pending> =
        NoopPrefs.of(context).getStringSet(PENDING, emptySet()).orEmpty().mapNotNull(::decode)

    private fun write(context: Context, list: List<Pending>) =
        NoopPrefs.of(context).edit().putStringSet(PENDING, list.map { it.encode() }.toSet()).apply()
}
