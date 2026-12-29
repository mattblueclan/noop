package com.noop.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.statusBars
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/** Today switch (2026-12-05): true keeps the header (Target mark, wordmark, date and the controls beside
 *  them) pinned to the top of the screen while the sections scroll underneath. */
const val TARGET_PIN_HEADER = true

/** Today switch (2026-12-05): true hides the "Provenance · Data sources" footer at the bottom of Today,
 *  including its collapsed "Synced from WHOOP" line. More → Data sources still lists every source. */
const val TARGET_HIDE_SOURCES = true

/** The list's side inset (LazyScreenScaffold's contentPadding), which the pinned backdrop bleeds across. */
private val LIST_SIDE_INSET = 28.dp

/**
 * Today's header row as a LazyColumn item: a sticky header while [TARGET_PIN_HEADER] is on, so it rides
 * up with the list until it reaches the top and then stays there. Replaces the header's `item {` in
 * TodayScreen (one `// fork` line).
 */
@OptIn(ExperimentalFoundationApi::class)
fun LazyListScope.targetHeaderItem(content: @Composable LazyItemScope.() -> Unit) {
    if (TARGET_PIN_HEADER) stickyHeader { Box(Modifier.targetTrimBottom(TODAY_ROW_GAP)) { content() } } else item { content() }
}

/**
 * Wraps the pinned header so the cards scrolling under it stay hidden. Once the list has scrolled, a
 * backdrop fades in behind the header: the same sky (or custom image) the screen draws behind its top,
 * placed where that sky sits on screen, so the header looks unchanged and only the cards disappear
 * beneath it. It bleeds out to the screen edges and up to the top of the list; the list's own clip trims
 * whatever reaches past it.
 */
@Composable
fun TargetPinnedHeader(
    listState: LazyListState,
    backdrop: (@Composable () -> Unit)?,
    content: @Composable () -> Unit,
) {
    if (!TARGET_PIN_HEADER) { content(); return }
    val scrolled by remember(listState) {
        derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0 }
    }
    val alpha by animateFloatAsState(if (scrolled) 1f else 0f, tween(160), label = "pinnedBackdrop")
    var topInWindow by remember { mutableFloatStateOf(0f) }
    val screenHeight = LocalConfiguration.current.screenHeightDp.dp
    // The screen's sky starts at the top of the content area, one status bar below the window top.
    val statusBarPx = with(LocalDensity.current) { WindowInsets.statusBars.asPaddingValues().calculateTopPadding().toPx() }
    Box(Modifier.onGloballyPositioned { topInWindow = it.positionInWindow().y }) {
        if (alpha > 0f) {
            Layout(
                content = { if (backdrop != null) backdrop() else Box(Modifier.background(Palette.surfaceBase)) },
                modifier = Modifier
                    .matchParentSize()
                    .graphicsLayer { this.alpha = alpha }
                    .drawWithContent {
                        val bleed = LIST_SIDE_INSET.toPx()
                        clipRect(-bleed, -topInWindow, size.width + bleed, size.height) { this@drawWithContent.drawContent() }
                    },
            ) { measurables, constraints ->
                val bleed = LIST_SIDE_INSET.roundToPx()
                val width = constraints.maxWidth + bleed * 2
                val height = screenHeight.roundToPx()
                val placeables = measurables.map { it.measure(Constraints.fixed(width, height)) }
                layout(constraints.maxWidth, constraints.maxHeight) {
                    placeables.forEach { it.place(-bleed, -(topInWindow - statusBarPx).roundToInt()) }
                }
            }
        }
        content()
    }
}
