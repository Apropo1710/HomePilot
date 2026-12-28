package de.homepilot.app

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

// ---------------------------------------------------------------------------------------------
// Zeitpläne für den Luftreiniger (seit 1.63.0). HomePilot speichert sie nur; geschaltet wird vom
// ioBroker-Skript iobroker/luftreiniger-zeitplan.js. Die Terminregel hier und im Skript muss gleich bleiben.
// ---------------------------------------------------------------------------------------------

internal const val AIR_SCHEDULE_ID = "0_userdata.0.HomePilot.airSchedule"
internal const val AIR_SCHEDULE_STATUS_ID = "0_userdata.0.HomePilot.airScheduleStatus"

internal val AIR_SCHEDULE_MODES = listOf("off" to "Aus") + AIR_MODES
internal val AIR_REPEATS = listOf(0 to "Einmalig", 1 to "Jede Woche", 2 to "Alle 2 Wochen", 3 to "Alle 3 Wochen", 4 to "Alle 4 Wochen")

private val DAY_NAMES = listOf("Mo", "Di", "Mi", "Do", "Fr", "Sa", "So")
private val SHORT_DATE = DateTimeFormatter.ofPattern("dd.MM.", Locale.GERMAN)

internal data class AirSchedule(
    val id: String, val enabled: Boolean, val mode: String, val after: String,
    /** 1 = Montag … 7 = Sonntag; bei einmaligen Plänen ohne Bedeutung. */
    val days: Set<Int>, val from: String, val to: String, val start: LocalDate,
    /** 0 = einmalig am Startdatum, sonst alle n Wochen, gezählt ab der Woche des Startdatums. */
    val every: Int, val skip: Set<LocalDate> = emptySet()
) {
    /** Ohne Rücksicht auf Übersprungenes. */
    private fun planned(day: LocalDate): Boolean {
        if (every == 0) return day == start
        if (day < start || day.dayOfWeek.value !in days) return false
        val weeks = ChronoUnit.WEEKS.between(monday(start), monday(day))
        return weeks % every == 0L
    }

    private fun endOf(day: LocalDate): LocalDateTime {
        val f = LocalTime.parse(from); val t = LocalTime.parse(to)
        return (if (t <= f) day.plusDays(1) else day).atTime(t)
    }

    /** Die nächsten Termine, deren Ende noch bevorsteht (auch ein gerade laufender). */
    fun next(now: LocalDateTime, count: Int, includeSkipped: Boolean = false): List<LocalDate> =
        generateSequence(maxOf(now.toLocalDate().minusDays(1), start)) { it.plusDays(1) }.take(400)
            .filter { planned(it) && (includeSkipped || it !in skip) && endOf(it) > now }.take(count).toList()

    val title: String get() = (if (every == 0) dateLabel(start) else daysLabel(days)) + " · $from–$to"
    val action: String get() = "${modeLabel(mode)}, danach ${modeLabel(after)}"
    val repeat: String get() = if (every == 0) "Einmalig" else AIR_REPEATS.first { it.first == every }.second + " ab ${start.format(SHORT_DATE)}"

    fun toJson(): JSONObject = JSONObject().put("id", id).put("enabled", enabled).put("mode", mode).put("after", after)
        .put("days", JSONArray(days.sorted())).put("from", from).put("to", to).put("start", start.toString())
        .put("every", every).put("skip", JSONArray(skip.sorted().map { it.toString() }))

    companion object {
        private fun monday(d: LocalDate) = d.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        fun modeLabel(mode: String) = AIR_SCHEDULE_MODES.firstOrNull { it.first == mode }?.second ?: mode
        fun dateLabel(d: LocalDate) = DAY_NAMES[d.dayOfWeek.value - 1] + " " + d.format(SHORT_DATE)

        fun daysLabel(days: Set<Int>): String {
            val s = days.sorted()
            return when {
                s.size == 7 -> "Täglich"
                s.size >= 3 && s.last() - s.first() == s.size - 1 -> "${DAY_NAMES[s.first() - 1]}–${DAY_NAMES[s.last() - 1]}"
                else -> s.joinToString(", ") { DAY_NAMES[it - 1] }
            }
        }

        /**
         * Vorlage „Nachtschicht“ (Nutzer 28.12.2026): Nachtschichtwoche ab 04.01.2027, dann alle 3 Wochen; geschlafen
         * wird am Tag danach, also Dienstag bis Samstag. Uhrzeiten sind nur ein Vorschlag.
         */
        fun nightShift(id: String, today: LocalDate): AirSchedule {
            var start = LocalDate.of(2027, 1, 4)
            while (start.plusDays(5) < today) start = start.plusWeeks(3)
            return AirSchedule(id, true, "sleep", "auto", setOf(2, 3, 4, 5, 6), "08:00", "15:00", start, 3)
        }

        fun fromJson(o: JSONObject): AirSchedule? = runCatching {
            fun <T> list(key: String, read: (JSONArray, Int) -> T): Set<T> =
                o.optJSONArray(key)?.let { a -> (0 until a.length()).map { read(a, it) }.toSet() }.orEmpty()
            AirSchedule(
                id = o.getString("id"), enabled = o.optBoolean("enabled", true), mode = o.getString("mode"), after = o.getString("after"),
                days = list("days") { a, i -> a.getInt(i) }, from = LocalTime.parse(o.getString("from")).toString(), to = LocalTime.parse(o.getString("to")).toString(),
                start = LocalDate.parse(o.getString("start")), every = o.getInt("every").coerceIn(0, 4),
                skip = list("skip") { a, i -> LocalDate.parse(a.getString(i)) }
            )
        }.getOrNull()

        fun listFrom(doc: JSONObject): List<AirSchedule> =
            doc.optJSONArray("items")?.let { a -> (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let(::fromJson) } }.orEmpty()

        fun document(items: List<AirSchedule>): JSONObject = JSONObject().put("version", 1).put("items", JSONArray(items.map { it.toJson() }))
    }
}

/** Zustand des ioBroker-Skripts; es meldet sich jede Minute. */
internal data class AirScheduleScript(val running: Boolean, val error: String?) {
    companion object {
        fun read(raw: String?, nowMs: Long): AirScheduleScript {
            val o = raw?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return AirScheduleScript(false, null)
            return AirScheduleScript(nowMs - o.optLong("ts", 0L) < 5 * 60_000L, o.optString("error").takeIf { it.isNotBlank() })
        }
    }
}
