package de.homepilot.app

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/**
 * Auswertung gesprochener ToDos (seit 1.60.0 eigene Datei, ohne Android, damit sie testbar ist).
 * Datum, Uhrzeit und Tageszeit werden im Satz durch [MARK] ersetzt; was übrig bleibt, ist der Titel.
 */
private const val MARK = "§"

internal data class VoiceTodoDraft(
    val title: String,
    val date: LocalDate?,
    val time: LocalTime?,
    val urgency: TodoUrgency,
    val shared: Boolean
) {
    /** Ergänzt aus der Antwort auf „Wofür ist das ToDo?“; was schon gesagt wurde, bleibt. */
    fun completedBy(answer: VoiceTodoDraft) = VoiceTodoDraft(
        title = answer.title,
        date = if (date == null && time == null) answer.date else date,
        time = time ?: answer.time,
        urgency = if (urgency != TodoUrgency.NORMAL) urgency else answer.urgency,
        shared = shared || answer.shared
    )

    /** Uhrzeit ohne Tag: heute, wenn sie noch kommt, sonst morgen. Tag ohne Uhrzeit: 9:00. */
    fun due(now: LocalDateTime): LocalDateTime? {
        if (date == null && time == null) return null
        val t = time ?: LocalTime.of(9, 0)
        return (date ?: if (now.toLocalTime().isBefore(t)) now.toLocalDate() else now.toLocalDate().plusDays(1)).atTime(t)
    }
}

private val TODO_CREATE = Regex(
    "^(?:(?:erstelle|erstell|mache|mach|lege|leg)(?: mir)? )?(?:(?:neues|neue|neuer|neuen|ein|eine|einen|gemeinsames|gemeinsame|gemeinsamen|persönliches|persönliche|persönlichen) )*" +
        "(?:todo|aufgabe|erinnerung)(?: anlegen| hinzufügen| erstellen)?(?: (.+))?$"
)
private val TODO_REMIND = Regex("^(?:erinnere mich|erinner mich)(?: daran)?(?: dass ich)?(?: (.+))?$")
private val TODO_WRITE = Regex("^(?:schreib|schreibe|setz|setze)(?: mir)? (.+?) auf (?:die |meine )?(?:todo liste|liste|todos)$")

/** Inhalt hinter „Neues ToDo …“ / „Erinnere mich …“ (leer, wenn nichts folgt) oder null, wenn es kein neues ToDo ist. */
internal fun voiceTodoBody(cmd: String): String? {
    val m = TODO_CREATE.find(cmd) ?: TODO_REMIND.find(cmd) ?: TODO_WRITE.find(cmd) ?: return null
    return m.groupValues[1].trim().takeUnless { it == "liste" || it.startsWith("liste ") }
}

/** Beginnt der Satz mit einem neuen ToDo? Dann hört HomePilot nach einer Sprechpause weiter zu. */
internal fun isVoiceTodoStart(cmd: String): Boolean =
    (TODO_CREATE.containsMatchIn(cmd) || TODO_REMIND.containsMatchIn(cmd)) && voiceTodoBody(cmd) != null &&
        !Regex(" (?:erledigt|abhaken|fertig|vorlesen)$").containsMatchIn(cmd)

private const val WEEKDAYS = "montag|dienstag|mittwoch|donnerstag|freitag|samstag|sonntag"
private const val DAYTIMES = "früh|morgens|vormittags|vormittag|mittags|mittag|nachmittags|nachmittag|abends|abend|nachts|nacht"
private val MONTHS = listOf("januar", "februar", "märz", "april", "mai", "juni", "juli", "august", "september", "oktober", "november", "dezember")

private enum class Daytime(val default: Int) { MORNING(8), FORENOON(10), NOON(12), AFTERNOON(15), EVENING(19), NIGHT(22) }

private fun daytimeOf(word: String) = when (word.removeSuffix("s")) {
    "vormittag" -> Daytime.FORENOON
    "mittag" -> Daytime.NOON
    "nachmittag" -> Daytime.AFTERNOON
    "abend" -> Daytime.EVENING
    "nacht" -> Daytime.NIGHT
    else -> Daytime.MORNING
}

