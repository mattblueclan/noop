package com.noop.data

import com.noop.data.TargetLiftPlus.PrKind
import com.noop.data.TargetLiftPlus.SetType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Fork-only (Target): lifting Phase 2 logic (set types, records, progression, plates, supersets, muscle counts). */
class TargetLiftPlusTest {

    private fun set(kg: Double?, reps: Int?, warmup: Boolean = false, note: String? = null, exercise: String = "Bench press",
                    primary: String? = null, secondary: String? = null) =
        LiftSetEntity("id", "d", "s", 0, exercise, primary, secondary, 1, kg, reps, null, warmup, note = note)

    @Test fun setTypesRoundTripThroughWarmupAndNote() {
        SetType.entries.forEach { t -> assertEquals(t, TargetLiftPlus.typeOf(TargetLiftPlus.withType(set(100.0, 5), t))) }
        val noted = set(100.0, 5, note = "felt easy")
        assertEquals("felt easy", TargetLiftPlus.withType(noted, SetType.WARMUP).note)
        assertEquals(TargetLiftPlus.NOTE_DROP, TargetLiftPlus.withType(noted, SetType.DROP).note)
        assertNull(TargetLiftPlus.withType(set(100.0, 5, note = TargetLiftPlus.NOTE_FAILURE), SetType.WORKING).note)
        assertEquals(SetType.WORKING, TargetLiftPlus.typeOf(noted))
    }

    @Test fun recordsIgnoreWarmupsAndEmptySets() {
        val r = TargetLiftPlus.records(listOf(set(100.0, 5), set(140.0, 1, warmup = true), set(110.0, 2), set(null, 10)))
        assertEquals(110.0, r.maxWeightKg!!, 1e-9)
        assertEquals(110.0 * (1 + 2 / 30.0), r.bestE1rmKg!!, 1e-9)
        assertEquals(500.0, r.bestSetVolumeKg!!, 1e-9)
        assertTrue(TargetLiftPlus.records(listOf(set(100.0, 5, warmup = true))).isEmpty)
    }

    @Test fun newRecordsNeedHistoryAndABeatenBest() {
        assertEquals(emptyList<PrKind>(), TargetLiftPlus.newRecords(set(200.0, 5), TargetLiftPlus.Records()))
        val prior = TargetLiftPlus.records(listOf(set(100.0, 5)))
        assertEquals(listOf(PrKind.WEIGHT, PrKind.E1RM, PrKind.VOLUME), TargetLiftPlus.newRecords(set(105.0, 5), prior))
        assertEquals(listOf(PrKind.E1RM, PrKind.VOLUME), TargetLiftPlus.newRecords(set(100.0, 6), prior))
        assertEquals(emptyList<PrKind>(), TargetLiftPlus.newRecords(set(100.0, 5), prior))
        assertEquals(emptyList<PrKind>(), TargetLiftPlus.newRecords(set(150.0, 5, warmup = true), prior))
        val after = TargetLiftPlus.plus(prior, set(105.0, 5))
        assertEquals(emptyList<PrKind>(), TargetLiftPlus.newRecords(set(105.0, 5), after))
    }

    @Test fun progressionAddsOneStepOnlyWhenEverySetHitTheTarget() {
        val lb = TargetLift.toKg(135.0, true)
        val hit = listOf(set(lb, 8), set(lb, 8), set(lb, 9), set(20.0, 10, warmup = true))
        assertEquals(140.0, TargetLift.toDisplay(TargetLiftPlus.suggestedWeightKg(hit, 8, true)!!, true), 1e-9)
        assertEquals(62.5, TargetLiftPlus.suggestedWeightKg(listOf(set(60.0, 8)), 8, false)!!, 1e-9)
        assertNull(TargetLiftPlus.suggestedWeightKg(listOf(set(lb, 8), set(lb, 7)), 8, true))
        assertNull(TargetLiftPlus.suggestedWeightKg(listOf(set(lb, 8), set(lb + 5, 8)), 8, true))
        assertNull(TargetLiftPlus.suggestedWeightKg(hit, null, true))
        assertNull(TargetLiftPlus.suggestedWeightKg(emptyList(), 8, true))
    }

    @Test fun platesPerSideHeaviestFirst() {
        assertEquals(listOf(45.0, 35.0, 5.0, 2.5), TargetLiftPlus.plates(220.0, 45.0, TargetLiftPlus.PLATES_LB).perSide)
        assertEquals(0.0, TargetLiftPlus.plates(220.0, 45.0, TargetLiftPlus.PLATES_LB).leftover, 1e-9)
        assertEquals(listOf(25.0, 20.0), TargetLiftPlus.plates(110.0, 20.0, TargetLiftPlus.PLATES_KG).perSide)
        val odd = TargetLiftPlus.plates(138.0, 45.0, TargetLiftPlus.PLATES_LB)
        assertEquals(listOf(45.0), odd.perSide)
        assertEquals(3.0, odd.leftover, 1e-9)
        assertTrue(TargetLiftPlus.plates(40.0, 45.0, TargetLiftPlus.PLATES_LB).perSide.isEmpty())
    }

