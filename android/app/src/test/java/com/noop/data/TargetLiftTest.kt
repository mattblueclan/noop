package com.noop.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Fork-only (Target): the lifting logger's pure arithmetic. */
class TargetLiftTest {
    private fun set(i: Int, kg: Double?, reps: Int?, warm: Boolean = false) = LiftSetEntity(
        id = "s$i", deviceId = "my-whoop", sessionId = "x", ord = i, exercise = "Bench press",
        setIndex = i, weightKg = kg, reps = reps, isWarmup = warm,
    )

    @Test fun poundsRoundTrip() {
        val kg = TargetLift.toKg(185.0, pounds = true)
        assertEquals(185.0, TargetLift.toDisplay(kg, pounds = true), 0.0)
        assertEquals(100.0, TargetLift.toDisplay(100.0, pounds = false), 0.0)
        assertEquals("185", TargetLift.formatWeight(kg, true))
        assertEquals("92.5", TargetLift.formatNumber(92.5))
    }

    @Test fun parseIsTolerant() {
        assertEquals(92.5, TargetLift.parse(" 92,5 ")!!, 0.0)
        assertNull(TargetLift.parse(""))
        assertNull(TargetLift.parse("abc"))
        assertNull(TargetLift.parse("-5"))
    }

    @Test fun hintUsesTheSameSetFromLastTimeThenItsFinalSet() {
        val last = listOf(set(1, 80.0, 8), set(2, 80.0, 7), set(0, 40.0, 10, warm = true))
        assertEquals(TargetLift.Hint(80.0, 8), TargetLift.hintFor(1, last, 60.0, 10))
        assertEquals(TargetLift.Hint(80.0, 7), TargetLift.hintFor(2, last, 60.0, 10))
        assertEquals(TargetLift.Hint(80.0, 7), TargetLift.hintFor(4, last, 60.0, 10))
    }

    @Test fun hintFallsBackToTheRoutineTargets() {
        assertEquals(TargetLift.Hint(60.0, 10), TargetLift.hintFor(1, emptyList(), 60.0, 10))
        assertEquals(TargetLift.Hint(null, null), TargetLift.hintFor(1, emptyList(), null, null))
    }

    @Test fun volumeSkipsWarmupsAndUnperformedSets() {
        val sets = listOf(set(1, 100.0, 5), set(2, 100.0, 5), set(3, 50.0, 10, warm = true), set(4, 100.0, 0), set(5, null, 12))
        assertEquals(1000.0, TargetLift.volumeKg(sets)!!, 0.0)
        assertNull(TargetLift.volumeKg(listOf(set(1, null, 10))))
    }

    @Test fun epleyAndBestSet() {
        assertEquals(100.0, TargetLift.estimatedOneRepMaxKg(100.0, 1)!!, 0.0)
        assertEquals(116.6667, TargetLift.estimatedOneRepMaxKg(100.0, 5)!!, 1e-3)
        assertNull(TargetLift.estimatedOneRepMaxKg(100.0, 15))
        val best = TargetLift.bestSet(listOf(set(1, 100.0, 5), set(2, 110.0, 2), set(3, 120.0, 1, warm = true)))
        assertEquals("s2", best!!.id) // 110 × (1 + 2/30) = 117.3 beats 100 × (1 + 5/30) = 116.7; the warm-up never counts
    }

    @Test fun summaryReadsLikeAGymLog() {
        val kg = TargetLift.toKg(185.0, true)
        assertEquals("185 × 8, 185 × 8, 12 reps",
            TargetLift.summary(listOf(set(1, kg, 8), set(2, kg, 8), set(3, null, 12)), pounds = true))
    }

    @Test fun routinesRankByUseThenRecency() {
        fun r(id: String, upd: Long) = LiftProgramRow(id = id, deviceId = "d", name = id, createdAt = 0, updatedAt = upd)
        val ranked = TargetLift.rankRoutines(
            listOf(r("legs", 9), r("chest", 1), r("back", 2), r("new", 50)),
            listOf(TargetRoutineUse("chest", 5, 100), TargetRoutineUse("back", 5, 200), TargetRoutineUse("legs", 1, 300)),
        )
        assertEquals(listOf("back", "chest", "legs", "new"), ranked.map { it.id })
    }
}
