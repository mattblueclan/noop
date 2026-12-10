package com.noop.ui

import android.content.Context
import com.noop.data.TargetHcBySource
import com.noop.data.TargetPriority
import com.noop.data.TargetPriority.Metric
import com.noop.data.TargetPriority.Source
import com.noop.data.TargetSleepSource

/**
 * Fork-only (Target): Today's Steps, HRV and Resting HR tiles under the source priority
 * ([TargetPriority]). Each returns the value to show and the name of the source it came from, so the tile
 * can label it: "WHOOP", or the app's name ("Oura", "Garmin Connect"…).
 */
object TargetTiles {

    /** The app chosen as the second source, or null when none is. */
    fun appPackage(context: Context): String? = TargetSleepSource.sourcePackage(context)

    /** Steps: the strap's count vs the second app's own count. With no app chosen, the busiest app that
     *  day stands in, labelled with its own name; [importedMax] (upstream's stored busiest-app figure) is
     *  the last resort before the next import has filled the per-app store, labelled "Health Connect". */
    fun steps(context: Context, day: String?, strap: Double?, importedMax: Double?): TargetSources.Sourced? {
        val pkg = appPackage(context)
        val byApp = day?.let { TargetHcBySource.load(context)[it] }?.steps.orEmpty()
        val app = TargetHcBySource.appValue(byApp, pkg)
            ?: if (pkg == null || byApp.isEmpty()) importedMax?.let { TargetHcBySource.AppValue(it, "") } else null
        return resolve(context, Metric.STEPS, strap, app)
    }

    fun hrv(context: Context, day: String?, strap: Double?): TargetSources.Sourced? =
        resolve(context, Metric.HRV, strap, appOnly(context, day?.let { TargetHcBySource.load(context)[it] }?.hrv.orEmpty()))

    fun restingHr(context: Context, day: String?, strap: Double?): TargetSources.Sourced? =
        resolve(context, Metric.RESTING_HR, strap, appOnly(context, day?.let { TargetHcBySource.load(context)[it] }?.restingHr.orEmpty()))

    /** HRV and resting HR only come from the chosen app; with none chosen there is no app value, because
     *  picking among several apps' readings would be a guess. */
    private fun appOnly(context: Context, byApp: Map<String, Double>): TargetHcBySource.AppValue? =
        appPackage(context)?.let { TargetHcBySource.appValue(byApp, it) }

    private fun resolve(context: Context, m: Metric, strap: Double?, app: TargetHcBySource.AppValue?): TargetSources.Sourced? {
        val picked = TargetPriority.pick(TargetPriority.primary(context, m), strap, app?.value) ?: return null
        val label = if (picked.source == Source.WHOOP) TargetSources.WHOOP else appName(app?.pkg)
        return TargetSources.Sourced(picked.value, label)
    }

    /** A readable name for a Health Connect app's package; blank means "some app" (upstream's figure). */
    fun appName(pkg: String?): String = when {
        pkg.isNullOrBlank() -> TargetSources.HEALTH_CONNECT
        pkg == "com.garmin.android.apps.connectmobile" -> "Garmin"
        // Health Connect's own phone step counter writes under a per-device package like this.
        pkg.startsWith("com.android.healthconnect.phone") -> "Phone"
        else -> TargetSleepSource.appLabel(pkg)
    }
}
