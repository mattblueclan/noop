package com.noop.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class TargetChangelogTest {
    @Test fun theNewestEntryIsTheVersionTheSheetAnnounces() {
        assertEquals(TargetChangelog.VERSION, TargetChangelog.releases.first().version)
        assertEquals(TargetChangelog.VERSION, AppChangelog.CURRENT_VERSION)
        assertEquals(TargetChangelog.releases.size, TargetChangelog.releases.map { it.version }.toSet().size)
    }

    /** The sheet prints items as they are, so Markdown would show as stray asterisks. */
    @Test fun itemsArePlainText() {
        TargetChangelog.releases.flatMap { it.items }.forEach { assertFalse(it, "**" in it || "`" in it) }
    }
}
