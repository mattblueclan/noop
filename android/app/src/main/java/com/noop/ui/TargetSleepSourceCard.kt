package com.noop.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.unit.dp
import com.noop.data.TargetSleepSource
import com.noop.data.WhoopRepository
import com.noop.ingest.HealthConnectImporter
import com.noop.ingest.TargetSleepImport
import kotlinx.coroutines.launch

/**
 * Fork: Data Sources → "Sleep source" ([TargetSleepSource]). Picks whether the strap or an app that
 * writes sleep to Health Connect (the Oura app) scores sleep. Choosing an app saves it and runs the
 * Health Connect import ([onImport]); choosing the strap deletes the stored app nights, so every screen
 * goes straight back to the strap's sleep. [busy] is the screen's import-in-progress flag, used to
 * refresh the counts once an import finishes.
 */
@Composable
fun TargetSleepSourceCard(repo: WhoopRepository, busy: Boolean, onImport: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var chosen by remember { mutableStateOf(TargetSleepSource.sourcePackage(context)) }
    var apps by remember { mutableStateOf<List<TargetSleepImport.SleepApp>?>(null) }
    var appsLoaded by remember { mutableStateOf(false) }
    var stored by remember { mutableStateOf<Pair<Int, String?>?>(null) }
    var refresh by remember { mutableStateOf(0) }

    LaunchedEffect(busy, refresh) {
        if (busy) return@LaunchedEffect
        apps = TargetSleepImport.sleepApps(context)
        appsLoaded = true
        stored = runCatching { TargetSleepSource.storedSummary(repo) }.getOrNull()
    }

    // The strap, every app seen writing sleep in the last 30 days, and Oura / the current choice even
    // when nothing from them is in Health Connect yet.
    val options = buildList {
        add(null)
        apps?.forEach { add(it.pkg) }
        if (TargetSleepSource.OURA_PACKAGE !in this) add(TargetSleepSource.OURA_PACKAGE)
        chosen?.let { if (it !in this) add(it) }
    }

    NoopCard(padding = 18.dp, tint = Palette.accent) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Sleep source", style = NoopType.headline, color = Palette.textPrimary)
            Text(
                "Which device scores your sleep. Pick an app that shares sleep with Health Connect, " +
                    "such as Oura, and its main night replaces the WHOOP's on Today, Sleep and Trends, " +
                    "scored with Target's own sleep formula. Naps still come from the WHOOP, and " +
                    "Recovery keeps using the WHOOP's overnight heart data.",
                style = NoopType.subhead,
                color = Palette.textSecondary,
            )
            for (pkg in options) {
                val app = apps?.firstOrNull { it.pkg == pkg }
                val title = if (pkg == null) "WHOOP strap" else TargetSleepSource.appLabel(pkg) + " (Health Connect)"
                val detail = when {
                    pkg == null -> "Default. The strap detects and stages your sleep."
                    app != null -> "${app.nights} nights in the last 30 days" +
                        if (app.staged == 0) ", without sleep stages" else ""
                    appsLoaded && apps != null -> "No sleep from this app in Health Connect yet"
                    else -> null
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = !busy && pkg != chosen) {
                            chosen = pkg
                            TargetSleepSource.setSourcePackage(context, pkg)
                            if (pkg == null) {
                                scope.launch {
                                    runCatching { TargetSleepSource.clearStored(repo) }
                                    refresh++
                                }
                            } else {
                                onImport()
                            }
                        },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(
                        selected = pkg == chosen,
                        onClick = null,
                        colors = RadioButtonDefaults.colors(
                            selectedColor = Palette.accent,
                            unselectedColor = Palette.textSecondary,
                        ),
                    )
                    Column(Modifier.padding(start = 10.dp)) {
                        Text(title, style = NoopType.body, color = Palette.textPrimary)
                        if (detail != null) {
                            Text(detail, style = NoopType.footnote, color = Palette.textSecondary)
                        }
                    }
                }
            }
            if (appsLoaded && apps == null) {
                Text(
                    "Health Connect sleep isn't readable yet. Import from Health Connect above and allow Sleep.",
                    style = NoopType.footnote,
                    color = Palette.textSecondary,
                )
            }
            val recoveryOff = HealthConnectImporter.ImportCategory.RECOVERY !in
                HealthConnectImporter.selectedCategories(context)
            if (chosen != null && recoveryOff) {
                Text(
                    "Sleep is read with the Recovery group. Tick Recovery in the Health Connect card above, " +
                        "then import again.",
                    style = NoopType.footnote,
                    color = Palette.textPrimary,
                )
            }
            if (chosen != null) {
                val (count, latest) = stored ?: (0 to null)
                StatePill(
                    title = if (count > 0) "$count nights from ${TargetSleepSource.appLabel(chosen!!)}" +
                        (latest?.let { ", latest $it" } ?: "") else "No nights imported yet",
                    tone = if (count > 0) StrandTone.Positive else StrandTone.Neutral,
                    showsDot = true,
                )
                Text(
                    "New nights arrive with each Health Connect import (turn on auto-sync above to keep " +
                        "it current).",
                    style = NoopType.footnote,
                    color = Palette.textTertiary,
                )
            }
        }
    }
}
