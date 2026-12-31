package de.homepilot.app

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Zuhause-Meldung (seit 1.69.0): meldet ioBroker je Konto, ob dieses Handy im Heim-WLAN ist – auch unterwegs
 * über mobile Daten. Weg: Dienst `visu` des Adapters `iot` (dort ohne Whitelist-Eintrag erlaubt; `custom_visu` lehnt die Cloud mit 422 ab); er legt
 * `iot.0.app.geofence.<konto>` (true/false) selbst an und übernimmt den mitgeschickten Zeitstempel.
 * Die Dienst-Adresse samt Schlüssel holt [HomePilotPushService] zu Hause vom Adapter; sie bleibt auf dem Handy
 * (nicht im Backup) und gehört nie in Logs.
 */
internal object HomePilotPresence {
    const val IOT_ADAPTER = "iot.0"
    private const val PREFS = "homepilot_presence"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_ENDPOINT = "endpoint"
    private const val KEY_SENT = "sent"
    private const val KEY_SENT_AT = "sentAt"
    private const val KEY_USER = "user"
    private const val KEY_EVENTS = "events"
    private const val KEY_ATTEMPTS = "attempts"
    private const val KEY_ERROR = "error"
    /** Übertragungsweg der letzten Meldung und ob ihr Wert in ioBroker nachgelesen wurde. */
    private const val KEY_SENT_VIA = "sentVia"
    private const val KEY_VIA = "via"
    private const val KEY_VERIFIED = "verified"
    private const val VIA_JSON = "json"
    private const val VIA_GET = "get"
    private const val ALARM_REQUEST = 7320

    private val worker = Executors.newSingleThreadExecutor()
    private val http by lazy { OkHttpClient.Builder().callTimeout(8, TimeUnit.SECONDS).build() }
    private val timeFormat = DateTimeFormatter.ofPattern("dd.MM. HH:mm")

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun enabled(context: Context) = !BuildConfig.DEBUG && prefs(context).getBoolean(KEY_ENABLED, true)

    fun setEnabled(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean(KEY_ENABLED, value).apply()
        if (!value) worker.execute {
            prefs(context).edit().remove(KEY_EVENTS).remove(KEY_ATTEMPTS).remove(KEY_ERROR).apply()
            cancelAlarm(context)
        }
        HomePilotPushService.sync(context)
    }

    /** Kurzer Stand für die Einstellungen. */
    fun status(context: Context): String {
        val p = prefs(context)
        val waiting = !p.getString(KEY_EVENTS, null).isNullOrBlank()
        val last = if (p.contains(KEY_SENT)) (if (p.getBoolean(KEY_SENT, false)) "zu Hause" else "unterwegs") +
            " seit " + timeFormat.format(Instant.ofEpochMilli(p.getLong(KEY_SENT_AT, 0L)).atZone(ZoneId.systemDefault())) else null
        return when {
            !enabled(context) -> "Aus"
            p.getString(KEY_ENDPOINT, null) == null -> "Startet, sobald ioBroker zu Hause erreichbar ist"
            waiting && p.getString(KEY_ERROR, null) != null -> "Nicht angekommen (${p.getString(KEY_ERROR, null)}), neuer Versuch folgt"
            last != null -> (if (p.getBoolean(KEY_VERIFIED, false)) "Angekommen: " else "Gesendet: ") + last
            else -> "Noch nichts gemeldet"
        }
    }

    /** Zustand vom Hintergrunddienst; [now] = Uhrzeit des Wechsels. */
    fun record(context: Context, home: Boolean, now: Long = System.currentTimeMillis()) {
        if (!enabled(context)) return
        val app = context.applicationContext
        worker.execute {
            val before = load(app)
            val after = before.record(home, now)
            if (after != before) save(app, after)
            deliver(app)
        }
    }

    fun setEndpoint(context: Context, url: String) {
        if (!url.startsWith("https://service.iobroker.in/")) return
        val app = context.applicationContext
        worker.execute { prefs(app).edit().putString(KEY_ENDPOINT, url).commit(); deliver(app) }
    }

