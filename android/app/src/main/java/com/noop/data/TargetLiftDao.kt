package com.noop.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert

/**
 * Fork: Room access to upstream's Lift Log tables ([LiftEntities.kt]), which upstream ships on Android
 * with no DAO yet. Target's lifting logger ([TargetLiftStore]) is the only reader and writer. Registered
 * on [WhoopDatabase] by one `// fork` line; a DAO adds no schema, so the schema oracle is unaffected.
 */
@Dao
interface TargetLiftDao {

    // MARK: - Programs (routines)

    @Query("SELECT * FROM liftProgram WHERE deviceId = :deviceId AND archived = 0 ORDER BY updatedAt DESC")
    suspend fun programs(deviceId: String): List<LiftProgramRow>

    @Query("SELECT * FROM liftProgram WHERE id = :id")
    suspend fun program(id: String): LiftProgramRow?

    @Upsert
    suspend fun upsertProgram(row: LiftProgramRow)

    /** How often each routine was run since [since] (epoch s) and when last: Today's Start Workout order. */
    @Query(
        """
        SELECT programId AS id, COUNT(*) AS count, MAX(startTs) AS lastTs FROM liftSession
        WHERE deviceId = :deviceId AND programId IS NOT NULL AND startTs >= :since GROUP BY programId
        """
    )
    suspend fun routineUse(deviceId: String, since: Long): List<TargetRoutineUse>

    /** Every routine session since [since] (epoch s): the smart Start Workout list's rotation (TargetSmartPick). */
    @Query("SELECT programId AS id, startTs AS ts FROM liftSession WHERE deviceId = :deviceId AND programId IS NOT NULL AND startTs >= :since")
    suspend fun routineSessions(deviceId: String, since: Long): List<TargetRoutineSession>

    /** When each main muscle group was last trained (working sets only) since [since]. */
    @Query(
        """
        SELECT ls.primaryMuscle AS muscle, MAX(se.startTs) AS ts FROM liftSet ls JOIN liftSession se ON se.id = ls.sessionId
        WHERE ls.deviceId = :deviceId AND ls.isWarmup = 0 AND ls.primaryMuscle IS NOT NULL AND se.startTs >= :since
        GROUP BY ls.primaryMuscle
        """
    )
    suspend fun musclesLastWorked(deviceId: String, since: Long): List<TargetMuscleLast>

    /** The main muscle group of each routine's exercises, from the exercise library. */
    @Query(
        """
        SELECT i.programId AS id, e.primaryMuscle AS muscle FROM liftProgramItem i
        JOIN liftExercise e ON e.deviceId = :deviceId AND e.name = i.exercise COLLATE NOCASE
        WHERE e.primaryMuscle IS NOT NULL
        """
    )
    suspend fun routineMuscles(deviceId: String): List<TargetRoutineMuscle>

    @Query("UPDATE liftProgram SET archived = 1, updatedAt = :now WHERE id = :id")
    suspend fun archiveProgram(id: String, now: Long)

    @Query("SELECT * FROM liftProgramItem WHERE programId = :programId ORDER BY ord")
    suspend fun programItems(programId: String): List<LiftProgramItemRow>

    @Query("DELETE FROM liftProgramItem WHERE programId = :programId")
    suspend fun deleteProgramItems(programId: String)

    @Upsert
    suspend fun upsertProgramItems(rows: List<LiftProgramItemRow>)

    // MARK: - Exercise vocabulary

    @Query("SELECT * FROM liftExercise WHERE deviceId = :deviceId ORDER BY lastUsedTs DESC, name COLLATE NOCASE")
    suspend fun exercises(deviceId: String): List<LiftExerciseRow>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertExerciseIfNew(row: LiftExerciseRow)

    @Query("UPDATE liftExercise SET lastUsedTs = :ts WHERE deviceId = :deviceId AND name = :name")
    suspend fun touchExercise(deviceId: String, name: String, ts: Long)

    @Query("SELECT * FROM liftExercise WHERE deviceId = :deviceId AND name = :name COLLATE NOCASE LIMIT 1")
    suspend fun exerciseNamed(deviceId: String, name: String): LiftExerciseRow?

    @Query("UPDATE liftExercise SET name = :name, primaryMuscle = :primary, secondaryMuscles = :secondary WHERE id = :id")
    suspend fun updateExercise(id: String, name: String, primary: String?, secondary: String?)

    @Query("DELETE FROM liftExercise WHERE id = :id")
    suspend fun deleteExercise(id: String)

    /** Rename an exercise in every logged set (history follows the new name). */
    @Query("UPDATE liftSet SET exercise = :newName WHERE deviceId = :deviceId AND exercise = :oldName COLLATE NOCASE")
    suspend fun renameInSets(deviceId: String, oldName: String, newName: String)

    /** Rename an exercise in every routine line. */
    @Query("UPDATE liftProgramItem SET exercise = :newName WHERE deviceId = :deviceId AND exercise = :oldName COLLATE NOCASE")
    suspend fun renameInRoutines(deviceId: String, oldName: String, newName: String)

