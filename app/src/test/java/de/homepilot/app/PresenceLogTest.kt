package de.homepilot.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PresenceLogTest {
    private val min = 60_000L

    @Test fun weggehenErstNachZweiMinutenMitEchterZeit() {
        val log = PresenceLog(sent = true).record(false, 10 * min)
        assertNull(log.due(11 * min))
        assertEquals(PresenceEvent(false, 10 * min), log.due(12 * min))
        assertEquals(PresenceLog(sent = false), log.delivered(log.due(12 * min)!!))
    }

    @Test fun kurzerAussetzerWirdNichtGemeldet() {
        assertEquals(PresenceLog(sent = true), PresenceLog(sent = true).record(false, 0).record(true, min))
    }

    @Test fun heimkommenSofortUndDoppeltesIgnoriert() {
        val log = PresenceLog(sent = false).record(true, 5).record(true, 9)
        assertEquals(PresenceEvent(true, 5), log.due(5))
        assertEquals(1, log.events.size)
    }

    @Test fun ohneNetzBleibtDieReihenfolgeErhalten() {
        var log = PresenceLog(sent = true).record(false, 0).record(true, 60 * min)
        assertEquals(PresenceEvent(false, 0), log.due(60 * min))
        log = log.delivered(log.due(60 * min)!!)
        assertEquals(PresenceEvent(true, 60 * min), log.due(60 * min))
    }

    @Test fun ersterStartUnterwegsUndGleichHeim() {
        assertEquals(PresenceLog(null, listOf(PresenceEvent(true, min))), PresenceLog().record(false, 0).record(true, min))
    }

    @Test fun speichernUndLesen() {
        val log = PresenceLog(true).record(false, 7).record(true, 7 + 3 * min)
        assertEquals(log.events, PresenceLog.decodeEvents(log.encodeEvents()))
        assertEquals(emptyList<PresenceEvent>(), PresenceLog.decodeEvents("x;1@;"))
    }

    @Test fun wartezeiten() {
        assertEquals(listOf(1L, 2L, 4L, 32L, 60L, 60L), listOf(1, 2, 3, 6, 7, 50).map { PresenceLog.retryDelayMs(it) / min })
    }
}
