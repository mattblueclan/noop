package com.noop.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.unit.em
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.layout.layout
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/** Header layout switch: true = the brand title replaces Today's centred spaced-out wordmark row. */
const val TARGET_BRAND_HEADER = true

/** Header switch (2026-12-05): true hides the Today header's sync-status chip ("✓ 2m"). Sync state stays
 *  It also took the tap that asks for a reconnect; the strap's own screens still offer that. The full syncing
 *  note on Today is a separate card and is unaffected. */
const val TARGET_HIDE_SYNC_CHIP = true

/** Header switch (2026-12-05): true hides the Today header's "+" (Quick actions). Its menu held the Updates
 *  inbox and shortcuts to other screens; the screens are also on the More tab. */
const val TARGET_HIDE_QUICK_ADD = true

/** Today switch (2026-12-05): true drops the "Key Metrics" header and pulls the tiles up under the
 *  Recovery / Strain / Sleep card, so all the day's numbers read as one block. Editing the tiles moves
 *  to the header's sliders button ("Edit metrics"). */
const val TARGET_JOIN_METRICS = true

/** Today switch (2026-12-05): true hides the small source badge ("WHOOP") clipped onto the hero card's top
 *  edge. Data sources at the bottom of Today still names every source. */
const val TARGET_HIDE_HERO_SOURCE = true

/** Today's section rhythm for Target's own sections: 24dp between sections, 8dp from a header to its
 *  content. The screen's list already puts [TODAY_ROW_GAP] between items. */
val TARGET_SECTION_GAP = 24.dp
val TODAY_ROW_GAP = 12.dp

/**
 * Lays the content out [by] higher than its slot and reports a height [by] shorter, so the gap above it
 * shrinks without negative padding (which Compose forbids). Used to close the list's row gap between the
 * hero card and the Key Metrics tiles down to the tiles' own 8dp.
 */
fun Modifier.targetPullUp(by: Dp): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    val px = by.roundToPx()
    layout(placeable.width, (placeable.height - px).coerceAtLeast(0)) { placeable.place(0, -px) }
}

/**
 * Reports a height [by] shorter than the content, which still draws in full, so what follows sits closer.
 * On Today's header it cancels the list's row gap: the date line's own inset then leaves the same space
 * above the rings card as the 8dp below it.
 */
fun Modifier.targetTrimBottom(by: Dp): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    layout(placeable.width, (placeable.height - by.roundToPx()).coerceAtLeast(0)) { placeable.place(0, 0) }
}

/**
 * Fork-only (Target): the Today header's title block. On the current day it shows the live Target mark
 * beside "Target"; on a past day it shows that day's name instead ("Yesterday", "Tuesday"), so it is
 * always clear which day is on screen. The date line sits underneath with the Arrange (customise
 * layout) button at its end, which used to share the now-removed wordmark row.
 *
 * Plugged into LiquidTodayHeader's `brand` slot from TodayScreen (two `// fork` lines there).
 */
