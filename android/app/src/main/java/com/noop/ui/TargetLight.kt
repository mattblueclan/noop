package com.noop.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import kotlin.math.max

/**
 * Light-theme fixes (2026-12-10).
 *
 * Today's header is drawn on the sky. In the dark theme the sky is dark, so its wordmark, mark, date and
 * buttons are white. The light theme now uses a pale sky (see `targetSkyLight` in TargetTheme.kt), so the
 * same pieces use the theme's dark text colour instead.
 */
val targetHeaderInk: Color get() = if (Palette.isLight) Palette.textPrimary else Color.White

/** Small text and icons drawn straight on the sky (Sleep and Live pages): the header ink, slightly softer.
 *  Upstream's `textTertiary` and accent blue nearly vanish against the blue sky. */
val targetSkyInk: Color get() = targetHeaderInk.copy(alpha = 0.85f)

/** The empty part of a liquid tube (Key Metrics tile bars) in the light theme. Upstream draws a fixed
 *  near-black track, which looked like a heavy black bar on white tiles. */
val targetLightTubeTrack: Color = Color(0xFFD6E2EE)

/** Switch: true lets a Settings label sit above its control when the two can't share one line. */
const val TARGET_FORM_ROW_WRAP = true

/**
 * A Settings row: the label on the left and the control on the right when both fit on one line;
 * otherwise the label on its own line with the control under it. Upstream always kept one line, so with
 * the wider Montserrat font a wide segmented control squeezed its label into fragments ("Th / em / e").
 * Same height floor and padding as upstream's `SettingsFormRow`, which calls this (one `// fork` line).
 */
@Composable
internal fun TargetFormRow(label: String, control: @Composable () -> Unit) {
    Layout(
        content = {
            Text(label, style = NoopType.body, color = Palette.textPrimary)
            Box { control() }
        },
        modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(vertical = 4.dp),
    ) { measurables, constraints ->
        val gap = 16.dp.roundToPx()
        val stackGap = 8.dp.roundToPx()
        val width = constraints.maxWidth
        val labelWidth = measurables[0].maxIntrinsicWidth(Constraints.Infinity)
        val ctrl = measurables[1].measure(Constraints(maxWidth = width))
        if (labelWidth + gap + ctrl.width <= width) {
            val lab = measurables[0].measure(Constraints(maxWidth = width - gap - ctrl.width))
            val h = max(max(lab.height, ctrl.height), constraints.minHeight)
            layout(width, h) {
                lab.place(0, (h - lab.height) / 2)
                ctrl.place(width - ctrl.width, (h - ctrl.height) / 2)
            }
        } else {
            val lab = measurables[0].measure(Constraints(maxWidth = width))
            val h = max(lab.height + stackGap + ctrl.height, constraints.minHeight)
            layout(width, h) {
                lab.place(0, 0)
                ctrl.place(0, lab.height + stackGap)
            }
        }
    }
}
