package com.noop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.Search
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
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.noop.data.LiftProgramRow
import com.noop.data.LiftSessionRow
import com.noop.data.LiftSetEntity
import com.noop.data.TargetLift
import com.noop.data.TargetExerciseStore
import com.noop.data.TargetExercises
import com.noop.data.TargetLiftPlus
import com.noop.data.TargetLiftStore
import com.noop.data.TargetRoutineLine
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Fork: the lifting logger's screens other than the running session ([TargetLiftSession.kt]):
 *  - [TargetWorkoutGrid]: Today's "Start Workout…": the four most-used routines (topped up with workout
 *    types until there are four routines) and a bottom-right "Select…". One tap starts a routine.
 *  - the Lift Log (Manage): routines, units, recent sessions with volume against recent weeks.
 *  - the routine editor and a session's detail.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TargetWorkoutGrid(
    vm: AppViewModel,
    workouts: List<com.noop.data.WorkoutRow>,
    activeSport: String?,
    onOpenSession: () -> Unit,
    startSport: (com.noop.analytics.Sport) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val live by TargetLiftController.live.collectAsStateWithLifecycle()
    val active by vm.activeWorkout.collectAsStateWithLifecycle()
    var routines by remember { mutableStateOf<List<LiftProgramRow>>(emptyList()) }
    var revision by remember { mutableStateOf(0) }
    var showLog by remember { mutableStateOf(false) }
    var selecting by remember { mutableStateOf(false) }
    var pickingType by remember { mutableStateOf(false) }
    var creating by remember { mutableStateOf(false) }
    var busyWorkout by remember { mutableStateOf(false) }

    // Each routine's exercises, for its picture.
    var routineLines by remember { mutableStateOf<Map<String, List<String>>>(emptyMap()) }
    val muscles = rememberExerciseMuscles(vm.deviceId, revision)
    LaunchedEffect(routines, revision) {
        val store = TargetLiftStore.from(context)
        routineLines = routines.associate { r -> r.id to runCatching { store.routineLines(r.id).map { it.exercise } }.getOrDefault(emptyList()) }
    }

    // Smart order (TargetSmartPick.rankRoutines): rotation, weekday, time of day, place, resting muscles.
    var reasons by remember { mutableStateOf<Map<String, com.noop.data.TargetSmartPick.Pick>>(emptyMap()) }
    var tick by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(15 * 60_000L); tick++ } }
    val todayMetric by vm.today.collectAsStateWithLifecycle()
    val lowRecovery = (todayMetric?.recovery ?: 100.0) < 34.0
    LaunchedEffect(revision, vm.deviceId, live == null, tick, lowRecovery) {
        val smart = TargetSmartGrid.smartOn(context)
        runCatching {
            val store = TargetLiftStore.from(context)
            store.seedStarterRoutines(context, vm.deviceId)
            if (!smart) {
                routines = store.rankedRoutines(vm.deviceId); reasons = emptyMap()
            } else {
                val (here, places) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    TargetPlaces.current(context) to TargetPlaces.load(context)
                }
                val ranked = store.smartRoutines(
                    vm.deviceId, java.time.ZonedDateTime.now(), here,
                    places = { evs -> TargetPlaces.attach(evs, places) { "routine:" + it.name } },
                    lowRecovery = lowRecovery,
                )
                routines = ranked.map { it.first }
                reasons = ranked.associate { (r, pick) -> r.id to pick }
            }
        }
    }
    // Resuming after a relaunch and closing with the workout: TargetWorkoutHost.

    fun startRoutine(id: String?) {
        when {
            live != null -> onOpenSession()
            active != null -> busyWorkout = true
            else -> scope.launch {
                if (id != null) TargetPlaces.record(context, "routine:$id")
                TargetLiftController.start(context, vm, id); onOpenSession()
            }
        }
    }

    // Routines only (most-used first); with fewer than three, a "New routine" tile fills in once.
    val topRoutines = routines.take(QuickStartPrefs.MAX)
    val showNew = topRoutines.size < QuickStartPrefs.MAX

    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(QuickStartKind.WORKOUT.title, style = NoopType.headline, color = Palette.textPrimary)
        Spacer(Modifier.weight(1f))
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(Metrics.cornerSm))
                .clickable(onClickLabel = "Manage routines") { showLog = true }
                .padding(horizontal = Metrics.space6, vertical = Metrics.space4),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Filled.Edit, contentDescription = null, tint = Palette.textPrimary, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(Metrics.space4))
            Text("Manage", style = NoopType.subhead, color = Palette.textPrimary)
        }
    }
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(Metrics.space8),
        verticalArrangement = Arrangement.spacedBy(Metrics.space8),
        maxItemsInEachRow = 2,
    ) {
        topRoutines.forEach { r ->
            QuickStartTile(r.name, Icons.Filled.FitnessCenter, live?.session?.programId == r.id, Modifier.weight(1f), caption = reasons[r.id]?.reason, detail = reasons[r.id]?.detail,
                picture = { TargetRoutineThumb(routineLines[r.id].orEmpty(), muscles, 46.dp, 46.dp) }) {
                startRoutine(r.id)
            }
        }
        if (showNew) {
            QuickStartTile(if (routines.isEmpty()) "Create a routine" else "New routine", Icons.Filled.Add, false, Modifier.weight(1f)) {
                creating = true
            }
        }
        // "Select…" is always the bottom-right tile: with an even number of picks, a gap fills the left.
        if ((topRoutines.size + if (showNew) 1 else 0) % 2 == 0) Spacer(Modifier.weight(1f))
        QuickStartTile("Select…", Icons.Filled.Search, false, Modifier.weight(1f)) { selecting = true }
    }

    if (selecting) {
        AlertDialog(
            onDismissRequest = { selecting = false },
            title = { Text(QuickStartKind.WORKOUT.title) },
            text = {
                LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    if (routines.isNotEmpty()) item {
                        Text("Routines", style = NoopType.footnote, color = Palette.textSecondary, modifier = Modifier.padding(vertical = Metrics.space4))
                    }
                    items(routines, key = { it.id }) { r ->
                        SelectRow(r.name, Icons.Filled.FitnessCenter, { TargetRoutineThumb(routineLines[r.id].orEmpty(), muscles, 54.dp, 45.dp) }) { selecting = false; startRoutine(r.id) }
                    }
                    item { SelectRow(if (routines.isEmpty()) "Create a routine" else "New routine", Icons.Filled.Add) { selecting = false; creating = true } }
                    item { SelectRow("Empty lifting session", Icons.Filled.FitnessCenter) { selecting = false; startRoutine(null) } }
                    item { SelectRow("Other workout types…", Icons.Filled.Search) { selecting = false; pickingType = true } }
                }
            },
            confirmButton = {},
            dismissButton = { OutlinedButton(onClick = { selecting = false }) { Text("Cancel") } },
        )
    }
    if (pickingType) {
        QuickStartPicker(QuickStartKind.WORKOUT, onDismiss = { pickingType = false }, onPick = { pickingType = false; startSport(it) })
    }
    if (busyWorkout) {
        AlertDialog(
            onDismissRequest = { busyWorkout = false },
            title = { Text("A workout is already running") },
            text = { Text("End it first (tap the \"in progress\" tile), then start the routine.") },
            confirmButton = { Button(onClick = { busyWorkout = false }) { Text("OK") } },
        )
    }
    if (showLog) {
        TargetLiftLogDialog(vm, onClose = { showLog = false; revision++ })
    }
    if (creating) {
        TargetRoutineEditorDialog(deviceId = vm.deviceId, routine = null, onClose = { creating = false; revision++ })
    }
}

