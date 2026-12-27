package com.noop.ui

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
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
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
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

    fun accepts(sport: Sport): Boolean =
        (sport.name in WORKOUT_NAMES || sport.name in TargetActivityCatalog.customWorkouts) == (this == WORKOUT)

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
    const val MAX = 3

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
        val name = ALIASES[k] ?: return TargetActivityCatalog.all.firstOrNull { key(it.name) == k }
        return TargetActivityCatalog.all.firstOrNull { it.name == name }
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

/** One tile of a smart grid: the sport, why it is suggested (null for a pin or no clear pattern). */
data class QuickPick(val sport: Sport, val reason: String?, val pinned: Boolean, val detail: String? = null)

/**
 * The smart grids (2026-12-27): pinned favourites first (Edit), then the free tiles filled by
 * [com.noop.data.TargetSmartPick.rankActivities] from your history, the time, and (if on) the place.
 */
object TargetSmartGrid {
    /** Smart suggestions on (default) or the old most-logged order. */
    const val PREF_SMART = "target.smartList"
    private const val PREF_PINS_V2 = "target.quickStart.pinsV2"

    fun smartOn(context: Context): Boolean = NoopPrefs.of(context).getBoolean(PREF_SMART, true)

    /** The pinned names. Once, a list saved before pins existed keeps only its first entry pinned. */
    fun pins(context: Context, kind: QuickStartKind): List<String> {
        val prefs = NoopPrefs.of(context)
        if (kind == QuickStartKind.ACTIVITY && !prefs.getBoolean(PREF_PINS_V2, false)) {
            QuickStartPrefs.saved(context, kind)?.let { QuickStartPrefs.save(context, kind, it.take(1)) }
            prefs.edit().putBoolean(PREF_PINS_V2, true).apply()
        }
        return QuickStartPrefs.saved(context, kind).orEmpty()
    }

    fun picks(
        context: Context,
        workouts: List<WorkoutRow>,
        kind: QuickStartKind,
        here: com.noop.data.TargetSmartPick.Place?,
        places: List<TargetPlaces.Entry>,
        now: java.time.ZonedDateTime = java.time.ZonedDateTime.now(),
    ): List<QuickPick> {
        val hidden = TargetActivityCatalog.hidden(context)
        val pinned = pins(context, kind)
            .mapNotNull { n -> TargetActivityCatalog.all.firstOrNull { it.name.equals(n, ignoreCase = true) } }
            .filter { kind.accepts(it) }.take(QuickStartPrefs.MAX)
        val wanted = { s: Sport -> s.name != WorkoutSport.default.name && kind.accepts(s) && s.name !in hidden && pinned.none { it.name == s.name } }
        val ranked: List<Pair<Sport, com.noop.data.TargetSmartPick.Pick?>> = if (smartOn(context)) {
            val events = workouts.mapNotNull { w ->
                QuickStartPrefs.catalogueSport(w.sport)?.takeIf(wanted)?.let { com.noop.data.TargetSmartPick.Event(it.name, w.startTs) }
            }
            com.noop.data.TargetSmartPick.rankActivities(TargetPlaces.attach(events, places) { it.name }, now, here)
                .mapNotNull { p -> TargetActivityCatalog.all.firstOrNull { it.name == p.name }?.let { it to p } }
        } else {
            QuickStartPrefs.suggested(workouts, kind, now.toEpochSecond()).filter(wanted).map { it to null }
        }
        val starters = kind.starters.mapNotNull { n -> TargetActivityCatalog.all.firstOrNull { it.name == n } }.filter(wanted).map { it to null }
        val fill = (ranked + starters).distinctBy { it.first.name }.take(QuickStartPrefs.MAX - pinned.size)
        return pinned.map { QuickPick(it, null, true, "Pinned. Change it in Edit.") } +
            fill.map { QuickPick(it.first, it.second?.reason, false, it.second?.detail) }
    }
}

/** Glyphs for Target's added activities, which the shared sport icon map doesn't know. */
internal fun quickStartIcon(name: String): ImageVector = when (name) {
    "Sauna" -> Icons.Filled.Whatshot
    "Hot tub" -> Icons.Filled.HotTub
    "Yard work/Gardening" -> Icons.Filled.Yard
    "Cleaning" -> Icons.Filled.CleaningServices
    "Weightlifting", "Strength", "Powerlifting", "Bodybuilding" -> Icons.Filled.FitnessCenter
    else -> sportIcon(name)
}

