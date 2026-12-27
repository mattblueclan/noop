package com.noop.data

import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Target (fork): the smart Start lists on Today. Ranks what you are most likely to do NOW from your own
 * history: how often and how recently you did it, the day of the week, the time of day and, when location
 * is switched on, where you are. Routines also follow their rotation: one done yesterday that you usually
 * repeat weekly drops, one that is due rises, and one whose muscles you worked in the last two days (three
 * on a low-Recovery day) sinks.
 *
 * Pure and on-device: the caller passes the history, the time and the place. Every factor is a ratio
 * smoothed toward 1, so a sport with two sessions can't swing the list on a coincidence.
 */
object TargetSmartPick {

    /** One past session: what, when (epoch seconds), and where, when that was recorded. */
    data class Event(val name: String, val ts: Long, val lat: Double? = null, val lon: Double? = null, val durSec: Long? = null)

    data class Place(val lat: Double, val lon: Double)

    data class Pick(val name: String, val score: Double, val reason: String?)

    /** One routine as the ranker sees it: its id, its sessions and the muscle groups it trains. */
    data class Routine(val id: String, val sessions: List<Event>, val muscles: Set<String>)

    /** Two sessions within this distance count as the same place (a court, a gym). */
    const val NEAR_M = 250.0
    private const val YEAR_S = 365L * 86_400L

    enum class TimeOfDay(val label: String) { MORNING("mornings"), AFTERNOON("afternoons"), EVENING("evenings") }

    fun timeOfDay(hour: Int): TimeOfDay = when (hour) {
        in 4..10 -> TimeOfDay.MORNING
        in 11..16 -> TimeOfDay.AFTERNOON
        else -> TimeOfDay.EVENING
    }

    fun distanceM(a: Place, lat: Double, lon: Double): Double {
        val r = 6_371_000.0
        val dLat = (lat - a.lat) * PI / 180
        val dLon = (lon - a.lon) * PI / 180
        val h = sin(dLat / 2).let { it * it } +
            cos(a.lat * PI / 180) * cos(lat * PI / 180) * sin(dLon / 2).let { it * it }
        return 2 * r * asin(sqrt(h.coerceIn(0.0, 1.0)))
    }

    /** How the shared context factors (weekday, time of day, place) score one group of sessions. */
    internal class Context(evs: List<Event>, now: ZonedDateTime, here: Place?) {
        private val zone = now.zone
        private fun local(ts: Long) = Instant.ofEpochSecond(ts).atZone(zone)
        val n = evs.size
        val dowCount = evs.count { local(it.ts).dayOfWeek == now.dayOfWeek }
        val todCount = evs.count { timeOfDay(local(it.ts).hour) == timeOfDay(now.hour) }
        /** Laplace-smoothed share of sessions on today's weekday, relative to an even 1-in-7. */
        val dow = (dowCount + 1.0) / (n + 7.0) * 7.0
        val tod = (todCount + 1.0) / (n + 3.0) * 3.0
        private val located = evs.filter { it.lat != null && it.lon != null }
        val near = if (here == null) 0 else located.count { distanceM(here, it.lat!!, it.lon!!) <= NEAR_M }
        /** Strong lift where you usually do it; a mild drop when it has places and none is here. */
        val place = when {
            here == null || located.isEmpty() -> 1.0
            near > 0 -> 1.0 + 3.0 * near / located.size
            else -> 0.6
        }
        val weekday: DayOfWeek = now.dayOfWeek
        val bucket = timeOfDay(now.hour)
    }

    private fun contextReason(c: Context): String? = when {
        c.near >= 1 && c.place > 1.0 -> "Usually here"
        c.dowCount >= 2 && c.dow >= 1.6 -> "Usually ${c.weekday.getDisplayName(TextStyle.FULL, Locale.ENGLISH)}s"
        c.todCount >= 3 && c.tod >= 1.4 -> "Usually ${c.bucket.label}"
        else -> null
    }

    /**
     * Activities, most likely first. [events] is your history (any age; the last year counts, recent weeks
     * most). Something you already did in the last 10 hours drops, since a second round is less likely.
     */
    fun rankActivities(events: List<Event>, now: ZonedDateTime, here: Place? = null): List<Pick> {
        val nowS = now.toEpochSecond()
        return events.filter { it.ts in (nowS - YEAR_S)..nowS }.groupBy { it.name }.map { (name, evs) ->
            val base = evs.sumOf { exp(-(nowS - it.ts) / 86_400.0 / 60.0) }
            val c = Context(evs, now, here)
            val justDone = if (evs.any { nowS - it.ts < 10 * 3_600L }) 0.4 else 1.0
            Pick(name, base * c.dow * c.tod * c.place * justDone, contextReason(c))
        }.sortedByDescending { it.score }
    }

