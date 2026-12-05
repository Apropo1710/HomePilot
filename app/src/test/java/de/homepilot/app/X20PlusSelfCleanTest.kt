package de.homepilot.app

import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test

class X20PlusSelfCleanTest {
    private val today = LocalDate.of(2026, 12, 5)
    private fun iso(day: LocalDate) = day.atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toString()

    @Test
    fun lastSelfCleanIsShownInCalendarDays() {
        assertEquals("noch keine erkannt", x20PlusSelfCleanAgo(null, today))
        assertEquals("noch keine erkannt", x20PlusSelfCleanAgo("", today))
        assertEquals("noch keine erkannt", x20PlusSelfCleanAgo("kaputt", today))
        assertEquals("heute", x20PlusSelfCleanAgo(iso(today), today))
        assertEquals("gestern", x20PlusSelfCleanAgo(iso(today.minusDays(1)), today))
        assertEquals("vor 12 Tagen", x20PlusSelfCleanAgo(iso(today.minusDays(12)), today))
    }

    @Test
    fun selfCleanOnlyFromTheStation() {
        assertEquals(setOf(6, 8, 13), X20_PLUS_DOCKED_STATES)
    }
}
