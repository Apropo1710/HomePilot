package de.homepilot.app

import org.json.JSONArray
import org.json.JSONObject

/**
 * Versioned representation of HomePilot's shared ioBroker configuration.
 *
 * This model deliberately does not perform network writes or migration itself.
 * The sync layer must only initialize a missing remote document after confirming
 * that the object/state is genuinely absent; read/ACL/network errors must never
 * be interpreted as an empty configuration.
 */
internal data class HomePilotSharedConfig(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val revision: Long = 0L,
    val updatedAt: Long = 0L,
    val rooms: List<String> = DEFAULT_ROOMS,
    val deviceNames: Map<String, String> = emptyMap(),
    val deviceRooms: Map<String, String> = emptyMap(),
    val deviceKinds: Map<String, String> = emptyMap(),
    val hiddenDeviceItems: Set<String> = emptySet(),
    /** Hue-Lampen, die in HomePilot übernommen wurden (optional, ältere Dokumente haben das Feld nicht). */
    val importedLights: Set<String> = emptySet(),
    /** Übernommene Geräte aus der Gerätesuche, z. B. Tuya (seit 1.45.3, optional). */
    val importedDevices: Set<String> = emptySet(),
    /** Gäste-WLAN der FRITZ!Box für den QR-Code (seit 1.45.1, nur Admins ändern; optional). */
    val guestWifiSsid: String = "",
    val guestWifiPassword: String = "",
    /** Konten, die die Heizung unter „Mehr“ sehen (seit 1.48.0); null = nie eingestellt, dann nur Admins. */
    val heatingUsers: Set<String>? = null,
    /** Raum für „Licht …“ ohne Raumangabe per Sprache (seit 1.52.0); null = nie gespeichert (Wohnzimmer). */
    val voiceDefaultRoom: String? = null,
    /** „Helligkeit beim Einschalten“ je Lampe (Lampen-ID → Prozent), seit 1.50.0; null = nie gespeichert. */
    val lightOnBrightness: Map<String, Int>? = null,
    /** Überschuss-Meldung (seit 1.55.0, nur Admins): Mindest-Einspeisung in Watt und Mindestdauer in Minuten. */
    val surplusMinWatts: Int? = null,
    val surplusMinMinutes: Int? = null
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("schemaVersion", schemaVersion)
        put("revision", revision)
        put("updatedAt", updatedAt)
        put("rooms", JSONArray(rooms))
        put("deviceNames", stringMapToJson(deviceNames))
        put("deviceRooms", stringMapToJson(deviceRooms))
        put("deviceKinds", stringMapToJson(deviceKinds))
        put("hiddenDeviceItems", JSONArray(hiddenDeviceItems.sorted()))
        put("importedLights", JSONArray(importedLights.sorted()))
        put("importedDevices", JSONArray(importedDevices.sorted()))
        put("guestWifiSsid", guestWifiSsid)
        put("guestWifiPassword", guestWifiPassword)
        heatingUsers?.let { put("heatingUsers", JSONArray(it.sorted())) }
        voiceDefaultRoom?.let { put("voiceDefaultRoom", it) }
        lightOnBrightness?.let { map -> put("lightOnBrightness", JSONObject().apply { map.toSortedMap().forEach { (k, v) -> put(k, v) } }) }
        surplusMinWatts?.let { put("surplusMinWatts", it) }
        surplusMinMinutes?.let { put("surplusMinMinutes", it) }
    }

    companion object {
        const val CURRENT_SCHEMA_VERSION = 1
        val DEFAULT_ROOMS = listOf(
            "Wohnzimmer", "Küche", "Schlafzimmer", "Bad",
            "Hauswirtschaft", "Nicht zugeordnet"
        )

        /**
         * Returns null for malformed or unsupported documents instead of silently
         * replacing remote data with defaults.
         */
        fun fromJson(json: JSONObject): HomePilotSharedConfig? {
            val version = json.optInt("schemaVersion", -1)
            if (version !in 1..CURRENT_SCHEMA_VERSION) return null

            val roomsArray = json.optJSONArray("rooms") ?: return null
            val rooms = (0 until roomsArray.length())
                .mapNotNull { roomsArray.optString(it).takeIf(String::isNotBlank) }
                .distinct()
            if (rooms.isEmpty()) return null

            val names = readStringMap(json.optJSONObject("deviceNames")) ?: return null
            val mappings = readStringMap(json.optJSONObject("deviceRooms")) ?: return null
            val kinds = readStringMap(json.optJSONObject("deviceKinds")) ?: return null
            val hiddenArray = json.optJSONArray("hiddenDeviceItems") ?: JSONArray()
            val hidden = (0 until hiddenArray.length())
                .mapNotNull { hiddenArray.optString(it).takeIf(String::isNotBlank) }
                .toSet()
            val importedArray = json.optJSONArray("importedLights") ?: JSONArray()
            val imported = (0 until importedArray.length())
                .mapNotNull { importedArray.optString(it).takeIf(String::isNotBlank) }
                .toSet()

            return HomePilotSharedConfig(
                schemaVersion = version,
                revision = json.optLong("revision", 0L).coerceAtLeast(0L),
                updatedAt = json.optLong("updatedAt", 0L).coerceAtLeast(0L),
                rooms = rooms,
                deviceNames = names,
                deviceRooms = mappings,
                deviceKinds = kinds,
                hiddenDeviceItems = hidden,
                importedLights = imported,
                importedDevices = json.optJSONArray("importedDevices")?.let { arr ->
                    (0 until arr.length()).mapNotNull { arr.optString(it).takeIf(String::isNotBlank) }.toSet()
                } ?: emptySet(),
                guestWifiSsid = json.optString("guestWifiSsid", ""),
                guestWifiPassword = json.optString("guestWifiPassword", ""),
                heatingUsers = json.optJSONArray("heatingUsers")?.let { arr ->
                    (0 until arr.length()).mapNotNull { arr.optString(it).takeIf(String::isNotBlank) }.toSet()
                },
                voiceDefaultRoom = json.optString("voiceDefaultRoom").takeIf { it.isNotBlank() },
                lightOnBrightness = json.optJSONObject("lightOnBrightness")?.let { obj ->
                    obj.keys().asSequence().mapNotNull { k -> obj.optInt(k, -1).takeIf { it in 1..100 }?.let { k to it } }.toMap()
                },
                surplusMinWatts = json.optInt("surplusMinWatts", -1).takeIf { it in 100..30000 },
                surplusMinMinutes = json.optInt("surplusMinMinutes", -1).takeIf { it in 5..240 }
            )
        }

        /**
         * Creates the initial document from existing local preferences.
         * Call only after the sync layer has verified that no remote config exists.
         */
        fun initialFromLocal(
            rooms: List<String>,
            deviceNames: Map<String, String>,
            deviceRooms: Map<String, String>,
            deviceKinds: Map<String, String>,
            hiddenDeviceItems: Set<String>,
            importedLights: Set<String> = emptySet(),
            now: Long = System.currentTimeMillis()
        ): HomePilotSharedConfig = HomePilotSharedConfig(
            schemaVersion = CURRENT_SCHEMA_VERSION,
            revision = 1L,
            updatedAt = now,
            rooms = rooms.filter(String::isNotBlank).distinct().ifEmpty { DEFAULT_ROOMS },
            deviceNames = deviceNames,
            deviceRooms = deviceRooms,
            deviceKinds = deviceKinds,
            hiddenDeviceItems = hiddenDeviceItems,
            importedLights = importedLights
        )

        private fun readStringMap(json: JSONObject?): Map<String, String>? {
            if (json == null) return emptyMap()
            val result = LinkedHashMap<String, String>()
            val keys = json.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val value = json.opt(key)
                if (value !is String) return null
                result[key] = value
            }
            return result
        }

        private fun stringMapToJson(values: Map<String, String>) = JSONObject().apply {
            values.toSortedMap().forEach { (key, value) -> put(key, value) }
        }
    }
}

