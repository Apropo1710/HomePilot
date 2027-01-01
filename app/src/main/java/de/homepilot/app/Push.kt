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

internal enum class PushType(val key: String, val label: String, val channelId: String, val defaultOn: Boolean = true) {
    TODO("pushTodo", "ToDo-Erinnerungen", "homepilot_todo"),
    WATER("pushWater", "Wassermelder", "homepilot_water_alarm"),
    APPLIANCE("pushAppliance", "Waschmaschine & Co.", "homepilot_appliance"),
    /** Seit 1.62.0: Vorfilter reinigen oder HEPA-Filter wechseln (Adapter philips-air). */
    FILTER("pushFilter", "Luftreiniger-Filter", "homepilot_filter"),
    /** Seit 1.55.0: Hausakku voll, PV-Überschuss, Sonnenprognose am Morgen (SENEC). Standard aus. */
    ENERGY("pushEnergy", "Hausakku & Sonne", "homepilot_energy", defaultOn = false)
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

    fun master(context: Context) = !BuildConfig.DEBUG && prefs(context).getBoolean(KEY_MASTER, true)
    fun setMaster(context: Context, value: Boolean) { prefs(context).edit().putBoolean(KEY_MASTER, value).apply(); HomePilotPushService.sync(context) }

    /**
     * „Luftreiniger-Filter“ ist nur dann von selbst an, wenn der Hintergrunddienst ohnehin läuft: Wer
     * Wassermelder und Geräte abgeschaltet hat, soll durch das Update keinen neuen Dienst bekommen (Akku).
     */
    fun typeOn(context: Context, type: PushType): Boolean = prefs(context).getBoolean(type.key,
        if (type == PushType.FILTER) typeOn(context, PushType.WATER) || typeOn(context, PushType.APPLIANCE) else type.defaultOn)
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

    // --- Hausakku & Sonne (seit 1.55.0): Unterschalter je Handy ---
    fun energyFull(context: Context) = prefs(context).getBoolean("pushEnergyFull", true)
    fun setEnergyFull(context: Context, value: Boolean) = prefs(context).edit().putBoolean("pushEnergyFull", value).apply()
    fun energySurplus(context: Context) = prefs(context).getBoolean("pushEnergySurplus", true)
    fun setEnergySurplus(context: Context, value: Boolean) = prefs(context).edit().putBoolean("pushEnergySurplus", value).apply()
    fun energyMorning(context: Context) = prefs(context).getBoolean("pushEnergyMorning", false)
    fun setEnergyMorning(context: Context, value: Boolean) = prefs(context).edit().putBoolean("pushEnergyMorning", value).apply()

    /** Schwelle und Mindestdauer für den Überschuss stellen Admins für alle Handys ein (gemeinsame Einrichtung). */
    const val DEFAULT_SURPLUS_WATTS = 1500
    const val DEFAULT_SURPLUS_MINUTES = 15
    val SURPLUS_MINUTE_CHOICES = listOf(5, 10, 15, 20, 30, 45, 60)
    fun surplusWatts(context: Context) = prefs(context).getInt("surplusMinWatts", DEFAULT_SURPLUS_WATTS)
    fun surplusMinutes(context: Context) = prefs(context).getInt("surplusMinMinutes", DEFAULT_SURPLUS_MINUTES)

    /** Hintergrunddienst nur, wenn etwas ihn braucht (Zuhause-Meldung, Wassermelder, Haushaltsgeräte, Luftreiniger-Filter oder Hausakku & Sonne). */
    fun needsService(context: Context) = HomePilotPresence.enabled(context) || master(context) &&
        (typeOn(context, PushType.WATER) || typeOn(context, PushType.APPLIANCE) || typeOn(context, PushType.FILTER) || typeOn(context, PushType.ENERGY))
}

