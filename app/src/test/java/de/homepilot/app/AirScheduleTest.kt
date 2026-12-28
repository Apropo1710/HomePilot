package de.homepilot.app

import java.time.LocalDate
import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Test

class AirScheduleTest {
    private val plan = AirSchedule.nightShift("n", LocalDate.of(2026, 12, 28))

    @Test
    fun nightShiftEveryThreeWeeksIncludingSaturday() {
        val dates = plan.next(LocalDateTime.of(2026, 12, 28, 10, 0), 11)
        val expected = (5..9).map { LocalDate.of(2027, 1, it) } + (26..30).map { LocalDate.of(2027, 1, it) } + LocalDate.of(2027, 2, 16)
        assertEquals(expected, dates)
        assertEquals("Di–Sa · 08:00–15:00", plan.title)
        assertEquals("Schlaf, danach Auto", plan.action)
        assertEquals("Alle 3 Wochen ab 04.01.", plan.repeat)
    }

    @Test
    fun skippedAndRunningAppointments() {
        val first = LocalDate.of(2027, 1, 5)
        assertEquals(first, plan.next(LocalDateTime.of(2027, 1, 5, 14, 59), 1).single())
        assertEquals(first.plusDays(1), plan.next(LocalDateTime.of(2027, 1, 5, 15, 0), 1).single())
        assertEquals(first.plusDays(1), plan.copy(skip = setOf(first)).next(LocalDateTime.of(2027, 1, 4, 0, 0), 1).single())
    }

    @Test
    fun onceAndOvernight() {
        val once = plan.copy(every = 0, start = LocalDate.of(2027, 3, 2), from = "22:00", to = "06:00")
        assertEquals(listOf(LocalDate.of(2027, 3, 2)), once.next(LocalDateTime.of(2027, 3, 3, 5, 59), 3))
        assertEquals(emptyList<LocalDate>(), once.next(LocalDateTime.of(2027, 3, 3, 6, 0), 3))
    }

    @Test
    fun templateMovesOnToTheCurrentRhythm() {
        assertEquals(LocalDate.of(2027, 1, 25), AirSchedule.nightShift("n", LocalDate.of(2027, 1, 10)).start)
    }
}
