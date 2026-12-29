package com.noop.ui

import com.noop.data.TargetSleepSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Fork-only (Target): the strap-vs-Health-Connect pick and the source names shown on Today. */
class TargetSourcesTest {

    @Test fun pickTakesTheHigherSourceNeverTheSum() {
        assertEquals(TargetSources.Sourced(1804.0, TargetSources.WHOOP), TargetSources.pick(1804.0, 55.0))
        assertEquals(TargetSources.Sourced(432.0, TargetSources.HEALTH_CONNECT), TargetSources.pick(120.0, 432.0))
        assertEquals(TargetSources.Sourced(55.0, TargetSources.HEALTH_CONNECT), TargetSources.pick(null, 55.0))
        assertEquals(TargetSources.Sourced(55.0, TargetSources.HEALTH_CONNECT), TargetSources.pick(0.0, 55.0))
    }

    @Test fun pickKeepsAStrapZeroAndReturnsNullWithNothing() {
        assertEquals(TargetSources.Sourced(0.0, TargetSources.WHOOP), TargetSources.pick(0.0, null))
        assertNull(TargetSources.pick(null, null))
        assertNull(TargetSources.pick(null, 0.0))
    }

    @Test fun labelsNameEachStoredSource() {
        assertNull(TargetSources.label(null))
        assertEquals("Health Connect", TargetSources.label("health-connect"))
        assertEquals("Apple Health", TargetSources.label("apple-health"))
        assertEquals("WHOOP import", TargetSources.label("whoop-import"))
        assertEquals("WHOOP", TargetSources.label("my-whoop"))
        assertEquals("Health Connect sleep", TargetSources.label(TargetSleepSource.DEVICE_ID))
    }
    @Test fun recoveryNeedsAnOvernightSleep() {
        val m = 1_000_000L // a local midnight
        val h = 3_600L
        // 22:20 to 06:27: a real night.
        assertEquals(false, TargetSources.noOvernightSleep(listOf((m - 2 * h + 20 * 60) to (m + 6 * h + 27 * 60)), m))
        // Only daytime rests (08:35-13:08, 17:27-19:30): no night.
        assertEquals(true, TargetSources.noOvernightSleep(listOf((m + 8 * h) to (m + 13 * h), (m + 17 * h) to (m + 19 * h)), m))
        // 05:10-07:00 covers only 50 minutes of the window: not enough.
        assertEquals(true, TargetSources.noOvernightSleep(listOf((m + 5 * h + 10 * 60) to (m + 7 * h)), m))
        // No sessions at all: nothing to judge, so the score stays.
        assertEquals(false, TargetSources.noOvernightSleep(emptyList(), m))
    }

    @Test fun anEmptySleepRingNamesTheAppItWaitsFor() {
        assertEquals("No night yet", TargetSources.noNightCaption(null, true))
        assertEquals("Waiting for Oura", TargetSources.noNightCaption("Oura", true))
        assertEquals("No Oura night", TargetSources.noNightCaption("Oura", false))
    }
}
