package de.homepilot.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AirPurifierTest {
    private fun voice(s: String) = parseAirVoice(voiceNorm(s).trim())

    @Test
    fun voiceCommands() {
        assertEquals(AirVoice.Power(true), voice("Luftreiniger an"))
        assertEquals(AirVoice.Power(false), voice("Schalte den Luftreiniger im Schlafzimmer aus"))
        assertEquals(AirVoice.Mode("turbo"), voice("Luftreiniger auf Turbo"))
        assertEquals(AirVoice.Mode("sleep"), voice("Luftreiniger Schlafmodus"))
        assertEquals(AirVoice.Mode("auto"), voice("Luft Reiniger auf Automatik"))
        assertEquals(AirVoice.Timer(3), voice("Luftreiniger Timer 3 Stunden"))
        assertEquals(AirVoice.Timer(1), voice("Luftreiniger in einer Stunde aus"))
        assertEquals(AirVoice.Timer(0), voice("Luftreiniger Timer aus"))
        assertEquals(AirVoice.TimerUnclear, voice("Luftreiniger Timer 20 Stunden"))
        assertEquals(AirVoice.Status, voice("Ist der Luftreiniger an?"))
        assertEquals(AirVoice.Filter, voice("Wie ist der Filter vom Luftreiniger?"))
        assertEquals(AirVoice.Air, voice("Wie ist die Luft?"))
        assertNull(voice("Licht im Schlafzimmer an"))
        assertNull(voice("Wie wird das Wetter morgen?"))
    }

    @Test
    fun stateAndFilters() {
        val values = mutableMapOf(
            AirIds.POWER to "true", AirIds.MODE to "sleep", AirIds.PM25 to "13", AirIds.ONLINE to "true",
            AirIds.PRE_LEFT to "0", AirIds.PRE_TOTAL to "720", AirIds.HEPA_LEFT to "4800", AirIds.HEPA_TOTAL to "9600",
            AirIds.ERROR to "unknown (193)", AirIds.MAINTENANCE to "false"
        )
        val s = AirState.read { values[it] }!!
        assertEquals("Schlaf", s.modeLabel)
        assertEquals("Vorfilter reinigen", s.filterDue)
        assertEquals(50, s.hepaFilter!!.percent)
        assertNull(s.warning)
        assertNull(AirFilter.of(65535.0, 65535.0))
        assertNull(AirState.read { null })
        assertEquals("mäßig", airLevelLabel(airPmLevel(13.0)))
    }

    @Test
    fun roomDefaultsToBedroomAndSurvivesDeletedRooms() {
        val rooms = listOf("Schlafzimmer", "Büro", "Nicht zugeordnet")
        assertEquals("Schlafzimmer", airRoom(null, rooms))
        assertEquals("Büro", airRoom("Büro", rooms))
        assertEquals("Nicht zugeordnet", airRoom("Bad", rooms))
    }
}
