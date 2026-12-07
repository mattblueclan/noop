package com.noop.ui

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.noop.analytics.WorkoutSport
import com.noop.data.LiftSessionRow
import com.noop.data.LiftSetEntity
import com.noop.data.TargetExerciseStore
import com.noop.data.TargetExercises
import com.noop.data.TargetLift
import com.noop.data.TargetLiftStore
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Fork: the running lifting session ([TargetLift]).
 *
 * [TargetLiftController] owns the session above any screen, so closing the session screen only minimises
 * it: the workout keeps recording and Today shows "Chest Day in progress". Every completed set is written
 * to the database the moment it is ticked, so a crash or swipe-away loses nothing that was logged. On a
 * relaunch the session is rebuilt from the open `liftSession` row and its sets ([TargetLiftController.resume]).
 */
object TargetLiftController {

    data class Slot(
        val setIndex: Int,
        val hint: TargetLift.Hint,
        val weight: String = "",
        val reps: String = "",
        val done: LiftSetEntity? = null,
    )

    data class Line(
        val exercise: String,
        val slots: List<Slot>,
        val lastTime: List<LiftSetEntity>,
        val targetWeightKg: Double? = null,
        val targetReps: Int? = null,
    )

    data class Live(val session: LiftSessionRow, val lines: List<Line>) {
        val doneSets: List<LiftSetEntity> get() = lines.flatMap { l -> l.slots.mapNotNull { it.done } }
        val title: String get() = session.programName ?: "Lifting"
    }

    private val _live = MutableStateFlow<Live?>(null)
    val live: StateFlow<Live?> = _live.asStateFlow()
    private val lock = Mutex()

    private fun store(context: Context) = TargetLiftStore.from(context.applicationContext)
    private fun nowS() = System.currentTimeMillis() / 1000L

    private fun sport() = WorkoutSport.all.firstOrNull { it.name == TargetLift.SPORT } ?: WorkoutSport.default

    private suspend fun line(
        store: TargetLiftStore, deviceId: String, sessionId: String, exercise: String,
        sets: Int, targetReps: Int?, targetWeightKg: Double?,
    ): Line {
        val last = runCatching { store.lastTime(deviceId, exercise, sessionId) }.getOrDefault(emptyList())
        val count = sets.coerceAtLeast(1)
        return Line(
            exercise = exercise,
            slots = (1..count).map { Slot(it, TargetLift.hintFor(it, last, targetWeightKg, targetReps)) },
            lastTime = last,
            targetWeightKg = targetWeightKg,
            targetReps = targetReps,
        )
    }