/**
 * [body] = normalisierter Text ohne „Neues ToDo“, [raw] = Text der Spracherkennung (für die Groß-/Kleinschreibung).
 * [answer] = Antwort auf „Wofür ist das ToDo?“: ein „für“ am Anfang gehört dann nicht zum Titel.
 */
internal fun parseVoiceTodo(body: String, raw: String, now: LocalDateTime, shared: Boolean = false, answer: Boolean = false): VoiceTodoDraft {
    var rest = " $body "
    val forAll = Regex(" (?:gemeinsam|für alle|für uns) ")
    val isShared = shared || forAll.containsMatchIn(rest)
    rest = rest.replace(forAll, " ")
    var urgency = TodoUrgency.NORMAL
    listOf(Regex(" (?:sehr dringend|dringend|eilig) ") to TodoUrgency.URGENT, Regex(" (?:wichtig|hohe priorität|priorität hoch|hoch) ") to TodoUrgency.HIGH,
        Regex(" (?:unwichtig|niedrige priorität|priorität niedrig|niedrig) ") to TodoUrgency.LOW).forEach { (re, u) ->
        if (re.containsMatchIn(rest)) { if (urgency == TodoUrgency.NORMAL) urgency = u; rest = rest.replace(re, " ") }
    }
    // „Montagabend“, „heute Morgen“, „am Morgen“, „am späten Nachmittag“ vereinheitlichen.
    rest = rest.replace(Regex(" ($WEEKDAYS)(früh|morgen|vormittag|mittag|nachmittag|abend|nacht) "), " $1 $2 ")
        .replace(Regex(" (heute|übermorgen|$WEEKDAYS) morgen "), " $1 früh ")
        .replace(" am morgen ", " am früh ")
        .replace(Regex(" (am|in der) (?:frühen|späten) "), " $1 ")

    var date: LocalDate? = null
    var time: LocalTime? = null
    var halfPast = false
    /** Ersetzt den ersten Treffer durch [MARK], wenn [use] ihn verwerten konnte. */
    fun cut(re: Regex, use: (MatchResult) -> Boolean) { re.find(rest)?.let { if (use(it)) rest = rest.replaceRange(it.range, " $MARK ") } }
    fun clock(h: Int?, min: Int): Boolean { if (h == null || h !in 0..23 || min !in 0..59) return false; time = LocalTime.of(h, min); return true }

    cut(Regex(" in ([\\p{L}\\d]+) (minuten|minute|stunden|stunde|tagen|tag|wochen|woche) ")) { r ->
        val n = voiceNumber(r.groupValues[1])?.toLong() ?: return@cut false
        val unit = r.groupValues[2]
        val t = when { unit.startsWith("minute") -> now.plusMinutes(n); unit.startsWith("stunde") -> now.plusHours(n); unit.startsWith("tag") -> now.plusDays(n); else -> now.plusWeeks(n) }
        date = t.toLocalDate()
        if (unit.startsWith("minute") || unit.startsWith("stunde")) time = t.toLocalTime().withSecond(0).withNano(0)
        true
    }
    val exact = time != null
    if (!exact) {
        cut(Regex(" (?:(?:um|gegen) )?halb ([\\p{L}\\d]+) ")) { r ->
            val h = voiceNumber(r.groupValues[1])?.takeIf { it in 1..12 } ?: return@cut false
            halfPast = true
            clock(h - 1, 30)
        }
        // Auch ohne „um“, sobald „Uhr“ folgt („morgen 18 Uhr“, „18:30“).
        if (time == null) cut(Regex(" (?:(?:um|gegen) )?([\\p{L}\\d]+) uhr(?: (\\d{1,2}))? ")) { r -> clock(voiceNumber(r.groupValues[1]), r.groupValues[2].toIntOrNull() ?: 0) }
        if (time == null) cut(Regex(" (?:um|gegen) (\\d{1,2})(?: (\\d{1,2}))? ")) { r -> clock(r.groupValues[1].toInt(), r.groupValues[2].toIntOrNull() ?: 0) }
    }
    cut(Regex(" (heute|morgen|übermorgen) ")) { r ->
        date = now.toLocalDate().plusDays(when (r.groupValues[1]) { "übermorgen" -> 2L; "morgen" -> 1L; else -> 0L }); true
    }
    cut(Regex(" (?:am |nächsten |kommenden )?($WEEKDAYS) ")) { r ->
        val target = WEEKDAYS.split("|").indexOf(r.groupValues[1]) + 1
        var d = now.toLocalDate().plusDays(1)
        while (d.dayOfWeek.value != target) d = d.plusDays(1)
        date = d; true
    }
    cut(Regex(" (?:am |zum )?(\\d{1,2}) (\\d{1,2}|${MONTHS.joinToString("|")})(?: (\\d{4}))? ")) { r ->
        val month = r.groupValues[2].toIntOrNull() ?: (MONTHS.indexOf(r.groupValues[2]) + 1)
        val year = r.groupValues[3].toIntOrNull()
        val d = runCatching { LocalDate.of(year ?: now.year, month, r.groupValues[1].toInt()) }.getOrNull() ?: return@cut false
        date = if (year == null && d.isBefore(now.toLocalDate())) d.plusYears(1) else d
        true
    }

    // Tageszeit: neben Datum/Uhrzeit, mit „am“ oder in eindeutiger Form – nicht das Wort „Abend“ mitten im Titel.
    var daytime: Daytime? = null
    val daytimeForms = listOf(
        Regex("(?<= )(?:(?:am|zum|gegen|in der) )?($DAYTIMES)(?= $MARK )"),
        Regex("(?<= $MARK )(?:(?:am|zum|gegen|in der) )?($DAYTIMES)(?= )"),
        Regex("(?<= )(?:am|in der) ($DAYTIMES)(?= )"),
        Regex("(?<= )(vormittags|vormittag|nachmittags|nachmittag|morgens|mittags|abends|nachts)(?= )")
    )
    while (true) {
        val m = daytimeForms.firstNotNullOfOrNull { it.find(rest) } ?: break
        if (daytime == null) daytime = daytimeOf(m.groupValues[1])
        rest = rest.replaceRange(m.range, MARK)
    }
    val said = time
    if (!exact) when {
        said == null -> daytime?.let { time = LocalTime.of(it.default, 0) }
        daytime == null -> if (halfPast && said.hour < 7) time = said.plusHours(12)
        daytime == Daytime.NIGHT && said.hour == 12 -> { time = said.withHour(0); date = date?.plusDays(1) }
        daytime == Daytime.NIGHT && said.hour < 6 -> if (date == now.toLocalDate() && said.isBefore(now.toLocalTime())) date = date?.plusDays(1)
        daytime == Daytime.NOON && said.hour in 1..4 || daytime == Daytime.AFTERNOON && said.hour in 1..11 ||
            daytime == Daytime.EVENING && said.hour in 1..11 || daytime == Daytime.NIGHT && said.hour in 6..11 -> time = said.plusHours(12)
    }

    // „für“, „am“, „bis“ … direkt vor Datum/Uhrzeit gehören nicht zum Titel.
    val lead = Regex(" (?:für|am|um|gegen|bis|zum|zur|den|der) (?=$MARK )")
    while (lead.containsMatchIn(rest)) rest = rest.replace(lead, " ")
    var title = rest.replace(MARK, " ").replace(Regex("\\s+"), " ").trim()
    title = " $title ".replace(Regex(" (?:dass ich|daran|bitte|noch|mal|an) $"), " ").replace(Regex("^ (?:dass ich|daran|bitte|an) "), " ").trim().removeSuffix(" zu").trim()
    if (answer) title = title.removePrefix("für ").trim()
    if (title.split(" ").all { it in setOf("", "für", "am", "um", "an", "zu", "bis", "zum", "gegen", "uhr", "bitte", "ein", "eine", "einen") }) title = ""
    return VoiceTodoDraft(voiceRestoreCase(title, raw).replaceFirstChar { it.uppercase() }, date, time, urgency, isShared)
}

