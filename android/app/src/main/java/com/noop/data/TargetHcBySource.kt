package com.noop.data

import android.content.Context
import org.json.JSONObject
import java.io.File

/**
 * Fork-only (Target): Health Connect figures kept PER APP, so a tile can say which app a number came from
 * and the source priority ([TargetPriority]) can ask for one app's value instead of a blend.
 *
 * Upstream's import keeps one figure per day: steps are the busiest app's total (#589), and resting HR and
 * HRV are averaged across every app that wrote one. This store keeps each app's own value beside it:
 *  - steps: the app's day total (summed within the app, as upstream does);
 *  - resting HR and HRV: the app's own day average (several readings from ONE app are averaged; two apps
 *    are never mixed).
 *
 * It lives in a small JSON file (`target_hc_sources.json`), not Room, so the fork adds no schema. The
 * Health Connect import re-reads its whole window each time, so each import replaces the stored days of
 * every metric it read; a metric whose read brought nothing back keeps what was stored. The live
 * steps top-up ([recordTodaySteps]) refreshes today's per-app steps between imports.
 */
object TargetHcBySource {

    private const val FILE = "target_hc_sources.json"
    private const val KEEP_DAYS = 400

    /** One day's per-app figures, keyed by the writing app's package. */
    data class Day(
        val steps: Map<String, Long> = emptyMap(),
        val restingHr: Map<String, Double> = emptyMap(),
        val hrv: Map<String, Double> = emptyMap(),
        /** Overnight HRV per app, keyed by WAKE day: readings from 18:00 count toward the next day ([nightKey]). */
        val nightHrv: Map<String, Double> = emptyMap(),
    )

    /** A value and the app (package) that supplied it. */
    data class AppValue(val value: Double, val pkg: String)

    /** Gathers per-app sums during one Health Connect import. */
    class Collector {
        private val steps = HashMap<String, HashMap<String, Long>>()
        private val rhr = HashMap<String, HashMap<String, DoubleArray>>()
        private val hrv = HashMap<String, HashMap<String, DoubleArray>>()
        private val nightHrv = HashMap<String, HashMap<String, DoubleArray>>()

        fun steps(day: String, pkg: String, count: Long) {
            val m = steps.getOrPut(day) { HashMap() }
            m[pkg] = (m[pkg] ?: 0L) + count
        }

        fun restingHr(day: String, pkg: String, bpm: Long) = add(rhr, day, pkg, bpm.toDouble())
        fun hrv(day: String, pkg: String, ms: Double) = add(hrv, day, pkg, ms)
        fun nightHrv(wakeDay: String, pkg: String, ms: Double) = add(nightHrv, wakeDay, pkg, ms)

        private fun add(into: HashMap<String, HashMap<String, DoubleArray>>, day: String, pkg: String, v: Double) {
            val a = into.getOrPut(day) { HashMap() }.getOrPut(pkg) { DoubleArray(2) }
            a[0] += v; a[1] += 1.0
        }

        /** The collected days, merged over [stored]: a metric with no records this import keeps its old values. */
        fun mergeInto(stored: Map<String, Day>): Map<String, Day> {
            fun avg(m: Map<String, Map<String, DoubleArray>>) =
                m.mapValues { (_, byApp) -> byApp.mapValues { (_, a) -> Math.round(a[0] / a[1] * 10.0) / 10.0 } }
            val newSteps = steps.mapValues { it.value.toMap() }
            val newRhr = avg(rhr)
            val newHrv = avg(hrv)
            val newNight = avg(nightHrv)
            val days = stored.keys + newSteps.keys + newRhr.keys + newHrv.keys + newNight.keys
            return days.associateWith { d ->
                val old = stored[d] ?: Day()
                Day(
                    steps = if (steps.isEmpty()) old.steps else newSteps[d].orEmpty(),
                    restingHr = if (rhr.isEmpty()) old.restingHr else newRhr[d].orEmpty(),
                    hrv = if (hrv.isEmpty()) old.hrv else newHrv[d].orEmpty(),
                    nightHrv = if (nightHrv.isEmpty()) old.nightHrv else newNight[d].orEmpty(),
                )
            }.filterValues { it.steps.isNotEmpty() || it.restingHr.isNotEmpty() || it.hrv.isNotEmpty() || it.nightHrv.isNotEmpty() }
        }

        fun save(context: Context) {
            if (steps.isEmpty() && rhr.isEmpty() && hrv.isEmpty() && nightHrv.isEmpty()) return
            runCatching { synchronized(TargetHcBySource) { write(context, mergeInto(load(context))) } }
        }

