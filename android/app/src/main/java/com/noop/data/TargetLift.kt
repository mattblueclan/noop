package com.noop.data

import android.content.Context
import com.noop.ui.NoopPrefs
import java.util.UUID
import kotlin.math.roundToInt

/**
 * Fork: Target's lifting logger (FORK.md, "Lifting logger"; plan in docs/fork/LIFTING_PLAN.md).
 *
 * Routines ("Chest Day") with exercises, each with target sets × reps × weight; a session runs a
 * routine as a list of sets, pre-filled with what was lifted last time. Everything is stored in
 * upstream's Lift Log tables (`LiftEntities.kt`), so the data stays readable by upstream's own Lift Log
 * if it ever reaches Android. A session pairs with the normal strap workout through the natural key
 * (deviceId, startTs, sport), so heart rate and Strain come from the strap as for any workout; the
 * lifting figures never change Strain.
 *
 * This file is the pure part (units, pre-fill, volume, bests: unit-tested in TargetLiftTest) plus
 * [TargetLiftStore], the thin database layer over [TargetLiftDao].
 */
object TargetLift {

    /** The sport every lifting session is recorded as (Target's one-tap Weightlifting). */
    const val SPORT = "Weightlifting"

    const val LB_PER_KG = 2.2046226218

    private const val PREF_UNIT = "target.liftUnit"

    /** Weight unit for lifting: pounds unless the user switched to kilograms. Storage is always kg. */
    fun usesPounds(context: Context): Boolean = NoopPrefs.of(context).getString(PREF_UNIT, "lb") != "kg"

    fun setUsesPounds(context: Context, pounds: Boolean) {
        NoopPrefs.of(context).edit().putString(PREF_UNIT, if (pounds) "lb" else "kg").apply()
    }

    /** A stored kg weight in the display unit, rounded to 0.1 so 100 lb round-trips as 100, not 99.99. */
    fun toDisplay(kg: Double, pounds: Boolean): Double {
        val v = if (pounds) kg * LB_PER_KG else kg
        return (v * 10).roundToInt() / 10.0
    }

    fun toKg(display: Double, pounds: Boolean): Double = if (pounds) display / LB_PER_KG else display

    /** "185" or "92.5": no trailing ".0". */
    fun formatNumber(v: Double): String =
        if (v == Math.floor(v)) v.toLong().toString() else ((v * 10).roundToInt() / 10.0).toString()

    fun formatWeight(kg: Double?, pounds: Boolean): String =
        kg?.let { formatNumber(toDisplay(it, pounds)) } ?: "–"

