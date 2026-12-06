package com.noop.ingest

import android.content.Context
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import com.noop.data.TargetSleepSource
import com.noop.data.WhoopRepository
import java.time.Instant
import java.time.temporal.ChronoUnit

/**
 * Fork: the Health Connect half of Target's sleep source ([TargetSleepSource]).
 *
 * [HealthConnectImporter.import] creates one [Collector] per run. While it reads sleep sessions it hands
 * each record to [Collector.take]; a record from the chosen sleep app is kept here and skipped by
 * upstream's own sleep handling (which only gap-fills nights the strap missed, and would otherwise
 * file the same night a second time under the strap). After the import writes its own rows,
 * [Collector.store] replaces the stored sleep-app nights, but only when the sleep read completed, so a
 * failed or deselected read never wipes them.
 */
object TargetSleepImport {

    class Collector(context: Context) {
        private val pkg: String? = TargetSleepSource.sourcePackage(context)
        private val nights = ArrayList<TargetSleepSource.Night>()

        /** Set from the importer's sleep read: true only when that read ran and finished. */
        var readOk: Boolean = false

        /** True when [r] belongs to the chosen sleep app; it is then kept here, not by upstream. */
        fun take(day: String, r: SleepSessionRecord): Boolean {
            if (pkg == null || r.metadata.dataOrigin.packageName != pkg) return false
            nights.add(night(day, r))
            return true
        }

        suspend fun store(repo: WhoopRepository) {
            if (pkg == null || !readOk) return
            TargetSleepSource.replaceStored(repo, nights)
        }
    }

    internal fun night(day: String, r: SleepSessionRecord): TargetSleepSource.Night {
        var light = 0.0; var deep = 0.0; var rem = 0.0; var awake = 0.0; var sleeping = 0.0
        for (s in r.stages) {
            val min = (s.endTime.epochSecond - s.startTime.epochSecond) / 60.0
            when (s.stage) {
                SleepSessionRecord.STAGE_TYPE_LIGHT -> light += min
                SleepSessionRecord.STAGE_TYPE_DEEP -> deep += min
                SleepSessionRecord.STAGE_TYPE_REM -> rem += min
                SleepSessionRecord.STAGE_TYPE_AWAKE,
                SleepSessionRecord.STAGE_TYPE_AWAKE_IN_BED -> awake += min
                SleepSessionRecord.STAGE_TYPE_SLEEPING -> sleeping += min
                else -> {} // OUT_OF_BED / UNKNOWN: neither asleep nor in-bed awake
            }
        }
        return TargetSleepSource.Night(
            day = day,
            startTs = r.startTime.epochSecond,
            endTs = r.endTime.epochSecond,
            lightMin = light, deepMin = deep, remMin = rem, awakeMin = awake, sleepingMin = sleeping,
        )
    }

    /** One app that wrote sleep to Health Connect recently: its package, nights, and whether they carry
     *  sleep stages. Feeds the Sleep source picker. */
    data class SleepApp(val pkg: String, val nights: Int, val staged: Int)

    /**
     * The apps that wrote sleep sessions to Health Connect in the last [days] days, most nights first.
     * Null when Health Connect is unavailable or sleep read access is not granted.
     */
    suspend fun sleepApps(context: Context, days: Long = 30): List<SleepApp>? {
        return try {
            val client = HealthConnectImporter.client(context)
            val end = Instant.now()
            val start = end.minus(days, ChronoUnit.DAYS)
            val counts = HashMap<String, IntArray>()
            var token: String? = null
            do {
                val resp = client.readRecords(
                    ReadRecordsRequest(
                        recordType = SleepSessionRecord::class,
                        timeRangeFilter = TimeRangeFilter.between(start, end),
                        pageToken = token,
                    )
                )
                for (r in resp.records) {
                    val p = r.metadata.dataOrigin.packageName
                    if (p == context.packageName) continue
                    val c = counts.getOrPut(p) { IntArray(2) }
                    c[0]++
                    if (r.stages.any { it.stage in STAGED }) c[1]++
                }
                token = resp.pageToken
            } while (token != null)
            counts.map { (p, c) -> SleepApp(p, c[0], c[1]) }.sortedByDescending { it.nights }
        } catch (e: Exception) {
            if (e is kotlin.coroutines.cancellation.CancellationException) throw e
            null
        }
    }

    private val STAGED = setOf(
        SleepSessionRecord.STAGE_TYPE_LIGHT,
        SleepSessionRecord.STAGE_TYPE_DEEP,
        SleepSessionRecord.STAGE_TYPE_REM,
    )
}
