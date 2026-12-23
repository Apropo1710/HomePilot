package de.homepilot.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceAndRobotStateTest {
    @Test
    fun eachVoiceIsListedOnceWithoutAlias() {
        val options = groupVoices(listOf(
            Triple("de-DE-language", "DE", false),
            Triple("de-de-x-deb-local", "DE", false),
            Triple("de-de-x-dea-network", "DE", true),
            Triple("de-de-x-dea-local", "DE", false),
            Triple("de-de-x-nfh-network", "DE", true)
        ))
        assertEquals(listOf(
            VoiceOption("dea", "DE", "de-de-x-dea-local", "de-de-x-dea-network"),
            VoiceOption("deb", "DE", "de-de-x-deb-local", null),
            VoiceOption("nfh", "DE", null, "de-de-x-nfh-network")
        ), options)
    }

    @Test
    fun startStaysAvailableWhenPausedOrDocked() {
        assertTrue(7 in X20_PLUS_WORKING_STATES)
        (listOf(2, 3, 5, 21) + X20_PLUS_DOCKED_STATES).forEach { assertFalse(it in X20_PLUS_WORKING_STATES) }
    }
}