    /** Parse a typed weight or rep count; blank or junk is null. Accepts a comma as decimal mark. */
    fun parse(text: String): Double? = text.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it >= 0 }

    // MARK: - Pre-fill

    /** What to suggest for one set: weight (kg) and reps. */
    data class Hint(val weightKg: Double?, val reps: Int?)

    /**
     * The suggestion for set [setIndex] (1-based) of an exercise: the same set from last time; past
     * last time's count, its final set; with no history, the routine's targets.
     */
    fun hintFor(setIndex: Int, lastTime: List<LiftSetEntity>, targetWeightKg: Double?, targetReps: Int?): Hint {
        val worked = lastTime.filter { !it.isWarmup && (it.reps ?: 0) > 0 }.sortedBy { it.setIndex }
        val prior = worked.firstOrNull { it.setIndex == setIndex } ?: worked.lastOrNull()
        return if (prior != null) Hint(prior.weightKg, prior.reps) else Hint(targetWeightKg, targetReps)
    }

    /** "185 × 8, 185 × 8, 175 × 7": last time's working sets in the display unit. */
    fun summary(sets: List<LiftSetEntity>, pounds: Boolean): String =
        sets.filter { !it.isWarmup && (it.reps ?: 0) > 0 }.sortedBy { it.setIndex }
            .joinToString(", ") { s ->
                if (s.weightKg == null || s.weightKg == 0.0) "${s.reps} reps"
                else "${formatWeight(s.weightKg, pounds)} × ${s.reps}"
            }

    // MARK: - Figures (all redoable by hand)

    /** Volume load, kg: Σ weight × reps over performed working sets. Null when nothing qualifies. */
    fun volumeKg(sets: List<LiftSetEntity>): Double? {
        val counted = sets.filter { !it.isWarmup && (it.reps ?: 0) > 0 && (it.weightKg ?: 0.0) > 0.0 }
        if (counted.isEmpty()) return null
        return counted.sumOf { it.weightKg!! * it.reps!! }
    }

    /** Estimated one-rep max, kg (Epley): w × (1 + reps/30); a single is itself. Reps above 12 are too
     *  far from a single to estimate from, so they return null. */
    fun estimatedOneRepMaxKg(weightKg: Double?, reps: Int?): Double? {
        val w = weightKg ?: return null
        val r = reps ?: return null
        if (w <= 0.0 || r <= 0 || r > 12) return null
        return if (r == 1) w else w * (1.0 + r / 30.0)
    }

    /** The best set of a list: highest estimated 1RM, else heaviest weight, else most reps. */
    fun bestSet(sets: List<LiftSetEntity>): LiftSetEntity? =
        sets.filter { !it.isWarmup && (it.reps ?: 0) > 0 }.maxWithOrNull(
            compareBy<LiftSetEntity>({ estimatedOneRepMaxKg(it.weightKg, it.reps) ?: 0.0 }, { it.weightKg ?: 0.0 }, { it.reps ?: 0 })
        )

    fun newId(): String = UUID.randomUUID().toString()

    /** Routines most-used first (sessions in the window), then most recently run, then most recently edited. */
    fun rankRoutines(routines: List<LiftProgramRow>, use: List<TargetRoutineUse>): List<LiftProgramRow> {
        val byId = use.associateBy { it.id }
        return routines.sortedWith(
            compareByDescending<LiftProgramRow> { byId[it.id]?.count ?: 0 }
                .thenByDescending { byId[it.id]?.lastTs ?: 0L }
                .thenByDescending { it.updatedAt }
        )
    }
}

/** One exercise line of a routine as the editor works with it (targets in kg). */
data class TargetRoutineLine(
    val exercise: String,
    val sets: Int = 3,
    val reps: Int? = 10,
    val weightKg: Double? = null,
    /** Rest after each set, seconds; null = the default (TargetLiftPlus.defaultRest). */
    val restSec: Int? = null,
)

/** The thin database layer for the lifting logger. Every call is a short transaction-free write or read. */
class TargetLiftStore(private val dao: TargetLiftDao) {

    companion object {
        fun from(context: Context) = TargetLiftStore(WhoopDatabase.get(context).targetLiftDao())

        private const val STARTERS_DONE = "target.liftStarters.v1"

        val STARTERS: List<Pair<String, List<Pair<String, Int>>>> = listOf(
            "Chest Day" to listOf("Bench press" to 10, "Incline dumbbell press" to 10, "Chest fly" to 12, "Push-up" to 15),
            "Back Day" to listOf("Pull-up" to 8, "Barbell row" to 10, "Lat pulldown" to 10, "Seated cable row" to 12),
            "Leg Day" to listOf("Squat" to 8, "Romanian deadlift" to 10, "Leg press" to 12, "Calf raise" to 15),
            "Shoulder Day" to listOf("Overhead press" to 8, "Lateral raise" to 12, "Rear delt fly" to 12, "Shrug" to 12),
            "Arm Day" to listOf("Barbell curl" to 10, "Triceps pushdown" to 12, "Hammer curl" to 12, "Skull crusher" to 10),
        )
    }

    private fun now() = System.currentTimeMillis() / 1000L

    suspend fun routines(deviceId: String) = dao.programs(deviceId)

    /** Routines ranked for Today's Start Workout grid: most-run in the last year first. */
    suspend fun rankedRoutines(deviceId: String): List<LiftProgramRow> =
        TargetLift.rankRoutines(dao.programs(deviceId), dao.routineUse(deviceId, now() - 365L * 86_400L))

