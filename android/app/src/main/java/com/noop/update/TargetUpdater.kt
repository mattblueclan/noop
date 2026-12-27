package com.noop.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Target (fork): update from inside the app. Reads the fork's latest GitHub release (the same public,
 * anonymous request as [UpdateCheck]), finds its `Target-android-v<version>.apk` (the build that installs
 * over this app), downloads it to the app's cache, and hands it to Android's own installer, which asks
 * before installing. Android also asks once for "Install unknown apps" permission for Target.
 * Nothing installs without a tap, and nothing about the user is sent.
 */
object TargetUpdater {
    private const val ENDPOINT = "https://api.github.com/repos/mattblueclan/noop/releases/latest"
    private const val PREF_LAST_CHECK = "target.update.lastCheck"
    private const val PREF_LATER = "target.update.later"
    private const val CHECK_EVERY_MS = 6L * 3_600_000L
    private val APK = Regex("^Target-android-v[0-9][^/]*\\.apk$")

    data class Release(val version: String, val apkUrl: String?, val pageUrl: String, val notes: String)

    private val _available = MutableStateFlow<Release?>(null)
    /** A newer release than this install, once a check found one. */
    val available: StateFlow<Release?> = _available.asStateFlow()

    /** The installable APK in a release's assets, or null. Pure (tested). */
    fun pickApk(release: JSONObject): String? {
        val assets = release.optJSONArray("assets") ?: return null
        for (i in 0 until assets.length()) {
            val a = assets.getJSONObject(i)
            if (APK.matches(a.optString("name"))) return a.optString("browser_download_url").takeIf { it.startsWith("https://") }
        }
        return null
    }

    suspend fun fetch(): Release? = withContext(Dispatchers.IO) {
        runCatching {
            val conn = (URL(ENDPOINT).openConnection() as HttpURLConnection).apply {
                connectTimeout = 12_000; readTimeout = 12_000
                setRequestProperty("Accept", "application/vnd.github+json")
            }
            try {
                if (conn.responseCode != 200) return@runCatching null
                val json = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
                Release(
                    version = json.getString("tag_name").removePrefix("v"),
                    apkUrl = pickApk(json),
                    pageUrl = json.getString("html_url"),
                    notes = UpdateCheck.cleanNotes(json.optString("body", "")),
                )
            } finally { conn.disconnect() }
        }.getOrNull()
    }

    /**
     * Checks at most every 6 hours (or now, when [force]); publishes a newer release to [available].
     * Honours Settings → "Check automatically" unless [force].
     */
    suspend fun check(context: Context, currentVersion: String, force: Boolean = false): Release? {
        val prefs = com.noop.ui.NoopPrefs.of(context)
        val now = System.currentTimeMillis()
        if (!force) {
            if (!UpdateWatch.isEnabled(context)) return null
            if (now - prefs.getLong(PREF_LAST_CHECK, 0L) < CHECK_EVERY_MS) return _available.value
        }
        prefs.edit().putLong(PREF_LAST_CHECK, now).apply()
        val r = fetch() ?: return _available.value
        _available.value = r.takeIf { UpdateCheck.isNewer(it.version, currentVersion) }
        return _available.value
    }

    /** "Later" on Today's card hides it until a newer version than [version] appears. */
    fun snoozed(context: Context, version: String): Boolean =
        com.noop.ui.NoopPrefs.of(context).getString(PREF_LATER, null) == version

    fun snooze(context: Context, version: String) =
        com.noop.ui.NoopPrefs.of(context).edit().putString(PREF_LATER, version).apply()

    /** Downloads the APK to cache/updates/, reporting 0..1 progress; null on any failure. */
    suspend fun download(context: Context, release: Release, onProgress: (Float) -> Unit): File? = withContext(Dispatchers.IO) {
        val url = release.apkUrl ?: return@withContext null
        runCatching {
            val dir = File(context.cacheDir, "updates").apply { mkdirs(); listFiles()?.forEach { it.delete() } }
            val out = File(dir, "Target-${release.version}.apk")
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000; readTimeout = 30_000; instanceFollowRedirects = true
            }
            try {
                if (conn.responseCode != 200) return@runCatching null
                val total = conn.contentLengthLong
                conn.inputStream.use { input ->
                    out.outputStream().use { output ->
                        val buf = ByteArray(64 * 1024)
                        var done = 0L
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            output.write(buf, 0, n)
                            done += n
                            if (total > 0) onProgress((done.toFloat() / total).coerceIn(0f, 1f))
                        }
                    }
                }
                out.takeIf { it.length() > 0 && (total <= 0 || it.length() == total) }
            } finally { conn.disconnect() }
        }.getOrNull()
    }

    /** True when Android lets Target open its installer; otherwise call [askInstallPermission]. */
    fun canInstall(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O || context.packageManager.canRequestPackageInstalls()

    /** Opens Android's "Install unknown apps" switch for Target. */
    fun askInstallPermission(context: Context) {
        val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
    }

    /** Hands [apk] to Android's installer (it shows its own Update / Cancel prompt). */
    fun install(context: Context, apk: File): Boolean = runCatching {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apk)
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        true
    }.getOrDefault(false)
}
