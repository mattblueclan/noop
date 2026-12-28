package com.noop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import com.noop.data.LiftMuscle
import com.noop.data.TargetExerciseStore
import com.noop.data.TargetExercises
import kotlinx.coroutines.launch

/**
 * Fork: the exercise library screens ([TargetExercises]).
 *  - [TargetExercisePicker]: "Add exercise" / "Swap exercise", a searchable list filtered by muscle group
 *    and equipment, recent first, with a "Create" row for a name that isn't on the list yet.
 *  - [TargetExerciseLibraryDialog]: Lift Log → Exercises, to add, rename, re-tag and delete exercises.
 *  - [TargetExerciseEditor]: one exercise's name, muscles and equipment. A rename applies everywhere
 *    (routines and logged sets), so the exercise's history follows it.
 */

/** A pill-shaped filter / choice chip in design tokens. */
@Composable
internal fun TargetChip(label: String, selected: Boolean, small: Boolean = false, onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    Text(
        label,
        style = if (small) NoopType.footnote else NoopType.subhead,
        color = if (selected) Palette.surfaceBase else Palette.textPrimary,
        maxLines = 1,
        modifier = Modifier
            .clip(shape)
            .background(if (selected) Palette.accent else Palette.surfaceRaised)
            .border(1.dp, if (selected) Palette.accent else Palette.hairlineStrong, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = if (small) Metrics.space10 else Metrics.space12, vertical = if (small) Metrics.space4 else Metrics.space6),
    )
}

/**
 * The searchable, filterable exercise list both the picker and the manager use. [onTap] picks (or opens)
 * an exercise; [onEdit] opens its editor; [onCreate] is offered when the search names a new exercise.
 */