    /** Start [programId]'s routine (null = an empty session) as a new Weightlifting workout. */
    suspend fun start(context: Context, vm: AppViewModel, programId: String?) = lock.withLock {
        if (vm.activeWorkout.value != null || _live.value != null) return@withLock
        val store = store(context)
        val program = programId?.let { store.program(it) }
        val lines = programId?.let { store.routineLines(it) }.orEmpty()
        vm.startWorkout(sport(), gpsEnabled = false)
        val startTs = (vm.activeWorkout.value?.startMs ?: System.currentTimeMillis()) / 1000L
        val session = store.startSession(vm.deviceId, startTs, program?.id, program?.name)
        _live.value = Live(
            session,
            lines.map { line(store, vm.deviceId, session.id, it.exercise, it.sets, it.reps, it.weightKg) },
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
        val done = store.sets(open.id)
        val planned = open.programId?.let { store.routineLines(it) }.orEmpty()
        val names = (planned.map { it.exercise } + done.map { it.exercise }).distinctBy { it.lowercase() }
        val lines = names.map { name ->
            val plan = planned.firstOrNull { it.exercise.equals(name, true) }
            val logged = done.filter { it.exercise.equals(name, true) }
            val count = maxOf(plan?.sets ?: 0, logged.maxOfOrNull { it.setIndex } ?: 0)
            val base = line(store, vm.deviceId, open.id, name, count, plan?.reps, plan?.weightKg)
            base.copy(slots = base.slots.map { s -> s.copy(done = logged.firstOrNull { it.setIndex == s.setIndex }) })
        }
        _live.value = Live(open, lines)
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

    /** Log a set: what was typed, or the grey suggestion where nothing was. False when there are no reps. */
    suspend fun complete(context: Context, lineIdx: Int, slotIdx: Int, pounds: Boolean): Boolean = lock.withLock {
        val l = _live.value ?: return@withLock false
        val line = l.lines.getOrNull(lineIdx) ?: return@withLock false
        val slot = line.slots.getOrNull(slotIdx) ?: return@withLock false
        if (slot.done != null) return@withLock true
        val weightKg = TargetLift.parse(slot.weight)?.let { TargetLift.toKg(it, pounds) } ?: slot.hint.weightKg
        val reps = TargetLift.parse(slot.reps)?.toInt() ?: slot.hint.reps
        if (reps == null || reps <= 0) return@withLock false
        // Muscles as the exercise is tagged now, snapshotted onto the set (upstream's LiftSetEntity contract).
        val (primary, secondary) = runCatching { TargetExerciseStore(context.applicationContext).musclesFor(l.session.deviceId, line.exercise) }
            .getOrDefault(null to null)
        val row = LiftSetEntity(
            id = TargetLift.newId(), deviceId = l.session.deviceId, sessionId = l.session.id,
            ord = l.doneSets.size, exercise = line.exercise, primaryMuscle = primary, secondaryMuscles = secondary,
            setIndex = slot.setIndex, weightKg = weightKg, reps = reps, endTs = nowS(),
        )
        store(context).saveSet(row)
        update(lineIdx) { ln -> ln.copy(slots = ln.slots.toMutableList().also { it[slotIdx] = slot.copy(done = row) }) }
        true
    }

    /** Un-tick a logged set; its numbers go back into the fields so they can be corrected. */
    suspend fun undo(context: Context, lineIdx: Int, slotIdx: Int, pounds: Boolean) = lock.withLock {
        val slot = _live.value?.lines?.getOrNull(lineIdx)?.slots?.getOrNull(slotIdx) ?: return@withLock
        val done = slot.done ?: return@withLock
        store(context).deleteSet(done.id)
        update(lineIdx) { ln ->
            ln.copy(slots = ln.slots.toMutableList().also {
                it[slotIdx] = slot.copy(
                    done = null,
                    weight = done.weightKg?.let { kg -> TargetLift.formatWeight(kg, pounds) } ?: "",
                    reps = done.reps?.toString() ?: "",
                )
            })
        }
    }

    fun addSet(lineIdx: Int) = update(lineIdx) { ln ->
        val i = (ln.slots.maxOfOrNull { it.setIndex } ?: 0) + 1
        ln.copy(slots = ln.slots + Slot(i, TargetLift.hintFor(i, ln.lastTime, ln.targetWeightKg, ln.targetReps)))
    }

    /** Remove the last set if it hasn't been logged (a planned set that won't happen). */
    fun removeSet(lineIdx: Int) = update(lineIdx) { ln ->
        if (ln.slots.size <= 1 || ln.slots.last().done != null) ln else ln.copy(slots = ln.slots.dropLast(1))
    }

    suspend fun addExercise(context: Context, name: String) = lock.withLock {
        val l = _live.value ?: return@withLock
        val clean = name.trim()
        if (clean.isEmpty() || l.lines.any { it.exercise.equals(clean, true) }) return@withLock
        val store = store(context)
        store.rememberExercise(l.session.deviceId, clean, null)
        val ln = line(store, l.session.deviceId, l.session.id, clean, maxOf(1, line0Sets(l)), null, null)
        _live.value = l.copy(lines = l.lines + ln)
    }

    /** An exercise was renamed in the library (its logged sets already were): follow it in the running session. */
    fun renamed(oldName: String, newName: String) {
        val l = _live.value ?: return
        _live.value = l.copy(lines = l.lines.map { ln ->
            if (!ln.exercise.equals(oldName, ignoreCase = true)) ln
            else ln.copy(exercise = newName, slots = ln.slots.map { s -> s.copy(done = s.done?.copy(exercise = newName)) })
        })
    }

    /** Swap a line for another exercise, keeping its number of sets. Only before any of its sets is logged. */
    suspend fun swap(context: Context, lineIdx: Int, name: String): Boolean = lock.withLock {
        val l = _live.value ?: return@withLock false
        val old = l.lines.getOrNull(lineIdx) ?: return@withLock false
        val clean = name.trim()
        if (clean.isEmpty() || old.slots.any { it.done != null }) return@withLock false
        if (l.lines.anyIndexed { i, ln -> i != lineIdx && ln.exercise.equals(clean, true) }) return@withLock false
        val store = store(context)
        store.rememberExercise(l.session.deviceId, clean, null)
        val ln = line(store, l.session.deviceId, l.session.id, clean, old.slots.size, old.targetReps, null)
        _live.value = l.copy(lines = l.lines.toMutableList().also { it[lineIdx] = ln })
        true
    }

    private fun <T> List<T>.anyIndexed(p: (Int, T) -> Boolean): Boolean { forEachIndexed { i, v -> if (p(i, v)) return true }; return false }

    private fun line0Sets(l: Live) = l.lines.firstOrNull()?.slots?.size ?: 3

    /** Finish: close the session and end (save) the workout. */
    suspend fun finish(context: Context, vm: AppViewModel) = lock.withLock {
        val l = _live.value ?: return@withLock
        store(context).finishSession(l.session.id)
        _live.value = null
        vm.endWorkout()
    }

    /** Throw the session away: its sets and the workout. */
    suspend fun discard(context: Context, vm: AppViewModel) = lock.withLock {
        val l = _live.value ?: return@withLock
        store(context).deleteSession(l.session.id)
        _live.value = null
        vm.discardWorkout()
    }

    /** The workout was ended or discarded from the live workout screen: close the lifting session too. */
    suspend fun workoutEnded(context: Context) = lock.withLock {
        val l = _live.value ?: return@withLock
        store(context).finishSession(l.session.id)
        _live.value = null
    }
}

/** Full-screen session sheet; [onClose] minimises (the session keeps running). */
@Composable
fun TargetLiftSessionDialog(vm: AppViewModel, onClose: () -> Unit) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        TargetLiftSessionScreen(vm, onClose)
    }
}

