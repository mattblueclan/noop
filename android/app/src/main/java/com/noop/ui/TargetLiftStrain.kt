package com.noop.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.noop.data.TargetLift
import com.noop.data.TargetLiftLoad
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.ZoneId

/**
 * Fork: lifting Phase 3 on screen. The Lift Log's "Count lifting in Strain" switch, and the hook that
 * gives Today the selected day's lifting extra. The maths and its reasoning are in [TargetLiftLoad].
 */

/** Lift Log card: the off-by-default setting, with what it does in plain words. */
@Composable
fun TargetLiftStrainCard() {
    val context = LocalContext.current
    var on by remember { mutableStateOf(TargetLiftLoad.countsInStrain(context)) }
    NoopCard(padding = Metrics.cardPadding) {
        Column(verticalArrangement = Arrangement.spacedBy(Metrics.space6)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Count lifting in Strain", style = NoopType.headline, color = Palette.textPrimary, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(Metrics.space8))
                Switch(
                    checked = on,
                    onCheckedChange = { on = it; TargetLiftLoad.setCountsInStrain(context, it) },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Palette.surfaceBase,
                        checkedTrackColor = Palette.accent,
                        uncheckedThumbColor = Palette.textSecondary,
                        uncheckedTrackColor = Palette.surfaceInset,
                        uncheckedBorderColor = Palette.textTertiary,
                    ),
                )
            }
            Text(
                "Heart rate under-counts lifting. When on, rated sessions add to Today's Strain whatever the strap " +
                    "missed (minutes × RPE ÷ 2). An estimate: saved scores stay heart-rate only.",
                style = NoopType.footnote, color = Palette.textSecondary,
            )
        }
    }
}

/**
 * The lifting extra for [day] (sessions starting that calendar day), re-read every minute so a session
 * rated a moment ago shows up. Null when the setting is off or nothing rated adds anything.
 */
@Composable
fun rememberTargetDayLift(vm: AppViewModel, day: LocalDate, sex: String): TargetLiftLoad.DayLift? {
    val context = LocalContext.current
    val value by produceState<TargetLiftLoad.DayLift?>(null, day, sex) {
        val zone = ZoneId.systemDefault()
        while (true) {
            value = runCatching {
                TargetLiftLoad.dayLift(
                    context, vm.repo, vm.deviceId, vm.activeStrapId,
                    day.atStartOfDay(zone).toEpochSecond(), day.plusDays(1).atStartOfDay(zone).toEpochSecond(), sex,
                )
            }.getOrNull()
            delay(60_000)
        }
    }
    return value
}

/** The Strain ring caption while lifting adds to Strain: "WHOOP + 2.3 lifting" on the user's scale. */
fun targetLiftCaption(base: String?, heart: Double?, combined: Double?, scale: EffortScale): String? {
    if (combined == null || heart == null || combined <= heart) return base
    val share = UnitFormatter.effortDisplay(combined, scale).toDoubleOrNull()?.let { c ->
        UnitFormatter.effortDisplay(heart, scale).toDoubleOrNull()?.let { h -> c - h }
    }
    val txt = share?.let { "+" + TargetLift.formatNumber(Math.round(it * 10) / 10.0) } ?: "+"
    return "${base ?: "WHOOP"} $txt lifting"
}
