package com.noop.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.noop.data.LiftMuscle
import com.noop.data.LiftProgramRow
import com.noop.data.LiftSessionRow
import com.noop.data.LiftSetEntity
import com.noop.data.TargetExerciseStore
import com.noop.data.TargetExercises
import com.noop.data.TargetLift
import com.noop.data.TargetLiftLoad
import com.noop.data.TargetLiftPlus
import com.noop.data.TargetLiftPlus.SetType
import com.noop.data.TargetLiftStore
import com.noop.data.WorkoutRow
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.TemporalAdjusters
import java.util.Locale

/**
 * Fork: lifting history (Phase 2): the week at a glance, a month calendar of sessions, an estimated
 * 1-rep-max chart per exercise, and the editor for fixing a past session or logging one after the fact.
 */

private val zone: ZoneId get() = ZoneId.systemDefault()
private fun startOf(d: LocalDate) = d.atStartOfDay(zone).toEpochSecond()
private fun dayOf(ts: Long) = Instant.ofEpochSecond(ts).atZone(zone).toLocalDate()

/** This week (from Monday): sessions, working sets, volume and sets per muscle group. */
@Composable
fun TargetLiftWeekCard(deviceId: String, revision: Int, pounds: Boolean) {
    val context = LocalContext.current
    var sessions by remember { mutableStateOf(0) }
    var load by remember { mutableStateOf<Double?>(null) }
    var sets by remember { mutableStateOf<List<LiftSetEntity>>(emptyList()) }
    var groups by remember { mutableStateOf<Map<TargetExercises.Group, Double>>(emptyMap()) }
    LaunchedEffect(deviceId, revision) {
        runCatching {
            val store = TargetLiftStore.from(context)
            val monday = LocalDate.now(zone).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            val list = store.sessionsBetween(deviceId, startOf(monday), startOf(monday.plusDays(7))).filter { it.endTs != null }
            val all = store.setsForSessions(list.map { it.id })
            val items = TargetExerciseStore(context).items(deviceId).associateBy { it.name.lowercase() }
            sessions = list.size
            load = list.mapNotNull { TargetLiftLoad.muscularLoad(it) }.takeIf { it.isNotEmpty() }?.sum()
            sets = all
            groups = TargetLiftPlus.groupSets(all) { n -> items[n.lowercase()]?.let { it.primary to it.secondary } ?: (null to emptyList<LiftMuscle>()) }
        }
    }
    val unit = if (pounds) "lb" else "kg"
    NoopCard(padding = Metrics.cardPadding) {
        Column(verticalArrangement = Arrangement.spacedBy(Metrics.space8)) {
            Text("This week", style = NoopType.headline, color = Palette.textPrimary)
            val working = sets.count { !it.isWarmup && (it.reps ?: 0) > 0 }
            val vol = TargetLift.volumeKg(sets)?.let { "${TargetLift.formatNumber(Math.round(TargetLift.toDisplay(it, pounds)).toDouble())} $unit" }
            Text(
                listOfNotNull("$sessions session${if (sessions == 1) "" else "s"}", "$working sets", vol?.let { "volume $it" }).joinToString(" · "),
                style = NoopType.subhead, color = Palette.textSecondary,
            )
            load?.let { Text("Muscular load ${TargetLiftLoad.formatLoad(it)} (rated sessions, RPE × minutes)", style = NoopType.footnote, color = Palette.textSecondary) }
            if (groups.isNotEmpty()) {
                Text("Sets by muscle group (main muscle 1, also-works ½)", style = NoopType.caption, color = Palette.textTertiary)
                MuscleBars(groups)
            }
        }
    }
}

