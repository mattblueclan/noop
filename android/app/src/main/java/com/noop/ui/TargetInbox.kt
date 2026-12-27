package com.noop.ui

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/**
 * Target (fork): Today's explanatory notes ("Needs the strap", "Calibrating", "Last night · …") go to the
 * Updates inbox instead of sitting on the Today screen, and a bell next to the profile picture opens that
 * inbox, with a dot while something is unread. "Your scores are building" and "No cardio load yet" are not
 * posted at all: they explain an ordinary morning, and the ⓘ on each score already covers them.
 * Set false to get upstream's cards back.
 */
const val TARGET_NOTES_TO_INBOX = true

object TargetInbox {
    const val NEEDS_STRAP = "needsStrap"
    const val CALIBRATING = "calibrating"
    const val CARRIED = "carriedNight"

    private const val PREF_POSTED = "target.inbox.posted"
    private const val KEEP = 60

    /** Stable inbox id for one note on one day, so it is posted once and can be taken back. */
    fun id(key: String, day: String): String = "target:$key:$day"

    /**
     * Keeps the inbox in step with one Today note for [day]: posts it once while [active] (never again that
     * day, even after the user deletes it), removes it when the condition clears the same day, and drops
     * the same note left over from earlier days.
     */
    fun sync(context: Context, store: UpdateStore, key: String, day: String, active: Boolean, title: String, message: String) {
        val id = id(key, day)
        store.items.filter { it.id.startsWith("target:$key:") && it.id != id }.map { it.id }.forEach(store::remove)
        if (!active) { store.remove(id); return }
        if (store.items.any { it.id == id }) return
        val prefs = NoopPrefs.of(context)
        val posted = posted(prefs.getString(PREF_POSTED, null))
        if (id in posted) return
        store.post(UpdateItem(id = id, kind = UpdateKind.STRAP_ALERT, title = title, message = message))
        prefs.edit().putString(PREF_POSTED, (posted + id).takeLast(KEEP).joinToString("\n")).apply()
    }

    internal fun posted(raw: String?): List<String> = raw?.split('\n')?.filter { it.isNotBlank() } ?: emptyList()
}

/**
 * One Today note routed to the inbox. Waits a few seconds first, so the empty state Today shows while it
 * is still loading never reaches the inbox; a change of [active] or [day] in that time cancels the wait.
 */
@Composable
fun TargetInboxNote(store: UpdateStore?, key: String, day: String?, isToday: Boolean, active: Boolean, title: String, message: String) {
    if (!TARGET_NOTES_TO_INBOX || store == null || day == null) return
    val context = LocalContext.current
    LaunchedEffect(key, day, isToday, active, title) {
        if (!isToday) return@LaunchedEffect
        kotlinx.coroutines.delay(5_000)
        TargetInbox.sync(context, store, key, day, active, title, message)
    }
}

/** The Today header's bell: opens the Updates inbox; a dot shows while anything is unread. */
@Composable
fun TargetBell(store: UpdateStore?, onClick: () -> Unit) {
    if (store == null) return
    val unread = store.unreadCount
    Box(
        modifier = Modifier
            .size(36.dp)
            .clip(CircleShape)
            .background(targetHeaderInk.copy(alpha = 0.14f))
            .clickable(onClick = onClick)
            .semantics { contentDescription = if (unread > 0) "Messages, $unread unread" else "Messages" },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            if (unread > 0) Icons.Filled.Notifications else Icons.Outlined.Notifications,
            contentDescription = null,
            tint = targetHeaderInk,
            modifier = Modifier.size(18.dp),
        )
        if (unread > 0) {
            Box(
                Modifier.align(Alignment.TopEnd).padding(top = 6.dp, end = 7.dp).size(9.dp)
                    .clip(CircleShape).background(Palette.gold),
            )
        }
    }
}
