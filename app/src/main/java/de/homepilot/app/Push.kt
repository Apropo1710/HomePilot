package de.homepilot.app

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

// ---------------------------------------------------------------------------------------------
// Push-Nachrichten (seit 1.43.0): Einstellungen je Handy, gemeinsame Icons und der
// Hintergrunddienst für Wassermelder und Haushaltsgeräte (ioBroker-Adapter device-reminder).
// ---------------------------------------------------------------------------------------------

internal enum class PushType(val key: String, val label: String, val channelId: String) {
    TODO("pushTodo", "ToDo-Erinnerungen", "homepilot_todo"),
    WATER("pushWater", "Wassermelder", "homepilot_water_alarm"),
    APPLIANCE("pushAppliance", "Waschmaschine & Co.", "homepilot_appliance")
}

/** Zustand des Hintergrunddienstes für die Einstellungen (nur im App-Prozess gültig). */
internal enum class PushServiceState(val label: String) {
    NOT_NEEDED("Nicht nötig"),
    STOPPED("Läuft nicht"),
    NO_WIFI("Läuft, nicht im Heimnetz"),
    CONNECTING("Läuft, verbindet …"),
    CONNECTED("Läuft, verbunden")
}

internal object PushSettings {
    private const val PREFS = "homepilot"
    private const val KEY_MASTER = "pushEnabled"
    private const val KEY_APPLIANCE_AT_HOME = "pushApplianceAtHome"
    private const val KEY_DEVICES = "pushApplianceDevices"
    private const val KEY_MUTED = "pushApplianceMuted"

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun master(context: Context) = prefs(context).getBoolean(KEY_MASTER, true)
    fun setMaster(context: Context, value: Boolean) { prefs(context).edit().putBoolean(KEY_MASTER, value).apply(); HomePilotPushService.sync(context) }

    fun typeOn(context: Context, type: PushType) = prefs(context).getBoolean(type.key, true)
    fun setType(context: Context, type: PushType, value: Boolean) { prefs(context).edit().putBoolean(type.key, value).apply(); HomePilotPushService.sync(context) }

    /** Darf diese Art Nachricht auf diesem Handy erscheinen? */
    fun allowed(context: Context, type: PushType) = master(context) && typeOn(context, type)

    fun applianceAtHome(context: Context) = prefs(context).getBoolean(KEY_APPLIANCE_AT_HOME, false)
    fun setApplianceAtHome(context: Context, value: Boolean) = prefs(context).edit().putBoolean(KEY_APPLIANCE_AT_HOME, value).apply()

    /** Vom Hintergrunddienst gefundene Geräte im device-reminder-Adapter. */
    fun applianceDevices(context: Context): List<String> =
        prefs(context).getString(KEY_DEVICES, null)?.split("|")?.filter { it.isNotBlank() }.orEmpty()
    fun setApplianceDevices(context: Context, names: List<String>) = prefs(context).edit().putString(KEY_DEVICES, names.joinToString("|")).apply()

    fun deviceOn(context: Context, name: String) = name !in muted(context)
    fun setDeviceOn(context: Context, name: String, value: Boolean) {
        val next = muted(context).toMutableSet().apply { if (value) remove(name) else add(name) }
        prefs(context).edit().putStringSet(KEY_MUTED, next).apply()
    }
    private fun muted(context: Context): Set<String> = prefs(context).getStringSet(KEY_MUTED, emptySet()) ?: emptySet()

    /** Hintergrunddienst nur, wenn etwas ihn braucht (Wassermelder oder Haushaltsgeräte). */
    fun needsService(context: Context) = master(context) && (typeOn(context, PushType.WATER) || typeOn(context, PushType.APPLIANCE))
}

/** Einheitliches Aussehen: weißes HomePilot-Haus in der Statusleiste, farbiges Logo mit Symbol in der Nachricht. */
internal object HomePilotNotify {
    enum class Badge(val drawable: Int) {
        BELL(R.drawable.ic_badge_bell),
        WATER(R.drawable.ic_badge_water),
        LAUNDRY(R.drawable.ic_badge_laundry)
    }

    val SMALL_ICON = R.drawable.ic_stat_homepilot
    val CHANNEL_WATER = PushType.WATER.channelId
    val CHANNEL_APPLIANCE = PushType.APPLIANCE.channelId
    const val CHANNEL_BACKGROUND = "homepilot_background"
    private const val BLUE = 0xFF1769AA.toInt()
    private val cache = mutableMapOf<Badge, Bitmap>()

