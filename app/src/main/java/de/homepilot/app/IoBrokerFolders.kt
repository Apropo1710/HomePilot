package de.homepilot.app

import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/**
 * Legt fehlende übergeordnete Ordner in `0_userdata.0` an, bevor ein Datenpunkt geschrieben wird
 * (ioBroker-Admin „Gesundheit“ meldet sonst fehlende Ordner). Vorhandene Objekte werden nie verändert;
 * klappt das Anlegen nicht, wird der Datenpunkt trotzdem geschrieben.
 */
internal object IoBrokerFolders {
    private const val ROOT = "0_userdata.0"

    /** Bereits vorhandene oder angelegte Ordner je Server, damit nicht bei jedem Schreiben gefragt wird. */
    private val known = ConcurrentHashMap.newKeySet<String>()

    /** Alle Ordner zwischen `0_userdata.0` und dem Datenpunkt, von oben nach unten. */
    fun parents(id: String): List<String> {
        if (!id.startsWith("$ROOT.")) return emptyList()
        val parts = id.removePrefix("$ROOT.").split('.')
        return (1 until parts.size).map { "$ROOT." + parts.take(it).joinToString(".") }
    }

    fun definition(folderId: String): JSONObject = JSONObject()
        .put("type", "folder")
        .put("common", JSONObject().put("name", folderId.substringAfterLast('.')))
        .put("native", JSONObject())

    /** [emit] sendet an ioBroker; [then] läuft in jedem Fall genau einmal danach. */
    fun ensure(server: String, id: String, emit: (String, Array<Any?>) -> Unit, then: () -> Unit) {
        val open = parents(id).filter { "$server|$it" !in known }
        fun next(index: Int) {
            val folder = open.getOrNull(index) ?: run { then(); return }
            emit("getObject", arrayOf(folder, IoBrokerAck { args ->
                val failed = args.firstOrNull()?.takeUnless { it == JSONObject.NULL } != null
                val existing = args.getOrNull(1)?.takeUnless { it == JSONObject.NULL }
                when {
                    failed -> next(index + 1)
                    existing != null -> { known.add("$server|$folder"); next(index + 1) }
                    else -> emit("setObject", arrayOf(folder, definition(folder), IoBrokerAck { setArgs ->
                        if (setArgs.firstOrNull()?.takeUnless { it == JSONObject.NULL } == null) known.add("$server|$folder")
                        next(index + 1)
                    }))
                }
            }))
        }
        next(0)
    }
}