    /**
     * What a past bout of heart rate most likely was (the "Looks like a workout" card): the same ranking as
     * [rankActivities] but judged at the bout's own [start] (weekday, time of day) rather than now, with a
     * light pull toward sports whose usual length is close to [durationSec]. [here] only when the bout just
     * ended, since that is the only time the phone's place says where it happened. Only sessions that
     * started before the bout count.
     */
    fun rankForBout(events: List<Event>, start: ZonedDateTime, durationSec: Long, here: Place? = null): List<Pick> {
        val startS = start.toEpochSecond()
        val prior = events.filter { it.ts < startS - 600L }
        return rankActivities(prior, start, here).map { p ->
            val lengths = prior.filter { it.name == p.name }.mapNotNull { it.durSec?.takeIf { d -> d > 0 } }.sorted()
            val factor = if (lengths.isEmpty() || durationSec <= 0) 1.0 else {
                val typical = lengths[lengths.size / 2].toDouble()
                0.5 + 0.5 * exp(-kotlin.math.abs(kotlin.math.ln(durationSec / typical)))
            }
            p.copy(score = p.score * factor)
        }.sortedByDescending { it.score }
    }

    /** The usual number of days between a routine's sessions (median of the last gaps), or null with fewer than 2. */
    fun usualGapDays(sessionTs: List<Long>): Double? {
        val ts = sessionTs.sorted()
        if (ts.size < 2) return null
        val gaps = ts.zipWithNext { a, b -> (b - a) / 86_400.0 }.filter { it >= 0.5 }.takeLast(8).sorted()
        if (gaps.isEmpty()) return null
        return if (gaps.size % 2 == 1) gaps[gaps.size / 2] else (gaps[gaps.size / 2 - 1] + gaps[gaps.size / 2]) / 2
    }

    /**
     * How much a routine's rotation favours it today: low right after a session, about 1 once the usual
     * gap has passed, a little higher when overdue, and back to neutral once long abandoned.
     */
    fun dueFactor(daysSince: Double, gapDays: Double): Double {
        val f = daysSince / gapDays
        return when {
            f > 3.0 -> 0.7
            else -> 0.1 + f.coerceAtMost(1.5)
        }
    }

    /**
     * Routines, most likely first. [lastWorked] maps a muscle group to when (epoch seconds) it was last
     * trained in any session; [lowRecovery] stretches the muscle rest window from 48 to 72 hours.
     */
    fun rankRoutines(
        routines: List<Routine>,
        lastWorked: Map<String, Long>,
        now: ZonedDateTime,
        here: Place? = null,
        lowRecovery: Boolean = false,
    ): List<Pick> {
        val nowS = now.toEpochSecond()
        val restS = (if (lowRecovery) 72 else 48) * 3_600L
        val tired = lastWorked.filterValues { nowS - it in 0 until restS }.keys
        return routines.map { r ->
            val evs = r.sessions.filter { it.ts in (nowS - YEAR_S)..nowS }
            if (evs.isEmpty()) return@map Pick(r.id, 0.05, null)
            val c = Context(evs, now, here)
            val freq = 0.5 + evs.sumOf { exp(-(nowS - it.ts) / 86_400.0 / 90.0) }
            val gap = usualGapDays(evs.map { it.ts }) ?: 7.0
            val since = (nowS - evs.maxOf { it.ts }) / 86_400.0
            val due = dueFactor(since, gap)
            val overlap = if (r.muscles.isEmpty()) 0.0 else r.muscles.count { it in tired }.toDouble() / r.muscles.size
            val muscle = 1.0 - 0.7 * overlap
            val reason = contextReason(c) ?: when {
                evs.size >= 3 && since / gap in 0.9..3.0 -> if (since / gap > 1.5) "Overdue" else "Due (every ~${gap.toInt().coerceAtLeast(1)} days)"
                else -> null
            }
            Pick(r.id, freq * due * c.dow * c.tod * c.place * muscle, if (overlap >= 0.5) null else reason)
        }.sortedByDescending { it.score }
    }

    fun now(zone: ZoneId = ZoneId.systemDefault()): ZonedDateTime = ZonedDateTime.now(zone)
}