    fun largeIcon(context: Context, badge: Badge): Bitmap = cache.getOrPut(badge) {
        val size = 192
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = BLUE }
        canvas.drawRoundRect(RectF(0f, 0f, size.toFloat(), size.toFloat()), 44f, 44f, paint)
        context.getDrawable(R.drawable.ic_launcher_foreground)?.apply { setBounds(0, 0, size, size); draw(canvas) }
        // Kleines Symbol unten rechts: weißer Kreis mit blauem Zeichen.
        val r = 40f
        val cx = size - r - 4f
        val cy = size - r - 4f
        paint.color = 0xFFFFFFFF.toInt()
        canvas.drawCircle(cx, cy, r, paint)
        context.getDrawable(badge.drawable)?.mutate()?.apply {
            setTint(BLUE)
            val inner = (r * 0.68f).toInt()
            setBounds((cx - inner).toInt(), (cy - inner).toInt(), (cx + inner).toInt(), (cy + inner).toInt())
            draw(canvas)
        }
        bitmap
    }

    fun ensureChannels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_WATER) == null) manager.createNotificationChannel(
            NotificationChannel(CHANNEL_WATER, "HomePilot Wasseralarm", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Sofortige Warnung bei erkanntem Wasser"; enableVibration(true)
            })
        if (manager.getNotificationChannel(CHANNEL_APPLIANCE) == null) manager.createNotificationChannel(
            NotificationChannel(CHANNEL_APPLIANCE, "HomePilot Waschmaschine & Co.", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Meldung, wenn ein Haushaltsgerät fertig ist"
            })
        if (manager.getNotificationChannel(CHANNEL_BACKGROUND) == null) manager.createNotificationChannel(
            NotificationChannel(CHANNEL_BACKGROUND, "HomePilot im Hintergrund", NotificationManager.IMPORTANCE_MIN).apply {
                description = "Dauerhafte Anzeige, solange HomePilot auf Wassermelder und Geräte achtet"; setShowBadge(false)
            })
    }

    fun openApp(context: Context, request: Int): PendingIntent = PendingIntent.getActivity(
        context, request,
        Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )
}

private const val WATER_NOTIFICATION_ID = 7302
private const val APPLIANCE_NOTIFICATION_ID = 7310
private const val BACKGROUND_NOTIFICATION_ID = 7311
internal const val FLOOD_STATE_ID = "shelly.0.SHWT-1#AC5FD3#1.sensor.flood"

/** Wasseralarm – aus der App und aus dem Hintergrunddienst; gleiche ID, daher nie doppelt. */
internal fun postWaterAlarmNotification(context: Context) {
    if (!PushSettings.allowed(context, PushType.WATER)) return
    if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
    HomePilotNotify.ensureChannels(context)
    val manager = context.getSystemService(NotificationManager::class.java) ?: return
    manager.notify(WATER_NOTIFICATION_ID, Notification.Builder(context, HomePilotNotify.CHANNEL_WATER)
        .setSmallIcon(HomePilotNotify.SMALL_ICON)
        .setLargeIcon(HomePilotNotify.largeIcon(context, HomePilotNotify.Badge.WATER))
        .setColor(0xFFD62828.toInt())
        .setContentTitle("Wasseralarm!")
        .setContentText("Der Wassermelder Küche hat Wasser erkannt.")
        .setStyle(Notification.BigTextStyle().bigText("Der Shelly Flood in der Küche meldet Wasser. Bitte sofort prüfen."))
        .setCategory(Notification.CATEGORY_ALARM)
        .setContentIntent(HomePilotNotify.openApp(context, 7302))
        .setOnlyAlertOnce(true)
        .setAutoCancel(true)
        .build())
}

/**
 * Hintergrunddienst: hält nur im WLAN eine eigene Verbindung zu ioBroker (Adresse wie in der App)
 * und hört auf Wassermelder und `device-reminder.0.<Gerät>.last operations`. Keine zusätzlichen
 * Abfragen an Geräte – nur Meldungen von ioBroker. „Zu Hause“ = WLAN aktiv und ioBroker erreichbar.
 *
 * Haushaltsgeräte: Jedes Laufende aus „last operations“ (Feld `end`) wird je Handy und Gerät
 * höchstens einmal gemeldet. Endet ein Lauf, während das Handy zu Hause verbunden ist, gibt es
 * die Nachricht sofort, wenn „Auch zu Hause“ an ist, sonst gilt er still als erledigt. Endete er,
 * während das Handy weg war, kommt beim Heimkommen genau eine Nachricht für alle Geräte zusammen.
 */
