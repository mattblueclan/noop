package com.noop.data

import com.noop.data.TargetSmartPick.Event
import com.noop.data.TargetSmartPick.Place
import com.noop.data.TargetSmartPick.Routine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.TemporalAdjusters

class TargetSmartPickTest {
    private val zone = ZoneId.of("UTC")
    private val monday = LocalDate.of(2026, 12, 1).with(TemporalAdjusters.nextOrSame(DayOfWeek.MONDAY))

    private fun at(day: LocalDate, hour: Int) = day.atTime(hour, 0).atZone(zone)
    private fun ev(name: String, day: LocalDate, hour: Int, place: Place? = null) =
        Event(name, at(day, hour).toEpochSecond(), place?.lat, place?.lon)

    /** [weeks] past weekly sessions of [name] on [dow] at [hour], ending before [now]. */
    private fun weekly(name: String, dow: DayOfWeek, hour: Int, weeks: Int, now: ZonedDateTime, place: Place? = null) =
        (1..weeks).map { w -> ev(name, now.toLocalDate().minusWeeks(w.toLong()).with(TemporalAdjusters.nextOrSame(dow)).let { if (!it.isBefore(now.toLocalDate())) it.minusWeeks(1) else it }, hour, place) }

    @Test fun weekdayPatternWinsOnItsDay() {
        val now = at(monday, 17)
        val hist = weekly("Racquetball", DayOfWeek.MONDAY, 18, 12, now) +
            weekly("Pickleball", DayOfWeek.TUESDAY, 18, 12, now) + weekly("Pickleball", DayOfWeek.THURSDAY, 18, 12, now) +
            weekly("Pickleball", DayOfWeek.SATURDAY, 18, 12, now)
        val onMonday = TargetSmartPick.rankActivities(hist, now)
        assertEquals("Racquetball", onMonday.first().name)
        assertEquals("Usually Mon", onMonday.first().reason)
        val onTuesday = TargetSmartPick.rankActivities(hist, at(monday.plusDays(1), 17))
        assertEquals("Pickleball", onTuesday.first().name)
    }

    @Test fun timeOfDayPattern() {
        val now = at(monday, 8)
        val days = (1..30L).map { monday.minusDays(it) }
        val hist = days.map { ev("Tennis", it, 7) } + days.map { ev("Sauna", it, 20) }
        val morning = TargetSmartPick.rankActivities(hist, now)
        assertEquals("Tennis", morning.first().name)
        assertEquals("Mornings", morning.first().reason)
        assertEquals("Sauna", TargetSmartPick.rankActivities(hist, at(monday, 20)).first().name)
    }

    @Test fun placeLiftsTheActivityUsuallyDoneHere() {
        val courts = Place(40.0, -105.0)
        val days = (1..20L).map { monday.minusDays(it * 2) }
        val hist = days.map { ev("Pickleball", it, 12, courts) } + days.map { ev("Tennis", it.minusDays(1), 12) }
        val here = TargetSmartPick.rankActivities(hist, at(monday, 12), Place(40.0005, -105.0005))
        assertEquals("Pickleball", here.first().name)
        assertEquals("Usually here", here.first().reason)
        val away = TargetSmartPick.rankActivities(hist, at(monday, 12), Place(41.0, -105.0))
        assertEquals("Tennis", away.first().name)
        // No place known: neither is lifted or lowered by it.
        val none = TargetSmartPick.rankActivities(hist, at(monday, 12), null)
        assertTrue(none.none { it.reason == "Usually here" })
    }

    @Test fun justDoneDrops() {
        val now = at(monday, 18)
        val days = (1..20L).map { monday.minusDays(it) }
        val hist = days.map { ev("Racquetball", it, 9) } + days.drop(2).map { ev("Golf", it, 9) } +
            Event("Racquetball", now.toEpochSecond() - 2 * 3_600L)
        assertEquals("Golf", TargetSmartPick.rankActivities(hist, now).first().name)
    }

