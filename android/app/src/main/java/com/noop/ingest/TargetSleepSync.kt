package com.noop.ingest

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.HeartRateVariabilityRmssdRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.RestingHeartRateRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.metadata.DataOrigin
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.noop.data.TargetHcBySource
import com.noop.data.TargetSleepSource
import com.noop.data.WhoopRepository
import com.noop.ui.AppViewModel
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.reflect.KClass
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Fork-only (Target): picks up the second app's (Oura's) new night as soon as Health Connect has it.
 *
 * Upstream imports from Health Connect only when the view model is created. The strap's background link
 * keeps the app running for days, so reopening it never imported and nights went missing (2026-12-28/29).
 * [TargetSleepWatch] now runs whenever the app is in front: it lets upstream's import run when it is due,
 * and between those reads just the chosen app's last few days of sleep, overnight HRV and resting HR.
 */
object TargetSleepSync {
    private const val DAYS = 3L
    private const val FULL_RETRY_MS = 10 * 60_000L
    /** A missing night is looked for often: the usual fix is opening the Oura app and coming straight back. */
    private const val MISSING_GAP_MS = 15_000L
    private const val FOUND_GAP_MS = 5 * 60_000L
    internal const val MISSING_POLL_MS = 60_000L

    private val lock = Mutex()
    private var lastCheckMs = 0L
    private var lastFullMs = 0L
    @Volatile private var haveLastNight = false

    private val _revision = MutableStateFlow(0)
    /** Goes up when a check stored something new, so Today re-reads the app's overnight HRV. */
    val revision: StateFlow<Int> = _revision.asStateFlow()

    /** True when a due full import may start: at most one try every 10 minutes, so two never overlap. */
    @Synchronized fun claimFullImport(nowMs: Long): Boolean {
        if (nowMs - lastFullMs in 0 until FULL_RETRY_MS) return false
        lastFullMs = nowMs
        return true
    }

    /** Whether enough time has passed since the last check. */
    internal fun due(nowMs: Long, lastMs: Long, haveNight: Boolean): Boolean =
        nowMs - lastMs !in 0 until (if (haveNight) FOUND_GAP_MS else MISSING_GAP_MS)

    /** Read the chosen app's recent nights and store what is new. Quiet no-op without an app or permission. */
    suspend fun check(context: Context, repo: WhoopRepository) = lock.withLock {
        withContext(Dispatchers.IO) {
            val pkg = TargetSleepSource.sourcePackage(context) ?: return@withContext
            val today = LocalDate.now().toString()
            haveLastNight = hasLastNight(repo)
            val now = System.currentTimeMillis()
            if (!due(now, lastCheckMs, haveLastNight)) return@withContext
            lastCheckMs = now
            if (HealthConnectImporter.sdkStatus(context) != HealthConnectClient.SDK_AVAILABLE) return@withContext
            if (HealthConnectImporter.ImportCategory.RECOVERY !in HealthConnectImporter.selectedCategories(context)) return@withContext
            val client = HealthConnectImporter.client(context)
            val granted = client.permissionController.getGrantedPermissions()
            if (HealthPermission.getReadPermission(SleepSessionRecord::class) !in granted) return@withContext

            val zone = ZoneId.systemDefault()
            val first = LocalDate.now(zone).minusDays(DAYS)
            val firstKey = first.toString()
            val end = Instant.now()

            suspend fun <T : Record> read(type: KClass<T>, from: Instant): List<T> {
                if (HealthPermission.getReadPermission(type) !in granted) return emptyList()
                val out = ArrayList<T>()
                var token: String? = null
                do {
                    val r = client.readRecords(
                        ReadRecordsRequest(type, TimeRangeFilter.between(from, end), setOf(DataOrigin(pkg)), pageToken = token),
                    )
                    out += r.records
                    token = r.pageToken
                } while (token != null)
                return out
            }

            val nights = read(SleepSessionRecord::class, first.atStartOfDay(zone).toInstant()).map { r ->
                TargetSleepImport.night(HealthConnectImporter.localDayKey(r.endTime, r.endZoneOffset ?: r.startZoneOffset, zone), r)
            }.filter { it.day >= firstKey }

            // From 18:00 the evening before the first day, where that day's night begins.
            val evening = first.minusDays(1).atTime(18, 0).atZone(zone).toInstant()
            val figures = TargetHcBySource.Collector()
            for (r in read(HeartRateVariabilityRmssdRecord::class, evening)) {
                val day = HealthConnectImporter.localDayKey(r.time, r.zoneOffset, zone)
                if (day >= firstKey) figures.hrv(day, pkg, r.heartRateVariabilityMillis)
                val night = TargetHcBySource.nightKey(r.time, r.zoneOffset, zone)
                if (night >= firstKey) figures.nightHrv(night, pkg, r.heartRateVariabilityMillis)
            }
            for (r in read(RestingHeartRateRecord::class, evening)) {
                val day = HealthConnectImporter.localDayKey(r.time, r.zoneOffset, zone)
                if (day >= firstKey) figures.restingHr(day, pkg, r.beatsPerMinute)
            }

            android.util.Log.i("HealthConnect", "recent check: ${nights.size} sleep records from $pkg, days ${nights.map { it.day }.distinct()}")
            // HRV first: storing a night redraws Today, which then scores Recovery from it.
            val newFigures = figures.saveRecent(context)
            val newNights = TargetSleepSource.storeRecent(repo, nights)
            if (newFigures || newNights) _revision.value += 1
            haveLastNight = haveLastNight || nights.any { it.day == today }
        }
    }

    /** Whether the night that ended today is stored. */
    internal suspend fun hasLastNight(repo: WhoopRepository): Boolean =
        repo.days(TargetSleepSource.DEVICE_ID).any { it.day == LocalDate.now().toString() }

    internal fun pollMs(): Long = if (haveLastNight) FOUND_GAP_MS else MISSING_POLL_MS
}

/** Runs [TargetSleepSync] while the app is in front (one `// fork` line in AppRoot.kt). */
@Composable
fun TargetSleepWatch(vm: AppViewModel) {
    val context = LocalContext.current.applicationContext
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner) {
        owner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                vm.syncHealthConnectIfStale()
                try {
                    TargetSleepSync.check(context, vm.repo)
                } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    android.util.Log.w("HealthConnect", "recent sleep check failed: ${e.message}")
                }
                delay(TargetSleepSync.pollMs())
            }
        }
    }
}
