package com.noop.data

import android.content.Context
import com.noop.analytics.LiftMetrics
import com.noop.analytics.StrainScorer
import com.noop.ui.NoopPrefs
import kotlin.math.exp
import kotlin.math.ln

/**
 * Fork: lifting Phase 3. Session RPE, Muscular load, and the optional (off by default) share of
 * lifting in Strain.
 *
 * **Muscular load** is upstream's Foster session load ([LiftMetrics.sessionLoad]): session RPE (1–10)
 * × minutes. It is the one figure validated for both lifting and cardio, and it is arithmetic the user
 * can redo by hand.
 *
 * **Lifting in Strain** is an ESTIMATE, which is why it is a setting and off by default. Upstream
 * keeps Strain heart-rate only on purpose (see `LiftMetrics.kt`). Heart rate under-reads lifting:
 * a hard set of squats barely moves it. When the setting is on, a rated session is turned into an
 * equivalent Edwards TRIMP by reading RPE ÷ 2 as Edwards' 1–5 zone weight:
 *
 *     lifting TRIMP = minutes × RPE / 2   (= Muscular load / 2)
 *
 * so 60 minutes at RPE 8 counts like 60 minutes in Edwards zone 4. Only the part heart rate did NOT
 * already count is added: extra = max(0, lifting TRIMP − the paired workout's own heart TRIMP). The
 * day's Strain is then re-mapped from (heart TRIMP + extra) through upstream's log map, so the lift
 * is never counted twice and a session the strap already scored high adds nothing.
 *
 * Nothing stored changes: the day row, the workout's strain and every export stay heart-rate only.
 */
object TargetLiftLoad {

    // MARK: - Session RPE

    /** Borg CR-10 words for each rating, shown beside the number. */
    fun rpeLabel(rpe: Int): String = when (rpe) {
        1 -> "Very easy"
        2 -> "Easy"
        3 -> "Moderate"
        4 -> "Somewhat hard"
        5, 6 -> "Hard"
        7, 8 -> "Very hard"
        9 -> "Near max"
        else -> "Max effort"
    }

    /** Muscular load (arbitrary units): RPE × minutes. Null when the session was not rated. */
    fun muscularLoad(sessionRpe: Double?, durationSec: Long): Double? =
        LiftMetrics.sessionLoad(sessionRpe, durationSec.coerceIn(0, Int.MAX_VALUE.toLong()).toInt())

    fun muscularLoad(session: LiftSessionRow): Double? =
        session.endTs?.let { muscularLoad(session.sessionRpe, it - session.startTs) }

    fun formatLoad(load: Double): String = Math.round(load).toString()

    // MARK: - The setting

    private const val PREF = "target.liftInStrain"

    fun countsInStrain(context: Context): Boolean = NoopPrefs.of(context).getBoolean(PREF, false)
    fun setCountsInStrain(context: Context, on: Boolean) = NoopPrefs.of(context).edit().putBoolean(PREF, on).apply()

    // MARK: - Lifting share of Strain (pure)

    /** Strain (0–100) back to the TRIMP that produced it, on the log map's [denominator]. */
    fun trimpOf(strain: Double, denominator: Double): Double {
        if (strain <= 0 || !(denominator > 1)) return 0.0
        return exp(strain / StrainScorer.maxStrain * ln(denominator)) - 1.0
    }

    /** One rated session's lifting TRIMP on the Edwards scale. */
    fun liftingEdwardsTrimp(sessionRpe: Double?, durationSec: Long): Double =
        (muscularLoad(sessionRpe, durationSec) ?: 0.0) / 2.0

    /**
     * The TRIMP a session adds beyond what heart rate counted, on the scale of [denominator] (the user's
     * Strain method). [heartStrain] is the paired workout's own strain, null when the strap had none.
     */
    fun extraTrimp(sessionRpe: Double?, durationSec: Long, heartStrain: Double?, denominator: Double): Double {
        val edwards = liftingEdwardsTrimp(sessionRpe, durationSec)
        if (edwards <= 0) return 0.0
        // Edwards TRIMP → its strain → the same strain's TRIMP on the user's method, so a Banister user
        // gets the same lift-equivalent strain as an Edwards user.
        val asStrain = StrainScorer.trimpToStrain(edwards, StrainScorer.strainDenominator)
        val lifting = trimpOf(asStrain, denominator)
        val heart = heartStrain?.let { trimpOf(it, denominator) } ?: 0.0
        return (lifting - heart).coerceAtLeast(0.0)
    }

    /** Heart-only day Strain with the lifting extra folded in. */
    fun combined(heartStrain: Double?, extra: Double, denominator: Double): Double? {
        if (extra <= 0) return heartStrain
        val base = heartStrain?.let { trimpOf(it, denominator) } ?: 0.0
        return StrainScorer.trimpToStrain(base + extra, denominator).coerceAtMost(StrainScorer.maxStrain)
    }

    // MARK: - Per day (store)

    /** A day's lifting extra (on the user's method's scale) and how many rated sessions made it. */
    data class DayLift(val extraTrimp: Double, val sessions: Int, val denominator: Double)

    /**
     * The lifting extra for sessions that started in [from, to). Null when the setting is off or no
     * finished, rated session falls in the window.
     */
    suspend fun dayLift(context: Context, repo: WhoopRepository, deviceId: String, strapId: String, from: Long, to: Long, sex: String): DayLift? {
        if (!countsInStrain(context)) return null
        val sessions = TargetLiftStore.from(context).sessionsBetween(deviceId, from, to)
            .filter { it.endTs != null && (it.sessionRpe ?: 0.0) > 0 }
        if (sessions.isEmpty()) return null
        val d = StrainScorer.logMapDenominator(NoopPrefs.effortMethod(context), sex)
        val workouts = runCatching { repo.workoutsUnion(strapId, from - 3600, to + 86400) }.getOrDefault(emptyList())
        val extra = sessions.sumOf { s ->
            val w = workouts.firstOrNull { kotlin.math.abs(it.startTs - s.startTs) <= 120 }
            extraTrimp(s.sessionRpe, s.endTs!! - s.startTs, w?.strain, d)
        }
        return if (extra > 0) DayLift(extra, sessions.size, d) else null
    }
}
