package com.noop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CompareArrows
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.noop.data.TargetCompare
import com.noop.data.TargetHcBySource
import com.noop.data.TargetPriority
import com.noop.data.TargetPriority.Metric
import com.noop.data.TargetPriority.Source
import com.noop.data.TargetSleepSource
import com.noop.data.WhoopRepository
import com.noop.ingest.HealthConnectImporter
import com.noop.ingest.TargetSleepImport
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Fork-only (Target): the Source priority screen ([TargetPriority]). Opened from Settings (one `// fork`
 * line in `SettingsScreen.kt`) and from the card on Data Sources that replaced "Sleep source".
 *
 *  - Second source: none, Oura, or any app seen writing sleep to Health Connect. Choosing an app runs the
 *    Health Connect import ([onImport]); choosing none deletes the stored app nights.
 *  - Per metric: WHOOP first or the app first, with automatic fallback to the other.
 *  - Compare: WHOOP vs the app for nights both recorded ([TargetCompare]).
 */
@Composable
fun TargetPriorityEntry(repo: WhoopRepository, strapId: String?, busy: Boolean = false, onImport: (() -> Unit)? = null) {
    val context = LocalContext.current
    var open by remember { mutableStateOf(false) }
    var revision by remember { mutableStateOf(0) }
    val pkg = remember(revision) { TargetSleepSource.sourcePackage(context) }
    NoopCard(padding = 18.dp, tint = Palette.accent) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Source priority", style = NoopType.headline, color = Palette.textPrimary)
            Text(
                if (pkg == null) "WHOOP only. Add a second source, such as Oura, to choose which comes first for sleep, HRV, resting HR, steps and workouts."
                else summary(context, pkg),
                style = NoopType.subhead, color = Palette.textSecondary,
            )
            NoopButton(text = "Choose sources", leadingIcon = Icons.Filled.SwapVert, kind = NoopButtonKind.Primary,
                fullWidth = true, onClick = { open = true })
        }
    }
    if (open) TargetPriorityDialog(repo, strapId, busy, onImport, onClose = { open = false; revision++ })
}

private fun summary(context: android.content.Context, pkg: String): String {
    val app = TargetTiles.appName(pkg)
    return Metric.entries.joinToString(" · ") { m ->
        m.label + ": " + if (TargetPriority.primary(context, m) == Source.WHOOP) "WHOOP" else app
    }
}

