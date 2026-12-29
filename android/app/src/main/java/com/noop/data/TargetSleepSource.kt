package com.noop.data

import android.content.Context
import com.noop.analytics.AnalyticsEngine
import com.noop.ui.NoopPrefs
import org.json.JSONArray
import org.json.JSONObject
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Fork: Target's "Sleep source" setting (FORK.md, "Oura for sleep").
 *
 * By default the strap scores sleep, exactly as upstream does. A user can instead pick an app that
 * writes sleep to Health Connect (the Oura app, `com.ouraring.oura`). Then the Health Connect import
 * stores that app's MAIN night per wake day under its own source id, [DEVICE_ID], never under the strap's
 * ids, and the read side lets those rows win the sleep figures:
 *
 *  - Daily rows: [withSleepSource] puts [DEVICE_ID] FIRST in the imported bucket of the daily merges, so
 *    `WhoopRepository.coalesceDay` takes the whole sleep group (total, efficiency, stages) from it while
 *    every other column (Recovery, Strain, steps…) still comes from the strap. Today's Sleep ring, the
 *    Sleep tab and Trends then score that night with Target's own Rest formula.
 *  - The `sleep_performance` resolver: [withSleepCandidate] puts [DEVICE_ID] first, and the resolver derives
 *    the Rest score from the row's stage figures (`WhoopRepository.dailyColumn`).
 *  - Sleep sessions: [overlaySessions] swaps the strap's night for the app's night on the Sleep tab and
 *    keeps the strap's naps.
 *
 * Recovery is left alone on purpose: it keeps using the strap's overnight HRV and resting HR.
 *
 * Rows under [DEVICE_ID] exist only while a sleep app is chosen. Switching back to the strap deletes them
 * ([clearStored]); Health Connect still holds the data, so choosing the app again re-imports it. That is
 * why the read side can include [DEVICE_ID] unconditionally: with the strap chosen it holds nothing.
 */
object TargetSleepSource {

    /** Source id for the chosen app's nights. Not a strap id, so no strap path reads or writes it. */
    const val DEVICE_ID = "sleep-hc"

    /** The Oura app's package, as Health Connect reports it in a record's data origin. */
    const val OURA_PACKAGE = "com.ouraring.oura"

    private const val PREF = "target.sleepSource"

    /** The package whose Health Connect sleep is the sleep source, or null for the strap (default). */
    fun sourcePackage(context: Context): String? =
        NoopPrefs.of(context).getString(PREF, null)?.takeIf { it.isNotBlank() }

    fun setSourcePackage(context: Context, pkg: String?) {
        NoopPrefs.of(context).edit().putString(PREF, pkg ?: "").apply()
    }

    /** A readable name for a sleep app's package. */
    fun appLabel(pkg: String): String = when (pkg) {
        OURA_PACKAGE -> "Oura"
        "com.google.android.apps.fitness" -> "Google Fit"
        "com.fitbit.FitbitMobile" -> "Fitbit"
        "com.sec.android.app.shealth" -> "Samsung Health"
        "com.google.android.apps.healthdata" -> "Health Connect"
        else -> pkg
    }

    // MARK: - read side

    /** The imported source ids with [DEVICE_ID] first, so its sleep group wins the per-column coalesce. */
    fun withSleepSource(importedIds: List<String>): List<String> =
        if (!TargetPriority.sleepAppFirst) importedIds.filter { it != DEVICE_ID } // WHOOP first: see withSleepFallback
        else if (DEVICE_ID in importedIds) importedIds else listOf(DEVICE_ID) + importedIds

    /** With the strap first ([TargetPriority]), the app's nights go LAST in the computed bucket, so the
     *  per-column coalesce only takes their sleep group on a day the strap has no night for. */
    fun withSleepFallback(computedIds: List<String>): List<String> =
        if (TargetPriority.sleepAppFirst || DEVICE_ID in computedIds) computedIds else computedIds + DEVICE_ID

