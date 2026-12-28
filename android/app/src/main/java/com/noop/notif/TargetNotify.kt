package com.noop.notif

import android.annotation.SuppressLint
import android.app.Notification
import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.core.app.NotificationManagerCompat
import com.noop.ui.TargetInbox
import com.noop.ui.UpdateStore
import java.time.LocalDate

/** Target (fork): true = only a low strap battery notifies; every other alert goes to the bell. */
const val TARGET_QUIET_NOTIFICATIONS = true

/**
 * Target (fork): Matt wants as few phone notifications as possible (2026-12-28). Every alert upstream posts
 * comes through here (one `// fork` line per notifier): a low strap battery is still a notification, and the
 * rest (fully charged, critical/runtime/bedtime battery, strap not seen, illness, strain target, daily
 * reports, move reminders, coach brief) become one message per kind per day in the in-app inbox. Wake alarms
 * and the wind-down reminder don't come through here: the user sets those, so they always notify.
 */
object TargetNotify {
    private const val LOW_BATTERY = 4206 // BatteryAlertNotifier.NOTIF_ID_LOW

    internal fun notifies(id: Int): Boolean = !TARGET_QUIET_NOTIFICATIONS || id == LOW_BATTERY

    @SuppressLint("MissingPermission") // every caller checks areNotificationsEnabled() inside runCatching
    fun send(context: Context, id: Int, n: Notification) {
        if (notifies(id)) {
            NotificationManagerCompat.from(context).notify(id, n)
            return
        }
        val title = n.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: return
        val text = (n.extras.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: n.extras.getCharSequence(Notification.EXTRA_TEXT))
            ?.toString().orEmpty()
        val app = context.applicationContext
        // The inbox is Compose state, so it is only touched on the main thread.
        Handler(Looper.getMainLooper()).post {
            runCatching {
                TargetInbox.sync(app, UpdateStore.from(app), "alert$id", LocalDate.now().toString(), true, title, text)
            }
        }
    }
}
