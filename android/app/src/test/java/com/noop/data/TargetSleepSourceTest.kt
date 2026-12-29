package com.noop.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.After
import org.junit.Before
import org.junit.Test

/** Fork-only (Target): the "Sleep source" setting, an app's Health Connect night replacing the strap's. */
class TargetSleepSourceTest {
    private val id = TargetSleepSource.DEVICE_ID

    // Most tests here cover the app-first order (Source priority → Sleep: the app); the WHOOP-first
    // tests at the end switch it off.
    @Before fun appFirst() { TargetPriority.sleepAppFirst = true }
    @After fun reset() { TargetPriority.sleepAppFirst = false }

    private fun night(day: String, start: Long, hours: Double, light: Double = 0.0, deep: Double = 0.0,
                      rem: Double = 0.0, awake: Double = 0.0) =
        TargetSleepSource.Night(day, start, start + (hours * 3600).toLong(), light, deep, rem, awake)

    @Test fun mainNightIsTheLongestPerWakeDay() {
        val main = night("2026-12-06", 1_000_000, 8.0, light = 240.0)
        val nap = night("2026-12-06", 1_060_000, 1.0, light = 50.0)
        val other = night("2026-12-07", 1_090_000, 7.0, light = 200.0)
        assertEquals(listOf(main, other), TargetSleepSource.mainNights(listOf(nap, other, main)))
    }

    @Test fun dailyRowCarriesOnlyTheSleepGroup() {
        // 8 h in bed: 240 light + 90 deep + 100 rem + 50 awake = 430 asleep.
        val n = night("2026-12-06", 1_000_000, 8.0, light = 240.0, deep = 90.0, rem = 100.0, awake = 50.0)
        val d = TargetSleepSource.dailyRow(n)
        assertEquals(id, d.deviceId)
        assertEquals(430.0, d.totalSleepMin!!, 0.0)
        assertEquals(0.896, d.efficiency!!, 0.0)
        assertEquals(90.0, d.deepMin!!, 0.0)
        assertEquals(100.0, d.remMin!!, 0.0)
        assertEquals(240.0, d.lightMin!!, 0.0)
        assertNull(d.recovery); assertNull(d.strain); assertNull(d.restingHr); assertNull(d.steps)
    }

    @Test fun stagelessNightStaysBareSoTheStrapWins() {
        val d = TargetSleepSource.dailyRow(night("2026-12-06", 1_000_000, 7.5))
        assertEquals(450.0, d.totalSleepMin!!, 0.0)
        assertNull(d.efficiency)
        assertTrue(WhoopRepository.bareSleepAggregate(d))
        assertNull(TargetSleepSource.sessionRow(night("2026-12-06", 1_000_000, 7.5)).stagesJSON)
    }

    @Test fun sessionRowStagesJson() {
        val s = TargetSleepSource.sessionRow(night("2026-12-06", 1_000_000, 8.0, light = 240.0, deep = 90.0, rem = 100.0, awake = 50.0))
        assertEquals(id, s.deviceId)
        val arr = org.json.JSONArray(s.stagesJSON!!)
        val got = (0 until arr.length()).map { arr.getJSONObject(it).let { o -> o.getString("stage") to o.getDouble("min") } }
        assertEquals(listOf("light" to 240.0, "deep" to 90.0, "rem" to 100.0, "awake" to 50.0), got)
    }

    @Test fun sleepSourceIsFirstInTheImportedBucket() {
        assertEquals(listOf(id, "my-whoop"), TargetSleepSource.withSleepSource(listOf("my-whoop")))
        assertEquals(listOf(id, "whoop-1", "my-whoop"), TargetSleepSource.withSleepSource(listOf("whoop-1", "my-whoop")))
        assertEquals(listOf(id, "my-whoop"), TargetSleepSource.withSleepSource(listOf(id, "my-whoop")))
    }