    @Test fun supersetsCountOnlyWhereAdjacent() {
        val names = listOf("Bench", "Row", "Curl", "Pushdown", "Squat")
        val groups = listOf(listOf("bench", "row"), listOf("Curl", "Squat"))
        assertEquals(listOf(0, 0, null, null, null), TargetLiftPlus.groupIndexes(names, groups))
        val linked = TargetLiftPlus.toggleSuperset(names, emptyList(), 2)
        assertEquals(listOf(listOf("Curl", "Pushdown")), linked)
        val three = TargetLiftPlus.toggleSuperset(names, linked, 1)
        assertEquals(listOf(null, 0, 0, 0, null), TargetLiftPlus.groupIndexes(names, three))
        val split = TargetLiftPlus.toggleSuperset(names, three, 1)
        assertEquals(listOf(null, null, 0, 0, null), TargetLiftPlus.groupIndexes(names, split))
        val gone = TargetLiftPlus.toggleSuperset(names, split, 3)
        assertEquals(listOf<Int?>(null, null, null, null, null), TargetLiftPlus.groupIndexes(names, gone))
    }

    @Test fun restWaitsUntilTheEndOfASuperset() {
        val idx = listOf(null, 0, 0, null)
        assertTrue(TargetLiftPlus.restsAfter(0, idx))
        assertFalse(TargetLiftPlus.restsAfter(1, idx))
        assertTrue(TargetLiftPlus.restsAfter(2, idx))
        assertTrue(TargetLiftPlus.restsAfter(3, idx))
    }

    @Test fun muscleGroupsCountMainOneAndOthersHalf() {
        val sets = listOf(
            set(100.0, 5, primary = "chest", secondary = "frontDelts,triceps"),
            set(100.0, 5, primary = "chest", secondary = "chest,sideDelts,frontDelts"),
            set(20.0, 10, warmup = true, primary = "chest"),
            set(50.0, 10, exercise = "Row"),
        )
        val out = TargetLiftPlus.groupSets(sets) { n ->
            if (n == "Row") LiftMuscle.lats to listOf(LiftMuscle.biceps) else null to emptyList()
        }
        assertEquals(2.0, out[TargetExercises.Group.chest]!!, 1e-9)
        assertEquals(1.0, out[TargetExercises.Group.shoulders]!!, 1e-9)
        assertEquals(1.0, out[TargetExercises.Group.arms]!!, 1e-9)
        assertEquals(1.0, out[TargetExercises.Group.back]!!, 1e-9)
    }
    // Set timing (Start / Stop)

    private fun timed(start: Long?, end: Long?) =
        LiftSetEntity("id", "d", "s", 0, "Push-up", null, null, 1, null, 10, null, false, startTs = start, endTs = end)

    @Test fun setSecIsStartToStopAndNullWhenUntimed() {
        assertEquals(45L, TargetLiftPlus.setSec(timed(1_000, 1_045)))
        assertNull(TargetLiftPlus.setSec(timed(null, 1_045)))
        assertNull(TargetLiftPlus.setSec(timed(1_000, null)))
        assertNull(TargetLiftPlus.setSec(timed(1_050, 1_045)))
    }

    @Test fun exerciseSecAddsTimedSetsAndTheRunningOne() {
        val sets = listOf(timed(1_000, 1_045), timed(null, 1_200), timed(1_300, 1_330))
        assertEquals(75L, TargetLiftPlus.exerciseSec(sets, runningStartMs = null, nowMs = 0))
        assertEquals(87L, TargetLiftPlus.exerciseSec(sets, runningStartMs = 2_000_000, nowMs = 2_012_900))
        assertEquals(75L, TargetLiftPlus.exerciseSec(sets, runningStartMs = 2_000_000, nowMs = 1_999_000))
        assertEquals(0L, TargetLiftPlus.exerciseSec(emptyList(), null, 0))
    }

    @Test fun runningSetRoundTripsEvenWithABarInTheName() {
        val r = TargetLiftPlus.RunningSet("sess", "Curl | EZ bar", 3, 1_700_000_000_123)
        assertEquals(r, TargetLiftPlus.RunningSet.decode(r.encode()))
        assertNull(TargetLiftPlus.RunningSet.decode(null))
        assertNull(TargetLiftPlus.RunningSet.decode("sess|x|3"))
        assertNull(TargetLiftPlus.RunningSet.decode("sess|notanumber|3|Curl"))
    }

    @Test fun correctingASetReplaysTheSessionsRecords() {
        val base = TargetLiftPlus.records(listOf(set(100.0, 5)))
        fun s(id: String, kg: Double, at: Long) = set(kg, 5).copy(id = id, startTs = at - 21, endTs = at)
        // 110 was a typo for 100: the first set loses its record and the second (105) gains one.
        val typo = TargetLiftPlus.replay(base, listOf(s("a", 110.0, 10), s("b", 105.0, 20)), true)
        assertEquals(3, typo.second["a"]!!.size); assertEquals(0, typo.second["b"]!!.size)
        val fixed = TargetLiftPlus.replay(base, listOf(s("b", 105.0, 20), s("a", 100.0, 10)), true)
        assertEquals(0, fixed.second["a"]!!.size); assertEquals(3, fixed.second["b"]!!.size)
        assertEquals(105.0, fixed.first.maxWeightKg!!, 1e-9)
        assertTrue(TargetLiftPlus.replay(TargetLiftPlus.Records(), listOf(s("a", 110.0, 10), s("b", 120.0, 20)), false).second.isEmpty())
    }
}
