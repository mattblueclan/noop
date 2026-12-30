package com.noop.ui

import com.noop.data.WorkoutRow
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Fork-only (Target): picking a clock time for a session's start or end. */
class TargetEditTimesTest {
    private val zone = ZoneId.of("America/Denver")
    private fun ts(s: String) = LocalDateTime.parse(s).atZone(zone).toEpochSecond()

    @Test fun endIsTheNextTimeAfterTheStart() {
        assertEquals(ts("2026-12-29T13:08"), TargetEditTimes.endAt(ts("2026-12-29T12:03"), LocalTime.of(13, 8), zone))
        assertEquals(ts("2026-12-30T00:20"), TargetEditTimes.endAt(ts("2026-12-29T23:10"), LocalTime.of(0, 20), zone))
    }

    @Test fun startIsTheLastTimeBeforeTheEnd() {
        assertEquals(ts("2026-12-29T11:40"), TargetEditTimes.startAt(ts("2026-12-29T12:43"), LocalTime.of(11, 40), zone))
        assertEquals(ts("2026-12-28T23:50"), TargetEditTimes.startAt(ts("2026-12-29T00:30"), LocalTime.of(23, 50), zone))
    }

    @Test fun onlyTargetsOwnSessionsCanBeEdited() {
        fun row(source: String) = WorkoutRow("d", 1, 2, "Tennis", source)
        assertTrue(TargetEditTimes.canEdit(row("manual")))
        assertTrue(TargetEditTimes.canEdit(row("my-whoop-noop")))
        assertFalse(TargetEditTimes.canEdit(row("health-connect")))
        assertFalse(TargetEditTimes.canEdit(row("my-whoop")))
    }
}