    @Test fun oldHistoryIsIgnored() {
        val now = at(monday, 9)
        val hist = (1..50L).map { ev("Squash", monday.minusDays(400 + it), 9) } + ev("Golf", monday.minusDays(3), 9)
        assertEquals(listOf("Golf"), TargetSmartPick.rankActivities(hist, now).map { it.name })
    }

    @Test fun usualGapIsTheMedian() {
        val d = 86_400L
        assertEquals(7.0, TargetSmartPick.usualGapDays(listOf(0, 7 * d, 14 * d, 25 * d, 32 * d))!!, 1e-9)
        assertNull(TargetSmartPick.usualGapDays(listOf(5L)))
        assertEquals(3.5, TargetSmartPick.usualGapDays(listOf(0, 3 * d, 7 * d))!!, 1e-9)
    }

    @Test fun dueFactorRisesUntilDueThenFadesWhenAbandoned() {
        val fresh = TargetSmartPick.dueFactor(1.0, 7.0)
        val due = TargetSmartPick.dueFactor(7.0, 7.0)
        val overdue = TargetSmartPick.dueFactor(12.0, 7.0)
        val gone = TargetSmartPick.dueFactor(40.0, 7.0)
        assertTrue(fresh < due && due < overdue)
        assertTrue(gone < overdue)
    }

    @Test fun rotationPutsTheDueRoutineFirst() {
        val now = at(monday.plusDays(1), 17) // Tuesday, the day after Chest
        val chest = Routine("chest", weekly("chest", DayOfWeek.MONDAY, 17, 8, now) + ev("chest", monday, 17), setOf("Chest"))
        val back = Routine("back", weekly("back", DayOfWeek.WEDNESDAY, 17, 8, now), setOf("Back"))
        val ranked = TargetSmartPick.rankRoutines(listOf(chest, back), emptyMap(), now)
        assertEquals(listOf("back", "chest"), ranked.map { it.name })
    }

    @Test fun restingMusclesSink() {
        val now = at(monday, 17)
        val days = (1..10L).map { monday.minusDays(it * 3) }
        val a = Routine("a", days.map { ev("a", it, 17) }, setOf("Chest", "Triceps"))
        val b = Routine("b", days.map { ev("b", it.minusDays(1), 17) }, setOf("Legs"))
        val fresh = mapOf("Chest" to now.toEpochSecond() - 20 * 3_600L, "Triceps" to now.toEpochSecond() - 20 * 3_600L)
        assertEquals("b", TargetSmartPick.rankRoutines(listOf(a, b), fresh, now).first().name)
        // 60 hours later the muscles are rested again, unless Recovery is low (72 h window).
        val later = mapOf("Chest" to now.toEpochSecond() - 60 * 3_600L, "Triceps" to now.toEpochSecond() - 60 * 3_600L)
        assertEquals("b", TargetSmartPick.rankRoutines(listOf(a, b), later, now, lowRecovery = true).first().name)
        val normal = TargetSmartPick.rankRoutines(listOf(a, b), later, now).associate { it.name to it.score }
        val low = TargetSmartPick.rankRoutines(listOf(a, b), later, now, lowRecovery = true).associate { it.name to it.score }
        assertTrue(normal.getValue("a") > low.getValue("a"))
    }

    @Test fun neverRunRoutineRanksLast() {
        val now = at(monday, 17)
        val used = Routine("used", listOf(ev("used", monday.minusDays(30), 17)), emptySet())
        val fresh = Routine("new", emptyList(), emptySet())
        assertEquals(listOf("used", "new"), TargetSmartPick.rankRoutines(listOf(fresh, used), emptyMap(), now).map { it.name })
    }