@Composable
fun TargetPriorityDialog(repo: WhoopRepository, strapId: String?, busy: Boolean, onImport: (() -> Unit)?, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var chosen by remember { mutableStateOf(TargetSleepSource.sourcePackage(context)) }
    var apps by remember { mutableStateOf<List<TargetSleepImport.SleepApp>?>(null) }
    var appsLoaded by remember { mutableStateOf(false) }
    var stored by remember { mutableStateOf<Pair<Int, String?>?>(null) }
    var refresh by remember { mutableStateOf(0) }
    var comparing by remember { mutableStateOf(false) }
    var importing by remember { mutableStateOf(false) }
    val working = busy || importing

    LaunchedEffect(working, refresh) {
        if (working) return@LaunchedEffect
        apps = TargetSleepImport.sleepApps(context)
        appsLoaded = true
        stored = runCatching { TargetSleepSource.storedSummary(repo) }.getOrNull()
    }

    val options = buildList {
        add(null)
        apps?.forEach { add(it.pkg) }
        if (TargetSleepSource.OURA_PACKAGE !in this) add(TargetSleepSource.OURA_PACKAGE)
        chosen?.let { if (it !in this) add(it) }
    }
    val appName = chosen?.let { TargetTiles.appName(it) }

    FullScreen("Source priority", onClose) {
        LazyColumn(
            Modifier.fillMaxWidth().padding(horizontal = Metrics.space16),
            verticalArrangement = Arrangement.spacedBy(Metrics.space12),
        ) {
            item {
                Text(
                    "Each metric uses its first source when that source has data for the day, and falls back to " +
                        "the other when it doesn't. Two sources are never averaged or added.",
                    style = NoopType.subhead, color = Palette.textSecondary,
                )
            }
            item {
                NoopCard(padding = 16.dp, tint = Palette.accent) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Second source", style = NoopType.headline, color = Palette.textPrimary)
                        Text("An app that shares its data with Health Connect.", style = NoopType.footnote, color = Palette.textSecondary)
                        for (pkg in options) {
                            val app = apps?.firstOrNull { it.pkg == pkg }
                            val detail = when {
                                pkg == null -> "Use only the WHOOP strap."
                                app != null -> "${app.nights} nights of sleep in the last 30 days" + if (app.staged == 0) ", without sleep stages" else ""
                                appsLoaded && apps != null -> "No sleep from this app in Health Connect yet"
                                else -> null
                            }
                            Row(
                                Modifier.fillMaxWidth().clickable(enabled = !working && pkg != chosen) {
                                    chosen = pkg
                                    TargetSleepSource.setSourcePackage(context, pkg)
                                    TargetPriority.refresh(context)
                                    if (pkg == null) {
                                        scope.launch { runCatching { TargetSleepSource.clearStored(repo) }; refresh++ }
                                    } else {
                                        importing = true
                                        if (onImport != null) {
                                            onImport()
                                            scope.launch { kotlinx.coroutines.delay(1500); importing = false }
                                        } else {
                                            // Opened from Settings: run the Health Connect import here.
                                            scope.launch { runCatching { HealthConnectImporter.import(context, repo) }; importing = false }
                                        }
                                    }
                                },
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                RadioButton(selected = pkg == chosen, onClick = null,
                                    colors = RadioButtonDefaults.colors(selectedColor = Palette.accent, unselectedColor = Palette.textSecondary))
                                Column(Modifier.padding(start = 10.dp)) {
                                    Text(if (pkg == null) "None" else TargetTiles.appName(pkg), style = NoopType.body, color = Palette.textPrimary)
                                    if (detail != null) Text(detail, style = NoopType.footnote, color = Palette.textSecondary)
                                }
                            }
                        }
                        val recoveryOff = HealthConnectImporter.ImportCategory.RECOVERY !in HealthConnectImporter.selectedCategories(context)
                        if (chosen != null && recoveryOff) {
                            Text("Sleep, HRV and resting HR are read with Health Connect's Recovery group. Tick Recovery on " +
                                "Data Sources, then import again.", style = NoopType.footnote, color = Palette.textPrimary)
                        }
                        if (chosen != null) {
                            val (count, latest) = stored ?: (0 to null)
                            StatePill(
                                title = if (count > 0) "$count nights from $appName" + (latest?.let { ", latest $it" } ?: "") else "No nights imported yet",
                                tone = if (count > 0) StrandTone.Positive else StrandTone.Neutral,
                                showsDot = true,
                            )
                        }
                    }
                }
            }
            item {
                NoopCard(padding = 16.dp, tint = Palette.accent) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("First choice per metric", style = NoopType.headline, color = Palette.textPrimary)
                        if (chosen == null) {
                            Text("Pick a second source above to choose between it and the WHOOP.",
                                style = NoopType.footnote, color = Palette.textSecondary)
                        }
                        for (m in Metric.entries) MetricRow(m, appName, enabled = chosen != null) { refresh++ }
                        Text(
                            "Recovery and Strain always come from the WHOOP. Sleep applies to Today, Sleep and Trends; " +
                                "HRV, resting HR and steps to Today's tiles; workouts to Today's list (WHOOP and Target " +
                                "sessions vs Health Connect sessions).",
                            style = NoopType.footnote, color = Palette.textTertiary,
                        )
                    }
                }
            }
            item {
                NoopButton(
                    text = "Compare WHOOP and ${appName ?: "Oura"} nights",
                    leadingIcon = Icons.Filled.CompareArrows,
                    kind = NoopButtonKind.Secondary,
                    fullWidth = true,
                    onClick = { comparing = true },
                )
            }
            item { Box(Modifier.heightIn(min = Metrics.space24)) }
        }
    }
    if (comparing) TargetCompareDialog(repo, strapId, chosen, onClose = { comparing = false })
}

