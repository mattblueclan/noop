package com.noop.ui

import android.content.ContextWrapper
import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.util.Consumer
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.noop.data.HrSample
import com.noop.notif.TargetLiveTimer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Fork-only (Target): whether the running session's full screen is open. It belongs to the process, not to
 * a screen. It used to be `remember` state inside a Today list row, so rotating the phone (which rebuilds
 * the activity), changing day or scrolling the row away closed the workout and dropped back to Today.
 */
object TargetWorkoutWindow {
    private val _open = MutableStateFlow(false)
    val open: StateFlow<Boolean> = _open.asStateFlow()
    private var launchChecked = false

    fun open() { _open.value = true }
    fun close() { _open.value = false }

    /** True once per process: a session still running when the app is relaunched opens by itself. */
    internal fun takeLaunchCheck(): Boolean = !launchChecked.also { launchChecked = true }
}

/**
 * The one host for the live session screen, placed at the app root (one `// fork` line in AppRoot.kt). It
 *  - shows the lifting session (or its summary) or the live activity screen while [TargetWorkoutWindow] is open;
 *  - rebuilds a lifting session after a relaunch, and closes it when its workout is ended from elsewhere;
 *  - keeps the strap's live heart rate on for as long as ANY session runs. Only the live activity screen
 *    used to ask for it, so lifting sessions collected no heart rate and were thrown away as empty.
 */
@Composable
fun TargetWorkoutHost(vm: AppViewModel) {
    val context = LocalContext.current
    val open by TargetWorkoutWindow.open.collectAsStateWithLifecycle()
    val active by vm.activeWorkout.collectAsStateWithLifecycle()
    val lift by TargetLiftController.live.collectAsStateWithLifecycle()
    val summary by TargetLiftController.summary.collectAsStateWithLifecycle()
    val running = active != null

    LaunchedEffect(running) {
        if (running) TargetLiftController.resume(context, vm)
        else if (TargetLiftController.live.value != null) TargetLiftController.workoutEnded(context)
        if (TargetWorkoutWindow.takeLaunchCheck() && running) TargetWorkoutWindow.open()
    }
    DisposableEffect(running) {
        if (running) vm.requestRealtimeHr()
        onDispose { if (running) vm.releaseRealtimeHr() }
    }

    // A tap on the status-bar timer (TargetLiveTimer) opens the session, whether the app was running or not.
    var launchHandled by rememberSaveable { mutableStateOf(false) }
    DisposableEffect(context) {
        val activity = generateSequence(context) { (it as? ContextWrapper)?.baseContext }.filterIsInstance<ComponentActivity>().firstOrNull()
        val onIntent = Consumer<Intent> { if (it.getBooleanExtra(TargetLiveTimer.EXTRA_OPEN, false)) TargetWorkoutWindow.open() }
        if (!launchHandled) activity?.intent?.let(onIntent::accept)
        launchHandled = true
        activity?.addOnNewIntentListener(onIntent)
        onDispose { activity?.removeOnNewIntentListener(onIntent) }
    }

    if (!open) return
    when {
        lift != null || summary != null -> TargetLiftSessionDialog(vm, onClose = { TargetWorkoutWindow.close() })
        running -> Dialog(
            onDismissRequest = { TargetWorkoutWindow.close() },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            LiveWorkoutScreen(vm = vm, onClose = { TargetWorkoutWindow.close() })
        }
        else -> LaunchedEffect(Unit) { TargetWorkoutWindow.close() }
    }
}

/** Fork-only (Target): which live heart-rate readings a finished session may be scored from. */
object TargetWorkoutSave {
    /** Below this share of the session's seconds, live readings are too patchy to stand for the session. */
    const val MIN_COVERAGE = 0.5

    /**
     * The live readings when they cover at least half the session, else none. With none, the session is still
     * saved with blank heart figures, and upstream's re-score fills them from the readings the strap stored
     * itself. Scoring the patchy ones would save a strain near zero that the re-score then leaves alone.
     */
    fun usable(samples: List<HrSample>, activeSec: Long): List<HrSample> =
        if (samples.size >= 2 && samples.size >= activeSec * MIN_COVERAGE) samples else emptyList()
}