    /** The resolver's candidates with [DEVICE_ID] first, but only for the strap's own series. */
    fun withSleepCandidate(
        candidates: List<WhoopRepository.MetricSourceCandidate>,
        preferredSource: String,
        strapDeviceId: String,
    ): List<WhoopRepository.MetricSourceCandidate> {
        if (preferredSource != "my-whoop" && preferredSource != strapDeviceId) return candidates
        if (candidates.isEmpty()) return candidates
        val key = candidates.first().key
        val app = WhoopRepository.MetricSourceCandidate(DEVICE_ID, key)
        val rest = candidates.filter { it.source != DEVICE_ID }
        return if (TargetPriority.sleepAppFirst) listOf(app) + rest else rest + app
    }

    /**
     * The Sleep tab's session list with each sleep-app night in place of the strap's: any session that
     * overlaps an app night is dropped (the strap's version of that night), every other session (naps,
     * nights the app missed) stays. Unsorted; callers sort as they already did.
     */
    fun overlaySessions(merged: List<SleepSession>, appNights: List<SleepSession>): List<SleepSession> {
        if (appNights.isEmpty()) return merged
        if (!TargetPriority.sleepAppFirst) {
            // Strap first: an app night only shows where the strap has no session overlapping it.
            val strap = merged.filter { it.deviceId != DEVICE_ID }
            return strap + appNights.filter { n -> strap.none { s -> overlaps(s, n) } }
        }
        val kept = merged.filter { s ->
            s.deviceId != DEVICE_ID && appNights.none { n -> overlaps(s, n) }
        }
        return kept + appNights
    }

    private fun overlaps(a: SleepSession, b: SleepSession): Boolean =
        a.effectiveStartTs < b.endTs && b.effectiveStartTs < a.endTs

    // MARK: - import side

    /** One Health Connect sleep session from the chosen app, already keyed to its local wake day. Minutes
     *  per stage; [sleepingMin] is the generic "asleep" stage that carries no sub-stage. */
    data class Night(
        val day: String,
        val startTs: Long,
        val endTs: Long,
        val lightMin: Double = 0.0,
        val deepMin: Double = 0.0,
        val remMin: Double = 0.0,
        val awakeMin: Double = 0.0,
        val sleepingMin: Double = 0.0,
    ) {
        val spanMin: Double get() = (endTs - startTs) / 60.0
        val asleepMin: Double get() = lightMin + deepMin + remMin + sleepingMin
        val hasStages: Boolean get() = asleepMin > 0.0
    }

    /** The main night per wake day: the longest session. Naps that day are left to the strap. */
    fun mainNights(nights: List<Night>): List<Night> =
        nights.filter { it.endTs > it.startTs }
            .groupBy { it.day }
            .map { (_, list) -> list.maxByOrNull { it.endTs - it.startTs }!! }
            .sortedBy { it.startTs }

    /** Efficiency (0..1) = asleep / in bed; null without stages, so a stage-less night stays "bare" and
     *  never outranks a night the strap actually scored (`WhoopRepository.bareSleepAggregate`). */
    fun efficiency(n: Night): Double? =
        if (!n.hasStages || n.spanMin <= 0.0) null else (n.asleepMin / n.spanMin).coerceIn(0.0, 1.0)

    /** The `[{stage,min},...]` stagesJSON shape the other importers use; null without sub-stages. */
    fun stagesJson(n: Night): String? {
        val arr = JSONArray()
        fun seg(stage: String, min: Double) {
            if (min > 0.0) arr.put(JSONObject().put("stage", stage).put("min", round1(min)))
        }
        seg("light", n.lightMin); seg("deep", n.deepMin); seg("rem", n.remMin); seg("awake", n.awakeMin)
        return if (arr.length() == 0) null else arr.toString()
    }

