package com.noop.data

import com.noop.data.TargetPriority.Source
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Fork-only (Target): source priority, the per-app Health Connect store and the WHOOP vs app comparison. */
class TargetPriorityTest {

    @Test fun primaryWinsAndTheOtherIsOnlyAFallback() {
        assertEquals(TargetPriority.Picked(4699.0, Source.WHOOP, false), TargetPriority.pick(Source.WHOOP, 4699.0, 1861.0))
        assertEquals(TargetPriority.Picked(1861.0, Source.APP, false), TargetPriority.pick(Source.APP, 4699.0, 1861.0))
        // Never the larger, never the sum: a smaller primary still wins.
        assertEquals(55.0, TargetPriority.pick(Source.APP, 1760.0, 55.0)!!.value, 0.0)
        // Fallback when the primary has nothing (null or zero) that day.
        assertEquals(TargetPriority.Picked(42.0, Source.APP, true), TargetPriority.pick(Source.WHOOP, null, 42.0))
        assertEquals(TargetPriority.Picked(58.0, Source.WHOOP, true), TargetPriority.pick(Source.APP, 58.0, 0.0))
        assertNull(TargetPriority.pick(Source.WHOOP, 0.0, null))
    }

    @Test fun everySessionIsListedAndADoubleRecordedOneOnlyOnce() {
        fun w(start: Long, end: Long, source: String) = WorkoutRow("d", start, end, "Walking", source)
        val lift = w(1_000, 4_000, "manual")
        val same = w(1_100, 3_900, "health-connect")
        val walk = w(9_000, 9_900, "health-connect")
        assertEquals(listOf(lift, walk), TargetPriority.mergeSessions(Source.WHOOP, listOf(lift), listOf(same, walk)))
        assertEquals(listOf(same, walk), TargetPriority.mergeSessions(Source.APP, listOf(lift), listOf(same, walk)))
        assertEquals(listOf(walk), TargetPriority.mergeSessions(Source.WHOOP, emptyList(), listOf(walk)))
    }

    @Test fun perAppStoreKeepsAppsApartAndAveragesOnlyWithinOne() {
        val c = TargetHcBySource.Collector()
        c.steps("2026-12-09", "com.ouraring.oura", 1000); c.steps("2026-12-09", "com.ouraring.oura", 861)
        c.steps("2026-12-09", "com.fitbit.FitbitMobile", 55)
        c.restingHr("2026-12-09", "com.ouraring.oura", 52); c.restingHr("2026-12-09", "com.ouraring.oura", 54)
        c.restingHr("2026-12-09", "com.garmin.android.apps.connectmobile", 60)
        c.hrv("2026-12-09", "com.ouraring.oura", 70.0)
        val old = mapOf("2026-01-01" to TargetHcBySource.Day(steps = mapOf("x" to 5L)))
        val day = c.mergeInto(old).getValue("2026-12-09")
        assertEquals(mapOf("com.ouraring.oura" to 1861L, "com.fitbit.FitbitMobile" to 55L), day.steps)
        assertEquals(53.0, day.restingHr.getValue("com.ouraring.oura"), 0.0)
        assertEquals(60.0, day.restingHr.getValue("com.garmin.android.apps.connectmobile"), 0.0)
        // Steps were read this time, so the old day's steps (outside the window now) are replaced.
        assertNull(c.mergeInto(old)["2026-01-01"])
        // A metric with no records this import keeps what was stored.
        val stepsOnly = TargetHcBySource.Collector().apply { steps("2026-12-09", "a", 10) }
        val kept = stepsOnly.mergeInto(mapOf("2026-12-08" to TargetHcBySource.Day(hrv = mapOf("a" to 40.0))))
        assertEquals(mapOf("a" to 40.0), kept.getValue("2026-12-08").hrv)
    }

    @Test fun appValueIsTheChosenAppOrTheBusiestOne() {
        val byApp = mapOf("com.ouraring.oura" to 1861L, "com.fitbit.FitbitMobile" to 55L)
        assertEquals(TargetHcBySource.AppValue(55.0, "com.fitbit.FitbitMobile"), TargetHcBySource.appValue(byApp, "com.fitbit.FitbitMobile"))
        assertEquals(TargetHcBySource.AppValue(1861.0, "com.ouraring.oura"), TargetHcBySource.appValue(byApp, null))
        assertNull(TargetHcBySource.appValue(byApp, "com.garmin.android.apps.connectmobile"))
    }

