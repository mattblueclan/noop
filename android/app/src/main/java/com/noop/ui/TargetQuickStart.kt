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
import androidx.compose.material.icons.filled.Search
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
import androidx.compose.ui.draw.clip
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
 * Fork-only (Target): one-tap starts on Today, in two grids of up to six: "Start Activity…" (sports,
 * sauna, chores: everything that is not a workout) and "Start Workout…" (gym, cardio and fitness
 * sessions, [QuickStartKind.WORKOUT_NAMES]). A tap starts that session and opens the live workout screen,
 * or re-opens it if one is already running. Each grid's "Edit" picks its own list.
 *
 * Until the user edits a grid, it shows their most-logged sessions of that kind from the last year of
 * history, so a fresh install (each child's phone too) starts sensible with nothing hard-coded.
 * Hooked into Today's Workouts section by one line in TodayScreen.kt.
 */
enum class QuickStartKind(val key: String, val title: String, val noun: String, val starters: List<String>) {
    ACTIVITY("target.quickStart", "Start Activity…", "activities",
        listOf("Tennis", "Pickleball", "Golf", "Basketball", "Hiking", "Dancing")),
    WORKOUT("target.quickStartWorkouts", "Start Workout…", "workouts",
        listOf("Strength", "Running", "Walking", "Cycling", "Yoga", "HIIT"));

    fun accepts(sport: Sport): Boolean = (sport.name in WORKOUT_NAMES) == (this == WORKOUT)

    companion object {
        /** Catalogue sports that count as workouts; every other sport is an activity. */
        val WORKOUT_NAMES = setOf(
            "Strength", "Weightlifting", "Powerlifting", "Bodybuilding", "CrossFit", "HIIT", "Boot camp",
            "Calisthenics", "Workout", "Running", "Treadmill run", "Treadmill walk", "Walking", "Nordic walking",
            "Rucking", "Cycling", "Indoor cycle", "Spinning", "Mountain biking", "Elliptical", "Stair climber",
            "Row machine", "Rowing", "Pool swim", "Open-water swim", "Yoga", "Pilates", "Stretching",
            "Jump rope", "Boxing", "Kickboxing",
        )
    }
}

object QuickStartPrefs {
    /** Five picks per grid; the sixth slot is always the "Select…" tile for the full list. */
    const val MAX = 5

    /** The user's saved list for [kind], or null when they have never edited it. */
    fun saved(context: Context, kind: QuickStartKind): List<String>? =
        NoopPrefs.of(context).getString(kind.key, null)?.let { RecentSportsPrefs.decode(it) }

    fun save(context: Context, kind: QuickStartKind, names: List<String>) {
        NoopPrefs.of(context).edit().putString(kind.key, RecentSportsPrefs.encode(names.take(MAX))).apply()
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

    /** Most-logged catalogue sports of [kind] over the last year, most frequent first. "Other" never counts. */
    fun suggested(workouts: List<WorkoutRow>, kind: QuickStartKind, nowSec: Long = System.currentTimeMillis() / 1000): List<Sport> {
        val since = nowSec - 365L * 86_400
        return workouts.asSequence()
            .filter { it.startTs >= since }
            .mapNotNull { catalogueSport(it.sport) }
            .filter { it.name != WorkoutSport.default.name && kind.accepts(it) }
            .groupingBy { it.name }.eachCount()
            .entries.sortedByDescending { it.value }
            .mapNotNull { e -> WorkoutSport.all.firstOrNull { it.name == e.key } }
            .take(MAX)
            .toList()
    }

    /**
     * What a grid shows: the saved list, else history, else a generic starter set; only sports of its
     * [kind], at most [MAX]. (A list saved before the two grids existed may hold a workout: it moves to
     * the Workout grid's suggestions rather than showing twice.)
     */
    fun resolve(context: Context, workouts: List<WorkoutRow>, kind: QuickStartKind): List<Sport> {
        saved(context, kind)?.let { names ->
            return names.mapNotNull { n -> WorkoutSport.all.firstOrNull { it.name.equals(n, ignoreCase = true) } }
                .filter { kind.accepts(it) }.take(MAX)
        }
        val fromHistory = suggested(workouts, kind)
        val starters = kind.starters.mapNotNull { n -> WorkoutSport.all.firstOrNull { it.name == n } }
        return (fromHistory + starters).distinctBy { it.name }.take(MAX)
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

    var showLive by remember { mutableStateOf(false) }
    var showLift by remember { mutableStateOf(false) }
    val liftLive by TargetLiftController.live.collectAsStateWithLifecycle()
    var pendingGps by remember { mutableStateOf<Sport?>(null) }

    val startWithGps = rememberRequestLocation { granted ->
        pendingGps?.let { vm.startWorkout(it, gpsEnabled = granted) }
        pendingGps = null
        showLive = true
    }

    fun start(sport: Sport) {
        if (active != null) { if (liftLive != null) showLift = true else showLive = true; return }
        RecentSportsPrefs.record(context, sport.name)
        if (sport.isDistanceSport) {
            pendingGps = sport
            startWithGps()
        } else {
            vm.startWorkout(sport, gpsEnabled = false)
            showLive = true
        }
    }

    // Top padding tops the list's row gap up to the section gap; the two grids sit a section gap apart.
    Column(Modifier.padding(top = TARGET_SECTION_GAP - TODAY_ROW_GAP), verticalArrangement = Arrangement.spacedBy(Metrics.space8)) {
        active?.let { w ->
            QuickStartTile(
                label = "${liftLive?.title ?: quickStartLabel(w.sport.name)} in progress. Tap to open",
                icon = quickStartIcon(w.sport.name),
                highlighted = true,
                modifier = Modifier.fillMaxWidth(),
                onClick = { if (liftLive != null) showLift = true else showLive = true },
            )
        }
        QuickStartGrid(QuickStartKind.ACTIVITY, workouts, active?.sport?.name) { start(it) }
        Spacer(Modifier.size(TARGET_SECTION_GAP - Metrics.space8 * 2))
        TargetRoutinesRow(vm, onOpenSession = { showLift = true }) // lifting routines (TargetLiftLog.kt)
        Spacer(Modifier.size(TARGET_SECTION_GAP - Metrics.space8 * 2))
        QuickStartGrid(QuickStartKind.WORKOUT, workouts, active?.sport?.name) { start(it) }
    }
    if (showLift) TargetLiftSessionDialog(vm, onClose = { showLift = false })

    if (showLive) {
        Dialog(
            onDismissRequest = { showLive = false },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            LiveWorkoutScreen(vm = vm, onClose = { showLive = false })
        }
    }
}

/** One titled grid ("Start Activity…" / "Start Workout…") with its own Edit list. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuickStartGrid(kind: QuickStartKind, workouts: List<WorkoutRow>, activeSport: String?, start: (Sport) -> Unit) {
    val context = LocalContext.current
    var revision by remember { mutableStateOf(0) }
    val sports = remember(workouts, revision) { QuickStartPrefs.resolve(context, workouts, kind) }
    var editing by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf(false) }

    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(kind.title, style = NoopType.headline, color = Palette.textPrimary)
        Spacer(Modifier.weight(1f))
        // A compact link rather than a TextButton: the button's 48dp touch height made this header row
        // taller than every other section header and threw off the spacing.
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(Metrics.cornerSm))
                .clickable(onClickLabel = "Edit ${kind.noun}") { editing = true }
                .padding(horizontal = Metrics.space6, vertical = Metrics.space4),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Filled.Edit, contentDescription = null, tint = Palette.accent, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(Metrics.space4))
            Text("Edit", style = NoopType.subhead, color = Palette.accent)
        }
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
                highlighted = activeSport == sport.name,
                modifier = Modifier.weight(1f),
                onClick = { start(sport) },
            )
        }
        // "Select…" is always the bottom-right tile: with an even number of picks, a gap fills the left.
        if (sports.size % 2 == 0) Spacer(Modifier.weight(1f))
        QuickStartTile("Select…", Icons.Filled.Search, false, Modifier.weight(1f)) { picking = true }
    }
    if (picking) {
        QuickStartPicker(kind, onDismiss = { picking = false }, onPick = { picking = false; start(it) })
    }
    if (editing) {
        QuickStartEditor(
            kind = kind,
            initial = sports.map { it.name },
            onDismiss = { editing = false },
            onSave = { names ->
                QuickStartPrefs.save(context, kind, names)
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

/** The "Select…" tile's list: every sport of [kind], searchable; a tap starts that one. */
@Composable
private fun QuickStartPicker(kind: QuickStartKind, onDismiss: () -> Unit, onPick: (Sport) -> Unit) {
    var query by remember { mutableStateOf("") }
    val all = WorkoutSport.all.filter { kind.accepts(it) && it.name.contains(query, ignoreCase = true) }
    val scroll = rememberScrollState()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(kind.title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Metrics.space8)) {
                OutlinedTextField(
                    value = query, onValueChange = { query = it }, singleLine = true,
                    label = { Text("Search") }, modifier = Modifier.fillMaxWidth(),
                )
                Column(Modifier.heightIn(max = 360.dp).verticalScroll(scroll)) {
                    all.forEach { sport ->
                        Row(
                            modifier = Modifier.fillMaxWidth().clickable { onPick(sport) }.padding(vertical = Metrics.space10),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(quickStartIcon(sport.name), contentDescription = null, tint = Palette.accent, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(Metrics.space12))
                            Text(sport.name, style = NoopType.body, color = Palette.textPrimary)
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { OutlinedButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Pick and order the grid's activities: checked ones show, in the order they were checked. */
@Composable
private fun QuickStartEditor(kind: QuickStartKind, initial: List<String>, onDismiss: () -> Unit, onSave: (List<String>) -> Unit) {
    val chosen = remember { mutableStateListOf<String>().apply { addAll(initial) } }
    var query by remember { mutableStateOf("") }
    val all = WorkoutSport.all.filter { kind.accepts(it) && it.name.contains(query, ignoreCase = true) }
    val scroll = rememberScrollState()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Your ${kind.noun}") },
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
