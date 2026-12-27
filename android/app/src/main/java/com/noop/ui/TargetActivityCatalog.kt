package com.noop.ui

import android.content.Context
import com.noop.analytics.Sport
import com.noop.analytics.WorkoutSport

/**
 * Target (fork): the activity list you can edit. Adds your own activities (anything the catalogue lacks)
 * and hides ones you never do from the Select… lists and the smart suggestions. Custom activities are
 * saved as a Health Connect "Other" workout under their own name, like upstream's Padel and Pickleball.
 * Prefs `target.customActivities` (one per line, "A<TAB>name" for an activity, "W<TAB>name" for a workout)
 * and `target.hiddenActivities` (one name per line). Not in the `.noopbak` whitelist.
 */
object TargetActivityCatalog {
    private const val PREF_CUSTOM = "target.customActivities"
    private const val PREF_HIDDEN = "target.hiddenActivities"

    data class Custom(val name: String, val workout: Boolean)

    /** Custom workout names, for [QuickStartKind.accepts]; refreshed by [load]. */
    @Volatile var customWorkouts: Set<String> = emptySet()
        private set

    /** The catalogue plus custom activities (before "Other"); refreshed by [load]. */
    @Volatile var all: List<Sport> = WorkoutSport.all
        private set

    fun decodeCustom(raw: String?): List<Custom> = raw.orEmpty().split('\n').mapNotNull { line ->
        val tab = line.indexOf('\t')
        if (tab != 1) return@mapNotNull null
        val name = line.substring(2).trim()
        if (name.isEmpty()) null else Custom(name, line[0] == 'W')
    }

    fun encodeCustom(list: List<Custom>): String = list.joinToString("\n") { (if (it.workout) "W" else "A") + "\t" + it.name }

    /** [base] with [custom] inserted before the final "Other"; a custom name that matches a catalogue one is skipped. */
    fun merged(base: List<Sport>, custom: List<Custom>): List<Sport> {
        val extra = custom.filter { c -> base.none { it.name.equals(c.name, ignoreCase = true) } }
            .map { Sport(WorkoutSport.default.exerciseType, it.name, isDistanceSport = false) }
        val other = base.lastOrNull()?.takeIf { it.name == "Other" }
        return (if (other != null) base.dropLast(1) else base) + extra + listOfNotNull(other)
    }

    fun custom(context: Context): List<Custom> = decodeCustom(NoopPrefs.of(context).getString(PREF_CUSTOM, null))

    fun load(context: Context) {
        val c = custom(context)
        customWorkouts = c.filter { it.workout }.map { it.name }.toSet()
        all = merged(WorkoutSport.all, c)
    }

    fun addCustom(context: Context, name: String, workout: Boolean): Sport? {
        val clean = name.trim().replace(Regex("\\s+"), " ")
        if (clean.isEmpty()) return null
        all.firstOrNull { it.name.equals(clean, ignoreCase = true) }?.let { setHidden(context, it.name, false); return it }
        NoopPrefs.of(context).edit().putString(PREF_CUSTOM, encodeCustom(custom(context) + Custom(clean, workout))).apply()
        load(context)
        return all.firstOrNull { it.name == clean }
    }

    fun removeCustom(context: Context, name: String) {
        NoopPrefs.of(context).edit().putString(PREF_CUSTOM, encodeCustom(custom(context).filter { it.name != name })).apply()
        load(context)
    }

    fun isCustom(name: String): Boolean = WorkoutSport.all.none { it.name == name } && all.any { it.name == name }

    fun hidden(context: Context): Set<String> =
        NoopPrefs.of(context).getString(PREF_HIDDEN, null).orEmpty().split('\n').filter { it.isNotBlank() }.toSet()

    fun setHidden(context: Context, name: String, hide: Boolean) {
        val now = hidden(context).let { if (hide) it + name else it - name }
        NoopPrefs.of(context).edit().putString(PREF_HIDDEN, now.joinToString("\n")).apply()
    }
}
