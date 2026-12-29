package com.noop.data

import android.content.Context
import com.noop.ui.NoopPrefs
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * Fork: the logic behind lifting Phase 2 (set types, records, progression, plates, rest, supersets,
 * weekly muscle counts). Pure where possible, so `TargetLiftPlusTest` covers it without a database.
 *
 * Nothing here needs a schema change: set types ride on upstream's `isWarmup` and `note` columns,
 * rest uses `liftProgramItem.restSec` / `liftSet.restSec`, and supersets live in a pref.
 */
object TargetLiftPlus {

    // MARK: - Set types

    /** A set's kind. Warm-ups use upstream's `isWarmup`; drop sets and sets to failure are marked in the
     *  set's note with a readable phrase, so a `.noopbak` restored on an iPhone still says what they were. */
    enum class SetType(val letter: String, val label: String) {
        WORKING("", "Working set"), WARMUP("W", "Warm-up"), DROP("D", "Drop set"), FAILURE("F", "To failure");
    }

    const val NOTE_DROP = "Drop set"
    const val NOTE_FAILURE = "To failure"

    fun typeOf(set: LiftSetEntity): SetType = typeOf(set.isWarmup, set.note)

    fun typeOf(isWarmup: Boolean, note: String?): SetType = when {
        isWarmup -> SetType.WARMUP
        note == NOTE_DROP -> SetType.DROP
        note == NOTE_FAILURE -> SetType.FAILURE
        else -> SetType.WORKING
    }

    /** The set with [type] applied; a note that is not a type marker is kept. */
    fun withType(set: LiftSetEntity, type: SetType): LiftSetEntity {
        val keptNote = set.note?.takeIf { it != NOTE_DROP && it != NOTE_FAILURE }
        return set.copy(
            isWarmup = type == SetType.WARMUP,
            note = when (type) {
                SetType.DROP -> NOTE_DROP
                SetType.FAILURE -> NOTE_FAILURE
                else -> keptNote
            },
        )
    }

    // MARK: - Personal records

    /** The bests a set is measured against: heaviest weight, best estimated 1-rep max, best weight × reps. */
    data class Records(val maxWeightKg: Double? = null, val bestE1rmKg: Double? = null, val bestSetVolumeKg: Double? = null) {
        val isEmpty: Boolean get() = maxWeightKg == null && bestE1rmKg == null && bestSetVolumeKg == null
    }

    enum class PrKind(val label: String) { WEIGHT("Heaviest weight"), E1RM("Best est. 1-rep max"), VOLUME("Best set (weight × reps)") }

    private fun counts(s: LiftSetEntity) = !s.isWarmup && (s.reps ?: 0) > 0 && (s.weightKg ?: 0.0) > 0.0

    fun records(sets: List<LiftSetEntity>): Records {
        val ok = sets.filter(::counts)
        if (ok.isEmpty()) return Records()
        return Records(
            maxWeightKg = ok.maxOf { it.weightKg!! },
            bestE1rmKg = ok.mapNotNull { TargetLift.estimatedOneRepMaxKg(it.weightKg, it.reps) }.maxOrNull(),
            bestSetVolumeKg = ok.maxOf { it.weightKg!! * it.reps!! },
        )
    }

    /** Which records [set] beats. Nothing with no history: a first session sets the baseline, not a wall of PRs. */
    fun newRecords(set: LiftSetEntity, prior: Records): List<PrKind> {
        if (prior.isEmpty || !counts(set)) return emptyList()
        val w = set.weightKg!!
        val out = ArrayList<PrKind>()
        val eps = 1e-6
        if (prior.maxWeightKg != null && w > prior.maxWeightKg + eps) out += PrKind.WEIGHT
        val e = TargetLift.estimatedOneRepMaxKg(set.weightKg, set.reps)
        if (e != null && prior.bestE1rmKg != null && e > prior.bestE1rmKg + eps) out += PrKind.E1RM
        if (prior.bestSetVolumeKg != null && w * set.reps!! > prior.bestSetVolumeKg + eps) out += PrKind.VOLUME
        return out
    }

    /** Fold a newly logged set into [r], so the next set is measured against it too. */
    fun plus(r: Records, set: LiftSetEntity): Records {
        if (!counts(set)) return r
        val w = set.weightKg!!
        return Records(
            maxWeightKg = maxOf(r.maxWeightKg ?: 0.0, w),
            bestE1rmKg = listOfNotNull(r.bestE1rmKg, TargetLift.estimatedOneRepMaxKg(set.weightKg, set.reps)).maxOrNull(),
            bestSetVolumeKg = maxOf(r.bestSetVolumeKg ?: 0.0, w * set.reps!!),
        )
    }