    @Query("SELECT exercise AS name, COUNT(*) AS count FROM liftSet WHERE deviceId = :deviceId GROUP BY exercise COLLATE NOCASE")
    suspend fun setCounts(deviceId: String): List<TargetNameCount>

    @Query(
        """
        SELECT DISTINCT p.name FROM liftProgramItem i JOIN liftProgram p ON p.id = i.programId
        WHERE i.deviceId = :deviceId AND p.archived = 0 AND i.exercise = :name COLLATE NOCASE ORDER BY p.name
        """
    )
    suspend fun routinesUsing(deviceId: String, name: String): List<String>

    @Query("UPDATE liftProgramItem SET restSec = :sec WHERE programId = :programId AND exercise = :exercise COLLATE NOCASE")
    suspend fun setRoutineRest(programId: String, exercise: String, sec: Int?)

    @Query("SELECT * FROM liftSet WHERE sessionId IN (:ids) ORDER BY ord")
    suspend fun setsForSessions(ids: List<String>): List<LiftSetEntity>

    // MARK: - Sessions

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSession(row: LiftSessionRow)

    @Query("SELECT * FROM liftSession WHERE id = :id")
    suspend fun session(id: String): LiftSessionRow?

    @Query("SELECT * FROM liftSession WHERE deviceId = :deviceId AND endTs IS NULL ORDER BY startTs DESC LIMIT 1")
    suspend fun openSession(deviceId: String): LiftSessionRow?

    @Query("UPDATE liftSession SET endTs = :endTs WHERE id = :id")
    suspend fun endSession(id: String, endTs: Long)

    @Query("UPDATE liftSession SET startTs = :startTs, endTs = :endTs WHERE id = :id")
    suspend fun setSessionTimes(id: String, startTs: Long, endTs: Long)

    @Query("UPDATE liftSession SET sessionRpe = :rpe WHERE id = :id")
    suspend fun setSessionRpe(id: String, rpe: Double?)

    @Query("SELECT * FROM liftSession WHERE deviceId = :deviceId AND endTs IS NOT NULL ORDER BY startTs DESC LIMIT :limit")
    suspend fun recentSessions(deviceId: String, limit: Int): List<LiftSessionRow>

    @Query("SELECT * FROM liftSession WHERE deviceId = :deviceId AND startTs >= :from AND startTs < :to")
    suspend fun sessionsBetween(deviceId: String, from: Long, to: Long): List<LiftSessionRow>

    @Query("DELETE FROM liftSession WHERE id = :id")
    suspend fun deleteSession(id: String)

    // MARK: - Sets

    @Upsert
    suspend fun upsertSet(row: LiftSetEntity)

    @Query("DELETE FROM liftSet WHERE id = :id")
    suspend fun deleteSet(id: String)

    @Query("DELETE FROM liftSet WHERE sessionId = :sessionId")
    suspend fun deleteSetsForSession(sessionId: String)

    @Query("SELECT * FROM liftSet WHERE sessionId = :sessionId ORDER BY ord")
    suspend fun setsForSession(sessionId: String): List<LiftSetEntity>

    /** The sets of [exercise] from the most recent OTHER session that has any: "what did I lift last time". */
    @Query(
        """
        SELECT * FROM liftSet WHERE deviceId = :deviceId AND exercise = :exercise COLLATE NOCASE AND sessionId = (
            SELECT ls.sessionId FROM liftSet ls JOIN liftSession se ON se.id = ls.sessionId
            WHERE ls.deviceId = :deviceId AND ls.exercise = :exercise COLLATE NOCASE AND ls.sessionId != :excludeSessionId
            ORDER BY se.startTs DESC LIMIT 1
        ) ORDER BY setIndex
        """
    )
    suspend fun lastSetsFor(deviceId: String, exercise: String, excludeSessionId: String): List<LiftSetEntity>

    /** Every set of [exercise] with its session's start, newest session first (exercise history). */
    @Query(
        """
        SELECT ls.*, se.startTs AS sessionStartTs FROM liftSet ls JOIN liftSession se ON se.id = ls.sessionId
        WHERE ls.deviceId = :deviceId AND ls.exercise = :exercise COLLATE NOCASE
        ORDER BY se.startTs DESC, ls.setIndex
        """
    )
    suspend fun historyFor(deviceId: String, exercise: String): List<LiftSetWithStart>
}

/** One routine's use count and last start (epoch s). */
data class TargetRoutineUse(val id: String, val count: Int, val lastTs: Long)

data class TargetRoutineSession(val id: String, val ts: Long)

data class TargetMuscleLast(val muscle: String, val ts: Long)

data class TargetRoutineMuscle(val id: String, val muscle: String)

/** A set plus the start of the session it belongs to (for exercise history). */
data class LiftSetWithStart(
    @androidx.room.Embedded val set: LiftSetEntity,
    val sessionStartTs: Long,
)
