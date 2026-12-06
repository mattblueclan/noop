package com.noop.ui

import com.noop.analytics.WorkoutSport
import com.noop.data.WorkoutRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Fork-only (Target): rename rules, the extra activities, and one-tap suggestions. */
class TargetForkTest {
    private fun row(sport: String, source: String, ts: Long = 1_000) =
        WorkoutRow(deviceId = "my-whoop", startTs = ts, endTs = ts + 600, sport = sport, source = source)

    @Test fun renameAppliesToImportedRowsOnly() {
        val rules = mapOf("Squash" to "Racquetball")
        val out = TargetSportRenames.apply(
            listOf(row("Squash", "my-whoop"), row("squash", "my-whoop", 2), row("Squash", "manual", 3), row("Tennis", "my-whoop", 4)),
            rules,
        )
        assertEquals(listOf("Racquetball", "Racquetball", "Squash", "Tennis"), out.map { it.sport })
    }

    @Test fun noRulesIsIdentity() {
        val rows = listOf(row("Squash", "my-whoop"))
        assertTrue(TargetSportRenames.apply(rows, emptyMap()) === rows)
    }

    @Test fun extraActivitiesAreInTheCatalogue() {
        val names = WorkoutSport.all.map { it.name }
        listOf("Sauna", "Hot tub", "Yard work/Gardening", "Cleaning").forEach { assertTrue(it, it in names) }
        assertEquals(names.size, names.distinct().size)
        assertEquals("Other", names.last())
    }

    @Test fun suggestionsMapWhoopNamesAndRankByCount() {
        val now = 400L * 86_400
        val rows = List(5) { row("Pickleball", "my-whoop", now - it) } +
            List(3) { row("Yard Work/Gardening", "my-whoop", now - 10 - it) } +
            List(2) { row("Strength Trainer", "my-whoop", now - 20 - it) } +
            row("Other", "my-whoop", now - 30) +
            row("Tennis", "my-whoop", 0) // older than a year: ignored
        assertEquals(
            listOf("Pickleball", "Yard work/Gardening"),
            QuickStartPrefs.suggested(rows, QuickStartKind.ACTIVITY, nowSec = now).map { it.name },
        )
        assertEquals(listOf("Strength"), QuickStartPrefs.suggested(rows, QuickStartKind.WORKOUT, nowSec = now).map { it.name })
    }

    // Profile photo move-and-scale (TargetAvatarCrop.kt)

    @Test fun avatarCropCentredAtNoZoomIsTheMiddleSquare() {
        val c = TargetAvatarCrop.crop(400, 800, 300f, 1f, 0f, 0f)
        assertEquals(0f, c.left, 1e-3f); assertEquals(200f, c.top, 1e-3f); assertEquals(400f, c.size, 1e-3f)
    }

    @Test fun avatarCropFollowsTheDragAndZoom() {
        // Dragging the photo down as far as it goes shows its top.
        val (dx, dy) = TargetAvatarCrop.clampOffset(400, 800, 300f, 1f, 0f, 9999f)
        assertEquals(0f, dx, 1e-3f); assertEquals(150f, dy, 1e-3f)
        assertEquals(0f, TargetAvatarCrop.crop(400, 800, 300f, 1f, dx, dy).top, 1e-3f)
        // 2x zoom, centred: half the side, still centred.
        val z = TargetAvatarCrop.crop(400, 400, 300f, 2f, 0f, 0f)
        assertEquals(100f, z.left, 1e-3f); assertEquals(200f, z.size, 1e-3f)
        // No sideways room at 1x on a portrait photo.
        assertEquals(0f, TargetAvatarCrop.clampOffset(400, 800, 300f, 1f, 50f, 0f).first, 1e-3f)
    }
}