    /** Datenpunkt dieses Handys (so benannt vom IoT-Adapter) oder null ohne angemeldetes Konto. */
    fun stateId(context: Context): String? {
        TodoStore.init(context)
        val user = TodoStore.activeUser().takeIf { it.isNotBlank() }?.let(::homePilotProfileIdSegment) ?: return null
        return "$IOT_ADAPTER.app.geofence." + user.replace(Regex("[äöü]"), "_")
    }

    /**
     * Zu Hause nachgelesener Wert ([actual], null = Datenpunkt fehlt). Weicht er ab, wird noch einmal gesendet,
     * und zwar auf dem anderen Weg, falls der jetzige schon benutzt wurde. Die Antwort der Cloud reicht nicht:
     * Sie meldet auch dann Erfolg, wenn der Adapter die Daten nicht lesen konnte.
     */
    fun verify(context: Context, actual: Boolean?) {
        val app = context.applicationContext
        worker.execute {
            val p = prefs(app)
            val log = load(app)
            val sent = log.sent
            if (!enabled(app) || sent == null || log.events.isNotEmpty()) return@execute
            if (actual == sent) { p.edit().putBoolean(KEY_VERIFIED, true).commit(); return@execute }
            val via = if (p.getString(KEY_SENT_VIA, null) == VIA_JSON) VIA_GET else VIA_JSON
            p.edit().putString(KEY_VIA, via).putString(KEY_EVENTS, PresenceLog(null, listOf(PresenceEvent(sent, p.getLong(KEY_SENT_AT, System.currentTimeMillis())))).encodeEvents())
                .remove(KEY_SENT).remove(KEY_VERIFIED).commit()
            deliver(app)
        }
    }

    /**
     * Ist [network] wirklich das Heimnetz? Der Adressbereich allein reicht nicht (192.168.178.x hat fast jede
     * FRITZ!Box): ioBroker muss über genau dieses WLAN erreichbar sein, also nicht durch einen VPN-Tunnel.
     * Verbietet ein aktives VPN den direkten Weg, gilt der Adressbereich, sonst wäre man zu Hause mit VPN „weg“.
     * Nicht im Hauptthread aufrufen.
     */
    fun reachesIoBroker(network: android.net.Network, server: String): Boolean = try {
        val uri = java.net.URI(server)
        val port = if (uri.port > 0) uri.port else if (uri.scheme == "wss") 443 else 80
        network.socketFactory.createSocket().use { it.connect(java.net.InetSocketAddress(network.getByName(uri.host), port), 4_000) }
        true
    } catch (e: Exception) {
        generateSequence<Throwable>(e) { it.cause }.take(5).any { it.message.orEmpty().contains("EPERM") }
    }

    /** Ausstehendes senden (Alarm oder wieder Netz). */
    fun flush(context: Context, done: () -> Unit = {}) {
        val app = context.applicationContext
        worker.execute { try { deliver(app) } finally { done() } }
    }

    private fun load(context: Context): PresenceLog {
        val p = prefs(context)
        return PresenceLog(if (p.contains(KEY_SENT)) p.getBoolean(KEY_SENT, false) else null, PresenceLog.decodeEvents(p.getString(KEY_EVENTS, null)))
    }

    private fun save(context: Context, log: PresenceLog) { prefs(context).edit().putString(KEY_EVENTS, log.encodeEvents()).commit() }