/** Einheitliches Aussehen: weißes HomePilot-Haus in der Statusleiste, farbiges Logo mit Symbol in der Nachricht. */
internal object HomePilotNotify {
    enum class Badge(val drawable: Int) {
        BELL(R.drawable.ic_badge_bell),
        WATER(R.drawable.ic_badge_water),
        LAUNDRY(R.drawable.ic_badge_laundry),
        SUN(R.drawable.ic_badge_sun),
        AIR(R.drawable.ic_badge_air)
    }

    val SMALL_ICON = R.drawable.ic_stat_homepilot
    val CHANNEL_WATER = PushType.WATER.channelId
    val CHANNEL_APPLIANCE = PushType.APPLIANCE.channelId
    val CHANNEL_ENERGY = PushType.ENERGY.channelId
    val CHANNEL_FILTER = PushType.FILTER.channelId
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
        if (manager.getNotificationChannel(CHANNEL_ENERGY) == null) manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ENERGY, "HomePilot Hausakku & Sonne", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Hausakku voll, Strom-Überschuss und Sonnenprognose"
            })
        if (manager.getNotificationChannel(CHANNEL_FILTER) == null) manager.createNotificationChannel(
            NotificationChannel(CHANNEL_FILTER, "HomePilot Luftreiniger-Filter", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Meldung, wenn ein Filter gereinigt oder gewechselt werden muss"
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
private const val ENERGY_FULL_NOTIFICATION_ID = 7313
private const val ENERGY_SURPLUS_NOTIFICATION_ID = 7314
private const val ENERGY_MORNING_NOTIFICATION_ID = 7315
private const val FILTER_PRE_NOTIFICATION_ID = 7316
private const val FILTER_HEPA_NOTIFICATION_ID = 7317
private const val SENEC_SOC_ID = "senec.0.ENERGY.GUI_BAT_DATA_FUEL_CHARGE"
private const val SENEC_GRID_ID = "senec.0.ENERGY.GUI_GRID_POW"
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
        private const val KEY_FILTER_NOTIFIED = "pushFilterNotified:"
        private const val ENERGY_INTERVAL_MS = 5 * 60_000L
        private const val SURPLUS_PAUSE_MS = 30 * 60_000L
        private const val KEY_ENERGY_LAST = "pushEnergyLastSample"
        private const val KEY_FULL_NOTIFIED = "pushEnergyFullNotified"
        private const val KEY_SURPLUS_SINCE = "pushSurplusSince"
        private const val KEY_SURPLUS_BELOW = "pushSurplusBelowSince"
        private const val KEY_SURPLUS_NOTIFIED = "pushSurplusNotified"
        private const val KEY_MORNING_DATE = "pushSunMorningDate"
        private const val KEY_GEO_CITY = "pushWeatherGeoCity"
        private const val KEY_GEO_LAT = "pushWeatherLat"
        private const val KEY_GEO_LON = "pushWeatherLon"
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

    /**
     * WLAN-Netze mit „ist Heimnetz“ (null = Adresse noch unbekannt). Je Netz geführt (seit 1.69.0), weil Android beim
     * Wechsel des Zugangspunkts das alte Netz erst nach dem neuen abmelden kann.
     */
    private val wifiNets = HashMap<Network, Boolean>()

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        // Dass es echtes WLAN ohne VPN ist, stellt schon der NetworkRequest in onCreate sicher.
        override fun onLinkPropertiesChanged(network: Network, link: LinkProperties) {
            main.post { if (running) { wifiNets[network] = isHomeNet(link); setWifi(wifiNets.containsValue(true)) } }
        }
        override fun onLost(network: Network) { main.post { if (running) { wifiNets.remove(network); setWifi(wifiNets.containsValue(true)) } } }
    }

    /** Wieder Netz (z. B. mobile Daten): ausstehende Zuhause-Meldungen nachholen. */
    private val defaultNetworkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) { HomePilotPresence.flush(this@HomePilotPushService) }
    }

    /** Nach dem Start den Zustand festhalten: Ohne WLAN meldet sich [networkCallback] gar nicht. */
    private val presenceCheck = Runnable {
        if (!onWifi) HomePilotPresence.record(this, false)
        else if (homeConfirmed) HomePilotPresence.record(this, true, wifiSince)
    }

    // Seit 1.69.3: „zu Hause“ erst, wenn ioBroker über dieses WLAN erreichbar war; danach gilt es bis zum WLAN-Verlust.
    private var homeConfirmed = false
    private var wifiSince = 0L
    private var probeAttempt = 0
    private val homeProbe = Runnable { probeHome() }

    private fun probeHome() {
        if (!onWifi || homeConfirmed || !HomePilotPresence.enabled(this)) return
        val network = wifiNets.entries.firstOrNull { it.value }?.key ?: return
        val server = serverUrl() ?: return
        val since = wifiSince
        Thread {
            val reached = HomePilotPresence.reachesIoBroker(network, server)
            main.post {
                if (!running || !onWifi || homeConfirmed || since != wifiSince) return@post
                if (reached) { homeConfirmed = true; HomePilotPresence.record(this, true, since) }
                else {
                    probeAttempt += 1
                    main.removeCallbacks(homeProbe)
                    main.postDelayed(homeProbe, when (probeAttempt) { 1 -> 3_000L; 2 -> 10_000L; 3 -> 30_000L; 4 -> 60_000L; else -> 5 * 60_000L })
                }
            }
        }.start()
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
        IoBrokerLogin.init(this)
        HomePilotNotify.ensureChannels(this)
        val notification = Notification.Builder(this, HomePilotNotify.CHANNEL_BACKGROUND)
            .setSmallIcon(HomePilotNotify.SMALL_ICON)
            .setContentTitle("HomePilot achtet auf Meldungen")
            .setContentText(if (HomePilotPresence.enabled(this)) "Meldet ioBroker auch, ob dieses Handy zu Hause ist." else "Push-Nachrichten, solange du im WLAN zu Hause bist.")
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
        runCatching { connectivity?.registerDefaultNetworkCallback(defaultNetworkCallback) }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!PushSettings.needsService(this)) { stopSelf(); return START_NOT_STICKY }
        main.removeCallbacks(presenceCheck)
        main.postDelayed(presenceCheck, 20_000)
        if (onWifi && !homeConfirmed) { main.removeCallbacks(homeProbe); main.post(homeProbe) }
        if (ready) socket?.let { requestPresenceEndpoint(it) }
        // Schalter „Hausakku & Sonne“ geändert, während der Dienst schon verbunden ist.
        if (ready) { main.removeCallbacks(energyCheck); main.postDelayed(energyCheck, 3_000) }
        return START_STICKY
    }

    override fun onDestroy() {
        runCatching { connectivity?.unregisterNetworkCallback(networkCallback) }
        runCatching { connectivity?.unregisterNetworkCallback(defaultNetworkCallback) }
        main.removeCallbacks(presenceCheck)
        main.removeCallbacks(homeProbe)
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
        main.removeCallbacks(homeProbe)
        homeConfirmed = false
        if (value) { wifiSince = System.currentTimeMillis(); probeAttempt = 0; probeHome() }
        else HomePilotPresence.record(this, false)
    }

    /** Nach dem Verbinden nachlesen, ob die Zuhause-Meldung in ioBroker steht; bis zu [tries]-mal, je mit neuem Versuch. */
    private fun verifyPresence(client: IoBrokerSocket, tries: Int) {
        if (socket !== client || !ready || tries <= 0 || !HomePilotPresence.enabled(this)) return
        val id = HomePilotPresence.stateId(this) ?: return
        client.emit("getState", id, IoBrokerAck { args ->
            // Nur eine echte Antwort zählt, kein Zeitlimit oder Verbindungsabbruch.
            if (args.isEmpty() || args[0] != null) return@IoBrokerAck
            val actual = (args.getOrNull(1) as? JSONObject)?.opt("val") as? Boolean
            HomePilotPresence.verify(this, actual)
            if (actual != true) main.postDelayed({ verifyPresence(client, tries - 1) }, 20_000)
            else Unit
        })
    }

    /** Dienst-Adresse für die Zuhause-Meldung; ohne Dienstnamen gefragt, sonst warnt der Adapter jedes Mal im Log. */
    private fun requestPresenceEndpoint(client: IoBrokerSocket) {
        if (!HomePilotPresence.enabled(this)) return
        client.emit("sendTo", HomePilotPresence.IOT_ADAPTER, "getServiceEndpoint", JSONObject(), IoBrokerAck { args ->
            val url = (args.firstOrNull { it is JSONObject } as? JSONObject)?.optString("url").orEmpty()
            if (url.isNotBlank()) HomePilotPresence.setEndpoint(this, url)
        })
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
        main.removeCallbacks(energyCheck)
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
        main.removeCallbacks(energyCheck)
        main.postDelayed(energyCheck, 5_000)
        requestPresenceEndpoint(client)
        main.postDelayed({ verifyPresence(client, 3) }, 15_000)
        client.emit("subscribe", FLOOD_STATE_ID)
        client.emit("subscribe", "$APPLIANCE_PREFIX*")
        // Filterstunden des Luftreinigers ändern sich höchstens stündlich; der Adapter meldet sie selbst.
        listOf(AirIds.PRE_LEFT, AirIds.HEPA_LEFT).forEach { id ->
            client.emit("subscribe", id)
            client.emit("getState", id, IoBrokerAck { args ->
                val state = args.getOrNull(1) as? JSONObject
                main.post { if (socket === client) onState(id, state, live = false) }
            })
        }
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
        if (id == AirIds.PRE_LEFT || id == AirIds.HEPA_LEFT) {
            val left = when (val v = state?.opt("val")) { is Number -> v.toDouble(); is String -> v.toDoubleOrNull(); else -> null }
            if (left != null) handleFilter(id, left)
            return
        }
        if (live && id.startsWith(APPLIANCE_PREFIX) && id.endsWith(APPLIANCE_SUFFIX)) {
            val end = lastEnd(state?.opt("val")?.toString()) ?: return
            handleEnds(mapOf(deviceName(id) to end), arrival = false)
        }
    }

    // -----------------------------------------------------------------------------------------
    // Hausakku & Sonne (seit 1.55.0). Keine Live-Abos der schnell wechselnden SENEC-Werte (Akku):
    // alle 5 Minuten zwei Werte aus ioBroker lesen. Der Speicher selbst wird nie abgefragt.
    // -----------------------------------------------------------------------------------------
    private val energyCheck: Runnable = object : Runnable {
        override fun run() {
            val client = socket
            if (client == null || !ready || !PushSettings.allowed(this@HomePilotPushService, PushType.ENERGY)) return
            readNumber(client, SENEC_SOC_ID) { soc ->
                readNumber(client, SENEC_GRID_ID) { grid -> if (socket === client) onEnergySample(soc, grid) }
            }
            main.postDelayed(this, ENERGY_INTERVAL_MS)
        }
    }

    private fun readNumber(client: IoBrokerSocket, id: String, callback: (Double?) -> Unit) {
        client.emit("getState", id, IoBrokerAck { args ->
            val value = when (val raw = (args.getOrNull(1) as? JSONObject)?.opt("val")) {
                is Number -> raw.toDouble(); is String -> raw.toDoubleOrNull(); else -> null
            }
            main.post { callback(value?.takeIf { it.isFinite() }) }
        })
    }

    private fun onEnergySample(soc: Double?, grid: Double?) {
        val now = System.currentTimeMillis()
        // Lücke (Handy war weg oder Dienst pausiert): eine alte Überschuss-Serie zählt nicht weiter.
        val last = prefs.getLong(KEY_ENERGY_LAST, 0L)
        if (last > 0 && now - last > 2 * ENERGY_INTERVAL_MS + 60_000) prefs.edit().putLong(KEY_SURPLUS_SINCE, 0L).apply()
        prefs.edit().putLong(KEY_ENERGY_LAST, now).apply()

        if (soc != null && PushSettings.energyFull(this)) {
            val notified = prefs.getBoolean(KEY_FULL_NOTIFIED, false)
            if (soc >= 99.5 && !notified) {
                prefs.edit().putBoolean(KEY_FULL_NOTIFIED, true).apply()
                postEnergyNotification(ENERGY_FULL_NOTIFICATION_ID, "Hausakku ist voll", "Der Speicher ist zu 100 % geladen. Weiterer Sonnenstrom geht jetzt ins Netz.")
            }
            if (soc < 90 && notified) prefs.edit().putBoolean(KEY_FULL_NOTIFIED, false).apply()
        }
        if (grid != null && PushSettings.energySurplus(this)) handleSurplus(-grid, now)
        if (PushSettings.energyMorning(this)) checkMorningForecast(now)
    }

    /**
     * Überschuss = echte Einspeisung ins Netz. Gemeldet wird erst, wenn jede Messung über die
     * eingestellte Mindestdauer über der Schwelle lag, und nur einmal je Überschuss-Phase. Eine neue
     * Phase beginnt erst, wenn die Einspeisung mindestens 30 Minuten unter der Schwelle war.
     * Vor dem Senden prüft die DWD-Prognose (ICON-D2, 15 Minuten), ob die Sonne noch eine Stunde hält.
     */
    private fun handleSurplus(export: Double, now: Long) {
        val threshold = PushSettings.surplusWatts(this)
        val minutes = PushSettings.surplusMinutes(this)
        val edit = prefs.edit()
        if (export >= threshold) {
            edit.putLong(KEY_SURPLUS_BELOW, 0L)
            var since = prefs.getLong(KEY_SURPLUS_SINCE, 0L)
            if (since == 0L) { since = now; edit.putLong(KEY_SURPLUS_SINCE, now) }
            edit.apply()
            if (!prefs.getBoolean(KEY_SURPLUS_NOTIFIED, false) && now - since >= minutes * 60_000L) {
                prefs.edit().putBoolean(KEY_SURPLUS_NOTIFIED, true).apply()
                sunHoldsForAnHour { holds ->
                    if (holds == false) {
                        // Laut Prognose zieht gleich Bewölkung auf: nicht melden, später erneut prüfen.
                        prefs.edit().putBoolean(KEY_SURPLUS_NOTIFIED, false).putLong(KEY_SURPLUS_SINCE, System.currentTimeMillis()).apply()
                    } else {
                        val kw = String.format(java.util.Locale.GERMANY, "%.1f", export / 1000.0)
                        postEnergyNotification(ENERGY_SURPLUS_NOTIFICATION_ID, "$kw kW Sonnenstrom übrig",
                            "Seit mindestens $minutes Minuten geht Strom ins Netz" + (if (holds == true) " und laut Prognose bleibt es sonnig" else "") +
                                ". Guter Moment für Waschmaschine, Trockner & Co.")
                    }
                }
            }
        } else {
            edit.putLong(KEY_SURPLUS_SINCE, 0L)
            var below = prefs.getLong(KEY_SURPLUS_BELOW, 0L)
            if (below == 0L) { below = now; edit.putLong(KEY_SURPLUS_BELOW, now) }
            if (prefs.getBoolean(KEY_SURPLUS_NOTIFIED, false) && now - below >= SURPLUS_PAUSE_MS) edit.putBoolean(KEY_SURPLUS_NOTIFIED, false)
            edit.apply()
        }
    }

    /** Morgens einmal: Stunden mit viel Sonne heute (ab 400 W/m²), nur wenn es mindestens zwei am Stück sind. */
    private fun checkMorningForecast(now: Long) {
        val local = java.time.Instant.ofEpochMilli(now).atZone(ZoneId.of("Europe/Berlin"))
        if (local.hour !in 7..10) return
        val today = local.toLocalDate().toString()
        if (prefs.getString(KEY_MORNING_DATE, null) == today || morningRunning) return
        morningRunning = true
        Thread {
            val hours = runCatching { sunnyHoursToday() }.getOrNull()
            main.post {
                morningRunning = false
                if (hours == null) return@post
                prefs.edit().putString(KEY_MORNING_DATE, today).apply()
                if (hours.second - hours.first >= 2) postEnergyNotification(ENERGY_MORNING_NOTIFICATION_ID, "Heute viel Sonne",
                    "Laut Prognose etwa von ${hours.first} bis ${hours.second} Uhr – guter Zeitraum für Waschmaschine, Trockner & Co.")
            }
        }.start()
    }
    private var morningRunning = false

    /** null = Prognose nicht erreichbar (dann wird trotzdem gemeldet), sonst ob die nächste Stunde sonnig bleibt. */
    private fun sunHoldsForAnHour(callback: (Boolean?) -> Unit) {
        Thread {
            val result = runCatching {
                val (lat, lon) = weatherLocation() ?: return@runCatching null
                val data = httpJson("https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon&minutely_15=shortwave_radiation&past_minutely_15=1&forecast_minutely_15=5&timezone=Europe%2FBerlin")
                val values = data.optJSONObject("minutely_15")?.optJSONArray("shortwave_radiation") ?: return@runCatching null
                val list = (0 until values.length()).mapNotNull { i -> values.optDouble(i).takeIf { !values.isNull(i) && it.isFinite() } }
                if (list.size < 3) return@runCatching null
                val now = list.first()
                val next = list.drop(1)
                // Hält, wenn die nächste Stunde im Schnitt noch mindestens 60 % der aktuellen Einstrahlung hat.
                next.average() >= 0.6 * now && next.average() >= 150.0
            }.getOrNull()
            main.post { callback(result) }
        }.start()
    }

    /** Erster und letzter+1 Stundenwert heute (8–18 Uhr) mit ≥ 400 W/m², längster zusammenhängender Block. */
    private fun sunnyHoursToday(): Pair<Int, Int>? {
        val (lat, lon) = weatherLocation() ?: return null
        val data = httpJson("https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon&hourly=shortwave_radiation&forecast_days=1&timezone=Europe%2FBerlin")
        val hourly = data.optJSONObject("hourly") ?: return null
        val times = hourly.optJSONArray("time") ?: return null
        val values = hourly.optJSONArray("shortwave_radiation") ?: return null
        var best = 0 to 0
        var start = -1
        for (i in 0 until times.length()) {
            val hour = times.optString(i).substringAfter('T').substringBefore(':').toIntOrNull() ?: continue
            // Wert = Mittel der vorangegangenen Stunde: Stunde h deckt h-1 bis h ab.
            val sunny = hour in 9..18 && !values.isNull(i) && values.optDouble(i) >= 400.0
            if (sunny && start < 0) start = hour - 1
            if (!sunny && start >= 0) { if (hour - 1 - start > best.second - best.first) best = start to hour - 1; start = -1 }
        }
        if (start >= 0 && 18 - start > best.second - best.first) best = start to 18
        return best
    }

    /** Koordinaten zum Wetter-Ort der App (Einstellungen → Wetter), einmal je Ort aufgelöst und gemerkt. */
    private fun weatherLocation(): Pair<Double, Double>? {
        val city = (prefs.getString("weatherCity", "Kaan") ?: "Kaan").trim()
        if (prefs.getString(KEY_GEO_CITY, null) == city) {
            val lat = prefs.getFloat(KEY_GEO_LAT, Float.NaN); val lon = prefs.getFloat(KEY_GEO_LON, Float.NaN)
            if (!lat.isNaN() && !lon.isNaN()) return lat.toDouble() to lon.toDouble()
        }
        val term = Regex("^(\\d{5})\\s+(.+)$").matchEntire(city)?.groupValues?.get(2) ?: city
        val geo = httpJson("https://geocoding-api.open-meteo.com/v1/search?name=${java.net.URLEncoder.encode(term, "UTF-8")}&count=1&language=de&format=json&countryCode=DE")
        val place = geo.optJSONArray("results")?.optJSONObject(0) ?: return null
        val lat = place.optDouble("latitude"); val lon = place.optDouble("longitude")
        if (!lat.isFinite() || !lon.isFinite()) return null
        prefs.edit().putString(KEY_GEO_CITY, city).putFloat(KEY_GEO_LAT, lat.toFloat()).putFloat(KEY_GEO_LON, lon.toFloat()).apply()
        return lat to lon
    }

    private fun httpJson(url: String): JSONObject {
        val connection = (java.net.URL(url).openConnection() as java.net.HttpURLConnection).apply {
            connectTimeout = 8000; readTimeout = 8000; requestMethod = "GET"; setRequestProperty("Accept", "application/json")
        }
        try {
            check(connection.responseCode in 200..299) { "HTTP ${connection.responseCode}" }
            return JSONObject(connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() })
        } finally { connection.disconnect() }
    }

    /** Einmal je Fälligkeit und Handy; nach dem Zurücksetzen (Stunden wieder über 0) beginnt es neu. */
    private fun handleFilter(id: String, left: Double) {
        val key = KEY_FILTER_NOTIFIED + id
        val notified = prefs.getBoolean(key, false)
        if (left > 0) { if (notified) prefs.edit().putBoolean(key, false).apply(); return }
        if (notified || !PushSettings.allowed(this, PushType.FILTER)) return
        prefs.edit().putBoolean(key, true).apply()
        if (id == AirIds.PRE_LEFT) post(PushType.FILTER, HomePilotNotify.Badge.AIR, FILTER_PRE_NOTIFICATION_ID, "Luftreiniger: Vorfilter reinigen",
            "Der Vorfilter ist fällig. Danach in HomePilot beim Luftreiniger zurücksetzen.")
        else post(PushType.FILTER, HomePilotNotify.Badge.AIR, FILTER_HEPA_NOTIFICATION_ID, "Luftreiniger: HEPA-Filter wechseln",
            "Der HEPA-Filter ist abgelaufen. Nach dem Wechsel in HomePilot beim Luftreiniger zurücksetzen.")
    }

    private fun postEnergyNotification(id: Int, title: String, text: String) = post(PushType.ENERGY, HomePilotNotify.Badge.SUN, id, title, text)

    private fun post(type: PushType, badge: HomePilotNotify.Badge, id: Int, title: String, text: String) {
        if (!PushSettings.allowed(this, type)) return
        if (Build.VERSION.SDK_INT >= 33 && this.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val manager = getSystemService(NotificationManager::class.java) ?: return
        manager.notify(id, Notification.Builder(this, type.channelId)
            .setSmallIcon(HomePilotNotify.SMALL_ICON)
            .setLargeIcon(HomePilotNotify.largeIcon(this, badge))
            .setColor(0xFF1769AA.toInt())
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(HomePilotNotify.openApp(this, id))
            .setAutoCancel(true)
            .build())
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
            names.size > 1 -> names.joinToString(", ") { "$it ${hhmm.format(java.time.Instant.ofEpochMilli(done.getValue(it)).atZone(ZoneId.systemDefault()))} Uhr" } +
                if (arrival) " – fertig geworden, während du weg warst." else "."
            arrival -> "Fertig geworden, während du weg warst (zuletzt $time Uhr)."
            else -> "Seit $time Uhr."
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
