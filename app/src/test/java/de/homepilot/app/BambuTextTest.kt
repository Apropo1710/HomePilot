package de.homepilot.app

import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test

class BambuTextTest {
    private val zone = ZoneId.of("Europe/Berlin")
    private val now = Instant.parse("2026-12-26T12:35:00Z")

    @Test
    fun finishDayIsNamedUnlessItIsToday() {
        fun day(iso: String) = bambuFinishDay(Instant.parse(iso), now, zone)
        assertEquals(null, day("2026-12-26T22:59:00Z"))
        assertEquals("morgen", day("2026-12-26T23:01:00Z"))
        assertEquals("übermorgen", day("2026-12-28T06:29:00Z"))
        assertEquals("Di. 29.12.", day("2026-12-29T06:29:00Z"))
    }

    @Test
    fun entitiesInModelNamesAreDecoded() {
        assertEquals("Multicolour Majora's Mask", decodeEntities("Multicolour Majora&apos;s Mask"))
        assertEquals("Baby & Dragon", decodeEntities("Baby & Dragon"))
    }
}
