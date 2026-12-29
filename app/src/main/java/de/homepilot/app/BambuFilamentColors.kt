package de.homepilot.app

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Original-Farbnamen der Bambu-Lab-Filamente (seit 1.66.0), z. B. GFA00 + #3F8E43 → „Mistelzweig-Grün“.
 * Quelle ist die Farbliste von Bambu Studio. Sie wird zur Laufzeit von GitHub geladen und nur auf dem
 * Handy zwischengespeichert, nicht ins Repository übernommen (Bambu Studio steht unter AGPL).
 * Aktualisierung höchstens einmal pro Woche; ohne Netz gilt die zuletzt geladene Liste.
 */
internal data class BambuFilamentColor(val name: String, val type: String)

internal object BambuFilamentColors {
    private const val SOURCE =
        "https://raw.githubusercontent.com/bambulab/BambuStudio/master/resources/profiles/BBL/filament/filaments_color_codes.json"
    private const val MAX_AGE_MS = 7L * 24 * 60 * 60 * 1000
    @Volatile private var table: Map<String, BambuFilamentColor>? = null

    private fun cacheFile(context: Context) = File(context.filesDir, "bambu_filament_colors.json")

    /** Lädt die Liste (Zwischenspeicher, sonst GitHub); gibt null zurück, wenn beides fehlt. */
    suspend fun load(context: Context): Map<String, BambuFilamentColor>? = withContext(Dispatchers.IO) {
        val file = cacheFile(context)
        val stale = !file.exists() || System.currentTimeMillis() - file.lastModified() > MAX_AGE_MS
        if (stale) runCatching { download() }.getOrNull()?.let { text ->
            if (runCatching { parse(text) }.getOrNull()?.isNotEmpty() == true) {
                file.writeText(text)
                table = null
            }
        }
        table ?: runCatching { if (file.exists()) parse(file.readText()) else null }.getOrNull()?.also { table = it }
    }

    private fun download(): String {
        val c = URL(SOURCE).openConnection() as HttpURLConnection
        c.connectTimeout = 10_000
        c.readTimeout = 20_000
        return try {
            if (c.responseCode != 200) throw IllegalStateException("HTTP ${c.responseCode}")
            c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }

    /** Schlüssel „<fila_id>|<RRGGBB>“; bei gleichem Schlüssel gewinnt der einfarbige Eintrag. */
    internal fun parse(text: String): Map<String, BambuFilamentColor> {
        val data = JSONObject(text).optJSONArray("data") ?: return emptyMap()
        val result = HashMap<String, BambuFilamentColor>()
        val singleColor = HashSet<String>()
        for (i in 0 until data.length()) {
            val entry = data.optJSONObject(i) ?: continue
            val id = entry.optString("fila_id").takeIf { it.isNotBlank() } ?: continue
            val colors = entry.optJSONArray("fila_color") ?: continue
            val hex = colors.optString(0).removePrefix("#").take(6).uppercase().takeIf { it.length == 6 } ?: continue
            val names = entry.optJSONObject("fila_color_name") ?: continue
            val name = names.optString("de").ifBlank { names.optString("en") }.takeIf { it.isNotBlank() } ?: continue
            val key = "$id|$hex"
            val single = colors.length() == 1
            if (key in result && (key in singleColor || !single)) continue
            result[key] = BambuFilamentColor(name, entry.optString("fila_type"))
            if (single) singleColor += key
        }
        return result
    }

    /** Sucht den Namen zu Filament-ID (tray_info_idx) und Farbwert (tray_color, RRGGBBAA). */
    fun lookup(table: Map<String, BambuFilamentColor>?, filamentId: String?, color: String?): BambuFilamentColor? {
        val id = filamentId?.trim()?.takeIf { it.isNotBlank() } ?: return null
        val hex = color?.trim()?.removePrefix("#")?.take(6)?.uppercase()?.takeIf { it.length == 6 } ?: return null
        return table?.get("$id|$hex")
    }
}
