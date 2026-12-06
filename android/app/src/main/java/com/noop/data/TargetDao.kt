package com.noop.data

import androidx.room.Dao
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/**
 * Fork: small read-only queries for Target's own tiles. Registered on [WhoopDatabase] by one `// fork`
 * line; a DAO adds no schema. Flows re-emit whenever the table changes, so a tile updates the moment an
 * import writes a new reading instead of waiting for the screen to be rebuilt.
 */
@Dao
interface TargetDao {

    /** The newest smart-scale body-fat reading (0-100 %) from Health Connect or an Apple Health import. */
    @Query(
        """
        SELECT day, value FROM metricSeries
        WHERE deviceId IN ('health-connect', 'apple-health') AND `key` = 'body_fat'
        ORDER BY day DESC LIMIT 1
        """
    )
    fun latestBodyFat(): Flow<TargetDayValue?>
}

/** One day's value of a metric series. */
data class TargetDayValue(val day: String, val value: Double)