    /** Läuft nur im [worker]. */
    private fun deliver(context: Context) {
        if (!enabled(context)) return
        val p = prefs(context)
        val endpoint = p.getString(KEY_ENDPOINT, null) ?: return
        TodoStore.init(context)
        val user = TodoStore.activeUser().takeIf { it.isNotBlank() }?.let(::homePilotProfileIdSegment) ?: return
        var log = load(context)
        // Anderes Konto auf diesem Handy: aktuellen Zustand unter dem neuen Namen melden.
        if (p.getString(KEY_USER, null) != user) {
            val current = log.current
            log = PresenceLog(null, if (current == null) emptyList() else listOf(log.events.lastOrNull() ?: PresenceEvent(current, System.currentTimeMillis())))
            p.edit().putString(KEY_USER, user).remove(KEY_SENT).remove(KEY_SENT_AT).putString(KEY_EVENTS, log.encodeEvents()).commit()
        }
        while (true) {
            val event = log.due(System.currentTimeMillis()) ?: break
            val attempt = p.getInt(KEY_ATTEMPTS, 0) + 1
            // Vor dem Senden: Schläft das Handy dabei ein, holt der Alarm die Meldung nach.
            setAlarm(context, System.currentTimeMillis() + PresenceLog.retryDelayMs(attempt))
            val via = p.getString(KEY_VIA, null) ?: VIA_JSON
            val error = send(endpoint, user, event, via)
            if (error != null) { p.edit().putInt(KEY_ATTEMPTS, attempt).putString(KEY_ERROR, error).commit(); return }
            log = log.delivered(event)
            p.edit().putBoolean(KEY_SENT, event.home).putLong(KEY_SENT_AT, event.at).putString(KEY_EVENTS, log.encodeEvents())
                .putString(KEY_SENT_VIA, via).putBoolean(KEY_VERIFIED, false).remove(KEY_ATTEMPTS).remove(KEY_ERROR).commit()
        }
        val next = log.events.firstOrNull()
        if (next == null) cancelAlarm(context) else setAlarm(context, next.at + PresenceLog.GRACE_MS)
    }

    /** null = angekommen, sonst kurzer Grund (ohne Adresse, sie enthält den Schlüssel). */
    private fun send(endpoint: String, user: String, event: PresenceEvent, via: String): String? {
        val state = JSONObject().put("val", event.home).put("ts", event.at)
        val body = JSONObject().put("presence", JSONObject().put(user, state)).toString()
        return try {
            // JSON-Inhaltstyp ist nötig: Formulardaten reicht die Cloud als Base64 weiter, das liest der Adapter nicht.
            val url = "$endpoint&service=visu"
            val request = if (via == VIA_GET) Request.Builder().url(url + "&data=" + java.net.URLEncoder.encode(body, "UTF-8")).build()
                else Request.Builder().url(url).post(body.toByteArray().toRequestBody("application/json".toMediaType())).build()
            http.newCall(request).execute().use { response ->
                val answer = response.body?.string().orEmpty()
                when {
                    !response.isSuccessful -> "HTTP ${response.code}" + reason(answer, endpoint)
                    answer.contains("error", ignoreCase = true) -> "vom IoT-Adapter abgelehnt"
                    else -> null
                }
            }
        } catch (_: Exception) { "kein Netz" }
    }

    /** Begründung der Cloud in Kurzform; Zugangsdaten aus der Adresse werden nie angezeigt. */
    private fun reason(answer: String, endpoint: String): String {
        val text = answer.replace(Regex("\\s+"), " ").trim().take(120)
        val url = android.net.Uri.parse(endpoint)
        val secret = listOfNotNull(url.getQueryParameter("key"), url.getQueryParameter("user")).any { it.isNotBlank() && text.contains(it, ignoreCase = true) }
        return if (text.isBlank() || secret) "" else ": $text"
    }

    private fun alarmIntent(context: Context) = PendingIntent.getBroadcast(context, ALARM_REQUEST,
        Intent(context, HomePilotPresenceReceiver::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    private fun setAlarm(context: Context, at: Long) {
        val alarms = context.getSystemService(AlarmManager::class.java) ?: return
        val intent = alarmIntent(context)
        try {
            if (Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms()) alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent)
            else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent)
        } catch (_: SecurityException) { alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent) }
    }

    private fun cancelAlarm(context: Context) { context.getSystemService(AlarmManager::class.java)?.cancel(alarmIntent(context)) }
}

/** Weckt nach der Wartezeit bzw. für einen neuen Versuch; Android hält das Handy bis `finish()` wach. */
class HomePilotPresenceReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        HomePilotPresence.flush(context) { pending.finish() }
    }
}