class HomePilotPushService : Service() {
    companion object {
        private const val APPLIANCE_PREFIX = "device-reminder.0."
        private const val APPLIANCE_SUFFIX = ".last operations"
        private const val KEY_HANDLED = "pushApplianceHandled"
        /** Geräte der gerade angezeigten Geräte-Nachricht (seit 1.52.0, zum Zusammenführen). */
        private const val KEY_SHOWN = "pushApplianceShown"
        private const val KEY_WATER_ACTIVE = "pushWaterNotifiedActive"
        private val endFormat = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm:ss")
        @Volatile private var running = false
        @Volatile private var wifi = false
        @Volatile private var connected = false

        internal fun state(context: Context): PushServiceState = when {
            !PushSettings.needsService(context) -> PushServiceState.NOT_NEEDED
            !running -> PushServiceState.STOPPED
            !wifi -> PushServiceState.NO_WIFI
            !connected -> PushServiceState.CONNECTING
            else -> PushServiceState.CONNECTED
        }

        fun sync(context: Context) {
            val intent = Intent(context, HomePilotPushService::class.java)
            if (PushSettings.needsService(context)) {
                try { context.startForegroundService(intent) } catch (_: Exception) { }
            } else context.stopService(intent)
        }

        internal fun lastEnd(raw: String?): Long? {
            val array = runCatching { JSONArray(raw ?: return null) }.getOrNull() ?: return null
            return (0 until array.length()).mapNotNull { i ->
                val end = array.optJSONObject(i)?.optString("end")?.trim().orEmpty()
                runCatching { LocalDateTime.parse(end, endFormat).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli() }.getOrNull()
            }.maxOrNull()
        }
    }

    private val main = Handler(Looper.getMainLooper())
    private var socket: IoBrokerSocket? = null
    private var ready = false
    private var onWifi = false
    private var connectivity: ConnectivityManager? = null
    private val prefs by lazy { getSharedPreferences("homepilot", Context.MODE_PRIVATE) }

