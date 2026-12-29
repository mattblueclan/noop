package com.noop.ui

import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.CheckCircle
import android.content.Context
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.noop.analytics.WorkoutSport
import com.noop.data.LiftMuscle
import com.noop.data.TargetLiftLoad
import com.noop.data.LiftSessionRow
import com.noop.data.LiftSetEntity
import com.noop.data.TargetExerciseStore
import com.noop.data.TargetExercises
import com.noop.data.TargetLift
import com.noop.data.TargetLiftPlus
import com.noop.data.TargetLiftPlus.SetType
import com.noop.data.TargetLiftStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Fork: the running lifting session ([TargetLift], Phase 2 features in [TargetLiftPlus]).
 *
 * [TargetLiftController] owns the session above any screen, so closing the session screen only minimises
 * it: the workout keeps recording and Today shows "Chest Day in progress". Every completed set is written
 * to the database the moment it is ticked, so a crash or swipe-away loses nothing that was logged. On a
 * relaunch the session is rebuilt from the open `liftSession` row and its sets ([TargetLiftController.resume]).
 *
 * Phase 2: a rest timer that starts when a set is ticked (strap buzz + phone vibration at the end), a
 * "Previous" column, set types (warm-up, drop, to failure) and RPE, personal records flagged as they
 * happen, a progression suggestion, supersets, a plate calculator and a summary when the session ends.
 */
object TargetLiftController {

    data class Slot(
        val setIndex: Int,
        val hint: TargetLift.Hint,
        val weight: String = "",
        val reps: String = "",
        val done: LiftSetEntity? = null,
        val type: SetType = SetType.WORKING,
        val rpe: Double? = null,
        val prs: List<TargetLiftPlus.PrKind> = emptyList(),
    )

    data class Line(
        val exercise: String,
        val slots: List<Slot>,
        val lastTime: List<LiftSetEntity>,
        val targetWeightKg: Double? = null,
        val targetReps: Int? = null,
        val restSec: Int? = null,
        val records: TargetLiftPlus.Records = TargetLiftPlus.Records(),
        /** The records before this session, which [records] is worked out from. */
        val baseRecords: TargetLiftPlus.Records = TargetLiftPlus.Records(),
        val hadHistory: Boolean = false,
        val suggestedKg: Double? = null,
    )

    data class Live(val session: LiftSessionRow, val lines: List<Line>, val groups: List<List<String>> = emptyList()) {
        val doneSets: List<LiftSetEntity> get() = lines.flatMap { l -> l.slots.mapNotNull { it.done } }
        val title: String get() = session.programName ?: "Lifting"
        val groupIdx: List<Int?> get() = TargetLiftPlus.groupIndexes(lines.map { it.exercise }, groups)
    }

    data class Rest(val endsAtMs: Long, val totalSec: Int)

    data class Summary(
        val title: String,
        val startTs: Long,
        val durationSec: Long,
        val sets: Int,
        val volumeKg: Double?,
        val prs: List<Pair<String, TargetLiftPlus.PrKind>>,
        val groups: Map<TargetExercises.Group, Double>,
        val avgHr: Int?,
        val strain: Double?,
        val exercises: List<Pair<String, String>>,
        val sessionId: String = "",
        val sessionRpe: Double? = null,
        val lit: TargetMuscleArt.Lit = TargetMuscleArt.Lit(),
    ) {
        /** Phase 3: RPE × minutes, once the session is rated. */
        val muscularLoad: Double? get() = TargetLiftLoad.muscularLoad(sessionRpe, durationSec)
    }

    private val _live = MutableStateFlow<Live?>(null)
    val live: StateFlow<Live?> = _live.asStateFlow()
    private val _rest = MutableStateFlow<Rest?>(null)
    val rest: StateFlow<Rest?> = _rest.asStateFlow()
    private val _banner = MutableStateFlow<String?>(null)
    val banner: StateFlow<String?> = _banner.asStateFlow()
    private val _summary = MutableStateFlow<Summary?>(null)
    val summary: StateFlow<Summary?> = _summary.asStateFlow()
    /** The set being timed now (Start tapped, Stop not yet), or null. One at a time. */
    private val _running = MutableStateFlow<TargetLiftPlus.RunningSet?>(null)
    val running: StateFlow<TargetLiftPlus.RunningSet?> = _running.asStateFlow()

    private val lock = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var restJob: Job? = null
    private var bannerJob: Job? = null
    private var appContext: Context? = null
    /** Buzzes the strap when rest is over (set from the view model at start/resume; gated by the Workout haptic toggle). */
    private var strapBuzz: (() -> Unit)? = null

    private fun store(context: Context) = TargetLiftStore.from(context.applicationContext)
    private fun nowS() = System.currentTimeMillis() / 1000L

    private fun sport() = WorkoutSport.all.firstOrNull { it.name == TargetLift.SPORT } ?: WorkoutSport.default

    private fun attach(context: Context, vm: AppViewModel) {
        appContext = context.applicationContext
        strapBuzz = { vm.buzz(1, HapticPrefs.WORKOUT) }
    }

    private suspend fun line(
        context: Context, store: TargetLiftStore, deviceId: String, sessionId: String, exercise: String,
        sets: Int, targetReps: Int?, targetWeightKg: Double?, restSec: Int?,
    ): Line {
        val last = runCatching { store.lastTime(deviceId, exercise, sessionId) }.getOrDefault(emptyList())
        val history = runCatching { store.history(deviceId, exercise) }.getOrDefault(emptyList())
            .map { it.set }.filter { it.sessionId != sessionId }
        val pounds = TargetLift.usesPounds(context)
        val suggested = TargetLiftPlus.suggestedWeightKg(last, targetReps, pounds)
        val count = sets.coerceAtLeast(1)
        fun hint(i: Int): TargetLift.Hint {
            val h = TargetLift.hintFor(i, last, targetWeightKg, targetReps)
            return if (suggested != null) TargetLift.Hint(suggested, targetReps ?: h.reps) else h
        }
        return Line(
            exercise = exercise,
            slots = (1..count).map { Slot(it, hint(it)) },
            lastTime = last,
            targetWeightKg = targetWeightKg,
            targetReps = targetReps,
            restSec = restSec,
            records = TargetLiftPlus.records(history),
            baseRecords = TargetLiftPlus.records(history),
            hadHistory = history.any { (it.reps ?: 0) > 0 },
            suggestedKg = suggested,
        )
    }

    /** Start [programId]'s routine (null = an empty session) as a new Weightlifting workout. */
    suspend fun start(context: Context, vm: AppViewModel, programId: String?) = lock.withLock {
        if (vm.activeWorkout.value != null || _live.value != null) return@withLock
        attach(context, vm)
        _summary.value = null
        val store = store(context)
        val program = programId?.let { store.program(it) }
        val lines = programId?.let { store.routineLines(it) }.orEmpty()
        vm.startWorkout(sport(), gpsEnabled = false)
        val startTs = (vm.activeWorkout.value?.startMs ?: System.currentTimeMillis()) / 1000L
        val session = store.startSession(vm.deviceId, startTs, program?.id, program?.name)
        val groups = programId?.let { TargetLiftPlus.supersets(context, TargetLiftPlus.programKey(it)) }.orEmpty()
        TargetLiftPlus.saveSupersets(context, TargetLiftPlus.sessionKey(session.id), groups)
        _live.value = Live(
            session,
            lines.map { line(context, store, vm.deviceId, session.id, it.exercise, it.sets, it.reps, it.weightKg, it.restSec) },
            groups,
        )
    }

