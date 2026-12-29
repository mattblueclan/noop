package com.noop.ingest

import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Fork-only (Target): when the morning sleep check runs and how it backs off. */
class TargetMorningWatchTest {
    @Test fun retriesSoonAtFirstThenEveryQuarterHour() {
        assertEquals(listOf(1L, 2L, 5L, 10L, 15L, 15L), (0..5).map { TargetMorningWatch.retryMs(it) / 60_000 })
    }

    @Test fun runsFromFourInTheMorningUntilEvening() {
        assertFalse(TargetMorningWatch.dayHasBegun(LocalTime.of(3, 59)))
        assertTrue(TargetMorningWatch.dayHasBegun(LocalTime.of(4, 0)))
        assertTrue(TargetMorningWatch.dayHasBegun(LocalTime.of(17, 59)))
        assertFalse(TargetMorningWatch.dayHasBegun(LocalTime.of(18, 0)))
    }
}
