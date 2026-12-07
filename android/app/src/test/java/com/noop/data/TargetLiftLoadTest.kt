package com.noop.data

import com.noop.analytics.StrainScorer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Fork-only (Target): lifting Phase 3 (Muscular load and the optional lifting share of Strain). */
class TargetLiftLoadTest {

    private val edwards = StrainScorer.strainDenominator
    private val banister = StrainScorer.logMapDenominator(StrainScorer.Method.BANISTER, "male")

    @Test fun muscularLoadIsRpeTimesMinutesAndNeedsARating() {
        assertEquals(480.0, TargetLiftLoad.muscularLoad(8.0, 3600)!!, 1e-9)
        assertEquals(225.0, TargetLiftLoad.muscularLoad(5.0, 45 * 60)!!, 1e-9)
        assertNull(TargetLiftLoad.muscularLoad(null, 3600))
        assertNull(TargetLiftLoad.muscularLoad(0.0, 3600))
        assertNull(TargetLiftLoad.muscularLoad(LiftSessionRow("a", "d", 1000, null, "Weightlifting", sessionRpe = 7.0)))
        assertEquals(70.0, TargetLiftLoad.muscularLoad(LiftSessionRow("a", "d", 0, 600, "Weightlifting", sessionRpe = 7.0))!!, 1e-9)
    }

    @Test fun everyRatingHasWords() {
        (1..10).forEach { assertTrue(TargetLiftLoad.rpeLabel(it).isNotBlank()) }
    }

    @Test fun trimpOfUndoesTheLogMap() {
        listOf(10.0, 120.0, 240.0, 900.0).forEach { t ->
            val s = StrainScorer.trimpToStrain(t, edwards)
            assertEquals(t, TargetLiftLoad.trimpOf(s, edwards), t * 0.002)
        }
        assertEquals(0.0, TargetLiftLoad.trimpOf(0.0, edwards), 0.0)
    }

    @Test fun anHourAtRpe8CountsLikeAnHourInEdwardsZone4() {
        assertEquals(240.0, TargetLiftLoad.liftingEdwardsTrimp(8.0, 3600), 1e-9)
        assertEquals(240.0, TargetLiftLoad.extraTrimp(8.0, 3600, null, edwards), 240 * 0.002)
    }

    @Test fun onlyWhatHeartRateMissedIsAdded() {
        val heart = StrainScorer.trimpToStrain(100.0, edwards)
        assertEquals(140.0, TargetLiftLoad.extraTrimp(8.0, 3600, heart, edwards), 1.0)
        val strapAlreadyHigh = StrainScorer.trimpToStrain(400.0, edwards)
        assertEquals(0.0, TargetLiftLoad.extraTrimp(8.0, 3600, strapAlreadyHigh, edwards), 0.0)
        assertEquals(0.0, TargetLiftLoad.extraTrimp(null, 3600, null, edwards), 0.0)
    }

    @Test fun theLiftIsWorthTheSameStrainOnEitherMethod() {
        val e = TargetLiftLoad.combined(null, TargetLiftLoad.extraTrimp(8.0, 3600, null, edwards), edwards)!!
        val b = TargetLiftLoad.combined(null, TargetLiftLoad.extraTrimp(8.0, 3600, null, banister), banister)!!
        assertEquals(e, b, 0.05)
    }

    @Test fun combinedAddsToTheDayAndNeverPassesTheTop() {
        val day = StrainScorer.trimpToStrain(150.0, edwards)
        assertEquals(day, TargetLiftLoad.combined(day, 0.0, edwards))
        assertNull(TargetLiftLoad.combined(null, 0.0, edwards))
        val more = TargetLiftLoad.combined(day, 180.0, edwards)!!
        assertEquals(StrainScorer.trimpToStrain(330.0, edwards), more, 0.05)
        assertTrue(more > day)
        assertTrue(TargetLiftLoad.combined(99.0, 1e9, edwards)!! <= StrainScorer.maxStrain)
    }
}
