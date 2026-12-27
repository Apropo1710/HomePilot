package de.homepilot.app

// ---------------------------------------------------------------------------------------------
// Luftreiniger Philips AC0950 über den ioBroker-Adapter philips-air (seit 1.62.0): Werte, Texte und
// Auswertung ohne Android-Abhängigkeit. Oberfläche und Schreiben stehen in MainActivity.kt.
// ---------------------------------------------------------------------------------------------

internal object AirIds {
    const val PREFIX = "philips-air.0"
    const val POWER = "$PREFIX.control.power"
    const val MODE = "$PREFIX.control.mode"
    const val TIMER = "$PREFIX.control.timerCode"
    const val DISPLAY = "$PREFIX.control.displayBrightness"
    const val CHILD_LOCK = "$PREFIX.control.childLock"
    const val BEEP = "$PREFIX.control.beep"
    const val INDEX = "$PREFIX.control.preferredIndex"
    const val RESET_PRE = "$PREFIX.control.resetFilterCleaning"
    const val RESET_HEPA = "$PREFIX.control.resetFilterLife"
    const val PM25 = "$PREFIX.status.pm25"
    const val ALLERGEN = "$PREFIX.status.allergenIndex"
    const val PRE_LEFT = "$PREFIX.filter.preFilterCleanInHours"
    const val PRE_TOTAL = "$PREFIX.filter.preFilterTotalHours"
    const val HEPA_LEFT = "$PREFIX.filter.hepaFilterReplaceInHours"
    const val HEPA_TOTAL = "$PREFIX.filter.hepaFilterTotalHours"
    const val ERROR = "$PREFIX.device.error"
    const val MAINTENANCE = "$PREFIX.device.maintenance"
    const val ONLINE = "$PREFIX.info.connection"
}

/** Raum, solange in der gemeinsamen Einrichtung keiner gewählt ist (Nutzer 27.12.2026). */
internal const val AIR_DEFAULT_ROOM = "Schlafzimmer"

internal val AIR_MODES = listOf("auto" to "Auto", "sleep" to "Schlaf", "medium" to "Mittel", "turbo" to "Turbo")
internal val AIR_TIMERS = listOf("off" to "Aus") + (1..12).map { "${it}h" to if (it == 1) "1 Stunde" else "$it Stunden" }
internal val AIR_DISPLAY = listOf("off" to "Aus", "auto" to "Automatisch", "low" to "Dunkel", "high" to "Hell")
internal val AIR_INDEX = listOf("allergen" to "Allergene", "pm2.5" to "Feinstaub (PM2,5)")

/** Filterlaufzeit in Stunden; 65535 heißt beim Gerät „kein Filter“. */
internal data class AirFilter(val left: Int, val total: Int) {
    val percent: Int get() = (left * 100.0 / total).let { if (it > 0 && it < 1) 1 else it.toInt() }.coerceIn(0, 100)
    val due: Boolean get() = left <= 0
    val soon: Boolean get() = !due && percent <= 5

    companion object {
        fun of(left: Double?, total: Double?): AirFilter? {
            val l = left?.toInt() ?: return null
            val t = total?.toInt() ?: return null
            return if (t in 1..65534 && l in 0..65534) AirFilter(l, t) else null
        }
    }
}

internal data class AirState(
    val online: Boolean?, val power: Boolean, val mode: String?, val timer: String?, val display: String?,
    val childLock: Boolean?, val beep: Boolean?, val index: String?, val pm25: Double?, val allergen: Double?,
    val preFilter: AirFilter?, val hepaFilter: AirFilter?, val warning: String?
) {
    val modeLabel: String? get() = AIR_MODES.firstOrNull { it.first == mode }?.second

    /** Fällige Filter als kurzer Text, sonst null. */
    val filterDue: String? get() = listOfNotNull(
        "Vorfilter reinigen".takeIf { preFilter?.due == true },
        "HEPA-Filter wechseln".takeIf { hepaFilter?.due == true }
    ).joinToString(" · ").ifBlank { null }

    companion object {
        /** null, wenn der Adapter keinen Ein/Aus-Zustand liefert (nicht eingerichtet oder noch keine Daten). */
        fun read(value: (String) -> String?): AirState? {
            fun num(id: String) = value(id)?.toDoubleOrNull()
            fun bool(id: String) = value(id)?.lowercase()?.toBooleanStrictOrNull()
            val power = bool(AirIds.POWER) ?: return null
            // Unbekannte Fehlercodes sind bei diesen Geräten oft harmlos; der Adapter setzt „maintenance“ nur bei bekannten.
            val warning = value(AirIds.ERROR)?.takeIf { bool(AirIds.MAINTENANCE) == true }?.let {
                if (it.contains("pre-filter")) "Vorfilter reinigen" else "Gerät meldet: $it"
            }
            return AirState(
                online = bool(AirIds.ONLINE), power = power, mode = value(AirIds.MODE), timer = value(AirIds.TIMER),
                display = value(AirIds.DISPLAY), childLock = bool(AirIds.CHILD_LOCK), beep = bool(AirIds.BEEP), index = value(AirIds.INDEX),
                pm25 = num(AirIds.PM25), allergen = num(AirIds.ALLERGEN),
                preFilter = AirFilter.of(num(AirIds.PRE_LEFT), num(AirIds.PRE_TOTAL)),
                hepaFilter = AirFilter.of(num(AirIds.HEPA_LEFT), num(AirIds.HEPA_TOTAL)), warning = warning
            )
        }
    }
}

