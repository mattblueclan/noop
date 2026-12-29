package com.noop.ui

import android.content.Context
import com.noop.analytics.DayCycleMode
import com.noop.data.TargetSleepSource
import com.noop.data.WhoopRepository

/** Today switch (2026-12-07): true stops Today carrying yesterday's Recovery and Sleep into today when
 *  today has none yet. The rings read "No Data" until today's own score exists. */
const val TARGET_NO_CARRY = true

/** Today switch (2026-12-09): true blanks Recovery (and the strap's HRV) on a day the WHOOP has no real
 *  overnight sleep, instead of scoring it from a daytime rest the strap took for sleep. */
const val TARGET_NEED_NIGHT = true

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

    /** The night window a real overnight sleep must cover part of: midnight to 06:00 on the wake day. */
    private const val NIGHT_END_HOUR = 6L
    /** How much of that window (seconds) a strap session must cover to count as a night. */
    private const val NIGHT_MIN_OVERLAP_S = 3_600L

    /**
     * True when the strap's sleep for [day] was all daytime: it has sessions near that day, and none covers
     * at least an hour between midnight and 06:00. False when it does, or when there are no sessions at all
     * (nothing to judge; a day from the WHOOP export keeps WHOOP's own score). [sessions] are (start, end)
     * epoch seconds; [midnight] is the day's local midnight. A night-shift sleeper would trip this; the
     * switch is [TARGET_NEED_NIGHT].
     */
    fun noOvernightSleep(sessions: List<Pair<Long, Long>>, midnight: Long): Boolean {
        if (sessions.isEmpty()) return false
        val nightEnd = midnight + NIGHT_END_HOUR * 3_600L
        return sessions.none { (s, e) -> minOf(e, nightEnd) - maxOf(s, midnight) >= NIGHT_MIN_OVERLAP_S }
    }

    /**
     * True when the second app (Oura) recorded a real night ending on [dayKey]: at least an hour asleep
     * between midnight and 06:00, the same test [noOvernightSleep] applies to the strap. Today hides its
     * "Needs the strap" card on such a day, since the night was tracked, just not by the strap.
     */
    suspend fun appNight(repo: WhoopRepository, dayKey: String?): Boolean {
        if (dayKey == null) return false
        val day = runCatching { java.time.LocalDate.parse(dayKey) }.getOrNull() ?: return false
        val midnight = day.atStartOfDay(java.time.ZoneId.systemDefault()).toEpochSecond()
        val sessions = runCatching { repo.sleepSessionsForDevice(TargetSleepSource.DEVICE_ID, midnight - 2 * 86_400L, midnight + 86_400L) }
            .getOrDefault(emptyList())
            .filter { it.endTs in (midnight - 6 * 3_600L) until (midnight + 86_400L) }
            .map { it.effectiveStartTs to it.endTs }
        return sessions.isNotEmpty() && !noOvernightSleep(sessions, midnight)
    }

    /** [noOvernightSleep] for [dayKey] from the strap's stored sessions (computed and exported). */
    suspend fun noOvernightSleep(repo: WhoopRepository, strapId: String?, dayKey: String?): Boolean {
        if (!TARGET_NEED_NIGHT || dayKey == null) return false
        val day = runCatching { java.time.LocalDate.parse(dayKey) }.getOrNull() ?: return false
        val zone = java.time.ZoneId.systemDefault()
        val midnight = day.atStartOfDay(zone).toEpochSecond()
        // Sessions that END on the wake day (from 18:00 the evening before, so a late bedtime counts too).
        val from = midnight - 6 * 3_600L
        val to = midnight + 86_400L
        val ids = buildList { strapId?.let { add("$it-noop"); add(it) }; add("my-whoop-noop"); add("my-whoop") }.distinct()
        val sessions = ids.flatMap { id -> runCatching { repo.sleepSessionsForDevice(id, from - 86_400L, to) }.getOrDefault(emptyList()) }
            .filter { it.endTs in from until to }
            .map { it.effectiveStartTs to it.endTs }
        return noOvernightSleep(sessions, midnight)
    }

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
        isToday: Boolean = false,
    ): Map<String, String> = mapOf(
        "recovery" to (if (recovery != null) label(sources["recovery"], context) ?: WHOOP else "No WHOOP night"),
        "strain" to (if (strain != null) label(sources["strain"], context) ?: WHOOP else "No WHOOP data"),
        "sleep_performance" to (if (rest != null) label(sources["sleep_performance"], context) ?: WHOOP else noNightCaption(sleepApp(context), isToday)),
    )

    /** The second app's name when it comes first for sleep, else null. */
    private fun sleepApp(context: Context): String? =
        if (!com.noop.data.TargetPriority.sleepAppFirst) null
        else TargetSleepSource.sourcePackage(context)?.let { TargetSleepSource.appLabel(it) }

    /** Under an empty Sleep ring: names the app the night should come from ([app]; null for the strap). */
    internal fun noNightCaption(app: String?, isToday: Boolean): String = when {
        app == null -> "No night yet"
        isToday -> "Waiting for $app"
        else -> "No $app night"
    }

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
