package com.noop.ui

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.HotTub
import androidx.compose.material.icons.filled.Whatshot
import androidx.compose.material.icons.filled.Yard
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.noop.analytics.Sport
import com.noop.analytics.WorkoutSport
import com.noop.data.WorkoutRow

/**
 * Fork-only (Target): one-tap workout starts on Today. A grid of the user's activities; a tap starts
 * that workout and opens the live workout screen (the same screen the full "Start a workout" picker
 * opens), or re-opens it if a workout is already running. "Edit" picks which activities show.
 *
 * Until the user edits the list, it shows their most-logged activities from the last year of workout
 * history, so a fresh install (each child's phone too) starts sensible with nothing hard-coded.
 * Hooked into Today's Workouts section by one line in TodayScreen.kt.
 */
object QuickStartPrefs {
    private const val KEY = "target.quickStart"
    const val MAX = 8

    /** The user's saved list, or null when they have never edited it. */
    fun saved(context: Context): List<String>? =
        NoopPrefs.of(context).getString(KEY, null)?.let { RecentSportsPrefs.decode(it) }

    fun save(context: Context, names: List<String>) {
        NoopPrefs.of(context).edit().putString(KEY, RecentSportsPrefs.encode(names.take(MAX))).apply()
    }

    /** WHOOP export names that differ from the catalogue's (grouping only folds case and spaces). */
    private val ALIASES = mapOf(
        "strengthtrainer" to "Strength",
        "spin" to "Spinning",
        "stairmaster" to "Stair climber",
        "tabletennis/pingpong" to "Table tennis",
        "dance" to "Dancing",
        "yardwork/gardening" to "Yard work/Gardening",
    )

    private fun key(name: String) = name.lowercase().filter { !it.isWhitespace() }

    /** Map a stored workout's sport label onto a catalogue sport, or null if it has none. */
    fun catalogueSport(label: String): Sport? {
        val k = key(WorkoutEditing.displaySport(label))
        val name = ALIASES[k] ?: return WorkoutSport.all.firstOrNull { key(it.name) == k }
        return WorkoutSport.all.firstOrNull { it.name == name }
    }

    /** Most-logged catalogue activities over the last year, most frequent first. "Other" never counts. */
    fun suggested(workouts: List<WorkoutRow>, nowSec: Long = System.currentTimeMillis() / 1000): List<Sport> {
        val since = nowSec - 365L * 86_400
        return workouts.asSequence()
            .filter { it.startTs >= since }
            .mapNotNull { catalogueSport(it.sport) }
            .filter { it.name != WorkoutSport.default.name }
            .groupingBy { it.name }.eachCount()
            .entries.sortedByDescending { it.value }
            .mapNotNull { e -> WorkoutSport.all.firstOrNull { it.name == e.key } }
            .take(MAX)
            .toList()
    }

    /** What the grid shows: the saved list, else history, else a generic starter set. */
    fun resolve(context: Context, workouts: List<WorkoutRow>): List<Sport> {
        saved(context)?.let { names ->
            return names.mapNotNull { n -> WorkoutSport.all.firstOrNull { it.name.equals(n, ignoreCase = true) } }
        }
        val fromHistory = suggested(workouts)
        if (fromHistory.size >= 4) return fromHistory
        val starters = listOf("Walking", "Running", "Strength", "Cycling", "Yoga", "HIIT")
            .mapNotNull { n -> WorkoutSport.all.firstOrNull { it.name == n } }
        return (fromHistory + starters).distinctBy { it.name }.take(6)
    }
}

/** Glyphs for Target's added activities, which the shared sport icon map doesn't know. */
private fun quickStartIcon(name: String): ImageVector = when (name) {
    "Sauna" -> Icons.Filled.Whatshot
    "Hot tub" -> Icons.Filled.HotTub
    "Yard work/Gardening" -> Icons.Filled.Yard
    "Cleaning" -> Icons.Filled.CleaningServices
    "Weightlifting", "Strength", "Powerlifting", "Bodybuilding" -> Icons.Filled.FitnessCenter
    else -> sportIcon(name)
}