    @Test fun candidateOnlyForTheStrapSeries() {
        val base = WhoopRepository.sourceCandidates("sleep_performance", "my-whoop", "my-whoop")
        val out = TargetSleepSource.withSleepCandidate(base, "my-whoop", "my-whoop")
        assertEquals(WhoopRepository.MetricSourceCandidate(id, "sleep_performance"), out.first())
        assertEquals(base, out.drop(1))
        val apple = WhoopRepository.sourceCandidates("weight", "apple-health", "my-whoop")
        assertEquals(apple, TargetSleepSource.withSleepCandidate(apple, "apple-health", "my-whoop"))
    }

    /** The whole read path: the app's night wins the sleep figures, the strap keeps everything else. */
    @Test fun dailyMergeTakesSleepFromTheAppAndTheRestFromTheStrap() {
        val app = TargetSleepSource.dailyRow(
            night("2026-12-06", 1_000_000, 8.0, light = 240.0, deep = 90.0, rem = 100.0, awake = 50.0))
        val whoopImport = DailyMetric(deviceId = "my-whoop", day = "2026-12-06", restingHr = 52)
        val computed = DailyMetric(
            deviceId = "my-whoop-noop", day = "2026-12-06", totalSleepMin = 380.0, efficiency = 0.8,
            deepMin = 60.0, remMin = 70.0, lightMin = 250.0, recovery = 71.0, strain = 12.3, steps = 9000,
        )
        val imported = WhoopRepository.unionByDay(listOf(listOf(app), listOf(whoopImport)))
        val day = WhoopRepository.mergeDaily(imported, listOf(computed)).single()
        assertEquals(430.0, day.totalSleepMin!!, 0.0)
        assertEquals(90.0, day.deepMin!!, 0.0)
        assertEquals(71.0, day.recovery!!, 0.0)
        assertEquals(12.3, day.strain!!, 0.0)
        assertEquals(9000, day.steps)
        assertEquals(52, day.restingHr)
    }

    @Test fun withNoAppRowsTheMergeIsUnchanged() {
        val computed = DailyMetric(deviceId = "my-whoop-noop", day = "2026-12-06", totalSleepMin = 380.0,
            efficiency = 0.8, recovery = 71.0)
        val imported = WhoopRepository.unionByDay(listOf(emptyList(), emptyList()))
        assertEquals(listOf(computed), WhoopRepository.mergeDaily(imported, listOf(computed)))
    }

    @Test fun overlayReplacesTheStrapNightAndKeepsNaps() {
        val strapNight = SleepSession("my-whoop-noop", startTs = 1_000_000, endTs = 1_028_000)
        val strapNap = SleepSession("my-whoop-noop", startTs = 1_050_000, endTs = 1_053_600)
        val untouched = SleepSession("my-whoop", startTs = 900_000, endTs = 925_000)
        val appNight = SleepSession(id, startTs = 999_000, endTs = 1_027_000)
        val out = TargetSleepSource.overlaySessions(listOf(untouched, strapNight, strapNap), listOf(appNight))
        assertEquals(setOf(untouched, strapNap, appNight), out.toSet())
        // No app nights: the list is returned as is.
        val merged = listOf(strapNight)
        assertTrue(TargetSleepSource.overlaySessions(merged, emptyList()) === merged)
    }

    // MARK: - WHOOP first (Source priority → Sleep: WHOOP), the app night only as a fallback

    @Test fun whoopFirstMovesTheAppToTheEndOfTheComputedBucket() {
        TargetPriority.sleepAppFirst = false
        assertEquals(listOf("my-whoop"), TargetSleepSource.withSleepSource(listOf(id, "my-whoop")))
        assertEquals(listOf("my-whoop-noop", id), TargetSleepSource.withSleepFallback(listOf("my-whoop-noop")))
        val base = WhoopRepository.sourceCandidates("sleep_performance", "my-whoop", "my-whoop")
        val out = TargetSleepSource.withSleepCandidate(base, "my-whoop", "my-whoop")
        assertEquals(WhoopRepository.MetricSourceCandidate(id, "sleep_performance"), out.last())
        assertEquals(base, out.dropLast(1))
        TargetPriority.sleepAppFirst = true
        assertEquals(listOf("my-whoop-noop"), TargetSleepSource.withSleepFallback(listOf("my-whoop-noop")))
    }