/** Stufe 0 (gut) bis 3 (sehr schlecht) nach den Philips-Grenzen für PM2,5: 12, 35, 55 µg/m³. */
internal fun airPmLevel(pm25: Double): Int = when { pm25 <= 12 -> 0; pm25 <= 35 -> 1; pm25 <= 55 -> 2; else -> 3 }
/** Dasselbe für den Allergen-Index 1–12: 3, 6, 9. */
internal fun airAllergenLevel(index: Double): Int = when { index <= 3 -> 0; index <= 6 -> 1; index <= 9 -> 2; else -> 3 }
internal fun airLevelLabel(level: Int): String = listOf("gut", "mäßig", "schlecht", "sehr schlecht")[level.coerceIn(0, 3)]

/** Raum aus der gemeinsamen Einrichtung; ein gelöschter Raum zählt als „Nicht zugeordnet“. */
internal fun airRoom(stored: String?, rooms: List<String>): String =
    (stored ?: AIR_DEFAULT_ROOM).takeIf { it in rooms } ?: "Nicht zugeordnet"

internal sealed interface AirVoice {
    data class Power(val on: Boolean) : AirVoice
    data class Mode(val mode: String) : AirVoice
    data class Timer(val hours: Int) : AirVoice
    data object TimerUnclear : AirVoice
    data object Filter : AirVoice
    data object Air : AirVoice
    data object Status : AirVoice
}

/** Erkennt Befehle für den Luftreiniger in einem mit [voiceNorm] vorbereiteten Satz; null = nicht gemeint. */
internal fun parseAirVoice(cmd: String): AirVoice? {
    val words = cmd.split(" ").filter { it.isNotBlank() }
    fun has(vararg w: String) = w.any { it in words }
    val named = words.any { it.startsWith("luftreiniger") || it.startsWith("luftfilter") || it.endsWith("luftreiniger") } || " $cmd ".contains(" luft reiniger ")
    if (!named) {
        val question = words.firstOrNull() in setOf("wie", "ist", "was")
        val air = has("luftqualität", "luftwerte", "feinstaub") || (question && has("luft"))
        return if (air) AirVoice.Air else null
    }
    val question = words.first() in setOf("wie", "ist", "was", "wann", "welche", "welcher", "läuft", "hat", "muss", "sag")
    if (question) return when {
        words.any { it.startsWith("filter") || it.startsWith("vorfilter") || it.startsWith("hepa") } -> AirVoice.Filter
        has("luft", "luftqualität", "feinstaub") -> AirVoice.Air
        else -> AirVoice.Status
    }
    val hours = words.zipWithNext().firstOrNull { it.second.startsWith("stunde") }?.first?.let { if (it == "eine" || it == "einer") 1 else voiceNumber(it) }
    if (has("timer") || hours != null) return when {
        hours != null && hours in 1..12 -> AirVoice.Timer(hours)
        hours == null && has("aus", "löschen", "abbrechen", "ausschalten", "stopp") -> AirVoice.Timer(0)
        else -> AirVoice.TimerUnclear
    }
    val mode = when {
        has("turbo", "turbomodus", "volle", "maximal", "stark") -> "turbo"
        has("schlaf", "schlafmodus", "schlafen", "nacht", "nachtmodus", "leise") -> "sleep"
        has("mittel", "mittlere", "mittlerer", "mittleren") -> "medium"
        has("auto", "automatik", "automatisch", "automodus") -> "auto"
        else -> null
    }
    if (mode != null) return AirVoice.Mode(mode)
    if (has("aus", "ausschalten", "ausmachen", "abschalten", "abstellen")) return AirVoice.Power(false)
    if (has("an", "ein", "einschalten", "anschalten", "anmachen", "anstellen", "starten")) return AirVoice.Power(true)
    return if (words.any { it.startsWith("filter") }) AirVoice.Filter else AirVoice.Status
}