/** Short tile label: "Yard work/Gardening" reads as "Yard work" on a small button. */
internal fun quickStartLabel(name: String): String = name.substringBefore('/')

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TargetQuickStart(vm: AppViewModel) {
    val context = LocalContext.current
    val workouts by vm.workouts.collectAsStateWithLifecycle()
    val active by vm.activeWorkout.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { if (vm.workouts.value.isEmpty()) vm.loadWorkouts() }
    remember { TargetActivityCatalog.load(context) }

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
        TargetPlaces.record(context, sport.name)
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
        // Start Workout…: the most-used lifting routines, topped up with workout types (TargetLiftLog.kt).
        TargetWorkoutGrid(vm, workouts, active?.sport?.name, onOpenSession = { showLift = true }) { start(it) }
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
    val here by androidx.compose.runtime.produceState<com.noop.data.TargetSmartPick.Place?>(null, revision) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { TargetPlaces.current(context) }
    }
    val places by androidx.compose.runtime.produceState(emptyList<TargetPlaces.Entry>(), revision) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { TargetPlaces.load(context) }
    }
    // Re-ranked every 15 minutes while Today is open, so the time of day stays current.
    var tick by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(15 * 60_000L); tick++ } }
    val picks = remember(workouts, revision, here, places, tick) { TargetSmartGrid.picks(context, workouts, kind, here, places) }
    val sports = picks.map { it.sport }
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
        picks.forEach { pick ->
            val sport = pick.sport
            QuickStartTile(
                label = quickStartLabel(sport.name),
                icon = quickStartIcon(sport.name),
                highlighted = activeSport == sport.name,
                modifier = Modifier.weight(1f),
                caption = pick.reason,
                detail = pick.detail,
                onClick = { start(sport) },
            )
        }
        // "Select…" is always the bottom-right tile: with an even number of picks, a gap fills the left.
        if (sports.size % 2 == 0) Spacer(Modifier.weight(1f))
        QuickStartTile("Select…", Icons.Filled.Search, false, Modifier.weight(1f)) { picking = true }
    }
    if (picking) {
        QuickStartPicker(kind, onDismiss = { picking = false; revision++ }, onPick = { picking = false; revision++; start(it) })
    }
    if (editing) {
        QuickStartEditor(
            kind = kind,
            initial = picks.filter { it.pinned }.map { it.sport.name },
            onDismiss = { editing = false },
            onSave = { names ->
                QuickStartPrefs.save(context, kind, names)
                revision++
                editing = false
            },
        )
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun QuickStartTile(
    label: String,
    icon: ImageVector,
    highlighted: Boolean,
    modifier: Modifier = Modifier,
    caption: String? = null,
    /** Shown in a small pop-up while the tile is held; the tile itself never changes size. */
    detail: String? = null,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(Metrics.cornerSm)
    var holding by remember { mutableStateOf(false) }
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    if (holding && detail != null) TargetHoldPopup(detail)
    Row(
        modifier = modifier
            .heightIn(min = 56.dp) // room for a reason line, so every tile is the same height
            .background(if (highlighted) Palette.accent else Palette.surfaceRaised, shape)
            .border(1.dp, if (highlighted) Palette.accent else Palette.hairline, shape)
            // Watches the press without consuming it: the pop-up closes the moment the finger lifts.
            .pointerInput(detail) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    do { val e = awaitPointerEvent(PointerEventPass.Initial) } while (e.changes.any { it.pressed })
                    holding = false
                }
            }
            .combinedClickable(
                onClickLabel = label,
                onLongClickLabel = if (detail != null) "Why this suggestion" else null,
                onLongClick = if (detail != null) ({ haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress); holding = true }) else null,
                onClick = onClick,
            )
            .padding(horizontal = Metrics.space10, vertical = Metrics.space10),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val ink = if (highlighted) Palette.surfaceBase else Palette.textPrimary
        Icon(icon, contentDescription = null, tint = if (highlighted) ink else Palette.accent, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(Metrics.space8))
        // A single long word ("Weightlifting") would otherwise break mid-word on a half-width tile.
        val longWord = label.split(' ').any { it.length > 11 }
        Column {
            Text(label, style = if (longWord) NoopType.subhead else NoopType.body, color = ink, maxLines = if (caption != null) 1 else 2, overflow = TextOverflow.Ellipsis)
            if (caption != null) {
                Text(caption, style = NoopType.caption, color = if (highlighted) ink else Palette.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** The held tile's explanation: floats just above the tile (below it at the top of the screen). */
@Composable
private fun TargetHoldPopup(text: String) {
    val margin = with(androidx.compose.ui.platform.LocalDensity.current) { 8.dp.roundToPx() }
    val position = remember(margin) {
        object : androidx.compose.ui.window.PopupPositionProvider {
            override fun calculatePosition(
                anchorBounds: androidx.compose.ui.unit.IntRect,
                windowSize: androidx.compose.ui.unit.IntSize,
                layoutDirection: androidx.compose.ui.unit.LayoutDirection,
                popupContentSize: androidx.compose.ui.unit.IntSize,
            ): androidx.compose.ui.unit.IntOffset {
                val x = (anchorBounds.center.x - popupContentSize.width / 2)
                    .coerceIn(margin, (windowSize.width - popupContentSize.width - margin).coerceAtLeast(margin))
                val above = anchorBounds.top - popupContentSize.height - margin
                val y = if (above >= margin) above else anchorBounds.bottom + margin
                return androidx.compose.ui.unit.IntOffset(x, y)
            }
        }
    }
    androidx.compose.ui.window.Popup(popupPositionProvider = position, properties = androidx.compose.ui.window.PopupProperties(focusable = false)) {
        Text(
            text,
            style = NoopType.subhead,
            color = Palette.textPrimary,
            modifier = Modifier
                .widthIn(max = 280.dp)
                .background(Palette.surfaceRaised, RoundedCornerShape(Metrics.cornerSm))
                .border(1.dp, Palette.accent.copy(alpha = 0.5f), RoundedCornerShape(Metrics.cornerSm))
                .padding(horizontal = Metrics.space12, vertical = Metrics.space10),
        )
    }
}

/**
 * The "Select…" tile's list: every sport of [kind], searchable; a tap starts that one. Also where the list
 * is edited: "Add your own" (or "Add "…"" for a search with no match) creates an activity, the eye hides
 * one you never do (from this list and the smart tiles), and "Hidden" shows them again to bring one back.
 */
@Composable
internal fun QuickStartPicker(kind: QuickStartKind?, onDismiss: () -> Unit, onPick: (Sport) -> Unit) {
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    var revision by remember { mutableStateOf(0) }
    var showHidden by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf<String?>(null) }
    var removing by remember { mutableStateOf<String?>(null) }
    val hidden = remember(revision) { TargetActivityCatalog.hidden(context) }
    val ofKind = remember(revision) { TargetActivityCatalog.load(context); TargetActivityCatalog.all.filter { kind?.accepts(it) ?: (it.name != WorkoutSport.default.name) } }
    val all = ofKind.filter { it.name.contains(query.trim(), ignoreCase = true) && (it.name in hidden) == showHidden }
    val exact = query.isNotBlank() && ofKind.any { it.name.equals(query.trim(), ignoreCase = true) }
    val scroll = rememberScrollState()
    val singular = if (kind == QuickStartKind.WORKOUT) "workout" else "activity"
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (showHidden) "Hidden ${kind?.noun ?: "activities"}" else kind?.title ?: "What was it?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Metrics.space8)) {
                OutlinedTextField(
                    value = query, onValueChange = { query = it }, singleLine = true,
                    label = { Text("Search") }, modifier = Modifier.fillMaxWidth(),
                )
                Column(Modifier.heightIn(max = 360.dp).verticalScroll(scroll)) {
                    if (!showHidden && !exact) {
                        val label = if (query.isBlank()) "Add your own $singular" else "Add \"${query.trim()}\""
                        PickerRow(Icons.Filled.Add, label, Palette.accent, onClick = { adding = query.trim() })
                    }
                    all.forEach { sport ->
                        Row(
                            modifier = Modifier.fillMaxWidth().clickable { if (!showHidden) onPick(sport) }.padding(vertical = Metrics.space6),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(quickStartIcon(sport.name), contentDescription = null, tint = Palette.accent, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(Metrics.space12))
                            Text(sport.name, style = NoopType.body, color = Palette.textPrimary, modifier = Modifier.weight(1f))
                            if (TargetActivityCatalog.isCustom(sport.name)) {
                                androidx.compose.material3.IconButton(onClick = { removing = sport.name }) {
                                    Icon(Icons.Filled.Delete, contentDescription = "Delete ${sport.name}", tint = Palette.textSecondary, modifier = Modifier.size(20.dp))
                                }
                            }
                            androidx.compose.material3.IconButton(onClick = {
                                TargetActivityCatalog.setHidden(context, sport.name, !showHidden); revision++
                            }) {
                                Icon(
                                    if (showHidden) Icons.Filled.Visibility else Icons.Filled.VisibilityOff,
                                    contentDescription = if (showHidden) "Show ${sport.name}" else "Hide ${sport.name}",
                                    tint = Palette.textSecondary, modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                    if (showHidden && all.isEmpty()) {
                        Text("Nothing hidden.", style = NoopType.subhead, color = Palette.textSecondary, modifier = Modifier.padding(vertical = Metrics.space10))
                    }
                }
            }
        },
        confirmButton = {
            val n = ofKind.count { it.name in hidden }
            if (showHidden || n > 0) {
                TextButton(onClick = { showHidden = !showHidden }) { Text(if (showHidden) "Back" else "Hidden ($n)") }
            }
        },
        dismissButton = { OutlinedButton(onClick = onDismiss) { Text("Close") } },
    )
    adding?.let { start ->
        var name by remember(start) { mutableStateOf(start) }
        AlertDialog(
            onDismissRequest = { adding = null },
            title = { Text("New $singular") },
            text = {
                OutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true, label = { Text("Name") }, modifier = Modifier.fillMaxWidth())
            },
            confirmButton = {
                Button(enabled = name.isNotBlank(), onClick = {
                    TargetActivityCatalog.addCustom(context, name, kind == QuickStartKind.WORKOUT)
                    adding = null; query = ""; revision++
                }) { Text("Add") }
            },
            dismissButton = { OutlinedButton(onClick = { adding = null }) { Text("Cancel") } },
        )
    }
    removing?.let { name ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("Delete \"$name\"?") },
            text = { Text("It leaves this list. Sessions you already logged keep the name.") },
            confirmButton = { Button(onClick = { TargetActivityCatalog.removeCustom(context, name); removing = null; revision++ }) { Text("Delete") } },
            dismissButton = { OutlinedButton(onClick = { removing = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun PickerRow(icon: ImageVector, label: String, tint: androidx.compose.ui.graphics.Color, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = Metrics.space10),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(Metrics.space12))
        Text(label, style = NoopType.body, color = tint)
    }
}

/**
 * Edit a grid: pin up to [QuickStartPrefs.MAX] favourites (they always show, in the order picked); any
 * free tile is filled by smart suggestions. Also the two switches: smart suggestions, and using location.
 */
@Composable
private fun QuickStartEditor(kind: QuickStartKind, initial: List<String>, onDismiss: () -> Unit, onSave: (List<String>) -> Unit) {
    val context = LocalContext.current
    val chosen = remember { mutableStateListOf<String>().apply { addAll(initial) } }
    var query by remember { mutableStateOf("") }
    var smart by remember { mutableStateOf(TargetSmartGrid.smartOn(context)) }
    var place by remember { mutableStateOf(TargetPlaces.enabled(context)) }
    val askLocation = rememberRequestApproxLocation { granted -> place = granted }
    val all = TargetActivityCatalog.all.filter { kind.accepts(it) && it.name.contains(query, ignoreCase = true) }
    val scroll = rememberScrollState()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Your ${kind.noun}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Metrics.space8)) {
                Text(
                    "Pin up to ${QuickStartPrefs.MAX} favourites; they always show, in the order you pick. " +
                        "Any free tile is filled with what you're most likely to do now.",
                    style = NoopType.subhead, color = Palette.textSecondary,
                )
                SwitchLine("Smart suggestions", "From your history: day of the week and time of day", smart) { smart = it }
                SwitchLine("Use my location", "Learns where you play; checked only while Today is open", place) { on ->
                    if (on) askLocation() else place = false
                }
                OutlinedTextField(
                    value = query, onValueChange = { query = it }, singleLine = true,
                    label = { Text("Search") }, modifier = Modifier.fillMaxWidth(),
                )
                Column(Modifier.heightIn(max = 280.dp).verticalScroll(scroll)) {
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
                                Icon(Icons.Filled.PushPin, contentDescription = null, tint = Palette.accent, modifier = Modifier.size(20.dp))
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                NoopPrefs.of(context).edit().putBoolean(TargetSmartGrid.PREF_SMART, smart).apply()
                TargetPlaces.setOn(context, place)
                onSave(chosen.toList())
            }) { Text("Save") }
        },
        dismissButton = { OutlinedButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun SwitchLine(title: String, detail: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!on) }, verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = NoopType.body, color = Palette.textPrimary)
            Text(detail, style = NoopType.caption, color = Palette.textSecondary)
        }
        androidx.compose.material3.Switch(checked = on, onCheckedChange = onChange)
    }
}

/** Asks for location with precise and approximate both offered (Android 12+ needs both to show the prompt). */
@Composable
internal fun rememberRequestApproxLocation(onResult: (Boolean) -> Unit): () -> Unit {
    val context = LocalContext.current
    val launcher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions(),
    ) { result -> onResult(result.values.any { it }) }
    return {
        if (TargetPlaces.granted(context)) onResult(true)
        else launcher.launch(arrayOf(android.Manifest.permission.ACCESS_FINE_LOCATION, android.Manifest.permission.ACCESS_COARSE_LOCATION))
    }
}
