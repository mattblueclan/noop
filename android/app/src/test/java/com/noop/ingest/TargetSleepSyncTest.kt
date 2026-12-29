package com.noop.ingest

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Fork-only (Target): how often the app looks for a new Oura night. */
class TargetSleepSyncTest {
    @Test fun aMissingNightIsLookedForSoonerThanAStoredOne() {
        val t = 1_000_000_000L
        assertTrue(TargetSleepSync.due(t, 0, haveNight = true))
        assertFalse(TargetSleepSync.due(t + 10_000, t, haveNight = false))
        assertTrue(TargetSleepSync.due(t + 15_000, t, haveNight = false))
        assertFalse(TargetSleepSync.due(t + 60_000, t, haveNight = true))
        assertTrue(TargetSleepSync.due(t + 300_000, t, haveNight = true))
        assertTrue("clock moved back", TargetSleepSync.due(t - 1, t, haveNight = true))
    }

    @Test fun fullImportsNeverOverlap() {
        val t = 2_000_000_000_000L
        assertTrue(TargetSleepSync.claimFullImport(t))
        assertFalse(TargetSleepSync.claimFullImport(t + 1_000))
        assertTrue(TargetSleepSync.claimFullImport(t + 600_000))
    }
}
