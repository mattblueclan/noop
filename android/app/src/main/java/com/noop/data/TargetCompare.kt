package com.noop.data

/**
 * Fork-only (Target): WHOOP vs the second app (Oura) for nights both recorded, for the comparison view in
 * Source priority. Pure, so it is tested without a database.
 *
 * A night counts when the strap's day row (computed by Target, or from the WHOOP export) and the app's
 * [TargetSleepSource.DEVICE_ID] row both carry a sleep total for the same wake day. Times come from each
 * side's longest session ending that day (the strap's one overlapping the app's night). A day whose strap
 * sessions all miss the app's night is left out. HRV and resting HR are the strap row's against the app's own
 * figures ([TargetHcBySource]), each only when both sides have one.
 */
object TargetCompare {

    /** One side of a night. Minutes, percent (0–100) and epoch seconds; null where the source has none. */
    data class Side(
        val sleepMin: Double?,
        val deepMin: Double?,
        val remMin: Double?,
        val lightMin: Double?,
        val efficiencyPct: Double?,
        val bedTs: Long?,
        val wakeTs: Long?,
        val hrv: Double?,
        val restingHr: Double?,
    )

    data class Night(val day: String, val whoop: Side, val app: Side)

    /** Average of each field over [nights], counting only nights where BOTH sides have it. */
    data class Summary(val nights: Int, val whoop: Map<String, Double>, val app: Map<String, Double>)

    val FIELDS = listOf("sleepMin", "deepMin", "remMin", "lightMin", "efficiencyPct", "hrv", "restingHr")

    fun field(s: Side, f: String): Double? = when (f) {
        "sleepMin" -> s.sleepMin
        "deepMin" -> s.deepMin
        "remMin" -> s.remMin
        "lightMin" -> s.lightMin
        "efficiencyPct" -> s.efficiencyPct
        "hrv" -> s.hrv
        "restingHr" -> s.restingHr
        else -> null
    }

    /**
     * Pairs the nights. [strapRows] may hold several strap ids for one day; earlier rows win (pass the
     * computed id before the export's). [strapSessions] / [appSessions] give bed and wake times.
     */
    fun nights(
        strapRows: List<DailyMetric>,
        appRows: List<DailyMetric>,
        strapSessions: List<SleepSession>,
        appSessions: List<SleepSession>,
        appHrv: Map<String, Double>,
        appRestingHr: Map<String, Double>,
        dayOf: (Long) -> String,
    ): List<Night> {
        val strapByDay = LinkedHashMap<String, DailyMetric>()
        for (r in strapRows) if (r.totalSleepMin != null && r.totalSleepMin > 0 && r.day !in strapByDay) strapByDay[r.day] = r
        val appSess = appSessions.groupBy { dayOf(it.endTs) }.mapValues { (_, l) -> l.maxByOrNull { it.endTs - it.effectiveStartTs }!! }
        // The strap's session that overlaps the app's night most, so a nap is not shown as the night; the
        // longest of the day when none overlaps.
        val strapSess = strapSessions.groupBy { dayOf(it.endTs) }.mapValues { (day, l) ->
            val night = appSess[day]
            val overlapping = if (night == null) emptyList() else l.filter { overlap(it, night) > 0 }
            if (overlapping.isNotEmpty()) overlapping.maxByOrNull { overlap(it, night!!) }!!
            else l.maxByOrNull { it.endTs - it.effectiveStartTs }!!
        }
        // A day where the strap's sleep sessions all miss the app's night (the strap was off overnight and
        // scored a daytime rest instead) is not a night both recorded.
        val strapDays = strapSessions.groupBy { dayOf(it.endTs) }
        fun bothWorn(day: String): Boolean {
            val night = appSess[day] ?: return true
            val sessions = strapDays[day] ?: return true
            return sessions.any { overlap(it, night) > 0 }
        }
        return appRows.filter { it.totalSleepMin != null && it.totalSleepMin > 0 && it.day in strapByDay && bothWorn(it.day) }
            .sortedByDescending { it.day }
            .map { a ->
                val w = strapByDay.getValue(a.day)
                Night(
                    day = a.day,
                    whoop = side(w, strapSess[a.day], w.avgHrv, w.restingHr?.toDouble()),
                    app = side(a, appSess[a.day], appHrv[a.day], appRestingHr[a.day]),
                )
            }
    }

    private fun overlap(a: SleepSession, b: SleepSession): Long =
        minOf(a.endTs, b.endTs) - maxOf(a.effectiveStartTs, b.effectiveStartTs)

    private fun side(r: DailyMetric, s: SleepSession?, hrv: Double?, rhr: Double?) = Side(
        sleepMin = r.totalSleepMin,
        deepMin = r.deepMin,
        remMin = r.remMin,
        lightMin = r.lightMin,
        efficiencyPct = r.efficiency?.let { if (it <= 1.0) it * 100.0 else it },
        bedTs = s?.effectiveStartTs,
        wakeTs = s?.endTs,
        hrv = hrv?.takeIf { it > 0 },
        restingHr = rhr?.takeIf { it > 0 },
    )

    fun summary(nights: List<Night>): Summary {
        val w = HashMap<String, Double>()
        val a = HashMap<String, Double>()
        for (f in FIELDS) {
            val both = nights.mapNotNull { n -> field(n.whoop, f)?.let { x -> field(n.app, f)?.let { y -> x to y } } }
            if (both.isEmpty()) continue
            w[f] = both.map { it.first }.average()
            a[f] = both.map { it.second }.average()
        }
        return Summary(nights.size, w, a)
    }
}
