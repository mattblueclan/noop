package com.noop.ui

import android.content.Context
import com.noop.analytics.DayCycleMode
import com.noop.data.TargetSleepSource
import com.noop.data.WhoopRepository

/** Today switch (2026-12-07): true stops Today carrying yesterday's Recovery and Sleep into today when
 *  today has none yet. The rings read "No Data" until today's own score exists. */
const val TARGET_NO_CARRY = true

/** Today switch (2026-12-07): true shows where each hero score and Key Metrics tile came from. */
const val TARGET_SOURCE_LABELS = true

/**
 * Fork-only (Target): where Today's numbers come from, and the rules that pick between the WHOOP and
 * Health Connect.
 *
 * Calories and Burned can come from both. Each day takes the HIGHER of the two, never the sum (Steps,
 * HRV and resting HR follow Source priority instead: TargetTiles.kt):
 * the WHOOP counts nothing while it is off the wrist, and a phone or scale app writing Health Connect
 * counts the same walk again, so adding them double-counts. The same max-per-source rule is what
 * upstream's Health Connect import already applies between apps (#589).
 */
object TargetSources {

    const val WHOOP = "WHOOP"
    const val HEALTH_CONNECT = "Health Connect"

    /** A day's value and the source that supplied it. */
    data class Sourced(val value: Double, val source: String)

    /** The larger of the strap's and Health Connect's figures, labelled; null when neither has one. */
    fun pick(strap: Double?, healthConnect: Double?): Sourced? {
        val s = strap?.takeIf { it > 0 }
        val h = healthConnect?.takeIf { it > 0 }
        return when {
            s == null && h == null -> strap?.let { Sourced(it, WHOOP) }
            h == null -> Sourced(s!!, WHOOP)
            s == null -> Sourced(h, HEALTH_CONNECT)
            h > s -> Sourced(h, HEALTH_CONNECT)
            else -> Sourced(s, WHOOP)
        }
    }

    /**
     * The day cycle Today and the day scoring use. With an app such as Oura chosen as the sleep source
     * the WHOOP may be off overnight, so its last detected bedtime no longer marks where a day starts:
     * a missed night stretched "today" back to the night before and Steps and Strain showed two days'
     * totals. Days then start at midnight. Wired into `NoopPrefs.dayCycleMode` (one `// fork` line).
     */
    fun dayCycleMode(context: Context, stored: DayCycleMode): DayCycleMode =
        if (TargetSleepSource.sourcePackage(context) != null) DayCycleMode.MIDNIGHT else stored

    /** A readable name for a stored row's source id. */
    fun label(sourceId: String?, context: Context? = null): String? = when {
        sourceId == null -> null
        sourceId == TargetSleepSource.DEVICE_ID ->
            context?.let { TargetSleepSource.sourcePackage(it) }?.let { TargetSleepSource.appLabel(it) } ?: "Health Connect sleep"
        sourceId == "health-connect" -> HEALTH_CONNECT
        sourceId == "apple-health" -> "Apple Health"
        sourceId.contains("import") -> "WHOOP import"
        sourceId.startsWith("my-whoop") || sourceId.startsWith("whoop") -> WHOOP
        else -> sourceId
    }

    /**
     * The line under each hero ring: where today's score came from, or why there is none. [sources] holds
     * the winning row's source id per score key ("recovery", "strain", "sleep_performance").
     */
    fun heroCaptions(
        context: Context,
        sources: Map<String, String>,
        recovery: Double?,
        strain: Double?,
        rest: Double?,
    ): Map<String, String> = mapOf(
        "recovery" to (if (recovery != null) label(sources["recovery"], context) ?: WHOOP else "No WHOOP night"),
        "strain" to (if (strain != null) label(sources["strain"], context) ?: WHOOP else "No WHOOP data"),
        "sleep_performance" to (if (rest != null) label(sources["sleep_performance"], context) ?: WHOOP else "No night yet"),
    )

    /** Per-day Calories (resting + active) and Burned (active only), each the larger of strap and Health Connect. */
    data class Energy(val total: Map<String, Sourced>, val active: Map<String, Sourced>)

    suspend fun energy(repo: WhoopRepository, strapId: String?): Energy {
        val strapTotal = repo.resolvedSeries("active_kcal", "my-whoop", "0000-00-00", "9999-99-99",
            strapDeviceId = strapId ?: "my-whoop").points.associate { it.day to it.value }
        val hcTotal = HashMap<String, Double>()
        val hcActive = HashMap<String, Double>()
        for (r in repo.appleDaily("apple-health", "0000-01-01", "9999-12-31") +
            repo.appleDaily("health-connect", "0000-01-01", "9999-12-31")) {
            val active = r.activeKcal?.takeIf { it > 0 }
            val total = ((r.activeKcal ?: 0.0) + (r.basalKcal ?: 0.0)).takeIf { it > 0 }
            total?.let { t -> hcTotal[r.day] = maxOf(hcTotal[r.day] ?: 0.0, t) }
            active?.let { a -> hcActive[r.day] = maxOf(hcActive[r.day] ?: 0.0, a) }
        }
        val total = (strapTotal.keys + hcTotal.keys).mapNotNull { d -> pick(strapTotal[d], hcTotal[d])?.let { d to it } }.toMap()
        val active = hcActive.mapValues { Sourced(it.value, HEALTH_CONNECT) }
        return Energy(total, active)
    }
}
