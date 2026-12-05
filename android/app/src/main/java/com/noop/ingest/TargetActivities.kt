package com.noop.ingest

import androidx.health.connect.client.records.ExerciseSessionRecord as EX

/**
 * Fork-only (Target): activities the upstream catalogue lacks, appended to [ExerciseTypes.EXTRA] so
 * they show in the workout picker and the one-tap start row. Health Connect has no type for any of
 * them, so each writes back as "Other" and keeps its own label on our rows.
 *
 * Two names deliberately match the WHOOP export's own spelling, so imported history and new sessions
 * group together in Workouts (grouping folds case and spaces only): WHOOP's "Yard Work/Gardening" and
 * "Cleaning".
 */
object TargetActivities {
    val EXTRA: List<Pair<String, Int>> = listOf(
        "Sauna" to EX.EXERCISE_TYPE_OTHER_WORKOUT,
        "Hot tub" to EX.EXERCISE_TYPE_OTHER_WORKOUT,
        "Yard work/Gardening" to EX.EXERCISE_TYPE_OTHER_WORKOUT,
        "Cleaning" to EX.EXERCISE_TYPE_OTHER_WORKOUT,
    )
}
