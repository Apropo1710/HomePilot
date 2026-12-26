package de.homepilot.app

import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceTodoTest {
    /** Samstag, 26.12.2026, 11:17 Uhr. */
    private val now = LocalDateTime.of(2026, 12, 26, 11, 17)

    private fun parse(raw: String): VoiceTodoDraft = parseVoiceTodo(voiceTodoBody(voiceNorm(raw))!!, raw, now)
    private fun check(raw: String, title: String, due: String?) {
        val d = parse(raw)
        assertEquals(raw, title, d.title)
        assertEquals(raw, due, d.due(now)?.toString())
    }

    @Test
    fun daytimeIsNotPartOfTheTitle() {
        check("Neue ToDo für morgen Vormittag 10 Uhr Wasser und Strom ablesen", "Wasser und Strom ablesen", "2026-12-27T10:00")
        check("Neue To-do für morgen Vormittag 10:00 Uhr, Wasser und Strom ablesen.", "Wasser und Strom ablesen", "2026-12-27T10:00")
        check("neues ToDo morgen 10.00 Uhr vormittags Strom ablesen", "Strom ablesen", "2026-12-27T10:00")
        check("ToDo Müll rausbringen am Montagabend um 7", "Müll rausbringen", "2026-12-28T19:00")
        check("ToDo Wasser ablesen für morgen Nachmittag", "Wasser ablesen", "2026-12-27T15:00")
        check("ToDo Tabletten nehmen um 8 Uhr morgens", "Tabletten nehmen", "2026-12-27T08:00")
        check("ToDo Brötchen holen heute Abend halb 7", "Brötchen holen", "2026-12-26T18:30")
        check("ToDo Oma anrufen morgen halb 7 morgens", "Oma anrufen", "2026-12-27T06:30")
        check("ToDo am Dienstag Morgen Papa abholen", "Papa abholen", "2026-12-29T08:00")
        check("ToDo Fenster schließen heute 12 Uhr nachts", "Fenster schließen", "2026-12-27T00:00")
        check("ToDo Auto waschen heute 3 Uhr nachmittags", "Auto waschen", "2026-12-26T15:00")
    }

    @Test
    fun otherWordsStayInTheTitle() {
        check("ToDo Mittagessen kochen morgen 11 Uhr", "Mittagessen kochen", "2026-12-27T11:00")
        check("ToDo Abend mit Freunden planen", "Abend mit Freunden planen", null)
        check("ToDo Geschenk für Oma kaufen am 30. Dezember", "Geschenk für Oma kaufen", "2026-12-30T09:00")
        check("ToDo E-Mail an Herrn Müller schreiben", "E-Mail an Herrn Müller schreiben", null)
        check("Erinnere mich in 2 Stunden an die Wäsche", "Die Wäsche", "2026-12-26T13:17")
        check("ToDo Arzt anrufen Freitag um 10 Uhr dringend", "Arzt anrufen", "2027-01-01T10:00")
        assertFalse(parse("ToDo Geschenk für unsere Nachbarn").shared)
        assertEquals("X1C reinigen", parse("Neues ToDo X1C reinigen").title)
    }

    @Test
    fun withoutContentThereIsNoTitleButDateAndTimeStay() {
        listOf("Neue ToDo", "Neues ToDo für", "Erinnere mich").forEach { check(it, "", null) }
        check("Neue ToDo für morgen Vormittag 10 Uhr", "", "2026-12-27T10:00")
        check("Neue ToDo um 18 Uhr", "", "2026-12-26T18:00")
        check("Erinnere mich morgen um 10", "", "2026-12-27T10:00")
        val answer = parseVoiceTodo(voiceNorm("Für Wasser und Strom ablesen"), "Für Wasser und Strom ablesen", now, answer = true)
        val done = parse("Neue ToDo für morgen Vormittag 10 Uhr").completedBy(answer)
        assertEquals("Wasser und Strom ablesen", done.title)
        assertEquals("2026-12-27T10:00", done.due(now).toString())
    }

    @Test
    fun onlyNewTodosListenLonger() {
        listOf("Neue ToDo", "ToDo Müll", "Neues ToDo für morgen", "Erinnere mich an", "Gemeinsames ToDo Milch", "Lege ein neues ToDo an").forEach { assertTrue(it, isVoiceTodoStart(voiceNorm(it))) }
        listOf("Licht an", "Was steht auf meiner ToDo Liste", "ToDo Liste vorlesen", "ToDo Müll erledigt", "Unten saugen").forEach { assertFalse(it, isVoiceTodoStart(voiceNorm(it))) }
    }
}