/** A month of sessions: lifting days are filled; tap one to open its session. */
@Composable
fun TargetLiftCalendar(deviceId: String, revision: Int, onOpen: (LiftSessionRow) -> Unit) {
    val context = LocalContext.current
    var month by remember { mutableStateOf(YearMonth.now(zone)) }
    var byDay by remember { mutableStateOf<Map<LocalDate, List<LiftSessionRow>>>(emptyMap()) }
    var choose by remember { mutableStateOf<List<LiftSessionRow>?>(null) }
    LaunchedEffect(deviceId, month, revision) {
        byDay = runCatching {
            TargetLiftStore.from(context).sessionsBetween(deviceId, startOf(month.atDay(1)), startOf(month.plusMonths(1).atDay(1)))
                .filter { it.endTs != null }.groupBy { dayOf(it.startTs) }
        }.getOrDefault(emptyMap())
    }
    val today = LocalDate.now(zone)
    NoopCard(padding = Metrics.cardPadding) {
        Column(verticalArrangement = Arrangement.spacedBy(Metrics.space6)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { month = month.minusMonths(1) }) { Icon(Icons.Filled.ChevronLeft, contentDescription = "Previous month", tint = Palette.textSecondary) }
                Text(
                    "${month.month.getDisplayName(TextStyle.FULL, Locale.getDefault())} ${month.year} · ${byDay.values.sumOf { it.size }} sessions",
                    style = NoopType.subhead, color = Palette.textPrimary, textAlign = TextAlign.Center, modifier = Modifier.weight(1f),
                )
                IconButton(onClick = { month = month.plusMonths(1) }, enabled = month < YearMonth.now(zone)) {
                    Icon(Icons.Filled.ChevronRight, contentDescription = "Next month", tint = Palette.textSecondary)
                }
            }
            Row {
                listOf("M", "T", "W", "T", "F", "S", "S").forEach {
                    Text(it, style = NoopType.caption, color = Palette.textTertiary, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
                }
            }
            val lead = month.atDay(1).dayOfWeek.value - 1
            val cells = List(lead) { null } + (1..month.lengthOfMonth()).map { month.atDay(it) }
            cells.chunked(7).forEach { week ->
                Row {
                    week.forEach { d ->
                        Box(Modifier.weight(1f).height(40.dp), contentAlignment = Alignment.Center) {
                            if (d != null) {
                                val list = byDay[d].orEmpty()
                                val has = list.isNotEmpty()
                                Box(
                                    Modifier.size(34.dp).clip(CircleShape)
                                        .then(if (has) Modifier.background(Palette.accent) else Modifier)
                                        .then(if (d == today) Modifier.border(2.dp, Palette.accent, CircleShape) else Modifier)
                                        .then(if (has) Modifier.clickable { if (list.size == 1) onOpen(list.first()) else choose = list } else Modifier),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text("${d.dayOfMonth}", style = NoopType.footnote,
                                        color = if (has) Palette.surfaceBase else if (d > today) Palette.textTertiary else Palette.textPrimary)
                                }
                            }
                        }
                    }
                    repeat(7 - week.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
    choose?.let { list ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { choose = null },
            title = { Text(dayOf(list.first().startTs).format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.getDefault()))) },
            text = {
                Column {
                    list.forEach { s ->
                        Text("${s.programName ?: "Lifting"} · ${timeLabel(s.startTs)}", style = NoopType.body, color = Palette.textPrimary,
                            modifier = Modifier.fillMaxWidth().clickable { choose = null; onOpen(s) }.padding(vertical = Metrics.space10))
                    }
                }
            },
            confirmButton = {},
            dismissButton = { OutlinedButton(onClick = { choose = null }) { Text("Cancel") } },
        )
    }
}

private fun timeLabel(ts: Long) = Instant.ofEpochSecond(ts).atZone(zone).format(DateTimeFormatter.ofPattern("HH:mm"))

/**
 * Best estimated 1-rep max per session over time (heaviest weight where reps are too high to estimate),
 * oldest left. [points] are (session start, kg).
 */
@Composable
fun TargetLiftProgressChart(points: List<Pair<Long, Double>>, pounds: Boolean) {
    if (points.size < 2) return
    val unit = if (pounds) "lb" else "kg"
    val vals = points.map { TargetLift.toDisplay(it.second, pounds) }
    val lo = vals.min()
    val hi = vals.max()
    val line = Palette.accent
    val grid = Palette.hairlineStrong
    Column(verticalArrangement = Arrangement.spacedBy(Metrics.space4)) {
        Row {
            Text("Best set, est. 1-rep max ($unit)", style = NoopType.caption, color = Palette.textSecondary, modifier = Modifier.weight(1f))
            Text("${TargetLift.formatNumber(lo)} – ${TargetLift.formatNumber(hi)}", style = NoopType.caption, color = Palette.textSecondary)
        }
        Canvas(Modifier.fillMaxWidth().height(140.dp)) {
            val pad = 8.dp.toPx()
            val w = size.width - pad * 2
            val h = size.height - pad * 2
            val span = (hi - lo).takeIf { it > 0 } ?: 1.0
            fun x(i: Int) = pad + w * i / (vals.size - 1)
            fun y(v: Double) = pad + h * (1 - ((v - lo) / span)).toFloat()
            listOf(0f, 0.5f, 1f).forEach { f -> drawLine(grid, Offset(pad, pad + h * f), Offset(pad + w, pad + h * f), strokeWidth = 1f) }
            val path = Path().apply { vals.forEachIndexed { i, v -> if (i == 0) moveTo(x(i), y(v)) else lineTo(x(i), y(v)) } }
            drawPath(path, line, style = Stroke(width = 3.dp.toPx()))
            vals.forEachIndexed { i, v -> drawCircle(line, radius = 3.5.dp.toPx(), center = Offset(x(i), y(v))) }
        }
        Row {
            Text(dayOf(points.first().first).format(DateTimeFormatter.ofPattern("d MMM yy", Locale.getDefault())),
                style = NoopType.caption, color = Palette.textTertiary, modifier = Modifier.weight(1f))
            Text(dayOf(points.last().first).format(DateTimeFormatter.ofPattern("d MMM yy", Locale.getDefault())),
                style = NoopType.caption, color = Palette.textTertiary)
        }
    }
}

/** The chart's points from an exercise's history: per session, the best working set's e1RM (or its top weight). */
fun progressPoints(rows: List<Pair<Long, List<LiftSetEntity>>>): List<Pair<Long, Double>> =
    rows.sortedBy { it.first }.mapNotNull { (ts, sets) ->
        val worked = sets.filter { !it.isWarmup && (it.reps ?: 0) > 0 && (it.weightKg ?: 0.0) > 0 }
        val best = worked.mapNotNull { TargetLift.estimatedOneRepMaxKg(it.weightKg, it.reps) }.maxOrNull()
            ?: worked.maxOfOrNull { it.weightKg!! }
        best?.let { ts to it }
    }

// MARK: - Session editor (fix a past session, or log one after the fact)

private class EditSet(weight: String, reps: String, type: SetType, rpe: Double?, val original: LiftSetEntity?) {
    var weight by mutableStateOf(weight)
    var reps by mutableStateOf(reps)
    var type by mutableStateOf(type)
    var rpe by mutableStateOf(rpe)
}

private class EditExercise(val name: String) {
    val sets = mutableStateListOf<EditSet>()
}

/**
 * Edit [session]'s sets, or (session null) log a past workout: date, start, length, an optional routine to
 * start from, then the sets. A logged past workout is saved as a Weightlifting workout too, so it shows in
 * Workouts and Today and is scored from the strap's heart rate for that window when the strap has it.
 */
@Composable
fun TargetLiftSessionEditor(vm: AppViewModel, session: LiftSessionRow?, onClose: (saved: Boolean) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember { TargetLiftStore.from(context) }
    val pounds = remember { TargetLift.usesPounds(context) }
    val unit = if (pounds) "lb" else "kg"
    val exercises = remember { mutableStateListOf<EditExercise>() }
    var date by remember { mutableStateOf(session?.let { dayOf(it.startTs) } ?: LocalDate.now(zone)) }
    var time by remember { mutableStateOf(session?.let { Instant.ofEpochSecond(it.startTs).atZone(zone).toLocalTime() } ?: LocalTime.of(17, 0)) }
    var minutes by remember { mutableStateOf(session?.endTs?.let { ((it - session.startTs) / 60).toString() } ?: "60") }
    var routines by remember { mutableStateOf<List<LiftProgramRow>>(emptyList()) }
    var routine by remember { mutableStateOf<LiftProgramRow?>(null) }
    var adding by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var typeMenu by remember { mutableStateOf<EditSet?>(null) }
    var sessionRpe by remember { mutableStateOf(session?.sessionRpe) }

    fun fmt(kg: Double?) = kg?.let { TargetLift.formatWeight(it, pounds) } ?: ""

    LaunchedEffect(session?.id) {
        if (session != null) {
            val sets = store.sets(session.id)
            exercises.clear()
            sets.groupBy { it.exercise }.forEach { (name, list) ->
                exercises += EditExercise(name).also { e ->
                    list.sortedBy { it.setIndex }.forEach { s ->
                        e.sets += EditSet(fmt(s.weightKg), s.reps?.toString() ?: "", TargetLiftPlus.typeOf(s), s.rpe, s)
                    }
                }
            }
        } else {
            routines = runCatching { store.rankedRoutines(vm.deviceId) }.getOrDefault(emptyList())
        }
    }

    suspend fun loadRoutine(r: LiftProgramRow?) {
        exercises.clear()
        if (r == null) return
        store.routineLines(r.id).forEach { line ->
            val last = runCatching { store.lastTime(vm.deviceId, line.exercise, "") }.getOrDefault(emptyList())
            exercises += EditExercise(line.exercise).also { e ->
                (1..line.sets.coerceAtLeast(1)).forEach { i ->
                    val h = TargetLift.hintFor(i, last, line.weightKg, line.reps)
                    e.sets += EditSet(fmt(h.weightKg), h.reps?.toString() ?: "", SetType.WORKING, null, null)
                }
            }
        }
    }

    fun save() {
        if (saving) return
        saving = true
        scope.launch {
            val exStore = TargetExerciseStore(context)
            val target = session ?: run {
                val start = date.atTime(time).atZone(zone).toEpochSecond()
                val dur = (TargetLift.parse(minutes)?.toLong() ?: 60L).coerceIn(5, 600)
                vm.saveManualWorkout(
                    WorkoutRow(deviceId = vm.deviceId, startTs = start, endTs = start + dur * 60, sport = TargetLift.SPORT,
                        source = "manual", durationS = dur * 60.0)
                )
                LiftSessionRow(TargetLift.newId(), vm.deviceId, start, start + dur * 60, TargetLift.SPORT, routine?.id, routine?.name, sessionRpe = sessionRpe)
                    .also { store.insertSession(it) }
            }
            var ord = 0
            val rows = exercises.flatMap { e ->
                val (primary, secondary) = runCatching { exStore.musclesFor(target.deviceId, e.name) }.getOrDefault(null to null)
                e.sets.mapIndexedNotNull { i, s ->
                    val reps = TargetLift.parse(s.reps)?.toInt()?.takeIf { it > 0 } ?: return@mapIndexedNotNull null
                    val base = s.original ?: LiftSetEntity(
                        id = TargetLift.newId(), deviceId = target.deviceId, sessionId = target.id, ord = 0, exercise = e.name,
                        primaryMuscle = primary, secondaryMuscles = secondary, setIndex = 0,
                    )
                    TargetLiftPlus.withType(
                        base.copy(ord = ord++, setIndex = i + 1, exercise = e.name, reps = reps, rpe = s.rpe,
                            weightKg = TargetLift.parse(s.weight)?.let { TargetLift.toKg(it, pounds) }),
                        s.type,
                    )
                }
            }
            store.replaceSets(target.id, rows)
            if (session != null && session.sessionRpe != sessionRpe) store.setSessionRpe(session.id, sessionRpe)
            exercises.forEach { store.rememberExercise(target.deviceId, it.name, target.startTs) }
            onClose(true)
        }
    }

    FullScreen(if (session == null) "Log past workout" else "Edit ${session.programName ?: "session"}", onClose = { onClose(false) }, actions = {
        Button(onClick = { save() }, enabled = !saving && exercises.any { e -> e.sets.any { (TargetLift.parse(it.reps) ?: 0.0) > 0 } }) { Text("Save") }
    }) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(Metrics.space16), verticalArrangement = Arrangement.spacedBy(Metrics.gap)) {
            if (session == null) {
                item {
                    NoopCard(padding = Metrics.cardPadding) {
                        Column(verticalArrangement = Arrangement.spacedBy(Metrics.space8)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Metrics.space8)) {
                                OutlinedButton(onClick = {
                                    android.app.DatePickerDialog(context, { _, y, m, d -> date = LocalDate.of(y, m + 1, d) },
                                        date.year, date.monthValue - 1, date.dayOfMonth).apply {
                                        datePicker.maxDate = System.currentTimeMillis()
                                    }.show()
                                }) { Text(date.format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.getDefault()))) }
                                OutlinedButton(onClick = {
                                    android.app.TimePickerDialog(context, { _, h, m -> time = LocalTime.of(h, m) }, time.hour, time.minute, true).show()
                                }) { Text(time.format(DateTimeFormatter.ofPattern("HH:mm"))) }
                            }
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Metrics.space8)) {
                                Text("Length", style = NoopType.subhead, color = Palette.textSecondary)
                                NumberField(minutes, "60", decimal = false, onChange = { minutes = it }, modifier = Modifier.width(96.dp))
                                Text("min", style = NoopType.subhead, color = Palette.textSecondary)
                            }
                            Text("Saved as a Weightlifting workout too. If the strap was worn then, its heart rate scores the strain.",
                                style = NoopType.footnote, color = Palette.textSecondary)
                            if (routines.isNotEmpty()) {
                                Text("Start from a routine", style = NoopType.caption, color = Palette.textSecondary)
                                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Metrics.space6)) {
                                    TargetChip("None", routine == null, small = true) { routine = null; scope.launch { loadRoutine(null) } }
                                    routines.forEach { r -> TargetChip(r.name, routine?.id == r.id, small = true) { routine = r; scope.launch { loadRoutine(r) } } }
                                }
                            }
                        }
                    }
                }
            }
            item { NoopCard(padding = Metrics.cardPadding) { TargetSessionRpePicker(sessionRpe) { sessionRpe = it } } }
            itemsIndexed(exercises, key = { _, e -> System.identityHashCode(e) }) { ei, e ->
                NoopCard(padding = Metrics.cardPadding) {
                    Column(verticalArrangement = Arrangement.spacedBy(Metrics.space6)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(e.name, style = NoopType.headline, color = Palette.textPrimary, modifier = Modifier.weight(1f),
                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                            IconButton(onClick = { exercises.removeAt(ei) }) { Icon(Icons.Filled.Close, contentDescription = "Remove ${e.name}", tint = Palette.textSecondary) }
                        }
                        Row {
                            Text("Set", style = NoopType.caption, color = Palette.textTertiary, modifier = Modifier.width(40.dp))
                            Text(unit, style = NoopType.caption, color = Palette.textTertiary, modifier = Modifier.weight(1f))
                            Spacer(Modifier.width(Metrics.space6))
                            Text("Reps", style = NoopType.caption, color = Palette.textTertiary, modifier = Modifier.weight(1f))
                            Spacer(Modifier.width(44.dp))
                        }
                        e.sets.forEachIndexed { si, s ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.width(40.dp)) {
                                    Text(s.type.letter.ifEmpty { "${si + 1}" } + (s.rpe?.let { " @${TargetLift.formatNumber(it)}" } ?: ""),
                                        style = NoopType.bodyNumber, color = typeColor(s.type),
                                        modifier = Modifier.clip(RoundedCornerShape(Metrics.cornerSm)).clickable { typeMenu = s }.padding(Metrics.space4))
                                    SetTypeMenu(typeMenu === s, s.type, s.rpe, onDismiss = { typeMenu = null },
                                        onType = { s.type = it; typeMenu = null }, onRpe = { s.rpe = it; typeMenu = null })
                                }
                                NumberField(s.weight, null, decimal = true, onChange = { s.weight = it }, modifier = Modifier.weight(1f))
                                Spacer(Modifier.width(Metrics.space6))
                                NumberField(s.reps, null, decimal = false, onChange = { s.reps = it }, modifier = Modifier.weight(1f))
                                IconButton(onClick = { e.sets.removeAt(si) }) { Icon(Icons.Filled.Close, contentDescription = "Delete set ${si + 1}", tint = Palette.textTertiary) }
                            }
                        }
                        TextButton(onClick = {
                            val last = e.sets.lastOrNull()
                            e.sets += EditSet(last?.weight ?: "", last?.reps ?: "", SetType.WORKING, null, null)
                        }) {
                            Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(Metrics.space4)); Text("Add set")
                        }
                    }
                }
            }
            item {
                OutlinedButton(onClick = { adding = true }, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Filled.Add, contentDescription = null)
                    Spacer(Modifier.width(Metrics.space6)); Text("Add exercise")
                }
            }
        }
    }
    if (adding) {
        TargetExercisePicker(vm.deviceId, exercises.map { it.name }, onDismiss = { adding = false }) { name ->
            adding = false
            if (name.isNotBlank() && exercises.none { it.name.equals(name, true) }) {
                exercises += EditExercise(name).also { it.sets += EditSet("", "", SetType.WORKING, null, null) }
            }
        }
    }
}

