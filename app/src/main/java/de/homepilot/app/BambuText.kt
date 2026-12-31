package de.homepilot.app

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/** Tag, an dem ein Druck fertig wird: null = heute, sonst „morgen“, „übermorgen“ oder „Di. 29.12.“. */
internal fun bambuFinishDay(finish: Instant, now: Instant = Instant.now(), zone: ZoneId = ZoneId.systemDefault()): String? {
    val day = finish.atZone(zone).toLocalDate()
    return when (ChronoUnit.DAYS.between(now.atZone(zone).toLocalDate(), day)) {
        0L -> null
        1L -> "morgen"
        2L -> "übermorgen"
        else -> DateTimeFormatter.ofPattern("EE dd.MM.", Locale.GERMANY).format(day)
    }
}

/** Modellnamen sind in manchen 3MF-Dateien doppelt kodiert („Majora&amp;apos;s“); der Adapter löst nur eine Ebene auf. */
internal fun decodeEntities(value: String): String = value
    .replace("&apos;", "'").replace("&#39;", "'").replace("&quot;", "\"").replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")

/**
 * Restmenge in Prozent nur für Bambu-Spulen mit RFID-Chip: Ohne Chip (tray_uuid leer oder nur Nullen) kann das AMS
 * den Rest nicht messen; manche Drucker melden dann trotzdem 100 %.
 */
internal fun bambuRemainPercent(trayUuid: String?, remain: Int?): Int? =
    remain?.takeIf { it in 0..100 && trayUuid != null && trayUuid.any { c -> c.isLetterOrDigit() && c != '0' } && trayUuid != "null" }
