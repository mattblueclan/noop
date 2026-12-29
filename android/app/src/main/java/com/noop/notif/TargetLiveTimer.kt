package com.noop.notif

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.noop.R
import com.noop.ui.AppViewModel
import com.noop.ui.TargetLiftController
import com.noop.ui.appLaunchIntent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Target (fork): the running activity's timer in the status bar, beside the clock (Matt, 2026-12-29).
 *
 * One silent ongoing notification that asks Android 16+ to promote it to a Live Update: a small pill with
 * the Target mark and the time, shown over other apps. Android places the pill, and hides it while Target
 * itself is on screen. Older versions show a normal silent notification. A tap opens the running session.
 *
 * The time reads 0:45, 25:15, then hours and minutes (1:01) from one hour, with no leading zero. Android's
 * own ticking clock pads minutes to two digits, so it is used only from 10 minutes to the hour, where the
 * two agree; outside that the text is re-posted, once a second at first and once a minute after an hour.
 */
object TargetLiveTimer {
    const val EXTRA_OPEN = "target.openWorkout"
    private const val CHANNEL = "target_live"
    private const val ID = 4390
    /** Clears a timer whose app was killed, so a frozen time can't stay in the status bar. */
    private const val STALE_MS = 10 * 60_000L
    private const val HR_FRESH_SEC = 15L

    // Android 16 constants, by value: this module compiles against SDK 35.
    private const val EXTRA_PROMOTED = "android.requestPromotedOngoing"
    private const val EXTRA_SHORT_TEXT = "android.shortCriticalText"

    private data class State(val startMs: Long, val pausedAtMs: Long?, val pausedMs: Long, val sport: String, val bpm: Int?, val bpmAtSec: Long)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var job: Job? = null
    private var state: State? = null
    private var lastKey: String? = null
    private var lastPostMs = 0L

    /** "0:45", "25:15", then hours and minutes: "1:01". */
    internal fun label(elapsedSec: Long): String {
        val s = elapsedSec.coerceAtLeast(0)
        return if (s < 3600) "%d:%02d".format(java.util.Locale.ROOT, s / 60, s % 60)
        else "%d:%02d".format(java.util.Locale.ROOT, s / 3600, s % 3600 / 60)
    }

    /** True while Android's own clock shows the same text as [label], so nothing needs re-posting. */
    internal fun systemTicks(elapsedSec: Long, paused: Boolean): Boolean = !paused && elapsedSec in 600 until 3600

    /** Called with every change of the active workout (one `// fork` line in AppViewModel); null ends the timer. */
    fun follow(context: Context, w: AppViewModel.ActiveWorkout?) {
        val app = context.applicationContext
        if (w == null) {
            job?.cancel(); job = null; state = null; lastKey = null
            runCatching { NotificationManagerCompat.from(app).cancel(ID) }
            return
        }
        val hr = w.samples.lastOrNull()
        state = State(w.startMs, w.pausedAtMs, w.pausedDurationMs, w.sport.name, hr?.bpm, hr?.ts ?: 0L)
        if (job?.isActive == true) return
        job = scope.launch {
            while (true) {
                runCatching { tick(app) }
                delay(1000L - System.currentTimeMillis().minus(state?.startMs ?: 0L).mod(1000L) + 20L)
            }
        }
    }

    private fun tick(context: Context) {
        val s = state ?: return
        val now = System.currentTimeMillis()
        val elapsedMs = ((s.pausedAtMs ?: now) - s.startMs - s.pausedMs).coerceAtLeast(0)
        val sec = elapsedMs / 1000
        val paused = s.pausedAtMs != null
        val ticks = systemTicks(sec, paused)
        val title = TargetLiftController.live.value?.title ?: s.sport
        val bpm = s.bpm?.takeIf { it > 0 && now / 1000 - s.bpmAtSec <= HR_FRESH_SEC }
        val mode = "$ticks|$paused|$title|${s.pausedMs}"
        val key = if (ticks) "$mode|$bpm" else "$mode|${label(sec)}"
        val sinceLast = now - lastPostMs
        val modeChanged = lastKey?.startsWith("$mode|") != true
        val screenOn = (context.getSystemService(Context.POWER_SERVICE) as PowerManager).isInteractive
        // With the screen off a post a minute is plenty; the pill catches up within a second of waking it.
        val due = when {
            modeChanged -> true
            sinceLast >= 60_000L -> true // refreshes the stale-timer clock too
            !screenOn -> false
            ticks -> key != lastKey && sinceLast >= 10_000L // only the heart rate moved
            else -> key != lastKey
        }
        if (!due) return
        lastKey = key; lastPostMs = now
        post(context, title, sec, paused, ticks, bpm, now - elapsedMs)
    }

    @SuppressLint("MissingPermission") // areNotificationsEnabled() is checked first
    private fun post(context: Context, title: String, sec: Long, paused: Boolean, ticks: Boolean, bpm: Int?, sinceMs: Long) {
        val nm = NotificationManagerCompat.from(context)
        if (!nm.areNotificationsEnabled()) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "Live activity timer", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "Shows the running activity's time beside the clock. Always silent."
                    setShowBadge(false)
                },
            )
        }
        val open = PendingIntent.getActivity(
            context, ID, appLaunchIntent(context).putExtra(EXTRA_OPEN, true),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val text = listOfNotNull(
            if (paused) "Paused" else null,
            if (ticks) null else label(sec),
            bpm?.let { "$it bpm" },
        ).joinToString(" · ").ifEmpty { "Tap to open" }
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.target_ic_stat)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_WORKOUT)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setTimeoutAfter(STALE_MS)
            .setShowWhen(ticks)
            .setUsesChronometer(ticks)
            .setWhen(sinceMs)
            .addExtras(Bundle().apply {
                putBoolean(EXTRA_PROMOTED, true)
                if (!ticks) putCharSequence(EXTRA_SHORT_TEXT, label(sec))
            })
            .build()
        nm.notify(ID, n)
    }
}
