package com.noop.ui

/**
 * Fork: "Workout" means lifting (strength training); everything else (sauna, racquetball, yard work,
 * a run) is an "Activity". Upstream calls every live session a workout, so the live screens, the end
 * and delete dialogs and Today's "return to" card pass their text through [forSport].
 *
 * Only on-screen English wording changes: stored sport names, logs and translations are untouched
 * (a translated string has no "workout" in it to replace, so it passes through as it was).
 */
object TargetWords {

    /** Sports that read as a Workout. Lifting and strength only. */
    val WORKOUT_SPORTS = setOf("Strength", "Weightlifting", "Powerlifting", "Bodybuilding", "Calisthenics", "CrossFit")

    fun isWorkout(sport: String?): Boolean = sport != null && WORKOUT_SPORTS.any { it.equals(sport, ignoreCase = true) }

    /** [text] as written for a lifting session, or with workout → activity for anything else. */
    fun forSport(text: String, sport: String?): String =
        if (sport == null || isWorkout(sport)) text
        else text.replace("Workouts", "Activities").replace("workouts", "activities")
            .replace("Workout", "Activity").replace("workout", "activity")
}
