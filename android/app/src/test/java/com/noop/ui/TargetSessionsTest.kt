package com.noop.ui

import com.noop.analytics.AutoWorkoutDetector
import com.noop.data.HrSample
import com.noop.data.LiftSessionRow
import com.noop.data.TargetRoutineLine
import com.noop.notif.TargetNotify
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** Fork-only (Target): saving sessions, suggestions that stay dismissed, quiet notifications, routine details. */
class TargetSessionsTest {
    private fun hr(from: Long, to: Long, bpm: Int) = (from..to).map { HrSample("d", it, bpm) }

    @Test fun patchyLiveReadingsAreNotScored() {
        val w = hr(0, 599, 120)
        assertEquals(600, TargetWorkoutSave.usable(w, 600).size)
        assertEquals(600, TargetWorkoutSave.usable(w, 1_200).size)
        assertEquals(0, TargetWorkoutSave.usable(w, 1_300).size)
        assertEquals(0, TargetWorkoutSave.usable(emptyList(), 0).size)
    }

    /** The night of 26 December: raised heart rate as the strap came off, and again when it went back on. */
    @Test fun strapOffOvernightIsNotAWorkout() {
        val evening = hr(0, 150, 95)
        val morning = hr(32_000, 32_200, 95)
        assertEquals(emptyList<Any>(), AutoWorkoutDetector.detect(evening + morning, restingHR = 50))
    }

    @Test fun realBoutBesideAGapIsStillFound() {
        val found = AutoWorkoutDetector.detect(hr(0, 1_500, 120) + hr(32_000, 32_200, 120), restingHR = 50)
        assertEquals(1, found.size)
        assertTrue(found[0].endSec <= 1_500)
    }

    @Test fun dismissedBoutStaysDismissedWhenItsEndsMove() {
        val dismissed = setOf("1000:4000")
        assertFalse(TargetBout.offer(1_000, 4_000, 0, dismissed))
        assertFalse(TargetBout.offer(1_300, 4_200, 0, dismissed)) // more heart rate synced
        assertFalse(TargetBout.offer(3_000, 4_000, 0, dismissed)) // only its tail
        assertTrue(TargetBout.offer(3_900, 7_000, 0, dismissed)) // barely touches it: another workout
        assertTrue(TargetBout.offer(9_000, 12_000, 0, dismissed + "junk"))
    }

    @Test fun boutCutByTheScanEdgeIsNotOffered() {
        assertFalse(TargetBout.offer(999, 4_000, 1_000, emptySet()))
        assertTrue(TargetBout.offer(1_000, 4_000, 1_000, emptySet()))
    }

    @Test fun onlyLowBatteryNotifies() {
        assertTrue(TargetNotify.notifies(4206))
        listOf(4205, 4207, 4211, 4212, 4213).forEach { assertFalse(TargetNotify.notifies(it)) }
    }

    @Test fun routineTimeUsesPastSessionsThenItsSets() {
        val lines = listOf(TargetRoutineLine("Bench press", 3, 10, null, 60), TargetRoutineLine("Row", 3, 10, null, null))
        assertEquals(12, TargetRoutineInfo.minutes(lines, emptyList(), 90)) // 3 x 105 s + 3 x 135 s
        fun s(min: Long) = LiftSessionRow(id = "$min", deviceId = "d", startTs = 0, endTs = min * 60, sport = "Weightlifting")
        assertEquals(48, TargetRoutineInfo.minutes(lines, listOf(s(40), s(48), s(55), s(990)), 90)) // a forgotten one is ignored
        assertEquals(null, TargetRoutineInfo.minutes(emptyList(), emptyList(), 90))
    }

    @Test fun lastDoneReadsNaturally() {
        val today = LocalDate.of(2026, 12, 28)
        assertEquals("Not done yet", TargetRoutineInfo.lastDone(null, today))
        assertEquals("Last done today", TargetRoutineInfo.lastDone(today, today))
        assertEquals("Last done yesterday", TargetRoutineInfo.lastDone(today.minusDays(1), today))
        assertEquals("Last done 5 days ago", TargetRoutineInfo.lastDone(today.minusDays(5), today))
        assertEquals("Last done 3 weeks ago", TargetRoutineInfo.lastDone(today.minusDays(21), today))
    }
}
