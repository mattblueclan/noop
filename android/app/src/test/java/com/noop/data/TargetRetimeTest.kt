package com.noop.data

import com.noop.analytics.ManualWorkoutRescore.Scored
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** Fork-only (Target): editing a finished session's times. */
class TargetRetimeTest {
    private val old = WorkoutRow(
        "my-whoop", 1_000, 3_400, "Racquetball", "manual", durationS = 2_400.0, energyKcal = 374.4, avgHr = 123, maxHr = 160,
        strain = 45.0, distanceM = 12.0, zonesJSON = "{\"z1\":100}", notes = "n",
    )
    private val scored = Scored(avgHr = 126, maxHr = 165, strain = 55.0, kcal = 610.0)

    @Test fun longerSessionTakesTheNewNumbers() {
        val r = TargetRetime.retimed(old.copy(endTs = 4_900), old, scored)
        assertEquals(3_900.0, r.durationS!!, 0.0)
        assertEquals(610.0, r.energyKcal!!, 0.0)
        assertEquals(listOf(126, 165), listOf(r.avgHr, r.maxHr))
        assertEquals(55.0, r.strain!!, 0.0)
        assertNull(r.zonesJSON)
        assertEquals("n", r.notes)
    }

    @Test fun withoutHeartRateTheOldNumbersStay() {
        val r = TargetRetime.retimed(old.copy(endTs = 4_900), old, null)
        assertEquals(3_900.0, r.durationS!!, 0.0)
        assertEquals(374.4, r.energyKcal!!, 0.0)
        assertEquals(45.0, r.strain!!, 0.0)
    }

    @Test fun pausedTimeStaysOutOfTheLength() {
        val r = TargetRetime.retimed(old.copy(endTs = 4_900, durationS = 2_100.0), old.copy(durationS = 2_100.0), scored)
        assertEquals(3_600.0, r.durationS!!, 0.0)
    }

    @Test fun aTypedFigureWinsButARoundedOneDoesNot() {
        assertEquals(500.0, TargetRetime.retimed(old.copy(endTs = 4_900, energyKcal = 500.0), old, scored).energyKcal!!, 0.0)
        assertEquals(610.0, TargetRetime.retimed(old.copy(endTs = 4_900, energyKcal = 374.0), old, scored).energyKcal!!, 0.0)
        assertEquals(130, TargetRetime.retimed(old.copy(endTs = 4_900, avgHr = 130), old, scored).avgHr)
    }

    @Test fun impossibleTimesAreRefused() {
        assertNull(TargetRetime.problem(1_000, 2_000, 2_000))
        assertNotNull(TargetRetime.problem(1_000, 2_001, 2_000))
        assertNotNull(TargetRetime.problem(1_000, 1_030, 2_000))
        assertNotNull(TargetRetime.problem(1_000, 1_000 + 86_401, 1_000_000))
    }

    @Test fun coverageNeverPassesOne() {
        assertEquals(0.5, TargetRetime.coverage(50, 0, 100), 0.0)
        assertEquals(1.0, TargetRetime.coverage(101, 0, 100), 0.0)
        assertEquals(0.0, TargetRetime.coverage(5, 100, 100), 0.0)
    }

    @Test fun pendingEditsSurviveTheRoundTrip() {
        val p = TargetRetime.Pending(1_000, 7, "whoop-1", "Yard work/Gardening | odd")
        assertEquals(p, TargetRetime.decode(p.encode()))
        assertNull(TargetRetime.decode("junk"))
    }
}