    @Test fun storeRoundTrips() {
        val days = mapOf("2026-12-09" to TargetHcBySource.Day(mapOf("a" to 12L), mapOf("a" to 52.5), mapOf("b" to 61.2)))
        assertEquals(days, TargetHcBySource.decode(TargetHcBySource.encode(days)))
    }

    @Test fun compareOnlyNightsBothRecorded() {
        val strap = listOf(
            DailyMetric(deviceId = "my-whoop-noop", day = "2026-12-08", totalSleepMin = 400.0, deepMin = 80.0, efficiency = 0.9, avgHrv = 60.0, restingHr = 55),
            DailyMetric(deviceId = "my-whoop-noop", day = "2026-12-07", totalSleepMin = 54.0),
            DailyMetric(deviceId = "my-whoop-noop", day = "2026-12-09", steps = 4000), // no night
            DailyMetric(deviceId = "my-whoop", day = "2026-12-08", totalSleepMin = 999.0), // the export loses to computed
        )
        val app = listOf(
            DailyMetric(deviceId = TargetSleepSource.DEVICE_ID, day = "2026-12-08", totalSleepMin = 422.0, deepMin = 70.0, efficiency = 0.88),
            DailyMetric(deviceId = TargetSleepSource.DEVICE_ID, day = "2026-12-07", totalSleepMin = 430.0),
            DailyMetric(deviceId = TargetSleepSource.DEVICE_ID, day = "2026-12-09", totalSleepMin = 410.0),
        )
        val sessions = listOf(SleepSession(TargetSleepSource.DEVICE_ID, startTs = 100, endTs = 25_000))
        val nights = TargetCompare.nights(strap, app, emptyList(), sessions,
            appHrv = mapOf("2026-12-08" to 66.0), appRestingHr = emptyMap(), dayOf = { "2026-12-08" })
        assertEquals(listOf("2026-12-08", "2026-12-07"), nights.map { it.day })
        val n = nights.first()
        assertEquals(400.0, n.whoop.sleepMin!!, 0.0)
        assertEquals(90.0, n.whoop.efficiencyPct!!, 1e-9)
        assertEquals(66.0, n.app.hrv!!, 0.0)
        assertNull(n.app.restingHr)
        assertEquals(25_000L, n.app.wakeTs)
        val s = TargetCompare.summary(nights)
        assertEquals(2, s.nights)
        assertEquals(227.0, s.whoop.getValue("sleepMin"), 0.0)
        assertEquals(426.0, s.app.getValue("sleepMin"), 0.0)
        // HRV only where both sides have it (one night).
        assertEquals(60.0, s.whoop.getValue("hrv"), 0.0)
        assertNull(s.whoop["restingHr"])
    }

    @Test fun compareShowsTheStrapSessionThatOverlapsTheNightNotANap() {
        val strap = listOf(DailyMetric(deviceId = "my-whoop-noop", day = "d", totalSleepMin = 256.0))
        val app = listOf(DailyMetric(deviceId = TargetSleepSource.DEVICE_ID, day = "d", totalSleepMin = 422.0))
        val nap = SleepSession("my-whoop-noop", startTs = 50_000, endTs = 70_000) // longer, but in the afternoon
        val night = SleepSession("my-whoop-noop", startTs = 3_000, endTs = 12_000)
        val appNight = SleepSession(TargetSleepSource.DEVICE_ID, startTs = 0, endTs = 25_000)
        val n = TargetCompare.nights(strap, app, listOf(nap, night), listOf(appNight), emptyMap(), emptyMap()) { "d" }.single()
        assertEquals(3_000L, n.whoop.bedTs)
        assertEquals(12_000L, n.whoop.wakeTs)
        // Only the afternoon session: the strap was off overnight, so the day is not compared.
        assertEquals(emptyList<TargetCompare.Night>(),
            TargetCompare.nights(strap, app, listOf(nap), listOf(appNight), emptyMap(), emptyMap()) { "d" })
    }
}
