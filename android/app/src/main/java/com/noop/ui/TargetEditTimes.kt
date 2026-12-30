package com.noop.ui

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.text.format.DateFormat
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewModelScope
import com.noop.data.TargetLift
import com.noop.data.TargetRetime
import com.noop.data.WorkoutRow
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Fork-only (Target): the Edit button on a finished session's page. Changes its start, end or length (and what
 * it was), and shows the new strain and calories before saving. Scoring rules: [TargetRetime].
 */
object TargetEditTimes {
    /** Only sessions Target itself holds can change; an imported one belongs to the app it came from. */
    fun canEdit(row: WorkoutRow): Boolean = when (WorkoutEditing.classify(row.source)) {
        WorkoutSource.MANUAL, WorkoutSource.DETECTED -> true
        else -> false
    }

    /** The first time after [startTs] that the clock reads [time], so an end past midnight lands on the next day. */
    fun endAt(startTs: Long, time: LocalTime, zone: ZoneId): Long {
        val start = Instant.ofEpochSecond(startTs).atZone(zone)
        val same = start.toLocalDate().atTime(time).atZone(zone)
        return (if (same.toEpochSecond() > startTs) same else start.toLocalDate().plusDays(1).atTime(time).atZone(zone)).toEpochSecond()
    }

    /** The last time before [endTs] that the clock reads [time]: the end stays put when the start is changed. */
    fun startAt(endTs: Long, time: LocalTime, zone: ZoneId): Long {
        val end = Instant.ofEpochSecond(endTs).atZone(zone)
        val same = end.toLocalDate().atTime(time).atZone(zone)
        return (if (same.toEpochSecond() < endTs) same else end.toLocalDate().minusDays(1).atTime(time).atZone(zone)).toEpochSecond()
    }
}

/** Save an edited session with its numbers worked out for its times. Also used by upstream's edit form (`// fork`). */
fun AppViewModel.targetSaveEdited(row: WorkoutRow, old: WorkoutRow?, onDone: (saved: Boolean) -> Unit = {}) {
    if (old == null) { saveManualWorkout(row, null); onDone(true); return }
    val context = getApplication<android.app.Application>()
    viewModelScope.launch {
        val saved = runCatching {
            val moved = !TargetRetime.sameTimes(row, old)
            val reading = if (moved) TargetRetime.read(context, repo, deviceId, row.startTs, row.endTs, today.value?.restingHr) else null
            val next = if (moved) TargetRetime.retimed(row, old, reading?.scored) else row
            TargetRetime.save(context, repo, next, old, reading)
            next
        }.getOrNull()
        if (saved != null) {
            loadWorkouts()
            // Upstream's save after an edit: refreshes the day's scores and Health Connect. Storing the row again changes nothing.
            saveManualWorkout(saved, old)
        }
        onDone(saved != null)
    }
}

/** The small "Edit" link in the session page's title row. */
@Composable
fun TargetEditButton(vm: AppViewModel, row: WorkoutRow, onSaved: () -> Unit) {
    if (!TargetEditTimes.canEdit(row)) return
    var open by remember(row) { mutableStateOf(false) }
    TextButton(onClick = { open = true }) {
        Icon(Icons.Filled.Edit, contentDescription = null, tint = Palette.accent, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(Metrics.space6))
        Text("Edit", style = NoopType.subhead, color = Palette.accent)
    }
    if (open) EditDialog(vm, row, onClose = { open = false }, onSaved = { open = false; onSaved() })
}