    /**
     * Rebuild the session after a relaunch: the open `liftSession` row that pairs with the running workout,
     * its routine's lines and the sets already logged. An open row with no workout behind it for over 12 h
     * is closed (the workout ended while the app was not running).
     */
    suspend fun resume(context: Context, vm: AppViewModel) = lock.withLock {
        if (_live.value != null) return@withLock
        val store = store(context)
        val open = runCatching { store.openSession(vm.deviceId) }.getOrNull() ?: return@withLock
        val active = vm.activeWorkout.value
        if (active == null || active.startMs / 1000L != open.startTs) {
            if (nowS() - open.startTs > 12 * 3600L) store.finishSession(open.id, open.startTs + 3600L)
            return@withLock
        }
        attach(context, vm)
        val done = store.sets(open.id)
        val planned = open.programId?.let { store.routineLines(it) }.orEmpty()
        val names = (planned.map { it.exercise } + done.map { it.exercise }).distinctBy { it.lowercase() }
        val lines = names.map { name ->
            val plan = planned.firstOrNull { it.exercise.equals(name, true) }
            val logged = done.filter { it.exercise.equals(name, true) }
            val count = maxOf(plan?.sets ?: 0, logged.maxOfOrNull { it.setIndex } ?: 0)
            val base = line(context, store, vm.deviceId, open.id, name, count, plan?.reps, plan?.weightKg, plan?.restSec)
            var records = base.records
            base.copy(slots = base.slots.map { s ->
                val d = logged.firstOrNull { it.setIndex == s.setIndex }
                if (d != null) records = TargetLiftPlus.plus(records, d)
                s.copy(done = d, type = d?.let { TargetLiftPlus.typeOf(it) } ?: s.type, rpe = d?.rpe ?: s.rpe)
            }).copy(records = records)
        }
        _live.value = Live(open, lines, TargetLiftPlus.supersets(context, TargetLiftPlus.sessionKey(open.id)))
        // A set that was being timed when the app was closed keeps its clock (from the saved Start time).
        val r = TargetLiftPlus.runningSet(context)
        val stillOpen = r != null && r.sessionId == open.id && lines.any { ln ->
            ln.exercise.equals(r.exercise, true) && ln.slots.any { it.setIndex == r.setIndex && it.done == null }
        }
        if (stillOpen) _running.value = r else setRunning(null)
    }

    private fun update(lineIdx: Int, change: (Line) -> Line) {
        val l = _live.value ?: return
        if (lineIdx !in l.lines.indices) return
        _live.value = l.copy(lines = l.lines.toMutableList().also { it[lineIdx] = change(it[lineIdx]) })
    }

    fun edit(lineIdx: Int, slotIdx: Int, weight: String? = null, reps: String? = null) = update(lineIdx) { line ->
        line.copy(slots = line.slots.toMutableList().also { s ->
            if (slotIdx in s.indices) s[slotIdx] = s[slotIdx].copy(weight = weight ?: s[slotIdx].weight, reps = reps ?: s[slotIdx].reps)
        })
    }

    /**
     * Log a set without timing it (the set menu's "Log without timing"): what was typed, or the grey
     * suggestion where nothing was. False when there are no reps.
     */
    suspend fun complete(context: Context, lineIdx: Int, slotIdx: Int, pounds: Boolean): Boolean = lock.withLock {
        completeLocked(context, lineIdx, slotIdx, pounds, startTs = null)
    }

    private fun setRunning(r: TargetLiftPlus.RunningSet?) {
        _running.value = r
        appContext?.let { TargetLiftPlus.saveRunningSet(it, r) }
    }

    private fun runningSlot(l: Live, r: TargetLiftPlus.RunningSet): Pair<Int, Int>? {
        val li = l.lines.indexOfFirst { it.exercise.equals(r.exercise, true) }.takeIf { it >= 0 } ?: return null
        val si = l.lines[li].slots.indexOfFirst { it.setIndex == r.setIndex }.takeIf { it >= 0 } ?: return null
        return li to si
    }

    /** Start timing a set. Ends any rest countdown. Ignored while another set is running or once it's logged. */
    suspend fun startSet(context: Context, lineIdx: Int, slotIdx: Int) = lock.withLock {
        appContext = context.applicationContext
        if (_running.value != null) return@withLock
        val l = _live.value ?: return@withLock
        val line = l.lines.getOrNull(lineIdx) ?: return@withLock
        val slot = line.slots.getOrNull(slotIdx) ?: return@withLock
        if (slot.done != null) return@withLock
        skipRest()
        setRunning(TargetLiftPlus.RunningSet(l.session.id, line.exercise, slot.setIndex, System.currentTimeMillis()))
    }

    /**
     * Stop the running set: log it with its Start time (so its length is kept), then the rest timer starts
     * as for a ticked set. False when it has no reps yet; the clock keeps running so nothing is lost.
     */
    suspend fun stopSet(context: Context, pounds: Boolean): Boolean = lock.withLock {
        val r = _running.value ?: return@withLock true
        val l = _live.value ?: run { setRunning(null); return@withLock true }
        val (li, si) = runningSlot(l, r) ?: run { setRunning(null); return@withLock true }
        val ok = completeLocked(context, li, si, pounds, startTs = r.startMs / 1000L)
        if (ok) setRunning(null)
        ok
    }

    /** Stop the clock without logging the set (started by mistake). */
    fun cancelSet() = setRunning(null)

    private suspend fun completeLocked(context: Context, lineIdx: Int, slotIdx: Int, pounds: Boolean, startTs: Long?): Boolean {
        val l = _live.value ?: return false
        val line = l.lines.getOrNull(lineIdx) ?: return false
        val slot = line.slots.getOrNull(slotIdx) ?: return false
        if (slot.done != null) return true
        val weightKg = TargetLift.parse(slot.weight)?.let { TargetLift.toKg(it, pounds) } ?: slot.hint.weightKg
        val reps = TargetLift.parse(slot.reps)?.toInt() ?: slot.hint.reps
        if (reps == null || reps <= 0) return false
        val store = store(context)
        // Muscles as the exercise is tagged now, snapshotted onto the set (upstream's LiftSetEntity contract).
        val (primary, secondary) = runCatching { TargetExerciseStore(context.applicationContext).musclesFor(l.session.deviceId, line.exercise) }
            .getOrDefault(null to null)
        val now = nowS()
        val row = TargetLiftPlus.withType(
            LiftSetEntity(
                id = TargetLift.newId(), deviceId = l.session.deviceId, sessionId = l.session.id,
                ord = l.doneSets.size, exercise = line.exercise, primaryMuscle = primary, secondaryMuscles = secondary,
                setIndex = slot.setIndex, weightKg = weightKg, reps = reps, rpe = slot.rpe,
                startTs = startTs?.coerceAtMost(now), endTs = now,
            ),
            slot.type,
        )
        store.saveSet(row)
        // The rest actually taken after the previous set is the gap to this one (upstream's restSec meaning):
        // to this set's Start when it was timed, else to when it was logged.
        val prev = l.doneSets.maxByOrNull { it.endTs ?: 0L }
        val begin = startTs?.coerceAtMost(now) ?: now
        val prevRest = prev?.endTs?.let { (begin - it).toInt() }?.takeIf { it in 1..1800 }
        if (prev != null && prevRest != null) {
            val updated = prev.copy(restSec = prevRest)
            store.saveSet(updated)
            replaceDone(updated)
        }
        val prs = if (line.hadHistory) TargetLiftPlus.newRecords(row, line.records) else emptyList()
        update(lineIdx) { ln ->
            ln.copy(
                slots = ln.slots.toMutableList().also { it[slotIdx] = slot.copy(done = row, prs = prs) },
                records = TargetLiftPlus.plus(ln.records, row),
            )
        }
        if (prs.isNotEmpty()) showBanner("New record · ${line.exercise}: ${prs.joinToString { it.label.lowercase() }}")
        if (TargetLiftPlus.restsAfter(lineIdx, l.groupIdx)) startRest(line.restSec ?: TargetLiftPlus.defaultRest(context))
        return true
    }

    private fun replaceDone(row: LiftSetEntity) {
        val l = _live.value ?: return
        _live.value = l.copy(lines = l.lines.map { ln ->
            ln.copy(slots = ln.slots.map { s -> if (s.done?.id == row.id) s.copy(done = row) else s })
        })
    }

    /** Un-tick a logged set; its numbers go back into the fields so they can be corrected. */
    suspend fun undo(context: Context, lineIdx: Int, slotIdx: Int, pounds: Boolean) = lock.withLock {
        val slot = _live.value?.lines?.getOrNull(lineIdx)?.slots?.getOrNull(slotIdx) ?: return@withLock
        val done = slot.done ?: return@withLock
        store(context).deleteSet(done.id)
        update(lineIdx) { ln ->
            ln.copy(slots = ln.slots.toMutableList().also {
                it[slotIdx] = slot.copy(
                    done = null, prs = emptyList(),
                    weight = done.weightKg?.let { kg -> TargetLift.formatWeight(kg, pounds) } ?: "",
                    reps = done.reps?.toString() ?: "",
                )
            }).rescored()
        }
    }

