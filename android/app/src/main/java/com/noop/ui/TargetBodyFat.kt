package com.noop.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import com.noop.data.WhoopRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Fork-only (Target): the latest body-fat reading for Today's "Body Fat" Key Metrics tile
 * ([KeyMetric.BODY_FAT]). Smart-scale readings arrive through Health Connect (or an Apple Health import)
 * as the `body_fat` metric series, a 0-100 percent; the newest day from either source wins. Null until a
 * scale has synced one, so the tile reads "No Data" rather than inventing a value.
 */
@Composable
fun rememberTargetBodyFat(): Double? {
    val context = LocalContext.current
    val value by produceState<Double?>(initialValue = null) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val repo = WhoopRepository.from(context)
                listOf("health-connect", "apple-health")
                    .flatMap { repo.metricSeries(it, "body_fat", "0000-01-01", "9999-12-31") }
                    .maxByOrNull { it.day }?.value
            }.getOrNull()
        }
    }
    return value
}
