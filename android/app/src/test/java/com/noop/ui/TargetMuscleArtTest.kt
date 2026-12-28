package com.noop.ui

import com.noop.data.LiftMuscle
import com.noop.data.TargetExercises
import com.noop.ui.TargetMuscleArt.Lit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Fork-only (Target): which muscles a Pulse scan picture lights and where it looks. */
class TargetMuscleArtTest {
    private val drawn = File("src/main/res/raw/target_body.txt").readLines().filter { it.isNotBlank() }.map { it.split('|', limit = 3) }

    @Test fun everyMuscleIsDrawnOnTheSideItsViewShows() {
        LiftMuscle.entries.forEach { m ->
            val side = if (TargetMuscleArt.viewOf(m).back) "b" else "f"
            val shape = if (m == LiftMuscle.sideDelts) "frontDelts" else m.name
            assertTrue("$m", drawn.any { it[0] == side && it[1] == shape })
        }
        assertEquals(listOf("f", "b"), drawn.filter { it[1] == "outline" }.map { it[0] })
    }

    /** Android's path reader can't split arcs whose two flags run together ("012.89"); every arc needs 7 separate numbers. */
    @Test fun arcsAreWrittenOutInFull() {
        val arc = Regex("[aA]([^a-zA-Z]*)")
        drawn.forEach { (_, name, d) ->
            arc.findAll(d).forEach { assertEquals(name, 7, it.groupValues[1].trim().split(Regex("\\s+")).size) }
        }
    }

    @Test fun savedMusclesBeatTheNameGuess() {
        assertEquals(Lit(setOf(LiftMuscle.triceps), setOf(LiftMuscle.chest)),
            TargetMuscleArt.litOf("Close-grip bench press", LiftMuscle.triceps, listOf(LiftMuscle.chest)))
        assertEquals(Lit(setOf(LiftMuscle.chest)), TargetMuscleArt.litOf("MTS Chest Press", null, emptyList()))
    }

    @Test fun guessesReadCommonNames() {
        mapOf(
            "Lat pulldown" to LiftMuscle.lats, "Leg press" to LiftMuscle.quads, "Seated leg curl" to LiftMuscle.hamstrings,
            "Triceps pushdown" to LiftMuscle.triceps, "Hammer curl" to LiftMuscle.biceps, "Cable row" to LiftMuscle.upperBack,
            "Shoulder press" to LiftMuscle.frontDelts, "Rear delt fly" to LiftMuscle.rearDelts, "Cable fly" to LiftMuscle.chest,
        ).forEach { (n, m) -> assertEquals(n, m, TargetMuscleArt.guess(n)) }
        assertNull(TargetMuscleArt.guess("Turkish get-up"))
    }

    @Test fun aRoutineIsFramedOnItsMostTrainedGroupAndMainWins() {
        val lits = listOf(Lit(setOf(LiftMuscle.chest), setOf(LiftMuscle.triceps)), Lit(setOf(LiftMuscle.lats)), Lit(setOf(LiftMuscle.upperBack)), Lit(setOf(LiftMuscle.triceps)))
        assertEquals(TargetMuscleArt.viewOf(LiftMuscle.lats), TargetMuscleArt.viewForAll(lits))
        val all = TargetMuscleArt.merge(lits)
        assertTrue(LiftMuscle.triceps in all.main)
        assertFalse(LiftMuscle.triceps in all.helping)
        assertEquals(TargetMuscleArt.viewOf(null), TargetMuscleArt.viewForAll(emptyList()))
        TargetExercises.Group.entries.forEach { g -> assertEquals(g, TargetExercises.groupOf(TargetMuscleArt.litFor(g).main.first())) }
    }
}