    private fun Line.rescored(): Line {
        val (records, prs) = TargetLiftPlus.replay(baseRecords, slots.mapNotNull { it.done }, hadHistory)
        return copy(records = records, slots = slots.map { s -> s.copy(prs = s.done?.let { prs[it.id] }.orEmpty()) })
    }

    /** Correct a logged set's numbers. Its time, place, type and the rest countdown are untouched. */
    suspend fun editDone(context: Context, lineIdx: Int, slotIdx: Int, weightKg: Double?, reps: Int?) = lock.withLock {
        val slot = _live.value?.lines?.getOrNull(lineIdx)?.slots?.getOrNull(slotIdx) ?: return@withLock
        val done = slot.done ?: return@withLock
        val row = done.copy(weightKg = weightKg, reps = reps)
        if (row == done) return@withLock
        store(context).saveSet(row)
        update(lineIdx) { ln ->
            ln.copy(slots = ln.slots.toMutableList().also { it[slotIdx] = slot.copy(done = row) }).rescored()
        }
    }

    /** Change a set's type (and its saved row, if it is already logged). */
    suspend fun setType(context: Context, lineIdx: Int, slotIdx: Int, type: SetType) = lock.withLock {
        val slot = _live.value?.lines?.getOrNull(lineIdx)?.slots?.getOrNull(slotIdx) ?: return@withLock
        val done = slot.done?.let { TargetLiftPlus.withType(it, type) }
        if (done != null) store(context).saveSet(done)
        update(lineIdx) { ln -> ln.copy(slots = ln.slots.toMutableList().also { it[slotIdx] = slot.copy(type = type, done = done) }) }
    }

    /** Set or clear a set's RPE (1–10). */
    suspend fun setRpe(context: Context, lineIdx: Int, slotIdx: Int, rpe: Double?) = lock.withLock {
        val slot = _live.value?.lines?.getOrNull(lineIdx)?.slots?.getOrNull(slotIdx) ?: return@withLock
        val done = slot.done?.copy(rpe = rpe)
        if (done != null) store(context).saveSet(done)
        update(lineIdx) { ln -> ln.copy(slots = ln.slots.toMutableList().also { it[slotIdx] = slot.copy(rpe = rpe, done = done) }) }
    }

    fun addSet(lineIdx: Int) = update(lineIdx) { ln ->
        val i = (ln.slots.maxOfOrNull { it.setIndex } ?: 0) + 1
        val base = TargetLift.hintFor(i, ln.lastTime, ln.targetWeightKg, ln.targetReps)
        val hint = if (ln.suggestedKg != null) TargetLift.Hint(ln.suggestedKg, ln.targetReps ?: base.reps) else base
        ln.copy(slots = ln.slots + Slot(i, hint))
    }

    /** Remove the last set if it hasn't been logged (a planned set that won't happen). */
    fun removeSet(lineIdx: Int) = update(lineIdx) { ln ->
        val r = _running.value
        val timing = r != null && r.exercise.equals(ln.exercise, true) && r.setIndex == ln.slots.last().setIndex
        if (ln.slots.size <= 1 || ln.slots.last().done != null || timing) ln else ln.copy(slots = ln.slots.dropLast(1))
    }

    suspend fun addExercise(context: Context, name: String) = lock.withLock {
        val l = _live.value ?: return@withLock
        val clean = name.trim()
        if (clean.isEmpty() || l.lines.any { it.exercise.equals(clean, true) }) return@withLock
        val store = store(context)
        store.rememberExercise(l.session.deviceId, clean, null)
        val ln = line(context, store, l.session.deviceId, l.session.id, clean, maxOf(1, line0Sets(l)), null, null, null)
        _live.value = l.copy(lines = l.lines + ln)
    }

    /** An exercise was renamed in the library (its logged sets already were): follow it in the running session. */
    fun renamed(oldName: String, newName: String) {
        val l = _live.value ?: return
        _live.value = l.copy(
            lines = l.lines.map { ln ->
                if (!ln.exercise.equals(oldName, ignoreCase = true)) ln
                else ln.copy(exercise = newName, slots = ln.slots.map { s -> s.copy(done = s.done?.copy(exercise = newName)) })
            },
            groups = l.groups.map { g -> g.map { if (it.equals(oldName, true)) newName else it } },
        )
        _running.value?.takeIf { it.exercise.equals(oldName, true) }?.let { setRunning(it.copy(exercise = newName)) }
    }

    /** Swap a line for another exercise, keeping its number of sets. Only before any of its sets is logged. */
    suspend fun swap(context: Context, lineIdx: Int, name: String): Boolean = lock.withLock {
        val l = _live.value ?: return@withLock false
        val old = l.lines.getOrNull(lineIdx) ?: return@withLock false
        val clean = name.trim()
        if (clean.isEmpty() || old.slots.any { it.done != null }) return@withLock false
        if (l.lines.filterIndexed { i, _ -> i != lineIdx }.any { it.exercise.equals(clean, true) }) return@withLock false
        val store = store(context)
        store.rememberExercise(l.session.deviceId, clean, null)
        val ln = line(context, store, l.session.deviceId, l.session.id, clean, old.slots.size, old.targetReps, null, old.restSec)
        val groups = l.groups.map { g -> g.map { if (it.equals(old.exercise, true)) clean else it } }
        _live.value = l.copy(lines = l.lines.toMutableList().also { it[lineIdx] = ln }, groups = groups)
        if (_running.value?.exercise?.equals(old.exercise, true) == true) setRunning(null)
        TargetLiftPlus.saveSupersets(context, TargetLiftPlus.sessionKey(l.session.id), groups)
        true
    }

    /** Join line [lineIdx] with the next one as a superset, or take it out of its superset. */
    fun toggleSuperset(context: Context, lineIdx: Int) {
        val l = _live.value ?: return
        val groups = TargetLiftPlus.toggleSuperset(l.lines.map { it.exercise }, l.groups, lineIdx)
        _live.value = l.copy(groups = groups)
        TargetLiftPlus.saveSupersets(context, TargetLiftPlus.sessionKey(l.session.id), groups)
    }

    /** Rest for [lineIdx]'s exercise from now on; saved to the routine when the session has one. */
    suspend fun setRestFor(context: Context, lineIdx: Int, sec: Int) {
        val l = _live.value ?: return
        val ln = l.lines.getOrNull(lineIdx) ?: return
        update(lineIdx) { it.copy(restSec = sec) }
        l.session.programId?.let { runCatching { store(context).setRoutineRest(it, ln.exercise, sec) } }
    }

    private fun line0Sets(l: Live) = l.lines.firstOrNull()?.slots?.size ?: 3

    // MARK: - Rest timer

    fun startRest(sec: Int, total: Int = sec) {
        restJob?.cancel()
        if (sec <= 0) { _rest.value = null; return }
        val r = Rest(System.currentTimeMillis() + sec * 1000L, maxOf(total, sec))
        _rest.value = r
        restJob = scope.launch {
            delay(sec * 1000L)
            if (_rest.value == r) { _rest.value = null; restOver() }
        }
    }

    fun adjustRest(deltaSec: Int) {
        val r = _rest.value ?: return
        val remaining = ((r.endsAtMs - System.currentTimeMillis()) / 1000L).toInt() + deltaSec
        if (remaining <= 0) skipRest() else startRest(remaining, r.totalSec)
    }

    fun skipRest() { restJob?.cancel(); _rest.value = null }

