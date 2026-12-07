package com.noop.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Fork-only (Target): the exercise library's data and its search / rename rules. */
class TargetExercisesTest {

    private fun item(id: String, name: String, primary: LiftMuscle? = null, eq: TargetExercises.Equipment? = null, used: Long? = null) =
        TargetExercises.Item(id, name, primary, emptyList(), eq, used, 0)

    @Test fun everyLibraryLineParsesFully() {
        val lib = TargetExercises.STARTER_LIBRARY
        assertTrue(lib.size >= 85)
        lib.forEach { e ->
            assertNotNull("${e.name}: primary", e.primary)
            assertNotNull("${e.name}: equipment", e.equipment)
            assertFalse("${e.name}: primary repeated", e.primary in e.secondary)
        }
        assertEquals("duplicate names", lib.size, lib.map { it.name.lowercase() }.toSet().size)
    }

    @Test fun everyStarterRoutineExerciseIsInTheLibrary() {
        val names = TargetExercises.STARTER_LIBRARY.map { it.name.lowercase() }.toSet()
        TargetLiftStore.STARTERS.flatMap { it.second }.forEach { (exercise, _) ->
            assertTrue("$exercise missing from library", exercise.lowercase() in names)
        }
    }

    @Test fun everyMuscleHasAGroupAndALabel() {
        LiftMuscle.entries.forEach {
            TargetExercises.groupOf(it)
            assertTrue(TargetExercises.muscleLabel(it).isNotBlank())
        }
    }

    @Test fun searchMatchesEveryWordAndFiltersByGroupAndEquipment() {
        val items = listOf(
            item("1", "Bench press", LiftMuscle.chest, TargetExercises.Equipment.barbell),
            item("2", "Incline dumbbell press", LiftMuscle.chest, TargetExercises.Equipment.dumbbell),
            item("3", "Dumbbell row", LiftMuscle.lats, TargetExercises.Equipment.dumbbell),
        )
        assertEquals(listOf("2"), TargetExercises.filter(items, "press dumb", null, null).map { it.id })
        assertEquals(listOf("2"), TargetExercises.filter(items, "Dumbbell Press - Incline", null, null).map { it.id })
        assertEquals(listOf("3", "2"), TargetExercises.filter(items, "", null, TargetExercises.Equipment.dumbbell).map { it.id })
        assertEquals(listOf("1", "2"), TargetExercises.filter(items, "", TargetExercises.Group.chest, null).map { it.id })
    }

    @Test fun searchPutsRecentlyUsedFirst() {
        val items = listOf(item("a", "Apple"), item("b", "Banana", used = 10), item("c", "Cherry", used = 20))
        assertEquals(listOf("c", "b", "a"), TargetExercises.filter(items, "", null, null).map { it.id })
    }

    @Test fun createIsOfferedOnlyForANewName() {
        val items = listOf(item("1", "Bench press"))
        assertFalse(TargetExercises.canCreate(items, "bench PRESS "))
        assertFalse(TargetExercises.canCreate(items, "  "))
        assertTrue(TargetExercises.canCreate(items, "Bench Press - Incline"))
    }

    @Test fun renamePlanRenamesMergesOrDoesNothing() {
        val bench = item("1", "Bench press")
        val incline = item("2", "Bench Press - Incline")
        val items = listOf(bench, incline)
        assertEquals(TargetExercises.RenamePlan.None, TargetExercises.renamePlan(items, bench, " Bench press "))
        assertEquals(TargetExercises.RenamePlan.Rename("Bench Press"), TargetExercises.renamePlan(items, bench, "Bench Press"))
        assertEquals(TargetExercises.RenamePlan.Rename("Flat bench"), TargetExercises.renamePlan(items, bench, "Flat bench"))
        assertEquals(TargetExercises.RenamePlan.Merge(incline), TargetExercises.renamePlan(items, bench, "bench press - incline"))
    }

    @Test fun equipmentIsGuessedFromTheName() {
        assertEquals(TargetExercises.Equipment.dumbbell, TargetExercises.guessEquipment("Incline dumbbell press"))
        assertEquals(TargetExercises.Equipment.cable, TargetExercises.guessEquipment("Lat pulldown"))
        assertEquals(TargetExercises.Equipment.machine, TargetExercises.guessEquipment("Smith machine bench press"))
        assertEquals(TargetExercises.Equipment.barbell, TargetExercises.guessEquipment("Bench Press - Incline"))
        assertEquals(TargetExercises.Equipment.bodyweight, TargetExercises.guessEquipment("Pull-up"))
        assertEquals(null, TargetExercises.guessEquipment("Sled push"))
    }
}