    /**
     * Routines in smart order for Today's Start Workout grid (TargetSmartPick.rankRoutines): rotation,
     * weekday, time of day, place, and muscles still resting. Returns each routine with its pick (score, short reason, detail).
     */
    suspend fun smartRoutines(
        deviceId: String,
        now: java.time.ZonedDateTime,
        here: TargetSmartPick.Place?,
        places: (List<TargetSmartPick.Event>) -> List<TargetSmartPick.Event> = { it },
        lowRecovery: Boolean = false,
    ): List<Pair<LiftProgramRow, TargetSmartPick.Pick>> {
        val routines = dao.programs(deviceId)
        if (routines.isEmpty()) return emptyList()
        val since = now.toEpochSecond() - 365L * 86_400L
        val sessions = places(dao.routineSessions(deviceId, since).map { TargetSmartPick.Event(it.id, it.ts) }).groupBy { it.name }
        val muscles = dao.routineMuscles(deviceId).groupBy({ it.id }, { it.muscle })
        val last = dao.musclesLastWorked(deviceId, now.toEpochSecond() - 7L * 86_400L).associate { it.muscle to it.ts }
        val ranked = TargetSmartPick.rankRoutines(
            routines.map { TargetSmartPick.Routine(it.id, sessions[it.id].orEmpty(), muscles[it.id].orEmpty().toSet()) },
            last, now, here, lowRecovery,
        )
        val byId = routines.associateBy { it.id }
        // Never-run routines keep the old order among themselves (most recently edited first).
        return ranked.mapNotNull { p -> byId[p.name]?.let { it to p } }
            .sortedWith(compareByDescending<Pair<LiftProgramRow, TargetSmartPick.Pick>> { it.second.score }.thenByDescending { it.first.updatedAt })
    }

    suspend fun routineLines(programId: String): List<TargetRoutineLine> =
        dao.programItems(programId).map {
            TargetRoutineLine(it.exercise, it.targetSets ?: 3, it.targetRepsLow, it.targetWeightKg, it.restSec)
        }

    /** Create or replace a routine and its lines; returns its id. */
    suspend fun saveRoutine(deviceId: String, id: String?, name: String, lines: List<TargetRoutineLine>): String {
        val ts = now()
        val existing = id?.let { dao.program(it) }
        val pid = existing?.id ?: TargetLift.newId()
        dao.upsertProgram(
            LiftProgramRow(
                id = pid, deviceId = deviceId, name = name.trim(), note = existing?.note,
                createdAt = existing?.createdAt ?: ts, updatedAt = ts, archived = false,
            )
        )
        dao.deleteProgramItems(pid)
        dao.upsertProgramItems(
            lines.filter { it.exercise.isNotBlank() }.mapIndexed { i, l ->
                LiftProgramItemRow(
                    id = TargetLift.newId(), deviceId = deviceId, programId = pid, ord = i,
                    exercise = l.exercise.trim(), targetSets = l.sets.coerceIn(1, 20),
                    targetRepsLow = l.reps, targetRepsHigh = l.reps, targetWeightKg = l.weightKg, restSec = l.restSec,
                )
            }
        )
        lines.forEach { if (it.exercise.isNotBlank()) rememberExercise(deviceId, it.exercise.trim(), null) }
        return pid
    }

    /**
     * Starter routines for an install with none yet (Chest / Back / Leg / Shoulder / Arm Day, four common
     * exercises each, 3 sets, weights left blank for the first session to fill in). Runs once per install
     * (pref `target.liftStarters.v1`), so deleting a starter never brings it back. Ordered so Chest, Back
     * and Leg Day lead Today's Start Workout grid until real use reorders it.
     */
    suspend fun seedStarterRoutines(context: Context, deviceId: String) {
        val prefs = NoopPrefs.of(context)
        if (prefs.getBoolean(STARTERS_DONE, false)) return
        prefs.edit().putBoolean(STARTERS_DONE, true).apply()
        if (dao.programs(deviceId).isNotEmpty()) return
        val ts = now()
        STARTERS.forEachIndexed { i, (name, lines) ->
            val pid = TargetLift.newId()
            dao.upsertProgram(LiftProgramRow(id = pid, deviceId = deviceId, name = name, createdAt = ts - i, updatedAt = ts - i))
            dao.upsertProgramItems(lines.mapIndexed { j, (exercise, reps) ->
                LiftProgramItemRow(
                    id = TargetLift.newId(), deviceId = deviceId, programId = pid, ord = j, exercise = exercise,
                    targetSets = 3, targetRepsLow = reps, targetRepsHigh = reps, targetWeightKg = null,
                )
            })
            lines.forEach { (exercise, _) -> rememberExercise(deviceId, exercise, null) }
        }
    }