@Composable
private fun SelectRow(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, picture: (@Composable () -> Unit)? = null, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = Metrics.space10),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (picture != null) picture() else Icon(icon, contentDescription = null, tint = Palette.accent, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(Metrics.space12))
        Text(label, style = NoopType.body, color = Palette.textPrimary)
    }
}

// MARK: - Lift Log

@Composable
internal fun FullScreen(title: String, onClose: () -> Unit, actions: @Composable () -> Unit = {}, content: @Composable () -> Unit) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        // The dialog window stops above the gesture bar, so whatever is beneath showed through there. A full dim
        // turns that strip black, like the status bar above.
        val window = (androidx.compose.ui.platform.LocalView.current.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window
        androidx.compose.runtime.SideEffect { window?.setDimAmount(1f) }
        Box(Modifier.fillMaxSize().background(Palette.surfaceBase)) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = Metrics.space8, vertical = Metrics.space8),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onClose) { Icon(Icons.Filled.Close, contentDescription = "Close", tint = Palette.textPrimary) }
                    Text(title, style = NoopType.title2, color = Palette.textPrimary, modifier = Modifier.weight(1f),
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    actions()
                }
                content()
            }
        }
    }
}

/** One finished session with its sets, for the Lift Log list. */
private data class SessionSummary(val session: LiftSessionRow, val sets: List<LiftSetEntity>, val volumeKg: Double?, val vsRecent: Double?)

