package com.noop.data

import com.noop.ui.TARGET_NEED_NIGHT
import com.noop.ui.TargetSources
import java.time.LocalDate
import java.time.ZoneId

/**
 * Fork: keeps a daytime rest the strap scored as sleep off the Sleep tab, by the same rule Today uses
 * ([TargetSources.noOvernightSleep]). With the strap off overnight (an Oura ring on instead) it can score a quiet
 * morning as "last night". Only the strap's own detections are judged: WHOOP exports, the second app's nights and
 * any day the user edited stay as they are. Nothing stored is changed or deleted.
 */
object TargetRealNight {

    /** Wake days whose every session is an unedited strap detection with no real overnight sleep. */
    fun falseDays(
        sessions: List<SleepSession>,
        zone: ZoneId = ZoneId.systemDefault(),
        dayOf: (Long) -> String = TargetSleepSource::localDay,
    ): Set<String> {
        if (!TARGET_NEED_NIGHT) return emptySet()
        return sessions.groupBy { dayOf(it.endTs) }.filter { (day, blocks) ->
            val midnight = runCatching { LocalDate.parse(day).atStartOfDay(zone).toEpochSecond() }.getOrNull()
            midnight != null && blocks.all { it.deviceId.endsWith("-noop") && !it.userEdited } &&
                TargetSources.noOvernightSleep(blocks.map { it.effectiveStartTs to it.endTs }, midnight)
        }.keys
    }

    /** [sessions] without those days. */
    fun real(sessions: List<SleepSession>): List<SleepSession> {
        val drop = falseDays(sessions)
        return if (drop.isEmpty()) sessions else sessions.filter { TargetSleepSource.localDay(it.endTs) !in drop }
    }

    /** [days] with the sleep figures blanked on [falseDays]; every other column stays. */
    fun blankSleep(days: List<DailyMetric>, falseDays: Set<String>): List<DailyMetric> =
        if (falseDays.isEmpty()) days
        else days.map {
            if (it.day !in falseDays) it
            else it.copy(totalSleepMin = null, efficiency = null, deepMin = null, remMin = null, lightMin = null)
        }
}