@Composable
private fun TargetLiftSessionScreen(vm: AppViewModel, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val live by TargetLiftController.live.collectAsStateWithLifecycle()
    val workout by vm.activeWorkout.collectAsStateWithLifecycle()
    val pounds = remember { TargetLift.usesPounds(context) }
    val unit = if (pounds) "lb" else "kg"
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(1000) } }
    var adding by remember { mutableStateOf(false) }
    var swapping by remember { mutableStateOf<Int?>(null) }
    var editing by remember { mutableStateOf<Pair<TargetExercises.Item?, String>?>(null) }
    var cannotSwap by remember { mutableStateOf(false) }
    var confirmFinish by remember { mutableStateOf(false) }
    var confirmDiscard by remember { mutableStateOf(false) }
    var noReps by remember { mutableStateOf(false) }

    val session = live
    if (session == null) {
        LaunchedEffect(Unit) { onClose() }
        return
    }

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
            // Live strip: time, heart rate, strain, volume.
            val elapsed = workout?.let { ((now - it.startMs - it.pausedDurationMs) / 1000L).coerceAtLeast(0) } ?: 0L
            val hr = workout?.samples?.lastOrNull()?.bpm
            val volume = TargetLift.volumeKg(session.doneSets)
            Row(
                Modifier.fillMaxWidth().padding(horizontal = Metrics.screenPadding, vertical = Metrics.space4),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                LiveFigure("Time", "%d:%02d".format(elapsed / 60, elapsed % 60))
                LiveFigure("Heart rate", hr?.toString() ?: "–")
                LiveFigure("Strain", workout?.let { "%.1f".format(it.liveStrain) } ?: "–")
                LiveFigure("Volume ($unit)", volume?.let { TargetLift.formatNumber(Math.round(TargetLift.toDisplay(it, pounds)).toDouble()) } ?: "–")
            }
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(Metrics.space16),
                verticalArrangement = Arrangement.spacedBy(Metrics.gap),
            ) {
                if (session.lines.isEmpty()) {
                    item {
                        Text("No exercises yet. Add one below.", style = NoopType.subhead, color = Palette.textSecondary)
                    }
                }
                itemsIndexed(session.lines, key = { _, l -> l.exercise }) { li, line ->
                    ExerciseCard(
                        line = line, pounds = pounds, unit = unit,
                        onEdit = { si, w, r -> TargetLiftController.edit(li, si, w, r) },
                        onToggle = { si ->
                            scope.launch {
                                if (line.slots[si].done != null) TargetLiftController.undo(context, li, si, pounds)
                                else if (!TargetLiftController.complete(context, li, si, pounds)) noReps = true
                            }
                        },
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
                    )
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
    if (cannotSwap) {
        AlertDialog(
            onDismissRequest = { cannotSwap = false },
            title = { Text("Sets already logged") },
            text = { Text("This exercise has logged sets, so it can't be swapped. Add the other exercise instead, or untick its sets first.") },
            confirmButton = { Button(onClick = { cannotSwap = false }) { Text("OK") } },
        )
    }
    if (noReps) {
        AlertDialog(
            onDismissRequest = { noReps = false },
            title = { Text("How many reps?") },
            text = { Text("Type the reps for this set first, then tick it.") },
            confirmButton = { Button(onClick = { noReps = false }) { Text("OK") } },
        )
    }
    if (confirmFinish) {
        val sets = session.doneSets.size
        AlertDialog(
            onDismissRequest = { confirmFinish = false },
            title = { Text("Finish ${session.title}?") },
            text = {
                Text(
                    if (sets == 0) "No sets are logged, so only the workout's heart rate and strain are saved."
                    else "$sets sets logged. The workout is saved with its heart rate and strain.",
                )
            },
            confirmButton = {
                Button(onClick = {
                    confirmFinish = false
                    scope.launch { TargetLiftController.finish(context, vm); onClose() }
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
private fun LiveFigure(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = NoopType.bodyNumber, color = Palette.textPrimary)
        Text(label, style = NoopType.caption, color = Palette.textSecondary)
    }
}

@Composable
private fun ExerciseCard(
    line: TargetLiftController.Line,
    pounds: Boolean,
    unit: String,
    onEdit: (Int, String?, String?) -> Unit,
    onToggle: (Int) -> Unit,
    onAddSet: () -> Unit,
    onRemoveSet: () -> Unit,
    onSwap: () -> Unit,
    onEditExercise: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    NoopCard(padding = Metrics.cardPadding) {
        Column(verticalArrangement = Arrangement.spacedBy(Metrics.space8)) {
            Box {
                Row(
                    Modifier.clip(RoundedCornerShape(Metrics.cornerSm)).clickable(onClickLabel = "Change ${line.exercise}") { menu = true },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(line.exercise, style = NoopType.headline, color = Palette.textPrimary, modifier = Modifier.weight(1f, fill = false))
                    Spacer(Modifier.width(Metrics.space4))
                    Icon(Icons.Filled.Edit, contentDescription = null, tint = Palette.textTertiary, modifier = Modifier.size(16.dp))
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, modifier = Modifier.background(Palette.surfaceRaised)) {
                    DropdownMenuItem(
                        text = { Text("Swap for another exercise", style = NoopType.body, color = Palette.textPrimary) },
                        onClick = { menu = false; onSwap() },
                    )
                    DropdownMenuItem(
                        text = { Text("Edit this exercise (name, muscles)", style = NoopType.body, color = Palette.textPrimary) },
                        onClick = { menu = false; onEditExercise() },
                    )
                }
            }
            val last = TargetLift.summary(line.lastTime, pounds)
            Text(
                if (last.isEmpty()) "First time: numbers in grey are the routine's targets." else "Last time: $last",
                style = NoopType.footnote, color = Palette.textSecondary,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Set", style = NoopType.caption, color = Palette.textTertiary, modifier = Modifier.width(36.dp))
                Text(unit, style = NoopType.caption, color = Palette.textTertiary, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(Metrics.space8))
                Text("Reps", style = NoopType.caption, color = Palette.textTertiary, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(56.dp))
            }
            line.slots.forEachIndexed { si, slot ->
                SetRow(slot, pounds, onWeight = { onEdit(si, it, null) }, onReps = { onEdit(si, null, it) }, onToggle = { onToggle(si) })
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
private fun SetRow(
    slot: TargetLiftController.Slot,
    pounds: Boolean,
    onWeight: (String) -> Unit,
    onReps: (String) -> Unit,
    onToggle: () -> Unit,
) {
    val done = slot.done
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("${slot.setIndex}", style = NoopType.bodyNumber, color = Palette.textSecondary, modifier = Modifier.width(36.dp))
        if (done != null) {
            Text(TargetLift.formatWeight(done.weightKg, pounds), style = NoopType.bodyNumber, color = Palette.textPrimary,
                modifier = Modifier.weight(1f).padding(start = Metrics.space12))
            Spacer(Modifier.width(Metrics.space8))
            Text("${done.reps ?: "–"}", style = NoopType.bodyNumber, color = Palette.textPrimary,
                modifier = Modifier.weight(1f).padding(start = Metrics.space12))
        } else {
            NumberField(slot.weight, slot.hint.weightKg?.let { TargetLift.formatWeight(it, pounds) }, decimal = true,
                onChange = onWeight, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(Metrics.space8))
            NumberField(slot.reps, slot.hint.reps?.toString(), decimal = false, onChange = onReps, modifier = Modifier.weight(1f))
        }
        Spacer(Modifier.width(Metrics.space8))
        Box(
            Modifier.size(44.dp).clip(CircleShape)
                .background(if (done != null) Palette.accent else Palette.surfaceRaised)
                .border(1.dp, if (done != null) Palette.accent else Palette.hairlineStrong, CircleShape)
                .clickable(onClickLabel = if (done != null) "Undo set ${slot.setIndex}" else "Log set ${slot.setIndex}", onClick = onToggle),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Filled.Check, contentDescription = null,
                tint = if (done != null) Palette.surfaceBase else Palette.textTertiary)
        }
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