    /**
     * This session's records worked out again from [base] (the history before it) after a logged set was
     * corrected or undone: the new running records, and which records each set (by id) beat when it was done.
     */
    fun replay(base: Records, done: List<LiftSetEntity>, hadHistory: Boolean): Pair<Records, Map<String, List<PrKind>>> {
        var r = base
        val prs = HashMap<String, List<PrKind>>()
        for (s in done.sortedWith(compareBy({ it.endTs ?: 0L }, { it.ord }))) {
            if (hadHistory) prs[s.id] = newRecords(s, r)
            r = plus(r, s)
        }
        return r to prs
    }

    // MARK: - Progression

    /**
     * Double progression: when every working set last time reached the target reps at one weight, suggest
     * that weight plus one step (5 lb, or 2.5 kg). Null when there is no target, no history, or a set fell short.
     */
    fun suggestedWeightKg(lastTime: List<LiftSetEntity>, targetReps: Int?, pounds: Boolean): Double? {
        val target = targetReps?.takeIf { it > 0 } ?: return null
        val worked = lastTime.filter(::counts)
        if (worked.isEmpty()) return null
        val weight = worked.first().weightKg!!
        if (worked.any { kotlin.math.abs(it.weightKg!! - weight) > 0.01 }) return null
        if (worked.any { it.reps!! < target }) return null
        return if (pounds) TargetLift.toKg(TargetLift.toDisplay(weight, true) + 5.0, true) else weight + 2.5
    }

    // MARK: - Plates

    data class PlateLoad(val perSide: List<Double>, val leftover: Double)

    val PLATES_LB = listOf(45.0, 35.0, 25.0, 10.0, 5.0, 2.5)
    val PLATES_KG = listOf(25.0, 20.0, 15.0, 10.0, 5.0, 2.5, 1.25)

    /** Plates for each side to make [total] on a [bar] (both in the display unit), heaviest first. */
    fun plates(total: Double, bar: Double, available: List<Double>): PlateLoad {
        var side = (total - bar) / 2.0
        if (side <= 0) return PlateLoad(emptyList(), 0.0)
        val out = ArrayList<Double>()
        for (p in available.sortedDescending()) {
            val n = floor((side + 1e-6) / p).toInt()
            repeat(n) { out += p }
            side -= n * p
        }
        return PlateLoad(out, ((side * 2) * 100).roundToInt() / 100.0)
    }

    // MARK: - Rest

    private const val PREF_REST = "target.restSec"
    const val DEFAULT_REST_SEC = 90

    fun defaultRest(context: Context): Int = NoopPrefs.of(context).getInt(PREF_REST, DEFAULT_REST_SEC)
    fun setDefaultRest(context: Context, sec: Int) = NoopPrefs.of(context).edit().putInt(PREF_REST, sec.coerceIn(0, 900)).apply()

    fun formatClock(sec: Long): String = "%d:%02d".format(sec / 60, sec % 60)

    // MARK: - Set timing (Start / Stop)

    /** A set's timed length (Start to Stop), or null for a set logged without timing. */
    fun setSec(set: LiftSetEntity): Long? {
        val s = set.startTs ?: return null
        val e = set.endTs ?: return null
        return (e - s).takeIf { it >= 0 }
    }

    /**
     * Total time spent in sets this session ("Exercise" on the live strip): every timed set's length plus
     * the set running now ([runningStartMs], null when none) up to [nowMs]. Untimed sets add nothing.
     */
    fun exerciseSec(sets: List<LiftSetEntity>, runningStartMs: Long?, nowMs: Long): Long {
        val logged = sets.sumOf { setSec(it) ?: 0L }
        val running = runningStartMs?.let { ((nowMs - it) / 1000L).coerceAtLeast(0) } ?: 0L
        return logged + running
    }

    /** The set being timed now, kept in prefs so a relaunch mid-set picks the clock back up. */
    data class RunningSet(val sessionId: String, val exercise: String, val setIndex: Int, val startMs: Long) {
        fun encode() = listOf(sessionId, startMs.toString(), setIndex.toString(), exercise).joinToString("|")

        companion object {
            /** Exercise goes last, so a name containing "|" still decodes. */
            fun decode(s: String?): RunningSet? {
                val p = s?.split("|", limit = 4) ?: return null
                if (p.size != 4) return null
                val start = p[1].toLongOrNull() ?: return null
                val idx = p[2].toIntOrNull() ?: return null
                return RunningSet(p[0], p[3], idx, start)
            }
        }
    }

    private const val PREF_RUNNING = "target.runningSet"

    fun runningSet(context: Context): RunningSet? = RunningSet.decode(NoopPrefs.of(context).getString(PREF_RUNNING, null))
    fun saveRunningSet(context: Context, r: RunningSet?) =
        NoopPrefs.of(context).edit().apply { if (r == null) remove(PREF_RUNNING) else putString(PREF_RUNNING, r.encode()) }.apply()