/**
 * Per-HomePilot-account preferences. Never merge this document into shared config.
 */
internal data class HomePilotUserProfile(
    val schemaVersion: Int = HomePilotSharedConfig.CURRENT_SCHEMA_VERSION,
    val revision: Long = 0L,
    val updatedAt: Long = 0L,
    val favoriteIds: Set<String> = emptySet(),
    val favoriteOrder: List<String> = emptyList(),
    val disconnectTimeoutMinutes: Int = 30,
    /** Per-account ordering of all reorderable HomePilot tile groups. */
    val tileOrders: Map<String, List<String>> = emptyMap()
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("schemaVersion", schemaVersion)
        put("revision", revision)
        put("updatedAt", updatedAt)
        put("favoriteIds", JSONArray(favoriteIds.sorted()))
        put("favoriteOrder", JSONArray(favoriteOrder))
        put("disconnectTimeoutMinutes", disconnectTimeoutMinutes)
        put("tileOrders", JSONObject().apply {
            tileOrders.toSortedMap().forEach { (key, order) -> put(key, JSONArray(order)) }
        })
    }

    companion object {
        fun fromJson(json: JSONObject): HomePilotUserProfile? {
            val version = json.optInt("schemaVersion", -1)
            if (version !in 1..HomePilotSharedConfig.CURRENT_SCHEMA_VERSION) return null
            val timeout = json.optInt("disconnectTimeoutMinutes", 30)
            if (timeout !in setOf(15, 30, 60, 0)) return null
            val favorites = json.optJSONArray("favoriteIds") ?: JSONArray()
            val order = json.optJSONArray("favoriteOrder") ?: JSONArray()
            val tileOrdersJson = json.optJSONObject("tileOrders") ?: JSONObject()
            val tileOrders = LinkedHashMap<String, List<String>>()
            val tileOrderKeys = tileOrdersJson.keys()
            while (tileOrderKeys.hasNext()) {
                val key = tileOrderKeys.next()
                val values = tileOrdersJson.optJSONArray(key) ?: continue
                tileOrders[key] = (0 until values.length())
                    .mapNotNull { values.optString(it).takeIf(String::isNotBlank) }
            }
            return HomePilotUserProfile(
                schemaVersion = version,
                revision = json.optLong("revision", 0L).coerceAtLeast(0L),
                updatedAt = json.optLong("updatedAt", 0L).coerceAtLeast(0L),
                favoriteIds = (0 until favorites.length())
                    .mapNotNull { favorites.optString(it).takeIf(String::isNotBlank) }.toSet(),
                favoriteOrder = (0 until order.length())
                    .mapNotNull { order.optString(it).takeIf(String::isNotBlank) },
                disconnectTimeoutMinutes = timeout,
                tileOrders = tileOrders
            )
        }
    }
}

/** Encode arbitrary ioBroker usernames safely as a state/object ID segment. */
internal fun homePilotProfileIdSegment(username: String): String {
    val normalized = username.trim()
    require(normalized.isNotBlank()) { "HomePilot-Benutzername darf nicht leer sein" }
    return normalized.map { char ->
        if (char.isLetterOrDigit() || char == '_' || char == '-') char else '_'
    }.joinToString("").take(80).ifBlank { "user" }
}