/**
 * Volume against the same routine's previous (up to 4) sessions: +0.15 = 15% more. Null without history.
 * [older] is newest first and excludes the session itself.
 */
internal fun volumeVsRecent(volumeKg: Double?, older: List<Double?>): Double? {
    val v = volumeKg ?: return null
    val prior = older.filterNotNull().filter { it > 0.0 }.take(4)
    if (prior.isEmpty()) return null
    return v / prior.average() - 1.0
}

@Composable
private fun TargetLiftLogDialog(vm: AppViewModel, onClose: () -> Unit) {
    val context = LocalContext.current
    val store = remember { TargetLiftStore.from(context) }
    val scope = rememberCoroutineScope()
    var pounds by remember { mutableStateOf(TargetLift.usesPounds(context)) }
    var routines by remember { mutableStateOf<List<LiftProgramRow>>(emptyList()) }
    var sessions by remember { mutableStateOf<List<SessionSummary>>(emptyList()) }
    var revision by remember { mutableStateOf(0) }
    var editing by remember { mutableStateOf<LiftProgramRow?>(null) }
    var creating by remember { mutableStateOf(false) }
    var detail by remember { mutableStateOf<SessionSummary?>(null) }
    var showExercises by remember { mutableStateOf(false) } // fork: exercise library
    var logging by remember { mutableStateOf(false) }

    var routineInfo by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var routineLines by remember { mutableStateOf<Map<String, List<String>>>(emptyMap()) }
    val muscles = rememberExerciseMuscles(vm.deviceId, revision to showExercises)

    LaunchedEffect(revision) {
        routines = runCatching { store.routines(vm.deviceId) }.getOrDefault(emptyList())
        routineInfo = runCatching {
            val past = store.recentSessions(vm.deviceId, 500).groupBy { it.programId }
            routines.associate { r ->
                val lines = store.routineLines(r.id)
                routineLines = routineLines + (r.id to lines.map { it.exercise })
                val done = past[r.id].orEmpty()
                val last = done.maxOfOrNull { it.startTs }?.let { Instant.ofEpochSecond(it).atZone(ZoneId.systemDefault()).toLocalDate() }
                r.id to TargetRoutineInfo.line(lines, TargetRoutineInfo.minutes(lines, done, TargetLiftPlus.defaultRest(context)), TargetRoutineInfo.lastDone(last, java.time.LocalDate.now()))
            }
        }.getOrDefault(emptyMap())
        val recent = runCatching { store.recentSessions(vm.deviceId, 40) }.getOrDefault(emptyList())
        val withSets = recent.map { s -> s to runCatching { store.sets(s.id) }.getOrDefault(emptyList()) }
        sessions = withSets.mapIndexed { i, (s, sets) ->
            val vol = TargetLift.volumeKg(sets)
            val older = withSets.drop(i + 1).filter { it.first.programName == s.programName }.map { TargetLift.volumeKg(it.second) }
            SessionSummary(s, sets, vol, volumeVsRecent(vol, older))
        }
    }

    FullScreen("Lift Log", onClose) {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(Metrics.space16),
            verticalArrangement = Arrangement.spacedBy(Metrics.gap),
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Routines", style = NoopType.headline, color = Palette.textPrimary, modifier = Modifier.weight(1f))
                    TextButton(onClick = { creating = true }) {
                        Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(Metrics.space4)); Text("New routine")
                    }
                }
            }
            if (routines.isEmpty()) {
                item { Text("No routines yet. Create one, for example \"Chest Day\".", style = NoopType.subhead, color = Palette.textSecondary) }
            }
            items(routines, key = { it.id }) { r ->
                NoopCard(padding = Metrics.cardPadding, modifier = Modifier.clickable { editing = r }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TargetRoutineThumb(routineLines[r.id].orEmpty(), muscles, 72.dp, 60.dp)
                        Spacer(Modifier.width(Metrics.space12))
                        Column(Modifier.weight(1f)) {
                            Text(r.name, style = NoopType.body, color = Palette.textPrimary)
                            routineInfo[r.id]?.let { Text(it, style = NoopType.footnote, color = Palette.textSecondary) }
                        }
                        Icon(Icons.Filled.Edit, contentDescription = "Edit ${r.name}", tint = Palette.textSecondary)
                    }
                }
            }
            item {
                NoopCard(padding = Metrics.cardPadding, modifier = Modifier.clickable { showExercises = true }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Exercises", style = NoopType.body, color = Palette.textPrimary)
                            Text("Add your own, rename, set muscles and equipment", style = NoopType.footnote, color = Palette.textSecondary)
                        }
                        Icon(Icons.Filled.Edit, contentDescription = "Manage exercises", tint = Palette.textSecondary)
                    }
                }
            }
            item {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = Metrics.space8)) {
                    Text("Weights in", style = NoopType.subhead, color = Palette.textSecondary, modifier = Modifier.weight(1f))
                    listOf(true to "lb", false to "kg").forEach { (lb, label) ->
                        val selected = pounds == lb
                        TextButton(onClick = { pounds = lb; TargetLift.setUsesPounds(context, lb) }) {
                            Text(label, color = if (selected) Palette.accent else Palette.textTertiary, style = NoopType.headline)
                        }
                    }
                }
            }
            item { TargetLiftStrainCard() }
            item { TargetLiftWeekCard(vm.deviceId, revision, pounds) }
            item {
                TargetLiftCalendar(vm.deviceId, revision) { row ->
                    detail = sessions.firstOrNull { it.session.id == row.id }
                        ?: SessionSummary(row, emptyList(), null, null).also {
                            scope.launch {
                                val sets = runCatching { store.sets(row.id) }.getOrDefault(emptyList())
                                detail = SessionSummary(row, sets, TargetLift.volumeKg(sets), null)
                            }
                        }
                }
            }
            item {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = Metrics.space8)) {
                    Text("Recent sessions", style = NoopType.headline, color = Palette.textPrimary, modifier = Modifier.weight(1f))
                    TextButton(onClick = { logging = true }) {
                        Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(Metrics.space4)); Text("Log past")
                    }
                }
            }
            if (sessions.isEmpty()) {
                item { Text("Finished sessions appear here.", style = NoopType.subhead, color = Palette.textSecondary) }
            }
            items(sessions, key = { it.session.id }) { s ->
                NoopCard(padding = Metrics.cardPadding, modifier = Modifier.clickable { detail = s }) {
                    Column(verticalArrangement = Arrangement.spacedBy(Metrics.space4)) {
                        Row {
                            Text(s.session.programName ?: "Lifting", style = NoopType.body, color = Palette.textPrimary, modifier = Modifier.weight(1f))
                            Text(dateLabel(s.session.startTs), style = NoopType.footnote, color = Palette.textSecondary)
                        }
                        Text(sessionLine(s, pounds), style = NoopType.footnote, color = Palette.textSecondary)
                    }
                }
            }
        }
    }

    if (creating || editing != null) {
        TargetRoutineEditorDialog(vm.deviceId, editing, onClose = { creating = false; editing = null; revision++ })
    }
    detail?.let { s -> SessionDetailDialog(vm, s, pounds, onClose = { detail = null; revision++ }) }
    if (logging) TargetLiftSessionEditor(vm, null) { logging = false; revision++ }
    if (showExercises) TargetExerciseLibraryDialog(vm.deviceId, onClose = { showExercises = false; revision++ })
}

