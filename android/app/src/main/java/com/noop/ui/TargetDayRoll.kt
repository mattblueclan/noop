package com.noop.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import java.time.LocalDate
import kotlinx.coroutines.delay

/** How often (ms) Today re-reads the logical day while it is on screen. */
private const val TARGET_DAY_CHECK_MS = 30_000L

/**
 * Today's logical day ([logicalDayNow], rolls at 04:00) as state that moves on by itself.
 *
 * Upstream reads `logicalDayNow()` once per composition, so an app left open overnight kept showing
 * yesterday's date (and an empty "Needs the strap" card) after 04:00 until something else redrew the
 * screen. This re-reads it every time the screen starts (the app comes back to the front) and every
 * [TARGET_DAY_CHECK_MS] while it stays visible; an unchanged day causes no recomposition.
 */
@Composable
internal fun rememberTargetLogicalDay(): LocalDate {
    var day by remember { mutableStateOf(logicalDayNow()) }
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner) {
        owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                day = logicalDayNow()
                delay(TARGET_DAY_CHECK_MS)
            }
        }
    }
    return day
}