    private fun restOver() {
        strapBuzz?.invoke()
        val ctx = appContext ?: return
        runCatching {
            @Suppress("DEPRECATION")
            val v = ctx.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            v?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 250, 150, 250), -1))
        }
    }

    private fun showBanner(text: String) {
        bannerJob?.cancel()
        _banner.value = text
        bannerJob = scope.launch { delay(5000); _banner.value = null }
    }

    // MARK: - End

    /** [finish] on the controller's own scope: a rotation while it runs must not cancel it half-way. */
    fun finishNow(context: Context, vm: AppViewModel) { scope.launch { finish(context.applicationContext, vm) } }

    /** Finish: close the session, end (save) the workout and keep a summary to show. */
    suspend fun finish(context: Context, vm: AppViewModel) = lock.withLock {
        val l = _live.value ?: return@withLock
        val w = vm.activeWorkout.value
        val nowMs = System.currentTimeMillis()
        val items = runCatching { TargetExerciseStore(context.applicationContext).items(l.session.deviceId) }.getOrDefault(emptyList())
            .associateBy { it.name.lowercase() }
        val sets = l.doneSets
        val pounds = TargetLift.usesPounds(context)
        _summary.value = Summary(
            title = l.title,
            startTs = l.session.startTs,
            durationSec = w?.let { ((nowMs - it.startMs - it.pausedDurationMs) / 1000L).coerceAtLeast(0) } ?: (nowS() - l.session.startTs),
            sets = sets.count { !it.isWarmup && (it.reps ?: 0) > 0 },
            volumeKg = TargetLift.volumeKg(sets),
            prs = l.lines.flatMap { ln -> ln.slots.flatMap { s -> s.prs.map { ln.exercise to it } } }.distinct(),
            groups = TargetLiftPlus.groupSets(sets) { name ->
                items[name.lowercase()]?.let { it.primary to it.secondary } ?: (null to emptyList<LiftMuscle>())
            },
            avgHr = w?.avgHr?.takeIf { it > 0 },
            strain = w?.liveStrain,
            exercises = l.lines.mapNotNull { ln ->
                val done = ln.slots.mapNotNull { it.done }
                if (done.isEmpty()) null else ln.exercise to TargetLift.summary(done, pounds)
            },
            sessionId = l.session.id,
            lit = litOfSets(sets, items),
        )
        store(context).finishSession(l.session.id)
        skipRest()
        setRunning(null)
        _live.value = null
        vm.endWorkout()
    }

    fun dismissSummary() { _summary.value = null }

    /** Rate the finished session (Borg CR-10); null clears it. Saved straight away. */
    fun rateSession(context: Context, rpe: Double?) {
        val s = _summary.value ?: return
        _summary.value = s.copy(sessionRpe = rpe)
        scope.launch { runCatching { store(context).setSessionRpe(s.sessionId, rpe) } }
    }

    /** Throw the session away: its sets and the workout. */
    suspend fun discard(context: Context, vm: AppViewModel) = lock.withLock {
        val l = _live.value ?: return@withLock
        store(context).deleteSession(l.session.id)
        skipRest()
        setRunning(null)
        _live.value = null
        vm.discardWorkout()
    }

    /** The workout was ended or discarded from the live workout screen: close the lifting session too. */
    suspend fun workoutEnded(context: Context) = lock.withLock {
        val l = _live.value ?: return@withLock
        store(context).finishSession(l.session.id)
        skipRest()
        setRunning(null)
        _live.value = null
    }
}

/** Full-screen session sheet; [onClose] minimises (the session keeps running). */
@Composable
fun TargetLiftSessionDialog(vm: AppViewModel, onClose: () -> Unit) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        // As in FullScreen: the window stops above the gesture bar, so dim Today fully behind it.
        val window = (androidx.compose.ui.platform.LocalView.current.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window
        androidx.compose.runtime.SideEffect { window?.setDimAmount(1f) }
        TargetLiftSessionScreen(vm, onClose)
    }
}

/** Superset colours, cycled: design tokens only. */
@Composable
private fun groupColor(i: Int) = listOf(Palette.accent, Palette.metricAmber, Palette.statusPositive)[i % 3]

/** "45 min" or "1 h 05 m". */
internal fun durationLabel(sec: Long): String {
    val m = sec / 60
    return if (m >= 60) "%d h %02d m".format(m / 60, m % 60) else "$m min"
}