private fun sessionLine(s: SessionSummary, pounds: Boolean): String {
    val unit = if (pounds) "lb" else "kg"
    val n = s.sets.count { (it.reps ?: 0) > 0 }
    val vol = s.volumeKg?.let { "${TargetLift.formatNumber(Math.round(TargetLift.toDisplay(it, pounds)).toDouble())} $unit" }
    val vs = s.vsRecent?.let { d ->
        val pct = Math.round(d * 100)
        when {
            pct > 0 -> ", $pct% above recent"
            pct < 0 -> ", ${-pct}% below recent"
            else -> ", same as recent"
        }
    } ?: ""
    val load = com.noop.data.TargetLiftLoad.muscularLoad(s.session)?.let { "load ${com.noop.data.TargetLiftLoad.formatLoad(it)}" }
    val rpe = s.session.sessionRpe?.let { "RPE ${TargetLift.formatNumber(it)}" }
    return listOfNotNull("$n sets", vol?.let { "volume $it$vs" }, rpe, load).joinToString(" · ")
}

private val dateFmt = DateTimeFormatter.ofPattern("EEE d MMM", Locale.getDefault())
private fun dateLabel(ts: Long): String = Instant.ofEpochSecond(ts).atZone(ZoneId.systemDefault()).format(dateFmt)

