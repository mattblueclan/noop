package com.noop.ui

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.BodyFatRecord
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import com.noop.data.MetricSeriesRow
import com.noop.data.WhoopRepository
import com.noop.ingest.HealthConnectImporter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.roundToInt

/**
 * Fork (Target): "why is Body Fat blank?", answered on the phone. A tap on the Body Fat tile runs this:
 * it asks Health Connect directly whether Target may read body fat, whether any body-fat records exist
 * (last 2 years, which app wrote them, the newest one), and how many Target has stored. Records found
 * are saved straight away as the same `body_fat` rows the normal import writes (newest per day), so
 * the tile fills even if the import missed them; nothing else is read or changed.
 */
object TargetBodyFatCheck {

    data class Result(val lines: List<String>, val stored: Int)

    suspend fun run(context: Context): Result = withContext(Dispatchers.IO) {
        val lines = ArrayList<String>()
        if (HealthConnectImporter.sdkStatus(context) != HealthConnectClient.SDK_AVAILABLE) {
            return@withContext Result(listOf("Health Connect isn't available on this phone."), 0)
        }
        val client = HealthConnectImporter.client(context)
        val category = HealthConnectImporter.ImportCategory.BODY_COMPOSITION in HealthConnectImporter.selectedCategories(context)
        lines += if (category) "✓ Body composition is ticked in Target." else
            "✗ Body composition is NOT ticked in Target (More → Data sources → Health Connect)."
        val granted = runCatching { client.permissionController.getGrantedPermissions() }.getOrNull()
        val perm = HealthPermission.getReadPermission(BodyFatRecord::class)
        when {
            granted == null -> lines += "? Couldn't ask Health Connect which permissions Target has."
            perm in granted -> lines += "✓ Target may read body fat in Health Connect."
            else -> {
                lines += "✗ Target may NOT read body fat. Allow it: Health Connect → App permissions → Target → Body fat."
                return@withContext Result(lines, 0)
            }
        }
        val zone = ZoneId.systemDefault()
        val start = LocalDate.now(zone).minusYears(2).atStartOfDay(zone).toInstant()
        val records = ArrayList<BodyFatRecord>()
        val readError = runCatching {
            var token: String? = null
            do {
                val resp = client.readRecords(
                    ReadRecordsRequest(BodyFatRecord::class, TimeRangeFilter.between(start, Instant.now()), pageSize = 1000, pageToken = token)
                )
                records += resp.records
                token = resp.pageToken
            } while (token != null)
        }.exceptionOrNull()
        if (readError != null) {
            lines += "✗ Reading body fat from Health Connect failed: ${readError.message ?: readError::class.simpleName}"
            return@withContext Result(lines, 0)
        }
        if (records.isEmpty()) {
            lines += "✗ Health Connect has no body fat readings from the last 2 years. The scale's app isn't sharing " +
                "body fat (Health Connect → App permissions → Fitbit → Body fat), or the scale doesn't measure it."
            return@withContext Result(lines, 0)
        }
        val apps = records.groupingBy { it.metadata.dataOrigin.packageName }.eachCount()
        lines += "✓ Health Connect has ${records.size} body fat reading(s), from " +
            apps.entries.joinToString { "${it.key} (${it.value})" } + "."
        val newest = records.maxBy { it.time }
        lines += "Newest: ${(newest.percentage.value * 10).roundToInt() / 10.0}% on " +
            HealthConnectImporter.localDayKey(newest.time, newest.zoneOffset, zone) + "."
        val self = context.packageName
        val byDay = records.filter { it.metadata.dataOrigin.packageName != self }
            .groupBy { HealthConnectImporter.localDayKey(it.time, it.zoneOffset, zone) }
            .mapValues { (_, rs) -> rs.maxBy { it.time } }
        val rows = byDay.map { (day, r) ->
            MetricSeriesRow(HealthConnectImporter.HC_DEVICE, day, "body_fat", (r.percentage.value * 100).roundToInt() / 100.0)
        }
        val stored = runCatching { WhoopRepository.from(context).upsertMetricSeries(rows); rows.size }.getOrElse {
            lines += "✗ Saving them failed: ${it.message}"
            0
        }
        if (stored > 0) lines += "✓ Saved $stored day(s) of body fat to Target. The tile updates now."
        Result(lines, stored)
    }
}

/** The check's dialog: "Checking…" while it runs, then its lines, with a shortcut to Health Connect. */
@Composable
fun TargetBodyFatCheckDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    var result by remember { mutableStateOf<TargetBodyFatCheck.Result?>(null) }
    LaunchedEffect(Unit) {
        result = runCatching { TargetBodyFatCheck.run(context) }
            .getOrElse { TargetBodyFatCheck.Result(listOf("The check failed: ${it.message}"), 0) }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Body Fat check") },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                Text(result?.lines?.joinToString("\n\n") ?: "Checking Health Connect…")
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("OK") } },
        dismissButton = {
            TextButton(onClick = {
                runCatching {
                    context.startActivity(Intent(HealthConnectClient.ACTION_HEALTH_CONNECT_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            }) { Text("Open Health Connect") }
        },
    )
}
