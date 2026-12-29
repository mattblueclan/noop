package com.noop.ingest

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import com.noop.data.TargetSleepSource
import com.noop.data.WhoopRepository
import java.time.LocalTime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Fork-only (Target): looks for last night's sleep once the day has begun, before Target is opened (Matt,
 * 2026-12-29). The first unlock after 04:00 starts it; while the night is still missing it looks again
 * after 1, 2, 5 and 10 minutes and then every 15, and at once on each later unlock (the ring's app may just
 * have been opened). It stops when the night is stored, or in the evening.
 *
 * It lives with the process, which the strap's background link keeps running. With no second app chosen it
 * does nothing.
 */
object TargetMorningWatch {
    private const val FROM_HOUR = 4
    private const val UNTIL_HOUR = 18
    private val RETRY_MIN = longArrayOf(1, 2, 5, 10, 15)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val unlocked = Channel<Unit>(Channel.CONFLATED)
    private var job: Job? = null

    internal fun retryMs(attempt: Int): Long = RETRY_MIN[attempt.coerceIn(0, RETRY_MIN.lastIndex)] * 60_000L

    internal fun dayHasBegun(time: LocalTime): Boolean = time.hour in FROM_HOUR until UNTIL_HOUR

    /** Called once from NoopApplication (one `// fork` line). */
    fun start(app: Context, repo: () -> WhoopRepository) {
        if (job != null) return
        ContextCompat.registerReceiver(
            app,
            object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) { unlocked.trySend(Unit) }
            },
            IntentFilter(Intent.ACTION_USER_PRESENT),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        job = scope.launch {
            while (true) {
                unlocked.receive()
                var attempt = 0
                while (dayHasBegun(LocalTime.now()) && TargetSleepSource.sourcePackage(app) != null) {
                    val found = runCatching { TargetSleepSync.check(app, repo()); TargetSleepSync.hasLastNight(repo()) }
                        .onFailure { android.util.Log.w("HealthConnect", "morning sleep check failed: ${it.message}") }
                        .getOrDefault(false)
                    if (found) break
                    val again = withTimeoutOrNull(retryMs(attempt)) { unlocked.receive() }
                    attempt = if (again != null) 0 else attempt + 1
                }
            }
        }
    }
}