/** Holt für [text] (normalisiert, klein) die Schreibweise der Spracherkennung aus [raw] zurück, auch „E-Mail“. */
internal fun voiceRestoreCase(text: String, raw: String): String {
    val words = text.split(" ").filter { it.isNotBlank() }
    val tokens = raw.split(Regex("\\s+")).map { it.trim('.', ',', '!', '?', ';', ':', '„', '“', '"', '\'', '(', ')') }.filter { it.isNotBlank() }
        .map { it to voiceNorm(it).split(" ") }
    val out = mutableListOf<String>()
    var from = 0
    var i = 0
    while (i < words.size) {
        fun fits(t: Pair<String, List<String>>) = t.second.size <= words.size - i && t.second.indices.all { t.second[it] == words[i + it] }
        val hit = (from until tokens.size).firstOrNull { fits(tokens[it]) } ?: tokens.indices.firstOrNull { fits(tokens[it]) }
        if (hit == null) { out.add(words[i]); i++ } else { out.add(tokens[hit].first); i += tokens[hit].second.size; from = hit + 1 }
    }
    return out.joinToString(" ")
}

/** Kleinschreibung, Satzzeichen weg, typische Schreibweisen der Spracherkennung vereinheitlicht. */
internal fun voiceNorm(raw: String): String {
    var s = " " + raw.lowercase(java.util.Locale.GERMAN) + " "
    // „10.00 Uhr“, „18:30 Uhr“ → „10 uhr 00“; „24.12.18 Uhr“ bleibt ein Datum.
    s = s.replace(Regex("(?<![\\d.])(\\d{1,2})[.:](\\d{2}) ?uhr\\b"), "$1 uhr $2")
    // „18:30“ → „18 uhr 30“, bevor der Doppelpunkt verschwindet.
    s = s.replace(Regex("(\\d{1,2}):(\\d{2})"), "$1 uhr $2")
    s = s.replace("%", " prozent ").replace(Regex("[.,!?;:„“\"'()]"), " ").replace("-", " ").replace("+", " plus ")
    s = s.replace(Regex("\\s+"), " ")
    listOf(
        " to dos " to " todos ", " to do " to " todo ", " todo's " to " todos ",
        " warm weiß " to " warmweiß ", " kalt weiß " to " kaltweiß ", " warmes weiß " to " warmweiß ", " kaltes weiß " to " kaltweiß ",
        " gäste wlan " to " gästewlan ", " gast wlan " to " gästewlan ", " gäste w lan " to " gästewlan ", " gastzugang " to " gästewlan ",
        " fritz box " to " fritzbox ", " x 20 " to " x20 ", " x zwanzig " to " x20 ", " x20 plus " to " x20 ", " ix 20 " to " x20 ",
        " 3d drucker " to " drucker ", " 3 d drucker " to " drucker "
    ).forEach { (a, b) -> s = s.replace(a, b) }
    return s.trim()
}

internal val VOICE_NUMBER_WORDS = mapOf(
    "null" to 0, "eins" to 1, "einen" to 1, "eine" to 1, "zwei" to 2, "drei" to 3, "vier" to 4, "fünf" to 5, "sechs" to 6, "sieben" to 7,
    "acht" to 8, "neun" to 9, "zehn" to 10, "elf" to 11, "zwölf" to 12, "fünfzehn" to 15, "zwanzig" to 20, "dreißig" to 30,
    "vierzig" to 40, "fünfzig" to 50, "sechzig" to 60, "siebzig" to 70, "achtzig" to 80, "neunzig" to 90, "hundert" to 100
)

internal fun voiceNumber(word: String?): Int? = word?.toIntOrNull() ?: VOICE_NUMBER_WORDS[word]
