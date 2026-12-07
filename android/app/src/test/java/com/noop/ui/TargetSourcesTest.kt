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
}
