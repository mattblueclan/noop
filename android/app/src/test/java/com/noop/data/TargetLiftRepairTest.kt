package com.noop.data

import org.junit.Assert.assertEquals
import org.junit.Test

/** Fork-only (Target): which finished lifting sessions get their lost workout back, and when it ends. */
class TargetLiftRepairTest {
    private fun session(start: Long, end: Long?) = LiftSessionRow(id = "s$start", deviceId = "d", startTs = start, endTs = end, sport = "Weightlifting")
    private fun workout(start: Long, end: Long) = WorkoutRow("d", start, end, "Weightlifting", "manual")
    private fun ends(s: LiftSessionRow, lastSet: Long?, vararg w: WorkoutRow) =
        TargetLiftRepair.plan(listOf(TargetLiftRepair.Finished(s, lastSet)), w.toList()).map { it.endTs }

    @Test fun missingWorkoutIsRestoredAtTheSessionsOwnTimes() =
        assertEquals(listOf(4_000L), ends(session(1_000, 4_000), 3_900, workout(90_000, 93_000)))

    @Test fun sessionWithItsWorkoutIsLeftAlone() = assertEquals(emptyList<Long>(), ends(session(1_000, 4_000), 3_900, workout(1_002, 4_001)))

    @Test fun openOrMomentarySessionsAreLeftAlone() {
        assertEquals(emptyList<Long>(), ends(session(1_000, null), 1_500))
        assertEquals(emptyList<Long>(), ends(session(1_000, 1_030), null))
    }

    @Test fun sessionForgottenOvernightEndsAtItsLastSet() {
        assertEquals(listOf(3_000L), ends(session(1_000, 60_000), 3_000))
        // Without set times there is nothing better than the stored end.
        assertEquals(listOf(60_000L), ends(session(1_000, 60_000), null))
    }
}
