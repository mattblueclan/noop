package com.noop.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.noop.BuildConfig
import com.noop.update.TargetUpdater
import kotlinx.coroutines.launch
import java.io.File

/** Today shows [TargetUpdateCard] when a newer Target release exists (one `// fork` line in TodayScreen.kt). */
const val TARGET_UPDATE_CARD = true

private var laterVersion by mutableStateOf<String?>(null)

/** Checks for a newer release and says whether [TargetUpdateCard] has anything to show. Today adds its row
 *  only then: an empty row still takes the list's gap, which pushed the rings down. */
@Composable
fun rememberTargetUpdateReady(): Boolean {
    val context = LocalContext.current
    val release by TargetUpdater.available.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { TargetUpdater.check(context, BuildConfig.VERSION_NAME) }
    val r = release ?: return false
    return laterVersion != r.version && !TargetUpdater.snoozed(context, r.version)
}

/** "Target 12.2.3 is ready": Install downloads it and opens Android's installer; Later hides it for that version. */
@Composable
fun TargetUpdateCard() {
    val context = LocalContext.current
    val release by TargetUpdater.available.collectAsStateWithLifecycle()
    val r = release ?: return
    NoopCard(tint = Palette.accent) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.SystemUpdate, contentDescription = null, tint = Palette.accent, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Target ${r.version} is ready", style = NoopType.headline, color = Palette.textPrimary)
            }
            Text(
                "You're on ${BuildConfig.VERSION_NAME.substringBefore('-')}. Installing keeps all your data.",
                style = NoopType.footnote, color = Palette.textSecondary,
            )
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                TargetInstallButton(r.version, r.pageUrl)
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { TargetUpdater.snooze(context, r.version); laterVersion = r.version }) {
                    Text("Later", color = Palette.textSecondary)
                }
            }
        }
    }
}

/**
 * Downloads [version]'s APK and opens the installer. The first time, Android needs Target allowed to
 * "Install unknown apps": the button opens that switch and installs by itself on return. With no APK in
 * the release it opens the release page instead.
 */
@Composable
fun TargetInstallButton(version: String, pageUrl: String) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var progress by remember { mutableStateOf<Float?>(null) }
    var file by remember { mutableStateOf<File?>(null) }
    var waitingForPermission by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }

    fun installOrAsk(apk: File) {
        if (TargetUpdater.canInstall(context)) { waitingForPermission = false; TargetUpdater.install(context, apk) }
        else { waitingForPermission = true; TargetUpdater.askInstallPermission(context) }
    }

    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_RESUME && waitingForPermission && TargetUpdater.canInstall(context)) file?.let { installOrAsk(it) }
        }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }

    val p = progress
    val label = when {
        p != null -> "Downloading ${(p * 100).toInt()}%"
        waitingForPermission -> "Allow, then come back"
        failed -> "Try again"
        else -> "Install"
    }
    Column {
        NoopButton(text = label, leadingIcon = Icons.Filled.Download, kind = NoopButtonKind.Primary, enabled = p == null) {
            file?.takeIf { it.exists() }?.let { installOrAsk(it); return@NoopButton }
            failed = false
            scope.launch {
                val rel = TargetUpdater.available.value?.takeIf { it.version == version } ?: TargetUpdater.fetch()
                if (rel?.apkUrl == null) {
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(pageUrl))) }
                    return@launch
                }
                progress = 0f
                val apk = TargetUpdater.download(context, rel) { progress = it }
                progress = null
                if (apk == null) { failed = true; return@launch }
                file = apk
                installOrAsk(apk)
            }
        }
        if (waitingForPermission) {
            Text("Turn on \"Allow from this source\" for Target.", style = NoopType.caption, color = Palette.textSecondary)
        }
        if (failed) Text("Download failed. Check your connection.", style = NoopType.caption, color = Palette.statusWarning)
    }
}