@Composable
private fun TargetLiftSessionScreen(vm: AppViewModel, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val live by TargetLiftController.live.collectAsStateWithLifecycle()
    val summary by TargetLiftController.summary.collectAsStateWithLifecycle()
    val rest by TargetLiftController.rest.collectAsStateWithLifecycle()
    val banner by TargetLiftController.banner.collectAsStateWithLifecycle()
    val running by TargetLiftController.running.collectAsStateWithLifecycle()
    val workout by vm.activeWorkout.collectAsStateWithLifecycle()
    val pounds = remember { TargetLift.usesPounds(context) }
    val unit = if (pounds) "lb" else "kg"
    val effortScale = remember { UnitPrefs.effortScale(context) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(500) } }
    var adding by remember { mutableStateOf(false) }
    var confirmFinish by remember { mutableStateOf(false) }
    var confirmDiscard by remember { mutableStateOf(false) }
    var noReps by remember { mutableStateOf<Boolean?>(null) } // true = from Stop (the clock keeps running)
    var swapping by remember { mutableStateOf<Int?>(null) }
    var editing by remember { mutableStateOf<Pair<TargetExercises.Item?, String>?>(null) }
    var cannotSwap by remember { mutableStateOf(false) }
    var plateFor by remember { mutableStateOf<Double?>(null) }
    var restFor by remember { mutableStateOf<Int?>(null) }

    val session = live
    if (session == null) {
        val s = summary
        if (s != null) {
            TargetLiftSummaryScreen(s, pounds, effortScale, onRate = { TargetLiftController.rateSession(context, it) }) { TargetLiftController.dismissSummary(); onClose() }
        } else {
            LaunchedEffect(Unit) { onClose() }
        }
        return
    }
    val groupIdx = session.groupIdx
    val muscles = rememberExerciseMuscles(vm.deviceId, session.lines.map { it.exercise } to (editing == null))

    Box(Modifier.fillMaxSize().background(Palette.surfaceBase)) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
            // Header: minimise, title, finish.
            Row(
                Modifier.fillMaxWidth().padding(horizontal = Metrics.space8, vertical = Metrics.space8),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onClose) {
                    Icon(Icons.Filled.KeyboardArrowDown, contentDescription = "Minimise", tint = Palette.textPrimary)
                }
                Text(session.title, style = NoopType.title2, color = Palette.textPrimary,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Button(onClick = { confirmFinish = true }) { Text("Finish") }
            }
            // Live strip: workout time, exercise time (all timed sets plus the one running), heart rate,
            // strain (on the user's scale, as on Today).
            val elapsed = workout?.let { ((now - it.startMs - it.pausedDurationMs) / 1000L).coerceAtLeast(0) } ?: 0L
            val hr = workout?.samples?.lastOrNull()?.bpm
            val exerciseSec = TargetLiftPlus.exerciseSec(session.doneSets, running?.startMs, now)
            Row(
                Modifier.fillMaxWidth().padding(horizontal = Metrics.screenPadding, vertical = Metrics.space4),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                LiveFigure("Time", TargetLiftPlus.formatClock(elapsed))
                LiveFigure("Exercise", TargetLiftPlus.formatClock(exerciseSec), highlight = running != null)
                LiveFigure("Heart rate", hr?.toString() ?: "–")
                LiveFigure("Strain", workout?.let { UnitFormatter.effortDisplay(it.liveStrain, effortScale) } ?: "–")
            }
            TargetSessionProgress(session.lines, Modifier.padding(horizontal = Metrics.screenPadding, vertical = Metrics.space4))
            banner?.let { b ->
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = Metrics.space16, vertical = Metrics.space4)
                        .clip(RoundedCornerShape(Metrics.cornerSm)).background(Palette.metricAmber.copy(alpha = 0.18f))
                        .padding(Metrics.space10),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Filled.EmojiEvents, contentDescription = null, tint = Palette.metricAmber, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(Metrics.space8))
                    Text(b, style = NoopType.subhead, color = Palette.textPrimary)
                }
            }
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(Metrics.space16),
                verticalArrangement = Arrangement.spacedBy(Metrics.gap),
            ) {
                if (session.lines.isEmpty()) {
                    item {
                        Text("No exercises yet. Add one below.", style = NoopType.subhead, color = Palette.textSecondary)
                    }
                }
                itemsIndexed(session.lines, key = { _, l -> l.exercise }) { li, line ->
                    val g = groupIdx.getOrNull(li)
                    val firstOfGroup = g != null && groupIdx.getOrNull(li - 1) != g
                    Column(verticalArrangement = Arrangement.spacedBy(Metrics.space4)) {
                        if (firstOfGroup) {
                            Text("Superset ${'A' + g!!} · no rest between", style = NoopType.caption, color = groupColor(g))
                        }
                        Row(Modifier.height(IntrinsicSize.Min)) {
                            if (g != null) {
                                Box(Modifier.width(4.dp).fillMaxHeight().clip(RoundedCornerShape(2.dp)).background(groupColor(g)))
                                Spacer(Modifier.width(Metrics.space6))
                            }
                            Box(Modifier.weight(1f)) {
                                ExerciseCard(
                                    picture = { TargetExerciseThumb(line.exercise, muscles) },
                                    line = line, pounds = pounds, unit = unit,
                                    inSuperset = g != null, hasNext = li < session.lines.size - 1,
                                    onEdit = { si, w, r -> TargetLiftController.edit(li, si, w, r) },
                                    runningSetIndex = running?.takeIf { it.exercise.equals(line.exercise, true) }?.setIndex,
                                    anyRunning = running != null,
                                    runningStartMs = running?.startMs,
                                    now = now,
                                    onUndo = { si -> scope.launch { TargetLiftController.undo(context, li, si, pounds) } },
                                    onEditDone = { si, kg, reps -> scope.launch { TargetLiftController.editDone(context, li, si, kg, reps) } },
                                    onStart = { si -> scope.launch { TargetLiftController.startSet(context, li, si) } },
                                    onStop = { scope.launch { if (!TargetLiftController.stopSet(context, pounds)) noReps = true } },
                                    onCancelTiming = { TargetLiftController.cancelSet() },
                                    onLogUntimed = { si ->
                                        scope.launch { if (!TargetLiftController.complete(context, li, si, pounds)) noReps = false }
                                    },
                                    onType = { si, t -> scope.launch { TargetLiftController.setType(context, li, si, t) } },
                                    onRpe = { si, r -> scope.launch { TargetLiftController.setRpe(context, li, si, r) } },
                                    onAddSet = { TargetLiftController.addSet(li) },
                                    onRemoveSet = { TargetLiftController.removeSet(li) },
                                    onSwap = { if (line.slots.any { it.done != null }) cannotSwap = true else swapping = li },
                                    onEditExercise = {
                                        scope.launch {
                                            val item = runCatching { TargetExerciseStore(context).items(vm.deviceId) }.getOrDefault(emptyList())
                                                .firstOrNull { it.name.equals(line.exercise, ignoreCase = true) }
                                            editing = item to line.exercise
                                        }
                                    },
                                    onSuperset = { TargetLiftController.toggleSuperset(context, li) },
                                    onPlates = {
                                        val slot = line.slots.firstOrNull { it.done == null } ?: line.slots.last()
                                        plateFor = TargetLift.parse(slot.weight)
                                            ?: (slot.done?.weightKg ?: slot.hint.weightKg)?.let { TargetLift.toDisplay(it, pounds) } ?: 0.0
                                    },
                                    onRest = { restFor = li },
                                )
                            }
                        }
                    }
                }
                item {
                    OutlinedButton(onClick = { adding = true }, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Filled.Add, contentDescription = null)
                        Spacer(Modifier.width(Metrics.space6))
                        Text("Add exercise")
                    }
                }
                item {
                    TextButton(onClick = { confirmDiscard = true }, modifier = Modifier.fillMaxWidth()) {
                        Text("Discard session", color = Palette.statusCritical)
                    }
                }
            }
            rest?.let { r -> RestBar(r, now) }
        }
    }

    if (adding) {
        TargetExercisePicker(
            deviceId = vm.deviceId,
            exclude = session.lines.map { it.exercise },
            onDismiss = { adding = false },
            onPick = { name -> adding = false; scope.launch { TargetLiftController.addExercise(context, name) } },
        )
    }
    swapping?.let { li ->
        TargetExercisePicker(
            deviceId = vm.deviceId,
            exclude = session.lines.map { it.exercise },
            title = "Swap ${session.lines.getOrNull(li)?.exercise ?: "exercise"}",
            onDismiss = { swapping = null },
            onPick = { name -> swapping = null; scope.launch { TargetLiftController.swap(context, li, name) } },
        )
    }
    editing?.let { (item, name) ->
        TargetExerciseEditor(vm.deviceId, item, initialName = name, onDismiss = { editing = null }) { _, _ -> editing = null }
    }
    plateFor?.let { w -> PlateCalculatorDialog(w, pounds) { plateFor = null } }
    restFor?.let { li ->
        val line = session.lines.getOrNull(li)
        RestPickerDialog(
            exercise = line?.exercise ?: "",
            current = line?.restSec ?: TargetLiftPlus.defaultRest(context),
            onDismiss = { restFor = null },
        ) { sec, forAll ->
            restFor = null
            if (forAll) TargetLiftPlus.setDefaultRest(context, sec)
            else scope.launch { TargetLiftController.setRestFor(context, li, sec) }
        }
    }
    if (cannotSwap) {
        AlertDialog(
            onDismissRequest = { cannotSwap = false },
            title = { Text("Sets already logged") },
            text = { Text("This exercise has logged sets, so it can't be swapped. Add the other exercise instead, or untick its sets first.") },
            confirmButton = { Button(onClick = { cannotSwap = false }) { Text("OK") } },
        )
    }
    noReps?.let { fromStop ->
        AlertDialog(
            onDismissRequest = { noReps = null },
            title = { Text("How many reps?") },
            text = {
                Text(
                    if (fromStop) "Type the reps for this set, then tap Stop again. The clock keeps running."
                    else "Type the reps for this set first, then log it.",
                )
            },
            confirmButton = { Button(onClick = { noReps = null }) { Text("OK") } },
        )
    }
    if (confirmFinish) {
        val sets = session.doneSets.size
        AlertDialog(
            onDismissRequest = { confirmFinish = false },
            title = { Text("Finish ${session.title}?") },
            text = {
                Text(
                    (if (sets == 0) "No sets are logged, so only the workout's heart rate and strain are saved."
                    else "$sets sets logged. The workout is saved with its heart rate and strain.") +
                        (if (running != null) " The set being timed now isn't logged; Stop it first to keep it." else ""),
                )
            },
            confirmButton = {
                Button(onClick = {
                    confirmFinish = false
                    TargetLiftController.finishNow(context, vm)
                }) { Text("Finish") }
            },
            dismissButton = { OutlinedButton(onClick = { confirmFinish = false }) { Text("Keep going") } },
        )
    }
    if (confirmDiscard) {
        AlertDialog(
            onDismissRequest = { confirmDiscard = false },
            title = { Text("Discard this session?") },
            text = { Text("The logged sets and the workout are deleted.") },
            confirmButton = {
                Button(
                    onClick = {
                        confirmDiscard = false
                        scope.launch { TargetLiftController.discard(context, vm); onClose() }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Palette.statusCritical),
                ) { Text("Discard") }
            },
            dismissButton = { OutlinedButton(onClick = { confirmDiscard = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun RestBar(r: TargetLiftController.Rest, now: Long) {
    val remaining = ((r.endsAtMs - now + 999) / 1000L).coerceAtLeast(0)
    Column(
        Modifier.fillMaxWidth().background(Palette.surfaceRaised).padding(horizontal = Metrics.space16, vertical = Metrics.space8),
        verticalArrangement = Arrangement.spacedBy(Metrics.space6),
    ) {
        LinearProgressIndicator(
            progress = { (remaining.toFloat() / r.totalSec.coerceAtLeast(1)).coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth(), color = Palette.accent, trackColor = Palette.hairlineStrong,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Rest", style = NoopType.subhead, color = Palette.textSecondary)
            Spacer(Modifier.width(Metrics.space8))
            Text(TargetLiftPlus.formatClock(remaining), style = NoopType.title2, color = Palette.textPrimary, modifier = Modifier.weight(1f))
            TextButton(onClick = { TargetLiftController.adjustRest(-15) }) { Text("−15") }
            TextButton(onClick = { TargetLiftController.adjustRest(15) }) { Text("+15") }
            TextButton(onClick = { TargetLiftController.skipRest() }) { Text("Skip") }
        }
    }
}

@Composable
private fun LiveFigure(label: String, value: String, highlight: Boolean = false) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = NoopType.bodyNumber, color = if (highlight) Palette.accent else Palette.textPrimary)
        Text(label, style = NoopType.caption, color = Palette.textSecondary)
    }
}

@Composable
private fun ExerciseCard(
    picture: @Composable () -> Unit,
    line: TargetLiftController.Line,
    pounds: Boolean,
    unit: String,
    inSuperset: Boolean,
    hasNext: Boolean,
    onEdit: (Int, String?, String?) -> Unit,
    runningSetIndex: Int?,
    anyRunning: Boolean,
    runningStartMs: Long?,
    now: Long,
    onUndo: (Int) -> Unit,
    onEditDone: (Int, Double?, Int?) -> Unit,
    onStart: (Int) -> Unit,
    onStop: () -> Unit,
    onCancelTiming: () -> Unit,
    onLogUntimed: (Int) -> Unit,
    onType: (Int, SetType) -> Unit,
    onRpe: (Int, Double?) -> Unit,
    onAddSet: () -> Unit,
    onRemoveSet: () -> Unit,
    onSwap: () -> Unit,
    onEditExercise: () -> Unit,
    onSuperset: () -> Unit,
    onPlates: () -> Unit,
    onRest: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    // Once every set is checked off the card folds to one line; a tap opens it again. Finishing the last
    // set (again) folds it back, so a card opened to fix a number doesn't stay open for the rest.
    val allDone = line.slots.isNotEmpty() && line.slots.all { it.done != null }
    var expanded by remember(line.exercise) { mutableStateOf(false) }
    LaunchedEffect(allDone) { if (allDone) expanded = false }
    if (allDone && !expanded) {
        NoopCard(padding = Metrics.cardPadding, modifier = Modifier.clickable { expanded = true }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                picture()
                Spacer(Modifier.width(Metrics.space8))
                Icon(Icons.Filled.CheckCircle, contentDescription = "Done", tint = Palette.accent)
                Spacer(Modifier.width(Metrics.space8))
                Column(Modifier.weight(1f)) {
                    Text(line.exercise, style = NoopType.headline, color = Palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        "${line.slots.size} set${if (line.slots.size == 1) "" else "s"} · " + TargetLift.summary(line.slots.mapNotNull { it.done }, pounds),
                        style = NoopType.footnote, color = Palette.textSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                }
                Icon(Icons.Filled.ExpandMore, contentDescription = "Show sets for ${line.exercise}", tint = Palette.textSecondary)
            }
        }
        return
    }
    NoopCard(padding = Metrics.cardPadding) {
        Column(verticalArrangement = Arrangement.spacedBy(Metrics.space8)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                picture()
                Spacer(Modifier.width(Metrics.space12))
                Text(line.exercise, style = NoopType.headline, color = Palette.textPrimary, modifier = Modifier.weight(1f))
                if (allDone) {
                    IconButton(onClick = { expanded = false }) {
                        Icon(Icons.Filled.ExpandLess, contentDescription = "Fold ${line.exercise}", tint = Palette.textSecondary)
                    }
                }
                Box {
                    IconButton(onClick = { menu = true }) {
                        Icon(Icons.Filled.MoreVert, contentDescription = "More for ${line.exercise}", tint = Palette.textSecondary)
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, modifier = Modifier.background(Palette.surfaceRaised)) {
                        MenuRow("Swap for another exercise") { menu = false; onSwap() }
                        MenuRow("Edit this exercise (name, muscles)") { menu = false; onEditExercise() }
                        if (inSuperset) MenuRow("Remove from superset") { menu = false; onSuperset() }
                        else if (hasNext) MenuRow("Superset with the next exercise") { menu = false; onSuperset() }
                        MenuRow("Rest time…") { menu = false; onRest() }
                        MenuRow("Plate calculator") { menu = false; onPlates() }
                    }
                }
            }
            val last = TargetLift.summary(line.lastTime, pounds)
            Text(
                if (last.isEmpty()) "First time: numbers in grey are the routine's targets." else "Last time: $last",
                style = NoopType.footnote, color = Palette.textSecondary,
            )
            line.suggestedKg?.let { kg ->
                Text("You hit every target last time: try ${TargetLift.formatWeight(kg, pounds)} $unit today.",
                    style = NoopType.footnote, color = Palette.accent)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Set", style = NoopType.caption, color = Palette.textTertiary, modifier = Modifier.width(40.dp))
                Text("Last", style = NoopType.caption, color = Palette.textTertiary, modifier = Modifier.width(76.dp))
                Text(unit, style = NoopType.caption, color = Palette.textTertiary, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(Metrics.space6))
                Text("Reps", style = NoopType.caption, color = Palette.textTertiary, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(SET_ACTION_WIDTH + Metrics.space8))
            }
            val previous = line.lastTime.filter { (it.reps ?: 0) > 0 }
            line.slots.forEachIndexed { si, slot ->
                val prev = previous.firstOrNull { it.setIndex == slot.setIndex }
                val timing = runningSetIndex == slot.setIndex
                SetRow(
                    slot, pounds, prev,
                    runningSec = if (timing && runningStartMs != null) ((now - runningStartMs) / 1000L).coerceAtLeast(0) else null,
                    canStart = !anyRunning,
                    onWeight = { onEdit(si, it, null) }, onReps = { onEdit(si, null, it) },
                    onUndo = { onUndo(si) }, onEditDone = { kg, reps -> onEditDone(si, kg, reps) }, onStart = { onStart(si) }, onStop = onStop,
                    onCancelTiming = onCancelTiming, onLogUntimed = { onLogUntimed(si) },
                    onType = { onType(si, it) }, onRpe = { onRpe(si, it) },
                )
            }
            Row {
                TextButton(onClick = onAddSet) {
                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(Metrics.space4)); Text("Add set")
                }
                if (line.slots.size > 1 && line.slots.last().done == null) {
                    TextButton(onClick = onRemoveSet) {
                        Icon(Icons.Filled.Remove, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(Metrics.space4)); Text("Remove set")
                    }
                }
            }
        }
    }
}

@Composable
internal fun MenuRow(label: String, onClick: () -> Unit) {
    DropdownMenuItem(text = { Text(label, style = NoopType.body, color = Palette.textPrimary) }, onClick = onClick)
}

@Composable
internal fun typeColor(t: SetType) = when (t) {
    SetType.WARMUP -> Palette.metricAmber
    SetType.DROP -> Palette.accent
    SetType.FAILURE -> Palette.statusCritical
    SetType.WORKING -> Palette.textSecondary
}

@Composable
private fun SetRow(
    slot: TargetLiftController.Slot,
    pounds: Boolean,
    previous: LiftSetEntity?,
    runningSec: Long?,
    canStart: Boolean,
    onWeight: (String) -> Unit,
    onReps: (String) -> Unit,
    onUndo: () -> Unit,
    onEditDone: (Double?, Int?) -> Unit,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onCancelTiming: () -> Unit,
    onLogUntimed: () -> Unit,
    onType: (SetType) -> Unit,
    onRpe: (Double?) -> Unit,
) {
    val done = slot.done
    val latest by rememberUpdatedState(done)
    var menu by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(40.dp)) {
            Column(
                Modifier.clip(RoundedCornerShape(Metrics.cornerSm)).clickable(onClickLabel = "Set ${slot.setIndex} type and RPE") { menu = true }
                    .padding(vertical = Metrics.space4, horizontal = Metrics.space2),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(slot.type.letter.ifEmpty { "${slot.setIndex}" }, style = NoopType.bodyNumber, color = typeColor(slot.type))
                    if (slot.prs.isNotEmpty()) Icon(Icons.Filled.EmojiEvents, contentDescription = "Record", tint = Palette.metricAmber, modifier = Modifier.size(14.dp))
                }
                slot.rpe?.let { Text("@${TargetLift.formatNumber(it)}", style = NoopType.caption, color = Palette.textTertiary) }
            }
            SetTypeMenu(
                menu, slot.type, slot.rpe, onDismiss = { menu = false }, onType = { menu = false; onType(it) }, onRpe = { menu = false; onRpe(it) },
                onLogUntimed = if (done == null && runningSec == null) ({ menu = false; onLogUntimed() }) else null,
                onCancelTiming = if (runningSec != null) ({ menu = false; onCancelTiming() }) else null,
            )
        }
        Text(
            previous?.let { p -> if ((p.weightKg ?: 0.0) > 0) "${TargetLift.formatWeight(p.weightKg, pounds)}×${p.reps}" else "${p.reps} reps" } ?: "–",
            style = NoopType.footnote, color = Palette.textTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.width(76.dp),
        )
        if (done != null) {
            LoggedNumber(
                text = done.weightKg?.let { TargetLift.formatWeight(it, pounds) }.orEmpty(), decimal = true,
                label = "Change set ${slot.setIndex}'s weight", modifier = Modifier.weight(1f),
            ) {
                val before = done.weightKg
                { typed -> onEditDone(TargetLift.parse(typed)?.let { TargetLift.toKg(it, pounds) } ?: before, latest?.reps) }
            }
            Spacer(Modifier.width(Metrics.space6))
            LoggedNumber(
                text = done.reps?.toString().orEmpty(), decimal = false,
                label = "Change set ${slot.setIndex}'s reps", modifier = Modifier.weight(1f),
            ) {
                val before = done.reps
                { typed -> onEditDone(latest?.weightKg, TargetLift.parse(typed)?.toInt()?.takeIf { it > 0 } ?: before) }
            }
        } else {
            NumberField(slot.weight, slot.hint.weightKg?.let { TargetLift.formatWeight(it, pounds) }, decimal = true,
                onChange = onWeight, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(Metrics.space6))
            NumberField(slot.reps, slot.hint.reps?.toString(), decimal = false, onChange = onReps, modifier = Modifier.weight(1f))
        }
        Spacer(Modifier.width(Metrics.space8))
        SetAction(slot.setIndex, done, runningSec, canStart, onUndo, onStart, onStop)
    }
}