    fun sessionRow(n: Night): SleepSession = SleepSession(
        deviceId = DEVICE_ID,
        startTs = n.startTs,
        endTs = n.endTs,
        efficiency = efficiency(n)?.let(::round3),
        stagesJSON = stagesJson(n),
    )

    /** The night's sleep group only; every other column stays null so the strap fills it. */
    fun dailyRow(n: Night): DailyMetric = DailyMetric(
        deviceId = DEVICE_ID,
        day = n.day,
        totalSleepMin = round1(if (n.hasStages) n.asleepMin else n.spanMin),
        efficiency = efficiency(n)?.let(::round3),
        deepMin = if (n.hasStages) round1(n.deepMin) else null,
        remMin = if (n.hasStages) round1(n.remMin) else null,
        lightMin = if (n.hasStages) round1(n.lightMin + n.sleepingMin) else null,
    )

    /** Replace every stored row under [DEVICE_ID] with [nights]' main nights. */
    suspend fun replaceStored(repo: WhoopRepository, nights: List<Night>): Unit = storeLock.withLock {
        clearStored(repo)
        val main = mainNights(nights)
        if (main.isEmpty()) return@withLock
        repo.upsertDevice(DEVICE_ID, name = "Sleep (Health Connect)")
        repo.upsertSleepSessions(main.map(::sessionRow))
        repo.upsertDailyMetrics(main.map(::dailyRow))
    }

    private val storeLock = Mutex()

    /**
     * Add or update just the days in [nights] (a read of the last few days), leaving older nights alone.
     * A night already stored as it is now is not written again. True when anything was stored.
     */
    suspend fun storeRecent(repo: WhoopRepository, nights: List<Night>): Boolean = storeLock.withLock {
        var changed = false
        for (n in mainNights(nights)) {
            val row = sessionRow(n)
            val old = repo.sleepSessionsForDevice(DEVICE_ID, n.startTs - 2 * 86_400L, n.endTs + 86_400L)
                .filter { localDay(it.endTs) == n.day || overlaps(it, row) }
            if (old.size == 1 && sameNight(old[0], row)) continue
            old.forEach { repo.deleteSleepSessionRowOnly(it) }
            if (!changed) repo.upsertDevice(DEVICE_ID, name = "Sleep (Health Connect)")
            repo.upsertSleepSessions(listOf(row))
            repo.upsertDailyMetrics(listOf(dailyRow(n)))
            changed = true
        }
        changed
    }

    internal fun sameNight(a: SleepSession, b: SleepSession): Boolean =
        a.startTs == b.startTs && a.endTs == b.endTs && a.efficiency == b.efficiency && a.stagesJSON == b.stagesJSON

    /** Remove every row stored under [DEVICE_ID] (switching the sleep source back to the strap). */
    suspend fun clearStored(repo: WhoopRepository) {
        val now = System.currentTimeMillis() / 1000L
        repo.sleepSessionsForDevice(DEVICE_ID, 0L, now + 2 * 86_400L)
            .forEach { repo.deleteSleepSessionRowOnly(it) }
        repo.deleteComputedDailyInRange(DEVICE_ID, "0000-00-00", "9999-99-99")
    }

    /** How many nights are stored under [DEVICE_ID], and the newest one's wake day. */
    suspend fun storedSummary(repo: WhoopRepository): Pair<Int, String?> {
        val rows = repo.days(DEVICE_ID)
        return rows.size to rows.maxOfOrNull { it.day }
    }

    /** Local wake day of an epoch-seconds instant, keyed like the engine and `mergeSleep`. */
    fun localDay(ts: Long): String {
        val offsetSec = (java.util.TimeZone.getDefault().getOffset(ts * 1000) / 1000).toLong()
        return AnalyticsEngine.dayString(ts, offsetSec)
    }

    private fun round1(v: Double) = Math.round(v * 10.0) / 10.0
    private fun round3(v: Double) = Math.round(v * 1000.0) / 1000.0
}
