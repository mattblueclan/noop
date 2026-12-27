package com.noop.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.noop.data.TargetSmartPick
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.coroutines.resume
import kotlin.math.roundToLong

/**
 * Target (fork): where you start each activity or routine, so the smart Start lists can put "the one you
 * usually do here" first. Off until switched on in Start Activity → Edit (pref `target.smartPlaces`), and
 * then only read while Today is open and when a session starts: no background tracking. Places are rounded
 * to about 100 m and kept on the phone in `files/target_places.json` (newest 2,000). Never exported.
 */
object TargetPlaces {
    const val PREF_ON = "target.smartPlaces"
    private const val FILE = "target_places.json"
    private const val KEEP = 2_000

    /** One recorded start: [key] is an activity name or "routine:<id>"; [ts] epoch seconds. */
    data class Entry(val key: String, val ts: Long, val lat: Double, val lon: Double)

    fun granted(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    fun switchedOn(context: Context): Boolean = NoopPrefs.of(context).getBoolean(PREF_ON, false)

    fun enabled(context: Context): Boolean = switchedOn(context) && granted(context)

    fun setOn(context: Context, on: Boolean) = NoopPrefs.of(context).edit().putBoolean(PREF_ON, on).apply()

    fun round(v: Double): Double = (v * 1_000).roundToLong() / 1_000.0

    fun encode(list: List<Entry>): String = JSONArray().apply {
        list.forEach { put(JSONObject().put("k", it.key).put("t", it.ts).put("a", it.lat).put("o", it.lon)) }
    }.toString()

    fun decode(raw: String?): List<Entry> = runCatching {
        val arr = JSONArray(raw ?: return emptyList())
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            Entry(o.getString("k"), o.getLong("t"), o.getDouble("a"), o.getDouble("o"))
        }
    }.getOrDefault(emptyList())

    private fun file(context: Context) = File(context.filesDir, FILE)

    fun load(context: Context): List<Entry> = runCatching { decode(file(context).readText()) }.getOrDefault(emptyList())

    /** Records where [key] starts now (or at [ts], for a session named after it ended), if places are on. Runs in the background; a failure records nothing. */
    fun record(context: Context, key: String, ts: Long = System.currentTimeMillis() / 1000) {
        if (!enabled(context)) return
        val app = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            val here = current(app) ?: return@launch
            synchronized(this@TargetPlaces) {
                val list = load(app) + Entry(key, ts, round(here.lat), round(here.lon))
                runCatching { file(app).writeText(encode(list.takeLast(KEEP))) }
            }
        }
    }

    /**
     * Gives each session the place recorded for the same key within two hours of its start, so history
     * and places line up without a schema change.
     */
    fun attach(events: List<TargetSmartPick.Event>, entries: List<Entry>, keyOf: (TargetSmartPick.Event) -> String): List<TargetSmartPick.Event> {
        if (entries.isEmpty()) return events
        val byKey = entries.groupBy { it.key }
        return events.map { e ->
            val hit = byKey[keyOf(e)]?.minByOrNull { kotlin.math.abs(it.ts - e.ts) }?.takeIf { kotlin.math.abs(it.ts - e.ts) <= 2 * 3_600L }
            if (hit == null) e else e.copy(lat = hit.lat, lon = hit.lon)
        }
    }

    /** Where the phone is now (last fix within 20 minutes, else one fresh network fix), or null. */
    @SuppressLint("MissingPermission")
    suspend fun current(context: Context): TargetSmartPick.Place? {
        if (!enabled(context)) return null
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
        val providers = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) add(LocationManager.FUSED_PROVIDER)
            add(LocationManager.NETWORK_PROVIDER); add(LocationManager.GPS_PROVIDER)
        }
        val last = providers.mapNotNull { p -> runCatching { lm.getLastKnownLocation(p) }.getOrNull() }.maxByOrNull { it.time }
        val fresh = last?.takeIf { System.currentTimeMillis() - it.time < 20 * 60_000L }
            ?: if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) withTimeoutOrNull(8_000) { fix(context, lm, providers) } ?: last else last
        return fresh?.let { TargetSmartPick.Place(it.latitude, it.longitude) }
    }

    @SuppressLint("MissingPermission")
    @androidx.annotation.RequiresApi(Build.VERSION_CODES.R)
    private suspend fun fix(context: Context, lm: LocationManager, providers: List<String>): Location? {
        val provider = providers.firstOrNull { runCatching { lm.isProviderEnabled(it) }.getOrDefault(false) } ?: return null
        return suspendCancellableCoroutine { cont ->
            val signal = android.os.CancellationSignal()
            cont.invokeOnCancellation { signal.cancel() }
            runCatching {
                lm.getCurrentLocation(provider, signal, ContextCompat.getMainExecutor(context)) { loc -> if (cont.isActive) cont.resume(loc) }
            }.onFailure { if (cont.isActive) cont.resume(null) }
        }
    }
}