/**
 * A logged set's weight or reps: plain text that a tap turns into a field with the number selected. Every
 * keystroke is saved, so nothing is lost by tapping Start or Finish next; a blank field means the number
 * from before the edit. [onOpen] runs as editing starts and returns what to do with the typed text.
 */
@Composable
private fun LoggedNumber(text: String, decimal: Boolean, label: String, modifier: Modifier, onOpen: () -> (String) -> Unit) {
    var save by remember { mutableStateOf<((String) -> Unit)?>(null) }
    val onTyped = save
    if (onTyped == null) {
        Box(
            modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(Metrics.cornerSm))
                .clickable(onClickLabel = label) { save = onOpen() }
                .padding(start = Metrics.space12),
            contentAlignment = Alignment.CenterStart,
        ) { Text(text.ifEmpty { "–" }, style = NoopType.bodyNumber, color = Palette.textPrimary) }
        return
    }
    val before = remember { text }
    var value by remember { mutableStateOf(TextFieldValue(text, TextRange(0, text.length))) }
    val focus = remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { focus.requestFocus() }
    OutlinedTextField(
        value = value,
        onValueChange = { v ->
            val clean = v.text.filter { it.isDigit() || (decimal && (it == '.' || it == ',')) }.take(6)
            val changed = clean != value.text
            value = if (clean == v.text) v else TextFieldValue(clean, TextRange(clean.length))
            if (changed) onTyped(clean)
        },
        placeholder = { Text(before, style = NoopType.bodyNumber, color = Palette.textTertiary) },
        singleLine = true,
        textStyle = NoopType.bodyNumber,
        keyboardOptions = KeyboardOptions(keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Number, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { save = null }),
        modifier = modifier.heightIn(min = 48.dp).focusRequester(focus)
            .onFocusChanged { if (it.isFocused) focused = true else if (focused) save = null },
        shape = RoundedCornerShape(Metrics.cornerSm),
    )
}