    @Test fun whoopFirstKeepsTheStrapNightAndFallsBackToTheApp() {
        TargetPriority.sleepAppFirst = false
        val app6 = TargetSleepSource.dailyRow(night("2026-12-06", 1_000_000, 8.0, light = 240.0, deep = 90.0, rem = 100.0))
        val app7 = TargetSleepSource.dailyRow(night("2026-12-07", 1_090_000, 7.0, light = 240.0, deep = 80.0, rem = 90.0))
        // The 6th: the strap has a night, so it stays. The 7th: the strap was off overnight (steps only).
        val strap6 = DailyMetric(deviceId = "my-whoop-noop", day = "2026-12-06", totalSleepMin = 380.0, deepMin = 60.0, recovery = 71.0)
        val strap7 = DailyMetric(deviceId = "my-whoop-noop", day = "2026-12-07", steps = 5000, strain = 9.0)
        val computed = WhoopRepository.unionByDay(listOf(listOf(strap6, strap7), listOf(app6, app7)))
        val days = WhoopRepository.mergeDaily(emptyList(), computed).associateBy { it.day }
        assertEquals(380.0, days.getValue("2026-12-06").totalSleepMin!!, 0.0)
        assertEquals(60.0, days.getValue("2026-12-06").deepMin!!, 0.0)
        assertEquals(410.0, days.getValue("2026-12-07").totalSleepMin!!, 0.0)
        assertEquals(5000, days.getValue("2026-12-07").steps)
        assertEquals(9.0, days.getValue("2026-12-07").strain!!, 0.0)
    }

    @Test fun whoopFirstOverlayAddsOnlyNightsTheStrapMissed() {
        TargetPriority.sleepAppFirst = false
        val strapNight = SleepSession("my-whoop-noop", startTs = 1_000_000, endTs = 1_028_000)
        val appSame = SleepSession(id, startTs = 999_000, endTs = 1_027_000)
        val appMissed = SleepSession(id, startTs = 1_090_000, endTs = 1_115_000)
        val out = TargetSleepSource.overlaySessions(listOf(strapNight), listOf(appSame, appMissed))
        assertEquals(setOf(strapNight, appMissed), out.toSet())
    }

    @Test fun anUnchangedNightIsRecognisedAndARevisedOneIsNot() {
        val n = night("2026-12-06", 1_000_000, 8.0, light = 240.0, deep = 90.0)
        val row = TargetSleepSource.sessionRow(n)
        assertTrue(TargetSleepSource.sameNight(row, TargetSleepSource.sessionRow(n)))
        assertTrue(!TargetSleepSource.sameNight(row, TargetSleepSource.sessionRow(n.copy(endTs = n.endTs + 60))))
        assertTrue(!TargetSleepSource.sameNight(row, TargetSleepSource.sessionRow(n.copy(deepMin = 95.0))))
    }

    @Test fun aRecentReadReplacesOnlyItsOwnAppAndDays() {
        val oura = "com.ouraring.oura"
        val stored = mapOf(
            "2026-12-20" to TargetHcBySource.Day(steps = mapOf(oura to 5L), nightHrv = mapOf(oura to 30.0)),
            "2026-12-28" to TargetHcBySource.Day(steps = mapOf("fit" to 2000L), hrv = mapOf("fit" to 50.0, oura to 1.0)),
        )
        val got = TargetHcBySource.Collector().apply {
            hrv("2026-12-28", oura, 20.0); hrv("2026-12-28", oura, 24.0); nightHrv("2026-12-29", oura, 21.0)
        }.overlay(stored)
        assertEquals(stored["2026-12-20"], got["2026-12-20"])
        assertEquals(mapOf("fit" to 50.0, oura to 22.0), got["2026-12-28"]!!.hrv)
        assertEquals(mapOf("fit" to 2000L), got["2026-12-28"]!!.steps)
        assertEquals(mapOf(oura to 21.0), got["2026-12-29"]!!.nightHrv)
    }
}
