package com.noop.ui

import com.noop.analytics.WorkoutSport
import com.noop.data.TargetSmartPick
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TargetSmartGridTest {
    @Test fun customActivitiesGoBeforeOther() {
        val merged = TargetActivityCatalog.merged(
            WorkoutSport.all,
            listOf(TargetActivityCatalog.Custom("Hot yoga", false), TargetActivityCatalog.Custom("padel", false)),
        )
        assertEquals("Other", merged.last().name)
        assertEquals("Hot yoga", merged[merged.size - 2].name)
        // "padel" matches the catalogue's Padel, so it isn't added twice.
        assertEquals(1, merged.count { it.name.equals("Padel", ignoreCase = true) })
    }

    @Test fun customRoundTrip() {
        val list = listOf(TargetActivityCatalog.Custom("Hot yoga", false), TargetActivityCatalog.Custom("Sled push", true))
        assertEquals(list, TargetActivityCatalog.decodeCustom(TargetActivityCatalog.encodeCustom(list)))
        assertEquals(emptyList<TargetActivityCatalog.Custom>(), TargetActivityCatalog.decodeCustom(null))
    }

    @Test fun placesAttachWithinTwoHours() {
        val entries = listOf(TargetPlaces.Entry("Pickleball", 10_000, 40.0, -105.0))
        val evs = listOf(
            TargetSmartPick.Event("Pickleball", 10_000 + 3_000),
            TargetSmartPick.Event("Pickleball", 10_000 + 3 * 3_600),
            TargetSmartPick.Event("Tennis", 10_000),
        )
        val out = TargetPlaces.attach(evs, entries) { it.name }
        assertEquals(40.0, out[0].lat!!, 0.0)
        assertNull(out[1].lat)
        assertNull(out[2].lat)
    }

    @Test fun placesRoundTripAndRound() {
        val list = listOf(TargetPlaces.Entry("routine:x", 5, TargetPlaces.round(40.123456), TargetPlaces.round(-105.98765)))
        assertEquals(list, TargetPlaces.decode(TargetPlaces.encode(list)))
        assertEquals(40.123, list[0].lat, 0.0)
        assertEquals(emptyList<TargetPlaces.Entry>(), TargetPlaces.decode("not json"))
    }

    @Test fun inboxPostedList() {
        assertEquals(listOf("target:needsStrap:2026-12-27"), TargetInbox.posted("target:needsStrap:2026-12-27\n"))
        assertEquals("target:calibrating:2026-12-27", TargetInbox.id(TargetInbox.CALIBRATING, "2026-12-27"))
    }
}