@Composable
private fun EditDialog(vm: AppViewModel, row: WorkoutRow, onClose: () -> Unit, onSaved: () -> Unit) {
    val context = LocalContext.current
    val zone = remember { ZoneId.systemDefault() }
    val lifting = row.sport == TargetLift.SPORT
    val startSport = remember { WorkoutEditing.displaySport(row.sport) }
    var sport by remember { mutableStateOf(startSport) }
    var start by remember { mutableStateOf(row.startTs) }
    var end by remember { mutableStateOf(row.endTs) }
    var minutes by remember { mutableStateOf(WorkoutEditing.spanDurationMin(row.startTs, row.endTs).toString()) }
    var picking by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var clash by remember { mutableStateOf(false) }

    fun move(s: Long, e: Long, typed: String? = null) {
        start = s; end = e; clash = false
        minutes = typed ?: WorkoutEditing.spanDurationMin(s, e).coerceAtLeast(0).toString()
    }
    fun local(ts: Long) = Instant.ofEpochSecond(ts).atZone(zone)
    fun pickTime(ts: Long, onPick: (LocalTime) -> Unit) = TimePickerDialog(
        context, { _, h, m -> onPick(LocalTime.of(h, m)) }, local(ts).hour, local(ts).minute, DateFormat.is24HourFormat(context),
    ).show()

    val moved = start != row.startTs || end != row.endTs
    val typed = minutes.trim().toIntOrNull()
    val problem = when {
        typed == null || typed <= 0 -> "Enter the length in minutes."
        clash -> "There is already a ${sport.lowercase()} session starting at that time."
        else -> TargetRetime.problem(start, end, System.currentTimeMillis() / 1000L)
    }
    // A short pause first, so typing a length doesn't score every digit.
    val reading by produceState<TargetRetime.Reading?>(null, start, end) {
        value = null
        if (!moved || problem != null) return@produceState
        delay(250)
        value = runCatching { TargetRetime.read(context, vm.repo, vm.deviceId, start, end, vm.today.value?.restingHr) }.getOrNull()
    }

    AlertDialog(
        onDismissRequest = onClose,
        containerColor = Palette.surfaceOverlay,
        title = { Text(if (lifting) "Edit workout" else "Edit activity", style = NoopType.title2, color = Palette.textPrimary) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Metrics.space12)) {
                if (!lifting) EditRow("Activity") { ValueButton(sport) { picking = true } }
                EditRow("Date") {
                    ValueButton(local(start).format(DateTimeFormatter.ofPattern("EEE, d MMM", Locale.getDefault()))) {
                        val d = local(start).toLocalDate()
                        DatePickerDialog(context, { _, y, m, day ->
                            // The clock times stay as they are on the new day.
                            val shift = LocalDate.of(y, m + 1, day)
                            val s = shift.atTime(local(start).toLocalTime()).atZone(zone).toEpochSecond()
                            move(s, s + (end - start))
                        }, d.year, d.monthValue - 1, d.dayOfMonth).apply { datePicker.maxDate = System.currentTimeMillis() }.show()
                    }
                }
                val clock = remember { DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withZone(zone) }
                EditRow("Started") { ValueButton(clock.format(Instant.ofEpochSecond(start))) { pickTime(start) { move(TargetEditTimes.startAt(end, it, zone), end) } } }
                EditRow("Ended") { ValueButton(clock.format(Instant.ofEpochSecond(end))) { pickTime(end) { move(start, TargetEditTimes.endAt(start, it, zone)) } } }
                EditRow("Minutes") {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Metrics.space2)) {
                        TextButton(onClick = { if (end - start > 360) move(start, end - 300) }, modifier = Modifier.width(44.dp), contentPadding = PaddingValues(0.dp)) { Text("−5", style = NoopType.body, color = Palette.accent) }
                        OutlinedTextField(
                            value = minutes,
                            onValueChange = { t ->
                                val n = t.filter(Char::isDigit).take(4)
                                val m = n.toIntOrNull()
                                if (m != null && m > 0) move(start, start + m * 60L, n) else minutes = n
                            },
                            singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.width(76.dp),
                        )
                        TextButton(onClick = { move(start, end + 300) }, modifier = Modifier.width(44.dp), contentPadding = PaddingValues(0.dp)) { Text("+5", style = NoopType.body, color = Palette.accent) }
                    }
                }
                when {
                    problem != null -> Text(problem, style = NoopType.subhead, color = Palette.statusWarning)
                    moved -> Preview(row, reading)
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !saving && problem == null && (moved || sport != startSport),
                onClick = {
                    saving = true
                    vm.viewModelScope.launch {
                        // A detected session becomes one of the user's own, stored with the strap's.
                        val detected = WorkoutEditing.classify(row.source) == WorkoutSource.DETECTED
                        val next = row.copy(
                            deviceId = if (detected) vm.deviceId else row.deviceId, source = "manual",
                            sport = if (sport == startSport && !detected) row.sport else sport, startTs = start, endTs = end,
                        )
                        val sameKey = next.deviceId == row.deviceId && next.startTs == row.startTs && next.sport == row.sport
                        if (!sameKey && vm.repo.workouts(next.deviceId, start, start).any { it.sport == next.sport }) {
                            clash = true; saving = false
                            return@launch
                        }
                        vm.targetSaveEdited(next, row) { ok ->
                            saving = false
                            Toast.makeText(context, if (ok) "Saved" else "Couldn't save the change. Please try again.", Toast.LENGTH_SHORT).show()
                            if (ok) onSaved()
                        }
                    }
                },
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel", color = Palette.textSecondary) } },
    )
    if (picking) QuickStartPicker(null, onDismiss = { picking = false }, onPick = { picking = false; sport = it.name; clash = false })
}

@Composable
private fun EditRow(label: String, content: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = NoopType.body, color = Palette.textSecondary, modifier = Modifier.weight(1f))
        content()
    }
}

@Composable
private fun ValueButton(text: String, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick) { Text(text, style = NoopType.body, color = Palette.textPrimary) }
}

/** What the new times do to the numbers, or why they can't be worked out yet. */
@Composable
private fun Preview(old: WorkoutRow, r: TargetRetime.Reading?) {
    if (r == null) {
        Text("Reading heart rate…", style = NoopType.subhead, color = Palette.textSecondary)
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(Metrics.space6)) {
        r.scored?.let { s ->
            val scale = UnitPrefs.effortScale(LocalContext.current)
            Change("Strain", old.strain?.let { UnitFormatter.effortDisplay(it, scale) }, s.strain?.let { UnitFormatter.effortDisplay(it, scale) })
            Change("Calories", old.energyKcal?.roundToInt()?.toString(), s.kcal?.roundToInt()?.toString())
            Change("Avg heart rate", old.avgHr?.toString(), s.avgHr.toString())
        }
        val percent = (r.coverage * 100).roundToInt()
        val note = when {
            r.scored == null -> "The strap has heart rate for $percent% of this time, so strain, calories and heart rate stay as they were. They update if it sends more within 3 days."
            !r.full -> "Based on heart rate for $percent% of this time. The numbers update if the strap sends more within 3 days."
            else -> null
        }
        note?.let { Text(it, style = NoopType.footnote, color = Palette.textSecondary) }
    }
}

@Composable
private fun Change(label: String, before: String?, after: String?) {
    if (before == null && after == null) return
    Row(Modifier.fillMaxWidth()) {
        Text(label, style = NoopType.subhead, color = Palette.textSecondary, modifier = Modifier.weight(1f))
        Text("${before ?: "–"} → ${after ?: "–"}", style = NoopType.subhead, color = Palette.textPrimary)
    }
}
