package com.noop.ui

/**
 * Fork: Target's own What's New entries, shown above upstream's list ([AppChangelog]) in the What's New sheet.
 * Kept in this file, and not written by Tools/appchangelog-gen.py, so upstream merges and the Swift app are untouched.
 *
 * Before a release, add its entry at the top. Update [VERSION] with it: a new value makes the sheet open once after the
 * update. Items are plain text: the sheet does not render Markdown.
 */
object TargetChangelog {
    /** The newest entry's version. */
    const val VERSION = "12.2.9"

    /** Newest first. */
    val releases: List<AppChangelog.Release> = listOf(
        AppChangelog.Release(
            version = "12.2.9",
            title = "Edit a finished activity",
            date = "December 2026",
            items = listOf(
                "Change the time of a finished activity or workout. Open it and tap Edit to set when it started, when it ended, or how many minutes it lasted. You can also change which activity it was.",
                "Strain, calories and heart rate are worked out again for the new time, and you see the new numbers before you save.",
                "This also works for activities Target detected and you accepted.",
            ),
        ),
        AppChangelog.Release(
            version = "12.2.8",
            title = "A timer by the clock, and sleep that arrives by itself",
            date = "December 2026",
            items = listOf(
                "A timer beside the phone's clock while an activity or workout is running, so you can follow it from any other app. Tap it to go back to the session.",
                "Fix a finished set: tap its weight or reps and type the right number. Its time is kept.",
                "Nights from a second app, such as Oura, now arrive by themselves. Target looks for last night's sleep from the first time you unlock the phone in the morning and keeps looking until it is there.",
                "An empty Sleep ring says which app it is waiting for.",
                "The space above and below the three rings on Today is now the same, on every day.",
            ),
        ),
        AppChangelog.Release(
            version = "12.2.7",
            title = "Real nights only, and clearer text",
            date = "December 2026",
            items = listOf(
                "The Sleep page no longer scores a quiet daytime rest as last night's sleep. With no sleep overnight it says so and shows the last real night.",
                "A night needs at least one hour of sleep between midnight and 6 AM. Sleep you added or edited, imported history and nights from a second app are not affected.",
                "The Live page shows the strap's full name.",
                "Small text and icons on the sky background are easier to read in both themes.",
            ),
        ),
        AppChangelog.Release(
            version = "12.2.6",
            title = "Target's own release notes",
            date = "December 2026",
            items = listOf(
                "What's New now shows Target's own notes. The changes from 12.2.5 are listed just below.",
            ),
        ),
        AppChangelog.Release(
            version = "12.2.5",
            title = "Muscle pictures and a tidier Today",
            date = "December 2026",
            items = listOf(
                "Muscle pictures: routines, exercises and live workouts show the muscles they work, strong for the main one and softer for the ones that help.",
                "Pick by muscle: the Exercises screen opens with a grid of muscle groups to tap.",
                "Body map: the finish screen shows everything the workout trained, front and back.",
                "Routines show about how long they take and when they were last done, and a live workout has a progress strip.",
                "Workouts stay open when you turn the phone, switch the screen off or reopen the app.",
                "Today's Sessions lists every activity and workout of the day. Lifting sessions that had gone missing are restored; some may lack strain or heart rate.",
                "Tap the Sleep ring on Today to open the Sleep page.",
                "Text on Today shrinks or wraps instead of being cut off.",
                "Phones where Today was never customized start with a simpler layout. A layout you arranged stays as it is, and Edit metrics now lists every hidden tile.",
                "Fewer notifications: only a low strap battery and alarms you set. Everything else waits under the bell.",
                "Taking the strap off overnight no longer looks like a workout, and a suggestion you dismissed does not come back.",
            ),
        ),
    )
}