        /**
         * Store a read of only the last few days of ONE app ([com.noop.ingest.TargetSleepSync]): each collected
         * day's figure for that app replaces the stored one, and every other day and app keeps its own.
         * True when something changed.
         */
        fun saveRecent(context: Context): Boolean = runCatching {
            synchronized(TargetHcBySource) {
                val stored = load(context)
                val merged = overlay(stored)
                (merged != stored).also { if (it) write(context, merged) }
            }
        }.getOrDefault(false)

        internal fun overlay(stored: Map<String, Day>): Map<String, Day> {
            val fresh = mergeInto(emptyMap())
            return stored + fresh.mapValues { (d, n) ->
                val old = stored[d] ?: Day()
                Day(old.steps + n.steps, old.restingHr + n.restingHr, old.hrv + n.hrv, old.nightHrv + n.nightHrv)
            }
        }
    }

    /**
     * The wake day a reading belongs to: local time from 18:00 counts toward the next day, so a night's
     * readings either side of midnight land on one key (the day the sleeper wakes up).
     */
    fun nightKey(instant: java.time.Instant, offset: java.time.ZoneOffset?, zone: java.time.ZoneId): String {
        val local = if (offset != null) instant.atOffset(offset).toLocalDateTime() else instant.atZone(zone).toLocalDateTime()
        val date = local.toLocalDate()
        return (if (local.hour >= 18) date.plusDays(1) else date).toString()
    }

    // MARK: - picking

    /** [pkg]'s value in [byApp] when given, otherwise the largest app's (the same rule as upstream's steps). */
    fun appValue(byApp: Map<String, Number>, pkg: String?): AppValue? {
        if (pkg != null) return byApp[pkg]?.toDouble()?.takeIf { it > 0 }?.let { AppValue(it, pkg) }
        return byApp.entries.filter { it.value.toDouble() > 0 }
            .maxWithOrNull(compareBy<Map.Entry<String, Number>> { it.value.toDouble() }.thenBy { it.key })
            ?.let { AppValue(it.value.toDouble(), it.key) }
    }

    // MARK: - storage

    @Volatile private var cache: Map<String, Day>? = null

    fun load(context: Context): Map<String, Day> {
        cache?.let { return it }
        val f = File(context.filesDir, FILE)
        val parsed = if (f.exists()) runCatching { decode(f.readText()) }.getOrDefault(emptyMap()) else emptyMap()
        cache = parsed
        return parsed
    }

    /** Today's per-app steps from the live top-up, so the tile follows the count between imports. */
    fun recordTodaySteps(context: Context, day: String, bySource: Map<String, Long>) {
        if (bySource.isEmpty()) return
        runCatching { synchronized(this) {
            val all = load(context).toMutableMap()
            val old = all[day] ?: Day()
            // Never lower a stored app's count from a partial read.
            val merged = old.steps.toMutableMap()
            for ((pkg, n) in bySource) merged[pkg] = maxOf(merged[pkg] ?: 0L, n)
            all[day] = old.copy(steps = merged)
            write(context, all)
        } }
    }

    private fun write(context: Context, days: Map<String, Day>) {
        val kept = days.keys.sortedDescending().take(KEEP_DAYS).associateWith { days.getValue(it) }
        File(context.filesDir, FILE).writeText(encode(kept))
        cache = kept
    }

    internal fun encode(days: Map<String, Day>): String {
        val root = JSONObject()
        for ((d, v) in days) {
            root.put(d, JSONObject()
                .put("steps", JSONObject(v.steps as Map<*, *>))
                .put("rhr", JSONObject(v.restingHr as Map<*, *>))
                .put("hrv", JSONObject(v.hrv as Map<*, *>))
                .put("nhrv", JSONObject(v.nightHrv as Map<*, *>)))
        }
        return root.toString()
    }

    internal fun decode(text: String): Map<String, Day> {
        val root = JSONObject(text)
        val out = HashMap<String, Day>()
        for (d in root.keys()) {
            val o = root.getJSONObject(d)
            fun longs(k: String): Map<String, Long> = o.optJSONObject(k)?.let { j -> j.keys().asSequence().associateWith { j.getLong(it) } }.orEmpty()
            fun doubles(k: String): Map<String, Double> = o.optJSONObject(k)?.let { j -> j.keys().asSequence().associateWith { j.getDouble(it) } }.orEmpty()
            out[d] = Day(longs("steps"), doubles("rhr"), doubles("hrv"), doubles("nhrv"))
        }
        return out
    }
}