/** Short tile label: "Yard work/Gardening" reads as "Yard work" on a small button. */
private fun quickStartLabel(name: String): String = name.substringBefore('/')

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TargetQuickStart(vm: AppViewModel) {
    val context = LocalContext.current
    val workouts by vm.workouts.collectAsStateWithLifecycle()
    val active by vm.activeWorkout.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { if (vm.workouts.value.isEmpty()) vm.loadWorkouts() }

    var revision by remember { mutableStateOf(0) }
    val sports = remember(workouts, revision) { QuickStartPrefs.resolve(context, workouts) }
    var showLive by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    var pendingGps by remember { mutableStateOf<Sport?>(null) }

    val startWithGps = rememberRequestLocation { granted ->
        pendingGps?.let { vm.startWorkout(it, gpsEnabled = granted) }
        pendingGps = null
        showLive = true
    }

    fun start(sport: Sport) {
        if (active != null) { showLive = true; return }
        RecentSportsPrefs.record(context, sport.name)
        if (sport.isDistanceSport) {
            pendingGps = sport
            startWithGps()
        } else {
            vm.startWorkout(sport, gpsEnabled = false)
            showLive = true
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(Metrics.space8)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Start an activity", style = NoopType.headline, color = Palette.textPrimary)
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { editing = true }) {
                Icon(Icons.Filled.Edit, contentDescription = null, tint = Palette.accent, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(Metrics.space4))
                Text("Edit", style = NoopType.subhead, color = Palette.accent)
            }
        }
        active?.let { w ->
            QuickStartTile(
                label = "${quickStartLabel(w.sport.name)} in progress. Tap to open",
                icon = quickStartIcon(w.sport.name),
                highlighted = true,
                modifier = Modifier.fillMaxWidth(),
                onClick = { showLive = true },
            )
        }
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Metrics.space8),
            verticalArrangement = Arrangement.spacedBy(Metrics.space8),
            maxItemsInEachRow = 2,
        ) {
            sports.forEach { sport ->
                QuickStartTile(
                    label = quickStartLabel(sport.name),
                    icon = quickStartIcon(sport.name),
                    highlighted = active?.sport?.name == sport.name,
                    modifier = Modifier.weight(1f),
                    onClick = { start(sport) },
                )
            }
            if (sports.isEmpty()) {
                QuickStartTile("Add activities", Icons.Filled.Add, false, Modifier.weight(1f)) { editing = true }
            }
        }
    }

    if (showLive) {
        Dialog(
            onDismissRequest = { showLive = false },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            LiveWorkoutScreen(vm = vm, onClose = { showLive = false })
        }
    }
    if (editing) {
        QuickStartEditor(
            initial = sports.map { it.name },
            onDismiss = { editing = false },
            onSave = { names ->
                QuickStartPrefs.save(context, names)
                revision++
                editing = false
            },
        )
    }
}

@Composable
private fun QuickStartTile(
    label: String,
    icon: ImageVector,
    highlighted: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(Metrics.cornerSm)
    Row(
        modifier = modifier
            .heightIn(min = 52.dp)
            .background(if (highlighted) Palette.accent else Palette.surfaceRaised, shape)
            .border(1.dp, if (highlighted) Palette.accent else Palette.hairline, shape)
            .clickable(onClickLabel = label, onClick = onClick)
            .padding(horizontal = Metrics.space10, vertical = Metrics.space10),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val ink = if (highlighted) Palette.surfaceBase else Palette.textPrimary
        Icon(icon, contentDescription = null, tint = if (highlighted) ink else Palette.accent, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(Metrics.space8))
        // A single long word ("Weightlifting") would otherwise break mid-word on a half-width tile.
        val longWord = label.split(' ').any { it.length > 11 }
        Text(label, style = if (longWord) NoopType.subhead else NoopType.body, color = ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** Pick and order the grid's activities: checked ones show, in the order they were checked. */
@Composable
private fun QuickStartEditor(initial: List<String>, onDismiss: () -> Unit, onSave: (List<String>) -> Unit) {
    val chosen = remember { mutableStateListOf<String>().apply { addAll(initial) } }
    var query by remember { mutableStateOf("") }
    val all = WorkoutSport.all.filter { it.name.contains(query, ignoreCase = true) }
    val scroll = rememberScrollState()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Your activities") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Metrics.space8)) {
                Text(
                    "Pick up to ${QuickStartPrefs.MAX}. They show on Today in the order you pick them.",
                    style = NoopType.subhead, color = Palette.textSecondary,
                )
                OutlinedTextField(
                    value = query, onValueChange = { query = it }, singleLine = true,
                    label = { Text("Search") }, modifier = Modifier.fillMaxWidth(),
                )
                Column(Modifier.heightIn(max = 320.dp).verticalScroll(scroll)) {
                    // Chosen first (in order), then everything else.
                    val ordered = all.filter { it.name in chosen }.sortedBy { chosen.indexOf(it.name) } +
                        all.filter { it.name !in chosen }
                    ordered.forEach { sport ->
                        val index = chosen.indexOf(sport.name)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    if (index >= 0) chosen.remove(sport.name)
                                    else if (chosen.size < QuickStartPrefs.MAX) chosen.add(sport.name)
                                }
                                .padding(vertical = Metrics.space10),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(quickStartIcon(sport.name), contentDescription = null, tint = Palette.textSecondary, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(Metrics.space12))
                            Text(sport.name, style = NoopType.body, color = Palette.textPrimary, modifier = Modifier.weight(1f))
                            if (index >= 0) {
                                Text("${index + 1}", style = NoopType.subhead, color = Palette.accent)
                                Spacer(Modifier.width(Metrics.space6))
                                Icon(Icons.Filled.Check, contentDescription = null, tint = Palette.accent, modifier = Modifier.size(20.dp))
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { Button(onClick = { onSave(chosen.toList()) }) { Text("Save") } },
        dismissButton = { OutlinedButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
