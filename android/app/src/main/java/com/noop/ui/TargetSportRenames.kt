package com.noop.ui

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DriveFileRenameOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.noop.analytics.WorkoutSport
import com.noop.data.WorkoutRow
import org.json.JSONObject

/**
 * Fork-only (Target): rename rules for IMPORTED workout history, e.g. "Squash → Racquetball" for someone
 * who logged racquetball as squash before WHOOP offered it. Nothing in the database changes: the rule is
 * applied when AppViewModel loads the workout list (one `// fork` line there), so every screen that reads
 * that list (Workouts, Today, stats, one-tap suggestions) sees the new name, a re-import cannot undo it,
 * and removing the rule restores the original label.
 *
 * Only imported rows (WHOOP, Health Connect, lifting, activity files) are renamed. Those are read-only in
 * the app, so no edit or delete ever looks a renamed row up by its (changed) sport key. Manual and
 * detected sessions keep whatever the user named them.
 */
object TargetSportRenames {
    private const val KEY = "target.sportRenames"

    private fun key(name: String) = name.lowercase().filter { !it.isWhitespace() }

    /** The rules, original display name → new name, in the order they were added. */
    fun rules(context: Context): Map<String, String> {
        val raw = NoopPrefs.of(context).getString(KEY, null) ?: return emptyMap()
        return runCatching {
            val o = JSONObject(raw)
            o.keys().asSequence().associateWith { o.getString(it) }
        }.getOrDefault(emptyMap())
    }

    fun save(context: Context, rules: Map<String, String>) {
        val o = JSONObject()
        rules.forEach { (from, to) -> o.put(from, to) }
        NoopPrefs.of(context).edit().putString(KEY, o.toString()).apply()
    }

    private fun isImported(row: WorkoutRow) = when (WorkoutEditing.classify(row.source)) {
        WorkoutSource.MANUAL, WorkoutSource.DETECTED -> false
        else -> true
    }

    /** Pure: apply [rules] to the imported rows of [rows]. Matches the displayed name, folding case and spaces. */
    fun apply(rows: List<WorkoutRow>, rules: Map<String, String>): List<WorkoutRow> {
        if (rules.isEmpty()) return rows
        val byKey = rules.entries.associate { key(it.key) to it.value }
        return rows.map { row ->
            val to = if (isImported(row)) byKey[key(WorkoutEditing.displaySport(row.sport))] else null
            if (to == null) row else row.copy(sport = to)
        }
    }

    fun apply(context: Context, rows: List<WorkoutRow>): List<WorkoutRow> = apply(rows, rules(context))
}

/** A small "Rename activities" link for the Workouts screen; opens the rules editor. */
@Composable
fun TargetRenameActivities(vm: AppViewModel) {
    var open by remember { mutableStateOf(false) }
    TextButton(onClick = { open = true }) {
        Icon(Icons.Filled.DriveFileRenameOutline, contentDescription = null, tint = Palette.accent, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(Metrics.space6))
        Text("Rename activities in imported history", style = NoopType.subhead, color = Palette.accent)
    }
    if (open) RenameEditor(vm, onClose = { open = false })
}

@Composable
private fun RenameEditor(vm: AppViewModel, onClose: () -> Unit) {
    val context = LocalContext.current
    val rows by vm.workouts.collectAsStateWithLifecycle()
    var rules by remember { mutableStateOf(TargetSportRenames.rules(context)) }
    var from by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }
    val scroll = rememberScrollState()

    fun commit(next: Map<String, String>) {
        rules = next
        TargetSportRenames.save(context, next)
        vm.loadWorkouts()
    }

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(if (from == null) "Rename activities" else "Rename “$from” to") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Metrics.space8)) {
                if (from == null) {
                    Text(
                        "Show old imported sessions under a different name, for example Squash as Racquetball. " +
                            "Your imported data is not changed, and removing a rule brings the old name back.",
                        style = NoopType.subhead, color = Palette.textSecondary,
                    )
                    rules.forEach { (f, t) ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(f, style = NoopType.body, color = Palette.textPrimary)
                            Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null, tint = Palette.textTertiary,
                                modifier = Modifier.padding(horizontal = Metrics.space6).size(16.dp))
                            Text(t, style = NoopType.body, color = Palette.accent, modifier = Modifier.weight(1f))
                            IconButton(onClick = { commit(rules - f) }) {
                                Icon(Icons.Filled.Close, contentDescription = "Remove rule $f", tint = Palette.textSecondary)
                            }
                        }
                    }
                    Text("Pick an activity to rename:", style = NoopType.subhead, color = Palette.textSecondary)
                    // Imported names as they appear now (already-renamed ones show their new name, so they are
                    // left out here). Most-logged first.
                    val imported = remember(rows, rules) {
                        rows.filter { WorkoutEditing.classify(it.source).let { s -> s != WorkoutSource.MANUAL && s != WorkoutSource.DETECTED } }
                            .groupingBy { WorkoutEditing.displaySport(it.sport) }.eachCount()
                            .entries.sortedByDescending { it.value }
                            .filter { e -> rules.keys.none { it.equals(e.key, ignoreCase = true) } }
                    }
                    Column(Modifier.heightIn(max = 300.dp).verticalScroll(scroll)) {
                        imported.forEach { (name, n) ->
                            Row(
                                Modifier.fillMaxWidth().clickable { from = name; query = "" }.padding(vertical = Metrics.space10),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(name, style = NoopType.body, color = Palette.textPrimary, modifier = Modifier.weight(1f))
                                Text("$n", style = NoopType.subhead, color = Palette.textTertiary)
                            }
                        }
                    }
                } else {
                    OutlinedTextField(
                        value = query, onValueChange = { query = it }, singleLine = true,
                        label = { Text("Search") }, modifier = Modifier.fillMaxWidth(),
                    )
                    val matches = WorkoutSport.all.filter { it.name.contains(query, ignoreCase = true) && !it.name.equals(from, true) }
                    Column(Modifier.heightIn(max = 300.dp).verticalScroll(scroll)) {
                        matches.forEach { sport ->
                            Text(
                                sport.name, style = NoopType.body, color = Palette.textPrimary,
                                modifier = Modifier.fillMaxWidth()
                                    .clickable { commit(rules + (from!! to sport.name)); from = null }
                                    .padding(vertical = Metrics.space10),
                            )
                        }
                    }
                }
            }
        },
        confirmButton = { Button(onClick = onClose) { Text("Done") } },
        dismissButton = {
            if (from != null) OutlinedButton(onClick = { from = null }) { Text("Back") }
        },
    )
}
