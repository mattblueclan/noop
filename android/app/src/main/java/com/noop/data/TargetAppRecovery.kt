package com.noop.data

import android.content.Context
import com.noop.analytics.BaselineState
import com.noop.analytics.Baselines
import com.noop.analytics.RecoveryScorer
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Fork-only (Target): Recovery from the second app's night (Oura) on a day with no WHOOP night.
 *
 * Same formula as the strap's Recovery ([RecoveryScorer.recovery]), fed with the app's own figures:
 * its overnight HRV ([TargetHcBySource.Day.nightHrv], wake-day keyed) graded against a baseline built
 * ONLY from that app's earlier nights, its resting HR the same way when it shares one (Oura doesn't),
 * and the night's Sleep score. Each device is compared with its own normal because Oura and WHOOP
 * measure HRV differently (different windows across the night), so their raw milliseconds are not
 * interchangeable but "how far from your usual" is. Missing terms drop and the weights renormalize, as
 * for the strap. Needs [Baselines.minNightsSeed] earlier app nights before it scores.
 */
object TargetAppRecovery {

    data class Result(
        /** 0–100, or null when tonight has no app HRV or the app's baseline is still learning. */
        val recovery: Double?,
        /** Tonight's app HRV (ms), if any. */
        val hrv: Double?,
        /** Valid earlier app nights behind the HRV baseline. */
        val nights: Int,
    )

    private const val MAX_HISTORY_DAYS = 400L

    /**
     * Recovery for [day] from one app's per-day figures ([nightHrv] and [restingHr], day key → value),
     * with [restScore] the day's Sleep score (0–100) or null.
     */
    fun score(nightHrv: Map<String, Double>, restingHr: Map<String, Double>, day: String, restScore: Double?): Result {
        val hrvBase = baseline(nightHrv, day, Baselines.hrvCfg)
        val hrv = nightHrv[day]?.takeIf { it > 0 }
        if (hrv == null || hrvBase == null) return Result(null, hrv, hrvBase?.nValid ?: 0)
        val rhr = restingHr[day]?.takeIf { it > 0 }
        val rhrBase = if (rhr != null) baseline(restingHr, day, Baselines.restingHRCfg) else null
        val recovery = RecoveryScorer.recovery(
            hrv = hrv,
            rhr = rhr ?: 0.0, // unused when rhrBaseline is null (the term drops)
            resp = null,
            hrvBaseline = hrvBase,
            rhrBaseline = rhrBase,
            respBaseline = null,
            sleepPerf = restScore?.let { it / 100.0 },
        )
        return Result(recovery, hrv, hrvBase.nValid)
    }

    /** The baseline from every valid value strictly before [day] (a missing day is a skipped night), or null with none. */
    internal fun baseline(byDay: Map<String, Double>, day: String, cfg: com.noop.analytics.MetricCfg): BaselineState? {
        val end = runCatching { LocalDate.parse(day) }.getOrNull() ?: return null
        val earliest = end.minusDays(MAX_HISTORY_DAYS)
        val prior = byDay.mapNotNull { (k, v) ->
            val d = runCatching { LocalDate.parse(k) }.getOrNull() ?: return@mapNotNull null
            if (d < end && d >= earliest && v > 0) d to v else null
        }.toMap()
        val first = prior.keys.minOrNull() ?: return null
        val series = generateSequence(first) { it.plusDays(1) }.takeWhile { it < end }.map { prior[it] }.toList()
        return Baselines.foldHistory(series, cfg)
    }

    /**
     * [score] for [day] from the chosen second app (Source priority), or null when none is chosen.
     * The caller only asks on a day without a WHOOP Recovery, so a WHOOP night always wins.
     */
    suspend fun forDay(context: Context, day: String?, restScore: Double?): Result? {
        if (day == null) return null
        val pkg = TargetSleepSource.sourcePackage(context) ?: return null
        return withContext(Dispatchers.IO) {
            runCatching {
                val days = TargetHcBySource.load(context)
                val hrv = days.mapNotNull { (d, v) -> v.nightHrv[pkg]?.let { d to it } }.toMap()
                val rhr = days.mapNotNull { (d, v) -> v.restingHr[pkg]?.let { d to it } }.toMap()
                score(hrv, rhr, day, restScore)
            }.getOrNull()
        }
    }

    /** The Recovery ring's caption while the app's baseline is still learning ("Oura · learning 2/4"), else null. */
    fun learningCaption(context: Context, result: Result?, shownRecovery: Double?): String? {
        if (shownRecovery != null || result == null || result.hrv == null || result.recovery != null) return null
        val app = TargetSleepSource.sourcePackage(context)?.let { TargetSleepSource.appLabel(it) } ?: "App"
        return "$app · learning ${result.nights.coerceAtMost(Baselines.minNightsSeed)}/${Baselines.minNightsSeed}"
    }
}
