package com.noop.data

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Fork-only (Target): Recovery from the second app's night (Oura), scored against the app's own baseline. */
class TargetAppRecoveryTest {

    /** [n] nights before [day] alternating around [mean] (a realistic spread), keyed "yyyy-MM-dd". */
    private fun history(day: String, n: Int, mean: Double, swing: Double = 4.0): Map<String, Double> {
        val end = LocalDate.parse(day)
        return (1..n).associate { i -> end.minusDays(i.toLong()).toString() to mean + if (i % 2 == 0) swing else -swing }
    }

    @Test fun noScoreUntilFourEarlierNights() {
        val day = "2026-12-23"
        val hrv = history(day, 3, 50.0) + (day to 50.0)
        val r = TargetAppRecovery.score(hrv, emptyMap(), day, 85.0)
        assertNull(r.recovery)
        assertEquals(3, r.nights)
        assertEquals(50.0, r.hrv!!, 1e-9)
    }

    @Test fun noScoreWithoutTonightsHrv() {
        val day = "2026-12-23"
        val r = TargetAppRecovery.score(history(day, 20, 50.0), emptyMap(), day, 85.0)
        assertNull(r.recovery)
        assertNull(r.hrv)
        assertEquals(20, r.nights)
    }

    @Test fun hrvAboveTheAppsOwnNormalScoresHigher() {
        val day = "2026-12-23"
        val base = history(day, 20, 50.0)
        val usual = TargetAppRecovery.score(base + (day to 50.0), emptyMap(), day, 85.0).recovery!!
        val high = TargetAppRecovery.score(base + (day to 65.0), emptyMap(), day, 85.0).recovery!!
        val low = TargetAppRecovery.score(base + (day to 38.0), emptyMap(), day, 85.0).recovery!!
        assertTrue("usual $usual should sit mid-range", usual in 40.0..75.0)
        assertTrue("high $high > usual $usual", high > usual)
        assertTrue("low $low < usual $usual", low < usual)
    }

    @Test fun theSameRelativeNightScoresTheSameWhateverTheDevicesScale() {
        // A device reading every night 1.5x higher (a different HRV window) gives the same Recovery,
        // because each is graded against its own normal: the point of per-device baselines.
        val day = "2026-12-23"
        // Swing wide enough that neither device's spread sits on the baseline's fixed floor.
        val a = history(day, 30, 40.0, swing = 8.0) + (day to 50.0)
        val b = a.mapValues { it.value * 1.5 }
        val ra = TargetAppRecovery.score(a, emptyMap(), day, 80.0).recovery!!
        val rb = TargetAppRecovery.score(b, emptyMap(), day, 80.0).recovery!!
        assertEquals(ra, rb, 2.0)
    }

    @Test fun aBetterNightsSleepRaisesRecovery() {
        val day = "2026-12-23"
        val hrv = history(day, 20, 50.0) + (day to 50.0)
        val poor = TargetAppRecovery.score(hrv, emptyMap(), day, 55.0).recovery!!
        val good = TargetAppRecovery.score(hrv, emptyMap(), day, 95.0).recovery!!
        val none = TargetAppRecovery.score(hrv, emptyMap(), day, null).recovery
        assertTrue(good > poor)
        assertNotNull(none)
    }

    @Test fun laterNightsAreNotPartOfTheBaseline() {
        val day = "2026-12-10"
        val hrv = history(day, 20, 50.0) + (day to 50.0)
        val withFuture = hrv + ("2026-12-11" to 120.0) + ("2026-12-12" to 120.0)
        assertEquals(
            TargetAppRecovery.score(hrv, emptyMap(), day, 85.0).recovery!!,
            TargetAppRecovery.score(withFuture, emptyMap(), day, 85.0).recovery!!, 1e-9,
        )
    }

    @Test fun eveningReadingsBelongToTheNextWakeDay() {
        val off = ZoneOffset.ofHours(-6)
        val zone = ZoneId.of("UTC")
        fun at(local: String) = java.time.LocalDateTime.parse(local).toInstant(off)
        assertEquals("2026-12-23", TargetHcBySource.nightKey(at("2026-12-22T23:30:00"), off, zone))
        assertEquals("2026-12-23", TargetHcBySource.nightKey(at("2026-12-22T18:00:00"), off, zone))
        assertEquals("2026-12-23", TargetHcBySource.nightKey(at("2026-12-23T04:10:00"), off, zone))
        assertEquals("2026-12-22", TargetHcBySource.nightKey(at("2026-12-22T17:59:00"), off, zone))
        // No offset on the record: the phone's zone decides.
        assertEquals("2026-12-23", TargetHcBySource.nightKey(Instant.parse("2026-12-22T20:00:00Z"), null, zone))
    }

    @Test fun nightHrvSurvivesTheStoreRoundTrip() {
        val days = mapOf("2026-12-23" to TargetHcBySource.Day(hrv = mapOf("com.ouraring.oura" to 41.0), nightHrv = mapOf("com.ouraring.oura" to 44.5)))
        assertEquals(days, TargetHcBySource.decode(TargetHcBySource.encode(days)))
    }
}