    /** Archive (not delete) so past sessions keep their routine name. */
    suspend fun deleteRoutine(id: String) = dao.archiveProgram(id, now())

    suspend fun exerciseNames(deviceId: String): List<String> = dao.exercises(deviceId).map { it.name }

    suspend fun rememberExercise(deviceId: String, name: String, usedTs: Long?) {
        dao.insertExerciseIfNew(LiftExerciseRow(id = TargetLift.newId(), deviceId = deviceId, name = name, createdAt = now()))
        if (usedTs != null) dao.touchExercise(deviceId, name, usedTs)
    }

    suspend fun startSession(deviceId: String, startTs: Long, programId: String?, programName: String?): LiftSessionRow {
        val row = LiftSessionRow(
            id = TargetLift.newId(), deviceId = deviceId, startTs = startTs, sport = TargetLift.SPORT,
            programId = programId, programName = programName,
        )
        dao.insertSession(row)
        return row
    }

    suspend fun openSession(deviceId: String) = dao.openSession(deviceId)
    suspend fun session(id: String) = dao.session(id)
    suspend fun program(id: String) = dao.program(id)

    /** Close a session; one with no sets logged is deleted instead (nothing was recorded). */
    suspend fun finishSession(id: String, endTs: Long = now()) {
        if (dao.setsForSession(id).isEmpty()) dao.deleteSession(id) else dao.endSession(id, endTs)
    }

    suspend fun deleteSession(id: String) {
        dao.deleteSetsForSession(id)
        dao.deleteSession(id)
    }

    suspend fun saveSet(row: LiftSetEntity) {
        dao.upsertSet(row)
        rememberExercise(row.deviceId, row.exercise, row.endTs ?: now())
    }

    suspend fun deleteSet(id: String) = dao.deleteSet(id)
    suspend fun sets(sessionId: String) = dao.setsForSession(sessionId)
    suspend fun lastTime(deviceId: String, exercise: String, excludeSessionId: String) =
        dao.lastSetsFor(deviceId, exercise, excludeSessionId)
    suspend fun recentSessions(deviceId: String, limit: Int = 30) = dao.recentSessions(deviceId, limit)
    suspend fun history(deviceId: String, exercise: String) = dao.historyFor(deviceId, exercise)
    suspend fun setRoutineRest(programId: String, exercise: String, sec: Int?) = dao.setRoutineRest(programId, exercise, sec)
    suspend fun sessionsBetween(deviceId: String, from: Long, to: Long) = dao.sessionsBetween(deviceId, from, to)
    suspend fun setsForSessions(ids: List<String>) = if (ids.isEmpty()) emptyList() else dao.setsForSessions(ids)
    suspend fun insertSession(row: LiftSessionRow) = dao.insertSession(row)
    suspend fun setSessionRpe(id: String, rpe: Double?) = dao.setSessionRpe(id, rpe)

    /** Replace every set of [sessionId] with [sets] (editing a past session). */
    suspend fun replaceSets(sessionId: String, sets: List<LiftSetEntity>) {
        dao.deleteSetsForSession(sessionId)
        sets.forEach { dao.upsertSet(it) }
    }

    /** The lifting session paired with a workout (same deviceId and start second), if any. */
    suspend fun sessionForWorkout(deviceId: String, startTs: Long): LiftSessionRow? =
        dao.sessionsBetween(deviceId, startTs, startTs + 1).firstOrNull()
}