    private var wifiTransport = false
    private var inHomeNet = false

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
            main.post {
                wifiTransport = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) && !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
                setWifi(wifiTransport && inHomeNet)
            }
        }
        override fun onLinkPropertiesChanged(network: Network, link: LinkProperties) {
            main.post { inHomeNet = isHomeNet(link); setWifi(wifiTransport && inHomeNet) }
        }
        override fun onLost(network: Network) { main.post { wifiTransport = false; inHomeNet = false; setWifi(false) } }
    }

    /**
     * Seit 1.44.2: Nur im Heimnetz verbinden (Akku). Ist die ioBroker-Adresse eine IPv4-Adresse,
     * muss das Handy im selben Netz sein (z. B. 192.168.178.x); bei einem Hostnamen wird es versucht.
     */
    private fun isHomeNet(link: LinkProperties): Boolean {
        val host = runCatching { java.net.URI(serverUrl() ?: return false).host }.getOrNull() ?: return false
        val target = host.split(".").mapNotNull { it.toIntOrNull() }.takeIf { it.size == 4 && it.all { b -> b in 0..255 } } ?: return true
        val targetBits = target.fold(0L) { acc, b -> (acc shl 8) or b.toLong() }
        return link.linkAddresses.any { address ->
            val bytes = (address.address as? java.net.Inet4Address)?.address ?: return@any false
            val own = bytes.fold(0L) { acc, b -> (acc shl 8) or (b.toLong() and 0xFF) }
            val prefix = address.prefixLength.coerceIn(8, 32)
            val mask = (0xFFFFFFFFL shl (32 - prefix)) and 0xFFFFFFFFL
            (own and mask) == (targetBits and mask)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        HomePilotNotify.ensureChannels(this)
        val notification = Notification.Builder(this, HomePilotNotify.CHANNEL_BACKGROUND)
            .setSmallIcon(HomePilotNotify.SMALL_ICON)
            .setContentTitle("HomePilot achtet auf Meldungen")
            .setContentText("Wassermelder und Haushaltsgeräte, solange du im WLAN zu Hause bist.")
            .setContentIntent(HomePilotNotify.openApp(this, 7311))
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 34) startForeground(BACKGROUND_NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(BACKGROUND_NOTIFICATION_ID, notification)
        running = true
        connectivity = getSystemService(ConnectivityManager::class.java)
        // Seit 1.45.0 nur das echte WLAN beobachten: NetworkRequest schließt VPN-Netze standardmäßig aus
        // (NOT_VPN). So zählt WireGuard mit 192.168.178.x im fremden WLAN nicht als „zu Hause“.
        val wifiRequest = android.net.NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .build()
        runCatching { connectivity?.registerNetworkCallback(wifiRequest, networkCallback) }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!PushSettings.needsService(this)) { stopSelf(); return START_NOT_STICKY }
        return START_STICKY
    }

    override fun onDestroy() {
        runCatching { connectivity?.unregisterNetworkCallback(networkCallback) }
        closeSocket()
        running = false
        wifi = false
        super.onDestroy()
    }

    private fun setWifi(value: Boolean) {
        if (value == onWifi) return
        onWifi = value
        wifi = value
        if (value) openSocket() else closeSocket()
    }

    private fun serverUrl(): String? =
        (prefs.getString("server", null) ?: "ws://192.168.178.54:8084").trim().trimEnd('/')
            .takeIf { it.startsWith("ws://") || it.startsWith("wss://") }

    private fun openSocket() {
        if (socket != null) return
        val url = serverUrl() ?: return
        val client = IoBrokerSocket(url, "name=homepilot.android.push", maxReconnectDelayMs = 120_000L, pingIntervalMs = 60_000L)
        socket = client
        client.on("connect") {
            client.emit("authenticate", IoBrokerAck { args ->
                if (args.firstOrNull() as? Boolean == true) main.post { if (socket === client) onReady(client) }
            })
        }
        client.on("disconnect") { main.post { if (socket === client) { ready = false; connected = false } } }
        client.on("stateChange") { args ->
            val id = args.getOrNull(0)?.toString() ?: return@on
            val state = args.getOrNull(1) as? JSONObject
            main.post { if (socket === client && ready) onState(id, state, live = true) }
        }
        client.connect()
    }

    private fun closeSocket() {
        ready = false
        connected = false
        socket?.off()
        socket?.disconnect()
        socket = null
    }

    /** Verbunden zu Hause: Geräte suchen, Zustände lesen (= Heimkommen), dann live mithören. */
    private fun onReady(client: IoBrokerSocket) {
        ready = true
        connected = true
        client.emit("subscribe", FLOOD_STATE_ID)
        client.emit("subscribe", "$APPLIANCE_PREFIX*")
        client.emit("getState", FLOOD_STATE_ID, IoBrokerAck { args ->
            val state = args.getOrNull(1) as? JSONObject
            main.post { if (socket === client) onState(FLOOD_STATE_ID, state, live = false) }
        })
        client.emit("getObjectView", "system", "state",
            JSONObject().put("startkey", APPLIANCE_PREFIX).put("endkey", APPLIANCE_PREFIX + "\u9999"),
            IoBrokerAck { args ->
                val rows = (args.getOrNull(1) as? JSONObject)?.optJSONArray("rows") ?: return@IoBrokerAck
                val ids = (0 until rows.length()).mapNotNull { rows.optJSONObject(it)?.optString("id") }
                    .filter { it.endsWith(APPLIANCE_SUFFIX) }
                main.post {
                    if (socket !== client) return@post
                    PushSettings.setApplianceDevices(this, ids.map { deviceName(it) }.sorted())
                    readAppliances(client, ids)
                }
            })
    }

    private fun deviceName(id: String) = id.removePrefix(APPLIANCE_PREFIX).removeSuffix(APPLIANCE_SUFFIX)

    /** Liest alle Geräte auf einmal und meldet beim Heimkommen höchstens eine Nachricht. */
    private fun readAppliances(client: IoBrokerSocket, ids: List<String>) {
        if (ids.isEmpty()) return
        val ends = mutableMapOf<String, Long>()
        var pending = ids.size
        ids.forEach { id ->
            client.emit("getState", id, IoBrokerAck { args ->
                val end = lastEnd((args.getOrNull(1) as? JSONObject)?.opt("val")?.toString())
                main.post {
                    if (end != null) ends[deviceName(id)] = end
                    pending -= 1
                    if (pending == 0 && socket === client) handleEnds(ends, arrival = true)
                }
            })
        }
    }

    private fun onState(id: String, state: JSONObject?, live: Boolean) {
        if (id == FLOOD_STATE_ID) {
            val alarm = when (val v = state?.opt("val")) { is Boolean -> v; is String -> v.toBooleanStrictOrNull() ?: false; else -> false }
            val notified = prefs.getBoolean(KEY_WATER_ACTIVE, false)
            if (alarm && !notified) { postWaterAlarmNotification(this); prefs.edit().putBoolean(KEY_WATER_ACTIVE, true).apply() }
            if (!alarm && notified) prefs.edit().putBoolean(KEY_WATER_ACTIVE, false).apply()
            return
        }
        if (live && id.startsWith(APPLIANCE_PREFIX) && id.endsWith(APPLIANCE_SUFFIX)) {
            val end = lastEnd(state?.opt("val")?.toString()) ?: return
            handleEnds(mapOf(deviceName(id) to end), arrival = false)
        }
    }

    private fun handled(): JSONObject = runCatching { JSONObject(prefs.getString(KEY_HANDLED, null) ?: "{}") }.getOrDefault(JSONObject())

    /**
     * [arrival] = Stand nach dem Verbinden (Läufe endeten, während das Handy weg war);
     * sonst live zu Hause beendet. Beim allerersten Mal gelten vorhandene Läufe als erledigt.
     */
    private fun handleEnds(ends: Map<String, Long>, arrival: Boolean) {
        val handled = handled()
        val fresh = ends.filter { (name, end) -> handled.has(name) && end > handled.optLong(name) }
        ends.forEach { (name, end) -> if (!handled.has(name) || end > handled.optLong(name)) handled.put(name, end) }
        prefs.edit().putString(KEY_HANDLED, handled.toString()).apply()
        val wanted = fresh.filterKeys { PushSettings.deviceOn(this, it) }
        if (wanted.isEmpty() || !PushSettings.allowed(this, PushType.APPLIANCE)) return
        if (!arrival && !PushSettings.applianceAtHome(this)) return
        postApplianceNotification(wanted, arrival)
    }

    private fun postApplianceNotification(newDone: Map<String, Long>, arrival: Boolean) {
        if (Build.VERSION.SDK_INT >= 33 && this.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val manager = getSystemService(NotificationManager::class.java) ?: return
        // Seit 1.52.0: Steht die letzte Geräte-Nachricht noch da (nicht weggewischt/geöffnet), ihre Geräte übernehmen,
        // statt sie zu ersetzen – sonst verschwindet z. B. die Waschmaschine, wenn kurz danach der Drucker fertig wird.
        val stillShown = runCatching { manager.activeNotifications.any { it.id == APPLIANCE_NOTIFICATION_ID } }.getOrDefault(false)
        val previous = if (stillShown) runCatching { JSONObject(prefs.getString(KEY_SHOWN, null) ?: "{}") }.getOrDefault(JSONObject()) else JSONObject()
        val done = previous.keys().asSequence().associateWith { previous.optLong(it) }.toMutableMap()
        newDone.forEach { (name, end) -> done[name] = maxOf(end, done[name] ?: 0L) }
        prefs.edit().putString(KEY_SHOWN, JSONObject(done as Map<*, *>).toString()).apply()
        val names = done.keys.sorted()
        val title = when (names.size) {
            1 -> "${names[0]} ist fertig"
            else -> names.dropLast(1).joinToString(", ") + " und " + names.last() + " sind fertig"
        }
        val time = DateTimeFormatter.ofPattern("HH:mm").format(java.time.Instant.ofEpochMilli(done.values.max()).atZone(ZoneId.systemDefault()))
        val hhmm = DateTimeFormatter.ofPattern("HH:mm")
        val text = when {
            names.size > 1 -> names.joinToString(", ") { "$it ${hhmm.format(java.time.Instant.ofEpochMilli(done.getValue(it)).atZone(ZoneId.systemDefault()))}" } +
                if (arrival) " – fertig geworden, während du weg warst." else "."
            arrival -> "Fertig geworden, während du weg warst (zuletzt $time)."
            else -> "Seit $time."
        }
        manager.notify(APPLIANCE_NOTIFICATION_ID, Notification.Builder(this, HomePilotNotify.CHANNEL_APPLIANCE)
            .setSmallIcon(HomePilotNotify.SMALL_ICON)
            .setLargeIcon(HomePilotNotify.largeIcon(this, HomePilotNotify.Badge.LAUNDRY))
            .setColor(0xFF1769AA.toInt())
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(HomePilotNotify.openApp(this, 7310))
            .setAutoCancel(true)
            .build())
    }
}