/** Width of a set row's Start / Stop / done button (the header row leaves the same gap). */
private val SET_ACTION_WIDTH = 68.dp

/**
 * A set's button: Start (outlined), then Stop with the running clock while it's timed, then a filled tick
 * with the set's time once logged (tap to undo). Start is dimmed while another set is running.
 */
@Composable
private fun SetAction(
    setIndex: Int, done: LiftSetEntity?, runningSec: Long?, canStart: Boolean,
    onUndo: () -> Unit, onStart: () -> Unit, onStop: () -> Unit,
) {
    val shape = RoundedCornerShape(Metrics.cornerSm)
    val base = Modifier.width(SET_ACTION_WIDTH).height(44.dp).clip(shape)
    when {
        done != null -> Row(
            base.background(Palette.accent).clickable(onClickLabel = "Undo set $setIndex", onClick = onUndo),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
        ) {
            Icon(Icons.Filled.Check, contentDescription = "Set $setIndex logged", tint = Palette.surfaceBase, modifier = Modifier.size(18.dp))
            TargetLiftPlus.setSec(done)?.let {
                Spacer(Modifier.width(Metrics.space2))
                Text(TargetLiftPlus.formatClock(it), style = NoopType.caption, color = Palette.surfaceBase, maxLines = 1)
            }
        }
        runningSec != null -> Column(
            base.background(Palette.statusCritical).clickable(onClickLabel = "Stop set $setIndex", onClick = onStop),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
        ) {
            Text("Stop", style = NoopType.subhead, color = Palette.surfaceBase, maxLines = 1)
            Text(TargetLiftPlus.formatClock(runningSec), style = NoopType.caption, color = Palette.surfaceBase, maxLines = 1)
        }
        else -> Box(
            base.background(Palette.surfaceRaised)
                .border(1.dp, if (canStart) Palette.accent else Palette.hairlineStrong, shape)
                .clickable(enabled = canStart, onClickLabel = "Start set $setIndex", onClick = onStart),
            contentAlignment = Alignment.Center,
        ) {
            Text("Start", style = NoopType.subhead, color = if (canStart) Palette.accent else Palette.textTertiary, maxLines = 1)
        }
    }
}

/** The set-number menu: set type, then RPE 6–10 (tap again to clear). */
@Composable
internal fun SetTypeMenu(
    expanded: Boolean, type: SetType, rpe: Double?,
    onDismiss: () -> Unit, onType: (SetType) -> Unit, onRpe: (Double?) -> Unit,
    onLogUntimed: (() -> Unit)? = null,
    onCancelTiming: (() -> Unit)? = null,
) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss, modifier = Modifier.background(Palette.surfaceRaised)) {
        // Live session only: log a set that was never started, or stop a clock started by mistake.
        onLogUntimed?.let { MenuRow("Log without timing", it) }
        onCancelTiming?.let { MenuRow("Cancel timing (don't log)", it) }
        if (onLogUntimed != null || onCancelTiming != null) HorizontalDivider(color = Palette.hairlineStrong)
        SetType.entries.forEach { t ->
            DropdownMenuItem(
                text = { Text((if (t.letter.isEmpty()) "" else "${t.letter}  ") + t.label, style = NoopType.body,
                    color = if (t == type) Palette.accent else Palette.textPrimary) },
                onClick = { onType(t) },
            )
        }
        HorizontalDivider(color = Palette.hairlineStrong)
        Text("How hard (RPE)", style = NoopType.caption, color = Palette.textSecondary,
            modifier = Modifier.padding(horizontal = Metrics.space16, vertical = Metrics.space4))
        Row(Modifier.padding(horizontal = Metrics.space8), horizontalArrangement = Arrangement.spacedBy(Metrics.space4)) {
            listOf(6.0, 7.0, 8.0, 9.0, 10.0).forEach { r ->
                TargetChip(TargetLift.formatNumber(r), rpe == r, small = true) { onRpe(if (rpe == r) null else r) }
            }
        }
        Spacer(Modifier.height(Metrics.space8))
    }
}

@Composable
internal fun NumberField(
    value: String,
    hint: String?,
    decimal: Boolean,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    OutlinedTextField(
        value = value,
        onValueChange = { v -> onChange(v.filter { it.isDigit() || (decimal && (it == '.' || it == ',')) }.take(6)) },
        placeholder = { if (hint != null) Text(hint, style = NoopType.bodyNumber, color = Palette.textTertiary) },
        singleLine = true,
        textStyle = NoopType.bodyNumber,
        keyboardOptions = KeyboardOptions(keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Number),
        modifier = modifier.heightIn(min = 48.dp),
        shape = RoundedCornerShape(Metrics.cornerSm),
    )
}

