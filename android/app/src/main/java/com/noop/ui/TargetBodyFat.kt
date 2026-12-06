package com.noop.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.noop.R
import com.noop.data.TargetDayValue
import com.noop.data.WhoopDatabase
import com.noop.ingest.HealthConnectImporter
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** What Today's Body Fat tile shows: the newest reading (0-100 %) and a one-line caption. */
data class TargetBodyFatTile(val percent: Double?, val caption: String?)

/**
 * Fork-only (Target): the latest body-fat reading for Today's "Body Fat" Key Metrics tile
 * ([KeyMetric.BODY_FAT]). Smart-scale readings arrive through Health Connect (or an Apple Health import)
 * as the `body_fat` metric series, a 0-100 percent; the newest day from either source wins. The reading
 * is a live database query, so a Health Connect sync that brings a new weigh-in updates the tile at once.
 *
 * Caption: "as of <date>" when the newest reading is not from today; with no reading at all, why: Health
 * Connect's Body composition category is not ticked (body fat is never read then), or no scale has
 * shared a reading yet.
 */
@Composable
fun rememberTargetBodyFat(): TargetBodyFatTile {
    val context = LocalContext.current
    val flow = remember { WhoopDatabase.get(context).targetDao().latestBodyFat() }
    val latest: TargetDayValue? by flow.collectAsState(initial = null)
    val reading = latest
    if (reading != null) {
        val day = runCatching { LocalDate.parse(reading.day) }.getOrNull()
        val caption = if (day == null || day == LocalDate.now()) null
            else stringResource(R.string.target_body_fat_as_of, day.format(DateTimeFormatter.ofPattern("MMM d", Locale.getDefault())))
        return TargetBodyFatTile(reading.value, caption)
    }
    val bodyComposition = HealthConnectImporter.ImportCategory.BODY_COMPOSITION in
        HealthConnectImporter.selectedCategories(context)
    return TargetBodyFatTile(
        null,
        stringResource(if (bodyComposition) R.string.target_body_fat_none else R.string.target_body_fat_turn_on),
    )
}