@Composable
private fun ExerciseBrowser(
    deviceId: String,
    revision: Int,
    exclude: List<String>,
    createLabel: (String) -> String,
    onTap: (TargetExercises.Item) -> Unit,
    onEdit: ((TargetExercises.Item) -> Unit)?,
    onCreate: (String) -> Unit,
) {
    val context = LocalContext.current
    val store = remember { TargetExerciseStore(context) }
    var items by remember { mutableStateOf<List<TargetExercises.Item>>(emptyList()) }
    var query by remember { mutableStateOf("") }
    var group by remember { mutableStateOf<TargetExercises.Group?>(null) }
    var equipment by remember { mutableStateOf<TargetExercises.Equipment?>(null) }

    LaunchedEffect(deviceId, revision) {
        items = runCatching { store.seedLibrary(deviceId); store.items(deviceId) }.getOrDefault(emptyList())
    }
    val shown = TargetExercises.filter(items, query, group, equipment)
        .filter { item -> exclude.none { it.equals(item.name, ignoreCase = true) } }
    val recent = if (query.isBlank() && group == null && equipment == null) shown.filter { it.lastUsedTs != null }.take(8) else emptyList()
    val rest = shown.filter { it !in recent }.sortedBy { it.name.lowercase() }

    Column(Modifier.fillMaxSize()) {
        Column(Modifier.padding(horizontal = Metrics.space16), verticalArrangement = Arrangement.spacedBy(Metrics.space8)) {
            OutlinedTextField(
                value = query, onValueChange = { query = it.take(60) }, singleLine = true,
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                placeholder = { Text("Search or type a new exercise") }, modifier = Modifier.fillMaxWidth(),
            )
            if (query.isNotBlank() || group != null || equipment != null) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Metrics.space6)) {
                TargetChip("All muscles", group == null) { group = null }
                TargetExercises.Group.entries.forEach { g -> TargetChip(g.label, group == g) { group = if (group == g) null else g } }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Metrics.space6)) {
                TargetChip("All equipment", equipment == null) { equipment = null }
                TargetExercises.Equipment.entries.forEach { e -> TargetChip(e.label, equipment == e) { equipment = if (equipment == e) null else e } }
            }
        }
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = Metrics.space16, vertical = Metrics.space8),
        ) {
            if (TargetExercises.canCreate(items, query)) {
                item {
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(Metrics.cornerSm)).clickable { onCreate(query.trim()) }
                            .padding(vertical = Metrics.space12),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = null, tint = Palette.accent)
                        Spacer(Modifier.width(Metrics.space12))
                        Text(createLabel(query.trim()), style = NoopType.body, color = Palette.accent,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            if (query.isBlank() && group == null && equipment == null) item { TargetMuscleGrid(items) { group = it } }
            if (recent.isNotEmpty()) {
                item { SectionLabel("Recent") }
                items(recent, key = { "r" + it.id }) { ExerciseRow(it, onTap, onEdit) }
                item { SectionLabel("All exercises") }
            }
            items(rest, key = { it.id }) { ExerciseRow(it, onTap, onEdit) }
            if (shown.isEmpty() && !TargetExercises.canCreate(items, query)) {
                item { Text("No exercises match.", style = NoopType.subhead, color = Palette.textSecondary, modifier = Modifier.padding(vertical = Metrics.space12)) }
            }
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(text, style = NoopType.footnote, color = Palette.textSecondary, modifier = Modifier.padding(top = Metrics.space12, bottom = Metrics.space4))
}

@Composable
private fun ExerciseRow(item: TargetExercises.Item, onTap: (TargetExercises.Item) -> Unit, onEdit: ((TargetExercises.Item) -> Unit)?) {
    Row(
        Modifier.fillMaxWidth().clickable { onTap(item) }.padding(vertical = Metrics.space8),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val lit = TargetMuscleArt.litOf(item.name, item.primary, item.secondary)
        TargetMuscleThumb(lit, TargetMuscleArt.viewOf(lit.main.firstOrNull()))
        Spacer(Modifier.width(Metrics.space12))
        Column(Modifier.weight(1f)) {
            Text(item.name, style = NoopType.body, color = Palette.textPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val sub = listOfNotNull(item.subtitle.ifEmpty { null }, if (item.setCount > 0) "${item.setCount} sets logged" else null).joinToString(" · ")
            if (sub.isNotEmpty()) Text(sub, style = NoopType.footnote, color = Palette.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (onEdit != null) {
            IconButton(onClick = { onEdit(item) }) {
                Icon(Icons.Filled.Edit, contentDescription = "Edit ${item.name}", tint = Palette.textSecondary, modifier = Modifier.size(20.dp))
            }
        }
    }
}

/**
 * Pick an exercise (Add exercise, or Swap). Tapping a row picks it; the pencil edits it in place; a
 * search that matches nothing offers to create it, with its muscles and equipment.
 */
@Composable
fun TargetExercisePicker(
    deviceId: String,
    exclude: List<String>,
    title: String = "Add exercise",
    onDismiss: () -> Unit,
    onRenamed: (oldName: String, newName: String) -> Unit = { _, _ -> },
    onPick: (String) -> Unit,
) {
    var revision by remember { mutableStateOf(0) }
    var editing by remember { mutableStateOf<TargetExercises.Item?>(null) }
    var creating by remember { mutableStateOf<String?>(null) }
    // "New" is always visible: the search box's "Create …" row only appears once something is typed.
    FullScreen(title, onDismiss, actions = {
        TextButton(onClick = { creating = "" }) {
            Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(Metrics.space4)); Text("New")
        }
    }) {
        ExerciseBrowser(
            deviceId, revision, exclude,
            createLabel = { "Create \"$it\"" },
            onTap = { onPick(it.name) },
            onEdit = { editing = it },
            onCreate = { creating = it },
        )
    }
    editing?.let { item ->
        TargetExerciseEditor(deviceId, item, initialName = item.name, onDismiss = { editing = null }) { old, new ->
            editing = null; revision++
            if (old != null && new != null && old != new) onRenamed(old, new)
        }
    }
    creating?.let { name ->
        TargetExerciseEditor(deviceId, null, initialName = name, onDismiss = { creating = null }) { _, new ->
            creating = null; revision++
            if (new != null) onPick(new)
        }
    }
}

/** Lift Log → Exercises: the whole library, to add, rename, re-tag or delete. */
@Composable
fun TargetExerciseLibraryDialog(deviceId: String, onClose: () -> Unit) {
    var revision by remember { mutableStateOf(0) }
    var editing by remember { mutableStateOf<TargetExercises.Item?>(null) }
    var creating by remember { mutableStateOf<String?>(null) }
    FullScreen("Exercises", onClose, actions = {
        TextButton(onClick = { creating = "" }) {
            Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(Metrics.space4)); Text("New")
        }
    }) {
        ExerciseBrowser(
            deviceId, revision, emptyList(),
            createLabel = { "Add \"$it\" to the list" },
            onTap = { editing = it },
            onEdit = null,
            onCreate = { creating = it },
        )
    }
    editing?.let { item ->
        TargetExerciseEditor(deviceId, item, initialName = item.name, onDismiss = { editing = null }) { _, _ -> editing = null; revision++ }
    }
    creating?.let { name ->
        TargetExerciseEditor(deviceId, null, initialName = name, onDismiss = { creating = null }) { _, _ -> creating = null; revision++ }
    }
}

/**
 * One exercise's name, muscles and equipment ([item] null = a new exercise). [onDone] gets the old and
 * new names (old null for a new exercise; new null after a delete). A rename also renames the exercise in
 * a running session ([TargetLiftController.renamed]).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TargetExerciseEditor(
    deviceId: String,
    item: TargetExercises.Item?,
    initialName: String,
    onDismiss: () -> Unit,
    onDone: (oldName: String?, newName: String?) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember { TargetExerciseStore(context) }
    var name by remember { mutableStateOf(initialName) }
    var primary by remember { mutableStateOf(item?.primary) }
    val secondary = remember { mutableStateListOf<LiftMuscle>().also { l -> item?.secondary?.let { l.addAll(it) } } }
    var equipment by remember { mutableStateOf(item?.equipment ?: TargetExercises.guessEquipment(initialName)) }
    var all by remember { mutableStateOf<List<TargetExercises.Item>>(emptyList()) }
    var routines by remember { mutableStateOf<List<String>>(emptyList()) }
    var confirmDelete by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }

    LaunchedEffect(item?.id) {
        all = runCatching { store.items(deviceId) }.getOrDefault(emptyList())
        routines = item?.let { runCatching { store.routinesUsing(deviceId, it.name) }.getOrDefault(emptyList()) }.orEmpty()
    }

    val clean = name.trim()
    val duplicateOfOther = item == null && all.any { it.name.equals(clean, ignoreCase = true) }
    val plan = item?.let { TargetExercises.renamePlan(all, it, clean) }

    fun save() {
        if (saving || clean.isEmpty()) return
        saving = true
        scope.launch {
            if (item == null) {
                val created = store.create(deviceId, clean, primary, secondary.toList(), equipment)
                onDone(null, created)
            } else {
                val final = store.save(deviceId, item, clean, primary, secondary.toList(), equipment)
                if (final != item.name) TargetLiftController.renamed(item.name, final)
                onDone(item.name, final)
            }
        }
    }

    FullScreen(if (item == null) "New exercise" else "Edit exercise", onDismiss, actions = {
        if (item != null) {
            IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Filled.Delete, contentDescription = "Delete exercise", tint = Palette.textSecondary) }
        }
        Button(onClick = { save() }, enabled = clean.isNotEmpty() && !saving && !duplicateOfOther) { Text("Save") }
    }) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(Metrics.space16), verticalArrangement = Arrangement.spacedBy(Metrics.space12)) {
            item {
                OutlinedTextField(
                    value = name, onValueChange = { name = it.take(60) }, singleLine = true,
                    label = { Text("Name, e.g. Bench Press - Incline") }, modifier = Modifier.fillMaxWidth(),
                )
            }
            item {
                val note = when {
                    duplicateOfOther -> "\"$clean\" is already on the list."
                    plan is TargetExercises.RenamePlan.Merge ->
                        "\"${plan.into.name}\" is already on the list. Saving merges the two into it, with all their logged sets."
                    plan is TargetExercises.RenamePlan.Rename && item != null && (item.setCount > 0 || routines.isNotEmpty()) ->
                        "The new name applies everywhere: " + listOfNotNull(
                            if (routines.isNotEmpty()) "routines (${routines.joinToString()})" else null,
                            if (item.setCount > 0) "${item.setCount} logged sets, so its history and records follow it" else null,
                        ).joinToString(" and ") + ". For a different lift (say, incline instead of flat), create a new exercise and use Swap in the routine."
                    item != null && routines.isNotEmpty() -> "Used in ${routines.joinToString()}."
                    else -> null
                }
                if (note != null) Text(note, style = NoopType.footnote, color = if (duplicateOfOther) Palette.statusCritical else Palette.textSecondary)
            }
            item { Text("Main muscle", style = NoopType.headline, color = Palette.textPrimary) }
            item {
                MuscleChips(selected = listOfNotNull(primary)) { m ->
                    primary = if (primary == m) null else m
                    secondary.remove(m)
                }
            }
            item { Text("Also works", style = NoopType.headline, color = Palette.textPrimary) }
            item {
                MuscleChips(selected = secondary, hide = primary) { m -> if (m in secondary) secondary.remove(m) else secondary.add(m) }
            }
            item { Text("Equipment", style = NoopType.headline, color = Palette.textPrimary) }
            item {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Metrics.space6), verticalArrangement = Arrangement.spacedBy(Metrics.space6)) {
                    TargetExercises.Equipment.entries.forEach { e -> TargetChip(e.label, equipment == e, small = true) { equipment = if (equipment == e) null else e } }
                }
            }
        }
    }

    if (confirmDelete && item != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete ${item.name}?") },
            text = {
                Text(
                    "It is removed from the exercise list." +
                        (if (item.setCount > 0) " Its ${item.setCount} logged sets stay in your history." else "") +
                        (if (routines.isNotEmpty()) " ${routines.joinToString()} still list it until you edit them." else ""),
                )
            },
            confirmButton = {
                Button(onClick = {
                    confirmDelete = false
                    scope.launch { store.delete(item); onDone(item.name, null) }
                }, colors = ButtonDefaults.buttonColors(containerColor = Palette.statusCritical)) { Text("Delete") }
            },
            dismissButton = { OutlinedButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MuscleChips(selected: List<LiftMuscle>, hide: LiftMuscle? = null, onToggle: (LiftMuscle) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(Metrics.space6)) {
        TargetExercises.Group.entries.forEach { g ->
            val muscles = LiftMuscle.entries.filter { TargetExercises.groupOf(it) == g && it != hide }
            if (muscles.isNotEmpty()) {
                Row(verticalAlignment = Alignment.Top) {
                    Text(g.label, style = NoopType.caption, color = Palette.textTertiary,
                        maxLines = 1, softWrap = false, modifier = Modifier.width(100.dp).padding(top = Metrics.space6))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(Metrics.space6), verticalArrangement = Arrangement.spacedBy(Metrics.space6)) {
                        muscles.forEach { m -> TargetChip(TargetExercises.muscleLabel(m), m in selected, small = true) { onToggle(m) } }
                    }
                }
            }
        }
    }
}