/** Plates per side for a barbell weight, in the user's unit. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PlateCalculatorDialog(initial: Double, pounds: Boolean, onDismiss: () -> Unit) {
    val unit = if (pounds) "lb" else "kg"
    val bars = if (pounds) listOf(45.0, 35.0, 15.0) else listOf(20.0, 15.0, 10.0)
    var text by remember { mutableStateOf(if (initial > 0) TargetLift.formatNumber(initial) else "") }
    var bar by remember { mutableStateOf(bars.first()) }
    val total = TargetLift.parse(text) ?: 0.0
    val load = TargetLiftPlus.plates(total, bar, if (pounds) TargetLiftPlus.PLATES_LB else TargetLiftPlus.PLATES_KG)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Plate calculator") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Metrics.space10)) {
                NumberField(text, "Total ($unit)", decimal = true, onChange = { text = it }, modifier = Modifier.fillMaxWidth())
                Text("Bar", style = NoopType.caption, color = Palette.textSecondary)
                Row(horizontalArrangement = Arrangement.spacedBy(Metrics.space6)) {
                    bars.forEach { b -> TargetChip("${TargetLift.formatNumber(b)} $unit", bar == b, small = true) { bar = b } }
                }
                Text("Each side", style = NoopType.caption, color = Palette.textSecondary)
                if (total <= bar) {
                    Text(if (total > 0) "Just the bar." else "Type a total weight.", style = NoopType.body, color = Palette.textPrimary)
                } else {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(Metrics.space6), verticalArrangement = Arrangement.spacedBy(Metrics.space6)) {
                        load.perSide.forEach { p -> TargetChip(TargetLift.formatNumber(p), true, small = true) {} }
                    }
                    if (load.leftover > 0) {
                        Text("${TargetLift.formatNumber(load.leftover)} $unit can't be made with standard plates.",
                            style = NoopType.footnote, color = Palette.textSecondary)
                    }
                }
            }
        },
        confirmButton = { Button(onClick = onDismiss) { Text("Done") } },
    )
}

/** Rest after each set for one exercise, or the default for every exercise. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RestPickerDialog(exercise: String, current: Int, onDismiss: () -> Unit, onPick: (Int, Boolean) -> Unit) {
    var sec by remember { mutableStateOf(current) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Rest time") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Metrics.space10)) {
                Text("The timer starts when you tick a set and buzzes the phone (and the strap, if workout haptics are on) at the end.",
                    style = NoopType.footnote, color = Palette.textSecondary)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Metrics.space6), verticalArrangement = Arrangement.spacedBy(Metrics.space6)) {
                    listOf(0, 30, 45, 60, 90, 120, 150, 180, 240, 300).forEach { s ->
                        TargetChip(if (s == 0) "Off" else TargetLiftPlus.formatClock(s.toLong()), sec == s, small = true) { sec = s }
                    }
                }
            }
        },
        confirmButton = { Button(onClick = { onPick(sec, false) }) { Text("This exercise") } },
        dismissButton = { OutlinedButton(onClick = { onPick(sec, true) }) { Text("Default for all") } },
    )
}

/** Shown when a session ends: time, sets, volume, records, muscles worked, heart rate and strain. */
@Composable
private fun TargetLiftSummaryScreen(s: TargetLiftController.Summary, pounds: Boolean, effortScale: EffortScale, onRate: (Double?) -> Unit, onDone: () -> Unit) {
    val unit = if (pounds) "lb" else "kg"
    Box(Modifier.fillMaxSize().background(Palette.surfaceBase)) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(Metrics.space16),
                verticalArrangement = Arrangement.spacedBy(Metrics.gap)) {
                item {
                    Column {
                        Text("Workout complete", style = NoopType.caption, color = Palette.accent)
                        Text(s.title, style = NoopType.title2, color = Palette.textPrimary)
                    }
                }
                item {
                    NoopCard(padding = Metrics.cardPadding) {
                        Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                            LiveFigure("Time", durationLabel(s.durationSec))
                            LiveFigure("Sets", "${s.sets}")
                            LiveFigure("Volume ($unit)", s.volumeKg?.let { TargetLift.formatNumber(Math.round(TargetLift.toDisplay(it, pounds)).toDouble()) } ?: "–")
                            LiveFigure("Strain", s.strain?.let { UnitFormatter.effortDisplay(it, effortScale) } ?: "–")
                            LiveFigure("Avg HR", s.avgHr?.toString() ?: "–")
                        }
                    }
                }
                item {
                    NoopCard(padding = Metrics.cardPadding) {
                        TargetSessionRpePicker(s.sessionRpe, onRate)
                        s.muscularLoad?.let { load ->
                            Spacer(Modifier.height(Metrics.space8))
                            Text("Muscular load ${TargetLiftLoad.formatLoad(load)} (RPE ${TargetLift.formatNumber(s.sessionRpe!!)} × ${s.durationSec / 60} min)",
                                style = NoopType.subhead, color = Palette.textPrimary)
                        }
                    }
                }
                if (s.prs.isNotEmpty()) {
                    item {
                        NoopCard(padding = Metrics.cardPadding) {
                            Column(verticalArrangement = Arrangement.spacedBy(Metrics.space6)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Filled.EmojiEvents, contentDescription = null, tint = Palette.metricAmber)
                                    Spacer(Modifier.width(Metrics.space8))
                                    Text("${s.prs.size} new record${if (s.prs.size == 1) "" else "s"}", style = NoopType.headline, color = Palette.textPrimary)
                                }
                                s.prs.forEach { (ex, kind) -> Text("$ex · ${kind.label}", style = NoopType.body, color = Palette.textPrimary) }
                            }
                        }
                    }
                }
                if (s.groups.isNotEmpty() || !s.lit.isEmpty) {
                    item {
                        NoopCard(padding = Metrics.cardPadding) {
                            Column(verticalArrangement = Arrangement.spacedBy(Metrics.space6)) {
                                if (!s.lit.isEmpty) TargetBodyMap(s.lit)
                                if (s.groups.isNotEmpty()) Text("Sets by muscle group", style = NoopType.headline, color = Palette.textPrimary)
                                MuscleBars(s.groups)
                            }
                        }
                    }
                }
                if (s.exercises.isNotEmpty()) {
                    item {
                        NoopCard(padding = Metrics.cardPadding) {
                            Column(verticalArrangement = Arrangement.spacedBy(Metrics.space6)) {
                                s.exercises.forEach { (ex, line) ->
                                    Text(ex, style = NoopType.body, color = Palette.textPrimary)
                                    Text(line, style = NoopType.footnote, color = Palette.textSecondary)
                                }
                            }
                        }
                    }
                }
            }
            Button(onClick = onDone, modifier = Modifier.fillMaxWidth().padding(Metrics.space16)) { Text("Done") }
        }
    }
}

/**
 * "How hard was the whole session?" 1–10 (Borg CR-10), as a 2 × 5 grid with the chosen rating's words.
 * Tapping the chosen number again clears it.
 */
@Composable
internal fun TargetSessionRpePicker(rpe: Double?, onRate: (Double?) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(Metrics.space6)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("How hard was it?", style = NoopType.headline, color = Palette.textPrimary, modifier = Modifier.weight(1f))
            Text(rpe?.let { "${it.toInt()} · ${TargetLiftLoad.rpeLabel(it.toInt())}" } ?: "Session RPE",
                style = NoopType.subhead, color = if (rpe != null) Palette.accent else Palette.textSecondary)
        }
        (1..10).chunked(5).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(Metrics.space6)) {
                row.forEach { n ->
                    val on = rpe?.toInt() == n
                    Box(
                        Modifier.weight(1f).height(40.dp).clip(RoundedCornerShape(Metrics.cornerSm))
                            .background(if (on) Palette.accent else Palette.surfaceInset)
                            .border(1.dp, if (on) Palette.accent else Palette.hairlineStrong, RoundedCornerShape(Metrics.cornerSm))
                            .clickable { onRate(if (on) null else n.toDouble()) },
                        contentAlignment = Alignment.Center,
                    ) { Text("$n", style = NoopType.bodyNumber, color = if (on) Palette.surfaceBase else Palette.textPrimary) }
                }
            }
        }
    }
}

/** Horizontal bars of working sets per muscle group (main muscle 1, secondary 0.5). */
@Composable
internal fun MuscleBars(groups: Map<TargetExercises.Group, Double>) {
    val max = (groups.values.maxOrNull() ?: 1.0).coerceAtLeast(1.0)
    TargetExercises.Group.entries.filter { (groups[it] ?: 0.0) > 0 }.forEach { g ->
        val v = groups[g] ?: 0.0
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(g.label, style = NoopType.footnote, color = Palette.textSecondary, modifier = Modifier.width(84.dp))
            Box(Modifier.weight(1f).height(10.dp).clip(RoundedCornerShape(5.dp)).background(Palette.hairlineStrong)) {
                Box(Modifier.fillMaxWidth((v / max).toFloat()).fillMaxHeight().clip(RoundedCornerShape(5.dp)).background(Palette.accent))
            }
            Text(TargetLift.formatNumber(Math.round(v * 2) / 2.0), style = NoopType.footnote, color = Palette.textPrimary,
                modifier = Modifier.width(44.dp).padding(start = Metrics.space8))
        }
    }
}
