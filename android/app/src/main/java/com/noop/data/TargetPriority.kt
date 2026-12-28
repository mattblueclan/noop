package com.noop.data

import android.content.Context
import com.noop.ui.NoopPrefs

/**
 * Fork-only (Target): which source comes first for each metric (FORK.md, "Source priority").
 *
 * There are two sources: the WHOOP strap, and ONE app that writes Health Connect (the "second source",
 * usually Oura; the package is [TargetSleepSource.sourcePackage]). For each metric the user picks which
 * is primary. A day uses the primary's value when it has one and falls back to the other when it does
 * not. Two sources are never averaged or added.
 *
 * Where each metric is applied:
 *  - Sleep: the daily merges and the sleep resolver ([TargetSleepSource]). App first puts the app's night
 *    ahead of the strap's; WHOOP first puts it behind, so it only fills a day the strap has no night for.
 *  - HRV, resting HR, steps: Today's Key Metrics tiles, from the strap's day row and the app's own
 *    figures ([TargetHcBySource]). Recovery itself is unchanged: it is computed from the strap's night.
 *  - Workouts: Today's workout list (both sources' sessions; the primary's copy wins when both recorded one).
 */
object TargetPriority {

    enum class Metric(val key: String, val label: String) {
        SLEEP("sleep", "Sleep"),
        HRV("hrv", "HRV"),
        RESTING_HR("restingHr", "Resting HR"),
        STEPS("steps", "Steps"),
        WORKOUTS("workouts", "Workouts"),
    }

    enum class Source { WHOOP, APP }

    private fun prefKey(m: Metric) = "target.priority.${m.key}"

    /** The primary source for [m]. Sleep defaults to the app when one was already the sleep source
     *  (how the older "Sleep source" setting worked); everything else defaults to the strap. */
    fun primary(context: Context, m: Metric): Source {
        val stored = NoopPrefs.of(context).getString(prefKey(m), null)
        return when (stored) {
            "app" -> Source.APP
            "whoop" -> Source.WHOOP
            else -> if (m == Metric.SLEEP && TargetSleepSource.sourcePackage(context) != null) Source.APP else Source.WHOOP
        }
    }

    fun setPrimary(context: Context, m: Metric, s: Source) {
        NoopPrefs.of(context).edit().putString(prefKey(m), if (s == Source.APP) "app" else "whoop").apply()
        if (m == Metric.SLEEP) refresh(context)
    }

    /** True when the app's night beats the strap's. Read by the repository, which has no Context, so
     *  it is cached here: set at app start ([init]) and whenever the setting changes. */
    @Volatile var sleepAppFirst: Boolean = false
        internal set

    fun init(context: Context) = refresh(context)

    fun refresh(context: Context) {
        sleepAppFirst = TargetSleepSource.sourcePackage(context) != null && primary(context, Metric.SLEEP) == Source.APP
    }

    /** A day's value and who supplied it. [fallback] is true when the primary had nothing. */
    data class Picked(val value: Double, val source: Source, val fallback: Boolean)

    /** The primary's value, else the other's; null when neither has one. Zero and below count as none. */
    fun pick(primary: Source, whoop: Double?, app: Double?): Picked? {
        val w = whoop?.takeIf { it > 0 }
        val a = app?.takeIf { it > 0 }
        return if (primary == Source.WHOOP) {
            w?.let { Picked(it, Source.WHOOP, false) } ?: a?.let { Picked(it, Source.APP, true) }
        } else {
            a?.let { Picked(it, Source.APP, false) } ?: w?.let { Picked(it, Source.WHOOP, true) }
        }
    }

    /**
     * A day's sessions from both sources: everything the primary recorded, plus the other's sessions that
     * don't mostly overlap one of those (the same workout recorded twice is listed once).
     */
    fun mergeSessions(primary: Source, whoop: List<WorkoutRow>, app: List<WorkoutRow>): List<WorkoutRow> {
        val (first, second) = if (primary == Source.WHOOP) whoop to app else app to whoop
        return first + second.filterNot { s ->
            first.any { p ->
                val overlap = minOf(p.endTs, s.endTs) - maxOf(p.startTs, s.startTs)
                overlap > 0 && overlap * 2 >= minOf(p.endTs - p.startTs, s.endTs - s.startTs)
            }
        }
    }
}
