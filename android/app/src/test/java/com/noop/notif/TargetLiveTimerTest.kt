package com.noop.notif

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Fork-only (Target): the status-bar timer's text. */
class TargetLiveTimerTest {
    @Test fun minutesAndSecondsThenHoursAndMinutesWithNoLeadingZero() {
        assertEquals("0:00", TargetLiveTimer.label(-3))
        assertEquals("0:45", TargetLiveTimer.label(45))
        assertEquals("5:09", TargetLiveTimer.label(309))
        assertEquals("25:15", TargetLiveTimer.label(1515))
        assertEquals("59:59", TargetLiveTimer.label(3599))
        assertEquals("1:00", TargetLiveTimer.label(3600))
        assertEquals("1:01", TargetLiveTimer.label(3719))
        assertEquals("12:34", TargetLiveTimer.label(12 * 3600 + 34 * 60 + 59))
    }

    @Test fun androidsClockIsUsedOnlyWhereItReadsTheSame() {
        for (s in listOf(0L, 45L, 599L, 3600L, 7300L)) assertFalse(TargetLiveTimer.systemTicks(s, false))
        assertFalse(TargetLiveTimer.systemTicks(900, true))
        // Android pads minutes to two digits (DateUtils.formatElapsedTime); same text from 10:00 to 59:59.
        for (s in 600L until 3600L) {
            assertTrue(TargetLiveTimer.systemTicks(s, false))
            assertEquals("%02d:%02d".format(s / 60, s % 60), TargetLiveTimer.label(s))
        }
    }
}
