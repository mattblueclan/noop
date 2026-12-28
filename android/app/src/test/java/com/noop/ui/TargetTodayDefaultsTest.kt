package com.noop.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TargetTodayDefaultsTest {
    @Test fun aFreshPhoneGetsTheWholeLayout() {
        val saved = TargetTodayDefaults.missing(null, null, null)
        assertEquals("calories,steps,bodyFat,burned,activity,weight", saved["today.keyMetrics"])
        val shown = TodayLayoutPrefs.visibleOrder(saved["today.sectionOrder"], saved["today.hiddenSections"])
        assertEquals(TargetTodayDefaults.visible, shown)
        assertEquals(listOf(TodaySection.HERO, TodaySection.KEY_METRICS, TodaySection.WORKOUTS), shown.take(3))
    }

    @Test fun anArrangedPhoneKeepsItsOwn() {
        assertTrue(TargetTodayDefaults.missing("hero,workouts", "journal", "steps").isEmpty())
        // A drag saves only the order: nothing may be hidden behind the user's back.
        assertEquals(setOf("today.keyMetrics"), TargetTodayDefaults.missing("workouts,hero", null, null).keys)
        assertEquals(setOf("today.sectionOrder", "today.hiddenSections"), TargetTodayDefaults.missing(null, "", "steps").keys)
    }

    @Test fun everySectionIsStillInTheOrder() {
        assertEquals(TodaySection.entries.toSet(), TargetTodayDefaults.order.toSet())
        assertEquals(TodaySection.entries.size, TargetTodayDefaults.order.size)
    }
}
