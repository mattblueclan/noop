package com.noop.ui

import android.content.Context

/**
 * Fork: the Today layout a phone starts with (scores, tiles, Start grids and Today's Sessions; upstream's other
 * sections hidden). Written once per install, and only where nothing was saved, so a layout someone arranged
 * themselves is never touched. Everything stays editable, and Reset in both editors returns to this layout.
 */
object TargetTodayDefaults {
    private const val DONE = "target.todayDefaults.v1"
    private const val ORDER = "today.sectionOrder"
    private const val HIDDEN = "today.hiddenSections"
    private const val TILES = "today.keyMetrics"

    val hidden: List<TodaySection> = listOf(
        TodaySection.LIVE_SESSION, TodaySection.SYNTHESIS, TodaySection.HEART_RATE,
        TodaySection.RECOVERY_VITALS, TodaySection.YOUR_CARDS, TodaySection.JOURNAL,
    )

    /** Every section, with the scores, tiles and workouts first. */
    val order: List<TodaySection> =
        listOf(TodaySection.HERO, TodaySection.KEY_METRICS, TodaySection.WORKOUTS).let { first ->
            first + TodaySection.defaultOrder.filter { it !in first }
        }

    val visible: List<TodaySection> = order.filter { it !in hidden }

    val tiles: List<KeyMetric> = listOf(
        KeyMetric.CALORIES, KeyMetric.STEPS, KeyMetric.BODY_FAT,
        KeyMetric.BURNED, KeyMetric.ACTIVITY, KeyMetric.WEIGHT,
    )

    /** What to save, given what is stored. Order and hidden count as one choice: either one saved means the
     *  sections were arranged by hand, and both are left alone. */
    fun missing(order: String?, hidden: String?, tiles: String?): Map<String, String> = buildMap {
        if (order.isNullOrBlank() && hidden.isNullOrBlank()) {
            put(ORDER, TodayLayoutPrefs.encode(this@TargetTodayDefaults.order))
            put(HIDDEN, TodayLayoutPrefs.encodeHidden(this@TargetTodayDefaults.hidden))
        }
        if (tiles.isNullOrBlank()) put(TILES, KeyMetricPrefs.encode(this@TargetTodayDefaults.tiles))
    }

    fun seed(context: Context) {
        val prefs = NoopPrefs.of(context)
        if (prefs.getBoolean(DONE, false)) return
        val edit = prefs.edit().putBoolean(DONE, true)
        missing(prefs.getString(ORDER, null), prefs.getString(HIDDEN, null), prefs.getString(TILES, null))
            .forEach { (key, value) -> edit.putString(key, value) }
        edit.apply()
    }
}