@Composable
private fun MetricRow(m: Metric, appName: String?, enabled: Boolean, onChanged: () -> Unit) {
    val context = LocalContext.current
    var primary by remember { mutableStateOf(TargetPriority.primary(context, m)) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(m.label, style = NoopType.body, color = Palette.textPrimary, modifier = Modifier.weight(1f))
        for (s in Source.entries) {
            val selected = primary == s && (enabled || s == Source.WHOOP)
            val shape = RoundedCornerShape(Metrics.cornerSm)
            Box(
                Modifier.padding(start = Metrics.space8).width(96.dp).heightIn(min = 40.dp)
                    .background(if (selected) Palette.accent else Palette.surfaceRaised, shape)
                    .border(1.dp, if (selected) Palette.accent else Palette.hairline, shape)
                    .clickable(enabled = enabled && primary != s) {
                        primary = s; TargetPriority.setPrimary(context, m, s); onChanged()
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    if (s == Source.WHOOP) "WHOOP" else appName ?: "App",
                    style = NoopType.subhead,
                    color = when {
                        selected -> Palette.surfaceBase
                        enabled -> Palette.textPrimary
                        else -> Palette.textTertiary
                    },
                    textAlign = TextAlign.Center, maxLines = 1,
                )
            }
        }
    }
}

// MARK: - comparison

@Composable
fun TargetCompareDialog(repo: WhoopRepository, strapId: String?, pkg: String?, onClose: () -> Unit) {
    val context = LocalContext.current
    val appName = pkg?.let { TargetTiles.appName(it) } ?: "Oura"
    var nights by remember { mutableStateOf<List<TargetCompare.Night>?>(null) }
    LaunchedEffect(pkg) {
        nights = runCatching { loadNights(context, repo, strapId, pkg) }.getOrDefault(emptyList())
    }
    FullScreen("WHOOP vs $appName", onClose) {
        val list = nights
        LazyColumn(
            Modifier.fillMaxWidth().padding(horizontal = Metrics.space16),
            verticalArrangement = Arrangement.spacedBy(Metrics.space12),
        ) {
            when {
                list == null -> item { Text("Loading…", style = NoopType.subhead, color = Palette.textSecondary) }
                list.isEmpty() -> item {
                    Text(
                        if (pkg == null) "Choose $appName as the second source first, so its nights are imported."
                        else "No nights yet with both the WHOOP and $appName. Nights appear here once both have recorded the same night.",
                        style = NoopType.subhead, color = Palette.textSecondary,
                    )
                }
                else -> {
                    item { SummaryCard(TargetCompare.summary(list), appName) }
                    items(list, key = { it.day }) { NightCard(it, appName) }
                }
            }
            item { Box(Modifier.heightIn(min = Metrics.space24)) }
        }
    }
}

private suspend fun loadNights(context: android.content.Context, repo: WhoopRepository, strapId: String?, pkg: String?): List<TargetCompare.Night> {
    if (pkg == null) return emptyList()
    val ids = buildList {
        strapId?.let { add("$it-noop"); add(it) }
        add("my-whoop-noop"); add("my-whoop")
    }.distinct()
    val strapRows = ids.flatMap { repo.days(it) }
    val appRows = repo.days(TargetSleepSource.DEVICE_ID)
    if (appRows.isEmpty()) return emptyList()
    val from = (appRows.minOf { LocalDate.parse(it.day) }.minusDays(2)).atStartOfDay(ZoneId.systemDefault()).toEpochSecond()
    val to = System.currentTimeMillis() / 1000L + 86_400L
    val strapSessions = ids.flatMap { repo.sleepSessionsForDevice(it, from, to) }
    val appSessions = repo.sleepSessionsForDevice(TargetSleepSource.DEVICE_ID, from, to)
    val store = TargetHcBySource.load(context)
    return TargetCompare.nights(
        strapRows, appRows, strapSessions, appSessions,
        appHrv = store.mapNotNull { (d, v) -> v.hrv[pkg]?.let { d to it } }.toMap(),
        appRestingHr = store.mapNotNull { (d, v) -> v.restingHr[pkg]?.let { d to it } }.toMap(),
        dayOf = TargetSleepSource::localDay,
    )
}

private val ROWS = listOf(
    "sleepMin" to "Asleep", "deepMin" to "Deep", "remMin" to "REM", "lightMin" to "Light",
    "efficiencyPct" to "Efficiency", "hrv" to "HRV", "restingHr" to "Resting HR",
)

private fun fmt(field: String, v: Double?): String = when {
    v == null -> "–"
    field.endsWith("Min") -> "${(v / 60).toInt()}h ${(v % 60).roundToInt().toString().padStart(2, '0')}m"
    field == "efficiencyPct" -> "${v.roundToInt()}%"
    field == "hrv" -> "${v.roundToInt()} ms"
    else -> "${v.roundToInt()} bpm"
}