    // MARK: - Supersets

    private const val PREF_SUPERSETS = "target.supersets"

    fun programKey(programId: String) = "p:$programId"
    fun sessionKey(sessionId: String) = "s:$sessionId"

    /** Superset groups saved under [key]: each a list of exercise names done back to back. */
    fun supersets(context: Context, key: String): List<List<String>> {
        val raw = NoopPrefs.of(context).getString(PREF_SUPERSETS, null) ?: return emptyList()
        return runCatching {
            val arr = JSONObject(raw).optJSONArray(key) ?: return emptyList()
            (0 until arr.length()).map { i -> arr.getJSONArray(i).let { g -> (0 until g.length()).map { g.getString(it) } } }
        }.getOrDefault(emptyList())
    }

    fun saveSupersets(context: Context, key: String, groups: List<List<String>>) {
        val prefs = NoopPrefs.of(context)
        val o = runCatching { JSONObject(prefs.getString(PREF_SUPERSETS, null) ?: "{}") }.getOrDefault(JSONObject())
        val clean = groups.filter { it.size >= 2 }
        if (clean.isEmpty()) o.remove(key) else o.put(key, JSONArray(clean.map { JSONArray(it) }))
        prefs.edit().putString(PREF_SUPERSETS, o.toString()).apply()
    }

    /** Each line's superset number (0, 1, …) or null, for [names] in order. A group only counts where its
     *  exercises sit next to each other, so reordering a routine quietly undoes it rather than splitting it. */
    fun groupIndexes(names: List<String>, groups: List<List<String>>): List<Int?> {
        val out = MutableList<Int?>(names.size) { null }
        var next = 0
        var i = 0
        while (i < names.size) {
            val g = groups.firstOrNull { grp -> grp.any { it.equals(names[i], true) } }
            if (g == null) { i++; continue }
            var j = i
            while (j < names.size && g.any { it.equals(names[j], true) }) j++
            if (j - i >= 2) { for (k in i until j) out[k] = next; next++ }
            i = maxOf(j, i + 1)
        }
        return out
    }

    /** Link line [index] with the next one (joining its group), or unlink it if it is already grouped. */
    fun toggleSuperset(names: List<String>, groups: List<List<String>>, index: Int): List<List<String>> {
        val idx = groupIndexes(names, groups)
        val mine = idx.getOrNull(index)
        if (mine != null) {
            val members = names.filterIndexed { i, _ -> idx[i] == mine }
            val rest = members.filterNot { it.equals(names[index], true) }
            return groups.filterNot { g -> g.any { n -> members.any { it.equals(n, true) } } } + listOf(rest).filter { it.size >= 2 }
        }
        val nextName = names.getOrNull(index + 1) ?: return groups
        val nextGroup = idx.getOrNull(index + 1)
        if (nextGroup != null) {
            val members = names.filterIndexed { i, _ -> idx[i] == nextGroup }
            return groups.filterNot { g -> g.any { n -> members.any { it.equals(n, true) } } } + listOf(listOf(names[index]) + members)
        }
        return groups + listOf(listOf(names[index], nextName))
    }

    /** True when a set on line [index] should start the rest timer: not mid-superset. */
    fun restsAfter(index: Int, groupIdx: List<Int?>): Boolean {
        val g = groupIdx.getOrNull(index) ?: return true
        return groupIdx.getOrNull(index + 1) != g
    }

    // MARK: - Weekly muscle counts

    /**
     * Working sets per muscle group: the main muscle's group counts 1, each other group a secondary
     * muscle falls in counts 0.5 (upstream's direct/indirect split), at most once per group per set.
     * [musclesOf] gives an exercise's current tags, used for sets logged before muscles were snapshotted.
     */
    fun groupSets(
        sets: List<LiftSetEntity>,
        musclesOf: (String) -> Pair<LiftMuscle?, List<LiftMuscle>>,
    ): Map<TargetExercises.Group, Double> {
        val out = LinkedHashMap<TargetExercises.Group, Double>()
        for (s in sets) {
            if (s.isWarmup || (s.reps ?: 0) <= 0) continue
            val snap = LiftMuscle.fromRaw(s.primaryMuscle)
            val (primary, secondary) = if (snap != null) snap to LiftMuscle.decodeList(s.secondaryMuscles) else musclesOf(s.exercise)
            val pg = primary?.let { TargetExercises.groupOf(it) }
            if (pg != null) out[pg] = (out[pg] ?: 0.0) + 1.0
            secondary.map { TargetExercises.groupOf(it) }.toSet().filter { it != pg }
                .forEach { g -> out[g] = (out[g] ?: 0.0) + 0.5 }
        }
        return out
    }
}