    @Test fun boutIsJudgedAtItsOwnTimeNotNow() {
        val saturday = monday.minusDays(2)
        val now = at(monday, 20) // asked on Monday evening about Saturday morning
        val hist = weekly("Padel", DayOfWeek.SATURDAY, 9, 10, at(saturday, 8)).map { it.copy(durSec = 90 * 60L) } +
            (1..30L).map { ev("Weightlifting", monday.minusDays(it), 19).copy(durSec = 60 * 60L) }
        val bout = TargetSmartPick.rankForBout(hist, at(saturday, 9), 75 * 60L)
        assertEquals("Padel", bout.first().name)
        assertEquals("Usually Sat", bout.first().reason)
        assertEquals("Weightlifting", TargetSmartPick.rankActivities(hist, now).first().name)
    }

    @Test fun boutLengthPullsTowardTheUsualDuration() {
        val days = (1..20L).map { monday.minusDays(it) }
        val hist = days.map { ev("Sauna", it, 18).copy(durSec = 20 * 60L) } + days.map { ev("Tennis", it, 18).copy(durSec = 90 * 60L) }
        assertEquals("Tennis", TargetSmartPick.rankForBout(hist, at(monday, 18), 85 * 60L).first().name)
        assertEquals("Sauna", TargetSmartPick.rankForBout(hist, at(monday, 18), 22 * 60L).first().name)
    }

    @Test fun boutIgnoresLaterSessions() {
        val hist = listOf(ev("Golf", monday.minusDays(5), 9), ev("Hiking", monday.plusDays(1), 9))
        assertEquals(listOf("Golf"), TargetSmartPick.rankForBout(hist, at(monday, 9), 3_600L).map { it.name })
    }

    @Test fun dueRoutineSaysSoShortlyAndExplainsWhenHeld() {
        val now = at(monday, 17)
        // Chest every 5 days, last done 5 days ago: due.
        val chest = Routine("chest", (1..8L).map { ev("chest", monday.minusDays(5 * it), 12) }, setOf("Chest"))
        val pick = TargetSmartPick.rankRoutines(listOf(chest), emptyMap(), now).single()
        assertEquals("Due today", pick.reason)
        assertTrue(pick.detail!!.contains("About every 5 days; last done on "))
    }

    @Test fun everyShortLineFitsATile() {
        val weekdays = DayOfWeek.values().toList()
        val lines = mutableSetOf<String?>()
        for (d in weekdays) for (h in listOf(7, 13, 20)) {
            val now = at(monday.plusDays(d.value.toLong() - 1), h)
            val hist = weekly("Wednesday thing", d, h, 12, now, Place(40.0, -105.0))
            lines += TargetSmartPick.rankActivities(hist, now).map { it.reason }
            lines += TargetSmartPick.rankActivities(hist, now, Place(40.0, -105.0)).map { it.reason }
            lines += TargetSmartPick.rankRoutines(listOf(Routine("r", hist, emptySet())), emptyMap(), now.plusWeeks(2)).map { it.reason }
        }
        lines += "Overdue"; lines += "Due today"
        val long = lines.filterNotNull().filter { it.length > 12 }
        assertTrue("too long for a tile: $long", long.isEmpty())
    }

    @Test fun lastDoneReadsNaturally() {
        val now = at(monday, 12)
        assertEquals("today", TargetSmartPick.lastDone(at(monday, 8).toEpochSecond(), now))
        assertEquals("yesterday", TargetSmartPick.lastDone(at(monday.minusDays(1), 8).toEpochSecond(), now))
        assertEquals("on Wednesday", TargetSmartPick.lastDone(at(monday.minusDays(5), 8).toEpochSecond(), now))
        assertEquals("12 days ago", TargetSmartPick.lastDone(at(monday.minusDays(12), 8).toEpochSecond(), now))
    }

    @Test fun distanceIsMetres() {
        val d = TargetSmartPick.distanceM(Place(40.0, -105.0), 40.001, -105.0)
        assertEquals(111.2, d, 1.0)
    }
}
