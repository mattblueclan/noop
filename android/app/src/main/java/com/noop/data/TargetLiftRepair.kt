package com.noop.data

import android.content.Context
import com.noop.analytics.ManualWorkoutRescore
import com.noop.ui.NoopPrefs
import com.noop.ui.ProfileStore

/**
 * Fork-only (Target): puts back workouts that finished lifting sessions should have had. Until 2026-12-28 the
 * lifting screen never asked the strap for live heart rate, so ending a session usually threw its workout
 * away as "no data" while its sets stayed in the Lift Log. Runs once per install (pref below).
 */
object TargetLiftRepair {
    private const val DONE = "target.liftRepair.v1"

    /** A session left open this long after its last logged set was forgotten: it ends at that set instead. */
    const val FORGOTTEN_SEC = 2 * 3_600L
    private const val MIN_SEC = 60L

    /** One finished session with the time its last set was logged (null = sets carry no times). */
    data class Finished(val session: LiftSessionRow, val lastSetTs: Long?)

    data class Fix(val session: LiftSessionRow, val endTs: Long)

    /** The sessions with no workout covering them, each with the end time its workout should get. */
    fun plan(sessions: List<Finished>, workouts: List<WorkoutRow>): List<Fix> = sessions.mapNotNull { (s, last) ->
        val end = s.endTs ?: return@mapNotNull null
        val realEnd = if (last != null && last > s.startTs && end - last > FORGOTTEN_SEC) last else end
        if (realEnd - s.startTs < MIN_SEC) return@mapNotNull null
        val covered = workouts.any { w ->
            val overlap = minOf(w.endTs, realEnd) - maxOf(w.startTs, s.startTs)
            overlap * 2 > minOf(w.endTs - w.startTs, realEnd - s.startTs)
        }
        if (covered) null else Fix(s, realEnd)
    }

    /** Returns how many workouts were restored. Heart rate, strain and calories come from the strap's stored readings. */
    suspend fun runOnce(context: Context, repo: WhoopRepository, deviceId: String, restingHr: Int?): Int {
        val prefs = NoopPrefs.of(context)
        if (prefs.getBoolean(DONE, false)) return 0
        val store = TargetLiftStore.from(context)
        val finished = store.recentSessions(deviceId, 500).map { s -> Finished(s, store.sets(s.id).mapNotNull { it.endTs }.maxOrNull()) }
        val fixes = if (finished.isEmpty()) emptyList() else {
            val from = finished.minOf { it.session.startTs } - 86_400L
            plan(finished, repo.workoutsUnion(deviceId, from, System.currentTimeMillis() / 1000L))
        }
        val profile = ProfileStore.from(context)
        val rows = fixes.map { (s, end) ->
            val hr = repo.hrSamplesUnion(deviceId, s.startTs, end, 50_000)
            // Same rule as a live save: readings covering under half the session can't stand for it.
            val scored = if (hr.size * 2L < end - s.startTs) null else ManualWorkoutRescore.scored(
                hr, profile.toUserProfile(), profile.hrMax.toDouble(), restingHr?.toDouble(), NoopPrefs.effortMethod(context),
            )
            WorkoutRow(
                deviceId = deviceId, startTs = s.startTs, endTs = end, sport = TargetLift.SPORT, source = "manual",
                durationS = (end - s.startTs).toDouble(), energyKcal = scored?.kcal,
                avgHr = scored?.avgHr, maxHr = scored?.maxHr, strain = scored?.strain,
            )
        }
        if (rows.isNotEmpty()) repo.upsertWorkouts(rows)
        fixes.filter { it.endTs != it.session.endTs }.forEach { store.finishSession(it.session.id, it.endTs) }
        prefs.edit().putBoolean(DONE, true).apply()
        return rows.size
    }
}
