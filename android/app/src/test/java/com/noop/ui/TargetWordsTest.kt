package com.noop.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Fork-only (Target): lifting reads "Workout", everything else "Activity". */
class TargetWordsTest {

    @Test fun liftingIsAWorkoutEverythingElseAnActivity() {
        assertTrue(TargetWords.isWorkout("Weightlifting"))
        assertTrue(TargetWords.isWorkout("strength"))
        assertFalse(TargetWords.isWorkout("Sauna"))
        assertFalse(TargetWords.isWorkout("Running"))
        assertFalse(TargetWords.isWorkout(null))
    }

    @Test fun textFollowsTheSport() {
        assertEquals("End activity", TargetWords.forSport("End workout", "Sauna"))
        assertEquals("End this activity?", TargetWords.forSport("End this workout?", "Racquetball"))
        assertEquals("Activity in progress, Sauna, 12:00. Return to activity.",
            TargetWords.forSport("Workout in progress, Sauna, 12:00. Return to workout.", "Sauna"))
        assertEquals("End workout", TargetWords.forSport("End workout", "Weightlifting"))
        assertEquals("End workout", TargetWords.forSport("End workout", null))
        assertEquals("Training beenden", TargetWords.forSport("Training beenden", "Sauna"))
    }
}