@Composable
private fun SessionDetailDialog(vm: AppViewModel, s: SessionSummary, pounds: Boolean, onClose: () -> Unit) {
    val deviceId = vm.deviceId
    val context = LocalContext.current
    var editingSets by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var confirmDelete by remember { mutableStateOf(false) }
    var history by remember { mutableStateOf<String?>(null) }
    val unit = if (pounds) "lb" else "kg"
    val byExercise = s.sets.groupBy { it.exercise }
    val muscles = rememberExerciseMuscles(deviceId, s.session.id)
    val lit = litOfSets(s.sets, muscles)
    FullScreen("${s.session.programName ?: "Lifting"} · ${dateLabel(s.session.startTs)}", onClose, actions = {
        IconButton(onClick = { editingSets = true }) { Icon(Icons.Filled.Edit, contentDescription = "Edit session", tint = Palette.textSecondary) }
        IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Filled.Delete, contentDescription = "Delete session", tint = Palette.textSecondary) }
    }) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(Metrics.space16), verticalArrangement = Arrangement.spacedBy(Metrics.gap)) {
            item { Text(sessionLine(s, pounds), style = NoopType.subhead, color = Palette.textSecondary) }
            if (!lit.isEmpty) item { NoopCard(padding = Metrics.cardPadding) { TargetBodyMap(lit) } }
            items(byExercise.entries.toList(), key = { it.key }) { (exercise, sets) ->
                NoopCard(padding = Metrics.cardPadding, modifier = Modifier.clickable { history = exercise }) {
                    Column(verticalArrangement = Arrangement.spacedBy(Metrics.space4)) {
                        Text(exercise, style = NoopType.headline, color = Palette.textPrimary)
                        sets.sortedBy { it.setIndex }.forEach { set ->
                            val type = TargetLiftPlus.typeOf(set)
                            Text((if (type == TargetLiftPlus.SetType.WORKING) "Set ${set.setIndex}" else "${type.label}") +
                                ": ${TargetLift.formatWeight(set.weightKg, pounds)} $unit × ${set.reps ?: "–"}" + (set.rpe?.let { " @ RPE ${TargetLift.formatNumber(it)}" } ?: ""),
                                style = NoopType.bodyNumber, color = Palette.textPrimary)
                        }
                        TargetLift.bestSet(sets)?.let { b ->
                            TargetLift.estimatedOneRepMaxKg(b.weightKg, b.reps)?.let { e ->
                                Text("Estimated 1-rep max: ${TargetLift.formatWeight(e, pounds)} $unit", style = NoopType.footnote, color = Palette.textSecondary)
                            }
                        }
                        Text("Tap for history", style = NoopType.caption, color = Palette.accent)
                    }
                }
            }
        }
    }
    history?.let { ExerciseHistoryDialog(deviceId, it, pounds, onClose = { history = null }) }
    if (editingSets) TargetLiftSessionEditor(vm, s.session) { saved -> editingSets = false; if (saved) onClose() }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete this session's sets?") },
            text = { Text("The logged sets are deleted. The workout itself (heart rate, strain) stays in Workouts.") },
            confirmButton = {
                Button(onClick = {
                    confirmDelete = false
                    scope.launch { TargetLiftStore.from(context).deleteSession(s.session.id); onClose() }
                }, colors = ButtonDefaults.buttonColors(containerColor = Palette.statusCritical)) { Text("Delete") }
            },
            dismissButton = { OutlinedButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun ExerciseHistoryDialog(deviceId: String, exercise: String, pounds: Boolean, onClose: () -> Unit) {
    val context = LocalContext.current
    val unit = if (pounds) "lb" else "kg"
    var rows by remember { mutableStateOf<List<Pair<Long, List<LiftSetEntity>>>>(emptyList()) }
    LaunchedEffect(exercise) {
        val h = runCatching { TargetLiftStore.from(context).history(deviceId, exercise) }.getOrDefault(emptyList())
        rows = h.groupBy { it.sessionStartTs }.map { (ts, list) -> ts to list.map { it.set } }.sortedByDescending { it.first }
    }
    val best = TargetLift.bestSet(rows.flatMap { it.second })
    val records = TargetLiftPlus.records(rows.flatMap { it.second })
    val points = progressPoints(rows)
    FullScreen(exercise, onClose) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(Metrics.space16), verticalArrangement = Arrangement.spacedBy(Metrics.gap)) {
            if (points.size >= 2) item { NoopCard(padding = Metrics.cardPadding) { TargetLiftProgressChart(points, pounds) } }
            if (!records.isEmpty) item {
                NoopCard(padding = Metrics.cardPadding) {
                    Column(verticalArrangement = Arrangement.spacedBy(Metrics.space4)) {
                        Text("Personal records", style = NoopType.headline, color = Palette.textPrimary)
                        records.maxWeightKg?.let { Text("Heaviest weight: ${TargetLift.formatWeight(it, pounds)} $unit", style = NoopType.bodyNumber, color = Palette.textPrimary) }
                        records.bestE1rmKg?.let { Text("Best est. 1-rep max: ${TargetLift.formatWeight(it, pounds)} $unit", style = NoopType.bodyNumber, color = Palette.textPrimary) }
                        records.bestSetVolumeKg?.let { Text("Best set (weight × reps): ${TargetLift.formatNumber(Math.round(TargetLift.toDisplay(it, pounds)).toDouble())} $unit", style = NoopType.bodyNumber, color = Palette.textPrimary) }
                    }
                }
            }
            best?.let { b ->
                item {
                    Text(
                        "Best set: ${TargetLift.formatWeight(b.weightKg, pounds)} $unit × ${b.reps}" +
                            (TargetLift.estimatedOneRepMaxKg(b.weightKg, b.reps)?.let { " (est. 1-rep max ${TargetLift.formatWeight(it, pounds)} $unit)" } ?: ""),
                        style = NoopType.subhead, color = Palette.textPrimary,
                    )
                }
            }
            items(rows, key = { it.first }) { (ts, sets) ->
                NoopCard(padding = Metrics.cardPadding) {
                    Column(verticalArrangement = Arrangement.spacedBy(Metrics.space4)) {
                        Text(dateLabel(ts), style = NoopType.subhead, color = Palette.textSecondary)
                        Text(TargetLift.summary(sets, pounds).ifEmpty { "–" }, style = NoopType.bodyNumber, color = Palette.textPrimary)
                    }
                }
            }
        }
    }
}

