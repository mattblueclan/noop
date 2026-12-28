package com.noop.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

class TargetRealNightTest {
    private val zone: ZoneId = ZoneOffset.UTC
    private fun at(s: String) = LocalDateTime.parse(s).toEpochSecond(ZoneOffset.UTC)
    private fun day(ts: Long) = java.time.Instant.ofEpochSecond(ts).atZone(zone).toLocalDate().toString()
    private fun s(from: String, to: String, id: String = "my-whoop-noop", edited: Boolean = false) =
        SleepSession(deviceId = id, startTs = at(from), endTs = at(to), userEdited = edited)
    private fun falseDays(vararg s: SleepSession) = TargetRealNight.falseDays(s.toList(), zone, ::day)

    @Test fun aQuietMorningIsNotANight() =
        assertEquals(setOf("2026-12-27"), falseDays(s("2026-12-27T08:41:00", "2026-12-27T12:04:00")))

    @Test fun aRealNightKeepsItsNaps() = assertTrue(
        falseDays(s("2026-12-26T23:00:00", "2026-12-27T06:30:00"), s("2026-12-27T13:00:00", "2026-12-27T14:00:00")).isEmpty(),
    )

    @Test fun lateSleepersStillCount() =
        assertTrue(falseDays(s("2026-12-27T04:30:00", "2026-12-27T12:00:00")).isEmpty())

    @Test fun editedImportedAndAppSleepIsLeftAlone() {
        assertTrue(falseDays(s("2026-12-27T08:41:00", "2026-12-27T12:04:00", edited = true)).isEmpty())
        assertTrue(falseDays(s("2026-12-27T08:41:00", "2026-12-27T12:04:00", id = "my-whoop")).isEmpty())
        assertTrue(falseDays(s("2026-12-27T08:41:00", "2026-12-27T12:04:00", id = TargetSleepSource.DEVICE_ID)).isEmpty())
    }

    @Test fun onlyTheSleepFiguresAreBlanked() {
        val d = DailyMetric(deviceId = "x", day = "2026-12-27", totalSleepMin = 151.0, efficiency = 0.75, deepMin = 1.0, remMin = 14.0, lightMin = 118.0, strain = 40.0)
        val out = TargetRealNight.blankSleep(listOf(d, d.copy(day = "2026-12-26")), setOf("2026-12-27"))
        assertNull(out[0].totalSleepMin); assertNull(out[0].efficiency); assertNull(out[0].lightMin)
        assertEquals(40.0, out[0].strain!!, 0.0)
        assertEquals(151.0, out[1].totalSleepMin!!, 0.0)
    }
}
