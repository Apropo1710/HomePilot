package de.homepilot.app

/** Wechsel „zu Hause“/„weg“ mit der Uhrzeit, zu der er passiert ist. */
internal data class PresenceEvent(val home: Boolean, val at: Long)

/**
 * Noch nicht gemeldete Wechsel dieses Handys und der zuletzt gemeldete Zustand (null = noch nie gemeldet).
 * Ohne Android, damit prüfbar (`PresenceLogTest`). „Weg“ gilt erst nach [GRACE_MS] ohne Heim-WLAN;
 * kommt das WLAN vorher zurück, war es nur ein Aussetzer und wird nicht gemeldet.
 */
internal data class PresenceLog(val sent: Boolean? = null, val events: List<PresenceEvent> = emptyList()) {
    /** Aktueller Zustand einschließlich noch nicht gemeldeter Wechsel. */
    val current: Boolean? get() = events.lastOrNull()?.home ?: sent

    fun record(home: Boolean, now: Long): PresenceLog {
        if (current == home) return this
        val last = events.lastOrNull()
        if (home && last != null && !last.home && now - last.at < GRACE_MS) {
            val shorter = copy(events = events.dropLast(1))
            return if (shorter.current == true) shorter else shorter.copy(events = shorter.events + PresenceEvent(true, now))
        }
        return copy(events = (events + PresenceEvent(home, now)).takeLast(MAX_EVENTS))
    }

    /** Ältester Wechsel, der jetzt gemeldet werden darf. */
    fun due(now: Long): PresenceEvent? = events.firstOrNull()?.takeIf { it.home || now - it.at >= GRACE_MS }

    fun delivered(event: PresenceEvent): PresenceLog = copy(sent = event.home, events = events - event)

    fun encodeEvents(): String = events.joinToString(";") { "${if (it.home) 1 else 0}@${it.at}" }

    companion object {
        const val GRACE_MS = 2 * 60_000L
        private const val MAX_EVENTS = 100

        fun decodeEvents(raw: String?): List<PresenceEvent> = raw.orEmpty().split(";").mapNotNull { part ->
            val at = part.substringAfter("@", "").toLongOrNull() ?: return@mapNotNull null
            when (part.substringBefore("@")) { "1" -> PresenceEvent(true, at); "0" -> PresenceEvent(false, at); else -> null }
        }

        /** Wartezeit nach dem [attempt]-ten Fehlversuch: 1, 2, 4 … höchstens 60 Minuten. */
        fun retryDelayMs(attempt: Int): Long = (1L shl attempt.coerceIn(1, 7) - 1).coerceAtMost(60L) * 60_000L
    }
}