// MARK: - Routine editor

private class EditLine(exercise: String, sets: String, reps: String, weight: String, rest: String = "") {
    var exercise by mutableStateOf(exercise)
    var sets by mutableStateOf(sets)
    var reps by mutableStateOf(reps)
    var weight by mutableStateOf(weight)
    var rest by mutableStateOf(rest)
}

@Composable
fun TargetRoutineEditorDialog(deviceId: String, routine: LiftProgramRow?, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember { TargetLiftStore.from(context) }
    val pounds = remember { TargetLift.usesPounds(context) }
    val unit = if (pounds) "lb" else "kg"
    var name by remember { mutableStateOf(routine?.name ?: "") }
    val lines = remember { mutableStateListOf<EditLine>() }
    var groups by remember { mutableStateOf(routine?.let { TargetLiftPlus.supersets(context, TargetLiftPlus.programKey(it.id)) }.orEmpty()) }
    var loaded by remember { mutableStateOf(routine == null) }
    var picking by remember { mutableStateOf(false) }
    var swapping by remember { mutableStateOf<EditLine?>(null) }
    var editingExercise by remember { mutableStateOf<Pair<TargetExercises.Item?, String>?>(null) }
    var menuFor by remember { mutableStateOf<EditLine?>(null) }
    val exerciseStore = remember { TargetExerciseStore(context) }
    val muscles = rememberExerciseMuscles(deviceId, lines.map { it.exercise } to (editingExercise == null))
    var confirmDelete by remember { mutableStateOf(false) }

    LaunchedEffect(routine?.id) {
        if (routine != null) {
            val existing = runCatching { store.routineLines(routine.id) }.getOrDefault(emptyList())
            lines.clear()
            existing.forEach {
                lines.add(EditLine(it.exercise, it.sets.toString(), it.reps?.toString() ?: "",
                    it.weightKg?.let { kg -> TargetLift.formatWeight(kg, pounds) } ?: "", it.restSec?.toString() ?: ""))
            }
            loaded = true
        }
    }

    fun save() {
        val clean = lines.filter { it.exercise.isNotBlank() }.map {
            TargetRoutineLine(
                exercise = it.exercise.trim(),
                sets = TargetLift.parse(it.sets)?.toInt()?.coerceIn(1, 20) ?: 3,
                reps = TargetLift.parse(it.reps)?.toInt(),
                weightKg = TargetLift.parse(it.weight)?.let { w -> TargetLift.toKg(w, pounds) },
                restSec = TargetLift.parse(it.rest)?.toInt()?.coerceIn(0, 900),
            )
        }
        scope.launch {
            val pid = store.saveRoutine(deviceId, routine?.id, name, clean)
            TargetLiftPlus.saveSupersets(context, TargetLiftPlus.programKey(pid), groups)
            onClose()
        }
    }

    FullScreen(if (routine == null) "New routine" else "Edit routine", onClose, actions = {
        if (routine != null) {
            IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Filled.Delete, contentDescription = "Delete routine", tint = Palette.textSecondary) }
        }
        Button(onClick = { save() }, enabled = loaded && name.isNotBlank()) { Text("Save") }
    }) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(Metrics.space16), verticalArrangement = Arrangement.spacedBy(Metrics.gap)) {
            item {
                OutlinedTextField(
                    value = name, onValueChange = { name = it.take(60) }, singleLine = true,
                    label = { Text("Routine name, e.g. Chest Day") }, modifier = Modifier.fillMaxWidth(),
                )
            }
            item {
                Text("Targets are only suggestions: during a session each set is pre-filled with what you lifted last time.",
                    style = NoopType.footnote, color = Palette.textSecondary)
            }
            itemsIndexed(lines, key = { i, l -> System.identityHashCode(l) }) { i, l ->
                val gi = TargetLiftPlus.groupIndexes(lines.map { it.exercise }, groups)
                val g = gi.getOrNull(i)
                if (g != null && gi.getOrNull(i - 1) != g) {
                    Text("Superset ${'A' + g} · done back to back, rest after the last", style = NoopType.caption, color = Palette.accent,
                        modifier = Modifier.padding(bottom = Metrics.space4))
                }
                NoopCard(padding = Metrics.space12, modifier = if (g != null) Modifier.border(2.dp, Palette.accent.copy(alpha = 0.6f), RoundedCornerShape(Metrics.cardRadius)) else Modifier) {
                    Column(verticalArrangement = Arrangement.spacedBy(Metrics.space8)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TargetExerciseThumb(l.exercise, muscles, 54.dp, 45.dp)
                            Spacer(Modifier.width(Metrics.space8))
                            Box(Modifier.weight(1f)) {
                                Row(
                                    Modifier.clip(RoundedCornerShape(Metrics.cornerSm)).clickable(onClickLabel = "Change ${l.exercise}") { menuFor = l },
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(l.exercise, style = NoopType.headline, color = Palette.textPrimary, modifier = Modifier.weight(1f, fill = false),
                                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    Spacer(Modifier.width(Metrics.space4))
                                    Icon(Icons.Filled.Edit, contentDescription = null, tint = Palette.textTertiary, modifier = Modifier.size(16.dp))
                                }
                                DropdownMenu(expanded = menuFor === l, onDismissRequest = { menuFor = null }, modifier = Modifier.background(Palette.surfaceRaised)) {
                                    DropdownMenuItem(
                                        text = { Text("Swap for another exercise", style = NoopType.body, color = Palette.textPrimary) },
                                        onClick = { menuFor = null; swapping = l },
                                    )
                                    val gi = TargetLiftPlus.groupIndexes(lines.map { it.exercise }, groups)
                                    if (gi.getOrNull(i) != null) MenuRow("Remove from superset") { menuFor = null; groups = TargetLiftPlus.toggleSuperset(lines.map { it.exercise }, groups, i) }
                                    else if (i < lines.size - 1) MenuRow("Superset with the next exercise") { menuFor = null; groups = TargetLiftPlus.toggleSuperset(lines.map { it.exercise }, groups, i) }
                                    DropdownMenuItem(
                                        text = { Text("Edit this exercise (name, muscles)", style = NoopType.body, color = Palette.textPrimary) },
                                        onClick = {
                                            menuFor = null
                                            scope.launch {
                                                val item = runCatching { exerciseStore.items(deviceId) }.getOrDefault(emptyList())
                                                    .firstOrNull { it.name.equals(l.exercise, ignoreCase = true) }
                                                editingExercise = item to l.exercise
                                            }
                                        },
                                    )
                                }
                            }
                            IconButton(onClick = { if (i > 0) { lines.removeAt(i); lines.add(i - 1, l) } }, enabled = i > 0) {
                                Icon(Icons.Filled.ArrowUpward, contentDescription = "Move up")
                            }
                            IconButton(onClick = { if (i < lines.size - 1) { lines.removeAt(i); lines.add(i + 1, l) } }, enabled = i < lines.size - 1) {
                                Icon(Icons.Filled.ArrowDownward, contentDescription = "Move down")
                            }
                            IconButton(onClick = { lines.removeAt(i) }) {
                                Icon(Icons.Filled.Close, contentDescription = "Remove ${l.exercise}")
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(Metrics.space8)) {
                            LabeledNumber("Sets", l.sets, false, Modifier.weight(1f)) { l.sets = it }
                            LabeledNumber("Reps", l.reps, false, Modifier.weight(1f)) { l.reps = it }
                            LabeledNumber(unit, l.weight, true, Modifier.weight(1f)) { l.weight = it }
                            LabeledNumber("Rest s", l.rest, false, Modifier.weight(1f)) { l.rest = it }
                        }
                    }
                }
            }
            item {
                OutlinedButton(onClick = { picking = true }, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Filled.Add, contentDescription = null)
                    Spacer(Modifier.width(Metrics.space6)); Text("Add exercise")
                }
            }
        }
    }

    fun renameLines(old: String, new: String) = lines.forEach { if (it.exercise.equals(old, ignoreCase = true)) it.exercise = new }
    if (picking) {
        TargetExercisePicker(deviceId, lines.map { it.exercise }, onDismiss = { picking = false }, onRenamed = ::renameLines) { picked ->
            picking = false
            if (picked.isNotBlank()) lines.add(EditLine(picked, "3", "10", ""))
        }
    }
    swapping?.let { line ->
        TargetExercisePicker(deviceId, lines.map { it.exercise }, title = "Swap ${line.exercise}", onDismiss = { swapping = null }, onRenamed = ::renameLines) { picked ->
            swapping = null
            if (picked.isNotBlank()) line.exercise = picked
        }
    }
    editingExercise?.let { (item, name) ->
        TargetExerciseEditor(deviceId, item, initialName = name, onDismiss = { editingExercise = null }) { old, new ->
            editingExercise = null
            if (old != null && new != null) renameLines(old, new)
        }
    }
    if (confirmDelete && routine != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete ${routine.name}?") },
            text = { Text("The routine is removed. Sessions you already did keep their sets and name.") },
            confirmButton = {
                Button(onClick = {
                    confirmDelete = false
                    scope.launch { store.deleteRoutine(routine.id); onClose() }
                }, colors = ButtonDefaults.buttonColors(containerColor = Palette.statusCritical)) { Text("Delete") }
            },
            dismissButton = { OutlinedButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun LabeledNumber(label: String, value: String, decimal: Boolean, modifier: Modifier, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = { v -> onChange(v.filter { it.isDigit() || (decimal && (it == '.' || it == ',')) }.take(6)) },
        label = { Text(label) },
        singleLine = true,
        textStyle = NoopType.bodyNumber,
        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
            keyboardType = if (decimal) androidx.compose.ui.text.input.KeyboardType.Decimal else androidx.compose.ui.text.input.KeyboardType.Number,
        ),
        modifier = modifier,
    )
}