@Composable
fun TargetHeaderTitle(
    vm: AppViewModel,
    pastDayTitle: String?,
    date: String,
    onEditMetrics: (() -> Unit)? = null,
    /** How many days back the screen is (0 = today), and how to move: the ‹ › arrows and "Today" chip. */
    dayOffset: Int = 0,
    onDay: ((Int) -> Unit)? = null,
    onCustomize: () -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    val skyShadow = Shadow(color = Color.Black.copy(alpha = if (Palette.isLight) 0f else 0.4f), offset = Offset(0f, 1f), blurRadius = 10f)
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        // One height for the wordmark and a day's name, so the rings card doesn't move between days.
        Row(Modifier.heightIn(min = 36.dp), verticalAlignment = Alignment.CenterVertically) {
            if (pastDayTitle == null) {
                TargetLiveMark(vm, size = 30.dp)
                Spacer(Modifier.width(10.dp))
            }
            if (pastDayTitle == null) {
                TargetWordmark(
                    style = NoopType.number(26f, weight = FontWeight.Bold).copy(shadow = skyShadow),
                    color = targetHeaderInk,
                    accent = if (Palette.isLight) Palette.accent else Color.White,
                )
            } else {
                Text(
                    pastDayTitle,
                    style = NoopType.number(28f, weight = FontWeight.Bold).copy(shadow = skyShadow),
                    color = targetHeaderInk,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                // Back to today: shown only on a past day, so the way home is always one tap.
                if (onDay != null) {
                    Spacer(Modifier.width(10.dp))
                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(targetHeaderInk.copy(alpha = 0.16f))
                            .clickable(onClickLabel = "Back to today") { onDay(0) }
                            .padding(start = 10.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Today", style = NoopType.subhead, color = targetHeaderInk)
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = targetHeaderInk, modifier = Modifier.size(16.dp))
                    }
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            // ‹ date ›: the day arrows (the date itself opens the calendar, through the header's own tap).
            if (onDay != null) DayArrow(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Previous day", enabled = true) { onDay(dayOffset + 1) }
            Icon(Icons.Filled.CalendarMonth, contentDescription = null, tint = targetHeaderInk.copy(alpha = 0.78f), modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(4.dp))
            TargetFitText(
                date,
                style = NoopType.caption.copy(shadow = skyShadow.copy(blurRadius = 8f)),
                color = targetHeaderInk.copy(alpha = 0.78f),
                modifier = Modifier.weight(1f, fill = false),
            )
            if (onDay != null) DayArrow(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Next day", enabled = dayOffset > 0) { onDay((dayOffset - 1).coerceAtLeast(0)) }
            Spacer(Modifier.width(8.dp))
            Box {
                Box(
                    modifier = Modifier.size(28.dp).clip(CircleShape).clickable(
                        onClickLabel = "Customise Today",
                        onClick = { if (onEditMetrics != null) menuOpen = true else onCustomize() },
                    ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Filled.Tune, contentDescription = "Customise Today", tint = targetHeaderInk.copy(alpha = 0.85f), modifier = Modifier.size(18.dp))
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }, modifier = Modifier.background(Palette.surfaceRaised)) {
                    DropdownMenuItem(
                        text = { Text("Edit metrics", style = NoopType.body, color = Palette.textPrimary) },
                        onClick = { menuOpen = false; onEditMetrics?.invoke() },
                    )
                    DropdownMenuItem(
                        text = { Text("Arrange sections", style = NoopType.body, color = Palette.textPrimary) },
                        onClick = { menuOpen = false; onCustomize() },
                    )
                }
            }
        }
    }
}

@Composable
private fun DayArrow(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier.size(28.dp).clip(CircleShape)
            .clickable(enabled = enabled, onClickLabel = label, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = label, tint = targetHeaderInk.copy(alpha = if (enabled) 0.95f else 0.3f), modifier = Modifier.size(22.dp))
    }
}

/**
 * The Target wordmark (concept B, branding/wordmark-concepts.html): "TARGET" in bold capitals with the
 * "A" replaced by the Blue Clan archer's arrowhead, a solid point with a notched base and no crossbar.
 * The arrowhead is an inline placeholder sized in em, so it sits on the baseline at cap height and
 * scales with whatever font size the style carries. A text shadow in the style is echoed under the
 * arrowhead so the glyph matches its neighbours on the sky.
 */
@Composable
fun TargetWordmark(style: TextStyle, color: Color, accent: Color = color, modifier: Modifier = Modifier) {
    val text = buildAnnotatedString {
        append("T")
        appendInlineContent("arrowA", "A")
        append("RGET")
    }
    val shadow = style.shadow
    val arrow = InlineTextContent(
        Placeholder(width = 0.70.em, height = 0.70.em, placeholderVerticalAlign = PlaceholderVerticalAlign.AboveBaseline),
    ) {
        Canvas(Modifier.fillMaxSize()) {
            // 70x70 design box from the concept page, with a small side gap for letter spacing.
            val s = size.height / 70f
            val inset = (size.width - 64.4f * s) / 2f
            fun arrowPath(dx: Float, dy: Float) = Path().apply {
                moveTo(inset + 32.2f * s + dx, 0f + dy)
                lineTo(inset + 62.6f * s + dx, 70f * s + dy)
                lineTo(inset + 32.2f * s + dx, 52f * s + dy)
                lineTo(inset + 1.8f * s + dx, 70f * s + dy)
                close()
            }
            if (shadow != null) drawPath(arrowPath(shadow.offset.x, shadow.offset.y), shadow.color.copy(alpha = shadow.color.alpha * 0.6f))
            drawPath(arrowPath(0f, 0f), accent)
        }
    }
    Text(
        text,
        style = style.copy(letterSpacing = 0.04.em),
        color = color,
        maxLines = 1,
        modifier = modifier,
        inlineContent = mapOf("arrowA" to arrow),
    )
}

/**
 * The Target mark with a live heartbeat: while the strap streams heart rate, the pulse line spikes once
 * per beat at the measured rate. With no live heart rate it holds still and dims, which doubles as an
 * at-a-glance "strap connected?" signal. The rate is bucketed to 4 bpm so small wobbles don't restart
 * the animation.
 */
@Composable
fun TargetLiveMark(vm: AppViewModel, size: Dp) {
    val live by vm.live.collectAsStateWithLifecycle()
    val bpm = live.heartRate?.takeIf { live.connected && it in 30..220 }
    val dim by animateFloatAsState(if (bpm != null) 1f else 0.55f, tween(400, easing = FastOutSlowInEasing), label = "markDim")
    // Battery saver / "Remove animations" (#909): hold the mark still, as every idle loop in the app does.
    val poseStill = rememberPoseStill()
    val beat = if (bpm == null || poseStill) 0f else {
        val bucket = (bpm / 4) * 4
        key(bucket) {
            val period = (60_000 / bucket.coerceAtLeast(30))
            val t = rememberInfiniteTransition(label = "heartbeat")
            val v by t.animateFloat(
                initialValue = 0f, targetValue = 0f,
                animationSpec = infiniteRepeatable(
                    keyframes {
                        durationMillis = period
                        0f at 0 using LinearEasing
                        1f at (period * 0.08f).toInt() using FastOutSlowInEasing
                        0f at (period * 0.35f).toInt() using LinearEasing
                        0f at period
                    },
                    repeatMode = RepeatMode.Restart,
                ),
                label = "beat",
            )
            v
        }
    }
    Box(Modifier.alpha(dim)) {
        TargetMark(size = size, ringColor = targetHeaderInk, beat = beat)
    }
}