private fun diff(field: String, w: Double?, a: Double?): String {
    if (w == null || a == null) return ""
    val d = a - w
    if (abs(d) < 0.5) return "same"
    val sign = if (d > 0) "+" else "−"
    val mag = abs(d)
    return sign + when {
        field.endsWith("Min") -> if (mag >= 60) "${(mag / 60).toInt()}h ${(mag % 60).roundToInt()}m" else "${mag.roundToInt()}m"
        field == "efficiencyPct" -> "${mag.roundToInt()} pts"
        field == "hrv" -> "${mag.roundToInt()} ms"
        else -> "${mag.roundToInt()} bpm"
    }
}

@Composable
private fun HeaderRow(appName: String) {
    Row(Modifier.fillMaxWidth()) {
        Text("", modifier = Modifier.weight(1.1f))
        Text("WHOOP", style = NoopType.caption, color = Palette.textSecondary, modifier = Modifier.weight(1f), textAlign = TextAlign.End)
        Text(appName, style = NoopType.caption, color = Palette.textSecondary, modifier = Modifier.weight(1f), textAlign = TextAlign.End)
        Text("Diff", style = NoopType.caption, color = Palette.textSecondary, modifier = Modifier.weight(0.9f), textAlign = TextAlign.End)
    }
}

@Composable
private fun ValueRow(label: String, field: String, w: Double?, a: Double?) {
    Row(Modifier.fillMaxWidth()) {
        Text(label, style = NoopType.subhead, color = Palette.textPrimary, modifier = Modifier.weight(1.1f))
        Text(fmt(field, w), style = NoopType.subhead, color = Palette.textPrimary, modifier = Modifier.weight(1f), textAlign = TextAlign.End)
        Text(fmt(field, a), style = NoopType.subhead, color = Palette.textPrimary, modifier = Modifier.weight(1f), textAlign = TextAlign.End)
        Text(diff(field, w, a), style = NoopType.caption, color = Palette.textSecondary, modifier = Modifier.weight(0.9f), textAlign = TextAlign.End)
    }
}

@Composable
private fun SummaryCard(s: TargetCompare.Summary, appName: String) {
    NoopCard(padding = 16.dp, tint = Palette.accent) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Average of ${s.nights} night${if (s.nights == 1) "" else "s"}", style = NoopType.headline, color = Palette.textPrimary)
            Text("Each row averages only the nights where both have that figure.", style = NoopType.footnote, color = Palette.textSecondary)
            HeaderRow(appName)
            for ((f, label) in ROWS) if (s.whoop[f] != null) ValueRow(label, f, s.whoop[f], s.app[f])
        }
    }
}

@Composable
private fun NightCard(n: TargetCompare.Night, appName: String) {
    val zone = ZoneId.systemDefault()
    val dayFmt = remember { DateTimeFormatter.ofPattern("EEE d MMM") }
    val timeFmt = remember { DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withZone(zone) }
    fun span(s: TargetCompare.Side) =
        if (s.bedTs != null && s.wakeTs != null) "${timeFmt.format(Instant.ofEpochSecond(s.bedTs))}–${timeFmt.format(Instant.ofEpochSecond(s.wakeTs))}" else "–"
    NoopCard(padding = 16.dp) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(LocalDate.parse(n.day).format(dayFmt), style = NoopType.headline, color = Palette.textPrimary)
            HeaderRow(appName)
            Row(Modifier.fillMaxWidth()) {
                Text("In bed", style = NoopType.subhead, color = Palette.textPrimary, modifier = Modifier.weight(1.1f))
                Text(span(n.whoop), style = NoopType.caption, color = Palette.textPrimary, modifier = Modifier.weight(1f), textAlign = TextAlign.End)
                Text(span(n.app), style = NoopType.caption, color = Palette.textPrimary, modifier = Modifier.weight(1f), textAlign = TextAlign.End)
                Text("", modifier = Modifier.weight(0.9f))
            }
            for ((f, label) in ROWS) {
                val w = TargetCompare.field(n.whoop, f)
                val a = TargetCompare.field(n.app, f)
                if (w != null || a != null) ValueRow(label, f, w, a)
            }
        }
    }
}
