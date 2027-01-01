@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)

package de.homepilot.app

import android.os.Bundle
import android.view.WindowManager
import android.content.Context
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import android.content.pm.PackageManager
import android.Manifest
import android.os.Handler
import android.os.Looper
import android.net.Uri
import android.content.Intent
import android.provider.Settings
import org.json.JSONObject
import org.json.JSONArray
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloat
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.border
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.delay
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import kotlin.math.abs
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap

internal val Blue = Color(0xFF1769AA)
private val Green = Color(0xFF16845B)
private val LightMuted = Color(0xFF263746)
/** Grau für Hinweistexte – seit 1.54.0 passend zu hell/dunkel (vorher fest dunkel, im Dark Mode unlesbar). */
private val Muted: Color @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant
private val LightBg = Color(0xFFF3F6FA)
private val DarkBg = Color(0xFF101923)
private val LightText = Color(0xFF172334)
private val DarkText = Color(0xFFEAF1F8)
private val LocalDiagnosticsEnabled = compositionLocalOf { false }

@Composable
private fun RobotActionFeedback(message: String?, success: Boolean = true, pending: Boolean = false) {
    if (!message.isNullOrBlank()) {
        val backgroundColor = when { pending -> Color(0xFFFFF4D6); success -> Color(0xFFE3F5E9); else -> Color(0xFFFFE8E8) }
        val foregroundColor = when { pending -> Color(0xFF8A5A00); success -> Color(0xFF176B3A); else -> Color(0xFFB42318) }
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(backgroundColor).padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(when { pending -> Icons.Default.HourglassTop; success -> Icons.Default.CheckCircle; else -> Icons.Default.Error }, null, tint = foregroundColor, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(message, color = foregroundColor, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
        }
    }
}

/**
 * Rückmeldung nach einem Steuerbefehl an einen Roboter: zuerst gelb „gesendet“, dann grün, sobald der
 * Gerätestatus den erwarteten Zustand zeigt, sonst rot. Solange die Meldung gelb ist, liest die App den
 * Status aus ioBroker (nur ioBroker, nicht das Gerät): 45 s lang alle 3 s, danach mit „prüfe weiter …“
 * 3 Minuten lang alle 10 s. Erst dann rot. Zeigt der Status bis 10 Minuten nach dem Befehl doch noch den
 * erwarteten Zustand, wird auch eine rote Meldung grün (seit 1.58.1). Wie schnell sich der Wert in ioBroker
 * ändert, bestimmt der Adapter (Roidmi-Adapter ab 0.1.84: Abfrage 5 s und 15 s nach dem Befehl).
 */
private class RobotCommandWatch {
    var message by mutableStateOf<String?>(null)
    var success by mutableStateOf(true)
    var pending by mutableStateOf(false)
    var startedAt by mutableStateOf(0L)
    var reachedText: String = ""
    var check: ((Int?) -> Boolean)? = null
    var recheck: (() -> Unit)? = null

    fun sent(sentText: String, reached: String, recheckStatus: () -> Unit, isReached: (Int?) -> Boolean) {
        message = sentText; success = true; pending = true
        reachedText = reached; check = isReached; recheck = recheckStatus
        startedAt = System.currentTimeMillis()
    }

    fun failed(text: String?) {
        message = text?.takeIf { it.isNotBlank() } ?: "Befehl fehlgeschlagen."
        success = false; pending = false; check = null
    }

    /** Keine Bestätigung in der Wartezeit: rot, aber eine spätere Bestätigung darf die Meldung noch grün machen. */
    fun timedOut(text: String) {
        message = text; success = false; pending = false
    }
}

private const val ROBOT_LATE_CONFIRM_MS = 10 * 60_000L

@Composable
private fun rememberRobotCommandWatch(status: Int?): RobotCommandWatch {
    val watch = remember { RobotCommandWatch() }
    LaunchedEffect(status, watch.pending, watch.startedAt) {
        val lateConfirm = !watch.pending && !watch.success && watch.startedAt != 0L &&
            System.currentTimeMillis() - watch.startedAt < ROBOT_LATE_CONFIRM_MS
        if ((watch.pending || lateConfirm) && watch.check?.invoke(status) == true) {
            watch.pending = false; watch.success = true; watch.message = watch.reachedText; watch.check = null
        }
    }
    LaunchedEffect(watch.startedAt) {
        val started = watch.startedAt
        if (started == 0L) return@LaunchedEffect
        repeat(15) {
            delay(3_000)
            if (!watch.pending || watch.startedAt != started) return@LaunchedEffect
            watch.recheck?.invoke()
        }
        // Noch keine Bestätigung: weiter nur in ioBroker nachsehen, seltener, statt sofort rot zu werden.
        if (!watch.pending || watch.startedAt != started) return@LaunchedEffect
        watch.message = "Noch keine Bestätigung vom Gerät – prüfe weiter …"
        repeat(18) {
            delay(10_000)
            if (!watch.pending || watch.startedAt != started) return@LaunchedEffect
            watch.recheck?.invoke()
        }
        delay(1_000)
        if (watch.pending && watch.startedAt == started) watch.timedOut("Gerät hat nicht reagiert. Bitte den Status prüfen.")
    }
    LaunchedEffect(watch.message, watch.pending, watch.success) {
        val shown = watch.message
        if (shown != null && !watch.pending && watch.success) {
            delay(6_000)
            if (watch.message == shown && !watch.pending) watch.message = null
        }
    }
    return watch
}

@Composable
private fun RobotCommandFeedback(watch: RobotCommandWatch) = RobotActionFeedback(watch.message, watch.success, watch.pending)

private class IoBrokerClient {
    private val mainHandler = Handler(Looper.getMainLooper())
    @Volatile private var socket: IoBrokerSocket? = null
    @Volatile private var connected = false
    @Volatile private var activeAddress: String? = null
    private val stateCache = java.util.concurrent.ConcurrentHashMap<String, JSONObject>()
    private val pendingConnect = java.util.concurrent.CopyOnWriteArrayList<(Boolean, String) -> Unit>()

    fun disconnect() {
        connected = false
        socket?.off()
        socket?.disconnect()
        socket?.close()
        socket = null
        activeAddress = null
    }

    private fun post(block: () -> Unit) = mainHandler.post(block)

    fun connect(url: String, onResult: (Boolean, String) -> Unit) {
        val address = url.trim().trimEnd('/')
        if (socket?.isActive() == true && connected && activeAddress == address) {
            post { onResult(true, "WebSocket-Verbindung zu ioBroker besteht bereits") }
            return
        }
        if (socket?.isActive() == true && activeAddress == address) {
            // Socket already owns the reconnect loop; don't replace it on activity resume.
            post { onResult(false, "WebSocket-Wiederverbindung läuft bereits") }
            return
        }
        disconnect()
        activeAddress = address
        try {
            require(address.startsWith("ws://") || address.startsWith("wss://")) {
                "WebSocket-Adresse muss mit ws:// oder wss:// beginnen"
            }
            val client = IoBrokerSocket(address, "name=homepilot.android")
            socket = client
            var reported = false
            client.on("connect") {
                reported = false
                client.emit("authenticate", IoBrokerAck { args ->
                    val ok = args.firstOrNull() as? Boolean ?: false
                    if (!ok) {
                        post { if (!reported) { reported = true; onResult(false, "ioBroker hat die Verbindung nicht authentifiziert.") } }
                    } else {
                        connected = true
                        client.emit("subscribe", "*")
                        client.emit("subscribeObjects", "*")
                        // Authentication is sufficient; do not block startup on an unrelated Shelly test state.
                        post {
                            if (!reported) {
                                reported = true
                                onResult(true, "WebSocket-Verbindung zu ioBroker hergestellt")
                            }
                        }
                    }
                })
            }
            client.on("stateChange") { args ->
                val id = args.getOrNull(0)?.toString() ?: return@on
                val state = args.getOrNull(1) as? JSONObject
                if (state == null) stateCache.remove(id) else stateCache[id] = state
            }
            client.on("disconnect") {
                if (socket === client) {
                    connected = false
                    post { if (socket === client) onResult(false, "WebSocket-Verbindung unterbrochen – Wiederverbindung läuft") }
                }
            }
            client.on("connect_error") { args ->
                if (socket === client) {
                    connected = false
                    val message = args.firstOrNull()?.toString() ?: "Verbindung fehlgeschlagen"
                    post { if (socket === client && !reported) { reported = true; onResult(false, "WebSocket: $message") } }
                }
            }
            client.connect()
        } catch (e: Exception) {
            connected = false
            onResult(false, e.message ?: e.javaClass.simpleName)
        }
    }

    fun cachedNumber(id: String): Double? {
        val raw = stateCache[id]?.opt("val")
        return when (raw) { is Number -> raw.toDouble(); is String -> raw.toDoubleOrNull(); else -> null }
    }

    fun cachedText(id: String): String? {
        val raw = stateCache[id]?.opt("val")
        return when (raw) { is String -> raw.trim().takeIf { it.isNotBlank() }; is Number, is Boolean -> raw.toString(); else -> null }
    }

    /** Rohwert aus dem Zwischenspeicher (auch JSON-Arrays), ohne Abfrage. */
    fun cachedRaw(id: String): Any? = stateCache[id]?.opt("val")

    /** Alle Zustands-IDs im Zwischenspeicher mit diesem Anfang (seit 1.55.0, z. B. SENEC-Zellspannungen). */
    fun cachedIds(prefix: String): List<String> = stateCache.keys.filter { it.startsWith(prefix) }

    /**
     * Liest alle Zustände eines Musters (ws.0 `getStates`) in den Zwischenspeicher. Liest nur ioBroker,
     * fragt kein Gerät ab (seit 1.55.0 für den SENEC-Adapter).
     */
    fun getStatesPattern(pattern: String, callback: (Map<String, JSONObject>) -> Unit) {
        val client = try { requireSocket() } catch (_: Exception) { post { callback(emptyMap()) }; return }
        client.emit("getStates", pattern, IoBrokerAck { args ->
            val states = (args.getOrNull(1) as? JSONObject) ?: (args.getOrNull(0) as? JSONObject)
            val result = mutableMapOf<String, JSONObject>()
            states?.keys()?.forEach { id -> (states.opt(id) as? JSONObject)?.let { result[id] = it; stateCache[id] = it } }
            // Seit 1.65.0: Was unter dem Muster nicht mehr existiert (z. B. ein abgestecktes AMS),
            // wird auch aus dem Zwischenspeicher entfernt. Nur bei gültiger Antwort und Muster „…*“.
            if (states != null && pattern.endsWith("*") && !pattern.dropLast(1).contains('*')) {
                val prefix = pattern.dropLast(1)
                stateCache.keys.filter { it.startsWith(prefix) && it !in result }.forEach { stateCache.remove(it) }
            }
            post { callback(result) }
        })
    }

    private fun requireSocket(): IoBrokerSocket =
        socket?.takeIf { connected && it.connected() } ?: throw IllegalStateException("Keine WebSocket-Verbindung zu ioBroker")

    /** Reads an ioBroker object; null object means it does not exist or could not be decoded. */
    fun getObject(id: String, callback: (JSONObject?, String?) -> Unit) {
        val client = try { requireSocket() } catch (e: Exception) {
            post { callback(null, e.message ?: "Nicht verbunden") }
            return
        }
        client.emit("getObject", id, IoBrokerAck { args ->
            val error = args.firstOrNull()?.takeUnless { it == JSONObject.NULL }
            val raw = args.getOrNull(1)
            val obj = when (raw) {
                is JSONObject -> raw
                is String -> try { JSONObject(raw) } catch (_: Exception) { null }
                is Map<*, *> -> JSONObject().apply {
                    raw.forEach { (key, value) -> if (key is String) put(key, value) }
                }
                else -> null
            }
            post { callback(obj, error?.toString()) }
        })
    }

    /** Creates or updates an ioBroker object. The supplied definition must be valid. */
    fun setObject(id: String, objectDefinition: JSONObject, callback: (Boolean, String?) -> Unit) {
        val client = try { requireSocket() } catch (e: Exception) {
            post { callback(false, e.message ?: "Nicht verbunden") }
            return
        }
        client.emit("setObject", id, objectDefinition, IoBrokerAck { args ->
            val error = args.firstOrNull()?.takeUnless { it == JSONObject.NULL }
            post { callback(error == null, error?.toString()) }
        })
    }

    /**
     * Reads a JSON document stored as a string-valued ioBroker state.
     * Missing or malformed data is not silently converted to an empty object.
     */
    fun getJsonState(id: String, callback: (JSONObject?, String?) -> Unit) {
        val client = try { requireSocket() } catch (e: Exception) {
            post { callback(null, e.message ?: "Nicht verbunden") }
            return
        }
        client.emit("getState", id, IoBrokerAck { args ->
            val error = args.firstOrNull()?.takeUnless { it == JSONObject.NULL }
            val state = args.getOrNull(1) as? JSONObject
            if (state != null) stateCache[id] = state
            val raw = state?.opt("val")
            val json = when (raw) {
                is JSONObject -> raw
                is String -> try { JSONObject(raw) } catch (_: Exception) { null }
                else -> null
            }
            val resultError = when {
                error != null -> error.toString()
                state == null -> "Datenpunkt $id existiert noch nicht oder liefert keinen Zustand"
                json == null -> "Datenpunkt $id enthält kein gültiges JSON-Objekt"
                else -> null
            }
            post { callback(json, resultError) }
        })
    }

    /** Stores JSON serialized as a string in ioBroker state.val. */
    fun setJsonState(id: String, value: JSONObject, callback: (Boolean, String?) -> Unit) {
        val client = try { requireSocket() } catch (e: Exception) {
            post { callback(false, e.message ?: "Nicht verbunden") }
            return
        }
        client.emit("setState", id, JSONObject().put("val", value.toString()).put("ack", false), IoBrokerAck { args ->
            val error = args.firstOrNull()?.takeUnless { it == JSONObject.NULL }
            post { callback(error == null, error?.toString()) }
        })
    }

    /** Fehlende Ordner über [id] anlegen; [then] läuft danach in jedem Fall. */
    private fun ensureFolders(id: String, then: () -> Unit) {
        val client = try { requireSocket() } catch (_: Exception) { then(); return }
        IoBrokerFolders.ensure(activeAddress.orEmpty(), id, { event, values -> client.emit(event, *values) }) { post(then) }
    }

    /**
     * Reads a JSON state, creating it only when its ioBroker object is confirmed
     * absent. Existing objects with missing/unreadable state are treated as errors:
     * they must never be silently initialized from local preferences.
     */
    fun ensureJsonState(
        id: String,
        displayName: String,
        initialValue: JSONObject,
        callback: (JSONObject?, Boolean, String?) -> Unit
    ) = ensureFolders(id) {
        getObject(id) { existingObject, objectError ->
            if (objectError != null) {
                callback(null, false, "Objekt $id konnte nicht gelesen werden: $objectError")
                return@getObject
            }
            if (existingObject != null) {
                getJsonState(id) { json, stateError ->
                    if (stateError != null || json == null) {
                        callback(null, false, "Vorhandenes Objekt $id hat keinen lesbaren JSON-Zustand. Keine automatische Initialisierung. $stateError")
                    } else {
                        callback(json, false, null)
                    }
                }
                return@getObject
            }

            val definition = JSONObject()
                .put("type", "state")
                .put("common", JSONObject()
                    .put("name", displayName)
                    .put("type", "string")
                    .put("role", "json")
                    .put("read", true)
                    .put("write", true))
                .put("native", JSONObject())

            setObject(id, definition) { objectCreated, createError ->
                if (!objectCreated) {
                    callback(null, false, "Objekt $id konnte nicht angelegt werden: $createError")
                    return@setObject
                }
                setJsonState(id, initialValue) { stateWritten, stateWriteError ->
                    if (!stateWritten) {
                        callback(null, false, "Erstzustand für $id konnte nicht geschrieben werden: $stateWriteError")
                    } else {
                        callback(initialValue, true, null)
                    }
                }
            }
        }
    }

    fun getState(baseUrl: String, id: String, callback: (Boolean?, String?) -> Unit) {
        val client = try { requireSocket() } catch (e: Exception) { callback(null, e.message); return }
        client.emit("getState", id, IoBrokerAck { args ->
            val error = args.firstOrNull()
            val state = args.getOrNull(1) as? JSONObject
            if (state != null) stateCache[id] = state
            val value = state?.opt("val")
            post {
                if (error != null) callback(null, error.toString())
                else when (value) {
                    is Boolean -> callback(value, null)
                    is String -> callback(value.toBooleanStrictOrNull(), null)
                    else -> callback(null, "Kein boolescher Wert für $id")
                }
            }
        })
    }

    fun getTextState(baseUrl: String, id: String, callback: (String?) -> Unit) {
        val client = try { requireSocket() } catch (_: Exception) { callback(null); return }
        client.emit("getState", id, IoBrokerAck { args ->
            val state = args.getOrNull(1) as? JSONObject
            if (state != null) stateCache[id] = state
            val value = state?.opt("val")
            val text = when (value) { is String -> value.trim(); is Number, is Boolean -> value.toString(); else -> "" }
            post { callback(text.takeIf { it.isNotBlank() }) }
        })
    }

    /** Reads a file from the ioBroker file storage (ws.0 `readFile64`); null if missing or unreadable. */
    fun readFile(adapter: String, fileName: String, callback: (ByteArray?) -> Unit) {
        val client = try { requireSocket() } catch (_: Exception) { post { callback(null) }; return }
        client.emit("readFile64", adapter, fileName, IoBrokerAck { args ->
            val error = args.firstOrNull()?.takeUnless { it == JSONObject.NULL }
            val raw = args.getOrNull(1)
            val base64 = when (raw) { is String -> raw; is JSONObject -> raw.optString("data"); else -> null }
            val bytes = if (error == null) base64?.takeIf { it.isNotBlank() }?.let { runCatching { android.util.Base64.decode(it, android.util.Base64.DEFAULT) }.getOrNull() } else null
            post { callback(bytes) }
        })
    }

    /** Writes a file into the ioBroker file storage (ws.0 `writeFile64`), e.g. printer pictures in 0_userdata.0. */
    fun writeFile(adapter: String, fileName: String, bytes: ByteArray, callback: (Boolean, String?) -> Unit) {
        val client = try { requireSocket() } catch (e: Exception) { post { callback(false, e.message ?: "Nicht verbunden") }; return }
        val base64 = android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP)
        client.emit("writeFile64", adapter, fileName, base64, IoBrokerAck { args ->
            val error = args.firstOrNull()?.takeUnless { it == JSONObject.NULL }
            post { callback(error == null, error?.toString()) }
        })
    }

    /** Deletes a file from the ioBroker file storage (ws.0 `deleteFile`). */
    fun deleteFile(adapter: String, fileName: String, callback: (Boolean) -> Unit) {
        val client = try { requireSocket() } catch (_: Exception) { post { callback(false) }; return }
        client.emit("deleteFile", adapter, fileName, IoBrokerAck { args ->
            val error = args.firstOrNull()?.takeUnless { it == JSONObject.NULL }
            post { callback(error == null) }
        })
    }

    /** Sends a message to an adapter instance (ws.0 `sendTo`); the reply object or null on error/timeout. */
    fun sendTo(instance: String, command: String, message: JSONObject, callback: (JSONObject?) -> Unit) {
        val client = try { requireSocket() } catch (_: Exception) { post { callback(null) }; return }
        val answered = java.util.concurrent.atomic.AtomicBoolean(false)
        client.emit("sendTo", instance, command, message, IoBrokerAck { args ->
            if (!answered.compareAndSet(false, true)) return@IoBrokerAck
            val reply = args.firstOrNull { it is JSONObject } as? JSONObject
            post { callback(reply) }
        })
        // An adapter that does not know the command never answers.
        mainHandler.postDelayed({ if (answered.compareAndSet(false, true)) callback(null) }, 8_000)
    }

    /** Writes any value as a command (ack = false); the callback reports success. */
    fun setValue(id: String, value: Any, callback: (Boolean, String) -> Unit) {
        setAnyState(id, value, "Befehl gesendet", "Befehl fehlgeschlagen", callback)
    }

    fun getNumericState(baseUrl: String, id: String, callback: (Double?) -> Unit) {
        val client = try { requireSocket() } catch (_: Exception) { callback(null); return }
        client.emit("getState", id, IoBrokerAck { args ->
            val state = args.getOrNull(1) as? JSONObject
            if (state != null) stateCache[id] = state
            val raw = state?.opt("val")
            val value = when (raw) { is Number -> raw.toDouble(); is String -> raw.toDoubleOrNull(); else -> null }
            post { callback(value?.takeIf { it.isFinite() }) }
        })
    }

    private fun decodeObjectsReply(args: Array<Any?>): Pair<JSONObject?, String?> {
        fun asObjects(value: Any?): JSONObject? = when (value) {
            is JSONObject -> value
            is String -> try { JSONObject(value) } catch (_: Exception) { null }
            is Map<*, *> -> JSONObject().apply {
                value.forEach { (key, item) -> if (key is String) put(key, item) }
            }
            else -> null
        }
        val first = args.getOrNull(0)
        val second = args.getOrNull(1)
        val viewResult = (second as? JSONObject) ?: (first as? JSONObject)
        val rows = viewResult?.optJSONArray("rows")
        if (rows != null) {
            val mapped = JSONObject()
            for (index in 0 until rows.length()) {
                val row = rows.optJSONObject(index) ?: continue
                val id = row.optString("id")
                val value = row.optJSONObject("value")
                if (id.isNotBlank() && value != null) mapped.put(id, value)
            }
            return mapped to null
        }
        val firstObjects = asObjects(first)
        if (firstObjects != null) return firstObjects to null
        val secondObjects = asObjects(second)
        if (secondObjects != null) {
            val error = first?.takeUnless { it == JSONObject.NULL }?.toString()
            return secondObjects to error
        }
        val types = args.joinToString { it?.javaClass?.simpleName ?: "null" }
        val detail = "Antwortformat unerwartet (Argumente=${args.size}, Typen=[$types], erstes Argument=${first?.toString()?.take(160) ?: "null"})"
        return null to (first?.takeUnless { it == JSONObject.NULL }?.toString() ?: detail)
    }

    private val objectQueryDiagnostics = java.util.concurrent.ConcurrentHashMap<String, String>()
    fun objectQueryDiagnostic(adapter: String): String = objectQueryDiagnostics[adapter] ?: "$adapter: noch keine Antwort"

    fun discoverSwitches(baseUrl: String, adapter: String, callback: (List<DeviceItem>, String?) -> Unit) {
        if (adapter != "tuya") { discoverSwitchesWith(baseUrl, adapter, emptyMap(), callback); return }
        // Seit 1.45.2: Tuya-Gerätenamen („Brunnen“) stehen am Geräte-Objekt, nicht an den Datenpunkten.
        val client = try { requireSocket() } catch (e: Exception) { callback(emptyList(), e.message); return }
        client.emit("getObjectView", "system", "device", JSONObject().put("startkey", "$adapter.").put("endkey", "$adapter.\u9999"), IoBrokerAck { args ->
            val (devices, _) = decodeObjectsReply(args)
            val names = HashMap<String, String>()
            if (devices != null) {
                val keys = devices.keys()
                while (keys.hasNext()) {
                    val id = keys.next().toString()
                    val raw = devices.optJSONObject(id)?.optJSONObject("common")?.opt("name")
                    val v = when (raw) { is JSONObject -> raw.optString("de").ifBlank { raw.optString("en") }; else -> raw?.toString().orEmpty() }.trim()
                    if (v.isNotBlank()) names[id] = v
                }
            }
            discoverSwitchesWith(baseUrl, adapter, names, callback)
        })
    }

    private fun discoverSwitchesWith(baseUrl: String, adapter: String, extraNames: Map<String, String>, callback: (List<DeviceItem>, String?) -> Unit) {
        val client = try { requireSocket() } catch (e: Exception) { callback(emptyList(), e.message); return }
        client.emit("getObjectView", "system", "state", JSONObject().put("startkey", "$adapter.").put("endkey", "$adapter.\u9999"), IoBrokerAck { args ->
            val (objects, replyError) = decodeObjectsReply(args)
            if (replyError != null || objects == null) {
                val detail = "$adapter getObjectView: $replyError"
                objectQueryDiagnostics[adapter] = detail
                post { callback(emptyList(), detail) }
                return@IoBrokerAck
            }
            val allIds = mutableListOf<String>()
            val iterator = objects.keys()
            while (iterator.hasNext()) allIds.add(iterator.next().toString())
            val objectIds = allIds.toHashSet()
            val candidates = mutableListOf<DeviceItem>()
            for (id in allIds) {
                val obj = objects.optJSONObject(id) ?: continue
                val common = obj.optJSONObject("common") ?: continue
                val role = common.optString("role", "").lowercase()
                val type = common.optString("type", "")
                val rawName = common.opt("name")
                val name = when (rawName) { is JSONObject -> rawName.optString("de").ifBlank { rawName.optString("en") }; else -> rawName?.toString().orEmpty() }
                val isOutput = when (adapter) {
                    "shelly.0" -> id.matches(Regex("shelly\\.0\\..*(?:Relay\\d*\\.(?:Switch|Output)|\\.Switch)$", RegexOption.IGNORE_CASE))
                    // Nur der echte Ein/Aus-Schalter einer Lampe oder Gruppe. anyOn/allOn, Szenen und Sensor-Schalter
                    // tragen sonst denselben Namen und schalten die Lampe nicht.
                    "hue.0" -> type == "boolean" && id.substringAfterLast('.') == "on" && id.substringBeforeLast('.').let { p ->
                        role == "switch.light" || "$p.anyOn" in objectIds || "$p.bri" in objectIds || "$p.level" in objectIds
                    }
                    // Tuya: nur echte Datenpunkte (numerische DP-IDs wie „1“), keine Adapter-Einstellungen wie noLocalConnection.
                    "tuya" -> type == "boolean" && common.optBoolean("write", false) && id.substringAfterLast('.').all { it.isDigit() }
                    else -> type == "boolean" && common.optBoolean("write", false) && (id.substringAfterLast('.').lowercase() in setOf("on", "switch", "state", "power", "light", "relay") || role.contains("switch") || role.contains("light") || role.contains("button"))
                }
                if (!isOutput) continue
                val parent = id.substringBeforeLast('.')
                fun objectName(objectId: String): String {
                    val c = objects.optJSONObject(objectId)?.optJSONObject("common")
                    val raw = c?.opt("name")
                    val v = (if (c == null) extraNames[objectId].orEmpty() else when (raw) { is JSONObject -> raw.optString("de").ifBlank { raw.optString("en") }; else -> raw?.toString().orEmpty() }).trim()
                    return if (v.isBlank() || v.startsWith("{") || v.equals("switch", true) || v.equals("state", true) || v.equals("output", true) || v.matches(Regex("(?i)(relay|channel|device)\\s*#?\\d*"))) "" else v
                }
                var ancestor = parent
                var friendly = ""
                while (ancestor.startsWith("$adapter.") && ancestor.isNotBlank()) {
                    friendly = objectName(ancestor)
                    if (friendly.isNotBlank()) break
                    val next = ancestor.substringBeforeLast('.', "")
                    if (next.isBlank() || next == ancestor || next == adapter) break
                    ancestor = next
                }
                val stateName = if (adapter == "hue.0") name.trim().removeSuffix(".on") else name
                val fallback = friendly.ifBlank { stateName.trim().takeIf { it.isNotBlank() && !it.startsWith("{") && !it.equals("switch", true) } ?: when(adapter) { "hue.0" -> "Hue-Licht"; "tuya" -> "Tuya-Gerät"; else -> "Shelly-Gerät" } }
                fun related(vararg endings: String): String? = endings.firstNotNullOfOrNull { ending ->
                    allIds.firstOrNull { candidate ->
                        candidate.substringBeforeLast('.') == parent && candidate.substringAfterLast('.').equals(ending, true) &&
                            objects.optJSONObject(candidate)?.optJSONObject("common")?.optBoolean("write", false) == true
                    }
                }
                val power = allIds.firstOrNull { candidate -> candidate.substringBeforeLast('.') == parent &&
                    (candidate.substringAfterLast('.').contains("power", true) || objects.optJSONObject(candidate)?.optJSONObject("common")?.optString("unit") == "W") }
                val energy = allIds.firstOrNull { candidate -> candidate.substringBeforeLast('.') == parent &&
                    (candidate.substringAfterLast('.').contains("energy", true) || objects.optJSONObject(candidate)?.optJSONObject("common")?.optString("unit").orEmpty().let { it.equals("Wh", true) || it.equals("kWh", true) }) }
                val unit = energy?.let { objects.optJSONObject(it)?.optJSONObject("common")?.optString("unit", "").orEmpty() }.orEmpty()
                val hue = adapter == "hue.0"
                // Tuya-Licht (z. B. LED-Strip): Geschwister „work_mode“, „temp_value“ und ein RGB-Datenpunkt (role level.color.rgb).
                fun siblingCommon(sibling: String) = objects.optJSONObject(sibling)?.optJSONObject("common")
                fun siblingNamed(dpName: String) = if (adapter != "tuya") null else allIds.firstOrNull { candidate ->
                    candidate.substringBeforeLast('.') == parent && siblingCommon(candidate)?.opt("name")?.toString()?.trim().equals(dpName, true)
                }
                val tuyaRgb = if (adapter != "tuya") null else allIds.firstOrNull { candidate ->
                    candidate.substringBeforeLast('.') == parent && siblingCommon(candidate)?.optString("role") == "level.color.rgb"
                }
                val tuyaMode = tuyaRgb?.let { siblingNamed("work_mode") }
                val tuyaTemp = tuyaRgb?.let { siblingNamed("temp_value") }
                val tuyaTempCommon = tuyaTemp?.let { siblingCommon(it) }
                val tuyaBright = tuyaRgb?.let { siblingNamed("bright_value") }
                val tuyaBrightCommon = tuyaBright?.let { siblingCommon(it) }
                val tuyaLight = tuyaRgb != null && tuyaMode != null
                candidates.add(DeviceItem(fallback, when { hue -> "Hue · ioBroker"; tuyaLight -> "Tuya-Licht · ioBroker"; adapter == "tuya" -> "Tuya · ioBroker"; else -> "Shelly · ioBroker" },
                    if (hue || tuyaLight) "light" else "plug", false, "", id, power, true, room = "Nicht zugeordnet",
                    rgbId = if (tuyaLight) tuyaRgb else null, modeId = if (tuyaLight) tuyaMode else null,
                    tempMin = tuyaTempCommon?.optDouble("min")?.takeIf { !it.isNaN() } ?: tuyaTemp?.let { 0.0 },
                    tempMax = tuyaTempCommon?.optDouble("max")?.takeIf { !it.isNaN() } ?: tuyaTemp?.let { 1000.0 },
                    brightMin = tuyaBrightCommon?.optDouble("min")?.takeIf { !it.isNaN() } ?: tuyaBright?.let { 10.0 },
                    brightMax = tuyaBrightCommon?.optDouble("max")?.takeIf { !it.isNaN() } ?: tuyaBright?.let { 1000.0 },
                    brightnessId = if (hue) related("bri", "brightness", "level", "dim") else if (tuyaLight) tuyaBright else null,
                    colorTempId = if (hue) related("ct", "colortemperature", "color_temperature", "temperature") else if (tuyaLight) tuyaTemp else null,
                    hueId = if (hue) related("hue", "colorhue") else null, saturationId = if (hue) related("sat", "saturation") else null,
                    energyId = energy, energyUnit = unit))
            }
            if (adapter == "tuya") {
                // Mehrere Schalter an einem Gerät (z. B. Mehrfachsteckdose): „Gerät · DP-Name“.
                val perParent = candidates.groupingBy { it.stateId.orEmpty().substringBeforeLast('.') }.eachCount()
                candidates.replaceAll { item ->
                    val id = item.stateId.orEmpty()
                    if ((perParent[id.substringBeforeLast('.')] ?: 0) < 2) item else {
                        val raw = objects.optJSONObject(id)?.optJSONObject("common")?.opt("name")
                        val dp = when (raw) { is JSONObject -> raw.optString("de").ifBlank { raw.optString("en") }; else -> raw?.toString().orEmpty() }.trim().ifBlank { id.substringAfterLast('.') }
                        if (item.name == dp) item else item.copy(name = "${item.name} · $dp")
                    }
                }
            }
            val sampleIds = allIds.take(5).joinToString()
            objectQueryDiagnostics[adapter] = "$adapter getObjectView: ${allIds.size} Objekte empfangen, ${candidates.size} passende Schalter/Lichter. Beispiele: ${sampleIds.ifBlank { "keine" }}"
            if (adapter != "shelly.0" || candidates.isEmpty()) {
                post { callback(candidates.sortedBy { it.name.lowercase() }, null) }
            } else {
                val resolved = java.util.Collections.synchronizedList(candidates.toMutableList())
                val remaining = java.util.concurrent.atomic.AtomicInteger(candidates.size)
                candidates.forEachIndexed { index, item ->
                    val root = item.stateId.orEmpty().replace(Regex("\\.Relay\\d*\\.(Switch|Output)$", RegexOption.IGNORE_CASE), "")
                    getTextState(baseUrl, "$root.name") { liveName ->
                        if (!liveName.isNullOrBlank()) resolved[index] = item.copy(name = liveName.trim())
                        if (remaining.decrementAndGet() == 0) post { callback(resolved.sortedBy { it.name.lowercase() }, null) }
                    }
                }
            }
        })
    }

    fun inspectAdapterStates(baseUrl: String, adapter: String, callback: (Set<String>, String?) -> Unit) {
        val client = try { requireSocket() } catch (e: Exception) {
            callback(emptySet(), e.message ?: "Keine WebSocket-Verbindung")
            return
        }
        client.emit("getObjectView", "system", "state", JSONObject().put("startkey", "$adapter.").put("endkey", "$adapter.\u9999"), IoBrokerAck { args ->
            val (objects, replyError) = decodeObjectsReply(args)
            if (replyError != null || objects == null) {
                val detail = "$adapter getObjectView: $replyError"
                post { callback(emptySet(), detail) }
                return@IoBrokerAck
            }
            val ids = mutableSetOf<String>()
            val iterator = objects.keys()
            while (iterator.hasNext()) ids.add(iterator.next())
            post { callback(ids, null) }
        })
    }

    /** Liest alle Objekte einer Art (state, channel …) unterhalb von [prefix] samt common (Fernbedienung). */
    fun objectsOfType(prefix: String, type: String, callback: (JSONObject?, String?) -> Unit) {
        val client = try { requireSocket() } catch (e: Exception) { post { callback(null, e.message) }; return }
        client.emit("getObjectView", "system", type, JSONObject().put("startkey", "$prefix.").put("endkey", "$prefix.\u9999"), IoBrokerAck { args ->
            val (objects, replyError) = decodeObjectsReply(args)
            post { callback(objects, replyError) }
        })
    }

    /** Lists device objects (id to display name) directly below an adapter instance, e.g. printers of bambulab-connect.0. */
    fun listDevices(adapter: String, callback: (List<Pair<String, String>>, String?) -> Unit) {
        val client = try { requireSocket() } catch (e: Exception) { post { callback(emptyList(), e.message) }; return }
        client.emit("getObjectView", "system", "device", JSONObject().put("startkey", "$adapter.").put("endkey", "$adapter.\u9999"), IoBrokerAck { args ->
            val (objects, replyError) = decodeObjectsReply(args)
            if (replyError != null || objects == null) {
                post { callback(emptyList(), "$adapter getObjectView(device): $replyError") }
                return@IoBrokerAck
            }
            val devices = mutableListOf<Pair<String, String>>()
            val iterator = objects.keys()
            while (iterator.hasNext()) {
                val id = iterator.next().toString()
                if (id.removePrefix("$adapter.").contains('.')) continue
                val rawName = objects.optJSONObject(id)?.optJSONObject("common")?.opt("name")
                val name = when (rawName) { is JSONObject -> rawName.optString("de").ifBlank { rawName.optString("en") }; else -> rawName?.toString().orEmpty() }
                devices.add(id to name.ifBlank { id.substringAfterLast('.') }.replace('_', ' '))
            }
            post { callback(devices, null) }
        })
    }

    fun setState(baseUrl: String, id: String, value: Boolean, callback: (Boolean, String) -> Unit) {
        val client = try { requireSocket() } catch (e: Exception) { callback(false, e.message ?: "Nicht verbunden"); return }
        client.emit("setState", id, JSONObject().put("val", value).put("ack", false), IoBrokerAck { args ->
            val error = args.firstOrNull()
            post { callback(error == null, if (error == null) "Schaltbefehl gesendet" else "Schalten fehlgeschlagen: $error") }
        })
    }

    fun setTextState(baseUrl: String, id: String, value: String, callback: (Boolean, String) -> Unit) {
        setAnyState(id, value, "Befehl gesendet", "Befehl fehlgeschlagen", callback)
    }

    fun setNumericState(baseUrl: String, id: String, value: Double, callback: (Boolean, String) -> Unit) {
        setAnyState(id, value, "Lichteinstellung gespeichert", "Lichtwert konnte nicht gesetzt werden", callback)
    }

    private fun setAnyState(id: String, value: Any, success: String, failure: String, callback: (Boolean, String) -> Unit) {
        val client = try { requireSocket() } catch (e: Exception) { callback(false, e.message ?: "Nicht verbunden"); return }
        client.emit("setState", id, JSONObject().put("val", value).put("ack", false), IoBrokerAck { args ->
            val error = args.firstOrNull()
            post { callback(error == null, if (error == null) success else "$failure: $error") }
        })
    }
}
/** ioBroker-backed HomePilot account registry with revision conflict protection. */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        IoBrokerLogin.init(this)
        IoBrokerLogin.appStarted()
        HomePilotNotify.ensureChannels(this)
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 7301)
        }
        TodoStore.init(this)
        TodoReminders.rescheduleAll(this)
        TodoReminders.handleLaunchIntent(this, intent)
        VoiceLaunch.handleIntent(intent)
        HomePilotPushService.sync(this)
        setContent { HomePilotApp() }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        TodoReminders.handleLaunchIntent(this, intent)
        VoiceLaunch.handleIntent(intent)
    }
}

private enum class Tab(val label: String, val icon: ImageVector) {
    HOME("Zuhause", Icons.Default.Home),
    ROOMS("Räume", Icons.Default.HomeWork),
    FAVORITES("Favoriten", Icons.Default.Star),
    ENERGY("Energie", Icons.Default.Bolt),
    MORE("Mehr", Icons.Default.MoreHoriz),
    DEVICE_HEALTH("Geräteprobleme", Icons.Default.HealthAndSafety),
    LIGHTS("Licht", Icons.Default.Lightbulb),
    DEVICES("Geräte", Icons.Default.Devices),
    SAFETY("Sicherheit", Icons.Default.Shield),
    SETTINGS("Einstellungen", Icons.Default.Settings),
    MOVA("MOVA 1000", Icons.Default.Park),
    ROIDMI("Roidmi EVE Plus", Icons.Default.CleaningServices),
    X20PLUS("Xiaomi X20+", Icons.Default.CleaningServices),
    BAMBU("3D-Drucker", Icons.Default.Print),
    TODO("ToDo", Icons.Default.Checklist),
    FRITZBOX("FRITZ!Box", Icons.Default.Router),
    MEDIA("Fernbedienung", Icons.Default.SettingsRemote),
    HEATING("Heizung", Icons.Default.Thermostat),
    VOICE_HELP("Sprachbefehle", Icons.Default.Mic),
    BATTERY("Hausakku", Icons.Default.BatteryChargingFull),
    AIR("Luftreiniger", Icons.Default.Air)
}

private data class DeviceItem(
    val name: String,
    val subtitle: String,
    val kind: String,
    val initialOn: Boolean = false,
    val detail: String = "",
    val stateId: String? = null,
    val powerId: String? = null,
    val writable: Boolean = true,
    val powerWatts: Double? = null,
    val room: String = "Nicht zugeordnet",
    val brightnessId: String? = null,
    val colorTempId: String? = null,
    val hueId: String? = null,
    val saturationId: String? = null,
    val currentBrightness: Double? = null,
    val currentColorTemp: Double? = null,
    val currentHue: Double? = null,
    val currentSaturation: Double? = null,
    /** Hue: "ct" (Weißton) oder "hs"/"xy" (Farbe), aus dem Datenpunkt colormode neben on. */
    val currentColorMode: String? = null,
    val energyId: String? = null,
    val energyUnit: String? = null,
    val energyValue: Double? = null,
    /** Tuya-Licht (seit 1.46.0): RGB-Datenpunkt („24-rgb“, #rrggbb), Modus (work_mode white/colour) und Bereich des Weißtons. */
    val rgbId: String? = null,
    val modeId: String? = null,
    val tempMin: Double? = null,
    val tempMax: Double? = null,
    val currentRgb: String? = null,
    /** Bereich des Helligkeits-Datenpunkts bei Tuya (seit 1.46.1); null = Hue (0–254). */
    val brightMin: Double? = null,
    val brightMax: Double? = null
)

/** Helligkeit in Prozent → Wert des Datenpunkts (Hue 0–254, Tuya im Bereich aus dem Objekt). */
private fun brightnessRaw(item: DeviceItem, percent: Double): Double {
    val min = item.brightMin; val max = item.brightMax
    return if (min != null && max != null && max > min) min + percent / 100.0 * (max - min) else percent * 2.54
}

/** Wert des Datenpunkts → Helligkeit in Prozent. */
private fun brightnessPercent(item: DeviceItem, raw: Double): Double {
    val min = item.brightMin; val max = item.brightMax
    return if (min != null && max != null && max > min) ((raw - min) / (max - min) * 100.0).coerceIn(0.0, 100.0) else raw / 2.54
}

/** Schreibt Text-Datenpunkte (Tuya-Farbe/Modus) über die aktuelle ioBroker-Verbindung; wird in HomePilotApp gesetzt. */
private object LightTextWriter {
    var write: (String, String) -> Unit = { _, _ -> }
}

@Composable
private fun HomePilotApp() {
    var dark by remember { mutableStateOf(false) }
    var selectedTab by remember { mutableStateOf(Tab.HOME) }
    var displayedTab by remember { mutableStateOf(Tab.HOME) }
    var expandedSettingsSection by remember { mutableStateOf<String?>(null) }
    val context = androidx.compose.ui.platform.LocalContext.current
    var showUpdateCard by remember { mutableStateOf(false) }
    // „Zu Einstellungen“ im Update-Hinweis: direkt zur Update-Kachel ganz unten in den Einstellungen springen.
    StartupUpdateCheck(appVersion = BuildConfig.VERSION_NAME, onOpenSettings = { showUpdateCard = true; selectedTab = Tab.SETTINGS })
    val prefs = remember { context.getSharedPreferences("homepilot", Context.MODE_PRIVATE) }
    var appFontScale by remember { mutableFloatStateOf(prefs.getFloat("appFontScale", 1.0f).coerceIn(0.85f, 1.5f)) }
    var showDiagnostics by remember { mutableStateOf(prefs.getBoolean("showDiagnostics", false)) }
    val pageAlpha = remember { Animatable(1f) }
    LaunchedEffect(selectedTab) {
        if (displayedTab != selectedTab) {
            pageAlpha.animateTo(0f, animationSpec = tween(durationMillis = 90))
            displayedTab = selectedTab
            pageAlpha.animateTo(1f, animationSpec = tween(durationMillis = 190))
        }
    }
    var tabSwipeDirection by remember { mutableIntStateOf(1) }
    var tabHistory by remember { mutableStateOf(listOf<Tab>()) }
    // Seit 1.65.0: Erneutes Antippen von „3D-Drucker“ schließt eine offene Druckerseite.
    var bambuHomeSignal by remember { mutableIntStateOf(0) }
    fun navigateTo(tab: Tab) {
        if (tab == selectedTab && tab == Tab.BAMBU) bambuHomeSignal++
        if (tab != selectedTab) {
            val mainTabs = listOf(Tab.HOME, Tab.FAVORITES, Tab.BAMBU, Tab.TODO, Tab.MORE, Tab.SETTINGS)
            val oldIndex = mainTabs.indexOf(selectedTab)
            val newIndex = mainTabs.indexOf(tab)
            tabSwipeDirection = if (oldIndex >= 0 && newIndex >= 0) {
                if (newIndex >= oldIndex) 1 else -1
            } else 1
            tabHistory = tabHistory + selectedTab
            selectedTab = tab
        }
    }
    var showDemoNotice by remember { mutableStateOf(false) }
    val lights = remember { mutableStateListOf<DeviceItem>() }
    val devices = remember { mutableStateListOf<DeviceItem>() }
    val discoveredLights = remember { mutableStateListOf<DeviceItem>() }
    val discoveredTuyaDevices = remember { mutableStateListOf<DeviceItem>() }
    var showTuyaImportDialog by remember { mutableStateOf(false) }
    var selectedTuyaIds by remember { mutableStateOf(setOf<String>()) }
    var selectedTuyaRooms by remember { mutableStateOf(emptyMap<String, String>()) }
    var discoveredNames by remember { mutableStateOf(emptyMap<String, String>()) }
    var showLightImportDialog by remember { mutableStateOf(false) }
    var scanResultMessage by remember { mutableStateOf<String?>(null) }
    var selectedLightIds by remember { mutableStateOf(setOf<String>()) }
    var floodAlarm by remember { mutableStateOf(false) }
    var floodBattery by remember { mutableIntStateOf(100) }
    var floodBatteryKnown by remember { mutableStateOf(false) }
    var floodKnown by remember { mutableStateOf(false) }
    var floodTemperature by remember { mutableStateOf<Double?>(null) }
    val appScope = rememberCoroutineScope()
    val isFreshInstall = remember {
        try {
            val packageInfo = context.packageManager.getPackageInfo(context.packageName, 0)
            packageInfo.firstInstallTime >= packageInfo.lastUpdateTime - 5_000L
        } catch (_: Exception) { false }
    }
    var showBatteryOptimizationDialog by remember { mutableStateOf(isFreshInstall && !prefs.getBoolean("batteryHintShown", false)) }
    LaunchedEffect(isFreshInstall) {
        if (!isFreshInstall && !prefs.getBoolean("batteryHintShown", false)) prefs.edit().putBoolean("batteryHintShown", true).apply()
    }
    var favoriteIds by remember { mutableStateOf(prefs.getStringSet("favoriteDevices", emptySet())?.toSet() ?: emptySet()) }
    var favoriteOrder by remember { mutableStateOf(prefs.getString("favoriteOrder", "")?.split("|")?.filter { it.isNotBlank() } ?: emptyList()) }
    var searchQuery by remember { mutableStateOf("") }
    var energyPrice by remember { mutableStateOf(prefs.getString("energyPrice", "0.35") ?: "0.35") }
    var rooms by remember { mutableStateOf(prefs.getString("rooms", "Wohnzimmer|Küche|Schlafzimmer|Bad|Hauswirtschaft|Nicht zugeordnet")!!.split("|").toMutableList()) }
    var customNames by remember { mutableStateOf(readStringMap(prefs.getString("deviceNames", "{}"))) }
    var deviceRooms by remember { mutableStateOf(readStringMap(prefs.getString("deviceRooms", "{}"))) }
    var deviceKinds by remember { mutableStateOf(readStringMap(prefs.getString("deviceKinds", "{}"))) }
    var hiddenIds by remember { mutableStateOf(prefs.getStringSet("hiddenDevices", emptySet())?.toSet() ?: emptySet()) }
    var importedLightIds by remember { mutableStateOf(prefs.getStringSet("importedLights", emptySet())?.toSet() ?: emptySet()) }
    // Übernommene Tuya-Geräte (seit 1.45.3). Vorher wurden sie nirgends gemerkt und verschwanden beim nächsten
    // Verbindungsaufbau wieder. Einmalige Übernahme: Tuya-IDs, die schon einen Namen oder Raum haben.
    var importedDeviceIds by remember {
        mutableStateOf(prefs.getStringSet("importedDevices", null)?.toSet() ?: run {
            val known = (readStringMap(prefs.getString("deviceNames", null)).keys + readStringMap(prefs.getString("deviceRooms", null)).keys)
                .filter { it.startsWith("tuya.") }.toSet()
            prefs.edit().putStringSet("importedDevices", known).apply()
            known
        })
    }
    // Gäste-WLAN (seit 1.45.1 in der gemeinsamen Einrichtung; übernimmt einmalig die Werte aus 1.45.0 je Handy).
    var guestWifiSsid by remember { mutableStateOf(prefs.getString("fritzGuestSsid", "").orEmpty()) }
    var guestWifiPassword by remember { mutableStateOf(prefs.getString("fritzGuestPassword", "").orEmpty()) }
    // Heizung unter „Mehr“ (seit 1.48.0): wer sie sieht, steht in der gemeinsamen Einrichtung; nie eingestellt = nur Admins.
    // Standardraum für „Licht …“ per Sprache (seit 1.52.0), gemeinsame Einrichtung.
    var voiceDefaultRoom by remember { mutableStateOf(prefs.getString("voiceDefaultRoom", "Wohnzimmer") ?: "Wohnzimmer") }
    var surplusMinWatts by remember { mutableStateOf(prefs.getInt("surplusMinWatts", PushSettings.DEFAULT_SURPLUS_WATTS)) }
    var surplusMinMinutes by remember { mutableStateOf(prefs.getInt("surplusMinMinutes", PushSettings.DEFAULT_SURPLUS_MINUTES)) }
    var heatingUsers by remember { mutableStateOf(prefs.getString("heatingUsers", null)?.split("|")?.filter { it.isNotBlank() }?.toSet()) }
    var hiddenItems by remember { mutableStateOf(readHiddenItems(prefs.getString("hiddenDeviceItems", "[]"))) }
    var confirmRemoveDevice by remember { mutableStateOf<DeviceItem?>(null) }
    var confirmDeleteRoom by remember { mutableStateOf<String?>(null) }
    var showHiddenDevices by remember { mutableStateOf(false) }
    var selectedRoom by remember { mutableStateOf<String?>(null) }
    fun navigateBack() {
        if (selectedRoom != null) selectedRoom = null
        else if (tabHistory.isNotEmpty()) { selectedTab = tabHistory.last(); tabHistory = tabHistory.dropLast(1) }
        else selectedTab = Tab.HOME
    }
    BackHandler(enabled = selectedRoom != null || selectedTab != Tab.HOME || tabHistory.isNotEmpty()) { navigateBack() }
    // Zurück auf der Startseite würde die App schließen: vorher nachfragen. Die Home-Taste ist davon nicht betroffen.
    var showExitDialog by remember { mutableStateOf(false) }
    BackHandler(enabled = !(selectedRoom != null || selectedTab != Tab.HOME || tabHistory.isNotEmpty())) { showExitDialog = true }
    var showRoomDialog by remember { mutableStateOf(false) }
    var roomNameInput by remember { mutableStateOf("") }
    var editDevice by remember { mutableStateOf<DeviceItem?>(null) }
    var editName by remember { mutableStateOf("") }
    var editRoom by remember { mutableStateOf("Nicht zugeordnet") }
    var editKind by remember { mutableStateOf("plug") }
    var editKindExpanded by remember { mutableStateOf(false) }
    var editRoomExpanded by remember { mutableStateOf(false) }
    val editableDeviceKinds = listOf("Steckdose" to "plug", "Lampe" to "light", "Sonstiges" to "device")
    var scanStatus by remember { mutableStateOf("") }
    fun applyCustomConfig() {
        for (i in devices.indices) {
            val item = devices[i]
            val id = item.stateId ?: continue
            devices[i] = item.copy(name = customNames[id] ?: item.name, room = if (id == AirIds.POWER) airRoom(deviceRooms[id], rooms) else deviceRooms[id] ?: when { id.contains("6EDB6C") -> "Wohnzimmer"; id.contains("376CC3") -> "Hauswirtschaft"; else -> "Nicht zugeordnet" }, kind = deviceKinds[id] ?: item.kind)
        }
        for (i in lights.indices) {
            val item = lights[i]; val id = item.stateId ?: continue
            lights[i] = item.copy(name = customNames[id] ?: item.name, room = deviceRooms[id] ?: "Nicht zugeordnet", kind = deviceKinds[id] ?: item.kind)
        }
    }
    var serverUrl by remember { mutableStateOf((prefs.getString("server", null) ?: "ws://192.168.178.54:8084").trim().trimEnd('/').takeIf { it.startsWith("ws://") || it.startsWith("wss://") } ?: "ws://192.168.178.54:8084") }
    var weatherCity by remember { mutableStateOf((prefs.getString("weatherCity", "Kaan") ?: "Kaan").let { if (it.equals("56751 Kaan", ignoreCase = true)) "Kaan" else it }) }
        var connectionStatus by remember { mutableStateOf("Nicht verbunden") }
    var connected by remember { mutableStateOf(false) }
    var connecting by remember { mutableStateOf(false) }
    var showConnectionAlert by remember { mutableStateOf(false) }
    // Fehlgeschlagene Schalt- und Lichtbefehle sichtbar machen, statt sie nur im Status zu speichern.
    LaunchedEffect(connectionStatus) {
        if (connectionStatus.startsWith("Schalten fehlgeschlagen") || connectionStatus.startsWith("Lichtwert konnte nicht gesetzt werden"))
            android.widget.Toast.makeText(context, connectionStatus, android.widget.Toast.LENGTH_LONG).show()
    }
    var washOn by remember { mutableStateOf(false) }
    var waterOn by remember { mutableStateOf(false) }
    val ioClient = remember { IoBrokerClient() }
    var homePilotAuthenticated by remember { mutableStateOf(false) }
    var homePilotRegistry by remember { mutableStateOf<HomePilotAccountRegistry?>(null) }
    var homePilotAccount by remember { mutableStateOf<HomePilotAccount?>(null) }
    // „Mehr“ (Fernbedienung, Heizung, Einstellungen) sehen alle; die Heizung darin nur freigegebene Konten.
    val heatingAllowed = homePilotAccount.let { account ->
        account == null || (heatingUsers?.contains(account.username) ?: (account.role == HomePilotAccount.ADMIN))
    }
    val bottomTabs = listOf(Tab.HOME, Tab.FAVORITES, Tab.BAMBU, Tab.TODO, Tab.MORE)
    var homePilotUsername by remember { mutableStateOf("") }
    var homePilotPassword by remember { mutableStateOf("") }
    var homePilotPasswordConfirmation by remember { mutableStateOf("") }
    var homePilotDisplayName by remember { mutableStateOf("") }
    var homePilotAccountLoading by remember { mutableStateOf(false) }
    /** Lokal existiert noch keine Kontenliste: sie wird beim ersten ioBroker-Kontakt übernommen. */
    var homePilotAccountsMissing by remember { mutableStateOf(false) }
    var homePilotAccountsInvalid by remember { mutableStateOf(false) }
    var homePilotLoginStatus by remember { mutableStateOf("") }
    var manualAccountImport by remember { mutableStateOf(false) }
    /** Erst nach dem ersten Verbindungsversuch zeigt der Login die Adresseingabe statt eines Ladekreises. */
    var ioBrokerAttempted by remember { mutableStateOf(false) }
    var loginAddressInput by remember { mutableStateOf(serverUrl) }
    val accountStore = remember { HomePilotAccountStore(context) }
    val docStore = remember { HomePilotDocStore(context) }

    /** Übernimmt die lokale Kontenliste in die Oberfläche; gemerkte Benutzer werden angemeldet. */
    fun applyLocalRegistry(registry: HomePilotAccountRegistry) {
        homePilotRegistry = registry
        homePilotAccountsMissing = false
        homePilotAccountsInvalid = false
        val current = homePilotAccount
        if (current != null) {
            val updated = registry.find(current.username)
            if (updated != null) homePilotAccount = updated
            else {
                homePilotAccount = null
                homePilotAuthenticated = false
                prefs.edit().remove("homePilotRememberedUsername").apply()
                homePilotLoginStatus = "Dein Benutzerkonto wurde auf einem anderen Gerät entfernt."
            }
            return
        }
        val remembered = prefs.getString("homePilotRememberedUsername", null)
        val rememberedAccount = remembered?.let { registry.find(it) }
        if (rememberedAccount != null) {
            homePilotAccount = rememberedAccount
            homePilotAuthenticated = true
            homePilotUsername = rememberedAccount.username
        } else if (!remembered.isNullOrBlank()) {
            prefs.edit().remove("homePilotRememberedUsername").apply()
        }
    }

    fun loadLocalAccounts() {
        when (val local = accountStore.load()) {
            is HomePilotAccountLoadResult.Loaded -> applyLocalRegistry(local.registry)
            is HomePilotAccountLoadResult.Invalid -> {
                homePilotRegistry = null
                homePilotAccountsMissing = false
                homePilotAccountsInvalid = true
                homePilotAccount = null
                homePilotAuthenticated = false
                homePilotLoginStatus = if (local.backupSaved)
                    "Die lokal gespeicherten Kontendaten sind beschädigt. Die Rohdaten wurden intern gesichert und nicht überschrieben."
                else "Die lokal gespeicherten Kontendaten sind beschädigt. Sie wurden nicht verändert."
            }
            HomePilotAccountLoadResult.Missing -> {
                homePilotRegistry = null
                homePilotAccountsMissing = true
            }
        }
    }

    /**
     * Gleicht die Kontenliste mit ioBroker ab: fehlt sie lokal, wird sie übernommen; sonst gewinnt
     * der neuere Stand (Revision) und wird in die jeweils andere Richtung geschrieben.
     */
    fun syncAccountsWithIoBroker() {
        if (!connected) return
        val local = accountStore.load()
        if (local is HomePilotAccountLoadResult.Invalid) return
        val initial = (local as? HomePilotAccountLoadResult.Loaded)?.registry?.takeIf { it.accounts.isNotEmpty() }
            ?: HomePilotAccountRegistry()
        if (local is HomePilotAccountLoadResult.Missing) homePilotAccountLoading = true
        ioClient.ensureJsonState(HomePilotIoBrokerIds.ACCOUNTS, "HomePilot account registry", initial.toJson()) { json, _, error ->
            homePilotAccountLoading = false
            val remote = json?.let { HomePilotAccountRegistry.fromJson(it) }
            if (error != null || remote == null) {
                if (homePilotRegistry == null || manualAccountImport) {
                    homePilotLoginStatus = "Die Kontenliste in ioBroker ist nicht lesbar: ${error ?: "ungültiges Format"}. Es wurde nichts verändert."
                }
                manualAccountImport = false
                return@ensureJsonState
            }
            when (val current = accountStore.load()) {
                HomePilotAccountLoadResult.Missing -> {
                    if (accountStore.saveInitial(remote)) {
                        homePilotLoginStatus = ""
                        applyLocalRegistry(remote)
                    } else homePilotLoginStatus = "Die Kontenliste konnte nicht lokal gespeichert werden."
                }
                is HomePilotAccountLoadResult.Loaded -> {
                    if (accountStore.mergeRemote(remote)) {
                        accountStore.loadedRegistry()?.let { applyLocalRegistry(it) }
                        if (manualAccountImport) homePilotLoginStatus = "Vorhandene Konten geladen. Du kannst dich jetzt anmelden."
                    } else if (current.registry.accounts.isNotEmpty() && HomePilotDocMerge.isNewer(current.registry, remote)) {
                        ioClient.setJsonState(HomePilotIoBrokerIds.ACCOUNTS, current.registry.toJson()) { ok, writeError ->
                            if (!ok) connectionStatus = "ioBroker verbunden · Konten konnten nicht übertragen werden: $writeError"
                        }
                    } else if (manualAccountImport && current.registry.accounts.isEmpty()) {
                        homePilotLoginStatus = "In ioBroker sind noch keine HomePilot-Konten vorhanden."
                    }
                }
                is HomePilotAccountLoadResult.Invalid -> Unit
            }
            manualAccountImport = false
        }
    }

    fun saveHomePilotRegistry(expectedRevision: Long, next: HomePilotAccountRegistry, onSaved: (Boolean, String?) -> Unit) {
        val error = accountStore.save(expectedRevision, next)
        if (error == null) {
            homePilotRegistry = next
            homePilotAccount?.let { account -> next.find(account.username)?.let { homePilotAccount = it } }
            syncAccountsWithIoBroker()
        }
        onSaved(error == null, error)
    }
    var backgroundDisconnectJob by remember { mutableStateOf<Job?>(null) }
    DisposableEffect(Unit) { onDispose { backgroundDisconnectJob?.cancel(); ioClient.disconnect() } }
    var sharedConfigLoaded by remember { mutableStateOf(false) }
    var sharedConfigRevision by remember { mutableStateOf(0L) }
    var userProfileLoaded by remember { mutableStateOf(false) }
    var userProfileRevision by remember { mutableStateOf(0L) }
    var userProfileSyncToken by remember { mutableIntStateOf(0) }
    /** Unterdrückt Profil-Speicherungen, während ein fremder Stand in die Einstellungen geschrieben wird. */
    var applyingRemoteProfile by remember { mutableStateOf(false) }
    val tileOrderPreferenceKeys = listOf(
        "homeCardOrder", "lightCardOrder", "deviceCardOrder", "roomMenuOrder",
        "roomLampOrder", "roomSwitchOrder", "roomOtherOrder",
        "homeRoomCardOrder", "energyCardOrder", "bambuPrinterOrder",
        "movaDetailOrder", "x20DetailOrder", "eveDetailOrder", TodoStore.MANUAL_ORDER_KEY, "moreMenuOrder"
    )
    fun readLocalTileOrders(): Map<String, List<String>> = tileOrderPreferenceKeys.associateWith { key ->
        prefs.getString(key, "").orEmpty().split("|").filter(String::isNotBlank)
    }
    fun currentUserProfile(revision: Long, updatedAt: Long) = HomePilotUserProfile(
        revision = revision,
        updatedAt = updatedAt,
        favoriteIds = favoriteIds,
        favoriteOrder = favoriteOrder,
        tileOrders = readLocalTileOrders()
    )

    /** Schreibt einen fremden Profilstand (ioBroker oder gekoppeltes Smartphone) in die Oberfläche. */
    fun applyProfileToUi(profile: HomePilotUserProfile): Boolean {
        userProfileRevision = profile.revision
        val ordersToApply = profile.tileOrders.filterKeys { it in tileOrderPreferenceKeys }
        val ordersChanged = ordersToApply.any { (key, order) -> readLocalTileOrders()[key] != order }
        applyingRemoteProfile = true
        try {
            favoriteIds = profile.favoriteIds
            favoriteOrder = profile.favoriteOrder
            prefs.edit().apply {
                putStringSet("favoriteDevices", profile.favoriteIds)
                putString("favoriteOrder", profile.favoriteOrder.joinToString("|"))
                ordersToApply.forEach { (key, order) -> putString(key, order.joinToString("|")) }
                commit()
            }
        } finally {
            applyingRemoteProfile = false
        }
        userProfileLoaded = true
        if (ordersChanged) userProfileSyncToken++
        // Ältere Profile kennen nicht alle Kachel-Reihenfolgen: fehlende werden aus diesem Gerät ergänzt.
        return ordersToApply.size < tileOrderPreferenceKeys.size
    }

    fun syncProfileWithIoBroker() {
        val username = homePilotAccount?.username?.trim().orEmpty()
        if (!connected || username.isBlank()) return
        val profileId = HomePilotIoBrokerIds.profile(username)
        val initial = docStore.profile(username) ?: currentUserProfile(1L, System.currentTimeMillis())
        ioClient.ensureJsonState(profileId, "HomePilot profile: $username", initial.toJson()) { json, _, error ->
            val remote = json?.let { HomePilotUserProfile.fromJson(it) }
            if (error != null || remote == null) {
                connectionStatus = "ioBroker verbunden · Profil-Sync fehlgeschlagen: ${error ?: "ungültiges Profilformat"}"
                return@ensureJsonState
            }
            if (homePilotAccount?.username?.equals(username, ignoreCase = true) != true) return@ensureJsonState
            if (docStore.mergeProfile(username, remote)) {
                docStore.profile(username)?.let { applyProfileToUi(it) }
            } else {
                val local = docStore.profile(username)
                if (local != null && HomePilotDocMerge.isNewer(local, remote)) {
                    ioClient.setJsonState(profileId, local.toJson()) { ok, writeError ->
                        if (!ok) connectionStatus = "ioBroker verbunden · persönliches HomePilot-Profil konnte nicht gespeichert werden: $writeError"
                    }
                }
            }
        }
    }

    /** Lokale Profiländerung: lokal speichern, danach mit ioBroker abgleichen (gekoppelte Smartphones holen sie selbst). */
    fun saveUserProfile() {
        if (!userProfileLoaded || applyingRemoteProfile) return
        val username = homePilotAccount?.username?.trim().orEmpty()
        if (username.isBlank()) return
        val base = docStore.profile(username)
        if (base != null && currentUserProfile(base.revision, base.updatedAt).toJson().toString() == base.toJson().toString()) return
        val next = currentUserProfile(maxOf(base?.revision ?: 0L, userProfileRevision) + 1L, System.currentTimeMillis())
        if (!docStore.putLocalProfile(username, next)) return
        userProfileRevision = next.revision
        syncProfileWithIoBroker()
    }
    // Favorit an/aus – gemeinsam für die Raumansicht (Stern auf der Karte) und den Tab Favoriten.
    val toggleFavorite: (DeviceItem) -> Unit = { item ->
        item.stateId?.let { id ->
            val adding = id !in favoriteIds
            favoriteIds = if (adding) favoriteIds + id else favoriteIds - id
            favoriteOrder = if (adding) (favoriteOrder.filter { it != id } + id) else favoriteOrder.filter { it != id }
            prefs.edit().putStringSet("favoriteDevices", favoriteIds).putString("favoriteOrder", favoriteOrder.joinToString("|")).apply(); saveUserProfile()
        }
    }
    DisposableEffect(userProfileLoaded, connected) {
        val orderListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key in tileOrderPreferenceKeys) saveUserProfile()
        }
        prefs.registerOnSharedPreferenceChangeListener(orderListener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(orderListener) }
    }

    fun currentSharedConfig(revision: Long, updatedAt: Long) = HomePilotSharedConfig(
        revision = revision,
        updatedAt = updatedAt,
        rooms = rooms.filter(String::isNotBlank).distinct().ifEmpty { HomePilotSharedConfig.DEFAULT_ROOMS },
        deviceNames = customNames,
        deviceRooms = deviceRooms,
        deviceKinds = deviceKinds,
        hiddenDeviceItems = hiddenIds + hiddenItems.mapNotNull { it.stateId },
        importedLights = importedLightIds,
        importedDevices = importedDeviceIds,
        guestWifiSsid = guestWifiSsid,
        guestWifiPassword = guestWifiPassword,
        heatingUsers = heatingUsers,
        voiceDefaultRoom = voiceDefaultRoom,
        lightOnBrightness = readLightOnBrightness(prefs).takeIf { it.isNotEmpty() },
        surplusMinWatts = if (prefs.contains("surplusMinWatts")) surplusMinWatts else null,
        surplusMinMinutes = if (prefs.contains("surplusMinMinutes")) surplusMinMinutes else null
    )

    /** Ergänzt Hue-Lampen, die auf einem anderen Gerät übernommen wurden. */
    fun restoreImportedLights() {
        if (!connected) return
        ioClient.discoverSwitches(serverUrl, "hue.0") { found, err ->
            if (err != null) return@discoverSwitches
            val missing = found.filter { item ->
                item.stateId in importedLightIds && item.stateId !in hiddenIds && lights.none { it.stateId == item.stateId }
            }
            if (missing.isNotEmpty()) {
                lights.addAll(missing)
                applyCustomConfig()
                refreshStates(ioClient, serverUrl, devices, lights)
            }
        }
    }

    LightTextWriter.write = { id, value -> ioClient.setTextState(serverUrl, id, value) { _, message -> connectionStatus = message } }

    /** Ergänzt übernommene Tuya-Geräte nach jedem Verbindungsaufbau (die Shelly-Suche leert die Geräteliste). */
    fun restoreImportedDevices() {
        if (!connected || importedDeviceIds.none { it.startsWith("tuya.") }) return
        ioClient.discoverSwitches(serverUrl, "tuya") { found, err ->
            if (err != null) return@discoverSwitches
            val missing = found.filter { item ->
                item.stateId in importedDeviceIds && item.stateId !in hiddenIds && devices.none { it.stateId == item.stateId }
            }
            if (missing.isNotEmpty()) {
                devices.addAll(missing)
                applyCustomConfig()
                refreshStates(ioClient, serverUrl, devices, lights)
            }
        }
    }

    /**
     * Nimmt den Luftreiniger wie die Shelly-Geräte automatisch in die Geräteliste auf (seit 1.62.1): Raum, Name,
     * Favorit und Ausblenden laufen damit wie bei jedem Gerät.
     */
    fun addAirPurifier() {
        ioClient.getObject(AirIds.POWER) { obj, _ ->
            if (obj == null) return@getObject
            if (AirIds.POWER !in hiddenIds && devices.none { it.stateId == AirIds.POWER }) {
                devices.add(DeviceItem("Luftreiniger", "Philips · ioBroker", "device", stateId = AirIds.POWER))
                applyCustomConfig()
                refreshStates(ioClient, serverUrl, devices, lights)
            }
        }
    }

    var onBrightnessUploadToken by remember { mutableIntStateOf(0) }
    /** Schreibt einen fremden Stand der gemeinsamen Konfiguration in die Oberfläche. */
    fun applySharedToUi(shared: HomePilotSharedConfig) {
        sharedConfigRevision = shared.revision
        rooms = shared.rooms.toMutableList()
        customNames = shared.deviceNames
        deviceRooms = shared.deviceRooms
        deviceKinds = shared.deviceKinds
        hiddenIds = shared.hiddenDeviceItems
        val knownHidden = hiddenItems.filter { it.stateId in hiddenIds }
        hiddenItems = knownHidden + (devices + lights).filter { item ->
            item.stateId in hiddenIds && knownHidden.none { it.stateId == item.stateId }
        }
        devices.removeAll { it.stateId in hiddenIds }
        lights.removeAll { it.stateId in hiddenIds }
        // Übernommene Lampen werden nur ergänzt: Entfernen läuft in HomePilot über das Ausblenden.
        val newLights = shared.importedLights - importedLightIds
        importedLightIds = importedLightIds + shared.importedLights
        val newDevices = shared.importedDevices - importedDeviceIds
        importedDeviceIds = importedDeviceIds + shared.importedDevices
        // Ältere Stände ohne Gäste-WLAN überschreiben einen lokal vorhandenen Wert nicht.
        if (shared.guestWifiSsid.isNotBlank() || guestWifiSsid.isBlank()) {
            guestWifiSsid = shared.guestWifiSsid
            guestWifiPassword = shared.guestWifiPassword
        }
        // Ältere Stände ohne das Feld lassen die lokale Auswahl stehen.
        shared.heatingUsers?.let { users ->
            heatingUsers = users
            prefs.edit().putString("heatingUsers", users.sorted().joinToString("|")).apply()
        }
        shared.voiceDefaultRoom?.let { room -> voiceDefaultRoom = room; prefs.edit().putString("voiceDefaultRoom", room).apply() }
        shared.surplusMinWatts?.let { w -> surplusMinWatts = w; prefs.edit().putInt("surplusMinWatts", w).apply() }
        shared.surplusMinMinutes?.let { m -> surplusMinMinutes = m; prefs.edit().putInt("surplusMinMinutes", m).apply() }
        // Einschalthelligkeit (seit 1.50.0) gilt für die Lampe auf allen Handys. Gemeinsame Werte gewinnen;
        // nur lokal vorhandene Werte (z. B. vor dem Update eingestellt) werden danach hochgeladen.
        val localOn = readLightOnBrightness(prefs)
        val sharedOn = shared.lightOnBrightness.orEmpty()
        if (sharedOn.isNotEmpty()) prefs.edit().apply { sharedOn.forEach { (id, pct) -> putInt("lightOnBrightness:$id", pct) } }.apply()
        if (localOn.keys.any { it !in sharedOn }) onBrightnessUploadToken++
        prefs.edit()
            .putString("fritzGuestSsid", guestWifiSsid)
            .putString("fritzGuestPassword", guestWifiPassword)
            .putStringSet("hiddenDevices", hiddenIds)
            .putString("hiddenDeviceItems", writeHiddenItems(hiddenItems))
            .putStringSet("importedLights", importedLightIds)
            .putStringSet("importedDevices", importedDeviceIds)
            .putString("rooms", rooms.joinToString("|"))
            .putString("deviceNames", JSONObject(customNames as Map<*, *>).toString())
            .putString("deviceRooms", JSONObject(deviceRooms as Map<*, *>).toString())
            .putString("deviceKinds", JSONObject(deviceKinds as Map<*, *>).toString())
            .apply()
        applyCustomConfig()
        sharedConfigLoaded = true
        if (newLights.isNotEmpty()) restoreImportedLights()
        if (newDevices.isNotEmpty()) restoreImportedDevices()
    }

    fun syncConfigWithIoBroker() {
        if (!connected) return
        val initial = docStore.config() ?: HomePilotSharedConfig.initialFromLocal(
            rooms = rooms,
            deviceNames = customNames,
            deviceRooms = deviceRooms,
            deviceKinds = deviceKinds,
            hiddenDeviceItems = hiddenIds + hiddenItems.mapNotNull { it.stateId },
            importedLights = importedLightIds
        ).copy(importedDevices = importedDeviceIds)
        ioClient.ensureJsonState(HomePilotIoBrokerIds.CONFIG, "HomePilot shared configuration", initial.toJson()) { json, _, error ->
            val remote = json?.let { HomePilotSharedConfig.fromJson(it) }
            if (error != null || remote == null) {
                connectionStatus = "ioBroker verbunden · HomePilot-Konfiguration nicht synchronisiert: ${error ?: "unbekanntes/ungültiges Format; lokale Daten bleiben unverändert."}"
                return@ensureJsonState
            }
            if (docStore.mergeConfig(remote)) {
                docStore.config()?.let { merged ->
                    applySharedToUi(merged)
                    // Lokal bekannte, im ioBroker-Stand fehlende Lampen werden direkt ergänzt.
                    if (!merged.importedLights.containsAll(importedLightIds) || !merged.importedDevices.containsAll(importedDeviceIds)) {
                        val next = currentSharedConfig(merged.revision + 1L, System.currentTimeMillis())
                        if (docStore.putLocalConfig(next)) {
                            sharedConfigRevision = next.revision
                            ioClient.setJsonState(HomePilotIoBrokerIds.CONFIG, next.toJson()) { _, _ -> }
                        }
                    }
                }
            } else {
                sharedConfigLoaded = true
                val local = docStore.config()
                if (local != null && HomePilotDocMerge.isNewer(local, remote)) {
                    ioClient.setJsonState(HomePilotIoBrokerIds.CONFIG, local.toJson()) { ok, writeError ->
                        if (!ok) connectionStatus = "ioBroker verbunden · HomePilot-Konfiguration konnte nicht gespeichert werden: $writeError"
                    }
                }
            }
        }
    }

    /** Lokale Konfigurationsänderung: lokal speichern, danach mit ioBroker abgleichen. */
    fun saveSharedConfiguration() {
        val base = docStore.config()
        if (base != null && currentSharedConfig(base.revision, base.updatedAt).toJson().toString() == base.toJson().toString()) return
        val next = currentSharedConfig(maxOf(base?.revision ?: 0L, sharedConfigRevision) + 1L, System.currentTimeMillis())
        if (!docStore.putLocalConfig(next)) return
        sharedConfigRevision = next.revision
        syncConfigWithIoBroker()
    }
    // Nur lokal vorhandene Einschalthelligkeiten nach dem Übernehmen eines fremden Stands hochladen.
    LaunchedEffect(onBrightnessUploadToken) { if (onBrightnessUploadToken > 0) { delay(1_500); saveSharedConfiguration() } }
    fun persistRooms() { prefs.edit().putString("rooms", rooms.joinToString("|")).apply(); saveSharedConfiguration() }
    fun persistNames() { prefs.edit().putString("deviceNames", JSONObject(customNames as Map<*, *>).toString()).apply(); saveSharedConfiguration() }
    fun persistDeviceRooms() { prefs.edit().putString("deviceRooms", JSONObject(deviceRooms as Map<*, *>).toString()).apply(); saveSharedConfiguration() }
    fun persistDeviceKinds() { prefs.edit().putString("deviceKinds", JSONObject(deviceKinds as Map<*, *>).toString()).apply(); saveSharedConfiguration() }
    fun persistGuestWifi(ssid: String, password: String) {
        guestWifiSsid = ssid; guestWifiPassword = password
        prefs.edit().putString("fritzGuestSsid", ssid).putString("fritzGuestPassword", password).apply()
        saveSharedConfiguration()
    }
    fun persistSurplus(watts: Int, minutes: Int) {
        surplusMinWatts = watts; surplusMinMinutes = minutes
        prefs.edit().putInt("surplusMinWatts", watts).putInt("surplusMinMinutes", minutes).apply()
        saveSharedConfiguration()
    }
    fun persistVoiceDefaultRoom(room: String) {
        voiceDefaultRoom = room
        prefs.edit().putString("voiceDefaultRoom", room).apply()
        saveSharedConfiguration()
    }
    fun persistHeatingUsers(users: Set<String>) {
        heatingUsers = users
        prefs.edit().putString("heatingUsers", users.sorted().joinToString("|")).apply()
        saveSharedConfiguration()
    }
    fun persistHiddenItems() { prefs.edit().putString("hiddenDeviceItems", writeHiddenItems(hiddenItems)).apply(); saveSharedConfiguration() }

    /**
     * Frühere Versionen konnten bei Hue statt des Ein/Aus-Schalters einen gleichnamigen Nebendatenpunkt
     * (anyOn, allOn, Szene) übernehmen. Solche Lampen werden auf den `on`-Datenpunkt daneben umgestellt;
     * Name, Raum, Art und Favorit wandern mit.
     */
    fun migrateImportedHueLights(found: List<DeviceItem>) {
        val foundIds = found.mapNotNull { it.stateId }.toSet()
        val moves = importedLightIds.filter { it.startsWith("hue.0.") && it !in foundIds }
            .mapNotNull { old -> "${old.substringBeforeLast('.')}.on".takeIf { it in foundIds }?.let { old to it } }
        if (moves.isEmpty()) return
        fun <V> moveKeys(map: Map<String, V>): Map<String, V> = map.toMutableMap().apply {
            moves.forEach { (old, new) -> remove(old)?.let { value -> putIfAbsent(new, value) } }
        }
        customNames = moveKeys(customNames); deviceRooms = moveKeys(deviceRooms); deviceKinds = moveKeys(deviceKinds)
        importedLightIds = importedLightIds - moves.map { it.first }.toSet() + moves.map { it.second }
        favoriteIds = favoriteIds.map { id -> moves.firstOrNull { it.first == id }?.second ?: id }.toSet()
        favoriteOrder = favoriteOrder.map { id -> moves.firstOrNull { it.first == id }?.second ?: id }.distinct()
        prefs.edit()
            .putStringSet("importedLights", importedLightIds)
            .putStringSet("favoriteDevices", favoriteIds)
            .putString("favoriteOrder", favoriteOrder.joinToString("|"))
            .apply()
        persistNames(); persistDeviceRooms(); persistDeviceKinds()
        saveUserProfile()
    }

    /**
     * ToDo-Listen mit ioBroker abgleichen: gemeinsame Liste und persönliche Liste des angemeldeten
     * Kontos, eintragsweise zusammengeführt (neuere Änderung gewinnt, Löschungen bleiben gelöscht).
     */
    fun syncTodosWithIoBroker() {
        val username = homePilotAccount?.username?.trim().orEmpty()
        if (!connected || !homePilotAuthenticated || username.isBlank()) return
        listOf(
            Triple(TodoStore.SHARED_KEY, TodoIoBrokerIds.SHARED, "HomePilot ToDos (gemeinsam)"),
            Triple(TodoStore.userKey(username), TodoIoBrokerIds.user(username), "HomePilot ToDos: $username")
        ).forEach { (key, stateId, displayName) ->
            ioClient.ensureJsonState(stateId, displayName, TodoStore.doc(key).toJson()) { json, _, error ->
                val remote = json?.let { TodoDoc.fromJson(it) }
                if (error != null || remote == null) {
                    connectionStatus = "ioBroker verbunden · ToDo-Abgleich fehlgeschlagen: ${error ?: "ungültiges ToDo-Format"}"
                    return@ensureJsonState
                }
                val (merged, _) = TodoStore.mergeRemote(context, key, remote)
                if (!merged.sameAs(remote)) ioClient.setJsonState(stateId, merged.toJson()) { ok, writeError ->
                    if (!ok) connectionStatus = "ioBroker verbunden · ToDos konnten nicht gespeichert werden: $writeError"
                }
            }
        }
    }

    /** Kompletter Abgleich mit ioBroker: Konten, gemeinsame Konfiguration, eigenes Profil und ToDos. */
    fun syncDocsWithIoBroker() {
        syncAccountsWithIoBroker()
        syncConfigWithIoBroker()
        if (homePilotAuthenticated) {
            syncProfileWithIoBroker()
            syncTodosWithIoBroker()
        }
    }

    /** Nach Anmeldung oder Benutzerwechsel: lokales Profil sofort anwenden, danach abgleichen. */
    fun onHomePilotLoggedIn() {
        userProfileLoaded = false
        userProfileRevision = 0L
        val username = homePilotAccount?.username ?: return
        val local = docStore.profile(username)
        if (local != null) {
            if (applyProfileToUi(local)) saveUserProfile()
        } else {
            userProfileLoaded = true
        }
        syncProfileWithIoBroker()
    }

    fun connectToIoBroker(manualDeviceSearch: Boolean = false) {
        IoBrokerAddress.normalize(serverUrl)?.let { if (it != serverUrl) serverUrl = it }
        prefs.edit().putString("server", serverUrl).apply()
        if (connecting) return
        connecting = true
        connectionStatus = "Verbindung wird aufgebaut …"
        ioClient.connect(serverUrl) { ok, msg ->
            connecting = false
            connected = ok
            ioBrokerAttempted = true
            connectionStatus = if (ok) "WebSocket-Verbindung zu ioBroker hergestellt" else "Verbindung fehlgeschlagen: $msg"
            showConnectionAlert = !ok && homePilotAuthenticated && IoBrokerLogin.problem == null && !msg.contains("unterbrochen", ignoreCase = true) && !msg.contains("Wiederverbindung läuft", ignoreCase = true)
            if (!ok && manualAccountImport) {
                manualAccountImport = false
                homePilotLoginStatus = "Keine Verbindung zu $serverUrl: $msg"
            }
            if (ok) {
                syncDocsWithIoBroker()
                ioClient.inspectAdapterStates(serverUrl, "dreame.0") { movaIds, movaError ->
                    val expectedMovaIds = listOf(
                        "dreame.0.-112285430.status.battery-level",
                        "dreame.0.-112285430.status.status",
                        "dreame.0.-112285430.status.blade-health",
                        "dreame.0.-112285430.status.robot-maintenance-health",
                        "dreame.0.-112285430.remote.mow-zone",
                        "dreame.0.-112285430.remote.pause-mow",
                        "dreame.0.-112285430.remote.stop-mow",
                        "dreame.0.-112285430.remote.start-charge"
                    )
                    if (movaError != null) {
                        connectionStatus = "$connectionStatus · MOVA-Prüfung fehlgeschlagen: $movaError"
                    }
                }
                ioClient.discoverSwitches(serverUrl, "shelly.0") { found, err ->
                    if (err == null) {
                        devices.clear()
                        devices.addAll(found.filter { it.stateId !in hiddenIds })
                        val waterId = "shelly.0.SHPLG-S#6EDB6C#1.Relay0.Switch"
                        val washId = "shelly.0.SHPLG-S#376CC3#1.Relay0.Switch"
                        if (waterId !in hiddenIds && devices.none { it.stateId == waterId }) devices.add(0, DeviceItem("Wasser", "Katzenbrunnen · Wohnzimmer", "plug", false, "", waterId, "shelly.0.SHPLG-S#6EDB6C#1.Relay0.Power", true, room = "Wohnzimmer"))
                        else if (waterId !in hiddenIds) {
                            val wi = devices.indexOfFirst { it.stateId == waterId }
                            if (wi >= 0) devices[wi] = devices[wi].copy(name = "Wasser", subtitle = "Katzenbrunnen · Wohnzimmer", powerId = "shelly.0.SHPLG-S#6EDB6C#1.Relay0.Power", room = "Wohnzimmer")
                        }
                        if (washId !in hiddenIds && devices.none { it.stateId == washId }) devices.add(DeviceItem("Waschmaschine", "Shelly Plug", "plug", false, "", washId, "shelly.0.SHPLG-S#376CC3#1.Relay0.Power", true, room = "Hauswirtschaft"))
                        else if (washId !in hiddenIds) {
                            val wi = devices.indexOfFirst { it.stateId == washId }
                            if (wi >= 0) devices[wi] = devices[wi].copy(name = "Waschmaschine", subtitle = "Shelly Plug", writable = true, powerId = "shelly.0.SHPLG-S#376CC3#1.Relay0.Power", room = "Hauswirtschaft")
                        }
                        applyCustomConfig()
                        refreshStates(ioClient, serverUrl, devices, lights)
                        restoreImportedDevices()
                        addAirPurifier()
                    } else connectionStatus = "$connectionStatus · Shelly-Objektabfrage fehlgeschlagen: $err"
                    if (err != null) addAirPurifier()
                }
                // Eine gemeinsame Meldung, sobald alle Suchen geantwortet haben (seit 1.62.1).
                var openSearches = 2
                var foundNew = false
                val searchErrors = mutableListOf<String>()
                fun searchDone(anyNew: Boolean, error: String? = null) {
                    if (!manualDeviceSearch) return
                    openSearches--
                    foundNew = foundNew || anyNew
                    error?.let { searchErrors += it }
                    if (openSearches > 0) return
                    if (searchErrors.isNotEmpty()) scanResultMessage = searchErrors.joinToString("\n\n")
                    else if (!foundNew) scanResultMessage = "Keine neuen Geräte gefunden."
                }
                ioClient.discoverSwitches(serverUrl, "tuya") { tuyaFound, tuyaErr ->
                    if (manualDeviceSearch) {
                        if (tuyaErr == null) {
                            val existingIds = devices.mapNotNull { it.stateId }.toSet() + hiddenIds
                            val candidates = tuyaFound.filter { it.stateId !in existingIds }
                            discoveredTuyaDevices.clear()
                            discoveredTuyaDevices.addAll(candidates)
                            selectedTuyaIds = emptySet()
                            selectedTuyaRooms = candidates.associate { it.stateId.orEmpty() to (deviceRooms[it.stateId.orEmpty()] ?: "Nicht zugeordnet") }
                            discoveredNames = discoveredNames + candidates.associate { it.stateId.orEmpty() to (customNames[it.stateId.orEmpty()] ?: it.name) }
                            showTuyaImportDialog = candidates.isNotEmpty()
                            searchDone(candidates.isNotEmpty())
                        } else {
                            searchDone(false, "Tuya-Suche fehlgeschlagen: $tuyaErr")
                        }
                    }
                }
                ioClient.discoverSwitches(serverUrl, "hue.0") { found, err ->
                    if (err == null) {
                        migrateImportedHueLights(found)
                        val candidates = found.filter { it.stateId !in hiddenIds && it.stateId !in importedLightIds }
                        if (manualDeviceSearch) {
                            discoveredLights.clear()
                            discoveredLights.addAll(candidates)
                            selectedLightIds = emptySet()
                            discoveredNames = discoveredNames + candidates.associate { it.stateId.orEmpty() to (customNames[it.stateId.orEmpty()] ?: it.name) }
                            showLightImportDialog = candidates.isNotEmpty()
                            searchDone(candidates.isNotEmpty())
                        }
                        // Restore previously selected lights, but never auto-import new ones.
                        lights.clear()
                        lights.addAll(found.filter { it.stateId in importedLightIds && it.stateId !in hiddenIds })
                        applyCustomConfig()
                        refreshStates(ioClient, serverUrl, devices, lights)
                    } else {
                        connectionStatus = "Hue-Suche fehlgeschlagen: $err"
                        searchDone(false, "Hue-Suche fehlgeschlagen: $err")
                    }
                }
            }
        }
    }

    // Lokale Konten sofort laden (Anmeldung auch ohne ioBroker), dann automatisch mit ioBroker verbinden.
    LaunchedEffect(Unit) {
        loadLocalAccounts()
        connectToIoBroker()
    }
    LaunchedEffect(homePilotAuthenticated, homePilotAccount?.username) {
        if (homePilotAuthenticated && homePilotAccount != null) {
            homePilotAccount?.let { TodoStore.setActiveUser(context, it.username, it.displayName) }
            onHomePilotLoggedIn()
            syncTodosWithIoBroker()
        }
    }
    // Lokale ToDo-Änderungen kurz gesammelt an ioBroker übertragen.
    val todoLocalChanges by TodoStore.localChanges.collectAsState()
    LaunchedEffect(todoLocalChanges, connected) {
        if (todoLocalChanges == 0) return@LaunchedEffect
        delay(1_500)
        syncTodosWithIoBroker()
    }
    // Abgleich mit gekoppelten Smartphones im WLAN, solange die App geöffnet ist.
    // Sprachsteuerung (seit 1.48.0): schaltet über dieselben Wege wie die Knöpfe der App.
    val voiceEnv = VoiceEnv(
        context = context, client = ioClient, serverUrl = { serverUrl }, connected = { connected },
        lights = { lights.toList() }, devices = { devices.toList() }, heatingAllowed = { heatingAllowed },
        flood = { floodAlarm to floodKnown }, weatherCity = { weatherCity },
        toggle = { item, value, useOnBrightness ->
            val id = item.stateId
            if (id != null && item.writable) ioClient.setState(serverUrl, id, value) { ok, message ->
                connectionStatus = message
                if (ok) {
                    // Wie der Schalter der App: erst einschalten, dann nach 400 ms die „Helligkeit beim Einschalten“.
                    val brightnessId = item.brightnessId
                    if (value && useOnBrightness && brightnessId != null) Handler(Looper.getMainLooper()).postDelayed({
                        ioClient.setNumericState(serverUrl, brightnessId, brightnessRaw(item, lightOnBrightnessFor(prefs, item).toDouble())) { _, m -> connectionStatus = m }
                    }, 400)
                    ioClient.getState(serverUrl, id) { state, _ -> if (state != null) updateDeviceState(devices, lights, id, state) }
                }
            }
        },
        setNumeric = { _, id, value -> ioClient.setNumericState(serverUrl, id, value) { _, message -> connectionStatus = message } },
        navigate = { tab, room -> if (tab == Tab.HOME) { tabHistory = emptyList(); selectedTab = Tab.HOME; selectedRoom = room } else { selectedRoom = null; navigateTo(tab) } },
        confirm = { _, _, action -> action() },
        onMiss = { alternatives -> recordVoiceMiss(ioClient, alternatives) },
        defaultRoom = { voiceDefaultRoom }
    )
    HomePilotPeerAutoSync(enabled = homePilotAuthenticated && homePilotAccount != null)
    LaunchedEffect(PeerSyncSignals.dataRevision) {
        if (PeerSyncSignals.dataRevision == 0) return@LaunchedEffect
        when (val local = accountStore.load()) {
            is HomePilotAccountLoadResult.Loaded -> if (local.registry != homePilotRegistry) applyLocalRegistry(local.registry)
            else -> Unit
        }
        docStore.config()?.let { shared -> if (shared.revision != sharedConfigRevision || !sharedConfigLoaded) applySharedToUi(shared) }
        homePilotAccount?.username?.let { username ->
            docStore.profile(username)?.let { profile -> if (profile.revision != userProfileRevision) applyProfileToUi(profile) }
        }
        // Von einem Smartphone übernommene Änderungen auch an ioBroker weitergeben.
        syncDocsWithIoBroker()
    }
    // Regelmäßiger Abgleich mit ioBroker, damit Änderungen anderer Geräte auch ohne Neustart ankommen.
    LaunchedEffect(connected) {
        while (connected) {
            delay(30_000)
            syncDocsWithIoBroker()
        }
    }

    val hostActivity = context as? ComponentActivity
    // Seit 1.44.2: Die App trennt ihre eigene ioBroker-Verbindung 1 Minute nach dem Verlassen (Akku).
    // Benachrichtigungen kommen über HomePilotPushService; beim Öffnen wird sofort neu verbunden.
    DisposableEffect(hostActivity, serverUrl) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            when (event) {
                androidx.lifecycle.Lifecycle.Event.ON_STOP -> {
                    backgroundDisconnectJob?.cancel()
                    backgroundDisconnectJob = appScope.launch {
                        delay(BACKGROUND_DISCONNECT_MS)
                        ioClient.disconnect()
                        connected = false
                        connecting = false
                        connectionStatus = "Verbindung im Hintergrund getrennt"
                    }
                }
                androidx.lifecycle.Lifecycle.Event.ON_RESUME -> {
                    backgroundDisconnectJob?.cancel(); backgroundDisconnectJob = null
                    if (!connected && !connecting) connectToIoBroker()
                }
                else -> Unit
            }
        }
        hostActivity?.lifecycle?.addObserver(observer)
        onDispose { hostActivity?.lifecycle?.removeObserver(observer); backgroundDisconnectJob?.cancel() }
    }
    LaunchedEffect(connected, serverUrl) {
        while (connected) {
            delay(8000)
            refreshStates(ioClient, serverUrl, devices, lights)
            ioClient.getState(serverUrl, "shelly.0.SHWT-1#AC5FD3#1.sensor.flood") { alarm, _ ->
                if (alarm != null) {
                    val newlyDetected = alarm && !floodAlarm
                    floodKnown = true
                    floodAlarm = alarm
                    if (newlyDetected) postWaterAlarmNotification(context)
                }
            }
            ioClient.getNumericState(serverUrl, "shelly.0.SHWT-1#AC5FD3#1.sensor.battery") { value ->
                if (value != null) { floodBattery = value.toInt().coerceIn(0, 100); floodBatteryKnown = true }
            }
            ioClient.getNumericState(serverUrl, "shelly.0.SHWT-1#AC5FD3#1.sensor.temperatureC") { value ->
                if (value != null) floodTemperature = value
            }
        }
    }

    /** Login: ioBroker-Adresse übernehmen und Konten von dort laden. */
    fun connectLoginAddress() {
        val url = IoBrokerAddress.normalize(loginAddressInput)
        if (url == null) {
            homePilotLoginStatus = "Bitte eine gültige Adresse eingeben, z. B. 192.168.178.54 oder 192.168.178.54:8084."
            return
        }
        loginAddressInput = url
        homePilotLoginStatus = ""
        manualAccountImport = true
        if (connected && url == serverUrl) {
            syncAccountsWithIoBroker()
            return
        }
        serverUrl = url
        ioClient.disconnect()
        connected = false
        connecting = false
        connectToIoBroker()
    }

    /** Login: Konten und ioBroker-Adresse per QR-Code von einem eingerichteten Smartphone übernehmen. */
    fun scanSetupQrCode() {
        val activity = context as? android.app.Activity
        if (activity == null) {
            homePilotLoginStatus = "Der QR-Scanner kann hier nicht geöffnet werden."
            return
        }
        val options = com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions.Builder()
            .setBarcodeFormats(com.google.mlkit.vision.barcode.common.Barcode.FORMAT_QR_CODE)
            .enableAutoZoom().build()
        runCatching { com.google.mlkit.vision.codescanner.GmsBarcodeScanning.getClient(activity, options).startScan() }
            .onSuccess { task ->
                task.addOnSuccessListener { barcode ->
                    val payload = HomePilotSetupTransfer.parse(barcode.rawValue)
                    when {
                        payload == null ->
                            homePilotLoginStatus = "Dieser QR-Code ist kein gültiger HomePilot-Einrichtungscode oder bereits abgelaufen. Bitte auf dem anderen Smartphone neu erzeugen."
                        !accountStore.replaceEmptyWithImported(payload.registry) ->
                            homePilotLoginStatus = "Auf diesem Smartphone sind bereits Konten vorhanden. Sie wurden nicht überschrieben."
                        else -> {
                            homePilotLoginStatus = "Konten übernommen. Du kannst dich jetzt anmelden."
                            homePilotUsername = ""
                            homePilotPassword = ""
                            applyLocalRegistry(payload.registry)
                            val url = payload.ioBrokerUrl
                            if (url != null && url != serverUrl) {
                                loginAddressInput = url
                                serverUrl = url
                                ioClient.disconnect(); connected = false; connecting = false
                                connectToIoBroker()
                            }
                        }
                    }
                }.addOnCanceledListener {
                    homePilotLoginStatus = ""
                }.addOnFailureListener { error ->
                    homePilotLoginStatus = "QR-Scanner konnte nicht gestartet werden: ${error.message ?: "unbekannter Fehler"}"
                }
            }
            .onFailure { error -> homePilotLoginStatus = "QR-Scanner konnte nicht gestartet werden: ${error.message ?: "unbekannter Fehler"}" }
    }

    val bg = if (dark) DarkBg else LightBg
    val panel = if (dark) Color(0xFF1B2734) else Color.White
    val text = if (dark) DarkText else LightText
    val scheme = if (dark) darkColorScheme(primary = Color(0xFF78B9F3), onPrimary = Color(0xFF0B2A44), secondary = Color(0xFF67D4A5), onSecondary = Color(0xFF0B2A44), background = bg, surface = panel, onSurface = text, onBackground = text, surfaceVariant = Color(0xFF293747), onSurfaceVariant = Color(0xFFB2C1D0),
        // Alle übrigen Material-Standardfarben (sonst Lila/Rosa) auf das HomePilot-Blau abgestimmt.
        primaryContainer = Color(0xFF1F4A6E), onPrimaryContainer = Color(0xFFD6E6F5),
        secondaryContainer = Color(0xFF1F4A6E), onSecondaryContainer = Color(0xFFD6E6F5),
        tertiary = Color(0xFF78B9F3), onTertiary = Color(0xFF0B2A44), tertiaryContainer = Color(0xFF1F4A6E), onTertiaryContainer = Color(0xFFD6E6F5),
        inversePrimary = Blue, surfaceTint = Color(0xFF78B9F3), outline = Color(0xFF52657A), outlineVariant = Color(0xFF34465A),
        surfaceBright = Color(0xFF2E3D4E), surfaceDim = Color(0xFF101923), surfaceContainerLowest = Color(0xFF0C141C), surfaceContainerLow = Color(0xFF16212C),
        surfaceContainer = Color(0xFF1B2734), surfaceContainerHigh = Color(0xFF223040), surfaceContainerHighest = Color(0xFF293747)) else lightColorScheme(primary = Blue, secondary = Green, background = bg, surface = panel, onSurface = text, onBackground = text, surfaceVariant = Color(0xFFE6EDF5), onSurfaceVariant = LightMuted, outline = Color(0xFFCBD5E1),
        // Alle übrigen Material-Standardfarben (sonst Lila/Rosa) auf das HomePilot-Blau abgestimmt.
        primaryContainer = Color(0xFFD6E6F5), onPrimaryContainer = Color(0xFF0B3A5E),
        secondaryContainer = Color(0xFFD6E6F5), onSecondaryContainer = Color(0xFF0B3A5E),
        tertiary = Blue, onTertiary = Color.White, tertiaryContainer = Color(0xFFD6E6F5), onTertiaryContainer = Color(0xFF0B3A5E),
        inversePrimary = Color(0xFF9CCAF0), surfaceTint = Blue, outlineVariant = Color(0xFFDCE4EC),
        surfaceBright = Color.White, surfaceDim = Color(0xFFDCE3EA), surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFF5F8FB),
        surfaceContainer = Color(0xFFEFF3F8), surfaceContainerHigh = Color(0xFFE9EEF4), surfaceContainerHighest = Color(0xFFE3E9F0))

    CompositionLocalProvider(
        LocalDensity provides androidx.compose.ui.unit.Density(LocalDensity.current.density, LocalDensity.current.fontScale * appFontScale),
        // Seit 1.54.0 nur für Admins.
        LocalDiagnosticsEnabled provides (showDiagnostics && homePilotAccount?.role == HomePilotAccount.ADMIN)
    ) {
    MaterialTheme(colorScheme = scheme) {
    HomePilotDialogHost {
        IoBrokerLoginDialog()
        if (showExitDialog) HomePilotDialog(
            onDismissRequest = { showExitDialog = false },
            title = { Text("HomePilot beenden?") },
            text = { Text("Möchtest du HomePilot wirklich beenden?") },
            confirmButton = { TextButton(onClick = { showExitDialog = false; (context as? ComponentActivity)?.finish() }) { Text("Beenden") } },
            dismissButton = { TextButton(onClick = { showExitDialog = false }) { Text("Abbrechen") } }
        )
        Surface(Modifier.fillMaxSize(), color = bg) {
            if (!homePilotAuthenticated || homePilotAccount == null) {
                HomePilotAccountLoginScreen(
                    registry = homePilotRegistry,
                    accountsInvalid = homePilotAccountsInvalid,
                    username = homePilotUsername, onUsername = { homePilotUsername = it },
                    password = homePilotPassword, onPassword = { homePilotPassword = it },
                    passwordConfirmation = homePilotPasswordConfirmation, onPasswordConfirmation = { homePilotPasswordConfirmation = it },
                    displayName = homePilotDisplayName, onDisplayName = { homePilotDisplayName = it },
                    loading = homePilotAccountLoading || (homePilotRegistry == null && !homePilotAccountsInvalid && (connecting || !ioBrokerAttempted)) || manualAccountImport,
                    status = homePilotLoginStatus,
                    ioBrokerAddress = loginAddressInput, onIoBrokerAddress = { loginAddressInput = it },
                    onConnectAddress = { connectLoginAddress() },
                    onScanSetupQr = { scanSetupQrCode() },
                    onLogin = {
                        val registry = homePilotRegistry
                        val password = homePilotPassword.toCharArray()
                        try {
                            if (registry == null) homePilotLoginStatus = "Kontenliste noch nicht verfügbar."
                            else if (registry.accounts.isEmpty()) {
                                val next = registry.createInitialAdmin(homePilotUsername, homePilotDisplayName, password)
                                saveHomePilotRegistry(registry.revision, next) { saved, error ->
                                    if (saved) {
                                        val admin = next.accounts.first()
                                        homePilotAccount = admin; homePilotAuthenticated = true
                                        prefs.edit().putString("homePilotRememberedUsername", admin.username).apply()
                                        homePilotPassword = ""; homePilotPasswordConfirmation = ""; homePilotLoginStatus = ""
                                    } else homePilotLoginStatus = "Administrator konnte nicht angelegt werden: " + error
                                }
                            } else {
                                val account = registry.authenticate(homePilotUsername, password)
                                if (account == null) homePilotLoginStatus = "HomePilot-Benutzername oder Passwort falsch."
                                else {
                                    homePilotAccount = account; homePilotAuthenticated = true
                                    prefs.edit().putString("homePilotRememberedUsername", account.username).apply()
                                    homePilotPassword = ""; homePilotLoginStatus = ""
                                    connectionStatus = "HomePilot angemeldet: " + account.displayName
                                }
                            }
                        } catch (e: Exception) {
                            homePilotLoginStatus = e.message ?: "Anmeldung fehlgeschlagen."
                        } finally {
                            password.fill('\u0000')
                        }
                    }
                )
            } else Column(Modifier.fillMaxSize()) {
                Column(
                    Modifier.weight(1f).fillMaxWidth().statusBarsPadding()
                        .pointerInput(selectedTab, selectedRoom) {
                            var horizontalDrag = 0f
                            detectHorizontalDragGestures(
                                onHorizontalDrag = { change, dragAmount ->
                                    horizontalDrag += dragAmount
                                    change.consume()
                                },
                                onDragEnd = {
                                    val mainTabs = bottomTabs
                                    val currentIndex = mainTabs.indexOf(selectedTab)
                                    if (selectedRoom == null && currentIndex >= 0 && kotlin.math.abs(horizontalDrag) > 80f) {
                                        val targetIndex = (currentIndex + if (horizontalDrag < 0) 1 else -1)
                                            .coerceIn(0, mainTabs.lastIndex)
                                        if (targetIndex != currentIndex) navigateTo(mainTabs[targetIndex])
                                    }
                                },
                                onDragCancel = { horizontalDrag = 0f }
                            )
                        }
                ) {
                    // Kopfbereich bleibt beim Scrollen stehen; nur der Inhalt darunter scrollt.
                    Box(Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 8.dp)) {
                        Header(dark = dark, text = text, connected = connected, status = connectionStatus, showBack = selectedTab != Tab.HOME || selectedRoom != null, onBack = { navigateBack() }, onVoice = { VoiceLaunch.request() })
                    }
                    Column(
                        Modifier.weight(1f).fillMaxWidth()
                            // Seit 1.45.2: jede Seite öffnet oben (eigene Scroll-Position je Seite/Raum).
                            .verticalScroll(remember(selectedTab, selectedRoom) { androidx.compose.foundation.ScrollState(0) })
                            .padding(start = 18.dp, end = 18.dp, top = 4.dp, bottom = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                    if (showDemoNotice) {
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                                .background(if (dark) Color(0xFF47391C) else Color(0xFFFFF1D2))
                                .clickable { showDemoNotice = false }.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(9.dp)
                        ) {
                            Icon(Icons.Default.Info, null, tint = Color(0xFFB7791F), modifier = Modifier.size(19.dp))
                            Column(Modifier.weight(1f)) {
                                Text("VORSCHAU-MODUS", fontWeight = FontWeight.Bold, fontSize = 12.sp, color = if (dark) Color(0xFFFFD78A) else Color(0xFF80520A))
                                Text("Beispieldaten · Tippen zum Ausblenden", fontSize = 12.sp, color = if (dark) Color(0xFFFFE7B0) else Color(0xFF80520A))
                            }
                            Icon(Icons.Default.Close, null, tint = Color(0xFFB7791F), modifier = Modifier.size(18.dp))
                        }
                    }
                    Column(
                        Modifier.fillMaxWidth().graphicsLayer { alpha = pageAlpha.value },
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                    key(displayedTab, homePilotAccount?.username, userProfileSyncToken) {
                    when (displayedTab) {
                        Tab.HOME -> HomeScreen(rooms, lights, devices, floodAlarm, floodBattery, floodKnown, floodBatteryKnown, panel, text, selectedRoom, searchQuery, weatherCity, serverUrl, connected, ioClient, purifierName = customNames[AirIds.POWER] ?: "Luftreiniger", purifierRoom = airRoom(deviceRooms[AirIds.POWER], rooms).takeIf { AirIds.POWER !in hiddenIds }, favoriteIds = favoriteIds, onToggleFavorite = toggleFavorite, onOpenMova = { selectedTab = Tab.MOVA }, onOpenRoidmi = { selectedTab = Tab.ROIDMI }, onOpenX20Plus = { selectedTab = Tab.X20PLUS }, onSearch = { searchQuery = it }, onSelectRoom = { selectedRoom = it.takeIf { room -> room.isNotBlank() } }, onOpenRoom = { room -> selectedRoom = room }, onTab = { navigateTo(it) }, onEditDevice = { item -> editDevice = item; editName = item.name; editRoom = item.room; editKind = deviceKinds[item.stateId] ?: item.kind }, onSetNumeric = { item, id, value -> ioClient.setNumericState(serverUrl, id, value) { ok, message -> connectionStatus = message } }, onToggle = { item, value ->
                            val id = item.stateId
                            if (id != null && item.writable) ioClient.setState(serverUrl, id, value) { ok, message ->
                                connectionStatus = message
                                if (ok) ioClient.getState(serverUrl, id) { state, err ->
                                    if (state != null) updateDeviceState(devices, lights, id, state)
                                    if (err != null) connectionStatus = err
                                }
                            }
                        })
                        Tab.MOVA -> MovaDetailScreen(serverUrl, connected, ioClient, panel, text) { selectedTab = Tab.HOME }
                        Tab.ROIDMI -> RoidmiDetailScreen(serverUrl, connected, ioClient, panel, text) { selectedTab = Tab.HOME }
                        Tab.X20PLUS -> X20PlusDetailScreen(serverUrl, connected, ioClient, panel, text) { selectedTab = Tab.HOME }
                        Tab.BAMBU -> BambuScreen(serverUrl, connected, ioClient, panel, text, showDiagnostics && homePilotAccount?.role == HomePilotAccount.ADMIN, bambuHomeSignal)
                        Tab.TODO -> TodoScreen(panel, text)
                        Tab.FRITZBOX -> FritzBoxScreen(serverUrl, connected, ioClient, panel, text, guestWifiSsid, guestWifiPassword) { selectedTab = Tab.HOME }
                        Tab.LIGHTS -> LightsScreen(lights, rooms, panel, text, connected, selectedRoom, onSelectRoom = { selectedRoom = it },
                            onEditDevice = { item -> editDevice = item; editName = item.name; editRoom = item.room; editKind = deviceKinds[item.stateId] ?: item.kind },
                            onSetNumeric = { item, id, value -> ioClient.setNumericState(serverUrl, id, value) { ok, message -> connectionStatus = message } },
                            onSetDefaultBrightness = { item, percent -> prefs.edit().putInt("lightOnBrightness:" + (item.stateId ?: item.name), percent).apply(); saveSharedConfiguration() },
                            defaultBrightness = { item -> lightOnBrightnessFor(prefs, item) },
                            onToggle = { item, value ->
                            val id = item.stateId
                            if (id != null && item.writable) {
                                if (value && item.brightnessId != null) {
                                    // Switch the lamp on first. Many Hue lights reset brightness
                                    // during power-on, so applying brightness before this command
                                    // can be overwritten by the lamp itself.
                                    ioClient.setState(serverUrl, id, true) { ok, message ->
                                        connectionStatus = message
                                        if (ok) {
                                            val percent = lightOnBrightnessFor(prefs, item)
                                            Handler(Looper.getMainLooper()).postDelayed({
                                                ioClient.setNumericState(serverUrl, item.brightnessId, brightnessRaw(item, percent.toDouble())) { brightnessOk, brightnessMessage ->
                                                    connectionStatus = brightnessMessage
                                                    if (brightnessOk) {
                                                        ioClient.getState(serverUrl, id) { state, err ->
                                                            if (state != null) updateDeviceState(devices, lights, id, state)
                                                            if (err != null) connectionStatus = err
                                                        }
                                                    }
                                                }
                                            }, 400)
                                        }
                                    }
                                } else {
                                    ioClient.setState(serverUrl, id, value) { ok, message ->
                                        connectionStatus = message
                                        if (ok) ioClient.getState(serverUrl, id) { state, err -> if (state != null) updateDeviceState(devices, lights, id, state); if (err != null) connectionStatus = err }
                                    }
                                }
                            }
                        })
                        Tab.DEVICES -> DevicesScreen(devices, rooms, panel, text, connected, selectedRoom, onSelectRoom = { selectedRoom = it },
                            onEditDevice = { item -> editDevice = item; editName = item.name; editRoom = item.room; editKind = deviceKinds[item.stateId] ?: item.kind },
                            onToggle = { item, value ->
                                val id = item.stateId
                                if (id != null && item.writable) ioClient.setState(serverUrl, id, value) { ok, message ->
                                    connectionStatus = message
                                    if (ok) ioClient.getState(serverUrl, id) { state, err ->
                                        if (state != null) updateDeviceState(devices, lights, id, state)
                                        if (err != null) connectionStatus = err
                                    }
                                }
                            })
                        Tab.SAFETY -> SafetyScreen(floodAlarm, floodBattery, floodBatteryKnown, panel, text, floodKnown, floodTemperature)
                        Tab.FAVORITES -> FavoritesScreen(devices + lights, favoriteIds, favoriteOrder, panel, text,
                            onToggle = toggleFavorite,
                            onMove = { id, delta ->
                                val current = favoriteOrder.filter { it in favoriteIds } + (favoriteIds - favoriteOrder.toSet()).sorted()
                                val index = current.indexOf(id)
                                val target = (index + delta).coerceIn(0, current.lastIndex)
                                if (index >= 0 && target != index) {
                                    val mutable = current.toMutableList()
                                    val moved = mutable.removeAt(index)
                                    mutable.add(target, moved)
                                    favoriteOrder = mutable
                                    prefs.edit().putString("favoriteOrder", favoriteOrder.joinToString("|")).apply(); saveUserProfile()
                                }
                            },
                            onSwitch = { item, value ->
                                item.stateId?.takeIf { item.writable }?.let { id ->
                                    ioClient.setState(serverUrl, id, value) { ok, message ->
                                        connectionStatus = message
                                        if (ok) ioClient.getState(serverUrl, id) { state, _ -> if (state != null) updateDeviceState(devices, lights, id, state) }
                                    }
                                }
                            },
                            onSetNumeric = { _, id, value -> ioClient.setNumericState(serverUrl, id, value) { _, message -> connectionStatus = message } },
                            onEdit = { item -> editDevice = item; editName = item.name; editRoom = item.room; editKind = deviceKinds[item.stateId] ?: item.kind })
                        Tab.ENERGY -> EnergyScreen(devices + lights, energyPrice, onPrice = { energyPrice = it; prefs.edit().putString("energyPrice", it).apply() }, panel, text, connected, ioClient, onBattery = { navigateTo(Tab.BATTERY) })
                        Tab.BATTERY -> SenecBatteryScreen(connected, ioClient, panel, text)
                        Tab.AIR -> AirScreen(serverUrl, connected, ioClient, panel, text, customNames[AirIds.POWER] ?: "Luftreiniger", airRoom(deviceRooms[AirIds.POWER], rooms),
                            onEdit = devices.firstOrNull { it.stateId == AirIds.POWER }?.let { item -> { editDevice = item; editName = item.name; editRoom = item.room; editKind = deviceKinds[item.stateId] ?: item.kind } })
                        Tab.DEVICE_HEALTH -> DeviceHealthScreen(devices + lights, connected, connectionStatus, floodBattery, floodBatteryKnown, panel, text)
                        Tab.MORE -> MoreScreen(serverUrl, connected, ioClient, panel, text, heatingAllowed, onTab = { navigateTo(it) })
                        Tab.MEDIA -> SofabatonScreen(serverUrl, connected, ioClient, panel, text)
                        Tab.VOICE_HELP -> VoiceHelpScreen(panel, text, heatingAllowed, ioClient, connected, homePilotAccount?.role == HomePilotAccount.ADMIN, voiceDefaultRoom)
                        Tab.HEATING -> if (heatingAllowed) HeatingScreen(serverUrl, connected, ioClient, panel, text) else Text("Die Heizung ist für dieses Konto nicht freigegeben.", color = text)
                        Tab.ROOMS -> RoomsScreen(rooms, devices, lights, panel, text, connected = connected,
                            onToggle = { item, value ->
                                val id = item.stateId
                                if (id != null && item.writable) {
                                    if (value && item.kind == "light" && item.brightnessId != null) {
                                        ioClient.setState(serverUrl, id, true) { ok, message ->
                                            connectionStatus = message
                                            if (ok) {
                                                val percent = lightOnBrightnessFor(prefs, item)
                                                Handler(Looper.getMainLooper()).postDelayed({
                                                    ioClient.setNumericState(serverUrl, item.brightnessId, brightnessRaw(item, percent.toDouble())) { brightnessOk, brightnessMessage ->
                                                        connectionStatus = brightnessMessage
                                                        if (brightnessOk) ioClient.getState(serverUrl, id) { state, err -> if (state != null) updateDeviceState(devices, lights, id, state); if (err != null) connectionStatus = err }
                                                    }
                                                }, 400)
                                            }
                                        }
                                    } else ioClient.setState(serverUrl, id, value) { ok, message ->
                                        connectionStatus = message
                                        if (ok) ioClient.getState(serverUrl, id) { state, err -> if (state != null) updateDeviceState(devices, lights, id, state); if (err != null) connectionStatus = err }
                                    }
                                }
                            },
                            onSetNumeric = { item, id, value -> ioClient.setNumericState(serverUrl, id, value) { _, message -> connectionStatus = message } },
                            onSetDefaultBrightness = { item, percent -> prefs.edit().putInt("lightOnBrightness:" + (item.stateId ?: item.name), percent).apply(); saveSharedConfiguration() },
                            defaultBrightness = { item -> lightOnBrightnessFor(prefs, item) },
                            onSelectRoom = { selectedRoom = it }, onAddRoom = { roomNameInput = ""; showRoomDialog = true },
                            onRenameRoom = { old, new -> if (new.isNotBlank() && new !in rooms) {
                                // Zuordnungen mitnehmen, sonst stünden die Geräte nach dem nächsten Verbinden wieder im alten Raum.
                                deviceRooms = deviceRooms.mapValues { (_, room) -> if (room == old) new.trim() else room } + (devices + lights).filter { it.room == old }.mapNotNull { it.stateId }.associateWith { new.trim() }
                                rooms = rooms.map { if (it == old) new.trim() else it }.toMutableList(); persistRooms(); persistDeviceRooms(); devices.indices.forEach { i -> if (devices[i].room == old) devices[i] = devices[i].copy(room = new.trim()) }; lights.indices.forEach { i -> if (lights[i].room == old) lights[i] = lights[i].copy(room = new.trim()) } } },
                            selectedRoom = selectedRoom, onEditDevice = { item -> editDevice = item; editName = item.name; editRoom = item.room; editKind = deviceKinds[item.stateId] ?: item.kind },
                            hiddenItems = hiddenItems,
                            onShowHidden = { showHiddenDevices = true },
                            onRequestDeleteRoom = { room -> confirmDeleteRoom = room })
                        Tab.SETTINGS -> SettingsScreen(dark, onDark = { dark = it }, panel, text, fontScale = appFontScale, onFontScale = { appFontScale = it; prefs.edit().putFloat("appFontScale", it).apply() }, showDiagnostics = showDiagnostics, onShowDiagnostics = { showDiagnostics = it; prefs.edit().putBoolean("showDiagnostics", it).apply() }, expandedSetting = expandedSettingsSection, onExpandedSettingChange = { expandedSettingsSection = it }, showUpdateCard = showUpdateCard, onUpdateCardShown = { showUpdateCard = false }, onBack = { navigateBack() },
                            serverUrl = serverUrl, onServerUrl = { serverUrl = it },
                            weatherCity = weatherCity, onWeatherCity = { weatherCity = it; prefs.edit().putString("weatherCity", it).apply() },
                            status = connectionStatus, connected = connected,
                            onConnect = { IoBrokerLogin.retryNow(); connectToIoBroker(manualDeviceSearch = false) },
                            onSearchDevices = { if (connected) connectToIoBroker(manualDeviceSearch = true) else { connectionStatus = "Bitte zuerst die ioBroker-Verbindung herstellen."; showConnectionAlert = true } },
                            onOpenLights = { navigateTo(Tab.LIGHTS) }, onOpenDevices = { navigateTo(Tab.DEVICES) }, onOpenEnergy = { navigateTo(Tab.ENERGY) }, onOpenRooms = { navigateTo(Tab.ROOMS) }, rooms = rooms, onChooseRoom = { room -> selectedRoom = room; navigateTo(Tab.ROOMS) }, onOpenHealth = { navigateTo(Tab.DEVICE_HEALTH) }, onShowHidden = { showHiddenDevices = true }, guestWifiSsid = guestWifiSsid, guestWifiPassword = guestWifiPassword, onGuestWifi = { ssid, pwd -> persistGuestWifi(ssid, pwd) }, heatingUsers = heatingUsers, onHeatingUsers = { persistHeatingUsers(it) }, voiceDefaultRoom = voiceDefaultRoom, onVoiceDefaultRoom = { persistVoiceDefaultRoom(it) }, surplusWatts = surplusMinWatts, surplusMinutes = surplusMinMinutes, onSurplus = { w, m -> persistSurplus(w, m) }, homePilotAccount = homePilotAccount, homePilotAccounts = homePilotRegistry?.accounts ?: emptyList(), onHomePilotSwitch = { userProfileLoaded = false; userProfileRevision = 0L; prefs.edit().remove("homePilotRememberedUsername").apply(); homePilotAuthenticated = false; homePilotAccount = null; homePilotPassword = ""; homePilotUsername = ""; connectionStatus = "Bitte mit deinem HomePilot-Konto anmelden." }, onAddHomePilotAccount = { uname, display, pwd, role -> val reg = homePilotRegistry; val actor = homePilotAccount; if (reg != null && actor != null) try { val next = reg.addAccount(actor, uname, display, pwd.toCharArray(), role); saveHomePilotRegistry(reg.revision, next) { ok, err -> connectionStatus = if (ok) "HomePilot-Benutzer angelegt." else "Fehler: $err" } } catch (e: Exception) { connectionStatus = e.message ?: "Benutzer konnte nicht angelegt werden." } }, onResetHomePilotPassword = { uname, pwd -> val reg = homePilotRegistry; val actor = homePilotAccount; if (reg != null && actor != null) try { val next = reg.resetPassword(actor, uname, pwd.toCharArray()); saveHomePilotRegistry(reg.revision, next) { ok, err -> connectionStatus = if (ok) "Passwort zurückgesetzt." else "Fehler: $err" } } catch (e: Exception) { connectionStatus = e.message ?: "Passwort konnte nicht geändert werden." } }, onDeleteHomePilotAccount = { uname -> val reg = homePilotRegistry; val actor = homePilotAccount; if (reg != null && actor != null) try { val next = reg.deleteAccount(actor, uname); saveHomePilotRegistry(reg.revision, next) { ok, err -> connectionStatus = if (ok) "Benutzer gelöscht." else "Fehler: $err" } } catch (e: Exception) { connectionStatus = e.message ?: "Benutzer konnte nicht gelöscht werden." } })
                    }
                    }
                    }
                    if (showBatteryOptimizationDialog) HomePilotDialog(
                        onDismissRequest = { showBatteryOptimizationDialog = false; prefs.edit().putBoolean("batteryHintShown", true).apply() },
                        title = { Text("HomePilot im Hintergrund erlauben") },
                        text = { Text("Damit die ioBroker-Verbindung beim kurzen Wechsel zu anderen Apps bestehen bleibt, sollte Android HomePilot nicht durch Akkuoptimierung oder App-Pausierung einschränken. Öffne die App-Einstellungen und stelle Akku auf „Uneingeschränkt“ bzw. deaktiviere „App-Aktivität bei Nichtbenutzung pausieren“.") },
                        confirmButton = { TextButton(onClick = { showBatteryOptimizationDialog = false; prefs.edit().putBoolean("batteryHintShown", true).apply(); openBatterySettings(context) }) { Text("Einstellungen öffnen") } },
                        dismissButton = { TextButton(onClick = { showBatteryOptimizationDialog = false; prefs.edit().putBoolean("batteryHintShown", true).apply() }) { Text("Später") } }
                    )
                    if (showConnectionAlert) HomePilotDialog(
                        onDismissRequest = { showConnectionAlert = false },
                        icon = { Icon(Icons.Default.WifiOff, null, tint = Color(0xFFD97706)) },
                        title = { Text("Keine Verbindung zu ioBroker") },
                        text = { Text("HomePilot konnte keine Verbindung herstellen. Bitte prüfe, ob ioBroker läuft, die Serveradresse in den Einstellungen stimmt und dein Smartphone eine Verbindung zum Heimnetz hat. Wenn du von unterwegs zugreifst, aktiviere WireGuard bitte selbst und tippe danach auf „Erneut versuchen“.\n\nDetails: $connectionStatus") },
                        confirmButton = {
                            TextButton(onClick = { showConnectionAlert = false; IoBrokerLogin.retryNow(); connectToIoBroker() }) { Text("Erneut versuchen") }
                        },
                        dismissButton = {
                            TextButton(onClick = { showConnectionAlert = false; navigateTo(Tab.SETTINGS) }) { Text("Einstellungen prüfen") }
                        }
                    )
                    if (showRoomDialog) HomePilotDialog(onDismissRequest = { showRoomDialog = false }, title = { Text("Raum hinzufügen") }, text = { OutlinedTextField(value = roomNameInput, onValueChange = { roomNameInput = it }, label = { Text("Raumname") }, singleLine = true, trailingIcon = { InputConfirmIcon() }) }, confirmButton = { TextButton(onClick = { val n = roomNameInput.trim(); if (n.isNotBlank() && n !in rooms) { rooms = (rooms.filterNot { it == "Nicht zugeordnet" } + n + "Nicht zugeordnet").toMutableList(); persistRooms() }; showRoomDialog = false }) { Text("Hinzufügen") } }, dismissButton = { TextButton(onClick = { showRoomDialog = false }) { Text("Abbrechen") } })
                    if (editDevice != null) HomePilotDialog(onDismissRequest = { editDevice = null }, title = { Row(verticalAlignment = Alignment.CenterVertically) { Text("Gerät bearbeiten", modifier = Modifier.weight(1f)); IconButton(onClick = { editDevice?.stateId?.let { id -> favoriteIds = if (id in favoriteIds) favoriteIds - id else favoriteIds + id; prefs.edit().putStringSet("favoriteDevices", favoriteIds).apply(); saveUserProfile() } }) { Icon(Icons.Default.Star, "Favorit", tint = if (editDevice?.stateId in favoriteIds) Blue else MaterialTheme.colorScheme.onSurfaceVariant) } } }, text = { Column(Modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) { editDevice?.stateId?.let { Text("Datenpunkt: $it", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp) };
                OutlinedTextField(value = editName, onValueChange = { editName = it }, label = { Text("Gerätename") }, singleLine = true, trailingIcon = { InputConfirmIcon() })
                Text("Gerätetyp")
                Box {
                    OutlinedButton(onClick = { editKindExpanded = true }, modifier = Modifier.fillMaxWidth()) {
                        Text(editableDeviceKinds.firstOrNull { it.second == editKind }?.first ?: "Sonstiges", modifier = Modifier.weight(1f), textAlign = TextAlign.Start)
                        Icon(Icons.Default.ArrowDropDown, contentDescription = null)
                    }
                    DropdownMenu(expanded = editKindExpanded, onDismissRequest = { editKindExpanded = false }, modifier = Modifier.heightIn(max = 260.dp)) {
                        editableDeviceKinds.forEach { (label, kind) ->
                            DropdownMenuItem(text = { Text(label) }, onClick = { editKind = kind; editKindExpanded = false })
                        }
                    }
                }
                Text("Raum")
                Box {
                    OutlinedButton(onClick = { editRoomExpanded = true }, modifier = Modifier.fillMaxWidth()) {
                        Text(editRoom, modifier = Modifier.weight(1f), textAlign = TextAlign.Start)
                        Icon(Icons.Default.ArrowDropDown, contentDescription = null)
                    }
                    DropdownMenu(expanded = editRoomExpanded, onDismissRequest = { editRoomExpanded = false }, modifier = Modifier.heightIn(max = 300.dp)) {
                        rooms.forEach { room ->
                            DropdownMenuItem(text = { Text(room) }, onClick = { editRoom = room; editRoomExpanded = false })
                        }
                    }
                }
            } }, confirmButton = { TextButton(onClick = { val item = editDevice!!; val id = item.stateId; if (id != null) { customNames = customNames.toMutableMap().apply { put(id, editName.trim().ifBlank { item.name }) }; deviceRooms = deviceRooms.toMutableMap().apply { put(id, editRoom) }; deviceKinds = deviceKinds.toMutableMap().apply { put(id, editKind) }; persistNames(); persistDeviceRooms(); persistDeviceKinds(); val di = devices.indexOfFirst { it.stateId == id }; if (di >= 0) devices[di] = devices[di].copy(name = customNames[id] ?: item.name, room = editRoom, kind = editKind); val li = lights.indexOfFirst { it.stateId == id }; if (li >= 0) lights[li] = lights[li].copy(name = customNames[id] ?: item.name, room = editRoom, kind = editKind) }; editDevice = null }) { Text("Speichern") } }, dismissButton = { Row { TextButton(onClick = { confirmRemoveDevice = editDevice; editDevice = null }) { Text("Aus HomePilot entfernen") }; TextButton(onClick = { editDevice = null }) { Text("Abbrechen") } } })
                    if (confirmRemoveDevice != null) HomePilotDialog(
                        onDismissRequest = { confirmRemoveDevice = null },
                        title = { Text("Gerät entfernen?") },
                        text = { Text("${confirmRemoveDevice?.name} wird aus HomePilot ausgeblendet. In ioBroker bleibt das Gerät unverändert und kann später wieder eingeblendet werden.") },
                        confirmButton = { TextButton(onClick = {
                            val item = confirmRemoveDevice!!; val id = item.stateId
                            if (id != null) {
                                hiddenIds = hiddenIds + id
                                prefs.edit().putStringSet("hiddenDevices", hiddenIds).apply()
                                hiddenItems = (hiddenItems.filterNot { it.stateId == id } + item)
                                persistHiddenItems()
                                devices.removeAll { it.stateId == id }; lights.removeAll { it.stateId == id }
                            }
                            confirmRemoveDevice = null
                        }) { Text("Entfernen") } },
                        dismissButton = { TextButton(onClick = { confirmRemoveDevice = null }) { Text("Abbrechen") } }
                    )
                    if (confirmDeleteRoom != null) HomePilotDialog(
                        onDismissRequest = { confirmDeleteRoom = null },
                        title = { Text("Raum löschen?") },
                        text = { Text("Der Raum ${confirmDeleteRoom} wird gelöscht. Die Geräte bleiben erhalten und werden ‘Nicht zugeordnet’.") },
                        confirmButton = { TextButton(onClick = { val room = confirmDeleteRoom; if (room != null) {
                            rooms = (rooms.filterNot { it == room } + if ("Nicht zugeordnet" !in rooms) listOf("Nicht zugeordnet") else emptyList()).toMutableList(); persistRooms()
                            devices.indices.forEach { i -> if (devices[i].room == room) { devices[i] = devices[i].copy(room = "Nicht zugeordnet"); devices[i].stateId?.let { id -> deviceRooms = deviceRooms.toMutableMap().apply { put(id, "Nicht zugeordnet") } } } }
                            lights.indices.forEach { i -> if (lights[i].room == room) { lights[i] = lights[i].copy(room = "Nicht zugeordnet"); lights[i].stateId?.let { id -> deviceRooms = deviceRooms.toMutableMap().apply { put(id, "Nicht zugeordnet") } } } }; persistDeviceRooms()
                        }; confirmDeleteRoom = null }) { Text("Raum löschen") } },
                        dismissButton = { TextButton(onClick = { confirmDeleteRoom = null }) { Text("Abbrechen") } }
                    )
                    if (scanResultMessage != null) HomePilotDialog(
                        onDismissRequest = { scanResultMessage = null },
                        title = { Text("Gerätesuche") },
                        text = { Text(scanResultMessage ?: "") },
                        confirmButton = { TextButton(onClick = { scanResultMessage = null }) { Text("OK") } }
                    )
                    if (showTuyaImportDialog) HomePilotDialog(
                        onDismissRequest = { showTuyaImportDialog = false },
                        title = { Text("Tuya-Geräte auswählen") },
                        text = {
                            Column(Modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text("Wähle die Tuya-Geräte aus und ordne jedes Gerät direkt einem Raum zu. Die Auswahl wird erst nach Bestätigung übernommen.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
                                discoveredTuyaDevices.forEach { item ->
                                    val id = item.stateId.orEmpty()
                                    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                                        Row(Modifier.fillMaxWidth().clickable {
                                            selectedTuyaIds = if (id in selectedTuyaIds) selectedTuyaIds - id else selectedTuyaIds + id
                                        }, verticalAlignment = Alignment.CenterVertically) {
                                            Checkbox(checked = id in selectedTuyaIds, onCheckedChange = { checked ->
                                                selectedTuyaIds = if (checked) selectedTuyaIds + id else selectedTuyaIds - id
                                            })
                                            Column(Modifier.weight(1f)) {
                                                OutlinedTextField(value = discoveredNames[id] ?: item.name, onValueChange = { discoveredNames = discoveredNames + (id to it) }, label = { Text("Gerätename") }, singleLine = true, modifier = Modifier.fillMaxWidth(), trailingIcon = { InputConfirmIcon() })
                                                Text(id, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 9.sp)
                                            }
                                        }
                                        TextButton(onClick = {
                                            hiddenIds = hiddenIds + id
                                            prefs.edit().putStringSet("hiddenDevices", hiddenIds).apply()
                                            hiddenItems = hiddenItems.filterNot { it.stateId == id } + item.copy(name = discoveredNames[id]?.trim().orEmpty().ifBlank { item.name }, room = selectedTuyaRooms[id] ?: "Nicht zugeordnet")
                                            persistHiddenItems()
                                            discoveredTuyaDevices.removeAll { it.stateId == id }
                                            selectedTuyaIds = selectedTuyaIds - id
                                        }) { Text("Ausblenden") }
                                        var roomMenuExpanded by remember(id) { mutableStateOf(false) }
                                        OutlinedButton(onClick = { roomMenuExpanded = true }, modifier = Modifier.fillMaxWidth()) {
                                            Text("Raum: ${selectedTuyaRooms[id] ?: "Nicht zugeordnet"}")
                                        }
                                        DropdownMenu(expanded = roomMenuExpanded, onDismissRequest = { roomMenuExpanded = false }) {
                                            rooms.forEach { room ->
                                                DropdownMenuItem(text = { Text(room) }, onClick = {
                                                    selectedTuyaRooms = selectedTuyaRooms + (id to room)
                                                    roomMenuExpanded = false
                                                })
                                            }
                                        }
                                    }
                                }
                            }
                        },
                        confirmButton = {
                            TextButton(onClick = {
                                val chosen = discoveredTuyaDevices.filter { it.stateId in selectedTuyaIds }
                                chosen.forEach { item ->
                                    val id = item.stateId ?: return@forEach
                                    val room = selectedTuyaRooms[id] ?: "Nicht zugeordnet"
                                    deviceRooms = deviceRooms.toMutableMap().apply { put(id, room) }
                                    val chosenName = discoveredNames[id]?.trim().orEmpty().ifBlank { item.name }
                                    customNames = customNames.toMutableMap().apply { put(id, chosenName) }
                                    if (devices.none { it.stateId == id }) devices.add(item.copy(name = chosenName, room = room))
                                }
                                importedDeviceIds = importedDeviceIds + chosen.mapNotNull { it.stateId }
                                prefs.edit().putStringSet("importedDevices", importedDeviceIds).apply()
                                persistDeviceRooms()
                                persistNames()
                                applyCustomConfig()
                                refreshStates(ioClient, serverUrl, devices, lights)
                                showTuyaImportDialog = false
                                scanResultMessage = "Tuya-Geräte übernommen: ${chosen.size}"
                            }) { Text("Auswahl übernehmen (${selectedTuyaIds.size})") }
                        },
                        dismissButton = { TextButton(onClick = { showTuyaImportDialog = false }) { Text("Überspringen") } }
                    )
                    if (showLightImportDialog) HomePilotDialog(
                        onDismissRequest = { showLightImportDialog = false },
                        title = { Text("Hue-Geräte auswählen") },
                        text = {
                            Column(Modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("Wähle nur die Lampen aus, die du in HomePilot verwenden möchtest. Andere Datenpunkte werden nicht übernommen.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
                                discoveredLights.forEach { item ->
                                    val id = item.stateId.orEmpty()
                                    Row(Modifier.fillMaxWidth().clickable {
                                        selectedLightIds = if (id in selectedLightIds) selectedLightIds - id else selectedLightIds + id
                                    }.padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Checkbox(checked = id in selectedLightIds, onCheckedChange = { checked ->
                                            selectedLightIds = if (checked) selectedLightIds + id else selectedLightIds - id
                                        })
                                        Column(Modifier.weight(1f)) {
                                            OutlinedTextField(value = discoveredNames[id] ?: item.name, onValueChange = { discoveredNames = discoveredNames + (id to it) }, label = { Text("Gerätename") }, singleLine = true, modifier = Modifier.fillMaxWidth(), trailingIcon = { InputConfirmIcon() })
                                            Text(id, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 9.sp)
                                        }
                                    }
                                    TextButton(onClick = {
                                        hiddenIds = hiddenIds + id
                                        prefs.edit().putStringSet("hiddenDevices", hiddenIds).apply()
                                        hiddenItems = hiddenItems.filterNot { it.stateId == id } + item.copy(name = discoveredNames[id]?.trim().orEmpty().ifBlank { item.name })
                                        persistHiddenItems()
                                        discoveredLights.removeAll { it.stateId == id }
                                        selectedLightIds = selectedLightIds - id
                                    }) { Text("Ausblenden") }
                                }
                            }
                        },
                        confirmButton = {
                            TextButton(onClick = {
                                val chosen = discoveredLights.filter { it.stateId in selectedLightIds }
                                val chosenIds = chosen.mapNotNull { it.stateId }.toSet()
                                importedLightIds = importedLightIds + chosenIds
                                prefs.edit().putStringSet("importedLights", importedLightIds).apply()
                                chosen.forEach { item -> item.stateId?.let { id -> customNames = customNames.toMutableMap().apply { put(id, discoveredNames[id]?.trim().orEmpty().ifBlank { item.name }) } } }
                                persistNames()
                                lights.addAll(chosen.map { item -> item.copy(name = discoveredNames[item.stateId]?.trim().orEmpty().ifBlank { item.name }) }.filter { item -> lights.none { it.stateId == item.stateId } })
                                applyCustomConfig()
                                refreshStates(ioClient, serverUrl, devices, lights)
                                showLightImportDialog = false
                            }) { Text("Auswahl übernehmen (${selectedLightIds.size})") }
                        },
                        dismissButton = {
                            TextButton(onClick = { showLightImportDialog = false }) { Text("Überspringen") }
                        }
                    )
                    if (showHiddenDevices) HomePilotDialog(
                        onDismissRequest = { showHiddenDevices = false },
                        title = { Text("Ausgeblendete Geräte") },
                        text = { Column(Modifier) {
                            if (hiddenItems.isEmpty()) Text("Keine ausgeblendeten Geräte.")
                            hiddenItems.forEach { item -> Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) { Text(item.name, fontWeight = FontWeight.SemiBold); Text(item.subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp) }
                                TextButton(onClick = {
                                    val id = item.stateId
                                    if (id != null) { hiddenIds = hiddenIds - id; prefs.edit().putStringSet("hiddenDevices", hiddenIds).apply(); hiddenItems = hiddenItems.filterNot { it.stateId == id }; persistHiddenItems(); if (item.kind == "light") { importedLightIds = importedLightIds + id; prefs.edit().putStringSet("importedLights", importedLightIds).apply(); if (lights.none { it.stateId == id }) lights.add(item) } else { if (devices.none { it.stateId == id }) devices.add(item) }; applyCustomConfig(); refreshStates(ioClient, serverUrl, devices, lights) }
                                }) { Text("Wieder hinzufügen") }
                            } }
                        } },
                        confirmButton = { TextButton(onClick = { showHiddenDevices = false }) { Text("Fertig") } }
                    )
                    Spacer(Modifier.height(10.dp))
                    }
                }
                // ToDo-Erinnerungen in der App (auf jeder Seite) und Öffnen über die Push-Benachrichtigung.
                TodoReminderHost()
                val todoOpenRequest by TodoReminders.openRequest.collectAsState()
                LaunchedEffect(todoOpenRequest) {
                    if (todoOpenRequest != null) {
                        selectedRoom = null
                        navigateTo(Tab.TODO)
                        TodoReminders.consumeOpenRequest()
                    }
                }
                // Sprachsteuerung (seit 1.48.0): Leiste über dem Menü, solange zugehört oder geantwortet wird.
                VoiceHost(voiceEnv, bias = { (lights + devices).map { it.name } + (lights + devices).map { it.room }.distinct() + listOf("HomePilot", "ToDo", "X20", "Gästewlan", "FRITZ!Box") }, panel = panel, text = text)
                NavigationBar(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp).height(64.dp),
                    containerColor = panel,
                    windowInsets = WindowInsets(0.dp)
                ) {
                    bottomTabs.forEach { tab ->
                        NavigationBarItem(
                            // Seiten, die über „Mehr“ geöffnet werden, markieren „Mehr“.
                            selected = selectedTab == tab || (tab == Tab.MORE && selectedTab in MORE_MENU_TABS),
                            onClick = {
                                if (tab == Tab.HOME) {
                                    selectedRoom = null
                                    tabHistory = emptyList()
                                    tabSwipeDirection = -1
                                    selectedTab = Tab.HOME
                                } else navigateTo(tab)
                            },
                            icon = { Icon(tab.icon, contentDescription = tab.label, modifier = Modifier.size(20.dp)) },
                            label = { Text(tab.label, fontSize = 10.sp, maxLines = 1, softWrap = false) },
                            alwaysShowLabel = true
                        )
                    }
                }
                Spacer(Modifier.navigationBarsPadding().height(0.dp))
            }
        }
    }
    }
    }
}

@Composable
private fun Header(dark: Boolean, text: Color, connected: Boolean, status: String, showBack: Boolean = false, onBack: () -> Unit = {}, onVoice: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        if (showBack) IconButton(onClick = onBack, modifier = Modifier.size(36.dp)) { Icon(Icons.Default.ArrowBack, contentDescription = "Zurück", tint = Blue) }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("HOMEPILOT", color = Blue, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                Icon(if (connected) Icons.Default.CheckCircle else Icons.Default.Cancel, contentDescription = if (connected) "ioBroker verbunden" else "ioBroker nicht verbunden", tint = if (connected) Green else Color(0xFFD62828), modifier = Modifier.size(14.dp))
            }
            Text("Smart Home auf einen Blick", color = if (dark) Color(0xFFB2C1D0) else MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
            if (!connected && status.startsWith("Verbindung fehlgeschlagen")) Text("Verbindung fehlgeschlagen. Bitte VPN prüfen.", color = Color(0xFFD62828), fontSize = 11.sp, maxLines = 2)
        }
        // Sprachsteuerung (seit 1.48.0)
        if (onVoice != null) IconButton(onClick = onVoice, modifier = Modifier.size(40.dp)) { Icon(Icons.Default.Mic, contentDescription = "Sprachbefehl", tint = Blue) }
    }
}

@Composable
private fun RoomMenu(rooms: List<String>, selectedRoom: String?, panel: Color, text: Color, onSelectRoom: (String) -> Unit, extraItems: List<Pair<String, () -> Unit>> = emptyList()) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val prefs = remember { context.getSharedPreferences("homepilot", Context.MODE_PRIVATE) }
    val roomNames = rooms.filter { it != "Nicht zugeordnet" }
    val orderedRooms = remember(roomNames) {
        val saved = prefs.getString("roomMenuOrder", "").orEmpty().split("|").filter { it in roomNames }
        mutableStateListOf<String>().apply { addAll((saved + roomNames.filterNot { it in saved }).distinct()) }
    }
    LaunchedEffect(roomNames) {
        val merged = (orderedRooms.filter { it in roomNames } + roomNames.filterNot { it in orderedRooms }).distinct()
        orderedRooms.clear()
        orderedRooms.addAll(merged)
    }
    var draggingRoom by remember { mutableStateOf<String?>(null) }
    var dragOffset by remember { mutableFloatStateOf(0f) }
    val entries = orderedRooms.map { room -> room to { onSelectRoom(room) } } + extraItems
    CardBlock(panel, text, "Raumauswahl", "", Icons.Default.HomeWork) {
        Spacer(Modifier.height(8.dp))
        Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            entries.chunked(3).forEach { rowItems ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    rowItems.forEach { (label, action) ->
                        val selected = label == selectedRoom
                        Button(
                            onClick = { if (draggingRoom == null) action() },
                            modifier = Modifier.weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .then(if (draggingRoom == label) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)) else Modifier)
                            .then(
                                if (label in orderedRooms) Modifier.pointerInput(label, orderedRooms.toList()) {
                                    detectDragGesturesAfterLongPress(
                                        onDragStart = { draggingRoom = label; dragOffset = 0f },
                                        onDrag = { change, dragAmount ->
                                            change.consume()
                                            dragOffset += dragAmount.y
                                            val current = orderedRooms.indexOf(label)
                                            val threshold = size.height.toFloat().coerceAtLeast(1f) * 0.8f
                                            val delta = (dragOffset / threshold).toInt()
                                            val target = (current + delta).coerceIn(0, orderedRooms.lastIndex)
                                            if (current != target && current >= 0) {
                                                val moved = orderedRooms.removeAt(current)
                                                orderedRooms.add(target, moved)
                                                dragOffset -= delta * threshold
                                            }
                                        },
                                        onDragEnd = {
                                            prefs.edit().putString("roomMenuOrder", orderedRooms.joinToString("|")).apply()
                                            draggingRoom = null; dragOffset = 0f
                                        },
                                        onDragCancel = { draggingRoom = null; dragOffset = 0f }
                                    )
                                } else Modifier
                            ),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = if (selected) Blue else panel, contentColor = if (selected) Color.White else text),
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 3.dp)
                        ) {
                            Text(label, fontSize = 13.sp, maxLines = 2, textAlign = TextAlign.Center, lineHeight = 15.sp)
                        }
                    }
                    repeat(3 - rowItems.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun InputConfirmIcon() {
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    IconButton(onClick = {
        keyboardController?.hide()
        focusManager.clearFocus()
    }) {
        Icon(Icons.Default.Check, contentDescription = "Eingabe bestätigen", tint = Green)
    }
}

private data class ForecastDay(val date: String, val code: Int, val high: Double, val low: Double, val rain: Int?)
private fun weatherDescription(code: Int): String = when (code) {
    0 -> "Sonnig"; 1 -> "Überwiegend sonnig"; 2 -> "Heiter bis wolkig"; 3 -> "Bewölkt"
    45, 48 -> "Nebel"; 51, 53, 55 -> "Nieselregen"; 56, 57 -> "Gefrierender Nieselregen"
    61, 63, 65 -> "Regen"; 66, 67 -> "Gefrierender Regen"; 71, 73, 75, 77 -> "Schnee"
    80, 81, 82 -> "Regenschauer"; 85, 86 -> "Schneeschauer"; 95, 96, 99 -> "Gewitter"
    else -> "Wetterlage"
}
private fun fetchWeather(city: String): Pair<String, List<ForecastDay>> {
    fun getJson(url: String): JSONObject {
        val connection: java.net.HttpURLConnection =
            (java.net.URL(url).openConnection() as java.net.HttpURLConnection).apply {
                connectTimeout = 8000
                readTimeout = 8000
                requestMethod = "GET"
                setRequestProperty("Accept", "application/json")
            }
        try {
            if (connection.responseCode !in 200..299) {
                throw IllegalStateException("Wetterdienst nicht erreichbar")
            }
            val responseText: String = connection.inputStream
                .bufferedReader(Charsets.UTF_8)
                .use { reader: java.io.BufferedReader -> reader.readText() }
            return JSONObject(responseText)
        } finally {
            connection.disconnect()
        }
    }
    // German postcodes and town names must be resolved in Germany, not globally.
    val entered = city.trim()
    val postcodeAndPlace = Regex("^(\\d{5})\\s+(.+)$").matchEntire(entered)
    val searchTerm = postcodeAndPlace?.groupValues?.get(2) ?: entered
    val encoded = java.net.URLEncoder.encode(searchTerm, "UTF-8")
    val geo = getJson("https://geocoding-api.open-meteo.com/v1/search?name=$encoded&count=10&language=de&format=json&countryCode=DE")
    val results = geo.optJSONArray("results")
    val place = results?.optJSONObject(0) ?: throw IllegalStateException("Ort in Deutschland nicht gefunden. Bitte Ort oder Postleitzahl prüfen.")
    val lat = place.optDouble("latitude"); val lon = place.optDouble("longitude")
    val display = place.optString("name", city) + (place.optString("admin1").takeIf { it.isNotBlank() }?.let { ", $it" } ?: "")
    val data = getJson("https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon&current=temperature_2m,weather_code&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max&forecast_days=5&timezone=Europe%2FBerlin")
    val current = data.optJSONObject("current") ?: throw IllegalStateException("Keine aktuellen Wetterdaten")
    val daily = data.optJSONObject("daily") ?: throw IllegalStateException("Keine Vorhersage verfügbar")
    val dates = daily.optJSONArray("time") ?: JSONArray(); val codes = daily.optJSONArray("weather_code") ?: JSONArray()
    val highs = daily.optJSONArray("temperature_2m_max") ?: JSONArray(); val lows = daily.optJSONArray("temperature_2m_min") ?: JSONArray()
    val rains = daily.optJSONArray("precipitation_probability_max") ?: JSONArray()
    val days = (0 until minOf(5, dates.length())).map { i -> ForecastDay(dates.optString(i), codes.optInt(i), highs.optDouble(i), lows.optDouble(i), if (rains.isNull(i)) null else rains.optInt(i)) }
    return "$display|${current.optDouble("temperature_2m")}|${current.optInt("weather_code")}" to days
}
@Composable
private fun WeatherForecastCard(city: String, panel: Color, text: Color) {
    var currentLabel by remember { mutableStateOf<String?>(null) }
    var days by remember { mutableStateOf<List<ForecastDay>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    LaunchedEffect(city) {
        if (city.isBlank()) { error = "Bitte in den Einstellungen einen Ort eintragen."; days = emptyList(); return@LaunchedEffect }
        loading = true; error = null
        try {
            val result = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { fetchWeather(city) }
            val parts = result.first.split("|")
            currentLabel = "${parts[0]} · ${parts[1].toDoubleOrNull()?.let { String.format(java.util.Locale.GERMANY, "%.0f °C", it) } ?: "–"} · ${weatherDescription(parts.getOrNull(2)?.toIntOrNull() ?: -1)}"
            days = result.second
            if (days.isEmpty()) error = "Keine Vorhersage verfügbar."
        } catch (e: Exception) { error = e.message?.takeIf { it.isNotBlank() } ?: "Wetterdaten konnten nicht geladen werden."; days = emptyList() }
        finally { loading = false }
    }
    Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = panel)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Default.WbSunny, null, tint = Blue)
                Text("Wetter · 5 Tage", color = text, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                Spacer(Modifier.weight(1f))
                if (loading) CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
            }
            currentLabel?.let { Text(it, color = text, fontWeight = FontWeight.SemiBold, fontSize = 13.sp) }
            if (error != null) Text(error!!, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
            days.forEachIndexed { index, day ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val label = try { val d = java.time.LocalDate.parse(day.date); when (index) { 0 -> "Heute"; 1 -> "Morgen"; else -> d.format(java.time.format.DateTimeFormatter.ofPattern("EEE", java.util.Locale.GERMAN)) } } catch (_: Exception) { day.date }
                    Text(label, color = text, modifier = Modifier.width(62.dp), fontSize = 12.sp)
                    Text(weatherDescription(day.code), color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f), fontSize = 12.sp, maxLines = 1)
                    Text("${day.high.toInt()}° / ${day.low.toInt()}°", color = text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    day.rain?.let { Text("$it%", color = Blue, fontSize = 11.sp, modifier = Modifier.width(30.dp), textAlign = TextAlign.End) }
                }
            }
            if (days.isNotEmpty()) Text("Regenwahrscheinlichkeit rechts · Quelle: Open-Meteo", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp)
        }
    }
}

@Composable
private fun MovaIllustration(size: androidx.compose.ui.unit.Dp) {
    ProductPhoto(R.drawable.photo_mova, "MOVA 1000", size)
}

@Composable
private fun MovaHomeTile(serverUrl: String, connected: Boolean, client: IoBrokerClient, panel: Color, text: Color, onOpen: () -> Unit) {
    var battery by remember { mutableStateOf<Double?>(null) }
    var mowerStatus by remember { mutableStateOf<Double?>(null) }
    LaunchedEffect(serverUrl, connected) {
        if (!connected) { battery = null; mowerStatus = null }
        else while (true) {
            client.getNumericState(serverUrl, "dreame.0.-112285430.status.battery-level") { battery = it }
            client.getNumericState(serverUrl, "dreame.0.-112285430.status.status") { mowerStatus = it }
            delay(30_000)
        }
    }
    val status = when (mowerStatus?.toInt()) {
        1, 3, 12 -> "Mäht gerade"
        2 -> "Bereit"
        4 -> "Pausiert"
        5 -> "Fährt zur Ladestation"
        6 -> "Lädt"
        7 -> "Störung"
        8 -> "Regenpause"
        13 -> "Bereit"
        else -> "Status wird geladen"
    }
    CardBlock(panel, text, "MOVA 1000", "Mähroboter · Steuerung und Status öffnen", Icons.Default.Park, action = onOpen) {
        Row(Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            MovaIllustration(104.dp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(status, color = if (mowerStatus?.toInt() in listOf(1,3,12)) Green else text, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                if (!connected) Text("Verbindung fehlt", color = Color(0xFFD62828), fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Row(verticalAlignment = Alignment.CenterVertically) { Text("Akku: ", color = text, fontSize = 13.sp); Text(battery?.let { "${it.toInt()} %" } ?: "—", color = robotBatteryColor(battery, mowerStatus?.toInt() == 6), fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
                Text("Zur Robotersteuerung  ›", color = Blue, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun MovaDetailScreen(serverUrl: String, connected: Boolean, client: IoBrokerClient, panel: Color, text: Color, onBack: () -> Unit) {
    var battery by remember { mutableStateOf<Double?>(null) }
    var mowerStatus by remember { mutableStateOf<Double?>(null) }
    var bladeHealth by remember { mutableStateOf<Double?>(null) }
    var maintenanceHealth by remember { mutableStateOf<Double?>(null) }
    var commandMessage by remember { mutableStateOf<String?>(null) }
    var commandBusy by remember { mutableStateOf(false) }
    var showMaintenanceConfirm by remember { mutableStateOf(false) }
    var zones by remember { mutableStateOf(listOf<Pair<Int, Pair<String, Double>>>()) }
    var selectedZones by remember { mutableStateOf(setOf<Int>()) }
    LaunchedEffect(serverUrl, connected) {
        if (!connected) {
            battery = null; mowerStatus = null; bladeHealth = null; maintenanceHealth = null; zones = emptyList()
        } else {
            // Mähzonen-Namen und -Flächen einmal beim Öffnen der Ansicht laden.
            val loaded = java.util.Collections.synchronizedList(mutableListOf<Pair<Int, Pair<String, Double>>>())
            var remaining = 4
            for (zoneId in 1..4) {
                val prefix = "dreame.0.-112285430.map.slot0.zone${zoneId}"
                client.getTextState(serverUrl, "$prefix.name") { name ->
                    client.getNumericState(serverUrl, "$prefix.area") { area ->
                        if (area != null && area > 0.0) { val displayName = name?.takeIf { !it.matches(Regex("(?i)zone\\s*\\d+")) } ?: "Mähzone $zoneId"; loaded.add(zoneId to (displayName to area)) }
                        remaining--
                        if (remaining == 0) {
                            zones = loaded.sortedBy { it.first }
                            val valid = loaded.map { it.first }.toSet()
                            selectedZones = selectedZones.intersect(valid)
                        }
                    }
                }
            }
            while (true) {
                client.getNumericState(serverUrl, "dreame.0.-112285430.status.battery-level") { battery = it }
                client.getNumericState(serverUrl, "dreame.0.-112285430.status.status") { mowerStatus = it }
                client.getNumericState(serverUrl, "dreame.0.-112285430.status.blade-health") { bladeHealth = it }
                client.getNumericState(serverUrl, "dreame.0.-112285430.status.robot-maintenance-health") { maintenanceHealth = it }
                delay(5_000)
            }
        }
    }
    val statusCode = mowerStatus?.toInt()
    val statusLabel = when (statusCode) {
        1, 3, 12 -> "Mäht gerade"
        2 -> "Bereit"
        4 -> "Pausiert"
        5 -> "Fährt zur Ladestation"
        6 -> "Lädt"
        7 -> "Störung"
        8 -> "Regenpause"
        13 -> "Bereit"
        else -> "Status nicht verfügbar"
    }
    val mowing = statusCode in listOf(1, 3, 12)
    val mowerWatch = rememberRobotCommandWatch(statusCode)
    val mowerZoneWatch = rememberRobotCommandWatch(statusCode)
    val recheckMower: () -> Unit = { client.getNumericState(serverUrl, "dreame.0.-112285430.status.status") { mowerStatus = it ?: mowerStatus } }
    val canDock = connected && statusCode != null && statusCode !in listOf(5, 6, 13)
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, "Zurück", tint = Blue) }
            Text("MOVA 1000", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = text)
        }
        ReorderableCards("movaDetailOrder", listOf("status", "zones", "control", "maintenance")) { cardId -> when (cardId) {
        "status" -> CardBlock(panel, text, "MOVA 1000", "Gerätestatus", Icons.Default.Park) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                MovaIllustration(124.dp)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(statusLabel, color = if (mowing) Green else text, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    if (!connected) Text("Verbindung fehlt", color = Color(0xFFD62828), fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Row(verticalAlignment = Alignment.CenterVertically) { Text("Akku: ", color = text, fontSize = 14.sp); Text(battery?.let { "${it.toInt()} %" } ?: "—", color = robotBatteryColor(battery, statusCode == 6), fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
                }
            }
            battery?.let { LinearProgressIndicator(progress = { (it / 100.0).toFloat().coerceIn(0f,1f) }, modifier = Modifier.fillMaxWidth(), color = robotBatteryColor(battery, statusCode == 6)) }
        }
        "zones" -> CardBlock(panel, text, "Mähzonen", "Eine oder mehrere Zonen auswählen und gezielt starten", Icons.Default.Map) {
            if (!connected) Text("Bitte zuerst die ioBroker-Verbindung herstellen.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            else if (zones.isEmpty()) Text("Zonen werden geladen. Bitte kurz warten.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            zones.forEach { (id, info) ->
                Row(Modifier.fillMaxWidth().clickable {
                    selectedZones = if (id in selectedZones) selectedZones - id else selectedZones + id
                }.padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = id in selectedZones, onCheckedChange = { checked -> selectedZones = if (checked) selectedZones + id else selectedZones - id })
                    Column(Modifier.weight(1f)) {
                        Text(info.first, color = text, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        Text("Zone $id · ${String.format(java.util.Locale.GERMANY, "%.1f", info.second)} m²", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp)
                    }
                }
            }
            Button(onClick = {
                commandBusy = true; commandMessage = null
                client.setTextState(serverUrl, "dreame.0.-112285430.remote.mow-zone", selectedZones.sorted().joinToString(",")) { ok, msg ->
                    commandBusy = false
                    if (ok) mowerZoneWatch.sent("Mähbefehl für Zone(n) ${selectedZones.sorted().joinToString(", ")} gesendet …", "Mähvorgang läuft", recheckMower) { it in listOf(1, 3, 12) } else mowerZoneWatch.failed(msg)
                }
            }, enabled = connected && selectedZones.isNotEmpty() && !commandBusy && !mowing, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Default.PlayArrow, null); Spacer(Modifier.width(8.dp)); Text("Ausgewählte Zone(n) starten")
            }
            RobotCommandFeedback(mowerZoneWatch)
        }
        "control" -> CardBlock(panel, text, "Steuerung", "Mähvorgang und Ladestation", Icons.Default.Gamepad) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(onClick = { commandBusy = true; client.setState(serverUrl, "dreame.0.-112285430.remote.pause-mow", true) { ok, msg -> commandBusy = false; if (ok) mowerWatch.sent("Pausebefehl gesendet …", "Mäher pausiert", recheckMower) { it == 4 } else mowerWatch.failed(msg) } }, enabled = connected && mowing && !commandBusy, modifier = Modifier.weight(1f).height(52.dp), contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp), shape = RoundedCornerShape(14.dp), colors = ButtonDefaults.outlinedButtonColors(containerColor = Color(0xFFDCEAF5), contentColor = Color(0xFF155B8D), disabledContainerColor = Color(0xFFDCEAF5), disabledContentColor = Color(0xFF536B7D)), border = BorderStroke(1.5.dp, Color(0xFF4B86AE))) { Icon(Icons.Default.Pause, null, modifier = Modifier.size(19.dp)); Spacer(Modifier.width(4.dp)); Text("Pause", fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1) }
                OutlinedButton(onClick = { commandBusy = true; client.setState(serverUrl, "dreame.0.-112285430.remote.stop-mow", true) { ok, msg -> commandBusy = false; if (ok) mowerWatch.sent("Stoppbefehl gesendet …", "Mähvorgang gestoppt", recheckMower) { it != null && it !in listOf(1, 3, 4, 12) } else mowerWatch.failed(msg) } }, enabled = connected && (mowing || statusCode == 4) && !commandBusy, modifier = Modifier.weight(1f).height(52.dp), contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp), shape = RoundedCornerShape(14.dp), colors = ButtonDefaults.outlinedButtonColors(containerColor = Color(0xFFDCEAF5), contentColor = Color(0xFF155B8D), disabledContainerColor = Color(0xFFDCEAF5), disabledContentColor = Color(0xFF536B7D)), border = BorderStroke(1.5.dp, Color(0xFF4B86AE))) { Icon(Icons.Default.Stop, null, modifier = Modifier.size(19.dp)); Spacer(Modifier.width(4.dp)); Text("Stop", fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1) }
                OutlinedButton(onClick = { commandBusy = true; client.setState(serverUrl, "dreame.0.-112285430.remote.start-charge", true) { ok, msg -> commandBusy = false; if (ok) mowerWatch.sent("Rückkehrbefehl gesendet …", "Fährt zur Ladestation", recheckMower) { it in listOf(5, 6, 13) } else mowerWatch.failed(msg) } }, enabled = canDock && !commandBusy, modifier = Modifier.weight(1f).height(52.dp), contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp), shape = RoundedCornerShape(14.dp), colors = ButtonDefaults.outlinedButtonColors(containerColor = Color(0xFFDCEAF5), contentColor = Color(0xFF155B8D), disabledContainerColor = Color(0xFFDCEAF5), disabledContentColor = Color(0xFF536B7D)), border = BorderStroke(1.5.dp, Color(0xFF4B86AE))) { Icon(Icons.Default.Home, null, modifier = Modifier.size(19.dp)); Spacer(Modifier.width(4.dp)); Text("Laden", fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1) }
            }
            RobotCommandFeedback(mowerWatch)
        }
        "maintenance" -> CardBlock(panel, text, "Wartung", "Zustand der Verschleißteile und Wartungspunkt", Icons.Default.Build) {
            Text("Messerzustand: ${bladeHealth?.let { "${it.toInt()} %" } ?: "—"}", color = text, fontSize = 14.sp)
            Text("Gerätewartung: ${maintenanceHealth?.let { "${it.toInt()} %" } ?: "—"}", color = text, fontSize = 14.sp)
            Spacer(Modifier.height(6.dp))
            Text("Fährt den in der MOVA-App gespeicherten Wartungspunkt an.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp)
            OutlinedButton(
                onClick = { showMaintenanceConfirm = true },
                enabled = connected && !commandBusy,
                modifier = Modifier.fillMaxWidth().height(52.dp),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.outlinedButtonColors(containerColor = Color(0xFFDCEAF5), contentColor = Color(0xFF155B8D)),
                border = BorderStroke(1.5.dp, Color(0xFF4B86AE))
            ) {
                Icon(Icons.Default.Build, null)
                Spacer(Modifier.width(8.dp))
                Text("Wartungspunkt anfahren", fontWeight = FontWeight.Bold, fontSize = 14.sp)
            }
            commandMessage?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp) }
        }
        } }
    }
    if (showMaintenanceConfirm) {
        HomePilotDialog(
            onDismissRequest = { if (!commandBusy) showMaintenanceConfirm = false },
            title = { Text("Wartungspunkt anfahren?") },
            text = { Text("Der MOVA 1000 erhält den Befehl, zum in der MOVA-App gespeicherten Wartungspunkt zu fahren. Stelle sicher, dass der Weg frei ist.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showMaintenanceConfirm = false
                        commandBusy = true
                        commandMessage = null
                        val command = """{"siid":2,"aiid":50,"in":[{"m":"a","p":0,"o":109,"d":{"point":[1]}}]}"""
                        client.setTextState(serverUrl, "dreame.0.-112285430.remote.customCommand", command) { ok, msg ->
                            commandBusy = false
                            commandMessage = if (ok) "Anfahrt zum Wartungspunkt beauftragt." else msg
                        }
                    },
                    enabled = !commandBusy
                ) { Text("Anfahren") }
            },
            dismissButton = {
                TextButton(onClick = { showMaintenanceConfirm = false }, enabled = !commandBusy) { Text("Abbrechen") }
            }
        )
    }
}

@Composable
private fun robotBatteryColor(level: Double?, charging: Boolean): Color = when {
    level == null -> MaterialTheme.colorScheme.onSurface
    level >= 100.0 -> Color(0xFF2E9B45)
    charging -> Color(0xFFFFB300)
    level <= 10.0 -> Color(0xFFD32F2F)
    else -> MaterialTheme.colorScheme.onSurface
}

private fun roidmiStateLabel(value: Int): String = when (value) {
    1 -> "Schläft"; 2 -> "Bereit"; 3 -> "Pausiert"; 4 -> "Reinigt"; 5 -> "Fährt zur Ladestation"
    6 -> "Lädt"; 7 -> "Fehler"; 8 -> "Fernsteuerung"; 9 -> "Vollständig geladen"
    10 -> "Ausgeschaltet"; 11 -> "Rückfahrt pausiert"; else -> "Unbekannter Status ($value)"
}
private fun roidmiChargingLabel(value: Int, robotState: Int?): String = when {
    robotState == 9 -> "Vollständig geladen"
    robotState == 6 || value == 1 -> "Lädt"
    value == 2 -> "Lädt nicht"
    value == 3 || value == 4 -> "Nicht ladefähig (Quellen nennen unterschiedliche Codes)"
    else -> "Unbekannter Ladecode ($value)"
}
private fun roidmiSweepLabel(value: Int): String = when (value) {
    0 -> "Saugen"; 1 -> "Wischen"; 2 -> "Saugen und Wischen"; else -> "Unbekannt ($value)"
}
private fun roidmiFanLabel(value: Int): String = when (value) {
    0 -> "Aus (nur Wischen)"; 1 -> "Leise"; 2 -> "Standard"; 3 -> "Stark"; 4 -> "Maximum"; else -> "Unbekannt ($value)"
}
private fun roidmiWaterLabel(value: Int): String = when (value) {
    0 -> "Aus (nur Saugen)"; 1 -> "Gering"; 2 -> "Mittel"; 3 -> "Maximum"
    4 -> "Stufe 4 (nur im python-miio-Mapping)"; else -> "Nicht definiert ($value)"
}
private fun roidmiErrorLabel(value: Int): String = when (value) {
    0 -> "Kein Fehler"; 1 -> "Akku schwach – fährt zur Ladestation"; 2 -> "Akku schwach – schaltet ab"
    3 -> "Hauptrad blockiert"; 4 -> "Stoßfänger blockiert"; 5 -> "Roboter steht schief"
    6 -> "Lasersensor blockiert"; 7 -> "Vorderer Kollisionssensor"; 8 -> "Sensorfehler (Quellen uneinheitlich)"
    9 -> "Hauptbürste blockiert"; 10 -> "Seitenbürste blockiert"; 11 -> "Lüfterfehler"
    12 -> "Laserdeckel blockiert"; 13 -> "Staubbehälter/Filter prüfen"; 14 -> "Staubbehälter entfernt"
    15 -> "Staubbehälter und Filter reinigen"; 16 -> "Roboter festgefahren"; 17 -> "Roboter angehoben"
    18 -> "Wassertank entfernt"; 19 -> "Wassertank fast leer"; 20 -> "Zielbereich nicht erreichbar"
    21 -> "Start in Sperrzone"; 22 -> "Start nahe einer Kante"; 23 -> "Wasserpumpenfehler"
    24 -> "Ladestation nicht gefunden"; 25 -> "Laserdrehzahlfehler"; 27 -> "Laser blockiert"
    30 -> "Laser-Unterbrechung"; 31 -> "Akku-Fehler"; 32 -> "Hauptbürstenfehler"
    33 -> "Hauptradfehler"; 34 -> "Seitenbürstenfehler"; 35 -> "Lüfterfehler"
    36 -> "Wasserpumpenfehler"; 37 -> "Firmware-Update fehlgeschlagen"
    else -> "Unbekannter Fehlercode ($value)"
}
@Composable private fun RoidmiProductPhoto(size: androidx.compose.ui.unit.Dp) {
    ProductPhoto(R.drawable.photo_roidmi, "Roidmi EVE Plus mit Absaugstation", size)
}
private data class EvePlusScheduleUi(
    val index: Int,
    val enabled: Boolean,
    val timeSeconds: Int,
    val timeText: String,
    val fanSpeed: Int,
    val fanSpeedText: String,
    val cleaningMode: Int,
    val weekdays: List<Int>,
    val weekdaysText: String,
    val waterLevel: Int,
    val waterLevelText: String,
    val roomIds: List<Int>
)

private fun evePlusRoomNames(raw: String?, roomIds: List<Int>): String {
    if (roomIds.isEmpty()) return "Keine Raumzuordnung"
    val names = runCatching {
        val array = org.json.JSONArray(raw ?: "[]")
        (0 until array.length()).mapNotNull { index ->
            val item = array.optJSONObject(index) ?: return@mapNotNull null
            val id = item.optInt("id", item.optInt("segmentId", -1))
            val name = item.optString("name").trim()
            if (id > 0 && name.isNotEmpty()) id to name else null
        }.toMap()
    }.getOrDefault(emptyMap())
    return roomIds.distinct().joinToString(", ") { id -> names[id] ?: "Raum $id" }
}

private fun parseEvePlusScheduleUi(raw: String?): List<EvePlusScheduleUi> = runCatching {
    val array = org.json.JSONArray(raw ?: "[]")
    (0 until array.length()).mapNotNull { index ->
        val item = array.optJSONObject(index) ?: return@mapNotNull null
        val seconds = item.optInt("timeSeconds", -1)
        val hour = if (seconds >= 0) seconds / 3600 else 0
        val minute = if (seconds >= 0) (seconds % 3600) / 60 else 0
        val weekdays = item.optJSONArray("weekdays")?.let { days -> (0 until days.length()).map { days.optInt(it) } } ?: emptyList()
        val rooms = item.optJSONArray("roomIds")?.let { ids -> (0 until ids.length()).map { ids.optInt(it) } } ?: emptyList()
        EvePlusScheduleUi(
            index = index,
            enabled = item.optBoolean("enabled", false),
            timeSeconds = seconds,
            timeText = if (seconds >= 0) "%02d:%02d".format(hour, minute) else "—",
            fanSpeed = item.optInt("fanSpeed", -1),
            fanSpeedText = item.optString("fanSpeedText", "Unbekannt"),
            cleaningMode = item.optInt("cleaningMode", -1),
            weekdays = weekdays,
            weekdaysText = item.optString("weekdaysText").ifBlank { "Keine Wochentage" },
            waterLevel = item.optInt("waterLevel", -1),
            waterLevelText = item.optString("waterLevelText", "Unbekannt"),
            roomIds = rooms
        )
    }
}.getOrDefault(emptyList())

private data class X20PlusScheduleUi(
    val id: String,
    val enabled: Boolean,
    val time: String,
    val weekdaysText: String,
    val cleaningModeText: String,
    val fanSpeedText: String,
    val waterLevelText: String,
    val roomsText: String,
    val parseError: String?,
    val weekdays: List<Int>,
    val repeat: Boolean,
    val cleaningMode: Int,
    val fanSpeed: Int,
    val waterLevel: Int,
    val roomIds: List<Int>
)

private fun parseX20PlusScheduleUi(raw: String?): List<X20PlusScheduleUi> = runCatching {
    val json = org.json.JSONArray(raw ?: "[]")
    (0 until json.length()).mapNotNull { index ->
        val item = json.optJSONObject(index) ?: return@mapNotNull null
        X20PlusScheduleUi(
            id = item.optString("id"),
            enabled = item.optBoolean("enabled", false),
            time = item.optString("time"),
            weekdaysText = item.optString("weekdaysText"),
            cleaningModeText = item.optString("cleaningModeText"),
            fanSpeedText = item.optString("fanSpeedText"),
            waterLevelText = item.optString("waterLevelText"),
            roomsText = item.optString("roomsText"),
            parseError = item.optString("parseError").takeIf { it.isNotBlank() && it != "null" },
            weekdays = item.optJSONArray("weekdays")?.let { a -> (0 until a.length()).map { a.optInt(it) } } ?: emptyList(),
            repeat = item.optBoolean("repeat", false),
            cleaningMode = item.optInt("cleaningMode", -1),
            fanSpeed = item.optInt("fanSpeed", -1),
            waterLevel = item.optInt("waterLevel", -1),
            roomIds = item.optJSONArray("roomIds")?.let { a -> (0 until a.length()).map { a.optInt(it) } } ?: emptyList()
        )
    }
}.getOrDefault(emptyList())


@Composable
private fun X20PlusProductPhoto(size: androidx.compose.ui.unit.Dp) {
    ProductPhoto(R.drawable.photo_x20plus, "Xiaomi X20+ mit All-in-One-Reinigungsstation", size)
}

private fun x20PlusStatusLabel(value: Int?): String = when (value) {
    1 -> "Reinigung aktiv"
    2 -> "Bereit"
    3 -> "Pausiert"
    4 -> "Störung"
    5 -> "Fährt zur Station"
    6 -> "Lädt"
    7 -> "Wischt"
    8 -> "Trocknet"
    9 -> "Wischpads werden gereinigt"
    10 -> "Fährt zum Waschen"
    11 -> "Kartierung"
    12 -> "Saugt und wischt"
    13 -> "Vollständig geladen"
    14 -> "Firmware-Update"
    19 -> "Wasserprüfung"
    21 -> "Waschen pausiert"
    22 -> "Entleert Staubbehälter"
    23 -> "Fernsteuerung"
    30 -> "Selbstreinigung der Station"
    null -> "Status wird geladen"
    else -> "Unbekannter Status (" + value + ")"
}

/** Statuses in which the X20+ sits in the station; the station self-cleaning only starts from there (adapter rule). */
internal val X20_PLUS_DOCKED_STATES = setOf(6, 8, 13)

/**
 * Status, in denen der X20+ arbeitet: „Start / Fortsetzen“ ist dann gesperrt (seit 1.59.0). Bewusst nicht dabei:
 * 3 Pausiert und 21 Waschen pausiert (Fortsetzen), 5 Rückfahrt, 6/8/13 in der Station, 19 Wasserprüfung, 23 Fernsteuerung.
 */
internal val X20_PLUS_WORKING_STATES = setOf(1, 7, 9, 10, 11, 12, 14, 22, 30)

/** Status 4 „Reinigt“ beim Roidmi EVE Plus: „Start“ ist dann gesperrt. */
internal const val EVE_PLUS_CLEANING_STATE = 4

/** "Letzte Selbstreinigung" from the adapter's ISO timestamp, counted in calendar days. */
internal fun x20PlusSelfCleanAgo(iso: String?, today: java.time.LocalDate = java.time.LocalDate.now()): String {
    val day = iso?.takeIf { it.isNotBlank() }?.let {
        runCatching { java.time.Instant.parse(it).atZone(java.time.ZoneId.systemDefault()).toLocalDate() }.getOrNull()
    } ?: return "noch keine erkannt"
    return when (val days = java.time.temporal.ChronoUnit.DAYS.between(day, today)) {
        0L -> "heute"
        1L -> "gestern"
        else -> if (days < 0) "heute" else "vor $days Tagen"
    }
}

private fun x20PlusCleaningModeLabel(value: Int?): String = when (value) {
    0 -> "Automatische Anpassung"
    1 -> "Nur Saugen"
    2 -> "Saugen und Wischen"
    3 -> "Nur Wischen"
    4 -> "Saugen vor Wischen"
    else -> "Unbekannter Modus ($value)"
}

private fun x20PlusSuctionLabel(value: Int?): String = when (value) {
    0 -> "Leise"
    1 -> "Standard"
    2 -> "Stark"
    3 -> "Turbo"
    else -> "—"
}

private fun x20PlusWaterLabel(value: Int?): String = when (value) {
    1 -> "Niedrig"
    2 -> "Mittel"
    3 -> "Hoch"
    else -> "—"
}

@Composable
private fun X20PlusHomeTile(serverUrl: String, connected: Boolean, client: IoBrokerClient, panel: Color, text: Color, onOpen: () -> Unit) {
    var adapter by remember { mutableStateOf(client.cachedText("roidmi.0.x20Plus.info.connection") == "true") }
    var battery by remember { mutableStateOf(client.cachedNumber("roidmi.0.x20Plus.status.battery")) }
    var state by remember { mutableStateOf(client.cachedNumber("roidmi.0.x20Plus.status.vacuumState")) }
    var fault by remember { mutableStateOf(client.cachedNumber("roidmi.0.x20Plus.status.fault")) }
    var robotStatusText by remember { mutableStateOf(client.cachedText("roidmi.0.x20Plus.status.statusText")) }
    LaunchedEffect(serverUrl, connected) {
        if (!connected) {
            adapter = false
        } else {
            while (true) {
                client.getState(serverUrl, "roidmi.0.x20Plus.info.connection") { value, _ -> if (value != null) adapter = value }
                client.getNumericState(serverUrl, "roidmi.0.x20Plus.status.battery") { battery = it ?: battery }
                client.getNumericState(serverUrl, "roidmi.0.x20Plus.status.vacuumState") { state = it ?: state }
                client.getNumericState(serverUrl, "roidmi.0.x20Plus.status.fault") { fault = it ?: fault }
                client.getTextState(serverUrl, "roidmi.0.x20Plus.status.statusText") { robotStatusText = it ?: robotStatusText }
                delay(30_000)
            }
        }
    }
    val status = when {
        !connected -> "Offline · letzter Stand"
        !adapter -> "Nicht verbunden"
        robotStatusText.equals("Fehler", true) && fault != null && fault != 0.0 -> "Störung · Fehlercode " + fault!!.toInt()
        !robotStatusText.isNullOrBlank() -> robotStatusText!!
        else -> x20PlusStatusLabel(state?.toInt())
    }
    CardBlock(panel, text, "Xiaomi X20+", "Saugroboter · Status und Steuerung öffnen", Icons.Default.CleaningServices, action = onOpen) {
        Row(Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            X20PlusProductPhoto(104.dp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(status, color = if (connected && adapter && (!robotStatusText.equals("Fehler", true) || fault == null || fault == 0.0)) text else MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Akku: ", color = text, fontSize = 13.sp)
                    Text(battery?.let { it.toInt().toString() + " %" } ?: "—", color = robotBatteryColor(battery, state?.toInt() == 6), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
                Text("Zur Robotersteuerung  ›", color = Blue, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun X20PlusWaterRow(percent: Double?, remainingArea: Double?, empty: Boolean, text: Color) {
    val color = when {
        percent == null -> MaterialTheme.colorScheme.onSurfaceVariant
        empty || percent <= 10.0 -> Color(0xFFD32F2F)
        percent <= 25.0 -> Color(0xFFE18A24)
        else -> Color(0xFF159A9C)
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Frischwassertank", color = text, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, modifier = Modifier.weight(1f))
            Text(if (percent != null) "ca. ${percent.toInt().coerceIn(0, 100)} %" else "—", color = color, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }
        LinearProgressIndicator(
            progress = { ((percent ?: 0.0) / 100.0).toFloat().coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth(),
            color = if (percent == null) MaterialTheme.colorScheme.surfaceVariant else color,
            trackColor = MaterialTheme.colorScheme.surfaceVariant
        )
        Text(
            when {
                empty -> "Station meldet: Tank leer"
                remainingArea != null && percent != null -> "Reicht für etwa ${remainingArea.toInt().coerceAtLeast(0)} m² Wischen"
                else -> "Schätzung wird geladen"
            },
            color = if (empty) Color(0xFFD32F2F) else MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 10.sp
        )
    }
}

@Composable
private fun X20PlusMaintenanceRow(label: String, percent: Double?, hours: Double?, text: Color) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(label, color = text, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, modifier = Modifier.weight(1f))
            Text(
                if (percent != null) "${percent.toInt().coerceIn(0, 100)} %" else "—",
                color = when {
                    percent == null -> MaterialTheme.colorScheme.onSurfaceVariant
                    percent <= 10.0 -> Color(0xFFD32F2F)
                    percent <= 25.0 -> Color(0xFFE18A24)
                    else -> Color(0xFF388E3C)
                },
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold
            )
        }
        LinearProgressIndicator(
            progress = { ((percent ?: 0.0) / 100.0).toFloat().coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth(),
            color = when {
                percent == null -> MaterialTheme.colorScheme.surfaceVariant
                percent <= 10.0 -> Color(0xFFD32F2F)
                percent <= 25.0 -> Color(0xFFE18A24)
                else -> Color(0xFF388E3C)
            },
            trackColor = MaterialTheme.colorScheme.surfaceVariant
        )
        Text(
            if (hours != null) "Noch etwa ${hours.toInt().coerceAtLeast(0)} Stunden" else "Restlaufzeit wird geladen",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 10.sp
        )
    }
}

@Composable
private fun X20PlusDetailScreen(serverUrl: String, connected: Boolean, client: IoBrokerClient, panel: Color, text: Color, onBack: () -> Unit) {
    val prefix = "roidmi.0.x20Plus."
    var adapter by remember { mutableStateOf(client.cachedText(prefix + "info.connection") == "true") }
    var battery by remember { mutableStateOf(client.cachedNumber(prefix + "status.battery")) }
    var state by remember { mutableStateOf(client.cachedNumber(prefix + "status.vacuumState")) }
    var fault by remember { mutableStateOf(client.cachedNumber(prefix + "status.fault")) }
    var robotStatusText by remember { mutableStateOf(client.cachedText(prefix + "status.statusText")) }
    var charging by remember { mutableStateOf(client.cachedNumber(prefix + "status.chargingState")) }
    var cleaningTime by remember { mutableStateOf(client.cachedNumber(prefix + "status.cleaningTime")) }
    var cleaningArea by remember { mutableStateOf(client.cachedNumber(prefix + "status.cleaningArea")) }
    var cleaningMode by remember { mutableStateOf(client.cachedNumber(prefix + "control.cleaningMode") ?: client.cachedNumber(prefix + "status.cleaningMode")) }
    var suction by remember { mutableStateOf(client.cachedNumber(prefix + "control.suction") ?: client.cachedNumber(prefix + "status.suction")) }
    var water by remember { mutableStateOf(client.cachedNumber(prefix + "control.mopMode") ?: client.cachedNumber(prefix + "status.mopMode")) }
    var carpetBoost by remember { mutableStateOf(client.cachedText(prefix + "control.carpetBoost") == "true") }
    var mainBrushPercent by remember { mutableStateOf(client.cachedNumber(prefix + "status.mainBrushLife")) }
    var mainBrushHours by remember { mutableStateOf(client.cachedNumber(prefix + "status.mainBrushLeft")) }
    var sideBrushPercent by remember { mutableStateOf(client.cachedNumber(prefix + "status.sideBrushLife")) }
    var sideBrushHours by remember { mutableStateOf(client.cachedNumber(prefix + "status.sideBrushLeft")) }
    var filterPercent by remember { mutableStateOf(client.cachedNumber(prefix + "status.filterLife")) }
    var filterHours by remember { mutableStateOf(client.cachedNumber(prefix + "status.filterLeft")) }
    var mopPercent by remember { mutableStateOf(client.cachedNumber(prefix + "status.mopLife")) }
    var mopHours by remember { mutableStateOf(client.cachedNumber(prefix + "status.mopLeft")) }
    var waterPercent by remember { mutableStateOf(client.cachedNumber(prefix + "water.percent")) }
    var waterRemainingArea by remember { mutableStateOf(client.cachedNumber(prefix + "water.remainingArea")) }
    var waterLearned by remember { mutableStateOf(client.cachedText(prefix + "water.learned") == "true") }
    var waterEmpty by remember { mutableStateOf(client.cachedText(prefix + "water.empty") == "true") }
    var pendingWaterRefill by remember { mutableStateOf(false) }
    var pendingReset by remember { mutableStateOf<Pair<String, String>?>(null) }
    var lastSelfClean by remember { mutableStateOf(client.cachedText(prefix + "status.lastStationSelfClean")) }
    var pendingSelfClean by remember { mutableStateOf(false) }
    var resettingPart by remember { mutableStateOf<String?>(null) }
    var lastCommandId by remember { mutableStateOf<String?>(null) }
    var roomsRaw by remember { mutableStateOf(client.cachedText(prefix + "rooms.roomsJson")) }
    var mapStatus by remember { mutableStateOf(client.cachedText(prefix + "rooms.mapStatus")) }
    var cleanStatus by remember { mutableStateOf(client.cachedText(prefix + "control.cleanRoomsStatus")) }
    var schedulesRaw by remember { mutableStateOf(client.cachedText(prefix + "timing.parsed")) }
    var scheduleStatus by remember { mutableStateOf(client.cachedText(prefix + "timing.status")) }
    var selectedRooms by remember { mutableStateOf(setOf<Int>()) }
    var roomCleanFeedback by remember { mutableStateOf<String?>(null) }
    var roomCleanFeedbackSuccess by remember { mutableStateOf(true) }
    var roomCleanFeedbackPending by remember { mutableStateOf(false) }
    LaunchedEffect(roomCleanFeedback, roomCleanFeedbackSuccess, roomCleanFeedbackPending) {
        if (roomCleanFeedback == "Reinigung gestartet" && roomCleanFeedbackSuccess && !roomCleanFeedbackPending) {
            delay(5000)
            if (roomCleanFeedback == "Reinigung gestartet") roomCleanFeedback = null
        }
    }
    var busy by remember { mutableStateOf(false) }
    var busyLabel by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var scheduleBusyId by remember { mutableStateOf<String?>(null) }
    var editingSchedule by remember { mutableStateOf<X20PlusScheduleUi?>(null) }
    var editTime by remember { mutableStateOf("") }
    val schedulePickerContext = LocalContext.current
    var editDays by remember { mutableStateOf(setOf<Int>()) }
    var editRepeat by remember { mutableStateOf(true) }
    var editMode by remember { mutableStateOf("1") }
    var editFan by remember { mutableStateOf("1") }
    var editWater by remember { mutableStateOf("64") }
    var editRooms by remember { mutableStateOf(setOf<Int>()) }
    val scope = rememberCoroutineScope()

    fun loadRoomAndScheduleData() {
        client.getTextState(serverUrl, prefix + "rooms.roomsJson") { roomsRaw = it ?: roomsRaw }
        client.getTextState(serverUrl, prefix + "rooms.mapStatus") { mapStatus = it ?: mapStatus }
        client.getTextState(serverUrl, prefix + "control.cleanRoomsStatus") { cleanStatus = it ?: cleanStatus }
        client.getTextState(serverUrl, prefix + "timing.parsed") { schedulesRaw = it ?: schedulesRaw }
        client.getTextState(serverUrl, prefix + "timing.status") { scheduleStatus = it ?: scheduleStatus }
    }

    // Reads only the adapter's values in ioBroker; no request reaches the robot.
    fun loadMaintenance() {
        client.getNumericState(serverUrl, prefix + "status.mainBrushLife") { mainBrushPercent = it ?: mainBrushPercent }
        client.getNumericState(serverUrl, prefix + "status.mainBrushLeft") { mainBrushHours = it ?: mainBrushHours }
        client.getNumericState(serverUrl, prefix + "status.sideBrushLife") { sideBrushPercent = it ?: sideBrushPercent }
        client.getNumericState(serverUrl, prefix + "status.sideBrushLeft") { sideBrushHours = it ?: sideBrushHours }
        client.getNumericState(serverUrl, prefix + "status.filterLife") { filterPercent = it ?: filterPercent }
        client.getNumericState(serverUrl, prefix + "status.filterLeft") { filterHours = it ?: filterHours }
        client.getNumericState(serverUrl, prefix + "status.mopLife") { mopPercent = it ?: mopPercent }
        client.getNumericState(serverUrl, prefix + "status.mopLeft") { mopHours = it ?: mopHours }
    }

    // Reads only the adapter's estimate in ioBroker; no request reaches the robot.
    fun loadWaterEstimate() {
        client.getNumericState(serverUrl, prefix + "water.percent") { waterPercent = it ?: waterPercent }
        client.getNumericState(serverUrl, prefix + "water.remainingArea") { waterRemainingArea = it ?: waterRemainingArea }
        client.getState(serverUrl, prefix + "water.learned") { value, _ -> if (value != null) waterLearned = value }
        client.getState(serverUrl, prefix + "water.empty") { value, _ -> if (value != null) waterEmpty = value }
    }

    LaunchedEffect(serverUrl, connected) {
        if (!connected) {
            adapter = false
        } else {
            loadRoomAndScheduleData()
            var lastMaintenanceRefresh = 0L
            while (true) {
                client.getState(serverUrl, prefix + "info.connection") { value, _ -> if (value != null) adapter = value }
                client.getNumericState(serverUrl, prefix + "status.battery") { battery = it ?: battery }
                client.getNumericState(serverUrl, prefix + "status.vacuumState") { state = it ?: state }
                client.getNumericState(serverUrl, prefix + "status.fault") { fault = it ?: fault }
                client.getTextState(serverUrl, prefix + "status.statusText") { robotStatusText = it ?: robotStatusText }
                client.getNumericState(serverUrl, prefix + "status.chargingState") { charging = it ?: charging }
                client.getNumericState(serverUrl, prefix + "status.cleaningTime") { cleaningTime = it ?: cleaningTime }
                client.getNumericState(serverUrl, prefix + "status.cleaningArea") { cleaningArea = it ?: cleaningArea }
                client.getNumericState(serverUrl, prefix + "control.cleaningMode") { cleaningMode = it ?: cleaningMode }
                client.getNumericState(serverUrl, prefix + "control.suction") { suction = it ?: suction }
                client.getNumericState(serverUrl, prefix + "control.mopMode") { water = it ?: water }
                client.getTextState(serverUrl, prefix + "control.carpetBoost") { carpetBoost = it == "true" }
                loadWaterEstimate()
                client.getTextState(serverUrl, prefix + "status.lastStationSelfClean") { lastSelfClean = it ?: lastSelfClean }
                if (System.currentTimeMillis() - lastMaintenanceRefresh >= 300_000L) {
                    loadMaintenance()
                    lastMaintenanceRefresh = System.currentTimeMillis()
                }
                delay(30_000)
            }
        }
    }

    val rooms = remember(roomsRaw) {
        runCatching {
            val json = org.json.JSONArray(roomsRaw ?: "[]")
            (0 until json.length()).mapNotNull { index ->
                val item = json.optJSONObject(index) ?: return@mapNotNull null
                val id = item.optInt("segmentId", -1)
                val name = item.optString("name").trim()
                if (id > 0 && name.isNotBlank()) id to name else null
            }
        }.getOrDefault(emptyList())
    }
    val schedules = remember(schedulesRaw) { parseX20PlusScheduleUi(schedulesRaw) }
    val stateCode = state?.toInt()
    val x20Watch = rememberRobotCommandWatch(stateCode)
    val batteryCharging = stateCode == 6 || charging == 1.0
    val statusLabel = when {
        !connected -> "Offline · letzter Stand"
        !adapter -> "Nicht verbunden"
        robotStatusText.equals("Fehler", true) && fault != null && fault != 0.0 -> "Störung · Fehlercode " + fault!!.toInt()
        !robotStatusText.isNullOrBlank() -> robotStatusText!!
        else -> x20PlusStatusLabel(stateCode)
    }

    fun command(id: String, label: String) {
        if (!connected || !adapter || busy) return
        busy = true
        busyLabel = label
        message = null
        lastCommandId = id
        if (id.startsWith("reset")) resettingPart = id
        client.setState(serverUrl, prefix + "control." + id, true) { ok, result ->
            busy = false
            busyLabel = null
            message = if (ok) label + " an den X20+ übergeben." else result
            if (!ok) { x20Watch.failed(result); if (id.startsWith("reset")) resettingPart = null }
            else {
                if (id.startsWith("reset")) scope.launch {
                    // Adapter 0.1.93 reads the reset part back right away; fetch it from ioBroker a few times.
                    repeat(3) { delay(3_000); loadMaintenance() }
                    if (resettingPart == id) resettingPart = null
                }
                val recheck: () -> Unit = { client.getNumericState(serverUrl, prefix + "status.vacuumState") { state = it ?: state } }
                when (id) {
                    "start" -> x20Watch.sent("Startbefehl gesendet …", "Reinigung läuft", recheck) { it in listOf(1, 7, 9, 10, 12, 22) }
                    "pause" -> x20Watch.sent("Pausebefehl gesendet …", "Pausiert", recheck) { it == 3 || it == 21 }
                    "returnToDock" -> x20Watch.sent("Rückkehrbefehl gesendet …", "Fährt zur Station", recheck) { it in listOf(5, 6, 13) }
                    "stationSelfClean" -> x20Watch.sent("Selbstreinigung gesendet …", "Selbstreinigung läuft", recheck) { it == 30 }
                    else -> x20Watch.sent("$label gesendet.", "$label gesendet.", recheck) { true }
                }
            }
        }
    }

    fun updateSetting(id: String, value: Int, label: String) {
        if (!connected || !adapter) return
        val oldValue = when (id) {
            "cleaningMode" -> cleaningMode
            "suction" -> suction
            "mopMode" -> water
            else -> null
        }
        fun update(v: Double) {
            when (id) {
                "cleaningMode" -> cleaningMode = v
                "suction" -> suction = v
                "mopMode" -> water = v
            }
        }
        update(value.toDouble())
        client.setNumericState(serverUrl, prefix + "control." + id, value.toDouble()) { ok, result ->
            if (ok) {
                message = label + " an den Adapter übergeben."
                client.getNumericState(serverUrl, prefix + "control." + id) { actual -> if (actual != null) update(actual) }
            } else {
                oldValue?.let { update(it) }
                message = result
            }
        }
    }

    fun refreshRooms() {
        if (!connected || !adapter || busy) return
        busy = true
        busyLabel = "Raumkarte wird aktualisiert"
        client.setState(serverUrl, prefix + "control.refreshRooms", true) { ok, result ->
            if (!ok) {
                busy = false
                busyLabel = null
                message = result
            } else scope.launch {
                delay(2500)
                loadRoomAndScheduleData()
                busy = false
                busyLabel = null
                message = mapStatus ?: "Raumkarten-Aktualisierung angefordert."
            }
        }
    }

    fun cleanSelectedRooms() {
        if (!connected || !adapter || busy || selectedRooms.isEmpty()) return
        val payload = org.json.JSONObject().put("rooms", org.json.JSONArray().apply {
            selectedRooms.sorted().forEach { id ->
                put(org.json.JSONObject()
                    .put("segmentId", id)
                    .put("repeat", 1)
                    .put("suction", suction?.toInt() ?: 1)
                    .put("water", water?.toInt() ?: 2))
            }
        }).toString()
        busy = true
        busyLabel = "Raumreinigung wird gestartet"
        client.setTextState(serverUrl, prefix + "control.cleanRooms", payload) { ok, result ->
            if (!ok) {
                busy = false
                busyLabel = null
                message = result
                roomCleanFeedbackSuccess = false
                roomCleanFeedback = "Reinigungsstart fehlgeschlagen: $result"
            } else {
                roomCleanFeedbackPending = false
                roomCleanFeedbackSuccess = true
                roomCleanFeedback = "Reinigung gestartet"
                scope.launch {
                    delay(1800)
                    client.getTextState(serverUrl, prefix + "control.cleanRoomsStatus") { latest ->
                        cleanStatus = latest ?: cleanStatus
                        val statusText = latest ?: ""
                        val failed = statusText.contains("not observed", true) || statusText.contains("fehlgeschlagen", true) || statusText.contains("error", true) || statusText.contains("fehler", true)
                        if (failed) {
                            roomCleanFeedbackSuccess = false
                            roomCleanFeedback = statusText
                        }
                    }
                    busy = false
                    busyLabel = null
                    message = cleanStatus ?: "Raumreinigungsauftrag an den Adapter übergeben."
                }
            }
        }
    }

    fun refreshSchedules() {
        if (!connected || !adapter || scheduleBusyId != null) return
        scheduleBusyId = "refresh"
        client.setState(serverUrl, prefix + "control.refreshSchedules", true) { ok, result ->
            if (!ok) {
                scheduleBusyId = null
                message = result
            } else scope.launch {
                delay(2200)
                loadRoomAndScheduleData()
                scheduleBusyId = null
                message = scheduleStatus ?: "Zeitpläne aktualisiert."
            }
        }
    }

    fun openScheduleEditor(schedule: X20PlusScheduleUi) {
        editingSchedule = schedule
        editTime = schedule.time
        editDays = schedule.weekdays.toSet()
        editRepeat = schedule.repeat
        editMode = schedule.cleaningMode.toString()
        editFan = schedule.fanSpeed.toString()
        editWater = schedule.waterLevel.toString()
        editRooms = schedule.roomIds.toSet()
    }

    fun saveScheduleEdit(schedule: X20PlusScheduleUi) {
        if (!connected || !adapter || scheduleBusyId != null) return
        val days = editDays.sorted()
        val roomIds = editRooms.sorted()
        if (editRepeat && days.isEmpty()) {
            message = "Bitte mindestens einen Wochentag auswählen oder Wiederholen ausschalten."
            return
        }
        if (roomIds.isEmpty()) {
            message = "Bitte mindestens einen Bereich auswählen."
            return
        }
        val update = JSONObject()
            .put("time", editTime.trim())
            .put("weekdays", JSONArray(if (editRepeat) days else emptyList<Int>()))
            .put("repeat", editRepeat)
            .put("cleaningMode", editMode.toInt())
            .put("fanSpeed", editFan.toInt())
            .put("waterLevel", editWater.toInt())
            .put("roomIds", JSONArray(roomIds))
        val payload = JSONObject().put("id", schedule.id).put("update", update).toString()
        scheduleBusyId = schedule.id
        editingSchedule = null
        message = "Zeitplan wird gespeichert und am Roboter geprüft…"
        client.setTextState(serverUrl, prefix + "control.updateSchedule", payload) { ok, result ->
            if (!ok) {
                scheduleBusyId = null
                message = result
            } else scope.launch {
                var done = false
                for (attempt in 0 until 60) {
                    if (done) break
                    delay(1000)
                    client.getTextState(serverUrl, prefix + "timing.status") { latest ->
                        if (latest != null) {
                            scheduleStatus = latest
                            if (latest.contains("direkt am Roboter bestätigt") || latest.contains("von Xiaomi angenommen") || latest.contains("Zeitplanbearbeitung fehlgeschlagen")) {
                                done = true
                                client.getTextState(serverUrl, prefix + "timing.parsed") { schedulesRaw = it ?: schedulesRaw }
                                scheduleBusyId = null
                                message = latest
                            }
                        }
                    }
                }
                if (!done) {
                    scheduleBusyId = null
                    message = "Keine abschließende Rückmeldung. Bitte Zeitpläne aktualisieren."
                }
            }
        }
    }

    fun setScheduleEnabled(schedule: X20PlusScheduleUi, enabled: Boolean) {
        if (!connected || !adapter || scheduleBusyId != null || schedule.parseError != null) return
        scheduleBusyId = schedule.id
        message = "Änderung wird an Xiaomi Home übertragen…"
        val payload = org.json.JSONObject().put("id", schedule.id).put("enabled", enabled).toString()
        client.setTextState(serverUrl, prefix + "control.setScheduleEnabled", payload) { ok, result ->
            if (!ok) {
                scheduleBusyId = null
                message = result
            } else {
                scope.launch {
                    var confirmed = false
                    repeat(12) {
                        if (!confirmed) {
                            delay(1000)
                            client.getTextState(serverUrl, prefix + "timing.status") { latest ->
                                if (latest != null) {
                                    scheduleStatus = latest
                                    if (latest.contains("per Readback bestätigt") || latest.contains("Zeitplanänderung fehlgeschlagen")) {
                                        confirmed = true
                                        client.getTextState(serverUrl, prefix + "timing.parsed") { schedulesRaw = it ?: schedulesRaw }
                                        scheduleBusyId = null
                                        message = latest
                                    }
                                }
                            }
                        }
                    }
                    if (!confirmed) {
                        scheduleBusyId = null
                        message = "Noch keine abschließende Rückmeldung vom Adapter. Bitte Zeitpläne aktualisieren."
                    }
                }
            }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, "Zurück", tint = Blue) }
            Column {
                Text("Xiaomi X20+", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = text)
                Text("Saugroboter · Steuerung und Status", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        ReorderableCards("x20DetailOrder", listOf("status", "control", "settings", "rooms", "schedules", "water", "maintenance")) { cardId -> when (cardId) {
        "status" -> CardBlock(panel, text, "Gerätestatus", "Daten aus dem Xiaomi-X20+-Adapter", Icons.Default.CleaningServices) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                X20PlusProductPhoto(124.dp)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(statusLabel, color = if (connected && adapter && (!robotStatusText.equals("Fehler", true) || fault == null || fault == 0.0)) text else MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Akku: ", color = text, fontSize = 14.sp)
                        Text(battery?.let { it.toInt().toString() + " %" } ?: "—", color = robotBatteryColor(battery, batteryCharging), fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Text("Reinigungsart: " + x20PlusCleaningModeLabel(cleaningMode?.toInt()), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp)
                }
            }
            battery?.let { LinearProgressIndicator(progress = { (it / 100.0).toFloat().coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth(), color = robotBatteryColor(battery, batteryCharging)) }
            if (robotStatusText.equals("Fehler", true) && fault != null && fault != 0.0) DiagnosticText("Fehlercode: " + fault!!.toInt(), color = Color(0xFFD62828), fontSize = 12.sp)
            if (cleaningTime != null || cleaningArea != null) {
                Text("Aktueller Vorgang: " + (cleaningTime?.toInt()?.toString() ?: "—") + " min · " + (cleaningArea?.toInt()?.toString() ?: "—") + " m² bearbeitet", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp)
            }
        }

        "control" -> CardBlock(panel, text, "Steuerung", "Reinigung starten, fortsetzen oder pausieren", Icons.Default.Gamepad) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                RoidmiActionButton("Start / Fortsetzen", Icons.Default.PlayArrow, enabled = connected && adapter && !busy && stateCode !in X20_PLUS_WORKING_STATES, primary = true, modifier = Modifier.weight(1.4f), maxLines = 2) {
                    command("start", "Start / Fortsetzen")
                }
                RoidmiActionButton("Pause", Icons.Default.Pause, enabled = connected && adapter && !busy, modifier = Modifier.weight(1f)) {
                    command("pause", "Pause")
                }
                RoidmiActionButton("Zur Station", Icons.Default.Home, enabled = connected && adapter && !busy && stateCode != 5 && stateCode != 6 && stateCode != 13, modifier = Modifier.weight(1.2f)) {
                    command("returnToDock", "Rückkehr zur Station")
                }
            }
            if (busy) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                busyLabel?.let { Text(it + " …", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp) }
            }
            if (lastCommandId != "stationSelfClean") {
                RobotCommandFeedback(x20Watch)
                DiagnosticText(message, fontSize = 11.sp)
            }
        }

        "settings" -> CardBlock(panel, text, "Reinigungseinstellungen", "Reinigungsart, Saugleistung und Wasserfluss", Icons.Default.Settings) {
            Text("Reinigungsart", color = text, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf("Saugen", "Saugen und Wischen", "Wischen", "Saugen vor Wischen").forEachIndexed { position, label ->
                    val adapterMode = listOf(2, 0, 1, 3)[position]
                    RoidmiLevelChoice(label, selected = cleaningMode?.toInt() == adapterMode, enabled = connected && adapter, icon = Icons.Default.CleaningServices, modifier = Modifier.weight(1f), maxLines = if (position == 1 || position == 3) 2 else 1) {
                        updateSetting("cleaningMode", adapterMode, "Reinigungsart")
                    }
                }
            }
            Text(x20PlusCleaningModeLabel(cleaningMode?.toInt()), color = Blue, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            Divider()
            Text("Saugleistung", color = text, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf("Leise", "Standard", "Stark", "Turbo").forEachIndexed { level, label ->
                    RoidmiLevelChoice(label, selected = suction?.toInt() == level, enabled = connected && adapter, icon = Icons.Default.Air, modifier = Modifier.weight(1f)) {
                        updateSetting("suction", level, "Saugleistung")
                    }
                }
            }
            Divider()
            Text("Wassermenge", color = text, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf("Niedrig", "Mittel", "Hoch").forEachIndexed { index, label ->
                    val level = index + 1
                    RoidmiLevelChoice(label, selected = water?.toInt() == level, enabled = connected && adapter, icon = Icons.Default.WaterDrop, modifier = Modifier.weight(1f), accent = Color(0xFF159A9C)) {
                        updateSetting("mopMode", level, "Wassermenge")
                    }
                }
            }
            Divider()
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Teppich-Boost", color = text, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                    Text("Saugleistung auf Teppichen erhöhen", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 10.sp)
                }
                Switch(checked = carpetBoost, enabled = connected && adapter && !busy, onCheckedChange = { enabled ->
                    carpetBoost = enabled
                    client.setState(serverUrl, prefix + "control.carpetBoost", enabled) { ok, result ->
                        if (!ok) {
                            carpetBoost = !enabled
                            message = result
                        } else message = "Teppich-Boost an den Adapter übergeben."
                    }
                })
            }
        }

        "rooms" -> CardBlock(panel, text, "Reinigungsbereiche", "Alle Bereiche oder einzelne Räume reinigen", Icons.Default.Map) {
            if (rooms.isEmpty()) {
                Text("Noch keine Raumkarte geladen. Die Xiaomi-Raumkarte kann hier aktualisiert werden.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp)
            } else {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = { selectedRooms = if (selectedRooms.size == rooms.size) emptySet() else rooms.map { it.first }.toSet() }) {
                        Text(if (selectedRooms.size == rooms.size) "Auswahl aufheben" else "Alle Räume auswählen")
                    }
                }
                rooms.chunked(2).forEach { roomRow ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        roomRow.forEach { (id, name) ->
                            Row(Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).clickable { selectedRooms = if (id in selectedRooms) selectedRooms - id else selectedRooms + id }.padding(horizontal = 3.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(checked = id in selectedRooms, onCheckedChange = { checked -> selectedRooms = if (checked) selectedRooms + id else selectedRooms - id }, modifier = Modifier.size(30.dp))
                                Text(name, color = text, fontWeight = FontWeight.SemiBold, fontSize = 11.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        if (roomRow.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
                Button(onClick = { cleanSelectedRooms() }, enabled = connected && adapter && selectedRooms.isNotEmpty() && !busy, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Default.PlayArrow, null)
                    Spacer(Modifier.width(8.dp))
                    Text("Ausgewählte Räume reinigen")
                }
                RobotActionFeedback(roomCleanFeedback, roomCleanFeedbackSuccess, roomCleanFeedbackPending)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = { refreshRooms() }, enabled = connected && adapter && !busy) {
                    Icon(Icons.Default.Refresh, null)
                    Spacer(Modifier.width(5.dp))
                    Text("Raumkarte aktualisieren")
                }
            }
            DiagnosticText(mapStatus)
            DiagnosticText(cleanStatus)
        }

        "schedules" -> CardBlock(panel, text, "Zeitpläne", "Gespeicherte Reinigungszeiten aus Xiaomi Home", Icons.Default.Schedule) {
            if (schedules.isEmpty()) {
                Text(if (schedulesRaw == null) "Zeitpläne werden geladen oder wurden noch nicht synchronisiert." else "Keine gespeicherten Zeitpläne gefunden.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp)
            }
            schedules.forEach { schedule ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(schedule.time + "  ·  " + schedule.weekdaysText, color = text, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        Text(schedule.cleaningModeText + " · " + schedule.fanSpeedText, color = text, fontSize = 11.sp)
                        Text("Wasser: " + schedule.waterLevelText + " · Räume: " + schedule.roomsText, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 10.sp)
                        schedule.parseError?.let { DiagnosticText("Nicht vollständig lesbar: " + it, color = Color(0xFFD97706)) }
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Switch(checked = schedule.enabled, enabled = connected && adapter && scheduleBusyId == null && schedule.parseError == null, onCheckedChange = { enabled -> setScheduleEnabled(schedule, enabled) })
                        TextButton(onClick = { openScheduleEditor(schedule) }, enabled = connected && adapter && scheduleBusyId == null && schedule.parseError == null) {
                            Icon(Icons.Default.Edit, null, modifier = Modifier.size(16.dp))
                            Text("Bearbeiten", fontSize = 10.sp)
                        }
                    }
                }
                Divider()
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                if (scheduleBusyId != null) CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                OutlinedButton(onClick = { refreshSchedules() }, enabled = connected && adapter && scheduleBusyId == null) {
                    Icon(Icons.Default.Refresh, null)
                    Spacer(Modifier.width(6.dp))
                    Text("Aktualisieren")
                }
            }
            DiagnosticText(scheduleStatus)
        }
        "water" -> CardBlock(panel, text, "Frischwasser", "Geschätzter Füllstand des Tanks in der Station", Icons.Default.WaterDrop) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    X20PlusWaterRow(waterPercent, waterRemainingArea, waterEmpty, text)
                }
                TextButton(enabled = connected && waterPercent != null, onClick = { pendingWaterRefill = true }) { Text("Aufgefüllt", fontSize = 10.sp) }
            }
            // Nur Hinweise, solange noch nichts gelernt ist; „gelernt“ und „zuletzt aufgefüllt“ entfallen (Nutzerwunsch 03.12.2026).
            when {
                waterPercent == null -> "Noch keine Schätzung vom Adapter (ab Roidmi-Adapter 0.1.80)."
                !waterLearned -> "Schätzung mit Herstellerwert (4 l für etwa 280 m²), lernt beim ersten Leerlaufen dazu."
                else -> null
            }?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 10.sp) }
        }
        "maintenance" -> CardBlock(panel, text, "Wartung", "Verbleibende Lebensdauer der Verschleißteile", Icons.Default.Build) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { Box(Modifier.weight(1f)) { X20PlusMaintenanceRow(if (resettingPart == "resetMainBrush") "Hauptbürste – wird zurückgesetzt …" else "Hauptbürste", mainBrushPercent, mainBrushHours, text) }; TextButton(onClick = { pendingReset = "resetMainBrush" to "Hauptbürste" }) { Text("Reset", fontSize = 10.sp) } }
            Divider()
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { Box(Modifier.weight(1f)) { X20PlusMaintenanceRow(if (resettingPart == "resetSideBrush") "Seitenbürste – wird zurückgesetzt …" else "Seitenbürste", sideBrushPercent, sideBrushHours, text) }; TextButton(onClick = { pendingReset = "resetSideBrush" to "Seitenbürste" }) { Text("Reset", fontSize = 10.sp) } }
            Divider()
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { Box(Modifier.weight(1f)) { X20PlusMaintenanceRow(if (resettingPart == "resetFilter") "Filter – wird zurückgesetzt …" else "Filter", filterPercent, filterHours, text) }; TextButton(onClick = { pendingReset = "resetFilter" to "Filter" }) { Text("Reset", fontSize = 10.sp) } }
            Divider()
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { Box(Modifier.weight(1f)) { X20PlusMaintenanceRow(if (resettingPart == "resetMop") "Wischmopps – wird zurückgesetzt …" else "Wischmopps", mopPercent, mopHours, text) }; TextButton(onClick = { pendingReset = "resetMop" to "Wischmopps" }) { Text("Reset", fontSize = 10.sp) } }
            Divider()
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Selbstreinigung der Station", color = text, fontSize = 14.sp)
                    Text("Letzte: " + x20PlusSelfCleanAgo(lastSelfClean), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp)
                }
                TextButton(
                    enabled = connected && adapter && !busy && stateCode in X20_PLUS_DOCKED_STATES,
                    onClick = { pendingSelfClean = true }
                ) { Text("Starten", fontSize = 10.sp) }
            }
            if (stateCode != null && stateCode !in X20_PLUS_DOCKED_STATES && stateCode != 30) {
                Text("Starten geht nur, wenn der Roboter in der Station steht.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 10.sp)
            }
            if (lastCommandId == "stationSelfClean") {
                RobotCommandFeedback(x20Watch)
                DiagnosticText(message, fontSize = 11.sp)
            }
            Text(
                "Die Werte werden vom X20+-Adapter ungefähr alle fünf Minuten aktualisiert.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 10.sp
            )
        }

        } }
        editingSchedule?.let { schedule ->
            HomePilotDialog(
                onDismissRequest = { if (scheduleBusyId == null) editingSchedule = null },
                title = { Text("Zeitplan #${schedule.id} bearbeiten") },
                text = {
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                val parts = editTime.split(":")
                                val hour = parts.getOrNull(0)?.toIntOrNull()?.coerceIn(0, 23) ?: 10
                                val minute = parts.getOrNull(1)?.toIntOrNull()?.coerceIn(0, 59) ?: 0
                                android.app.TimePickerDialog(
                                    schedulePickerContext,
                                    { _, selectedHour, selectedMinute -> editTime = "%02d:%02d".format(selectedHour, selectedMinute) },
                                    hour, minute, true
                                ).show()
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Uhrzeit: $editTime", modifier = Modifier.weight(1f), textAlign = TextAlign.Start)
                            Icon(Icons.Default.Schedule, contentDescription = "Uhrzeit auswählen")
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = editRepeat, onCheckedChange = { editRepeat = it; if (!it) editDays = emptySet() })
                            Text("Wiederholen")
                        }
                        if (editRepeat) {
                            Text("Wochentage auswählen", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                            listOf(listOf(0 to "Mo", 1 to "Di", 2 to "Mi", 3 to "Do"), listOf(4 to "Fr", 5 to "Sa", 6 to "So")).forEach { row ->
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    row.forEach { (day, label) ->
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Checkbox(checked = day in editDays, onCheckedChange = { checked -> editDays = if (checked) editDays + day else editDays - day })
                                            Text(label, fontSize = 13.sp)
                                        }
                                    }
                                }
                            }
                        } else Text("Einmaliger Zeitplan", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        ScheduleChoice("Reinigungsmodus", editMode, listOf("16" to "Nur Saugen", "32" to "Saugen und Wischen", "48" to "Nur Wischen", "64" to "Saugen vor Wischen")) { editMode = it }
                        ScheduleChoice("Saugleistung", editFan, listOf("0" to "Leise", "1" to "Standard", "2" to "Mittel", "3" to "Turbo")) { editFan = it }
                        ScheduleChoice("Wasserstufe", editWater, listOf("0" to "Automatisch", "1" to "Niedrig", "2" to "Mittel", "3" to "Hoch")) { editWater = it }
                        Text("Bereiche", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                        ScheduleRoomPicker(roomsRaw, editRooms) { editRooms = it }
                        Text("Die Eingaben werden vor dem Schreiben geprüft. Andere Zeitpläne bleiben unverändert.", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                },
                confirmButton = { TextButton(onClick = { saveScheduleEdit(schedule) }) { Text("Speichern") } },
                dismissButton = { TextButton(onClick = { editingSchedule = null }) { Text("Abbrechen") } }
            )
        }

        if (pendingWaterRefill) {
            HomePilotDialog(
                onDismissRequest = { pendingWaterRefill = false },
                title = { Text("Frischwassertank aufgefüllt?") },
                text = { Text("Die Schätzung wird auf voll gesetzt. Den Tank dafür bitte ganz füllen, sonst lernt der Adapter einen zu niedrigen Verbrauch.") },
                confirmButton = {
                    TextButton(onClick = {
                        pendingWaterRefill = false
                        client.setState(serverUrl, prefix + "water.refilled", true) { ok, result ->
                            if (!ok) message = result
                            else scope.launch {
                                delay(1500)
                                loadWaterEstimate()
                                message = "Frischwassertank als aufgefüllt gemeldet."
                            }
                        }
                    }) { Text("Aufgefüllt") }
                },
                dismissButton = { TextButton(onClick = { pendingWaterRefill = false }) { Text("Abbrechen") } }
            )
        }

        if (pendingSelfClean) {
            HomePilotDialog(
                onDismissRequest = { pendingSelfClean = false },
                title = { Text("Selbstreinigung der Station starten?") },
                text = {
                    Text(
                        "1. Der Roboter fährt aus der Station, die Station füllt die Waschschale mit Wasser.\n" +
                            "2. Waschschale und Pad-Reiniger säubern.\n" +
                            "3. Nach etwa 3 Minuten pumpt die Station das Wasser ab.\n" +
                            "4. Danach den Roboter zurück in die Station stellen."
                    )
                },
                confirmButton = { TextButton(onClick = { pendingSelfClean = false; command("stationSelfClean", "Selbstreinigung der Station") }) { Text("Starten") } },
                dismissButton = { TextButton(onClick = { pendingSelfClean = false }) { Text("Abbrechen") } }
            )
        }

        pendingReset?.let { (id, label) ->
            HomePilotDialog(
                onDismissRequest = { pendingReset = null },
                title = { Text("${label} zurücksetzen?") },
                text = { Text("Nur bestätigen, wenn das Verschleißteil tatsächlich gereinigt oder ersetzt wurde. Der Wartungszähler in Xiaomi Home wird zurückgesetzt.") },
                confirmButton = { TextButton(onClick = { pendingReset = null; command(id, "${label} zurücksetzen") }) { Text("Zurücksetzen") } },
                dismissButton = { TextButton(onClick = { pendingReset = null }) { Text("Abbrechen") } }
            )
        }
    }
}

@Composable private fun RoidmiHomeTile(serverUrl: String, connected: Boolean, client: IoBrokerClient, panel: Color, text: Color, onOpen: () -> Unit) {
    var adapter by remember { mutableStateOf(client.cachedText("roidmi.0.evePlus.info.connection") == "true") }; var battery by remember { mutableStateOf(client.cachedNumber("roidmi.0.evePlus.status.battery")) }; var charging by remember { mutableStateOf(client.cachedNumber("roidmi.0.evePlus.status.charging")) }; var state by remember { mutableStateOf(client.cachedNumber("roidmi.0.evePlus.status.state")) }; var error by remember { mutableStateOf(client.cachedNumber("roidmi.0.evePlus.status.errorCode")) }
    LaunchedEffect(serverUrl, connected) {
        if (connected) {
            client.cachedNumber("roidmi.0.evePlus.status.battery")?.let { battery = it }
            client.cachedNumber("roidmi.0.evePlus.status.state")?.let { state = it }
            while (true) {
                client.getState(serverUrl, "roidmi.0.evePlus.info.connection") { v, _ -> if (v != null) adapter = v }
                client.getNumericState(serverUrl, "roidmi.0.evePlus.status.battery") { battery = it ?: battery }
                client.getNumericState(serverUrl, "roidmi.0.evePlus.status.charging") { charging = it ?: charging }
                client.getNumericState(serverUrl, "roidmi.0.evePlus.status.state") { state = it ?: state }
                client.getNumericState(serverUrl, "roidmi.0.evePlus.status.errorCode") { error = it ?: error }
                delay(30_000)
            }
        }
    }
    CardBlock(panel, text, "Roidmi EVE Plus", "Saugroboter · Status und Steuerung öffnen", Icons.Default.CleaningServices, action = onOpen) {
        Row(Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) { RoidmiProductPhoto(104.dp); Spacer(Modifier.width(14.dp)); Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(
                when {
                    !connected -> "Offline · letzter Stand"
                    adapter && error != null && error != 0.0 -> roidmiErrorLabel(error!!.toInt())
                    adapter -> state?.let { roidmiStateLabel(it.toInt()) } ?: "Status wird geladen"
                    else -> "Nicht verbunden"
                },
                color = if (connected && adapter && error == 0.0) text else MaterialTheme.colorScheme.onSurfaceVariant,
                fontWeight = FontWeight.SemiBold,
                fontSize = 14.sp
            )
            Row(verticalAlignment = Alignment.CenterVertically) { Text("Akku: ", color = text, fontSize = 13.sp); Text(battery?.let { it.toInt().toString() + " %" } ?: "—", color = robotBatteryColor(battery, state?.toInt() == 6 || charging == 1.0), fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
            Text("Zur Robotersteuerung  ›", color = Blue, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        } }
    }
}
@Composable private fun RoidmiDetailScreen(serverUrl: String, connected: Boolean, client: IoBrokerClient, panel: Color, text: Color, onBack: () -> Unit) {
    var adapter by remember { mutableStateOf(client.cachedText("roidmi.0.evePlus.info.connection") == "true") }; var battery by remember { mutableStateOf(client.cachedNumber("roidmi.0.evePlus.status.battery")) }; var charging by remember { mutableStateOf(client.cachedNumber("roidmi.0.evePlus.status.charging")) }; var state by remember { mutableStateOf(client.cachedNumber("roidmi.0.evePlus.status.state")) }; var error by remember { mutableStateOf(client.cachedNumber("roidmi.0.evePlus.status.errorCode")) }; var fan by remember { mutableStateOf(client.cachedNumber("roidmi.0.evePlus.status.fanSpeed")) }; var sweep by remember { mutableStateOf(client.cachedNumber("roidmi.0.evePlus.status.sweepType")) }; var water by remember { mutableStateOf(client.cachedNumber("roidmi.0.evePlus.status.waterLevel")) }; var customizeRooms by remember { mutableStateOf(client.cachedNumber("roidmi.0.evePlus.status.individual")) }; var doubleClean by remember { mutableStateOf(client.cachedNumber("roidmi.0.evePlus.status.doubleClean")) }; var moppingPath by remember { mutableStateOf(client.cachedNumber("roidmi.0.evePlus.status.pathType")) }; var roomsRaw by remember { mutableStateOf(client.cachedText("roidmi.0.evePlus.map.roomsJson")) }; var mapId by remember { mutableStateOf(client.cachedNumber("roidmi.0.evePlus.map.mapId")) }
    var selected by remember { mutableStateOf(setOf<Int>()) }; var busy by remember { mutableStateOf(false) }; var message by remember { mutableStateOf<String?>(null) }; var showResumeConfirm by remember { mutableStateOf(false) }
    var mainBrushPercent by remember { mutableStateOf(client.cachedNumber("roidmi.0.evePlus.status.mainBrushLife")) }
    var mainBrushMinutes by remember { mutableStateOf(client.cachedNumber("roidmi.0.evePlus.status.mainBrushLeftMinutes")) }
    var sideBrushPercent by remember { mutableStateOf(client.cachedNumber("roidmi.0.evePlus.status.sideBrushLife")) }
    var sideBrushMinutes by remember { mutableStateOf(client.cachedNumber("roidmi.0.evePlus.status.sideBrushLeftMinutes")) }
    var filterPercent by remember { mutableStateOf(client.cachedNumber("roidmi.0.evePlus.status.filterLife")) }
    var filterMinutes by remember { mutableStateOf(client.cachedNumber("roidmi.0.evePlus.status.filterLeftMinutes")) }
    var sensorPercent by remember { mutableStateOf(client.cachedNumber("roidmi.0.evePlus.status.sensorDirtyLife")) }
    var sensorMinutes by remember { mutableStateOf(client.cachedNumber("roidmi.0.evePlus.status.sensorDirtyLeftMinutes")) }
    var pendingReset by remember { mutableStateOf<Pair<String, String>?>(null) }
    var eveSchedulesParsed by remember { mutableStateOf(client.cachedText("roidmi.0.evePlus.timing.parsed")) }
    var eveSchedulesRaw by remember { mutableStateOf(client.cachedText("roidmi.0.evePlus.timing.raw")) }
    var eveScheduleLastUpdate by remember { mutableStateOf(client.cachedText("roidmi.0.evePlus.timing.lastUpdate")) }
    var eveScheduleBusy by remember { mutableStateOf(false) }
    var eveScheduleMessage by remember { mutableStateOf<String?>(null) }
    var editingEveSchedule by remember { mutableStateOf<EvePlusScheduleUi?>(null) }
    var eveEditTime by remember { mutableStateOf("09:00") }
    var eveEditEnabled by remember { mutableStateOf(false) }
    var eveEditDays by remember { mutableStateOf(setOf<Int>()) }
    var eveEditFan by remember { mutableStateOf("2") }
    var eveEditWater by remember { mutableStateOf("0") }
    var eveEditRooms by remember { mutableStateOf(setOf<Int>()) }
    val eveScheduleScope = rememberCoroutineScope()
    val eveSchedulePickerContext = LocalContext.current
    var eveLastCommandTime by remember { mutableStateOf(client.cachedText("roidmi.0.evePlus.control.lastCommandTime")) }
    LaunchedEffect(serverUrl, connected) {
        if (connected) {
            // Zeitpläne beim Öffnen aus ioBroker laden; keinen zusätzlichen Roboter-Refresh auslösen.
            client.getTextState(serverUrl, "roidmi.0.evePlus.timing.raw") { eveSchedulesRaw = it ?: eveSchedulesRaw }
            client.getTextState(serverUrl, "roidmi.0.evePlus.timing.parsed") { eveSchedulesParsed = it ?: eveSchedulesParsed }
            client.getTextState(serverUrl, "roidmi.0.evePlus.timing.lastUpdate") { eveScheduleLastUpdate = it ?: eveScheduleLastUpdate }
            client.getTextState(serverUrl, "roidmi.0.evePlus.control.lastCommandTime") { eveLastCommandTime = it ?: eveLastCommandTime }
            client.cachedText("roidmi.0.evePlus.map.roomsJson")?.let { roomsRaw = it }
            client.cachedNumber("roidmi.0.evePlus.map.mapId")?.let { mapId = it }
            while (true) {
                client.getState(serverUrl, "roidmi.0.evePlus.info.connection") { v, _ -> if (v != null) adapter = v }
                client.getNumericState(serverUrl, "roidmi.0.evePlus.status.battery") { battery = it ?: battery }
                client.getNumericState(serverUrl, "roidmi.0.evePlus.status.charging") { charging = it ?: charging }
                client.getNumericState(serverUrl, "roidmi.0.evePlus.status.state") { state = it ?: state }
                client.getNumericState(serverUrl, "roidmi.0.evePlus.status.errorCode") { error = it ?: error }
                client.getNumericState(serverUrl, "roidmi.0.evePlus.status.fanSpeed") { fan = it ?: fan }
                client.getNumericState(serverUrl, "roidmi.0.evePlus.status.sweepType") { sweep = it ?: sweep }
                client.getNumericState(serverUrl, "roidmi.0.evePlus.status.waterLevel") { water = it ?: water }
                client.getNumericState(serverUrl, "roidmi.0.evePlus.status.individual") { customizeRooms = it ?: customizeRooms }
                client.getNumericState(serverUrl, "roidmi.0.evePlus.status.doubleClean") { doubleClean = it ?: doubleClean }
                client.getNumericState(serverUrl, "roidmi.0.evePlus.status.pathType") { moppingPath = it ?: moppingPath }
                client.getNumericState(serverUrl, "roidmi.0.evePlus.status.mainBrushLife") { mainBrushPercent = it ?: mainBrushPercent }
                client.getNumericState(serverUrl, "roidmi.0.evePlus.status.mainBrushLeftMinutes") { mainBrushMinutes = it ?: mainBrushMinutes }
                client.getNumericState(serverUrl, "roidmi.0.evePlus.status.sideBrushLife") { sideBrushPercent = it ?: sideBrushPercent }
                client.getNumericState(serverUrl, "roidmi.0.evePlus.status.sideBrushLeftMinutes") { sideBrushMinutes = it ?: sideBrushMinutes }
                client.getNumericState(serverUrl, "roidmi.0.evePlus.status.filterLife") { filterPercent = it ?: filterPercent }
                client.getNumericState(serverUrl, "roidmi.0.evePlus.status.filterLeftMinutes") { filterMinutes = it ?: filterMinutes }
                client.getNumericState(serverUrl, "roidmi.0.evePlus.status.sensorDirtyLife") { sensorPercent = it ?: sensorPercent }
                client.getNumericState(serverUrl, "roidmi.0.evePlus.status.sensorDirtyLeftMinutes") { sensorMinutes = it ?: sensorMinutes }
                client.getTextState(serverUrl, "roidmi.0.evePlus.map.roomsJson") { roomsRaw = it ?: roomsRaw }
                client.getNumericState(serverUrl, "roidmi.0.evePlus.map.mapId") { mapId = it ?: mapId }
                delay(30_000)
            }
        }
    }
    val rooms = remember(roomsRaw) { runCatching { val j = org.json.JSONArray(roomsRaw ?: "[]"); (0 until j.length()).mapNotNull { i -> val o = j.optJSONObject(i) ?: return@mapNotNull null; val id = o.optInt("id", -1); val name = o.optString("name").trim(); if (id > 0 && name.isNotBlank()) id to name else null } }.getOrDefault(emptyList()) }
    val eveSchedules = remember(eveSchedulesParsed) { parseEvePlusScheduleUi(eveSchedulesParsed) }
    fun loadEveScheduleStates() {
        client.getTextState(serverUrl, "roidmi.0.evePlus.timing.raw") { eveSchedulesRaw = it ?: eveSchedulesRaw }
        client.getTextState(serverUrl, "roidmi.0.evePlus.timing.parsed") { eveSchedulesParsed = it ?: eveSchedulesParsed }
        client.getTextState(serverUrl, "roidmi.0.evePlus.timing.lastUpdate") { eveScheduleLastUpdate = it ?: eveScheduleLastUpdate }
        client.getTextState(serverUrl, "roidmi.0.evePlus.control.lastCommandTime") { eveLastCommandTime = it ?: eveLastCommandTime }
    }
    fun refreshEveSchedules() {
        if (!connected || !adapter || eveScheduleBusy) return
        eveScheduleBusy = true
        eveScheduleMessage = "Zeitpläne werden direkt vom Roboter gelesen…"
        val previousUpdate = eveScheduleLastUpdate
        client.setState(serverUrl, "roidmi.0.evePlus.control.refreshTiming", true) { ok, result ->
            if (!ok) {
                eveScheduleBusy = false
                eveScheduleMessage = result
            } else eveScheduleScope.launch {
                delay(4500)
                client.getTextState(serverUrl, "roidmi.0.evePlus.timing.lastUpdate") { latestUpdate ->
                    if (!latestUpdate.isNullOrBlank()) {
                        eveScheduleLastUpdate = latestUpdate
                        eveScheduleMessage = if (latestUpdate != previousUpdate) {
                            "Zeitpläne erfolgreich aktualisiert."
                        } else {
                            "Aktualisierung angefordert. Der Zeitstempel hat sich nicht geändert."
                        }
                    } else {
                        eveScheduleMessage = "Aktualisierung angefordert – Rückmeldung steht noch aus."
                    }
                    client.getTextState(serverUrl, "roidmi.0.evePlus.timing.raw") { latestRaw -> eveSchedulesRaw = latestRaw ?: eveSchedulesRaw }
                    client.getTextState(serverUrl, "roidmi.0.evePlus.timing.parsed") { latestParsed -> eveSchedulesParsed = latestParsed ?: eveSchedulesParsed }
                    eveScheduleBusy = false
                }
            }
        }
    }
    fun openEveScheduleEditor(schedule: EvePlusScheduleUi) {
        editingEveSchedule = schedule
        eveEditTime = schedule.timeText
        eveEditEnabled = schedule.enabled
        eveEditDays = schedule.weekdays.toSet()
        eveEditFan = schedule.fanSpeed.toString()
        eveEditWater = schedule.waterLevel.toString()
        eveEditRooms = schedule.roomIds.toSet()
    }
    fun saveEveScheduleEdit(schedule: EvePlusScheduleUi) {
        if (!connected || !adapter || eveScheduleBusy) return
        val snapshot = eveSchedulesRaw
        if (snapshot.isNullOrBlank()) {
            eveScheduleMessage = "Bitte zuerst die Zeitpläne aktualisieren."
            return
        }
        val parts = eveEditTime.split(":")
        val hour = parts.getOrNull(0)?.toIntOrNull()
        val minute = parts.getOrNull(1)?.toIntOrNull()
        if (hour == null || minute == null || hour !in 0..23 || minute !in 0..59 || parts.size != 2) {
            eveScheduleMessage = "Bitte eine gültige Uhrzeit auswählen."
            return
        }
        if (eveEditDays.isEmpty() && eveEditDays != schedule.weekdays.toSet()) {
            eveScheduleMessage = "Bitte mindestens einen Wochentag auswählen."
            return
        }
        if (rooms.isNotEmpty() && eveEditRooms.isEmpty() && eveEditRooms != schedule.roomIds.toSet()) {
            eveScheduleMessage = "Bitte mindestens einen Raum auswählen."
            return
        }
        val update = org.json.JSONObject()
        val timeSeconds = hour * 3600 + minute * 60
        if (timeSeconds != schedule.timeSeconds) update.put("timeSeconds", timeSeconds)
        if (eveEditEnabled != schedule.enabled) update.put("enabled", eveEditEnabled)
        if (eveEditDays != schedule.weekdays.toSet()) update.put("weekdays", org.json.JSONArray(eveEditDays.sorted()))
        val fanValue = eveEditFan.toIntOrNull()
        if (fanValue != null && fanValue != schedule.fanSpeed) update.put("fanSpeed", fanValue)
        val waterValue = eveEditWater.toIntOrNull()
        if (waterValue != null && waterValue != schedule.waterLevel) update.put("waterLevel", waterValue)
        if (rooms.isNotEmpty() && eveEditRooms != schedule.roomIds.toSet()) update.put("roomIds", org.json.JSONArray(eveEditRooms.sorted()))
        if (update.length() == 0) {
            editingEveSchedule = null
            eveScheduleMessage = "Keine Änderungen vorgenommen."
            return
        }
        val payload = org.json.JSONObject()
            .put("index", schedule.index)
            .put("expectedRaw", snapshot)
            .put("update", update)
            .toString()
        val previousCommandTime = eveLastCommandTime
        eveScheduleBusy = true
        editingEveSchedule = null
        eveScheduleMessage = "Zeitplan wird gespeichert und am Roboter geprüft…"
        client.setTextState(serverUrl, "roidmi.0.evePlus.control.updateSchedule", payload) { ok, result ->
            if (!ok) {
                eveScheduleBusy = false
                eveScheduleMessage = result
            } else eveScheduleScope.launch {
                var finished = false
                repeat(20) {
                    if (!finished) {
                        delay(1000)
                        client.getTextState(serverUrl, "roidmi.0.evePlus.control.lastCommandTime") { latestTime ->
                            if (!latestTime.isNullOrBlank() && latestTime != previousCommandTime) {
                                finished = true
                                eveLastCommandTime = latestTime
                                loadEveScheduleStates()
                                client.getTextState(serverUrl, "roidmi.0.evePlus.control.lastCommandStatus") { status ->
                                    eveScheduleMessage = status ?: "Schreibauftrag abgeschlossen; Status nicht verfügbar."
                                    if (status?.contains("verified", true) == true) eveScheduleMessage = "Zeitplanänderung vom Roboter bestätigt."
                                }
                                eveScheduleBusy = false
                            }
                        }
                    }
                }
                if (!finished) {
                    eveScheduleBusy = false
                    eveScheduleMessage = "Keine abschließende Rückmeldung. Bitte Zeitpläne aktualisieren und den Gerätestand prüfen."
                }
            }
        }
    }

    // Clear the last room selection once the robot has docked/started charging.
    LaunchedEffect(state, charging) {
        if (state?.toInt() == 6 || state?.toInt() == 9) selected = emptySet()
    }
    val roidmiWatch = rememberRobotCommandWatch(state?.toInt())
    val roidmiRoomWatch = rememberRobotCommandWatch(state?.toInt())
    val recheckRoidmi: () -> Unit = { client.getNumericState(serverUrl, "roidmi.0.evePlus.status.state") { state = it ?: state } }
    fun command(id: String, label: String) {
        if (!connected || !adapter || busy) return
        busy = true; message = null
        client.setState(serverUrl, "roidmi.0.evePlus.control." + id, true) { ok, msg ->
            busy = false
            message = if (ok) label + " an den Adapter übergeben." else msg
            if (!ok) roidmiWatch.failed(msg)
            else when (id) {
                "start", "resume" -> roidmiWatch.sent("$label gesendet …", "Reinigung läuft", recheckRoidmi) { it == 4 }
                "pause" -> roidmiWatch.sent("Pausebefehl gesendet …", "Pausiert", recheckRoidmi) { it == 3 }
                "stop" -> roidmiWatch.sent("Stoppbefehl gesendet …", "Reinigung gestoppt", recheckRoidmi) { it != null && it != 4 && it != 3 }
                "dock" -> roidmiWatch.sent("Rückkehrbefehl gesendet …", "Fährt zur Ladestation", recheckRoidmi) { it in listOf(5, 6, 9) }
                else -> roidmiWatch.sent("$label gesendet.", "$label gesendet.", recheckRoidmi) { true }
            }
        }
    }
    fun setting(id: String, value: Int, label: String) {
        if (!connected || !adapter) return
        val oldValue = when (id) {
            "fanSpeed" -> fan; "waterLevel" -> water
            "individual" -> customizeRooms; "doubleClean" -> doubleClean; "pathType" -> moppingPath
            else -> null
        }
        fun update(v: Double) {
            when (id) {
                "fanSpeed" -> fan = v; "waterLevel" -> water = v
                "individual" -> customizeRooms = v; "doubleClean" -> doubleClean = v; "pathType" -> moppingPath = v
            }
        }
        update(value.toDouble())
        client.setNumericState(serverUrl, "roidmi.0.evePlus.status." + id, value.toDouble()) { ok, msg ->
            if (ok) {
                message = label + " gespeichert."
                client.getNumericState(serverUrl, "roidmi.0.evePlus.status." + id) { actual -> if (actual != null) update(actual) }
            } else {
                oldValue?.let { update(it) }
                message = msg
            }
        }
    }
    val batteryText = battery?.let { it.toInt().toString() + " %" } ?: "—"
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) { IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, "Zurück", tint = Blue) }; Text("Roidmi EVE Plus", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = text) }
        ReorderableCards("eveDetailOrder", listOf("status", "control", "settings", "zones", "schedules", "maintenance")) { cardId -> when (cardId) {
        "status" -> CardBlock(panel, text, "Gerätestatus", "Daten aus dem ioBroker-Adapter Roidmi", Icons.Default.CleaningServices) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                RoidmiProductPhoto(124.dp); Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        when {
                            !connected -> "Offline · letzter Stand"
                            adapter && error != null && error != 0.0 -> roidmiErrorLabel(error!!.toInt())
                            adapter -> state?.let { roidmiStateLabel(it.toInt()) } ?: "Status wird geladen"
                            else -> "Nicht verbunden"
                        },
                        color = if (connected && adapter && error == 0.0) text else MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) { Text("Akku: ", color = text, fontSize = 14.sp); Text(batteryText, color = robotBatteryColor(battery, state?.toInt() == 6 || charging == 1.0), fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
                }
            }
            battery?.let { LinearProgressIndicator(progress = { (it / 100.0).toFloat().coerceIn(0f,1f) }, modifier = Modifier.fillMaxWidth(), color = robotBatteryColor(battery, state?.toInt() == 6 || charging == 1.0)) }
            if (adapter && error != null && error != 0.0) DiagnosticText("Fehlercode: ${error!!.toInt()}", fontSize = 12.sp)
        }
        "control" -> CardBlock(panel, text, "Steuerung", "Reinigung und Ladestation", Icons.Default.Gamepad) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (state?.toInt() == 3) {
                    RoidmiActionButton("Fortsetzen", Icons.Default.PlayArrow, enabled = connected && adapter && !busy, primary = true, modifier = Modifier.weight(1f)) { showResumeConfirm = true }
                } else {
                    RoidmiActionButton("Start", Icons.Default.PlayArrow, enabled = connected && adapter && !busy && state?.toInt() != EVE_PLUS_CLEANING_STATE, primary = true, modifier = Modifier.weight(1f)) { command("start", "Reinigungsstart") }
                }
                RoidmiActionButton("Pause", Icons.Default.Pause, enabled = connected && adapter && !busy && state?.toInt() != 3, modifier = Modifier.weight(1f)) { command("pause", "Pause") }
            }
            if (showResumeConfirm) {
                HomePilotDialog(
                    onDismissRequest = { showResumeConfirm = false },
                    title = { Text("Reinigung fortsetzen?") },
                    text = { Text("Die Reinigung wird für die ausgewählten Räume neu gestartet. Bereits gereinigte Bereiche können erneut gereinigt werden.") },
                    confirmButton = {
                        TextButton(onClick = { showResumeConfirm = false; command("resume", "Fortsetzen") }) { Text("Fortsetzen") }
                    },
                    dismissButton = {
                        TextButton(onClick = { showResumeConfirm = false }) { Text("Abbrechen") }
                    }
                )
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                RoidmiActionButton("Stop", Icons.Default.Stop, enabled = connected && adapter && !busy, modifier = Modifier.weight(1f)) { command("stop", "Stopp") }
                RoidmiActionButton("Laden", Icons.Default.Home, enabled = connected && adapter && !busy, modifier = Modifier.weight(1f)) { command("dock", "Rückkehrbefehl") }
            }
            if (busy) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            RobotCommandFeedback(roidmiWatch)
            DiagnosticText(message)
        }
        "settings" -> CardBlock(panel, text, "Saug/Wisch-Einstellungen", "Reinigungsart, Saugstufe und Wasserstufe", Icons.Default.Settings) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Reinigungsmodus", color = text, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                Spacer(Modifier.weight(1f))
                Text(sweep?.let { roidmiSweepLabel(it.toInt()) } ?: "—", color = Blue, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Saugstufe", color = text, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                Spacer(Modifier.weight(1f))
                Text(fan?.let { roidmiFanLabel(it.toInt()) } ?: "—", color = Blue, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf("Aus", "Leise", "Std.", "Stark", "Max.").forEachIndexed { level, label ->
                    RoidmiLevelChoice(label, selected = fan?.toInt() == level, enabled = connected && adapter, icon = if (level == 0) Icons.Default.Remove else Icons.Default.Air, modifier = Modifier.weight(1f)) {
                        setting("fanSpeed", level, "Saugstufe")
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Wasserstufe", color = text, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                Spacer(Modifier.weight(1f))
                Text(water?.let { roidmiWaterLabel(it.toInt()) } ?: "—", color = Color(0xFF159A9C), fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf("Aus", "Klein", "Mittel", "Max.").forEachIndexed { level, label ->
                    RoidmiLevelChoice(label, selected = water?.toInt() == level, enabled = connected && adapter, icon = Icons.Default.WaterDrop, modifier = Modifier.weight(1f), accent = Color(0xFF159A9C)) {
                        setting("waterLevel", level, "Wasserstufe")
                    }
                }
            }
            Divider()
            Text("Zusätzliche Reinigungsoptionen", color = text, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Individuell anpassen", color = text, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                    Text("Raumspezifische Einstellungen", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 10.sp)
                }
                Switch(checked = customizeRooms == 1.0, enabled = connected && adapter && customizeRooms != null, onCheckedChange = { setting("individual", if (it) 1 else 0, "Individuell anpassen") })
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Reinigungszeit ×2", color = text, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                    Text("Doppelte Reinigung", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 10.sp)
                }
                Switch(checked = doubleClean == 1.0, enabled = connected && adapter && doubleClean != null, onCheckedChange = { setting("doubleClean", if (it) 1 else 0, "Reinigungszeit ×2") })
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Y-Weg-Moppen", color = text, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                    Text("Ein oder aus – wie in der Original-App", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 10.sp)
                }
                Switch(
                    checked = moppingPath == 1.0,
                    enabled = connected && adapter && moppingPath != null,
                    onCheckedChange = { setting("pathType", if (it) 1 else 0, "Y-Weg-Moppen") }
                )
            }
        }
        "zones" -> CardBlock(panel, text, "Reinigungszonen", "Räume auswählen und gezielt reinigen", Icons.Default.Map) {
            if (rooms.isEmpty() || mapId == null || mapId!! <= 0) Text("Noch keine gültige Raumkarte importiert. Importierte Räume erscheinen hier automatisch.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            else {
                rooms.chunked(2).forEach { roomRow ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        roomRow.forEach { (id, name) ->
                            Row(
                                Modifier.weight(1f).heightIn(min = 40.dp).clip(RoundedCornerShape(10.dp))
                                    .clickable { selected = if (id in selected) selected - id else selected + id }
                                    .padding(horizontal = 3.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(checked = id in selected, onCheckedChange = { v -> selected = if (v) selected + id else selected - id }, modifier = Modifier.size(30.dp))
                                Text(name, color = text, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        if (roomRow.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
                Button(onClick = {
                    val payload = org.json.JSONObject().put("mapId", mapId!!.toInt()).put("roomIds", org.json.JSONArray(selected.sorted())).toString()
                    busy = true
                    client.setTextState(serverUrl, "roidmi.0.evePlus.control.cleanRooms", payload) { ok, msg ->
                        busy = false
                        message = if (ok) "Reinigungsauftrag an den Adapter übergeben." else msg
                        // Erst „gestartet“, wenn der Roboter wirklich reinigt (Status 4).
                        if (ok) roidmiRoomWatch.sent("Raumreinigung gesendet …", "Reinigung gestartet", recheckRoidmi) { it == 4 }
                        else roidmiRoomWatch.failed("Reinigungsstart fehlgeschlagen: $msg")
                    }
                }, enabled = connected && adapter && selected.isNotEmpty() && !busy, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Default.PlayArrow, null); Spacer(Modifier.width(8.dp)); Text("Ausgewählte Räume reinigen") }
                RobotCommandFeedback(roidmiRoomWatch)
            }
        }
        "schedules" -> CardBlock(panel, text, "Zeitpläne", "Gespeicherte Reinigungszeiten des Roidmi EVE Plus", Icons.Default.Schedule) {
            if (eveSchedules.isEmpty()) {
                Text(if (eveSchedulesParsed == null) "Zeitpläne wurden noch nicht geladen." else "Keine lesbaren Zeitpläne gefunden.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp)
            }
            eveSchedules.forEach { schedule ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(schedule.timeText + " · " + schedule.weekdaysText, color = text, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        val isMopping = schedule.waterLevel > 0
                        Text(
                            if (isMopping) "Wischen · Wasser: " + roidmiWaterLabel(schedule.waterLevel)
                            else "Saugen · " + roidmiFanLabel(schedule.fanSpeed),
                            color = text,
                            fontSize = 11.sp
                        )
                        Text("Räume: " + evePlusRoomNames(roomsRaw, schedule.roomIds), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 10.sp)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Switch(checked = schedule.enabled, enabled = connected && adapter && !eveScheduleBusy && !eveSchedulesRaw.isNullOrBlank(), onCheckedChange = { enabled ->
                            eveEditEnabled = enabled
                            openEveScheduleEditor(schedule)
                            eveEditEnabled = enabled
                            saveEveScheduleEdit(schedule)
                        })
                        TextButton(onClick = { openEveScheduleEditor(schedule) }, enabled = connected && adapter && !eveScheduleBusy && eveSchedulesRaw != null) {
                            Icon(Icons.Default.Edit, null, modifier = Modifier.size(16.dp))
                            Text("Bearbeiten", fontSize = 10.sp)
                        }
                    }
                }
                Divider()
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                if (eveScheduleBusy) CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                OutlinedButton(onClick = { refreshEveSchedules() }, enabled = connected && adapter && !eveScheduleBusy) {
                    Icon(Icons.Default.Refresh, null)
                    Spacer(Modifier.width(6.dp))
                    Text("Aktualisieren")
                }
            }
            DiagnosticText(eveScheduleMessage)
            DiagnosticText("Letzte Aktualisierung: " + (eveScheduleLastUpdate ?: "unbekannt"))
        }
        "maintenance" -> CardBlock(panel, text, "Wartung", "Verbleibende Lebensdauer der Verschleißteile", Icons.Default.Build) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { Box(Modifier.weight(1f)) { X20PlusMaintenanceRow("Hauptbürste", mainBrushPercent, mainBrushMinutes?.div(60.0), text) }; TextButton(onClick = { pendingReset = "resetMainBrush" to "Hauptbürste" }) { Text("Reset", fontSize = 10.sp) } }
            Divider()
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { Box(Modifier.weight(1f)) { X20PlusMaintenanceRow("Seitenbürste", sideBrushPercent, sideBrushMinutes?.div(60.0), text) }; TextButton(onClick = { pendingReset = "resetSideBrush" to "Seitenbürste" }) { Text("Reset", fontSize = 10.sp) } }
            Divider()
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { Box(Modifier.weight(1f)) { X20PlusMaintenanceRow("Filter", filterPercent, filterMinutes?.div(60.0), text) }; TextButton(onClick = { pendingReset = "resetFilter" to "Filter" }) { Text("Reset", fontSize = 10.sp) } }
            Divider()
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { Box(Modifier.weight(1f)) { X20PlusMaintenanceRow("Sensoren", sensorPercent, sensorMinutes?.div(60.0), text) }; TextButton(onClick = { pendingReset = "resetSensors" to "Sensoren" }) { Text("Reset", fontSize = 10.sp) } }
            DiagnosticText("Restzeiten werden vom Adapter in Minuten geliefert und hier in Stunden angezeigt.")
        }
        } }
        editingEveSchedule?.let { schedule ->
            HomePilotDialog(
                onDismissRequest = { if (!eveScheduleBusy) editingEveSchedule = null },
                title = { Text("Zeitplan #" + (schedule.index + 1) + " bearbeiten") },
                text = {
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = {
                            val parts = eveEditTime.split(":")
                            val hour = parts.getOrNull(0)?.toIntOrNull()?.coerceIn(0, 23) ?: 9
                            val minute = parts.getOrNull(1)?.toIntOrNull()?.coerceIn(0, 59) ?: 0
                            android.app.TimePickerDialog(eveSchedulePickerContext, { _, h, m -> eveEditTime = "%02d:%02d".format(h, m) }, hour, minute, true).show()
                        }, modifier = Modifier.fillMaxWidth()) {
                            Text("Uhrzeit: " + eveEditTime, modifier = Modifier.weight(1f), textAlign = TextAlign.Start)
                            Icon(Icons.Default.Schedule, contentDescription = "Uhrzeit auswählen")
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = eveEditEnabled, onCheckedChange = { eveEditEnabled = it })
                            Text("Zeitplan aktiv")
                        }
                        Text("Wochentage", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                        listOf(listOf(1 to "Mo", 2 to "Di", 3 to "Mi", 4 to "Do"), listOf(5 to "Fr", 6 to "Sa", 0 to "So")).forEach { dayRow ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                dayRow.forEach { (day, label) ->
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Checkbox(checked = day in eveEditDays, onCheckedChange = { checked -> eveEditDays = if (checked) eveEditDays + day else eveEditDays - day })
                                        Text(label, fontSize = 12.sp)
                                    }
                                }
                            }
                        }
                        ScheduleChoice("Saugstufe", eveEditFan, listOf("0" to "Aus", "1" to "Leise", "2" to "Standard", "3" to "Stark", "4" to "Maximal")) { eveEditFan = it }
                        ScheduleChoice("Wasserstufe", eveEditWater, listOf("0" to "Aus / kein Wasser", "1" to "Niedrig", "2" to "Mittel", "3" to "Hoch", "4" to "Zusatzstufe")) { eveEditWater = it }
                        if (rooms.isNotEmpty()) {
                            Text("Räume", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                            rooms.forEach { (id, name) ->
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Checkbox(checked = id in eveEditRooms, onCheckedChange = { checked -> eveEditRooms = if (checked) eveEditRooms + id else eveEditRooms - id })
                                    Text(name, fontSize = 13.sp)
                                }
                            }
                        } else {
                            Text("Raumkarte nicht verfügbar. Die vorhandenen Raum-IDs bleiben unverändert.", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { saveEveScheduleEdit(schedule) }, enabled = !eveScheduleBusy) { Text("Speichern") } },
                dismissButton = { TextButton(onClick = { editingEveSchedule = null }, enabled = !eveScheduleBusy) { Text("Abbrechen") } }
            )
        }
        pendingReset?.let { (id, label) ->
            HomePilotDialog(
                onDismissRequest = { pendingReset = null },
                title = { Text("${label} zurücksetzen?") },
                text = { Text("Nur bestätigen, wenn das Verschleißteil tatsächlich gereinigt oder ersetzt wurde. Der Wartungszähler des Roidmi wird zurückgesetzt.") },
                confirmButton = { TextButton(onClick = { pendingReset = null; command(id, "${label} zurücksetzen") }) { Text("Zurücksetzen") } },
                dismissButton = { TextButton(onClick = { pendingReset = null }) { Text("Abbrechen") } }
            )
        }
    }
}
/** Stern zum Merken als Favorit: gefüllt = Favorit, leer = kein Favorit. */
@Composable
private fun FavoriteStarButton(isFavorite: Boolean, onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(if (isFavorite) Icons.Default.Star else Icons.Default.StarBorder,
            contentDescription = if (isFavorite) "Aus Favoriten entfernen" else "Zu Favoriten hinzufügen",
            tint = if (isFavorite) Blue else MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Gerätekarte wie in der Raumansicht (Schalter, Leistung, bei Lampen Farbe und Helligkeit); auch für die Favoriten. */
@Composable
private fun DeviceItemCard(
    item: DeviceItem, panel: Color, text: Color,
    onToggle: (DeviceItem, Boolean) -> Unit, onSetNumeric: (DeviceItem, String, Double) -> Unit,
    onEdit: () -> Unit, modifier: Modifier = Modifier, trailing: @Composable () -> Unit = {}
) {
    var expanded by remember(item.stateId) { mutableStateOf(false) }
    var brightness by remember(item.stateId) { mutableFloatStateOf(item.currentBrightness?.toFloat() ?: 100f) }
    LaunchedEffect(item.currentBrightness) { item.currentBrightness?.let { brightness = it.toFloat() } }
    CardBlock(panel, text, item.name, item.room + " · " + if (item.initialOn) "Eingeschaltet" else "Ausgeschaltet",
        if (item.stateId == AirIds.POWER) Icons.Default.Air else if (item.kind == "light") Icons.Default.Lightbulb else Icons.Default.Power,
        action = onEdit, actionIcon = Icons.Default.Edit, modifier = modifier) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(if (item.initialOn) "Eingeschaltet" else "Ausgeschaltet", color = if (item.initialOn) Green else MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            trailing()
            Switch(checked = item.initialOn, enabled = item.writable && item.stateId != null, onCheckedChange = { onToggle(item, it) })
        }
        if (item.powerWatts != null) Text("Leistung: " + String.format(java.util.Locale.GERMANY, "%.1f W", item.powerWatts), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
        if (item.kind == "light" && (item.brightnessId != null || item.colorTempId != null || item.hueId != null || item.rgbId != null)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = { expanded = !expanded }) {
                    Text(if (expanded) "Einklappen" else "Erweitern")
                    Icon(if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore, contentDescription = null)
                }
            }
            if (expanded) {
                LightColorPresetMenu(item, item.writable, onToggle, onSetNumeric)
                item.brightnessId?.let { id ->
                    Text("Helligkeit: ${brightness.toInt()}%", color = text, fontWeight = FontWeight.SemiBold)
                    Slider(value = brightness.coerceIn(1f, 100f), onValueChange = { brightness = it },
                        valueRange = 1f..100f, enabled = item.writable,
                        onValueChangeFinished = { onSetNumeric(item, id, brightnessRaw(item, brightness.toDouble())) })
                }
            }
        }
    }
}

@Composable
private fun HomeScreen(
    rooms: List<String>, lights: List<DeviceItem>, devices: List<DeviceItem>, floodAlarm: Boolean, floodBattery: Int, floodKnown: Boolean, floodBatteryKnown: Boolean,
    panel: Color, text: Color, selectedRoom: String?, searchQuery: String, weatherCity: String, serverUrl: String, connected: Boolean, ioClient: IoBrokerClient, onOpenMova: () -> Unit, onOpenRoidmi: () -> Unit, onOpenX20Plus: () -> Unit,
    onSearch: (String) -> Unit, onSelectRoom: (String) -> Unit, onOpenRoom: (String) -> Unit, onTab: (Tab) -> Unit, onToggle: (DeviceItem, Boolean) -> Unit, onSetNumeric: (DeviceItem, String, Double) -> Unit,
    onEditDevice: (DeviceItem) -> Unit = {},
    favoriteIds: Set<String> = emptySet(), onToggleFavorite: (DeviceItem) -> Unit = {}, purifierName: String = "Luftreiniger",
    /** null = der Luftreiniger ist ausgeblendet. */
    purifierRoom: String? = null
) {
    if (selectedRoom != null) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            IconButton(onClick = { onSelectRoom("") }, modifier = Modifier.size(38.dp)) {
                Icon(Icons.Default.ArrowBack, contentDescription = "Zurück zur Startseite", tint = Blue)
            }
            Text(selectedRoom, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = text)
        }
        RoomMenu(rooms, selectedRoom, panel, text, { room -> onOpenRoom(room) },
            listOf("Ohne Raum" to { onOpenRoom("Nicht zugeordnet") }))
        val roomItems = (devices + lights).filter {
            if (selectedRoom == "Nicht zugeordnet") it.room.isBlank() || it.room == "Nicht zugeordnet" else it.room == selectedRoom
        }.distinctBy { it.stateId ?: it.name }
        if (roomItems.isEmpty()) Text("In diesem Raum sind noch keine Geräte zugeordnet.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        val roomItemById = roomItems.associateBy { it.stateId ?: it.name }
        ReorderableCards("homeRoomCardOrder", roomItems.map { it.stateId ?: it.name }) { cardId ->
            val item = roomItemById[cardId] ?: return@ReorderableCards
            val openPage = if (item.stateId == AirIds.POWER) Modifier.clickable { onSelectRoom(""); onTab(Tab.AIR) } else Modifier
            DeviceItemCard(item, panel, text, onToggle, onSetNumeric, onEdit = { onEditDevice(item) }, modifier = openPage, trailing = {
                item.stateId?.let { id -> FavoriteStarButton(id in favoriteIds) { onToggleFavorite(item) } }
            })
        }
        return
    }
    OutlinedTextField(value = searchQuery, onValueChange = onSearch, modifier = Modifier.fillMaxWidth(), singleLine = true,
        leadingIcon = { Icon(Icons.Default.Search, null) },
        trailingIcon = {
            Row(verticalAlignment = Alignment.CenterVertically) {
            if (searchQuery.isNotEmpty()) {
                IconButton(onClick = { onSearch("") }) {
                    Icon(Icons.Default.Close, contentDescription = "Suche löschen")
                }
            }
            InputConfirmIcon()
            }
        },
        placeholder = { Text("Gerätenamen suchen") })
    val allDevices = devices + lights
    if (searchQuery.isNotBlank()) {
        allDevices.filter { item -> item.name.split(Regex("[^\\p{L}\\p{N}]+")).any { word -> word.startsWith(searchQuery.trim(), ignoreCase = true) } }.forEach { item ->
            CardBlock(panel, text, item.name, item.room + " · " + item.detail, Icons.Default.Devices, action = { onOpenRoom(item.room) }) {}
        }
    }
    RoomMenu(rooms, selectedRoom, panel, text, { room -> onOpenRoom(room) }, listOf("Ohne Raum" to { onOpenRoom("Nicht zugeordnet") }))
    val context = LocalContext.current
    val homeCardIds = listOf("weather", "mova", "roidmi", "x20plus", "safety", "energy", "fritzbox", "purifier")
    val homeCardOrder = remember { mutableStateListOf<String>().apply {
        val saved = context.getSharedPreferences("homepilot", Context.MODE_PRIVATE).getString("homeCardOrder", null)
        val stored = saved?.split("|")?.filter { it in homeCardIds }.orEmpty()
        addAll(stored + (homeCardIds - stored.toSet()))
    } }
    var draggingHomeCard by remember { mutableStateOf<String?>(null) }
    var homeDragOffset by remember { mutableFloatStateOf(0f) }
    homeCardOrder.filter { it != "purifier" || purifierRoom != null }.forEach { cardId ->
        val isDraggingHomeCard = draggingHomeCard == cardId
        Box(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
                .then(if (isDraggingHomeCard) Modifier.background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)).border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(20.dp)) else Modifier)
                .pointerInput(cardId) {
                    detectDragGesturesAfterLongPress(
                        onDragStart = { draggingHomeCard = cardId; homeDragOffset = 0f },
                        onDrag = { change, amount ->
                            change.consume()
                            homeDragOffset += amount.y
                            val index = homeCardOrder.indexOf(cardId)
                            val threshold = size.height.toFloat().coerceAtLeast(1f) * 0.75f
                            val shift = (homeDragOffset / threshold).toInt()
                            val targetIndex = (index + shift).coerceIn(0, homeCardOrder.lastIndex)
                            if (index >= 0 && targetIndex != index) {
                                val moved = homeCardOrder.removeAt(index)
                                homeCardOrder.add(targetIndex, moved)
                                homeDragOffset -= shift * threshold
                            }
                        },
                        onDragEnd = {
                            context.getSharedPreferences("homepilot", Context.MODE_PRIVATE).edit()
                                .putString("homeCardOrder", homeCardOrder.joinToString("|")).apply()
                            draggingHomeCard = null; homeDragOffset = 0f
                        },
                        onDragCancel = {
                            context.getSharedPreferences("homepilot", Context.MODE_PRIVATE).edit()
                                .putString("homeCardOrder", homeCardOrder.joinToString("|")).apply()
                            draggingHomeCard = null; homeDragOffset = 0f
                        }
                    )
                }
        ) {
            when (cardId) {
                "weather" -> WeatherForecastCard(city = weatherCity, panel = panel, text = text)
                "mova" -> MovaHomeTile(serverUrl = serverUrl, connected = connected, client = ioClient, panel = panel, text = text, onOpen = onOpenMova)
                "roidmi" -> RoidmiHomeTile(serverUrl = serverUrl, connected = connected, client = ioClient, panel = panel, text = text, onOpen = onOpenRoidmi)
                "x20plus" -> X20PlusHomeTile(serverUrl = serverUrl, connected = connected, client = ioClient, panel = panel, text = text, onOpen = onOpenX20Plus)
                "energy" -> {
                    val measured = (devices + lights).filter { it.powerId != null && it.powerWatts != null }
                    val senec = rememberSenec(ioClient, connected)
                    CardBlock(panel, text, "Energie", if (senec.available) "PV, Hausakku und Verbrauch" else "Leistung und Verbrauch öffnen", Icons.Default.Bolt, action = { onTab(Tab.ENERGY) }, modifier = Modifier.clickable { onTab(Tab.ENERGY) }) {
                        if (senec.available) SenecMiniGrid(senec, text)
                        if (measured.isEmpty()) { if (!senec.available) Text("Aktuell keine Leistungswerte verfügbar.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp) }
                        else if (senec.available) Text(String.format(java.util.Locale.GERMANY, "Gemessene Geräte: %.1f W · %d Geräte", measured.sumOf { it.powerWatts ?: 0.0 }, measured.size), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp)
                        else Text(String.format(java.util.Locale.GERMANY, "Aktuell %.1f W · %d Geräte", measured.sumOf { it.powerWatts ?: 0.0 }, measured.size), color = text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                "purifier" -> AirHomeTile(serverUrl, connected, ioClient, panel, text, purifierName, purifierRoom.orEmpty()) { onTab(Tab.AIR) }
                "fritzbox" -> FritzBoxHomeTile(serverUrl, connected, ioClient, panel, text) { onTab(Tab.FRITZBOX) }
                "safety" -> CardBlock(panel, text, "Sicherheit", "Wassermelder Küche", Icons.Default.WaterDrop, action = { onTab(Tab.SAFETY) }) {
                    if (floodAlarm) Text("WASSERALARM – Wasser erkannt!", color = Color(0xFFD62828), fontWeight = FontWeight.Bold)
                    else if (floodKnown) Text("Letzter gemeldeter Zustand: kein Wasser erkannt.", color = Green, fontSize = 12.sp)
                    else Text("Status unbekannt – noch keine gültige Sensormeldung.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
                    Text(if (floodBatteryKnown) "Batterie: ${floodBattery}%" else "Batteriestand unbekannt", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp)
                }
            }
        }
    }
    
}

/**
 * Karten per Gedrückthalten und Ziehen umsortieren, wie auf der Startseite. Die Reihenfolge
 * steht in den Einstellungen unter [orderKey] (wird mit dem Benutzerprofil synchronisiert).
 * Gespeicherte Einträge, die gerade nicht sichtbar sind (z. B. andere Räume), bleiben erhalten.
 */
@Composable
internal fun ReorderableCards(orderKey: String, ids: List<String>, content: @Composable (String) -> Unit) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("homepilot", Context.MODE_PRIVATE) }
    fun stored(): List<String> = prefs.getString(orderKey, "").orEmpty().split("|").filter(String::isNotBlank)
    val order = remember(orderKey) { mutableStateListOf<String>() }
    LaunchedEffect(orderKey, ids) {
        val saved = stored().filter { it in ids }
        val merged = saved + ids.filter { it !in saved }
        if (order.toList() != merged) { order.clear(); order.addAll(merged) }
    }
    fun persist() {
        val visible = order.toList()
        prefs.edit().putString(orderKey, (visible + stored().filter { it !in visible }).joinToString("|")).apply()
    }
    var dragging by remember(orderKey) { mutableStateOf<String?>(null) }
    var dragOffset by remember(orderKey) { mutableFloatStateOf(0f) }
    val shown = if (order.isEmpty()) ids else order.filter { it in ids }
    shown.forEach { id ->
        key(id) {
            val active = dragging == id
            Box(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
                    .then(if (active) Modifier.background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)).border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(20.dp)) else Modifier)
                    .pointerInput(orderKey, id) {
                        detectDragGesturesAfterLongPress(
                            onDragStart = { dragging = id; dragOffset = 0f },
                            onDrag = { change, amount ->
                                change.consume()
                                dragOffset += amount.y
                                val index = order.indexOf(id)
                                val threshold = size.height.toFloat().coerceAtLeast(1f) * 0.75f
                                val shift = (dragOffset / threshold).toInt()
                                val target = (index + shift).coerceIn(0, (order.size - 1).coerceAtLeast(0))
                                if (index >= 0 && target != index) {
                                    order.add(target, order.removeAt(index))
                                    dragOffset -= shift * threshold
                                }
                            },
                            onDragEnd = { persist(); dragging = null; dragOffset = 0f },
                            onDragCancel = { persist(); dragging = null; dragOffset = 0f }
                        )
                    }
            ) { content(id) }
        }
    }
}

@Composable
private fun FavoritesScreen(items: List<DeviceItem>, favoriteIds: Set<String>, favoriteOrder: List<String>, panel: Color, text: Color,
    onToggle: (DeviceItem) -> Unit, onMove: (String, Int) -> Unit, onSwitch: (DeviceItem, Boolean) -> Unit, onSetNumeric: (DeviceItem, String, Double) -> Unit, onEdit: (DeviceItem) -> Unit) {
    Text("Favoriten", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = text)
    val byId = items.filter { it.stateId != null && it.stateId in favoriteIds }.associateBy { it.stateId!! }
    val ids = favoriteOrder.filter { it in byId.keys } + (byId.keys - favoriteOrder.toSet()).sorted()
    if (ids.isEmpty()) Text("Noch keine Favoriten. Öffne die Gerätebearbeitung und tippe auf den Stern.", color = MaterialTheme.colorScheme.onSurfaceVariant)
    // Dieselbe Karte wie im Raum; sortiert wird per Gedrückthalten und Ziehen wie überall in der App.
    ids.forEachIndexed { index, id ->
        val item = byId[id] ?: return@forEachIndexed
        var dragOffset by remember(id) { mutableFloatStateOf(0f) }
        DeviceItemCard(item, panel, text, onSwitch, onSetNumeric, onEdit = { onEdit(item) }, modifier = Modifier.pointerInput(id, ids.size) {
            detectDragGesturesAfterLongPress(onDragStart = { dragOffset = 0f }, onDrag = { change, amount ->
                change.consume()
                dragOffset += amount.y
                val threshold = size.height.toFloat().coerceAtLeast(1f) * 0.75f
                val shift = (dragOffset / threshold).toInt()
                if (shift != 0) {
                    onMove(id, shift.coerceIn(-index, ids.lastIndex - index))
                    dragOffset -= shift * threshold
                }
            }, onDragEnd = { dragOffset = 0f }, onDragCancel = { dragOffset = 0f })
        }, trailing = {
            FavoriteStarButton(true) { onToggle(item) }
        })
    }
}

@Composable
private fun EnergyScreen(items: List<DeviceItem>, price: String, onPrice: (String) -> Unit, panel: Color, text: Color,
    connected: Boolean, client: IoBrokerClient, onBattery: () -> Unit) {
    Text("Energie", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = text)
    val senec = rememberSenec(client, connected)
    if (senec.available) {
        SenecFlowCard(senec, panel, text, onBattery)
        senec.today?.let { SenecTodayCard(it, panel, text) }
    }
    val measured = items.filter { it.powerId != null && it.powerWatts != null }
    val watts = measured.sumOf { it.powerWatts ?: 0.0 }
    var showActive by remember { mutableStateOf(false) }
    val activeCount = measured.count { (it.powerWatts ?: 0.0) >= ACTIVE_POWER_THRESHOLD_W }
    val house = senec.house
    CardBlock(panel, text, "Aktuelle Gesamtleistung", "Antippen: messbare Geräte, die gerade Strom verbrauchen", Icons.Default.Bolt,
        action = { showActive = true }, modifier = Modifier.clickable { showActive = true }) {
        Text(String.format(java.util.Locale.GERMANY, "%.1f W", house ?: watts), fontSize = 25.sp, fontWeight = FontWeight.Bold, color = Blue)
        if (house != null) Text(String.format(java.util.Locale.GERMANY, "Hausverbrauch laut SENEC · gemessen %.1f W · nicht zugeordnet %.1f W", watts, (house - watts).coerceAtLeast(0.0)),
            color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
        Text((if (measured.size == 1) "1 Gerät" else "${measured.size} Geräte") + " mit aktuellem Leistungswert · " +
            (if (activeCount == 1) "1 Gerät verbraucht" else "$activeCount verbrauchen") + " gerade Strom", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
    }
    if (showActive) ActivePowerPage(measured, text, house) { showActive = false }
    if (measured.isEmpty()) Text("Aktuell sind keine echten Leistungswerte verfügbar.", color = MaterialTheme.colorScheme.onSurfaceVariant)
    val energyItems = items.filter { it.powerId != null }
    val energyItemById = energyItems.associateBy { it.stateId ?: it.name }
    ReorderableCards("energyCardOrder", energyItems.map { it.stateId ?: it.name }) { cardId ->
        val item = energyItemById[cardId] ?: return@ReorderableCards
        CardBlock(panel, text, item.name, item.room, Icons.Default.Power) {
            Text(item.powerWatts?.let { String.format(java.util.Locale.GERMANY, "%.1f W", it) } ?: "Leistungswert nicht verfügbar", color = text, fontSize = 15.sp)
            val energy = item.energyValue
            if (energy != null) {
                val unit = item.energyUnit?.ifBlank { "Wh" } ?: "Wh"
                val kwh = when (unit.lowercase()) { "kwh" -> energy; "wh" -> energy / 1000.0; else -> null }
                val energyText = if (unit.equals("kWh", true)) String.format(java.util.Locale.GERMANY, "%.2f kWh", energy) else String.format(java.util.Locale.GERMANY, "%.0f %s", energy, unit)
                Text("Gesamtverbrauch: " + energyText, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
            } else Text("Gesamtverbrauch: kein Energiedatenpunkt verfügbar", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp)
        }
    }
}

/** Eigene App-Verbindung zu ioBroker so lange nach dem Verlassen der App offen halten. */
private const val BACKGROUND_DISCONNECT_MS = 60_000L

/** Ab dieser Leistung gilt ein Gerät als „verbraucht gerade Strom“; darunter Standby (Nutzerentscheidung 08.12.2026). */
private const val ACTIVE_POWER_THRESHOLD_W = 2.0

/**
 * Seit 1.42.0: Klick auf „Aktuelle Gesamtleistung“ zeigt nur Geräte ab [ACTIVE_POWER_THRESHOLD_W],
 * sortierbar nach Verbrauch oder Name. Die Standby-Zeile unten sorgt dafür, dass die Summe zur
 * Gesamtleistung passt. Geräte ohne eigene Messung können hier nicht erscheinen.
 */
@Composable
private fun ActivePowerPage(measured: List<DeviceItem>, text: Color, houseWatts: Double? = null, onClose: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("homepilot", Context.MODE_PRIVATE) }
    var byName by remember { mutableStateOf(prefs.getString("activePowerSort", "power") == "name") }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val active = measured.filter { (it.powerWatts ?: 0.0) >= ACTIVE_POWER_THRESHOLD_W }
    val sorted = if (byName) active.sortedBy { it.name.lowercase(java.util.Locale.GERMANY) } else active.sortedByDescending { it.powerWatts ?: 0.0 }
    val standby = measured.filter { (it.powerWatts ?: 0.0) < ACTIVE_POWER_THRESHOLD_W }
    fun w(value: Double) = String.format(java.util.Locale.GERMANY, "%.1f W", value)
    HomePilotFullScreenPage(title = "Verbraucht gerade Strom", onClose = onClose) {
        Text(if (houseWatts != null) "Haus gesamt: " + w(houseWatts) else "Gesamt: " + w(measured.sumOf { it.powerWatts ?: 0.0 }), color = Blue, fontWeight = FontWeight.Bold, fontSize = 20.sp)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Sortieren:", color = muted, fontSize = 13.sp)
            TodoChoice("Verbrauch", !byName, Blue, Modifier.weight(1f)) { byName = false; prefs.edit().putString("activePowerSort", "power").apply() }
            TodoChoice("Name", byName, Blue, Modifier.weight(1f)) { byName = true; prefs.edit().putString("activePowerSort", "name").apply() }
        }
        if (sorted.isEmpty()) Text("Gerade verbraucht kein gemessenes Gerät mehr als 2 W.", color = muted)
        sorted.forEach { item ->
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Blue.copy(alpha = 0.08f)).padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(item.name, color = text, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    if (item.room.isNotBlank() && item.room != "Nicht zugeordnet") Text(item.room, color = muted, fontSize = 11.sp)
                }
                Text(w(item.powerWatts ?: 0.0), color = text, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            }
        }
        if (standby.isNotEmpty()) Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
            Text("Standby unter 2 W (${standby.size} Geräte)", color = muted, fontSize = 12.sp, modifier = Modifier.weight(1f))
            Text(w(standby.sumOf { it.powerWatts ?: 0.0 }), color = muted, fontSize = 12.sp)
        }
        if (houseWatts != null) Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
            Text("Nicht zugeordnet (Geräte ohne eigene Messung)", color = muted, fontSize = 12.sp, modifier = Modifier.weight(1f))
            Text(w((houseWatts - measured.sumOf { it.powerWatts ?: 0.0 }).coerceAtLeast(0.0)), color = muted, fontSize = 12.sp)
        }
        Text(if (houseWatts != null) "Der Hausverbrauch kommt vom SENEC-Speicher; „Nicht zugeordnet“ ist alles, was keine eigene Messung hat." else "Geräte ohne eigene Leistungsmessung fehlen hier.", color = muted, fontSize = 11.sp)
    }
}

@Composable
private fun SummaryCard(modifier: Modifier, title: String, value: String, icon: ImageVector, panel: Color, text: Color, accent: Color) {
    Column(modifier.clip(RoundedCornerShape(20.dp)).background(accent.copy(alpha = if (panel == Color.White) 0.22f else 0.30f)).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.size(38.dp).clip(RoundedCornerShape(12.dp)).background(accent), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = Color.White, modifier = Modifier.size(22.dp))
        }
        Text(title, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, fontSize = 24.sp, fontWeight = FontWeight.Bold, color = text)
    }
}

@Composable
private fun CardBlock(panel: Color, text: Color, title: String, subtitle: String, icon: ImageVector, action: (() -> Unit)? = null, actionIcon: ImageVector = Icons.Default.ChevronRight, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val accent = when (icon) {
        Icons.Default.WaterDrop -> Color(0xFF159A9C)
        Icons.Default.Lightbulb -> Color(0xFFE6A323)
        Icons.Default.Power, Icons.Default.Devices -> Color(0xFF3984D6)
        Icons.Default.HomeWork, Icons.Default.Weekend, Icons.Default.Kitchen -> Blue
        Icons.Default.Cloud -> Color(0xFF398FBA)
        Icons.Default.Palette -> Color(0xFF398FBA)
        Icons.Default.Shield -> Color(0xFF2E9B70)
        Icons.Default.VisibilityOff -> Color(0xFF7A8797)
        Icons.Default.RoomPreferences -> Color(0xFFE29A25)
        else -> Blue
    }
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(accent.copy(alpha = if (panel == Color.White) 0.20f else 0.30f)).padding(horizontal = 9.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(31.dp).clip(RoundedCornerShape(10.dp)).background(accent), contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = Color.White, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text(title, color = text, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                if (subtitle.isNotBlank()) Text(subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 10.sp)
            }
            if (action != null) IconButton(onClick = action, modifier = Modifier.size(32.dp)) { Icon(actionIcon, null, tint = Blue, modifier = Modifier.size(18.dp)) }
        }
        content()
    }
}

@Composable
private fun DeviceRow(item: DeviceItem, panel: Color, text: Color, compact: Boolean = false, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(15.dp))
            .background(if (item.initialOn) Color(0xFF1769AA).copy(alpha = 0.07f) else Color.Transparent)
            .clickable(onClick = onClick).padding(vertical = if (compact) 7.dp else 10.dp, horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(11.dp)
    ) {
        Box(Modifier.size(38.dp).clip(RoundedCornerShape(12.dp)).background(if (item.initialOn) Color(0xFFDCEBFA) else if (panel == Color.White) Color(0xFFF0F3F7) else Color(0xFF293747)), contentAlignment = Alignment.Center) {
            Icon(when (item.kind) { "light" -> Icons.Default.Lightbulb; "plug" -> Icons.Default.Power; "relay" -> Icons.Default.ToggleOn; else -> Icons.Default.Devices }, null, tint = Blue)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(item.name, color = text, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            Text(item.subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp)
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(if (item.initialOn) "Ein" else "Aus", color = if (item.initialOn) Green else MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
            if (item.detail.isNotBlank()) Text(item.detail, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 10.sp)
        }
        Switch(checked = item.initialOn, onCheckedChange = { onClick() })
    }
}

/** Lichtfarbe per Namen wie bei Alexa. Werte in den Einheiten von ioBroker.hue: ct in Kelvin, hue in Grad, sat 0–254. */
private data class LightColorPreset(val name: String, val kelvin: Int? = null, val hueDegrees: Int? = null, val swatch: Color)

private val lightColorPresets = listOf(
    LightColorPreset("Warmweiß", kelvin = 2700, swatch = Color(0xFFFFB74D)),
    LightColorPreset("Weiß", kelvin = 4000, swatch = Color(0xFFFFF3D0)),
    LightColorPreset("Kaltweiß", kelvin = 6500, swatch = Color(0xFFB3D9FF)),
    LightColorPreset("Rot", hueDegrees = 0, swatch = Color(0xFFE53935)),
    LightColorPreset("Orange", hueDegrees = 30, swatch = Color(0xFFFF9800)),
    LightColorPreset("Gelb", hueDegrees = 55, swatch = Color(0xFFFFD600)),
    LightColorPreset("Grün", hueDegrees = 120, swatch = Color(0xFF43A047)),
    LightColorPreset("Türkis", hueDegrees = 180, swatch = Color(0xFF00ACC1)),
    LightColorPreset("Blau", hueDegrees = 230, swatch = Color(0xFF1E88E5)),
    LightColorPreset("Violett", hueDegrees = 275, swatch = Color(0xFF8E24AA)),
    LightColorPreset("Pink", hueDegrees = 320, swatch = Color(0xFFEC407A))
)

/**
 * Die Voreinstellung, der die Lampe gerade am nächsten ist: im Weißton-Modus (colormode ct) nach
 * Kelvin, sonst nach Farbton; kaum gesättigte Farben gelten als Weiß. Null, solange nichts geladen ist.
 */
private fun currentLightColorPreset(item: DeviceItem, presets: List<LightColorPreset>): LightColorPreset? {
    if (item.rgbId != null) return currentTuyaColorPreset(item, presets)
    val whites = presets.filter { it.kelvin != null }
    val colors = presets.filter { it.hueDegrees != null }
    val mired = item.currentColorTemp
    val hue = item.currentHue
    val sat = item.currentSaturation
    fun nearestWhite(): LightColorPreset? {
        val kelvin = mired?.takeIf { it > 0.0 }?.let { 1_000_000.0 / it } ?: return whites.firstOrNull { it.name == "Weiß" }
        return whites.minByOrNull { kotlin.math.abs(it.kelvin!! - kelvin) }
    }
    val colorMode = item.currentColorMode
    return when {
        colorMode == "ct" || (colorMode == null && hue == null) -> nearestWhite()
        hue == null || sat == null -> null
        sat < 40.0 -> nearestWhite()
        else -> colors.minByOrNull { p -> kotlin.math.abs(((p.hueDegrees!! - hue) % 360.0 + 540.0) % 360.0 - 180.0) }
    }
}

/** Tuya: Weißmodus nach Weißton-Anteil (0 = warm), Farbmodus nach Farbton des RGB-Werts. */
private fun currentTuyaColorPreset(item: DeviceItem, presets: List<LightColorPreset>): LightColorPreset? {
    val whites = presets.filter { it.kelvin != null }
    val colors = presets.filter { it.hueDegrees != null }
    return when (item.currentColorMode) {
        "white" -> {
            val min = item.tempMin; val max = item.tempMax; val value = item.currentColorTemp
            if (min == null || max == null || value == null || max <= min) whites.firstOrNull { it.name == "Weiß" }
            else {
                val frac = (value - min) / (max - min)
                val name = when { frac < 0.33 -> "Warmweiß"; frac < 0.67 -> "Weiß"; else -> "Kaltweiß" }
                whites.firstOrNull { it.name == name }
            }
        }
        "colour" -> {
            val hex = item.currentRgb?.trim()?.removePrefix("#") ?: return null
            val rgb = hex.toLongOrNull(16)?.toInt() ?: return null
            val hsv = FloatArray(3)
            android.graphics.Color.colorToHSV(rgb or 0xFF000000.toInt(), hsv)
            colors.minByOrNull { p -> kotlin.math.abs(((p.hueDegrees!! - hsv[0]) % 360.0 + 540.0) % 360.0 - 180.0) }
        }
        else -> null
    }
}

/** Tuya-Weißton für die Weiß-Voreinstellungen: 0 = warm, Maximum = kalt (Tuya-Standard). */
private fun tuyaTempFor(preset: LightColorPreset, min: Double, max: Double): Double = when (preset.name) {
    "Warmweiß" -> min
    "Kaltweiß" -> max
    else -> min + (max - min) / 2.0
}

/** Setzt eine Lichtfarbe (Menü und Sprachsteuerung). Wie bei Alexa wird eine ausgeschaltete Lampe mit der Farbe eingeschaltet. */
private fun applyLightColor(item: DeviceItem, preset: LightColorPreset, onToggle: (DeviceItem, Boolean) -> Unit, onSetNumeric: (DeviceItem, String, Double) -> Unit) {
    val tuya = item.rgbId != null && item.modeId != null
    if (!item.initialOn) onToggle(item, true)
    if (tuya) {
        val modeId = item.modeId!!
        val rgbId = item.rgbId!!
        if (preset.kelvin != null) {
            LightTextWriter.write(modeId, "white")
            val temp = item.colorTempId
            val min = item.tempMin; val max = item.tempMax
            if (temp != null && min != null && max != null) onSetNumeric(item, temp, tuyaTempFor(preset, min, max))
        } else if (preset.hueDegrees != null) {
            LightTextWriter.write(modeId, "colour")
            val argb = android.graphics.Color.HSVToColor(floatArrayOf(preset.hueDegrees.toFloat(), 1f, 1f))
            LightTextWriter.write(rgbId, String.format("#%06x", argb and 0xFFFFFF))
        }
        return
    }
    val ct = item.colorTempId
    val hue = item.hueId
    val sat = item.saturationId
    if (preset.kelvin != null && ct != null) onSetNumeric(item, ct, preset.kelvin.toDouble())
    if (preset.hueDegrees != null && hue != null && sat != null) {
        onSetNumeric(item, hue, preset.hueDegrees.toDouble())
        onSetNumeric(item, sat, 254.0)
    }
}

/** Farben, die eine Lampe kann (wie im Menü „Lichtfarbe auswählen“). */
private fun lightPresetsFor(item: DeviceItem): List<LightColorPreset> {
    val tuya = item.rgbId != null && item.modeId != null
    return lightColorPresets.filter { p ->
        if (tuya) p.hueDegrees != null || p.name == "Weiß" || (p.kelvin != null && item.colorTempId != null)
        else (p.kelvin != null && item.colorTempId != null) || (p.hueDegrees != null && item.hueId != null && item.saturationId != null)
    }
}

@Composable
private fun LightColorPresetMenu(
    item: DeviceItem, enabled: Boolean,
    onToggle: (DeviceItem, Boolean) -> Unit,
    onSetNumeric: (DeviceItem, String, Double) -> Unit
) {
    val tuya = item.rgbId != null && item.modeId != null
    val presets = lightColorPresets.filter { p ->
        if (tuya) p.hueDegrees != null || p.name == "Weiß" || (p.kelvin != null && item.colorTempId != null)
        else (p.kelvin != null && item.colorTempId != null) || (p.hueDegrees != null && item.hueId != null && item.saturationId != null)
    }
    if (presets.isEmpty()) return
    var expanded by remember(item.stateId) { mutableStateOf(false) }
    // Gerade gewählte Farbe sofort zeigen, bis die Lampe ihre neuen Werte gemeldet hat.
    val current = currentLightColorPreset(item, presets)
    var picked by remember(item.stateId) { mutableStateOf<LightColorPreset?>(null) }
    LaunchedEffect(current) { picked = null }
    val shown = picked ?: current
    Box {
        OutlinedButton(onClick = { expanded = true }, enabled = enabled) {
            if (shown != null) Icon(if (shown.kelvin != null) Icons.Default.LightMode else Icons.Default.Circle, contentDescription = null, tint = shown.swatch)
            else Icon(Icons.Default.Palette, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(shown?.let { "Lichtfarbe: ${it.name}" } ?: "Lichtfarbe auswählen")
            Icon(Icons.Default.ArrowDropDown, contentDescription = null)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            presets.forEach { preset ->
                DropdownMenuItem(
                    text = { Text(preset.name) },
                    leadingIcon = { Icon(if (preset.kelvin != null) Icons.Default.LightMode else Icons.Default.Circle, contentDescription = null, tint = preset.swatch) },
                    onClick = {
                        expanded = false
                        picked = preset
                        applyLightColor(item, preset, onToggle, onSetNumeric)
                    }
                )
            }
        }
    }
}

@Composable
private fun LightsScreen(
    lights: List<DeviceItem>, rooms: List<String>, panel: Color, text: Color, connected: Boolean,
    selectedRoom: String?, onSelectRoom: (String) -> Unit,
    onToggle: (DeviceItem, Boolean) -> Unit,
    onEditDevice: (DeviceItem) -> Unit,
    onSetNumeric: (DeviceItem, String, Double) -> Unit,
    onSetDefaultBrightness: (DeviceItem, Int) -> Unit,
    defaultBrightness: (DeviceItem) -> Int
) {
    Text("Licht", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = text)
    RoomMenu(rooms, selectedRoom, panel, text, onSelectRoom, listOf("Ohne Raum" to { onSelectRoom("Nicht zugeordnet") }))
    if (!connected) Text("Bitte zuerst unter Einstellungen verbinden.", color = MaterialTheme.colorScheme.onSurfaceVariant)
    else if (lights.isEmpty()) Text("Keine schaltbaren Hue-Zustände gefunden. Prüfe die Hue-Objekte unter hue.0.", color = MaterialTheme.colorScheme.onSurfaceVariant)
    val context = LocalContext.current
    val lightOrder = remember { mutableStateListOf<String>().apply {
        val saved = context.getSharedPreferences("homepilot", Context.MODE_PRIVATE).getString("lightCardOrder", null)
        addAll(saved?.split("|").orEmpty())
    } }
    val visibleLights = lights.filter { selectedRoom == null || it.room.ifBlank { "Nicht zugeordnet" } == selectedRoom }
    val grouped = visibleLights.groupBy { it.room.ifBlank { "Nicht zugeordnet" } }
    // Lampen ohne Raum stehen am Ende, damit frisch übernommene Lampen auffindbar bleiben.
    val roomOrder = (rooms.filter { it != "Nicht zugeordnet" } + grouped.keys.filter { it !in rooms && it != "Nicht zugeordnet" } + "Nicht zugeordnet").distinct()
    if (connected && lights.isNotEmpty() && visibleLights.isEmpty()) Text("In diesem Raum sind keine Lampen.", color = MaterialTheme.colorScheme.onSurfaceVariant)
    roomOrder.filter { grouped[it].orEmpty().isNotEmpty() }.forEachIndexed { roomIndex, room ->
        val rawRoomItems = grouped[room].orEmpty()
        val roomIds = rawRoomItems.map { it.stateId ?: it.name }
        val roomItems = lightOrder.filter { it in roomIds }.mapNotNull { id -> rawRoomItems.find { (it.stateId ?: it.name) == id } } +
            rawRoomItems.filter { (it.stateId ?: it.name) !in lightOrder }.sortedBy { it.name.lowercase() }
        val accent = when (room.lowercase()) {
            "wohnzimmer" -> Color(0xFF6C63C7)
            "küche" -> Color(0xFFE09A22)
            "schlafzimmer" -> Color(0xFF4787C7)
            "bad", "badezimmer" -> Color(0xFF159A9C)
            "hauswirtschaft" -> Color(0xFF2E9B70)
            "nicht zugeordnet" -> Color(0xFFD97706)
            else -> listOf(Color(0xFF6C63C7), Color(0xFF159A9C), Color(0xFFE09A22), Color(0xFF4787C7))[roomIndex % 4]
        }
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(accent.copy(alpha = if (panel == Color.White) 0.10f else 0.20f)).padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(38.dp).clip(RoundedCornerShape(12.dp)).background(accent), contentAlignment = Alignment.Center) {
                    Icon(if (room == "Nicht zugeordnet") Icons.Default.WarningAmber else Icons.Default.HomeWork, null, tint = Color.White)
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(room, color = text, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    Text("${roomItems.size} ${if (roomItems.size == 1) "Lampe" else "Lampen"}", color = accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            roomItems.forEach { item ->
                val itemId = item.stateId ?: item.name
                var dragOffset by remember(itemId) { mutableFloatStateOf(0f) }
                var isDraggingLight by remember(itemId) { mutableStateOf(false) }
                var expanded by remember(item.stateId) { mutableStateOf(false) }
                var brightnessPercent by remember(item.stateId) { mutableFloatStateOf(item.currentBrightness?.toFloat() ?: 100f) }
                var turnOnPercent by remember(item.stateId) { mutableIntStateOf(defaultBrightness(item)) }
                LaunchedEffect(item.currentBrightness) { item.currentBrightness?.let { brightnessPercent = it.toFloat().coerceIn(1f, 100f) } }
                CardBlock(panel, text, item.name, "", Icons.Default.Lightbulb, action = { onEditDevice(item) }, actionIcon = Icons.Default.Edit, modifier = Modifier
                    .then(if (isDraggingLight) Modifier.background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)).border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(18.dp)) else Modifier)
                    .pointerInput(item.stateId, roomItems.size) {
                    detectDragGesturesAfterLongPress(
                        onDragStart = { isDraggingLight = true; dragOffset = 0f },
                        onDrag = { change, amount ->
                            change.consume()
                            dragOffset += amount.y
                            val threshold = size.height.toFloat().coerceAtLeast(1f) * 0.75f
                            val shift = (dragOffset / threshold).toInt()
                            if (shift != 0) {
                                val ids = roomItems.map { it.stateId ?: it.name }
                                val idx = ids.indexOf(itemId)
                                val target = (idx + shift).coerceIn(0, ids.lastIndex)
                                if (idx >= 0 && target != idx) {
                                    ids.filter { it !in lightOrder }.forEach { lightOrder.add(it) }
                                    lightOrder.remove(itemId)
                                    val targetId = ids[target]
                                    val insertAt = lightOrder.indexOf(targetId).coerceAtLeast(0)
                                    lightOrder.add(insertAt, itemId)
                                    context.getSharedPreferences("homepilot", Context.MODE_PRIVATE).edit()
                                        .putString("lightCardOrder", lightOrder.joinToString("|")).apply()
                                    dragOffset -= shift * threshold
                                }
                            }
                        },
                        onDragEnd = { dragOffset = 0f; isDraggingLight = false },
                        onDragCancel = { dragOffset = 0f; isDraggingLight = false }
                    )
                }) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) { Text(if (item.initialOn) "Eingeschaltet" else "Ausgeschaltet", color = if (item.initialOn) Green else text); Text(item.room, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp) }
                        Switch(checked = item.initialOn, enabled = connected && item.writable && item.stateId != null, onCheckedChange = { onToggle(item, it) })
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = { expanded = !expanded }) {
                            Text(if (expanded) "Einklappen" else "Erweitern")
                            Icon(if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore, contentDescription = null)
                        }
                    }
                    if (expanded) {
                    if (item.brightnessId != null) {
                        if (item.currentBrightness == null) {
                            Text("Aktuelle Helligkeit wird geladen …", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
                        } else {
                            Text("Aktuelle Helligkeit: ${brightnessPercent.toInt()}%", color = text, fontWeight = FontWeight.SemiBold)
                            Slider(value = brightnessPercent, onValueChange = { brightnessPercent = it }, valueRange = 1f..100f, enabled = connected,
                                onValueChangeFinished = { onSetNumeric(item, item.brightnessId, brightnessRaw(item, brightnessPercent.toDouble())) })
                        }
                        Text("Helligkeit beim Einschalten: ${turnOnPercent}%", color = text, fontWeight = FontWeight.SemiBold)
                        Slider(value = turnOnPercent.toFloat(), onValueChange = { turnOnPercent = it.toInt() }, valueRange = 1f..100f, enabled = connected,
                            onValueChangeFinished = { onSetDefaultBrightness(item, turnOnPercent); if (!item.initialOn) onSetNumeric(item, item.brightnessId, brightnessRaw(item, turnOnPercent.toDouble())) })
                    }
                    LightColorPresetMenu(item, connected, onToggle, onSetNumeric)
                    }
                }
            }
        }
    }
}

@Composable
private fun DevicesScreen(devices: List<DeviceItem>, rooms: List<String>, panel: Color, text: Color, connected: Boolean, selectedRoom: String?, onSelectRoom: (String) -> Unit, onToggle: (DeviceItem, Boolean) -> Unit, onEditDevice: (DeviceItem) -> Unit) {
    val visibleDevices = devices.filter { selectedRoom == null || it.room == selectedRoom }
    val unassigned = devices.filter { it.room.isBlank() || it.room == "Nicht zugeordnet" }
    Text("Geräte", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = text)
    RoomMenu(rooms, selectedRoom, panel, text, onSelectRoom, listOf("Ohne Raum" to { onSelectRoom("Nicht zugeordnet") }))
    if (selectedRoom == "Nicht zugeordnet") {
        CardBlock(panel, text, "Noch keinem Raum zugeordnet", "${unassigned.size} ${if (unassigned.size == 1) "Gerät" else "Geräte"}", Icons.Default.RoomPreferences) {
            if (unassigned.isEmpty()) {
                Text("Alle Geräte haben bereits einen Raum.", color = Green, fontSize = 13.sp)
            } else {
                Text("Diese Geräte brauchen noch einen Raum:", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
                unassigned.forEach { item ->
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color(0xFFFFF1D6)).clickable { onEditDevice(item) }.padding(horizontal = 10.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.WarningAmber, null, tint = Color(0xFFB66A00))
                        Spacer(Modifier.width(8.dp))
                        Text(item.name, color = Color(0xFF754500), fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        Icon(Icons.Default.Edit, null, tint = Color(0xFFB66A00))
                    }
                }
                Text("Tippe auf ein Gerät, um es zuzuweisen.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp)
            }
        }
    }
    if (!connected) Text("Bitte zuerst unter Einstellungen verbinden.", color = MaterialTheme.colorScheme.onSurfaceVariant)
    else if (devices.isEmpty()) Text("Noch keine Shelly-Geräte gefunden.", color = MaterialTheme.colorScheme.onSurfaceVariant)
    val context = LocalContext.current
    val deviceOrder = remember { mutableStateListOf<String>().apply {
        val saved = context.getSharedPreferences("homepilot", Context.MODE_PRIVATE).getString("deviceCardOrder", null)
        addAll(saved?.split("|").orEmpty())
    } }
    val grouped = visibleDevices.groupBy { it.room.ifBlank { "Nicht zugeordnet" } }
    val roomOrder = (rooms.filter { it != "Nicht zugeordnet" } + grouped.keys.filter { it !in rooms && it != "Nicht zugeordnet" }).distinct()
    roomOrder.filter { grouped[it].orEmpty().isNotEmpty() }.forEachIndexed { roomIndex, room ->
        val rawItems = grouped[room].orEmpty()
        val knownIds = rawItems.map { it.stateId ?: it.name }
        val roomItems = (deviceOrder.filter { it in knownIds }.mapNotNull { id -> rawItems.find { (it.stateId ?: it.name) == id } } + rawItems.filter { (it.stateId ?: it.name) !in deviceOrder }.sortedBy { it.name.lowercase() })
        val roomAccent = when (room.lowercase()) {
            "wohnzimmer" -> Color(0xFF6C63C7)
            "küche" -> Color(0xFFE09A22)
            "schlafzimmer" -> Color(0xFF4787C7)
            "bad", "badezimmer" -> Color(0xFF159A9C)
            "hauswirtschaft" -> Color(0xFF2E9B70)
            "nicht zugeordnet" -> Color(0xFFD97706)
            else -> listOf(Color(0xFF6C63C7), Color(0xFF159A9C), Color(0xFFE09A22), Color(0xFF4787C7))[roomIndex % 4]
        }
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(roomAccent.copy(alpha = if (panel == Color.White) 0.10f else 0.20f)).padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(38.dp).clip(RoundedCornerShape(12.dp)).background(roomAccent), contentAlignment = Alignment.Center) {
                    Icon(if (room == "Nicht zugeordnet") Icons.Default.WarningAmber else Icons.Default.HomeWork, null, tint = Color.White)
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(room, color = text, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    Text("${roomItems.size} ${if (roomItems.size == 1) "Gerät" else "Geräte"}", color = roomAccent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            roomItems.forEach { item ->
                val itemId = item.stateId ?: item.name
                var dragOffset by remember(itemId) { mutableFloatStateOf(0f) }
                var isDraggingDevice by remember(itemId) { mutableStateOf(false) }
                Box(Modifier.fillMaxWidth()
                    .then(if (isDraggingDevice) Modifier.background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)).border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(18.dp)) else Modifier)
                    .pointerInput(itemId, roomItems.size) {
                    detectDragGesturesAfterLongPress(
                        onDragStart = { isDraggingDevice = true; dragOffset = 0f },
                        onDrag = { change, amount ->
                            change.consume()
                            dragOffset += amount.y
                            val threshold = size.height.toFloat().coerceAtLeast(1f) * 0.75f
                            val shift = (dragOffset / threshold).toInt()
                            if (shift != 0) {
                                val ids = roomItems.map { it.stateId ?: it.name }
                                val idx = ids.indexOf(itemId)
                                val target = (idx + shift).coerceIn(0, ids.lastIndex)
                                if (idx >= 0 && target != idx) {
                                    ids.filter { it !in deviceOrder }.forEach { deviceOrder.add(it) }
                                    deviceOrder.remove(itemId)
                                    val targetId = ids[target]
                                    val insertAt = deviceOrder.indexOf(targetId).coerceAtLeast(0)
                                    deviceOrder.add(insertAt, itemId)
                                    context.getSharedPreferences("homepilot", Context.MODE_PRIVATE).edit()
                                        .putString("deviceCardOrder", deviceOrder.joinToString("|")).apply()
                                    dragOffset -= shift * threshold
                                }
                            }
                        },
                        onDragEnd = { dragOffset = 0f; isDraggingDevice = false },
                        onDragCancel = { dragOffset = 0f; isDraggingDevice = false }
                    )
                }) {
                CardBlock(panel, text, item.name, item.subtitle, when { item.stateId == AirIds.POWER -> Icons.Default.Air; item.name == "Wasser" -> Icons.Default.WaterDrop; item.kind == "light" -> Icons.Default.Lightbulb; item.kind == "device" -> Icons.Default.Devices; else -> Icons.Default.Power }, action = { onEditDevice(item) }, actionIcon = Icons.Default.Edit) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text(if (item.initialOn) "Eingeschaltet" else "Ausgeschaltet", color = if (item.initialOn) Green else text, fontWeight = FontWeight.SemiBold)
                            if (item.powerWatts != null) Text("Leistung: ${"%.1f".format(item.powerWatts)} W", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
                            Text(item.stateId ?: "", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 9.sp)
                            if (!item.writable) Text("Schalten aus Sicherheitsgründen gesperrt", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 10.sp)
                        }
                        Switch(checked = item.initialOn, enabled = connected && item.writable && item.stateId != null, onCheckedChange = { onToggle(item, it) })
                    }
                }
                }
            }
        }
    }
}

@Composable
private fun RoomsScreen(rooms: List<String>, devices: List<DeviceItem>, lights: List<DeviceItem>, panel: Color, text: Color, connected: Boolean,
    onToggle: (DeviceItem, Boolean) -> Unit, onSetNumeric: (DeviceItem, String, Double) -> Unit,
    onSetDefaultBrightness: (DeviceItem, Int) -> Unit, defaultBrightness: (DeviceItem) -> Int,
    onSelectRoom: (String?) -> Unit, onAddRoom: () -> Unit, onRenameRoom: (String, String) -> Unit,
    selectedRoom: String?, onEditDevice: (DeviceItem) -> Unit,
    hiddenItems: List<DeviceItem>, onShowHidden: () -> Unit,
    onRequestDeleteRoom: (String) -> Unit) {
    var renameRoom by remember { mutableStateOf<String?>(null) }
    var renameValue by remember { mutableStateOf("") }
    val activeRoom = selectedRoom ?: rooms.firstOrNull()
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Räume", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = text)
        IconButton(onClick = onAddRoom, modifier = Modifier.size(34.dp)) {
            Icon(Icons.Default.AddCircle, contentDescription = "Raum hinzufügen", tint = Blue, modifier = Modifier.size(23.dp))
        }
    }
    RoomMenu(rooms, activeRoom, panel, text, { onSelectRoom(it) }, listOf(
        "Ohne Raum" to { onSelectRoom("Nicht zugeordnet") }
    ))
    if (activeRoom != null) {
        Text(activeRoom, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = text)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = { renameRoom = activeRoom; renameValue = activeRoom }) { Text("Umbenennen") }
            if (activeRoom != "Nicht zugeordnet") TextButton(onClick = { onRequestDeleteRoom(activeRoom) }) { Text("Löschen") }
        }
        val roomItems = if (activeRoom == "Nicht zugeordnet") (devices + lights).filter { it.room.isBlank() || it.room == "Nicht zugeordnet" }.distinctBy { it.stateId ?: it.name } else (devices + lights).filter { it.room == activeRoom }.distinctBy { it.stateId ?: it.name }
        val lamps = roomItems.filter { it.kind == "light" }
        val switches = roomItems.filter { it.kind in listOf("plug", "relay", "switch") }
        val otherItems = roomItems.filter { it.kind !in listOf("light", "plug", "relay", "switch") }
        if (roomItems.isEmpty()) Text("Noch keine Geräte zugeordnet.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (lamps.isNotEmpty()) {
            Text("Lampen", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = text)
            val context = LocalContext.current
            val roomCardOrder_Lamp = remember { mutableStateListOf<String>().apply {
                val saved = context.getSharedPreferences("homepilot", Context.MODE_PRIVATE).getString("roomLampOrder", null)
                addAll(saved?.split("|").orEmpty())
            } }
            val ordered_Lamp = roomCardOrder_Lamp.filter { id -> lamps.any { (it.stateId ?: it.name) == id } }.mapNotNull { id -> lamps.find { (it.stateId ?: it.name) == id } } +
                lamps.filter { (it.stateId ?: it.name) !in roomCardOrder_Lamp }
            ordered_Lamp.forEach { item ->
                val roomItemId_Lamp = item.stateId ?: item.name
                var roomDragOffset_Lamp by remember(roomItemId_Lamp) { mutableFloatStateOf(0f) }
                var expanded by remember(item.stateId) { mutableStateOf(false) }
                var brightness by remember(item.stateId) { mutableFloatStateOf(item.currentBrightness?.toFloat() ?: 100f) }
                var turnOnPercent by remember(item.stateId) { mutableIntStateOf(defaultBrightness(item)) }
                LaunchedEffect(item.currentBrightness) { item.currentBrightness?.let { brightness = it.toFloat().coerceIn(1f, 100f) } }
                CardBlock(panel, text, item.name, "", Icons.Default.Lightbulb, action = { onEditDevice(item) }, actionIcon = Icons.Default.Edit, modifier = Modifier.pointerInput(roomItemId_Lamp, ordered_Lamp.size) {
                    detectDragGesturesAfterLongPress(onDragStart = { roomDragOffset_Lamp = 0f }, onDrag = { change, amount ->
                        change.consume(); roomDragOffset_Lamp += amount.y
                        val threshold = size.height.toFloat().coerceAtLeast(1f) * 0.75f
                        val shift = (roomDragOffset_Lamp / threshold).toInt()
                        if (shift != 0) {
                            val ids = ordered_Lamp.map { it.stateId ?: it.name }; val idx = ids.indexOf(roomItemId_Lamp)
                            val target = (idx + shift).coerceIn(0, ids.lastIndex)
                            if (idx >= 0 && target != idx) {
                                ids.filter { it !in roomCardOrder_Lamp }.forEach { roomCardOrder_Lamp.add(it) }
                                roomCardOrder_Lamp.remove(roomItemId_Lamp)
                                roomCardOrder_Lamp.add(roomCardOrder_Lamp.indexOf(ids[target]).coerceAtLeast(0), roomItemId_Lamp)
                                context.getSharedPreferences("homepilot", Context.MODE_PRIVATE).edit().putString("roomLampOrder", roomCardOrder_Lamp.joinToString("|")).apply()
                                roomDragOffset_Lamp -= shift * threshold
                            }
                        }
                    }, onDragEnd = { roomDragOffset_Lamp = 0f }, onDragCancel = { roomDragOffset_Lamp = 0f })
                }) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(if (item.initialOn) "Eingeschaltet" else "Ausgeschaltet", color = if (item.initialOn) Green else MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                        Switch(checked = item.initialOn, enabled = connected && item.writable && item.stateId != null, onCheckedChange = { onToggle(item, it) })
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = { expanded = !expanded }) {
                            Text(if (expanded) "Einklappen" else "Erweitern")
                            Icon(if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore, contentDescription = null)
                        }
                    }
                    if (expanded) {
                        LightColorPresetMenu(item, connected, onToggle, onSetNumeric)
                        if (item.brightnessId != null) {
                            Text(if (item.currentBrightness != null) "Aktuelle Helligkeit: ${brightness.toInt()}%" else "Aktuelle Helligkeit wird geladen …", color = if (item.currentBrightness != null) text else MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = FontWeight.SemiBold)
                            if (item.currentBrightness != null) Slider(value = brightness, onValueChange = { brightness = it }, valueRange = 1f..100f, enabled = connected,
                                onValueChangeFinished = { onSetNumeric(item, item.brightnessId, brightnessRaw(item, brightness.toDouble())) })
                            Text("Helligkeit beim Einschalten: ${turnOnPercent}%", color = text, fontWeight = FontWeight.SemiBold)
                            Slider(value = turnOnPercent.toFloat(), onValueChange = { turnOnPercent = it.toInt() }, valueRange = 1f..100f, enabled = connected,
                                onValueChangeFinished = { onSetDefaultBrightness(item, turnOnPercent); if (!item.initialOn) onSetNumeric(item, item.brightnessId, brightnessRaw(item, turnOnPercent.toDouble())) })
                        }
                    }
                }
            }
        }
        if (switches.isNotEmpty()) {
            Text("Schalter & Steckdosen", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = text)
            val context = LocalContext.current
            val roomCardOrder_Switch = remember { mutableStateListOf<String>().apply {
                val saved = context.getSharedPreferences("homepilot", Context.MODE_PRIVATE).getString("roomSwitchOrder", null)
                addAll(saved?.split("|").orEmpty())
            } }
            val ordered_Switch = roomCardOrder_Switch.filter { id -> switches.any { (it.stateId ?: it.name) == id } }.mapNotNull { id -> switches.find { (it.stateId ?: it.name) == id } } +
                switches.filter { (it.stateId ?: it.name) !in roomCardOrder_Switch }
            ordered_Switch.forEach { item ->
                val roomItemId_Switch = item.stateId ?: item.name
                var roomDragOffset_Switch by remember(roomItemId_Switch) { mutableFloatStateOf(0f) }
                CardBlock(panel, text, item.name, "", Icons.Default.Power, action = { onEditDevice(item) }, actionIcon = Icons.Default.Edit, modifier = Modifier.pointerInput(roomItemId_Switch, ordered_Switch.size) {
                    detectDragGesturesAfterLongPress(onDragStart = { roomDragOffset_Switch = 0f }, onDrag = { change, amount ->
                        change.consume(); roomDragOffset_Switch += amount.y
                        val threshold = size.height.toFloat().coerceAtLeast(1f) * 0.75f
                        val shift = (roomDragOffset_Switch / threshold).toInt()
                        if (shift != 0) {
                            val ids = ordered_Switch.map { it.stateId ?: it.name }; val idx = ids.indexOf(roomItemId_Switch)
                            val target = (idx + shift).coerceIn(0, ids.lastIndex)
                            if (idx >= 0 && target != idx) {
                                ids.filter { it !in roomCardOrder_Switch }.forEach { roomCardOrder_Switch.add(it) }
                                roomCardOrder_Switch.remove(roomItemId_Switch)
                                roomCardOrder_Switch.add(roomCardOrder_Switch.indexOf(ids[target]).coerceAtLeast(0), roomItemId_Switch)
                                context.getSharedPreferences("homepilot", Context.MODE_PRIVATE).edit().putString("roomSwitchOrder", roomCardOrder_Switch.joinToString("|")).apply()
                                roomDragOffset_Switch -= shift * threshold
                            }
                        }
                    }, onDragEnd = { roomDragOffset_Switch = 0f }, onDragCancel = { roomDragOffset_Switch = 0f })
                }) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(if (item.initialOn) "Eingeschaltet" else "Ausgeschaltet", color = if (item.initialOn) Green else MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                        Switch(
                            checked = item.initialOn,
                            enabled = connected && item.writable && item.stateId != null,
                            onCheckedChange = { onToggle(item, it) }
                        )
                    }
                    if (item.powerWatts != null) {
                        Text(
                            "Aktuelle Leistungsaufnahme: " + "%.1f".format(java.util.Locale.GERMANY, item.powerWatts) + " W",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 13.sp
                        )
                    }
                }
            }
        }
        if (otherItems.isNotEmpty()) {
            Text("Sonstiges", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = text)
            val context = LocalContext.current
            val roomCardOrder_Other = remember { mutableStateListOf<String>().apply {
                val saved = context.getSharedPreferences("homepilot", Context.MODE_PRIVATE).getString("roomOtherOrder", null)
                addAll(saved?.split("|").orEmpty())
            } }
            val ordered_Other = roomCardOrder_Other.filter { id -> otherItems.any { (it.stateId ?: it.name) == id } }.mapNotNull { id -> otherItems.find { (it.stateId ?: it.name) == id } } +
                otherItems.filter { (it.stateId ?: it.name) !in roomCardOrder_Other }
            ordered_Other.forEach { item ->
                val roomItemId_Other = item.stateId ?: item.name
                var roomDragOffset_Other by remember(roomItemId_Other) { mutableFloatStateOf(0f) }
                CardBlock(panel, text, item.name, "", if (item.stateId == AirIds.POWER) Icons.Default.Air else Icons.Default.Devices, action = { onEditDevice(item) }, actionIcon = Icons.Default.Edit, modifier = Modifier.pointerInput(roomItemId_Other, ordered_Other.size) {
                    detectDragGesturesAfterLongPress(onDragStart = { roomDragOffset_Other = 0f }, onDrag = { change, amount ->
                        change.consume(); roomDragOffset_Other += amount.y
                        val threshold = size.height.toFloat().coerceAtLeast(1f) * 0.75f
                        val shift = (roomDragOffset_Other / threshold).toInt()
                        if (shift != 0) {
                            val ids = ordered_Other.map { it.stateId ?: it.name }; val idx = ids.indexOf(roomItemId_Other)
                            val target = (idx + shift).coerceIn(0, ids.lastIndex)
                            if (idx >= 0 && target != idx) {
                                ids.filter { it !in roomCardOrder_Other }.forEach { roomCardOrder_Other.add(it) }
                                roomCardOrder_Other.remove(roomItemId_Other)
                                roomCardOrder_Other.add(roomCardOrder_Other.indexOf(ids[target]).coerceAtLeast(0), roomItemId_Other)
                                context.getSharedPreferences("homepilot", Context.MODE_PRIVATE).edit().putString("roomOtherOrder", roomCardOrder_Other.joinToString("|")).apply()
                                roomDragOffset_Other -= shift * threshold
                            }
                        }
                    }, onDragEnd = { roomDragOffset_Other = 0f }, onDragCancel = { roomDragOffset_Other = 0f })
                }) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        if (item.stateId == AirIds.POWER) {
                            Text(if (item.initialOn) "Eingeschaltet" else "Ausgeschaltet", color = if (item.initialOn) Green else MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                            Switch(checked = item.initialOn, enabled = connected && item.writable, onCheckedChange = { onToggle(item, it) })
                        } else Text(item.detail.ifBlank { item.kind }, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
    if (renameRoom != null) HomePilotDialog(onDismissRequest = { renameRoom = null }, title = { Text("Raum umbenennen") }, text = { OutlinedTextField(value = renameValue, onValueChange = { renameValue = it }, singleLine = true, label = { Text("Name") }, trailingIcon = { InputConfirmIcon() }) }, confirmButton = { TextButton(onClick = { onRenameRoom(renameRoom!!, renameValue); renameRoom = null }) { Text("Speichern") } }, dismissButton = { TextButton(onClick = { renameRoom = null }) { Text("Abbrechen") } })
}


private fun writeHiddenItems(items: List<DeviceItem>): String {
    val array = JSONArray()
    items.forEach { item ->
        val obj = JSONObject()
        obj.put("name", item.name); obj.put("subtitle", item.subtitle); obj.put("kind", item.kind)
        obj.put("initialOn", item.initialOn); obj.put("detail", item.detail); obj.put("stateId", item.stateId)
        obj.put("powerId", item.powerId); obj.put("writable", item.writable); obj.put("powerWatts", item.powerWatts); obj.put("room", item.room)
        obj.put("energyId", item.energyId); obj.put("energyUnit", item.energyUnit); obj.put("energyValue", item.energyValue)
        obj.put("brightnessId", item.brightnessId); obj.put("colorTempId", item.colorTempId); obj.put("hueId", item.hueId); obj.put("saturationId", item.saturationId)
        obj.put("rgbId", item.rgbId); obj.put("modeId", item.modeId); obj.put("tempMin", item.tempMin); obj.put("tempMax", item.tempMax); obj.put("brightMin", item.brightMin); obj.put("brightMax", item.brightMax)
        array.put(obj)
    }
    return array.toString()
}

private fun readHiddenItems(raw: String?): List<DeviceItem> = try {
    val array = JSONArray(raw ?: "[]")
    (0 until array.length()).mapNotNull { i ->
        val o = array.optJSONObject(i) ?: return@mapNotNull null
        DeviceItem(o.optString("name"), o.optString("subtitle"), o.optString("kind", "plug"), o.optBoolean("initialOn"), o.optString("detail"), o.optString("stateId").takeIf { it.isNotBlank() && it != "null" }, o.optString("powerId").takeIf { it.isNotBlank() && it != "null" }, o.optBoolean("writable", true), if (o.has("powerWatts") && !o.isNull("powerWatts")) o.optDouble("powerWatts") else null, o.optString("room", "Nicht zugeordnet"), o.optString("brightnessId").takeIf { it.isNotBlank() && it != "null" }, o.optString("colorTempId").takeIf { it.isNotBlank() && it != "null" }, o.optString("hueId").takeIf { it.isNotBlank() && it != "null" }, o.optString("saturationId").takeIf { it.isNotBlank() && it != "null" },
            energyId = o.optString("energyId").takeIf { it.isNotBlank() && it != "null" },
            energyUnit = o.optString("energyUnit").takeIf { it.isNotBlank() && it != "null" },
            energyValue = if (o.has("energyValue") && !o.isNull("energyValue")) o.optDouble("energyValue") else null,
            rgbId = o.optString("rgbId").takeIf { it.isNotBlank() && it != "null" },
            modeId = o.optString("modeId").takeIf { it.isNotBlank() && it != "null" },
            tempMin = if (o.has("tempMin") && !o.isNull("tempMin")) o.optDouble("tempMin") else null,
            tempMax = if (o.has("tempMax") && !o.isNull("tempMax")) o.optDouble("tempMax") else null,
            brightMin = if (o.has("brightMin") && !o.isNull("brightMin")) o.optDouble("brightMin") else null,
            brightMax = if (o.has("brightMax") && !o.isNull("brightMax")) o.optDouble("brightMax") else null)
    }
} catch (_: Exception) { emptyList() }

private fun readStringMap(raw: String?): Map<String, String> = try {
    val obj = JSONObject(raw ?: "{}"); val result = mutableMapOf<String, String>(); val keys = obj.keys(); while (keys.hasNext()) { val key = keys.next().toString(); result[key] = obj.optString(key) }; result
} catch (_: Exception) { emptyMap() }

private fun updateDeviceState(devices: MutableList<DeviceItem>, lights: MutableList<DeviceItem>, id: String, state: Boolean) {
    val d = devices.indexOfFirst { it.stateId == id }
    if (d >= 0) devices[d] = devices[d].copy(initialOn = state, detail = if (state) "Ein" else "Aus")
    val l = lights.indexOfFirst { it.stateId == id }
    if (l >= 0) lights[l] = lights[l].copy(initialOn = state, detail = if (state) "Ein" else "Aus")
}

private fun updateNumericDeviceValue(devices: MutableList<DeviceItem>, lights: MutableList<DeviceItem>, id: String, field: String, value: Double) {
    fun update(item: DeviceItem): DeviceItem = when (field) {
        "brightness" -> item.copy(currentBrightness = value)
        "colorTemp" -> item.copy(currentColorTemp = value)
        "hue" -> item.copy(currentHue = value)
        "saturation" -> item.copy(currentSaturation = value)
        else -> item
    }
    val d = devices.indexOfFirst { it.stateId == id }
    if (d >= 0) devices[d] = update(devices[d])
    val l = lights.indexOfFirst { it.stateId == id }
    if (l >= 0) lights[l] = update(lights[l])
}

private fun updateDeviceMeasurement(devices: MutableList<DeviceItem>, lights: MutableList<DeviceItem>, id: String, update: (DeviceItem) -> DeviceItem) {
    val d = devices.indexOfFirst { it.stateId == id }
    if (d >= 0) devices[d] = update(devices[d])
    val l = lights.indexOfFirst { it.stateId == id }
    if (l >= 0) lights[l] = update(lights[l])
}

private fun refreshStates(client: IoBrokerClient, url: String, devices: MutableList<DeviceItem>, lights: MutableList<DeviceItem>) {
    (devices + lights).forEach { item ->
        val id = item.stateId ?: return@forEach
        client.getState(url, id) { state, _ -> if (state != null) updateDeviceState(devices, lights, id, state) }
        val brightnessId = item.brightnessId
        if (brightnessId != null) client.getNumericState(url, brightnessId) { value ->
            if (value != null) updateNumericDeviceValue(devices, lights, id, "brightness", brightnessPercent(item, value))
        }
        val colorTempId = item.colorTempId
        if (colorTempId != null) client.getNumericState(url, colorTempId) { value ->
            // ioBroker.hue liefert die Farbtemperatur in Kelvin, die App rechnet intern in mired.
            if (value != null && value > 0.0) updateNumericDeviceValue(devices, lights, id, "colorTemp", if (value > 1000.0) 1_000_000.0 / value else value)
        }
        val hueId = item.hueId
        if (hueId != null) client.getNumericState(url, hueId) { value ->
            if (value != null) updateNumericDeviceValue(devices, lights, id, "hue", value)
        }
        val saturationId = item.saturationId
        if (saturationId != null) client.getNumericState(url, saturationId) { value ->
            if (value != null) updateNumericDeviceValue(devices, lights, id, "saturation", value)
        }
        val rgbId = item.rgbId
        if (rgbId != null) client.getTextState(url, rgbId) { value ->
            if (value != null) updateDeviceMeasurement(devices, lights, id) { it.copy(currentRgb = value) }
        }
        val modeId = item.modeId
        if (modeId != null) client.getTextState(url, modeId) { mode ->
            if (mode != null) updateDeviceMeasurement(devices, lights, id) { it.copy(currentColorMode = mode.trim().lowercase()) }
        }
        if (id.startsWith("hue.0.") && (item.colorTempId != null || hueId != null)) client.getTextState(url, "${id.substringBeforeLast('.')}.colormode") { mode ->
            if (mode != null) updateDeviceMeasurement(devices, lights, id) { it.copy(currentColorMode = mode.trim().lowercase()) }
        }
        val powerId = item.powerId
        if (powerId != null) client.getNumericState(url, powerId) { watts ->
            if (watts != null) updateDeviceMeasurement(devices, lights, id) { it.copy(powerWatts = watts) }
        }
        val energyId = item.energyId
        if (energyId != null) client.getNumericState(url, energyId) { value ->
            if (value != null) updateDeviceMeasurement(devices, lights, id) { it.copy(energyValue = value) }
        }
    }
}

@Composable
private fun DeviceHealthScreen(items: List<DeviceItem>, connected: Boolean, connectionStatus: String, floodBattery: Int, floodBatteryKnown: Boolean, panel: Color, text: Color) {
    Text("Geräteprobleme", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = text)
    val missingPower = items.filter { it.powerId != null && it.powerWatts == null }
    val hasAlerts = !connected || missingPower.isNotEmpty() || (floodBatteryKnown && floodBattery < 20)
    CardBlock(panel, text, if (hasAlerts) "Prüfung erforderlich" else "Keine bekannten Probleme", if (hasAlerts) "Es gibt Hinweise, die geprüft werden sollten." else "Verbindung und verfügbare Messwerte sehen unauffällig aus.", if (hasAlerts) Icons.Default.Warning else Icons.Default.CheckCircle) {
        Text(if (connected) "ioBroker-Verbindung: verbunden" else "ioBroker-Verbindung: fehlgeschlagen", color = if (connected) Green else Color(0xFFD62828), fontSize = 13.sp)
        if (!connected && connectionStatus.isNotBlank()) Text(connectionStatus, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
    }
    if (!connected) CardBlock(panel, text, "Verbindung prüfen", "HomePilot kann derzeit keine Daten abrufen", Icons.Default.WifiOff) {
        Text("Prüfe die ioBroker-Adresse und die Netzwerkverbindung. Bei Fernzugriff WireGuard manuell aktivieren.", color = text, fontSize = 13.sp)
    }
    if (missingPower.isNotEmpty()) CardBlock(panel, text, "Leistungsmessung fehlt", "Für diese Geräte ist ein Messdatenpunkt hinterlegt, liefert aber derzeit keinen Zahlenwert.", Icons.Default.Bolt) {
        missingPower.forEach { item -> Text("• ${item.name} · ${item.room}", color = text, fontSize = 13.sp) }
    }
    if (floodBatteryKnown && floodBattery < 20) CardBlock(panel, text, "Wassermelder-Batterie niedrig", "Batteriestand ${floodBattery}%", Icons.Default.BatteryAlert) {
        Text("Batterie des Shelly Flood zeitnah prüfen.", color = text, fontSize = 13.sp)
    }
    if (missingPower.isEmpty() && (connected || !connected) && !(floodBatteryKnown && floodBattery < 20)) CardBlock(panel, text, "Messwerte", "Keine fehlenden Leistungswerte erkannt", Icons.Default.CheckCircle) {
        Text("Es werden nur Hinweise angezeigt, die aus den tatsächlich vorhandenen Datenpunkten abgeleitet werden können.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
    }
    Text("Ein fehlender Messwert bedeutet nicht automatisch, dass ein Gerät offline oder defekt ist. Geräte ohne zuverlässigen Online-Datenpunkt werden nicht pauschal als offline markiert.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
}

@Composable
private fun SafetyScreen(alarm: Boolean, battery: Int, batteryKnown: Boolean, panel: Color, text: Color, known: Boolean, temperature: Double?) {
    Text("Sicherheit", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = text)
    CardBlock(panel, text, "Wassermelder Küche", "Shelly Flood Gen1 · Daten aus ioBroker", Icons.Default.WaterDrop) {
        if (alarm) Text("WASSERALARM – Wasser erkannt!", color = Color(0xFFD62828), fontWeight = FontWeight.Bold)
        else if (known) Text("Letzter gemeldeter Zustand: kein Wasser erkannt.", color = Green)
        else Text("Status unbekannt – noch keine gültige Sensormeldung erhalten.", color = text)
        Text(if (batteryKnown) "Batterie: $battery%" else "Batteriestand noch nicht verfügbar", color = text)
        temperature?.let { Text("Temperatur: " + String.format(java.util.Locale.GERMANY, "%.1f °C", it), color = text) }
        Text("Der Sensor meldet sich nur gelegentlich. Ein fehlendes Online-Signal wird daher nicht als Defekt gewertet.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
        if (alarm) Text("Die Android-Benachrichtigung wird beim Empfang des Alarms ausgelöst, solange HomePilot die Sensordaten abfragt.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp)
    }
}

@Composable
private fun HomePilotAccountLoginScreen(
    registry: HomePilotAccountRegistry?, accountsInvalid: Boolean,
    username: String, onUsername: (String) -> Unit,
    password: String, onPassword: (String) -> Unit, passwordConfirmation: String, onPasswordConfirmation: (String) -> Unit,
    displayName: String, onDisplayName: (String) -> Unit,
    loading: Boolean, status: String,
    ioBrokerAddress: String, onIoBrokerAddress: (String) -> Unit,
    onConnectAddress: () -> Unit, onScanSetupQr: () -> Unit,
    onLogin: () -> Unit
) {
    val setup = registry?.accounts?.isEmpty() == true
    var showPassword by remember { mutableStateOf(false) }
    var showPasswordConfirmation by remember { mutableStateOf(false) }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(Icons.Default.Home, contentDescription = null, tint = Blue, modifier = Modifier.size(58.dp))
        Spacer(Modifier.height(12.dp))
        Text("HomePilot", fontSize = 28.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
        Spacer(Modifier.height(8.dp))
        Text(
            when {
                accountsInvalid -> "Kontendaten nicht lesbar"
                registry == null && loading -> "HomePilot wird eingerichtet …"
                registry == null -> "ioBroker nicht erreichbar"
                setup -> "Ersteinrichtung · Administrator erstellen"
                else -> "Mit deinem HomePilot-Konto anmelden"
            },
            color = muted, textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(18.dp))
        if (registry == null) {
            if (accountsInvalid) {
                // Beschädigte lokale Daten werden nie automatisch ersetzt; der Hinweis steht unten.
            } else if (loading) {
                CircularProgressIndicator()
                Spacer(Modifier.height(10.dp))
                Text("Vorhandene Benutzerkonten werden aus ioBroker geladen.", color = muted, fontSize = 12.sp, textAlign = TextAlign.Center)
            } else {
                Text(
                    "HomePilot konnte ioBroker nicht erreichen. Falls sich die Adresse geändert hat, gib sie hier ein. " +
                        "Danach werden die vorhandenen Benutzerkonten geladen.",
                    color = muted, fontSize = 13.sp, textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(8.dp))
                LoginAddressField(ioBrokerAddress, onIoBrokerAddress)
                Spacer(Modifier.height(8.dp))
                Button(onClick = onConnectAddress, enabled = ioBrokerAddress.isNotBlank(), modifier = Modifier.fillMaxWidth()) { Text("Verbinden") }
                Spacer(Modifier.height(18.dp))
                HorizontalDivider()
                Spacer(Modifier.height(10.dp))
                SetupQrImportSection(onScanSetupQr)
            }
        } else {
            OutlinedTextField(value = username, onValueChange = onUsername, label = { Text("HomePilot-Benutzername") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            if (setup) { Spacer(Modifier.height(8.dp)); OutlinedTextField(value = displayName, onValueChange = onDisplayName, label = { Text("Anzeigename (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth()) }
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(value = password, onValueChange = onPassword, label = { Text(if (setup) "Passwort (mind. 8 Zeichen)" else "HomePilot-Passwort") }, singleLine = true, modifier = Modifier.fillMaxWidth(), visualTransformation = if (showPassword) androidx.compose.ui.text.input.VisualTransformation.None else androidx.compose.ui.text.input.PasswordVisualTransformation(), trailingIcon = { IconButton(onClick = { showPassword = !showPassword }) { Icon(if (showPassword) Icons.Default.VisibilityOff else Icons.Default.Visibility, contentDescription = if (showPassword) "Passwort verbergen" else "Passwort anzeigen") } })
            if (setup) {
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(value = passwordConfirmation, onValueChange = onPasswordConfirmation, label = { Text("Passwort wiederholen") }, singleLine = true, modifier = Modifier.fillMaxWidth(), visualTransformation = if (showPasswordConfirmation) androidx.compose.ui.text.input.VisualTransformation.None else androidx.compose.ui.text.input.PasswordVisualTransformation(), trailingIcon = { IconButton(onClick = { showPasswordConfirmation = !showPasswordConfirmation }) { Icon(if (showPasswordConfirmation) Icons.Default.VisibilityOff else Icons.Default.Visibility, contentDescription = if (showPasswordConfirmation) "Passwort verbergen" else "Passwort anzeigen") } })
                if (passwordConfirmation.isNotEmpty() && password != passwordConfirmation) {
                    Text("Die Passwörter stimmen nicht überein.", color = Color(0xFFD32F2F), fontSize = 12.sp)
                }
            }
            Spacer(Modifier.height(14.dp))
            Button(
                onClick = onLogin,
                enabled = !loading && username.isNotBlank() && password.isNotBlank() &&
                    (!setup || (password.length >= 8 && passwordConfirmation.isNotBlank() && password == passwordConfirmation)),
                modifier = Modifier.fillMaxWidth()
            ) { Text(if (setup) "Administrator erstellen" else "Anmelden") }
            if (setup) {
                Spacer(Modifier.height(18.dp))
                HorizontalDivider()
                Spacer(Modifier.height(10.dp))
                Text("Mit vorhandenem Benutzerkonto anmelden", fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                Text(
                    "Gib die Adresse deines ioBroker ein. HomePilot lädt die dort gespeicherten Konten; danach meldest du dich mit deinem bisherigen Benutzernamen und Passwort an.",
                    color = muted, fontSize = 12.sp
                )
                Spacer(Modifier.height(6.dp))
                LoginAddressField(ioBrokerAddress, onIoBrokerAddress)
                Spacer(Modifier.height(6.dp))
                OutlinedButton(onClick = onConnectAddress, enabled = !loading && ioBrokerAddress.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
                    Text(if (loading) "Vorhandene Konten werden geladen …" else "Vorhandene Konten laden")
                }
                Spacer(Modifier.height(18.dp))
                HorizontalDivider()
                Spacer(Modifier.height(10.dp))
                SetupQrImportSection(onScanSetupQr)
            }
        }
        if (status.isNotBlank()) {
            val positive = status.startsWith("Konten übernommen") || status.startsWith("Vorhandene Konten geladen")
            Spacer(Modifier.height(14.dp))
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                    .background(if (positive) Color(0xFFE6F4EA) else Color(0xFFFFE8E8)).padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(if (positive) Icons.Default.CheckCircle else Icons.Default.Error, contentDescription = null, tint = if (positive) Color(0xFF1B7F3B) else Color(0xFFB71C1C))
                Text(status, color = if (positive) Color(0xFF1B5E20) else Color(0xFFB71C1C), fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun LoginAddressField(value: String, onValueChange: (String) -> Unit) {
    OutlinedTextField(
        value = value, onValueChange = onValueChange,
        label = { Text("ioBroker-Adresse") }, placeholder = { Text("192.168.178.54") },
        singleLine = true, modifier = Modifier.fillMaxWidth()
    )
}

@Composable
private fun SetupQrImportSection(onScanSetupQr: () -> Unit) {
    Text("Von einem anderen Smartphone übernehmen", fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
    Text(
        "Auf dem eingerichteten Smartphone: Einstellungen → Benutzereinstellungen → „Anderes Smartphone einrichten“. " +
            "Dann hier den angezeigten QR-Code scannen. Konten und ioBroker-Adresse werden übernommen.",
        color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp
    )
    Spacer(Modifier.height(6.dp))
    OutlinedButton(onClick = onScanSetupQr, modifier = Modifier.fillMaxWidth()) {
        Icon(Icons.Default.QrCodeScanner, contentDescription = null)
        Spacer(Modifier.width(8.dp))
        Text("QR-Code scannen")
    }
}


@Composable
private fun StartupUpdateCheck(appVersion: String, onOpenSettings: () -> Unit) {
    val context = LocalContext.current
    var availableVersion by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        // Seit 1.41.0: in den App-Einstellungen abschaltbar (je Handy).
        if (!StartupUpdateSetting.enabled(context)) return@LaunchedEffect
        try {
            val release = GithubUpdates.latestRelease(context)
            val installed = appVersion.split(".").map { it.toIntOrNull() ?: 0 }
            val latest = release.version.split(".").map { it.toIntOrNull() ?: 0 }
            var comparison = 0
            for (i in 0 until maxOf(installed.size, latest.size)) {
                val delta = latest.getOrElse(i) { 0 }.compareTo(installed.getOrElse(i) { 0 })
                if (delta != 0) { comparison = delta; break }
            }
            if (comparison > 0) availableVersion = release.version
        } catch (_: Exception) {
            // Bei fehlender Verbindung oder nicht erreichbarem GitHub kein Popup.
        }
    }
    availableVersion?.let { version ->
        HomePilotDialog(
            onDismissRequest = { availableVersion = null },
            title = { Text("HomePilot-Update verfügbar") },
            text = { Text("Version $version ist verfügbar. Du kannst das Update in den Einstellungen herunterladen.") },
            confirmButton = {
                TextButton(onClick = { availableVersion = null; onOpenSettings() }) { Text("Zu Einstellungen") }
            },
            dismissButton = {
                TextButton(onClick = { availableVersion = null }) { Text("Später") }
            }
        )
    }
}

@Composable
internal fun SettingsMenuSection(
    panel: Color, text: Color, title: String, subtitle: String, icon: ImageVector,
    expanded: Boolean, onClick: () -> Unit, alert: Boolean = false, content: @Composable ColumnScope.() -> Unit
) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(if (panel == Color.White) Color(0xFFF8FAFC) else panel.copy(alpha = 0.45f))) {
        Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(38.dp).clip(RoundedCornerShape(11.dp)).background(if (alert) Color(0xFFD32F2F) else Blue), contentAlignment = Alignment.Center) { Icon(icon, null, tint = Color.White, modifier = Modifier.size(21.dp)) }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) { Text(title, color = text, fontWeight = FontWeight.Bold, fontSize = 14.sp); Text(subtitle, color = if (alert) Color(0xFFD32F2F) else MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp, fontWeight = if (alert) FontWeight.SemiBold else FontWeight.Normal) }
            Icon(if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore, contentDescription = if (expanded) "Einklappen" else "Ausklappen", tint = Blue)
        }
        if (expanded) Column(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
    }
}

@Composable
private fun DiagnosticText(value: String?, color: Color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize: androidx.compose.ui.unit.TextUnit = 10.sp) {
    if (LocalDiagnosticsEnabled.current && !value.isNullOrBlank()) Text(value, color = color, fontSize = fontSize)
}

@Composable
private fun SettingsScreen(dark: Boolean, onDark: (Boolean) -> Unit, panel: Color, text: Color, fontScale: Float, onFontScale: (Float) -> Unit, showDiagnostics: Boolean, onShowDiagnostics: (Boolean) -> Unit, onBack: () -> Unit,
    serverUrl: String, onServerUrl: (String) -> Unit, weatherCity: String, onWeatherCity: (String) -> Unit,
    status: String, connected: Boolean, onConnect: () -> Unit,
    onSearchDevices: () -> Unit, onOpenLights: () -> Unit, onOpenDevices: () -> Unit, onOpenEnergy: () -> Unit, onOpenRooms: () -> Unit, onOpenHealth: () -> Unit, onShowHidden: () -> Unit,
    guestWifiSsid: String, guestWifiPassword: String, onGuestWifi: (String, String) -> Unit,
    heatingUsers: Set<String>?, onHeatingUsers: (Set<String>) -> Unit,
    voiceDefaultRoom: String, onVoiceDefaultRoom: (String) -> Unit,
    surplusWatts: Int, surplusMinutes: Int, onSurplus: (Int, Int) -> Unit,
    rooms: List<String>, onChooseRoom: (String) -> Unit,
    homePilotAccount: HomePilotAccount?, homePilotAccounts: List<HomePilotAccount>, onHomePilotSwitch: () -> Unit, onAddHomePilotAccount: (String, String, String, String) -> Unit, onResetHomePilotPassword: (String, String) -> Unit, onDeleteHomePilotAccount: (String) -> Unit,
    expandedSetting: String?, onExpandedSettingChange: (String?) -> Unit,
    showUpdateCard: Boolean = false, onUpdateCardShown: () -> Unit = {}) {
    fun toggle(setting: String) { onExpandedSettingChange(if (expandedSetting == setting) null else setting) }
    Row(Modifier.fillMaxWidth().padding(top=4.dp,bottom=12.dp),verticalAlignment=Alignment.CenterVertically) {
        Text("Einstellungen",fontSize=22.sp,fontWeight=FontWeight.Bold,color=text,modifier=Modifier.weight(1f))
        Text("Dark Mode",fontSize=13.sp,fontWeight=FontWeight.SemiBold,color=text)
        Spacer(Modifier.width(8.dp))
        Switch(checked=dark,onCheckedChange=onDark)
    }

    val context = LocalContext.current
    val isAdmin = homePilotAccount?.role == HomePilotAccount.ADMIN
    var showOwnPasswordDialog by remember { mutableStateOf(false) }
    var ownHomePilotPassword by remember { mutableStateOf("") }
    var showOwnPassword by remember { mutableStateOf(false) }
    var showNewHomePilotUser by remember { mutableStateOf(false) }
    var showNewUserPassword by remember { mutableStateOf(false) }
    var showNewUserPasswordConfirmation by remember { mutableStateOf(false) }
    var showResetPassword by remember { mutableStateOf(false) }
    var newHomePilotUsername by remember { mutableStateOf("") }
    var newHomePilotDisplayName by remember { mutableStateOf("") }
    var newHomePilotPassword by remember { mutableStateOf("") }
    var newHomePilotPasswordConfirmation by remember { mutableStateOf("") }
    var newHomePilotRole by remember { mutableStateOf(HomePilotAccount.USER) }
    var resetHomePilotUser by remember { mutableStateOf<HomePilotAccount?>(null) }
    var deleteHomePilotUser by remember { mutableStateOf<HomePilotAccount?>(null) }
    var resetHomePilotPasswordValue by remember { mutableStateOf("") }
    var setupQrBitmap by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
    var setupQrError by remember { mutableStateOf("") }
    @Composable
    fun renderSettingsSection(sectionId: String) {
        when (sectionId) {
            "reminders" -> TodoReminderSettingsSection(panel, text, expandedSetting == "Erinnerungen") { toggle("Erinnerungen") }
            // Seit 1.53.0 nur für Admins (Nutzerwunsch 10.12.2026).
            "devices" -> if (isAdmin) {
    SettingsMenuSection(panel,text,"Geräte-Einstellungen","Geräte suchen, verwalten und Probleme prüfen",Icons.Default.Tune,expandedSetting=="Geräte-Einstellungen",{toggle("Geräte-Einstellungen")}) {
        Button(onClick=onSearchDevices,modifier=Modifier.fillMaxWidth()) { Icon(Icons.Default.Search,null); Spacer(Modifier.width(8.dp)); Text("Geräte suchen") }
        Button(onClick=onOpenLights,modifier=Modifier.fillMaxWidth()) { Icon(Icons.Default.Lightbulb,null); Spacer(Modifier.width(8.dp)); Text("Lichtseite") }
        Button(onClick=onOpenDevices,modifier=Modifier.fillMaxWidth()) { Icon(Icons.Default.Devices,null); Spacer(Modifier.width(8.dp)); Text("Geräteseite") }
        Button(onClick=onOpenEnergy,modifier=Modifier.fillMaxWidth()) { Icon(Icons.Default.Bolt,null); Spacer(Modifier.width(8.dp)); Text("Energieseite") }
        Button(onClick=onOpenRooms,modifier=Modifier.fillMaxWidth()) { Icon(Icons.Default.HomeWork,null); Spacer(Modifier.width(8.dp)); Text("Raumseite") }
        Button(onClick=onShowHidden,modifier=Modifier.fillMaxWidth()) { Icon(Icons.Default.VisibilityOff,null); Spacer(Modifier.width(8.dp)); Text("Ausgeblendete Geräte") }
        Button(onClick=onOpenHealth,modifier=Modifier.fillMaxWidth()) { Icon(Icons.Default.HealthAndSafety,null); Spacer(Modifier.width(8.dp)); Text("Problemübersicht öffnen") }
    }
            }
            "account" -> {
    SettingsMenuSection(panel,text,"Mein Konto",homePilotAccount?.let { "${it.displayName} · ${if(it.role==HomePilotAccount.ADMIN) "Administrator" else "Benutzer"}" } ?: "Nicht angemeldet",Icons.Default.AccountCircle,expandedSetting=="Mein Konto",{toggle("Mein Konto")}) {
        TextButton(onClick={ownHomePilotPassword="";showOwnPassword=false;showOwnPasswordDialog=true},modifier=Modifier.fillMaxWidth()) { Text("Eigenes Passwort ändern") }
        TextButton(onClick=onHomePilotSwitch,modifier=Modifier.fillMaxWidth()) { Text("HomePilot-Benutzer wechseln") }
    }
            }
            "users" -> if (isAdmin) {
    // Seit 1.54.0: Benutzerverwaltung und Rechte (Heizung je Person) in einem Bereich unter „System“.
    val heatingVisible = heatingUsers ?: homePilotAccounts.filter { it.role == HomePilotAccount.ADMIN }.map { it.username }.toSet()
    SettingsMenuSection(panel,text,"Benutzer & Rechte","${homePilotAccounts.size} Konten · wer was sehen darf",Icons.Default.ManageAccounts,expandedSetting=="Benutzer & Rechte",{toggle("Benutzer & Rechte")}) {
        Text("Konten werden mit ioBroker und gekoppelten Smartphones abgeglichen.",color=Muted,fontSize=12.sp)
        run {
            homePilotAccounts.forEach { account ->
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { Text(account.displayName,color=text,fontWeight=FontWeight.SemiBold); Text("${account.username} · ${if(account.role==HomePilotAccount.ADMIN) "Admin" else "Benutzer"}",color=Muted,fontSize=11.sp) }
                    TextButton(onClick={resetHomePilotUser=account;resetHomePilotPasswordValue="";showResetPassword=false}) { Text("Passwort") }
                    if(account.username!=homePilotAccount?.username) TextButton(onClick={deleteHomePilotUser=account}) { Text("Löschen") }
                }
                Row(Modifier.fillMaxWidth().padding(start=12.dp),verticalAlignment=Alignment.CenterVertically) {
                    Icon(Icons.Default.Thermostat,null,tint=Blue,modifier=Modifier.size(16.dp)); Spacer(Modifier.width(6.dp))
                    Text("Heizung sehen und steuern",color=Muted,fontSize=12.sp,modifier=Modifier.weight(1f))
                    Switch(checked=account.username in heatingVisible,onCheckedChange={ on -> onHeatingUsers(if(on) heatingVisible + account.username else heatingVisible - account.username) })
                }
                HorizontalDivider(color=MaterialTheme.colorScheme.outlineVariant)
            }
            Button(onClick={showNewHomePilotUser=true;newHomePilotUsername="";newHomePilotDisplayName="";newHomePilotPassword="";newHomePilotPasswordConfirmation="";newHomePilotRole=HomePilotAccount.USER},modifier=Modifier.fillMaxWidth()) { Text("Benutzer hinzufügen") }
        }
    }
            }
            "pairing" -> HomePilotPairingSection(panel, text)
            "display" -> {
    SettingsMenuSection(panel,text,"Darstellung",(if(dark) "Dark Mode" else "Hell") + " · Schrift ${(fontScale*100).toInt()} %",Icons.Default.Palette,expandedSetting=="Darstellung",{toggle("Darstellung")}) {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            Text("Dark Mode",color=text,fontWeight=FontWeight.Bold,fontSize=14.sp,modifier=Modifier.weight(1f))
            Switch(checked=dark,onCheckedChange=onDark)
        }
        Divider()
        Text("Schriftgröße",color=text,fontWeight=FontWeight.Bold,fontSize=14.sp)
        Text("Passt die Schrift in der gesamten App an.",color=MaterialTheme.colorScheme.onSurfaceVariant,fontSize=12.sp)
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(4.dp),verticalAlignment=Alignment.CenterVertically) {
            listOf(0.85f to "Klein",1.0f to "Normal",1.15f to "Groß",1.30f to "Sehr groß",1.50f to "Max.").forEach { (scale,label) ->
                val selected = kotlin.math.abs(fontScale-scale)<0.01f
                Column(Modifier.weight(1f).clip(RoundedCornerShape(8.dp)).background(if(selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant).clickable { onFontScale(scale) }.padding(vertical=8.dp,horizontal=2.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                    Text(label,fontSize=10.sp,fontWeight=if(selected) FontWeight.Bold else FontWeight.Normal,color=if(selected) MaterialTheme.colorScheme.onPrimaryContainer else text,textAlign=TextAlign.Center)
                    Text("${(scale*100).toInt()}%",fontSize=11.sp,fontWeight=if(selected) FontWeight.Bold else FontWeight.Normal,color=if(selected) MaterialTheme.colorScheme.onPrimaryContainer else text)
                }
            }
        }
    }
            }
            "voice" -> {
    SettingsMenuSection(panel,text,"Stimme","Wie HomePilot vorliest",Icons.Default.RecordVoiceOver,expandedSetting=="Stimme",{toggle("Stimme")}) {
        VoiceSettingsContent(panel, text)
    }
            }
            "background" -> BackgroundDeliverySettingsSection(panel, text, expandedSetting == "Hintergrund") { toggle("Hintergrund") }
            "connection" -> if (isAdmin) {
    SettingsMenuSection(panel,text,"ioBroker-Verbindung",if(connected) "Verbunden" else "Nicht verbunden",Icons.Default.Hub,expandedSetting=="ioBroker-Verbindung",{toggle("ioBroker-Verbindung")}) {
        OutlinedTextField(
            value=serverUrl,
            onValueChange=onServerUrl,
            label={Text("Serveradresse",fontSize=10.sp)},
            singleLine=true,
            textStyle=LocalTextStyle.current.copy(fontSize=12.sp),
            modifier=Modifier.fillMaxWidth().height((48 + 12*fontScale).dp),
            trailingIcon={InputConfirmIcon()}
        )
        val statusHasError=listOf("fehlgeschlagen","timeout","nicht geantwortet","send failed","Fehler","disconnected").any { status.contains(it,ignoreCase=true) }
        val statusColor=when { statusHasError -> Color(0xFFD32F2F); connected && !status.contains("prüfe",ignoreCase=true) -> Green; else -> Muted }
        Text(if(connected && !statusHasError) "ioBroker verbunden" else status,color=statusColor,fontSize=12.sp)
        if(!connected) Button(onClick=onConnect,modifier=Modifier.fillMaxWidth()) { Text("Verbindung herstellen") }
        Text(if(IoBrokerLogin.username.isBlank()) "ioBroker-Anmeldung: nicht hinterlegt" else "ioBroker-Anmeldung: ${IoBrokerLogin.username}",color=Muted,fontSize=11.sp)
        OutlinedButton(onClick={ IoBrokerLogin.open() },modifier=Modifier.fillMaxWidth()) { Text(if(IoBrokerLogin.username.isBlank()) "Benutzer und Passwort hinterlegen" else "Benutzer und Passwort ändern") }
        Divider()
        Text("Anderes Smartphone einrichten",color=text,fontWeight=FontWeight.Bold,fontSize=14.sp)
        Text("Zeigt einen QR-Code mit allen Konten und der ioBroker-Adresse. Das neue Smartphone scannt ihn auf dem Anmeldebildschirm. Gültig 10 Minuten.",color=Muted,fontSize=11.sp)
        OutlinedButton(onClick={
            val registry = HomePilotAccountStore(context).loadedRegistry()
            val payload = registry?.takeIf { it.accounts.isNotEmpty() }?.let { HomePilotSetupTransfer.create(it, IoBrokerAddress.saved(context.getSharedPreferences("homepilot", Context.MODE_PRIVATE))) }
            setupQrBitmap = payload?.let { runCatching { de.homepilot.app.sync.HomePilotPairingQrCode.encode(it, 720).toSetupBitmap() }.getOrNull() }
            setupQrError = if (setupQrBitmap == null) "QR-Code konnte nicht erzeugt werden." else ""
        },modifier=Modifier.fillMaxWidth()) { Icon(Icons.Default.QrCode,null); Spacer(Modifier.width(8.dp)); Text("QR-Code anzeigen") }
        if(setupQrError.isNotBlank()) Text(setupQrError,color=Color(0xFFD32F2F),fontSize=12.sp)
    }
            }
            "diagnostics" -> if (isAdmin) {
    SettingsMenuSection(panel,text,"Diagnosetexte",if(showDiagnostics) "Werden angezeigt" else "Aus",Icons.Default.BugReport,expandedSetting=="Diagnosetexte",{toggle("Diagnosetexte")}) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Diagnosetexte anzeigen", color = text, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                Text("Technische Rückmeldungen und Adapterdetails bei Bedarf einblenden.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp)
            }
            Switch(checked = showDiagnostics, onCheckedChange = onShowDiagnostics)
        }
    }
            }
            "voiceroom" -> if (isAdmin) {
    var open by remember { mutableStateOf(false) }
    SettingsMenuSection(panel,text,"Sprache: nur „Licht“","„Licht an“ ohne Raum schaltet: $voiceDefaultRoom",Icons.Default.Lightbulb,expandedSetting=="Sprache Licht",{toggle("Sprache Licht")}) {
        Box {
            OutlinedButton(onClick = { open = true }) { Text(voiceDefaultRoom); Icon(Icons.Default.ArrowDropDown, null) }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                rooms.filter { it != "Nicht zugeordnet" }.forEach { r -> DropdownMenuItem(text = { Text(r) }, onClick = { open = false; onVoiceDefaultRoom(r) }) }
            }
        }
    }
            }
            "surplus" -> if (isAdmin) {
    // Seit 1.55.0: Schwelle und Mindestdauer der Überschuss-Meldung, gilt für alle Handys.
    var wattsInput by remember(surplusWatts) { mutableStateOf(surplusWatts.toString()) }
    var minutesInput by remember(surplusMinutes) { mutableStateOf(surplusMinutes) }
    var minutesOpen by remember { mutableStateOf(false) }
    val wattsValue = wattsInput.trim().toIntOrNull()?.takeIf { it in 100..30000 }
    SettingsMenuSection(panel,text,"Strom-Überschuss","Meldung ab $surplusWatts W für $surplusMinutes Min.",Icons.Default.SolarPower,expandedSetting=="Überschuss",{toggle("Überschuss")}) {
        OutlinedTextField(value=wattsInput,onValueChange={wattsInput=it.filter(Char::isDigit).take(5)},label={Text("Mindest-Einspeisung in Watt")},singleLine=true,
            keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number),isError=wattsValue==null,modifier=Modifier.fillMaxWidth())
        Box {
            OutlinedButton(onClick = { minutesOpen = true }) { Text("Mindestens $minutesInput Minuten am Stück"); Icon(Icons.Default.ArrowDropDown, null) }
            DropdownMenu(expanded = minutesOpen, onDismissRequest = { minutesOpen = false }) {
                PushSettings.SURPLUS_MINUTE_CHOICES.forEach { m -> DropdownMenuItem(text = { Text("$m Minuten") }, onClick = { minutesOpen = false; minutesInput = m }) }
            }
        }
        Text("Geprüft wird alle 5 Minuten. Jede Messung muss über der Schwelle liegen, sonst beginnt die Zeit neu. Danach höchstens eine Meldung, bis die Einspeisung 30 Minuten darunter war. Vorher prüft die Wetterprognose, ob die Sonne noch hält.",
            color=MaterialTheme.colorScheme.onSurfaceVariant,fontSize=11.sp)
        Button(onClick={ wattsValue?.let { onSurplus(it, minutesInput) } },enabled=wattsValue!=null&&(wattsValue!=surplusWatts||minutesInput!=surplusMinutes),modifier=Modifier.fillMaxWidth()) { Text("Speichern") }
    }
            }
            "fritzbox" -> if (isAdmin) {
    // Seit 1.45.1: Zugangsdaten des Gäste-WLANs nur für Admins, gelten über die gemeinsame Einrichtung für alle Handys.
    var ssidInput by remember(guestWifiSsid) { mutableStateOf(guestWifiSsid) }
    var passwordInput by remember(guestWifiPassword) { mutableStateOf(guestWifiPassword) }
    SettingsMenuSection(panel,text,"FRITZ!Box",if(guestWifiSsid.isBlank()) "Gäste-WLAN nicht eingetragen" else "Gäste-WLAN: $guestWifiSsid",Icons.Default.Router,expandedSetting=="FRITZ!Box",{toggle("FRITZ!Box")}) {
        OutlinedTextField(value=ssidInput,onValueChange={ssidInput=it},label={Text("Name Gäste-WLAN")},singleLine=true,modifier=Modifier.fillMaxWidth())
        OutlinedTextField(value=passwordInput,onValueChange={passwordInput=it},label={Text("Passwort Gäste-WLAN")},singleLine=true,modifier=Modifier.fillMaxWidth())
        Button(onClick={ onGuestWifi(ssidInput.trim(), passwordInput) },enabled=ssidInput.trim()!=guestWifiSsid||passwordInput!=guestWifiPassword,modifier=Modifier.fillMaxWidth()) { Text("Speichern") }
    }
            }
            "weather" -> if (isAdmin) {
    SettingsMenuSection(panel,text,"Wetter","5-Tage-Prognose auf der Startseite",Icons.Default.WbSunny,expandedSetting=="Wetter",{toggle("Wetter")}) {
        OutlinedTextField(value=weatherCity,onValueChange=onWeatherCity,label={Text("Ort oder Postleitzahl")},singleLine=true,modifier=Modifier.fillMaxWidth(),trailingIcon={InputConfirmIcon()})
        Text("Wetterdaten von Open-Meteo; benötigt eine Internetverbindung.",color=Muted,fontSize=11.sp)
    }
            }
        }
    }
    // Seit 1.54.0 nach Geltung gruppiert (Nutzerwunsch 10.12.2026): Mein Konto · App (dieses Handy) · System (nur Admins, alle Handys) · Über HomePilot.
    @Composable
    fun GroupTitle(title: String, subtitle: String) {
        Column(Modifier.fillMaxWidth().padding(top = 10.dp, start = 4.dp)) {
            Text(title, color = text, fontWeight = FontWeight.Bold, fontSize = 18.sp)
            Text(subtitle, color = Muted, fontSize = 12.sp)
        }
    }
    renderSettingsSection("account")
    GroupTitle("App", "Gilt nur auf diesem Handy")
    if (!isAdmin && !connected) {
        // Ohne Admin-Bereich: Verbindungsstatus und Neu-Verbinden hier.
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(panel).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(status.ifBlank { "Nicht mit ioBroker verbunden" }, color = Color(0xFFD32F2F), fontSize = 12.sp, modifier = Modifier.weight(1f))
            Button(onClick = onConnect) { Text("Verbinden") }
        }
    }
    listOf("display", "reminders", "background", "voice").forEach { renderSettingsSection(it) }
    if (isAdmin) {
        GroupTitle("System", "Gilt für alle Handys · nur für Admins")
        listOf("users", "devices", "connection", "pairing", "weather", "fritzbox", "surplus", "voiceroom", "diagnostics").forEach { renderSettingsSection(it) }
    }
    GroupTitle("Über HomePilot", "Version, Updates und Änderungen")
    // Update-Kachel steht seit 1.40.0 außerhalb der aufklappbaren Bereiche ganz unten, damit ein
    // anstehendes Update sofort sichtbar ist (Nutzerwunsch 05.12.2026). Nur die Position ist neu,
    // GithubUpdateCard selbst ist unverändert.
    val updateCardRequester = remember { BringIntoViewRequester() }
    LaunchedEffect(showUpdateCard) {
        if (showUpdateCard) {
            // Warten, bis der Seitenwechsel fertig ist.
            delay(450)
            updateCardRequester.bringIntoView()
            onUpdateCardShown()
        }
    }
    Column(
        Modifier.fillMaxWidth().bringIntoViewRequester(updateCardRequester).clip(RoundedCornerShape(18.dp))
            .background(if (panel == Color.White) Color(0xFFF8FAFC) else panel.copy(alpha = 0.45f)).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text("App-Version",color=text,fontWeight=FontWeight.Bold,fontSize=14.sp)
        GithubUpdateCard(appVersion=BuildConfig.VERSION_NAME)
    }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(panel).padding(12.dp)) { ChangelogSection(text) }
    if(showOwnPasswordDialog && homePilotAccount!=null) HomePilotDialog(onDismissRequest={showOwnPasswordDialog=false},title={Text("Eigenes HomePilot-Passwort ändern")},text={Column { Text("Neues Passwort (mindestens 8 Zeichen)"); OutlinedTextField(value=ownHomePilotPassword,onValueChange={ownHomePilotPassword=it},singleLine=true,visualTransformation=if(showOwnPassword) androidx.compose.ui.text.input.VisualTransformation.None else androidx.compose.ui.text.input.PasswordVisualTransformation(),trailingIcon={IconButton(onClick={showOwnPassword=!showOwnPassword}) { Icon(if(showOwnPassword) Icons.Default.VisibilityOff else Icons.Default.Visibility,contentDescription=if(showOwnPassword) "Passwort verbergen" else "Passwort anzeigen") }}) }},confirmButton={TextButton(onClick={onResetHomePilotPassword(homePilotAccount.username,ownHomePilotPassword);showOwnPasswordDialog=false}) { Text("Speichern") }},dismissButton={TextButton(onClick={showOwnPasswordDialog=false}) { Text("Abbrechen") }})
    if(showNewHomePilotUser) HomePilotDialog(onDismissRequest={showNewHomePilotUser=false},dismissOnClickOutside=false,title={Text("HomePilot-Benutzer anlegen")},text={Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value=newHomePilotUsername,onValueChange={newHomePilotUsername=it},label={Text("Benutzername")},singleLine=true,modifier=Modifier.fillMaxWidth())
                OutlinedTextField(value=newHomePilotDisplayName,onValueChange={newHomePilotDisplayName=it},label={Text("Anzeigename")},singleLine=true,modifier=Modifier.fillMaxWidth())
                OutlinedTextField(value=newHomePilotPassword,onValueChange={newHomePilotPassword=it},label={Text("Passwort (min. 8 Zeichen)")},singleLine=true,visualTransformation=if(showNewUserPassword) androidx.compose.ui.text.input.VisualTransformation.None else androidx.compose.ui.text.input.PasswordVisualTransformation(),trailingIcon={IconButton(onClick={showNewUserPassword=!showNewUserPassword}) { Icon(if(showNewUserPassword) Icons.Default.VisibilityOff else Icons.Default.Visibility,contentDescription=if(showNewUserPassword) "Passwort verbergen" else "Passwort anzeigen") }},modifier=Modifier.fillMaxWidth())
                OutlinedTextField(value=newHomePilotPasswordConfirmation,onValueChange={newHomePilotPasswordConfirmation=it},label={Text("Passwort wiederholen")},singleLine=true,visualTransformation=if(showNewUserPasswordConfirmation) androidx.compose.ui.text.input.VisualTransformation.None else androidx.compose.ui.text.input.PasswordVisualTransformation(),trailingIcon={IconButton(onClick={showNewUserPasswordConfirmation=!showNewUserPasswordConfirmation}) { Icon(if(showNewUserPasswordConfirmation) Icons.Default.VisibilityOff else Icons.Default.Visibility,contentDescription=if(showNewUserPasswordConfirmation) "Passwort verbergen" else "Passwort anzeigen") }},modifier=Modifier.fillMaxWidth())
                if(newHomePilotPasswordConfirmation.isNotEmpty() && newHomePilotPassword!=newHomePilotPasswordConfirmation) Text("Die Passwörter stimmen nicht überein.",color=Color(0xFFD32F2F),fontSize=12.sp)
                Text("Rolle")
                Row { TextButton(onClick={newHomePilotRole=HomePilotAccount.USER}) { Text(if(newHomePilotRole==HomePilotAccount.USER) "✓ Benutzer" else "Benutzer") }; TextButton(onClick={newHomePilotRole=HomePilotAccount.ADMIN}) { Text(if(newHomePilotRole==HomePilotAccount.ADMIN) "✓ Admin" else "Admin") } }
            }},
        confirmButton={TextButton(onClick={onAddHomePilotAccount(newHomePilotUsername,newHomePilotDisplayName,newHomePilotPassword,newHomePilotRole);showNewHomePilotUser=false},enabled=newHomePilotUsername.isNotBlank() && newHomePilotPassword.length>=8 && newHomePilotPasswordConfirmation.isNotBlank() && newHomePilotPassword==newHomePilotPasswordConfirmation) { Text("Anlegen") }},
        dismissButton={TextButton(onClick={showNewHomePilotUser=false}) { Text("Abbrechen") }})
    setupQrBitmap?.let { bitmap ->
        HomePilotDialog(
            onDismissRequest = { setupQrBitmap = null },
            title = { Text("Anderes Smartphone einrichten") },
            text = {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    androidx.compose.foundation.Image(bitmap = bitmap.asImageBitmap(), contentDescription = "HomePilot-Einrichtungs-QR-Code", modifier = Modifier.size(280.dp))
                    Text("Auf dem neuen Smartphone HomePilot öffnen und auf dem Anmeldebildschirm „QR-Code scannen“ wählen. Nur eigenen Geräten zeigen – der Code enthält die Konten (Passwörter nur verschlüsselt als Hash).", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            confirmButton = { TextButton(onClick = { setupQrBitmap = null }) { Text("Fertig") } }
        )
    }
    deleteHomePilotUser?.let { account -> HomePilotDialog(onDismissRequest={deleteHomePilotUser=null},title={Text("Benutzer wirklich löschen?")},text={Text("Das Konto „${account.username}“ wird dauerhaft aus HomePilot entfernt. Der ioBroker-Zugang bleibt unverändert.")},confirmButton={TextButton(onClick={onDeleteHomePilotAccount(account.username);deleteHomePilotUser=null}) { Text("Löschen") }},dismissButton={TextButton(onClick={deleteHomePilotUser=null}) { Text("Abbrechen") }}) }
    resetHomePilotUser?.let { account -> HomePilotDialog(onDismissRequest={resetHomePilotUser=null},title={Text("Passwort zurücksetzen")},text={Column { Text("Neues Passwort für ${account.username}"); OutlinedTextField(value=resetHomePilotPasswordValue,onValueChange={resetHomePilotPasswordValue=it},label={Text("Neues Passwort (min. 8 Zeichen)")},visualTransformation=if(showResetPassword) androidx.compose.ui.text.input.VisualTransformation.None else androidx.compose.ui.text.input.PasswordVisualTransformation(),trailingIcon={IconButton(onClick={showResetPassword=!showResetPassword}) { Icon(if(showResetPassword) Icons.Default.VisibilityOff else Icons.Default.Visibility,contentDescription=if(showResetPassword) "Passwort verbergen" else "Passwort anzeigen") }}) }},confirmButton={TextButton(onClick={onResetHomePilotPassword(account.username,resetHomePilotPasswordValue);resetHomePilotUser=null}) { Text("Speichern") }},dismissButton={TextButton(onClick={resetHomePilotUser=null}) { Text("Abbrechen") }}) }
}

private fun openBatterySettings(context: Context) {
    val appInfo = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + context.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    val batteryList = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try { context.startActivity(appInfo) } catch (_: Exception) {
        try { context.startActivity(batteryList) } catch (_: Exception) { }
    }
}


@Composable
private fun RoidmiActionButton(label: String, icon: ImageVector, enabled: Boolean, modifier: Modifier = Modifier, primary: Boolean = false, maxLines: Int = 1, onClick: () -> Unit) {
    val bg = if (primary) Blue else MaterialTheme.colorScheme.surfaceVariant
    val fg = if (primary) Color.White else Blue
    Row(modifier.heightIn(min = if (maxLines > 1) 48.dp else 39.dp).clip(RoundedCornerShape(11.dp)).background(bg.copy(alpha = if (enabled) 1f else 0.45f)).clickable(enabled = enabled, onClick = onClick).padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
        Icon(icon, null, tint = fg.copy(alpha = if (enabled) 1f else 0.55f), modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(4.dp))
        Text(label, color = fg.copy(alpha = if (enabled) 1f else 0.55f), fontSize = 11.sp, lineHeight = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = maxLines, textAlign = TextAlign.Center, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun RoidmiModeChoice(label: String, selected: Boolean, enabled: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val bg = if (selected) Blue else MaterialTheme.colorScheme.surfaceVariant
    val fg = if (selected) Color.White else Blue
    Box(modifier.heightIn(min = 36.dp).clip(RoundedCornerShape(10.dp)).background(bg.copy(alpha = if (enabled) 1f else 0.45f)).clickable(enabled = enabled, onClick = onClick).padding(horizontal = 4.dp, vertical = 6.dp), contentAlignment = Alignment.Center) {
        Text(label, color = fg.copy(alpha = if (enabled) 1f else 0.55f), fontSize = 10.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
private fun RoidmiLevelChoice(label: String, selected: Boolean, enabled: Boolean, icon: ImageVector, modifier: Modifier = Modifier, accent: Color = Blue, maxLines: Int = 1, onClick: () -> Unit) {
    val bg = if (selected) accent else MaterialTheme.colorScheme.surfaceVariant
    val fg = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant
    Column(modifier.heightIn(min = 43.dp).clip(RoundedCornerShape(9.dp)).background(bg.copy(alpha = if (enabled) 1f else 0.45f)).clickable(enabled = enabled, onClick = onClick).padding(horizontal = 2.dp, vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Icon(icon, null, tint = fg.copy(alpha = if (enabled) 1f else 0.55f), modifier = Modifier.size(15.dp))
        Text(label, color = fg.copy(alpha = if (enabled) 1f else 0.55f), fontSize = 10.sp, lineHeight = 11.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium, maxLines = maxLines, textAlign = TextAlign.Center, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun ScheduleChoice(label: String, value: String, options: List<Pair<String, String>>, onSelected: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val selected = options.firstOrNull { it.first == value }?.second ?: "Bitte auswählen"
    Column {
        Text(label, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Box {
            OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth()) {
                Text(selected, modifier = Modifier.weight(1f), textAlign = TextAlign.Start)
                Icon(Icons.Default.ArrowDropDown, contentDescription = null)
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                options.forEach { (key, title) -> DropdownMenuItem(text = { Text(title) }, onClick = { onSelected(key); expanded = false }) }
            }
        }
    }
}

@Composable
private fun ScheduleRoomPicker(raw: String?, selected: Set<Int>, onChange: (Set<Int>) -> Unit) {
    val rooms = remember(raw) {
        runCatching {
            val array = JSONArray(raw ?: "[]")
            (0 until array.length()).mapNotNull { index ->
                val item = array.optJSONObject(index) ?: return@mapNotNull null
                val id = item.optInt("segmentId", -1)
                if (id < 0) null else id to item.optString("name", "Bereich $id")
            }
        }.getOrDefault(emptyList())
    }
    (listOf(0 to "Alle Bereiche") + rooms).forEach { (id, name) ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = if (id == 0) selected == setOf(0) else id in selected, onCheckedChange = { checked ->
                onChange(when { id == 0 && checked -> setOf(0); id == 0 -> emptySet(); checked -> (selected - 0) + id; else -> selected - id })
            })
            Text(name, fontSize = 13.sp)
        }
    }
}

/** Angaben mit „·“ dazwischen; bricht eine Angabe in die nächste Zeile um, entfällt der Trenner davor. */
@Composable
private fun SeparatedFlow(parts: List<String>, color: Color) {
    androidx.compose.ui.layout.Layout(
        content = {
            parts.forEachIndexed { i, part ->
                if (i > 0) Text("\u00A0·\u00A0", color = color, fontSize = 12.sp, maxLines = 1)
                Text(part, color = color, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        },
        modifier = Modifier.fillMaxWidth()
    ) { measurables, constraints ->
        // Reihenfolge: Angabe, Trenner, Angabe, Trenner, Angabe …
        val items = measurables.map { it.measure(constraints.copy(minWidth = 0, minHeight = 0)) }
        val width = constraints.maxWidth
        val lineHeight = items.maxOfOrNull { it.height } ?: 0
        val placed = mutableListOf<Triple<androidx.compose.ui.layout.Placeable, Int, Int>>()
        var x = 0
        var y = 0
        for (i in items.indices step 2) {
            val separator = items.getOrNull(i - 1)
            if (separator != null) {
                if (x + separator.width + items[i].width <= width) { placed.add(Triple(separator, x, y)); x += separator.width }
                else { x = 0; y += lineHeight }
            }
            placed.add(Triple(items[i], x, y))
            x += items[i].width
        }
        layout(width, y + lineHeight) { placed.forEach { (item, left, top) -> item.placeRelative(left, top) } }
    }
}

// ---------------------------------------------------------------------------
// BambuLab-Drucker (Adapter bambulab-connect.0) – reine Statusanzeige, keine Steuerung.
// ---------------------------------------------------------------------------

private const val BAMBU_ADAPTER = "bambulab-connect.0"

private data class BambuPrinterUi(
    val id: String,
    val name: String,
    val online: Boolean? = null,
    val gcodeState: String? = null,
    val percent: Double? = null,
    val remaining: String? = null,
    val finishTime: String? = null,
    val jobName: String? = null,
    val layer: Double? = null,
    val totalLayers: Double? = null,
    val nozzle: Double? = null,
    val bed: Double? = null,
    val chamber: Double? = null,
    val hmsErrors: List<String> = emptyList(),
    val currentJob: BambuJobInfo? = null
)

/** Vorschaubild und Modelldaten eines Drucks (vom Adapter BambuLab Connect, falls vorhanden). */
private data class BambuJobInfo(
    val key: String?,
    val previewFile: String?,
    val designId: String?,
    val title: String?,
    val designer: String?,
    val makerWorld: Boolean
)

private fun parseBambuJobInfo(entry: JSONObject): BambuJobInfo {
    fun text(name: String): String? = entry.optString(name).trim().takeIf { it.isNotBlank() && it != "null" }
    return BambuJobInfo(
        key = text("key"),
        previewFile = text("previewFile"),
        designId = text("designId")?.takeIf { it != "0" },
        title = text("title")?.let { decodeEntities(it) },
        designer = text("designer")?.let { decodeEntities(it) },
        makerWorld = entry.optBoolean("makerWorld", false)
    )
}

/** MakerWorld: mit Modellnummer direkter Link, sonst bei MakerWorld-Dateien eine Suche nach dem Titel. */
private fun bambuMakerWorldLink(info: BambuJobInfo?, fallbackName: String?): Pair<String, String>? {
    if (info == null) return null
    info.designId?.let { return "Auf MakerWorld öffnen" to "https://makerworld.com/models/$it" }
    val title = (info.title ?: fallbackName)?.takeIf { info.makerWorld && it.isNotBlank() } ?: return null
    return "Auf MakerWorld suchen" to "https://makerworld.com/de/search/models?keyword=" + java.net.URLEncoder.encode(title, "UTF-8").replace("+", "%20")
}

private data class BambuHistoryEntry(
    val printerName: String,
    val name: String,
    val result: String,
    val startedAt: java.time.Instant?,
    val endedAt: java.time.Instant?,
    val durationMinutes: Int?,
    val percent: Int?,
    val info: BambuJobInfo
)

private fun bambuActive(state: String?): Boolean = state in setOf("PREPARE", "SLICING", "RUNNING", "PAUSE")

/**
 * Echte Störung nur, wenn der Drucker wegen einer HMS-Meldung angehalten hat.
 * Druckt er trotz HMS-Einträgen weiter (z. B. Kamerahinweise), wird nichts angezeigt.
 */
private fun bambuHasFault(printer: BambuPrinterUi): Boolean =
    printer.online != false && printer.hmsErrors.isNotEmpty() && printer.gcodeState == "PAUSE"

private fun bambuStateLabel(printer: BambuPrinterUi): String = when {
    printer.online == false -> "Offline"
    bambuHasFault(printer) -> "Störung"
    else -> when (printer.gcodeState) {
        "IDLE" -> "Bereit"
        "PREPARE" -> "Vorbereitung"
        "SLICING" -> "Wird vorbereitet"
        "RUNNING" -> "Druckt"
        "PAUSE" -> "Pausiert"
        "FINISH" -> "Fertig"
        "FAILED" -> "Abgebrochen / Fehler"
        null -> "Status wird geladen"
        else -> printer.gcodeState
    }
}

@Composable
private fun bambuStateColor(printer: BambuPrinterUi, text: Color): Color = when {
    printer.online == false -> MaterialTheme.colorScheme.onSurfaceVariant
    bambuHasFault(printer) || printer.gcodeState == "FAILED" -> Color(0xFFD62828)
    printer.online == true -> Green
    else -> text
}

/** Fließender Farbverlauf über den Druckfortschritt: Grau → Orange → Gelb → Grün, ohne feste Stufen. */
private val BambuProgressPalette = listOf(Color(0xFF9AA3AD), Color(0xFFF77F00), Color(0xFFF2C230), Color(0xFF2E9B57))

private fun bambuProgressColor(t: Float): Color {
    val clamped = t.coerceIn(0f, 1f) * (BambuProgressPalette.size - 1)
    val index = clamped.toInt().coerceAtMost(BambuProgressPalette.size - 2)
    return androidx.compose.ui.graphics.lerp(BambuProgressPalette[index], BambuProgressPalette[index + 1], clamped - index)
}

private fun parseBambuHmsErrors(raw: String?): List<String> = runCatching {
    val array = JSONArray(raw ?: return emptyList())
    (0 until array.length()).mapNotNull { index ->
        val entry = array.optJSONObject(index) ?: return@mapNotNull null
        val description = entry.optString("description").trim()
        // Seit 1.66.1 nur noch verständliche Beschreibungen; reine Codes ohne Text zeigt HomePilot nicht an (Nutzer 29.12.2026).
        description.takeIf { it.isNotBlank() && !description.startsWith("No description") }
    }
}.getOrDefault(emptyList())

private fun parseBambuHistory(printerName: String, raw: String?): List<BambuHistoryEntry> = runCatching {
    val array = JSONArray(raw ?: return emptyList())
    fun instant(value: String): java.time.Instant? = value.takeIf { it.isNotBlank() && it != "null" }?.let { runCatching { java.time.Instant.parse(it) }.getOrNull() }
    (0 until array.length()).mapNotNull { index ->
        val entry = array.optJSONObject(index) ?: return@mapNotNull null
        BambuHistoryEntry(
            printerName = printerName,
            name = entry.optString("name").takeIf { it.isNotBlank() && it != "null" }?.let { decodeEntities(it) } ?: "Unbekannter Druck",
            result = entry.optString("result"),
            startedAt = instant(entry.optString("startedAt")),
            endedAt = instant(entry.optString("endedAt")),
            durationMinutes = if (entry.isNull("durationMinutes")) null else entry.optInt("durationMinutes"),
            percent = if (entry.isNull("percent")) null else entry.optInt("percent"),
            info = parseBambuJobInfo(entry)
        )
    }
}.getOrDefault(emptyList())

private fun bambuDuration(minutes: Int?): String? = minutes?.takeIf { it >= 0 }?.let { if (it >= 60) "${it / 60} h ${it % 60} min" else "$it min" }

private fun bambuLocalTime(instant: java.time.Instant?, pattern: String): String? = instant?.let {
    java.time.format.DateTimeFormatter.ofPattern(pattern, java.util.Locale.GERMANY).format(it.atZone(java.time.ZoneId.systemDefault()))
}

/** Lädt die Liste der Drucker (Geräteobjekte des Adapters) und danach deren Statuswerte aus ioBroker. */
private fun loadBambuPrinters(client: IoBrokerClient, serverUrl: String, printers: androidx.compose.runtime.snapshots.SnapshotStateMap<String, BambuPrinterUi>, onListed: (String?) -> Unit) {
    client.listDevices(BAMBU_ADAPTER) { devices, error ->
        if (error == null) {
            devices.forEach { (id, name) -> if (printers[id] == null) printers[id] = BambuPrinterUi(id, name) }
            printers.keys.toList().filter { key -> devices.none { it.first == key } }.forEach { printers.remove(it) }
        }
        printers.keys.toList().forEach { id -> refreshBambuPrinter(client, serverUrl, id, printers) }
        onListed(error)
    }
}

private fun refreshBambuPrinter(client: IoBrokerClient, serverUrl: String, id: String, printers: androidx.compose.runtime.snapshots.SnapshotStateMap<String, BambuPrinterUi>) {
    fun update(change: (BambuPrinterUi) -> BambuPrinterUi) { printers[id]?.let { printers[id] = change(it) } }
    client.getState(serverUrl, "$id.info.connection") { value, _ -> if (value != null) update { it.copy(online = value) } }
    client.getTextState(serverUrl, "$id.status.gcode_state") { value -> update { it.copy(gcodeState = value?.uppercase()) } }
    client.getNumericState(serverUrl, "$id.print.mc_percent") { value -> update { it.copy(percent = value) } }
    client.getTextState(serverUrl, "$id.print.mc_remaining_time") { value -> update { it.copy(remaining = value) } }
    client.getTextState(serverUrl, "$id.print.finishTime") { value -> update { it.copy(finishTime = value) } }
    client.getTextState(serverUrl, "$id.print.subtask_name") { value -> update { it.copy(jobName = value?.let { name -> decodeEntities(name) }) } }
    client.getNumericState(serverUrl, "$id.print.layer_num") { value -> update { it.copy(layer = value) } }
    client.getNumericState(serverUrl, "$id.print.total_layer_num") { value -> update { it.copy(totalLayers = value) } }
    client.getNumericState(serverUrl, "$id.temperature.nozzle_temper") { value -> update { it.copy(nozzle = value) } }
    client.getNumericState(serverUrl, "$id.temperature.bed_temper") { value -> update { it.copy(bed = value) } }
    client.getNumericState(serverUrl, "$id.temperature.chamber_temper") { value -> update { it.copy(chamber = value) } }
    client.getTextState(serverUrl, "$id.hms.hmsErrorCode") { value -> update { it.copy(hmsErrors = parseBambuHmsErrors(value)) } }
    client.getTextState(serverUrl, "$id.history.current") { value ->
        val info = value?.let { raw -> runCatching { parseBambuJobInfo(JSONObject(raw)) }.getOrNull() }
        update { it.copy(currentJob = info) }
    }
}

/** Speicherort der Vorschaubilder im Adapter (Meta-Objekt mit Dateien `<Drucker>/<Auftrag>.png`). */
private const val BAMBU_PREVIEW_META = "$BAMBU_ADAPTER.previews"

/** Vorschaubild aus dem ioBroker-Dateispeicher; jedes Bild wird nur einmal pro Seitenaufruf geladen. */
@Composable
private fun BambuPreviewImage(client: IoBrokerClient, file: String?, cache: androidx.compose.runtime.snapshots.SnapshotStateMap<String, androidx.compose.ui.graphics.ImageBitmap?>, size: androidx.compose.ui.unit.Dp) {
    val shape = RoundedCornerShape(10.dp)
    val background = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.10f)
    LaunchedEffect(file) {
        if (file != null && !cache.containsKey(file)) {
            cache[file] = null
            client.readFile(BAMBU_PREVIEW_META, file) { bytes ->
                val bitmap = bytes?.let { runCatching { android.graphics.BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() }.getOrNull() }
                if (bitmap != null) cache[file] = bitmap else cache.remove(file)
            }
        }
    }
    val bitmap = file?.let { cache[it] }
    var enlarged by remember { mutableStateOf(false) }
    Box(
        Modifier.size(size).clip(shape).background(background).then(if (bitmap != null) Modifier.clickable { enlarged = true } else Modifier),
        contentAlignment = Alignment.Center
    ) {
        if (bitmap != null) androidx.compose.foundation.Image(bitmap, contentDescription = "Vorschaubild, antippen zum Vergrößern", modifier = Modifier.fillMaxSize())
        else Icon(Icons.Default.Print, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f), modifier = Modifier.size(size / 2))
    }
    if (enlarged && bitmap != null) BambuPreviewZoomDialog(bitmap) { enlarged = false }
}

/** Vorschaubild bildschirmfüllend: mit zwei Fingern zoomen und verschieben, Doppeltippen setzt zurück. */
@Composable
private fun BambuPreviewZoomDialog(bitmap: androidx.compose.ui.graphics.ImageBitmap, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        var scale by remember { mutableFloatStateOf(1f) }
        var offset by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.92f)).systemBarsPadding()) {
            Box(
                Modifier.fillMaxSize()
                    .pointerInput(Unit) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            scale = (scale * zoom).coerceIn(1f, 6f)
                            // Verschieben nur im vergrößerten Zustand, höchstens bis zum Bildrand.
                            val maxX = (scale - 1f) * size.width / 2f
                            val maxY = (scale - 1f) * size.height / 2f
                            offset = if (scale == 1f) androidx.compose.ui.geometry.Offset.Zero
                            else androidx.compose.ui.geometry.Offset((offset.x + pan.x).coerceIn(-maxX, maxX), (offset.y + pan.y).coerceIn(-maxY, maxY))
                        }
                    }
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onDoubleTap = { scale = 1f; offset = androidx.compose.ui.geometry.Offset.Zero },
                            onTap = { if (scale == 1f) onDismiss() }
                        )
                    },
                contentAlignment = Alignment.Center
            ) {
                androidx.compose.foundation.Image(
                    bitmap, contentDescription = "Vorschaubild vergrößert",
                    contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                    modifier = Modifier.fillMaxSize().padding(16.dp).graphicsLayer { scaleX = scale; scaleY = scale; translationX = offset.x; translationY = offset.y }
                )
            }
            IconButton(onClick = onDismiss, modifier = Modifier.align(Alignment.TopEnd).padding(8.dp)) {
                Icon(Icons.Default.Close, contentDescription = "Schließen", tint = Color.White)
            }
        }
    }
}

@Composable
private fun BambuMakerWorldButton(link: Pair<String, String>?) {
    val context = LocalContext.current
    if (link == null) return
    Text(
        link.first,
        color = Blue,
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable {
            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(link.second)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        }.padding(vertical = 4.dp)
    )
}

@Composable
private fun BambuProgressBar(fraction: Float, paused: Boolean, track: Color) {
    val f = fraction.coerceIn(0f, 1f)
    Box(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)).background(track)) {
        if (f > 0f) {
            // Der gefüllte Teil zeigt den Verlauf von 0 % bis zum aktuellen Stand; die Endfarbe wandert mit dem Fortschritt.
            val stops = (0..8).map { step -> val t = step / 8f; t to bambuProgressColor(t * f) }.toTypedArray()
            Box(Modifier.fillMaxWidth(f).fillMaxHeight().clip(RoundedCornerShape(4.dp)).background(androidx.compose.ui.graphics.Brush.horizontalGradient(*stops)).graphicsLayer { alpha = if (paused) 0.45f else 1f })
        }
    }
}

@Composable
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
private fun BambuScreen(serverUrl: String, connected: Boolean, client: IoBrokerClient, panel: Color, text: Color, showDiagnostics: Boolean, homeSignal: Int = 0) {
    val printers = remember { mutableStateMapOf<String, BambuPrinterUi>() }
    val histories = remember { mutableStateMapOf<String, List<BambuHistoryEntry>>() }
    val historyMissing = remember { mutableStateMapOf<String, Boolean>() }
    var listError by remember { mutableStateOf<String?>(null) }
    var listed by remember { mutableStateOf(false) }
    val previewCache = remember { mutableStateMapOf<String, androidx.compose.ui.graphics.ImageBitmap?>() }
    // Seit 1.64.0: Antippen einer Druckerkarte öffnet die Detailseite.
    var detailId by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    var handledHomeSignal by androidx.compose.runtime.saveable.rememberSaveable { mutableIntStateOf(homeSignal) }
    if (homeSignal != handledHomeSignal) { handledHomeSignal = homeSignal; detailId = null }
    var cameraAccess by remember { mutableStateOf<Map<String, BambuCameraAccess>?>(null) }
    var cameraAccessError by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(detailId, connected) {
        if (detailId != null && connected && cameraAccess == null) {
            client.sendTo(BAMBU_ADAPTER, "getCameraAccess", JSONObject()) { reply ->
                val list = reply?.optJSONArray("printers")
                if (list == null) cameraAccessError = "Für die Kamera wird BambuLab Connect mit Kamerazugang benötigt (Adapter aktualisieren)."
                else cameraAccess = (0 until list.length()).mapNotNull { i -> list.optJSONObject(i) }.associate { o ->
                    "$BAMBU_ADAPTER.${o.optString("id")}" to BambuCameraAccess(o.optString("host"), o.optString("accessCode"), o.optString("cameraType"))
                }
            }
        }
    }
    detailId?.let { openId ->
        val printer = printers[openId]
        if (printer != null) {
            BackHandler { detailId = null }
            BambuDetailScreen(printer, serverUrl, connected, client, panel, text, previewCache,
                cameraAccess?.get(openId)?.takeIf { it.host.isNotBlank() && it.accessCode.isNotBlank() },
                if (cameraAccess != null && cameraAccess?.get(openId) == null) "Kein Kamerazugang für diesen Drucker im Adapter." else cameraAccessError) { detailId = null }
            // Die Liste lädt weiter im Hintergrund, damit Status und Fortschritt aktuell bleiben.
            LaunchedEffect(serverUrl, connected) {
                while (connected) { refreshBambuPrinter(client, serverUrl, openId, printers); delay(10_000) }
            }
            return
        }
    }
    LaunchedEffect(serverUrl, connected) {
        if (connected) {
            var round = 0
            while (true) {
                // Verlauf nur beim Öffnen und danach jede Minute neu lesen.
                val loadHistory = round % 6 == 0
                loadBambuPrinters(client, serverUrl, printers) { error ->
                    listError = error; listed = true
                    histories.keys.toList().filter { it !in printers }.forEach { histories.remove(it); historyMissing.remove(it) }
                    if (loadHistory) printers.values.toList().forEach { printer ->
                        client.getTextState(serverUrl, "${printer.id}.history.jobs") { raw ->
                            historyMissing[printer.id] = raw == null
                            histories[printer.id] = parseBambuHistory(printer.name, raw)
                        }
                    }
                }
                round++
                delay(10_000)
            }
        }
    }
    val sortedPrinters = printers.values.sortedBy { it.name.lowercase() }
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("3D-Drucker", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = text)
        if (!connected) Text("Bitte zuerst die ioBroker-Verbindung herstellen.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        else if (sortedPrinters.isEmpty()) Text(if (!listed) "Drucker werden geladen …" else "Keine Drucker im Adapter BambuLab Connect gefunden.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (showDiagnostics) listError?.let { DiagnosticText(it) }
        val muted = MaterialTheme.colorScheme.onSurfaceVariant
        val printerById = sortedPrinters.associateBy { it.id }
        ReorderableCards("bambuPrinterOrder", sortedPrinters.map { it.id }) { cardId ->
            val printer = printerById[cardId] ?: return@ReorderableCards
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Blue.copy(alpha = if (panel == Color.White) 0.14f else 0.24f)).clickable { detailId = printer.id }.padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(printer.name, color = text, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(8.dp))
                    Text(bambuStateLabel(printer), color = bambuStateColor(printer, text), fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1)
                }
                val percent = printer.percent
                // Offline: letzter Auftragsstand ist veraltet und wird nicht angezeigt.
                if (printer.online != false && bambuActive(printer.gcodeState)) {
                    val job = printer.currentJob
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        if (job?.previewFile != null) {
                            BambuPreviewImage(client, job.previewFile, previewCache, 56.dp)
                            Spacer(Modifier.width(10.dp))
                        }
                        Column(Modifier.weight(1f)) {
                            (job?.title ?: printer.jobName)?.let { Text(it, color = text, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                            job?.designer?.let { Text("von $it", color = muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                            BambuMakerWorldButton(bambuMakerWorldLink(job, printer.jobName))
                        }
                    }
                    if (percent != null) BambuProgressBar((percent / 100.0).toFloat(), printer.gcodeState == "PAUSE", muted.copy(alpha = 0.18f))
                    val finish = printer.finishTime?.let { runCatching { java.time.Instant.parse(it) }.getOrNull() }
                    val parts = listOfNotNull(
                        percent?.let { "${it.toInt()} %" },
                        printer.remaining?.takeIf { it != "00:00" }?.let { "Noch $it h" },
                        finish?.let { listOfNotNull("Fertig", bambuFinishDay(it), bambuLocalTime(it, "HH:mm")).joinToString(" ") },
                        if (printer.layer != null && printer.totalLayers != null && printer.totalLayers > 0) "Schicht ${printer.layer.toInt()}/${printer.totalLayers.toInt()}" else null
                    )
                    // Seit 1.41.0: Reicht der Platz nicht, rutschen die hinteren Angaben in die nächste Zeile,
                    // statt abgeschnitten zu werden. Seit 1.47.0 überall mit „·“ getrennt.
                    // Seit 1.61.0 steht der Trenner nur zwischen zwei Angaben derselben Zeile.
                    SeparatedFlow(parts, muted)
                }
                if (printer.online == true) {
                    val temps = listOfNotNull(
                        printer.nozzle?.let { "Düse ${it.toInt()} °C" },
                        printer.bed?.let { "Bett ${it.toInt()} °C" },
                        printer.chamber?.takeIf { it > 0 }?.let { "Kammer ${it.toInt()} °C" }
                    )
                    if (temps.isNotEmpty()) Text(temps.joinToString(" · "), color = muted, fontSize = 12.sp, maxLines = 1)
                }
                if (printer.online != false && (bambuHasFault(printer) || printer.gcodeState == "FAILED")) printer.hmsErrors.forEach { Text("⚠ $it", color = Color(0xFFD62828), fontSize = 12.sp) }
            }
        }
        if (connected && sortedPrinters.isNotEmpty()) {
            val entries = histories.values.flatten().sortedByDescending { it.endedAt ?: java.time.Instant.EPOCH }
            // Verlauf auf etwa die halbe Bildschirmhöhe begrenzt, ältere Drucke darin scrollen.
            val historyMaxHeight = (LocalConfiguration.current.screenHeightDp * 0.55f).dp
            CardBlock(panel, text, "Druckverlauf", "", Icons.Default.History) {
                val missing = sortedPrinters.filter { historyMissing[it.id] == true }
                if (missing.isNotEmpty()) Text("Kein Verlauf vom Adapter für: ${missing.joinToString { it.name }}. Dafür wird BambuLab Connect mit Druckverlauf benötigt.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
                if (entries.isEmpty() && missing.size < sortedPrinters.size) Text("Noch keine Drucke aufgezeichnet.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                if (entries.isNotEmpty()) Column(Modifier.fillMaxWidth().heightIn(max = historyMaxHeight).verticalScroll(rememberScrollState())) {
                entries.forEach { entry ->
                    val ok = entry.result == "finished"
                    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                        BambuPreviewImage(client, entry.info.previewFile, previewCache, 52.dp)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(if (ok) Icons.Default.CheckCircle else Icons.Default.Cancel, null, tint = if (ok) Green else Color(0xFFD62828), modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(5.dp))
                                Text(entry.info.title ?: entry.name, color = text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                            val info = listOfNotNull(
                                entry.printerName,
                                bambuLocalTime(entry.endedAt, "dd.MM.yyyy HH:mm"),
                                bambuDuration(entry.durationMinutes),
                                if (!ok) (entry.percent?.let { "abgebrochen bei $it %" } ?: "abgebrochen / Fehler") else null
                            )
                            Text(info.joinToString(" · "), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp)
                            BambuMakerWorldButton(bambuMakerWorldLink(entry.info, entry.name))
                        }
                    }
                }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Drucker-Detailseite (seit 1.64.0): Auftrag, Temperaturen, AMS, Steuerung und Live-Kamera.
// Gelesen werden nur ioBroker-Zustände des Adapters; Befehle gehen über <Drucker>.control.*.
// Druckerbilder liegen im ioBroker-Dateispeicher (0_userdata.0/homepilot/printers), damit sie
// auf allen Handys gleich sind und einen Handywechsel überstehen.
// ---------------------------------------------------------------------------------------------

private const val BAMBU_PICTURE_META = "0_userdata.0"
private fun bambuPicturePath(printerId: String) = "homepilot/printers/${printerId.substringAfterLast('.')}.jpg"

private data class BambuTray(
    val label: String, val color: Color?, val type: String?, val remain: Int?, val active: Boolean,
    /** Filamentdaten für die Infoansicht (seit 1.65.0): Anzeigename → Wert. */
    val details: List<Pair<String, String>> = emptyList(),
    val brand: String? = null, val colorHex: String? = null,
    /** Bambu-Filament-ID (tray_info_idx, z. B. GFA00) für den Original-Farbnamen. */
    val filamentId: String? = null,
    /** Name der Einheit („AMS 1“, „AMS HT“, „Externe Spule“) für Kachel und Infoansicht (seit 1.66.4). */
    val unitName: String = ""
)

/** Deutscher Farbname zum Spulen-Farbwert für Filamente ohne Eintrag in der Bambu-Farbliste (nächstliegende Grundfarbe). */
private fun bambuColorName(color: Color?): String? {
    color ?: return null
    val names = listOf(
        "Schwarz" to 0x161616, "Weiß" to 0xF2F2F2, "Grau" to 0x8E9089, "Silber" to 0xC0C0C0, "Rot" to 0xC12E1F,
        "Orange" to 0xFF6A13, "Gelb" to 0xF4D300, "Grün" to 0x00AE42, "Dunkelgrün" to 0x1F5F2E, "Blau" to 0x0A2CA5,
        "Hellblau" to 0x56B7E6, "Lila" to 0x5E43B7, "Pink" to 0xF55A74, "Braun" to 0x6F4E37, "Beige" to 0xE8DBB7,
        "Türkis" to 0x00B1B7, "Gold" to 0xE4BD68
    )
    val r = color.red * 255; val g = color.green * 255; val b = color.blue * 255
    return names.minByOrNull { (_, rgb) ->
        val dr = r - (rgb shr 16 and 0xFF); val dg = g - (rgb shr 8 and 0xFF); val db = b - (rgb and 0xFF)
        dr * dr * 0.30 + dg * dg * 0.59 + db * db * 0.11
    }?.first
}

/** Filamentdaten einer Spule aus den Adapter-Zuständen (tray_sub_brands, Temperaturen, Gewicht …). */
private fun bambuTrayDetails(client: IoBrokerClient, t: String): List<Pair<String, String>> {
    fun v(key: String) = client.cachedText(t + key)?.trim()?.takeIf { it.isNotBlank() && it != "0" && it != "null" }
    val nozzle = listOfNotNull(v("nozzle_temp_min"), v("nozzle_temp_max")).distinct().joinToString("–")
    val remain = bambuRemainPercent(client.cachedText(t + "tray_uuid"), client.cachedNumber(t + "remain")?.toInt())
    return listOfNotNull(
        nozzle.takeIf { it.isNotBlank() }?.let { "Düsentemperatur" to "$it °C" },
        v("bed_temp")?.let { "Betttemperatur" to "$it °C" },
        remain?.let { "Restmenge" to "$it %" },
        v("remain_g")?.takeIf { remain != null }?.let { "Aktuelles Gewicht (geschätzt)" to "$it g" },
        v("tray_weight")?.let { "Volles Spulengewicht" to "$it g" },
        v("tray_diameter")?.let { "Durchmesser" to "$it mm" },
        v("drying_temp")?.let { "Trocknungstemperatur" to "$it °C" },
        v("drying_time")?.let { "Trocknungsdauer" to "$it h" },
        v("k")?.let { "Druckfaktor K" to it }
    )
}

private data class BambuAmsUnit(val name: String, val humidity: String?, val trays: List<BambuTray>)

private fun bambuTrayColor(raw: String?): Color? {
    val hex = raw?.trim()?.removePrefix("#")?.takeIf { it.length >= 6 } ?: return null
    val rgb = hex.substring(0, 6).toLongOrNull(16) ?: return null
    val alpha = if (hex.length >= 8) hex.substring(6, 8).toLongOrNull(16) ?: 0xFF else 0xFF
    if (alpha == 0L) return null
    return Color((0xFF000000 or rgb).toInt())
}

/** Druckkopf der H2-Drucker aus device.extruder.info.<n> (seit 1.66.3). */
private data class BambuExtruder(val index: Int, val slot: Int?, val temp: Int?, val target: Int?)

/**
 * H2-Drucker melden je Druckkopf in device.extruder.info.<n>: snow = benutzter Platz (obere 8 Bit AMS-ID,
 * untere 8 Bit Platz; 0xFFFF = keiner), temp = Temperatur (untere 16 Bit Ist, obere 16 Bit Ziel). Der aktive
 * Kopf steht in den Bits 4–7 von device.extruder.state. Am H2C am 29.12.2026 bestätigt: state 2, Kopf 0
 * snow 258 (AMS 1, Platz 2), temp 16711929 (249 °C, Ziel 255 °C); Kopf 1 snow 32768 (AMS HT 128).
 * Liefert (aktiver Kopf, alle Köpfe) oder null bei Druckern ohne diese Angaben.
 */
private fun bambuExtruders(client: IoBrokerClient, printerId: String): Pair<BambuExtruder, List<BambuExtruder>>? {
    val ids = client.cachedIds("$printerId.device.")
    val regex = Regex(""".*\.extruder\.info\.(\d+)\.(snow|temp)$""")
    val byIndex = HashMap<Int, MutableMap<String, Int>>()
    ids.forEach { id ->
        val m = regex.find(id) ?: return@forEach
        val value = client.cachedNumber(id)?.toLong() ?: return@forEach
        byIndex.getOrPut(m.groupValues[1].toInt()) { HashMap() }[m.groupValues[2]] = value.toInt()
    }
    if (byIndex.isEmpty()) return null
    val heads = byIndex.toSortedMap().map { (index, v) ->
        val snow = v["snow"]?.takeIf { it in 0 until 0xFFFF }
        val temp = v["temp"]
        BambuExtruder(index, snow, temp?.and(0xFFFF), temp?.let { (it ushr 16) and 0xFFFF })
    }
    val state = ids.firstOrNull { it.endsWith(".extruder.state") }?.let { client.cachedNumber(it)?.toInt() }
    val active = heads.firstOrNull { it.index == state?.let { s -> (s shr 4) and 0xF } } ?: heads.first()
    return active to heads
}

/** snow eines Kopfs in das Schema von ams.tray_now (AMS n, Platz m → n·4+m; AMS HT → ID; extern → 254). */
private fun bambuSlotFromSnow(snow: Int?): Int? {
    snow ?: return null
    val amsId = snow shr 8
    val tray = snow and 0xFF
    return when {
        amsId == 254 || amsId == 255 -> 254
        amsId >= 128 -> amsId
        else -> amsId * 4 + tray
    }
}

/** Gerade benutzter Platz: bei H2-Druckern vom aktiven Kopf, sonst ams.tray_now (254 = extern). */
private fun bambuActiveSlot(client: IoBrokerClient, printerId: String): Int? =
    bambuExtruders(client, printerId)?.let { bambuSlotFromSnow(it.first.slot) }
        ?: client.cachedText("$printerId.ams.tray_now")?.toIntOrNull()?.takeIf { it in 0..254 }

/** AMS-Einheiten aus <Drucker>.ams.units.<n>.tray.<m>.* (vom Adapter); tray_now 254 = externe Spule. */
private fun parseBambuAms(client: IoBrokerClient, printerId: String): List<BambuAmsUnit> {
    val prefix = "$printerId.ams.units."
    val trayRegex = Regex("""^${Regex.escape(prefix)}(\d+)\.tray\.(\d+)\.tray_type$""")
    val trayNow = bambuActiveSlot(client, printerId)
    val unitIndexes = client.cachedIds(prefix).mapNotNull { it.removePrefix(prefix).substringBefore('.').toIntOrNull() }.distinct().sorted()
    // Seit 1.66.4: Slots je Einheit nummeriert (wie bei Bambu), AMS und AMS HT getrennt gezählt.
    var amsCount = 0
    var htCount = 0
    val units = unitIndexes.map { unitIndex ->
        val unitPrefix = "$prefix$unitIndex."
        val unitId = client.cachedText(unitPrefix + "id")?.toIntOrNull() ?: unitIndex
        val reportedTrays = client.cachedIds(unitPrefix + "tray.").mapNotNull { trayRegex.find(it)?.groupValues?.get(2)?.toIntOrNull() }.distinct().sorted()
        // Seit 1.66.6: Ein AMS HT hat genau einen Slot; Reste eines früher dort gemeldeten AMS werden ignoriert.
        val trayIndexes = if (unitId >= 128) reportedTrays.filter { it == 0 } else reportedTrays
        val unitName = if (unitId >= 128 || trayIndexes.size == 1) "AMS HT" + (++htCount).let { if (it > 1) " $it" else "" } else "AMS ${++amsCount}"
        val trays = trayIndexes.map { trayIndex ->
            val t = "${unitPrefix}tray.$trayIndex."
            val type = client.cachedText(t + "tray_type")?.takeIf { it.isNotBlank() }
            val global = if (unitId >= 128) unitId else unitId * 4 + trayIndex
            BambuTray((trayIndex + 1).toString(), if (type != null) bambuTrayColor(client.cachedText(t + "tray_color")) else null, type,
                bambuRemainPercent(client.cachedText(t + "tray_uuid"), client.cachedNumber(t + "remain")?.toInt()), trayNow != null && trayNow == global,
                if (type != null) bambuTrayDetails(client, t) else emptyList(),
                client.cachedText(t + "tray_sub_brands")?.takeIf { it.isNotBlank() }, client.cachedText(t + "tray_color"),
                client.cachedText(t + "tray_info_idx"), unitName)
        }
        val humidity = client.cachedText(unitPrefix + "humidity_raw")?.let { "$it %" } ?: client.cachedText(unitPrefix + "humidity")?.let { "Stufe $it" }
        BambuAmsUnit(unitName, humidity, trays)
    }
    val externalType = client.cachedText("$printerId.ams.vt_tray.tray_type")?.takeIf { it.isNotBlank() }
    val external = if (externalType == null) emptyList() else listOf(BambuAmsUnit("Externe Spule", null, listOf(
        BambuTray("1", bambuTrayColor(client.cachedText("$printerId.ams.vt_tray.tray_color")), externalType, null, trayNow == 254,
            bambuTrayDetails(client, "$printerId.ams.vt_tray."), client.cachedText("$printerId.ams.vt_tray.tray_sub_brands")?.takeIf { it.isNotBlank() },
            client.cachedText("$printerId.ams.vt_tray.tray_color"), client.cachedText("$printerId.ams.vt_tray.tray_info_idx"), "Externe Spule")
    )))
    return units.filter { it.trays.isNotEmpty() } + external
}

/** Druckphase (stg_cur) auf Deutsch (seit 1.67.3). Der Adapter liefert englischen Text, ältere Fassungen ab Phase 22 nur die Nummer. Phasenliste nach ha-bambulab. */
private val BAMBU_STAGES: Map<Int, Pair<String, String>> = mapOf(
    0 to ("Printing" to "Druckt"),
    1 to ("Auto bed leveling" to "Automatische Bettnivellierung"),
    2 to ("Heatbed preheating" to "Heizbett wird vorgeheizt"),
    3 to ("Sweeping XY mech mode" to "XY-Mechanik wird geprüft"),
    4 to ("Changing filament" to "Filament wird gewechselt"),
    5 to ("M400 pause" to "Pause (M400)"),
    6 to ("Paused due to filament runout" to "Pausiert: Filament leer"),
    7 to ("Heating hotend" to "Düse wird aufgeheizt"),
    8 to ("Calibrating extrusion" to "Extrusion wird kalibriert"),
    9 to ("Scanning bed surface" to "Bettoberfläche wird abgetastet"),
    10 to ("Inspecting first layer" to "Erste Schicht wird geprüft"),
    11 to ("Identifying build plate type" to "Druckplatte wird erkannt"),
    12 to ("Calibrating Micro Lidar" to "Micro-Lidar wird kalibriert"),
    13 to ("Homing toolhead" to "Druckkopf fährt in Grundstellung"),
    14 to ("Cleaning nozzle tip" to "Düsenspitze wird gereinigt"),
    15 to ("Checking extruder temperature" to "Extrudertemperatur wird geprüft"),
    16 to ("Printing was paused by the user" to "Vom Benutzer pausiert"),
    17 to ("Pause of front cover falling" to "Pausiert: Frontabdeckung gefallen"),
    18 to ("Calibrating the micro lidar" to "Micro-Lidar wird kalibriert"),
    19 to ("Calibrating extrusion flow" to "Fluss wird kalibriert"),
    20 to ("Paused due to nozzle temperature malfunction" to "Pausiert: Störung Düsentemperatur"),
    21 to ("Paused due to heat bed temperature malfunction" to "Pausiert: Störung Betttemperatur"),
    22 to ("Unloading filament" to "Filament wird entladen"),
    23 to ("Paused due to skipped step" to "Pausiert: Schrittverlust"),
    24 to ("Loading filament" to "Filament wird geladen"),
    25 to ("Calibrating motor noise" to "Motorgeräusch wird kalibriert"),
    26 to ("Paused due to AMS lost" to "Pausiert: AMS-Verbindung verloren"),
    27 to ("Paused due to low heat break fan speed" to "Pausiert: Hotend-Lüfter zu langsam"),
    28 to ("Paused due to chamber temperature control error" to "Pausiert: Störung Kammertemperatur"),
    29 to ("Cooling chamber" to "Kammer wird gekühlt"),
    30 to ("Paused by user G-code" to "Pausiert durch G-Code"),
    31 to ("Motor noise showoff" to "Motorgeräusch-Vorführung"),
    32 to ("Paused due to filament covering the nozzle" to "Pausiert: Filament an der Düse"),
    33 to ("Paused due to cutter error" to "Pausiert: Fehler am Filamentschneider"),
    34 to ("Paused due to first layer error" to "Pausiert: Fehler in der ersten Schicht"),
    35 to ("Paused due to nozzle clog" to "Pausiert: Düse verstopft"),
    36 to ("Checking absolute accuracy before calibration" to "Genauigkeit wird vor der Kalibrierung geprüft"),
    37 to ("Calibrating absolute accuracy" to "Genauigkeit wird kalibriert"),
    38 to ("Checking absolute accuracy after calibration" to "Genauigkeit wird nach der Kalibrierung geprüft"),
    39 to ("Calibrating nozzle offset" to "Kalibrierung des Düsenversatzes"),
    40 to ("High temperature bed leveling" to "Bettnivellierung bei hoher Temperatur"),
    41 to ("Checking quick release" to "Schnellverschluss wird geprüft"),
    42 to ("Checking door and cover" to "Tür und Abdeckung werden geprüft"),
    43 to ("Calibrating laser" to "Laser wird kalibriert"),
    44 to ("Checking platform" to "Plattform wird geprüft"),
    45 to ("Checking bird-eye camera position" to "Position der Übersichtskamera wird geprüft"),
    46 to ("Calibrating bird-eye camera" to "Übersichtskamera wird kalibriert"),
    47 to ("Bed leveling phase 1" to "Bettnivellierung Phase 1"),
    48 to ("Bed leveling phase 2" to "Bettnivellierung Phase 2"),
    49 to ("Heating chamber" to "Kammer wird aufgeheizt"),
    50 to ("Cooling heatbed" to "Heizbett kühlt ab"),
    51 to ("Printing calibration lines" to "Kalibrierlinien werden gedruckt"),
    52 to ("Checking material" to "Material wird geprüft"),
    53 to ("Calibrating live view camera" to "Livekamera wird kalibriert"),
    54 to ("Waiting for heatbed temperature" to "Warten auf Betttemperatur"),
    55 to ("Checking material position" to "Materialposition wird geprüft"),
    56 to ("Calibrating cutter module offset" to "Versatz des Schneidmoduls wird kalibriert"),
    57 to ("Measuring surface" to "Oberfläche wird vermessen"),
    58 to ("Thermal preconditioning" to "Thermische Vorbereitung"),
    59 to ("Homing blade holder" to "Messerhalter fährt in Grundstellung"),
    60 to ("Calibrating camera offset" to "Kameraversatz wird kalibriert"),
    61 to ("Calibrating blade holder position" to "Position des Messerhalters wird kalibriert"),
    62 to ("Hotend pick and place test" to "Test des Hotend-Wechsels"),
    63 to ("Waiting for chamber temperature to equalize" to "Warten auf gleichmäßige Kammertemperatur"),
    64 to ("Preparing hotend" to "Hotend wird vorbereitet"),
    65 to ("Calibrating nozzle clumping detection" to "Erkennung von Düsenverklumpung wird kalibriert"),
    66 to ("Purifying chamber air" to "Kammerluft wird gereinigt"),
    67 to ("Measuring rotary attachment" to "Drehaufsatz wird vermessen"),
    68 to ("Moving toolhead above purge chute" to "Druckkopf fährt zum Abfallschacht"),
    69 to ("Cooling nozzle" to "Düse kühlt ab"),
    70 to ("Moving toolhead to the center of the heatbed" to "Druckkopf fährt zur Bettmitte"),
    71 to ("Active arc fitting" to "Aktive Bogenanpassung"),
    72 to ("Detecting hotend type" to "Hotend-Typ wird erkannt"),
    73 to ("Detecting build plate alignment" to "Lage der Druckplatte wird erkannt"),
    74 to ("Detecting foreign objects on the heatbed surface" to "Fremdkörper auf dem Heizbett werden gesucht"),
    75 to ("Detecting foreign objects under the heatbed" to "Fremdkörper unter dem Heizbett werden gesucht"),
    76 to ("Pre-extruding before printing" to "Vorextrusion vor dem Druck"),
    77 to ("Preparing AMS" to "AMS wird vorbereitet"),
)
private val BAMBU_STAGES_BY_TEXT: Map<String, String> = BAMBU_STAGES.values.associate { it.first.lowercase() to it.second }

/** Lesbarer Schritt oder null, wenn nichts Besonderes läuft (normales Drucken, Leerlauf, Offline). */
private fun bambuStageText(raw: String?): String? {
    val v = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val german = v.toIntOrNull()?.let { BAMBU_STAGES[it]?.second } ?: BAMBU_STAGES_BY_TEXT[v.lowercase()]
    return when {
        german == null -> null
        german == "Druckt" -> null
        else -> german
    }
}

private val BambuSpeedLevels = listOf(1 to "Leise", 2 to "Standard", 3 to "Sport", 4 to "Turbo")

@Composable
private fun BambuInfoChip(label: String, value: String, icon: ImageVector, text: Color, modifier: Modifier = Modifier, sub: String? = null, iconTint: Color? = null, onClick: (() -> Unit)? = null) {
    Row(
        modifier.clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.10f))
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (iconTint != null) Box(Modifier.size(18.dp).clip(androidx.compose.foundation.shape.CircleShape).background(iconTint)
            .border(1.dp, Color.Black.copy(alpha = 0.25f), androidx.compose.foundation.shape.CircleShape))
        else Icon(icon, null, tint = Blue, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Column {
            Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(value, color = text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            sub?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp, maxLines = 2, overflow = TextOverflow.Ellipsis) }
        }
    }
}

@Composable
private fun BambuFullscreenButton(icon: ImageVector, label: String, modifier: Modifier, onClick: () -> Unit) {
    Box(modifier.padding(8.dp).size(40.dp).clip(androidx.compose.foundation.shape.CircleShape).background(Color.Black.copy(alpha = 0.45f))
        .clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = label, tint = Color.White, modifier = Modifier.size(26.dp))
    }
}

/** Livebild bildschirmfüllend: Bildschirm quer, Status- und Navigationsleiste ausgeblendet; Zurück-Geste oder Pfeil oben links schließt. */
@Composable
private fun BambuCameraFullscreen(onClose: () -> Unit, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val activity = remember(context) {
        var c: android.content.Context? = context
        while (c is android.content.ContextWrapper && c !is android.app.Activity) c = c.baseContext
        c as? android.app.Activity
    }
    DisposableEffect(activity) {
        val previous = activity?.requestedOrientation
        activity?.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        onDispose { if (previous != null) activity.requestedOrientation = previous }
    }
    Dialog(onDismissRequest = onClose, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val view = androidx.compose.ui.platform.LocalView.current
        DisposableEffect(view) {
            val window = (view.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window
            window?.setLayout(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT)
            // Seit 1.69.0: Fenster auch über die Kameraaussparung, sonst ist das Vollbild nach rechts verschoben.
            if (window != null && android.os.Build.VERSION.SDK_INT >= 28) window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = if (android.os.Build.VERSION.SDK_INT >= 30) android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                    else android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
            val controller = window?.let { androidx.core.view.WindowCompat.getInsetsController(it, view) }
            controller?.systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller?.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            onDispose { }
        }
        // Seit 1.67.2: Zoom mit zwei Fingern (1–4-fach), Verschieben mit einem Finger, Doppeltippen setzt zurück.
        // Eine durchsichtige Fläche über dem Bild nimmt die Gesten an, damit die Videoansicht sie nicht verschluckt.
        var zoom by remember { mutableStateOf(1f) }
        var offset by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
        var area by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
        // Zurück-Pfeil: blendet nach 3 Sekunden aus, Tippen aufs Bild holt ihn zurück.
        var backVisible by remember { mutableStateOf(true) }
        var backShown by remember { mutableStateOf(0) }
        LaunchedEffect(backShown) { delay(3_000); backVisible = false }
        fun clamp(o: androidx.compose.ui.geometry.Offset, z: Float): androidx.compose.ui.geometry.Offset {
            val maxX = area.width * (z - 1f) / 2f; val maxY = area.height * (z - 1f) / 2f
            return androidx.compose.ui.geometry.Offset(o.x.coerceIn(-maxX, maxX), o.y.coerceIn(-maxY, maxY))
        }
        Box(Modifier.fillMaxSize().background(Color.Black).then(Modifier.onSizeChanged { area = it })) {
            Box(Modifier.fillMaxSize().graphicsLayer { scaleX = zoom; scaleY = zoom; translationX = offset.x; translationY = offset.y }) { content() }
            Box(Modifier.fillMaxSize()
                .pointerInput(Unit) {
                    detectTapGestures(onTap = { backVisible = true; backShown++ }, onDoubleTap = { zoom = 1f; offset = androidx.compose.ui.geometry.Offset.Zero })
                }
                .pointerInput(Unit) {
                    detectTransformGestures { _, pan, gestureZoom, _ ->
                        val z = (zoom * gestureZoom).coerceIn(1f, 4f)
                        offset = clamp(offset + pan, z)
                        zoom = z
                    }
                })
            if (backVisible) BambuFullscreenButton(Icons.Default.ArrowBack, "Vollbild beenden",
                Modifier.align(Alignment.TopStart).windowInsetsPadding(WindowInsets.displayCutout), onClose)
        }
    }
}

/** Druckerbild aus dem ioBroker-Dateispeicher; ohne Bild ein Platzhalter. */
@Composable
private fun BambuPrinterPicture(bitmap: androidx.compose.ui.graphics.ImageBitmap?, loading: Boolean, modifier: Modifier) {
    Box(modifier.clip(RoundedCornerShape(14.dp)).background(Color.White), contentAlignment = Alignment.Center) {
        if (bitmap != null) androidx.compose.foundation.Image(bitmap, contentDescription = "Druckerbild", contentScale = androidx.compose.ui.layout.ContentScale.Fit, modifier = Modifier.fillMaxSize().padding(6.dp))
        else if (!loading) Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Default.Print, null, tint = Color(0xFF9AA3AD), modifier = Modifier.size(48.dp))
            Text("Bild antippen\nzum Auswählen", color = Color(0xFF6B7280), fontSize = 11.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        }
    }
}

/** Bild verkleinern (längste Seite 900 px) und als JPEG speichern; Fotos werden dabei richtig gedreht. */
private fun bambuPrepareImage(context: Context, uri: android.net.Uri): ByteArray? = runCatching {
    val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return null
    val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
    android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 900) sample *= 2
    var bitmap = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
    val rotation = runCatching {
        when (android.media.ExifInterface(java.io.ByteArrayInputStream(bytes)).getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1)) {
            6 -> 90f; 3 -> 180f; 8 -> 270f; else -> 0f
        }
    }.getOrDefault(0f)
    val scale = 900f / maxOf(bitmap.width, bitmap.height)
    val matrix = android.graphics.Matrix().apply { if (scale < 1f) postScale(scale, scale); if (rotation != 0f) postRotate(rotation) }
    if (scale < 1f || rotation != 0f) bitmap = android.graphics.Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    // PNG mit Transparenz (z. B. Produktbilder) auf Weiß legen, JPEG kennt keine Transparenz.
    val flat = android.graphics.Bitmap.createBitmap(bitmap.width, bitmap.height, android.graphics.Bitmap.Config.ARGB_8888)
    android.graphics.Canvas(flat).apply { drawColor(android.graphics.Color.WHITE); drawBitmap(bitmap, 0f, 0f, null) }
    java.io.ByteArrayOutputStream().also { flat.compress(android.graphics.Bitmap.CompressFormat.JPEG, 88, it) }.toByteArray()
}.getOrNull()

@Composable
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
private fun BambuDetailScreen(
    printer: BambuPrinterUi, serverUrl: String, connected: Boolean, client: IoBrokerClient, panel: Color, text: Color,
    previewCache: androidx.compose.runtime.snapshots.SnapshotStateMap<String, androidx.compose.ui.graphics.ImageBitmap?>,
    cameraAccess: BambuCameraAccess?, cameraAccessError: String?, onBack: () -> Unit
) {
    val id = printer.id
    val context = LocalContext.current
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    var tick by remember { mutableStateOf(0) }
    var message by remember { mutableStateOf<String?>(null) }
    var picture by remember { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
    var pictureLoading by remember { mutableStateOf(true) }
    var showPictureMenu by remember { mutableStateOf(false) }
    var confirmStop by remember { mutableStateOf(false) }
    var editTarget by remember { mutableStateOf<Pair<String, String>?>(null) }
    var editValue by remember { mutableStateOf("") }
    var cameraOn by remember { mutableStateOf(false) }
    var cameraFull by remember { mutableStateOf(false) }
    var infoTray by remember { mutableStateOf<BambuTray?>(null) }
    var filamentColors by remember { mutableStateOf<Map<String, BambuFilamentColor>?>(null) }
    LaunchedEffect(Unit) { filamentColors = BambuFilamentColors.load(context) }

    fun loadPicture() {
        client.readFile(BAMBU_PICTURE_META, bambuPicturePath(id)) { bytes ->
            picture = bytes?.let { runCatching { android.graphics.BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() }.getOrNull() }
            pictureLoading = false
        }
    }
    val pickImage = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            val jpeg = bambuPrepareImage(context, uri)
            if (jpeg == null) message = "Bild konnte nicht gelesen werden."
            else client.writeFile(BAMBU_PICTURE_META, bambuPicturePath(id), jpeg) { ok, error ->
                message = if (ok) "Bild gespeichert – gilt auf allen Handys." else "Bild konnte nicht gespeichert werden: $error"
                if (ok) loadPicture()
            }
        }
    }

    LaunchedEffect(id, connected) {
        if (!connected) return@LaunchedEffect
        loadPicture()
        while (true) {
            // Nur ioBroker-Zustände lesen; der Adapter bekommt die Werte ohnehin per MQTT vom Drucker.
            listOf("ams", "control", "temperature", "camera.ipcam", "device").forEach { folder ->
                client.getStatesPattern("$id.$folder.*") { tick++ }
            }
            delay(5_000)
        }
    }

    fun send(state: String, value: Any, done: String) {
        client.setValue("$id.control.$state", value) { ok, result -> message = if (ok) done else result; if (ok) client.getStatesPattern("$id.control.*") { tick++ } }
    }

    // tick sorgt dafür, dass neu gelesene Werte angezeigt werden.
    @Suppress("UNUSED_EXPRESSION") tick
    fun num(path: String) = client.cachedNumber("$id.$path")
    val online = printer.online != false
    // H2: Temperatur des aktiven Kopfs; die andere Düse als Zusatzzeile (z. B. beim Düsenwechsel).
    val extruders = bambuExtruders(client, id)
    val otherHead = extruders?.second?.firstOrNull { it.index != extruders.first.index }
    val nozzle = extruders?.first?.temp?.toDouble() ?: num("temperature.nozzle_temper") ?: printer.nozzle
    val nozzleTarget = extruders?.first?.target?.toDouble() ?: num("control.nozzle_target_temper") ?: num("temperature.nozzle_target_temper")
    val bed = num("temperature.bed_temper") ?: printer.bed
    val bedTarget = num("control.bed_target_temper") ?: num("temperature.bed_target_temper")
    val chamber = (num("temperature.chamber_temper") ?: printer.chamber)?.takeIf { it > 0 }
    val speed = num("control.spd_lvl")?.toInt()
    val light = client.cachedText("$id.control.lightChamber")
    val fans = listOf(
        Triple("cooling_fan_speed", "Bauteillüfter", num("control.cooling_fan_speed")),
        Triple("big_fan1_speed", "Hilfslüfter", num("control.big_fan1_speed")),
        Triple("big_fan2_speed", "Kammerlüfter", num("control.big_fan2_speed"))
    ).filter { it.third != null }
    val ams = parseBambuAms(client, id)
    val activeTray = ams.flatMap { it.trays }.firstOrNull { it.active }
    val active = bambuActive(printer.gcodeState)
    fun temp(value: Double?) = value?.let { "${it.toInt()} °C" } ?: "–"
    fun target(value: Double?) = value?.takeIf { it > 0 }?.let { "Ziel ${it.toInt()}°" }
    // H2: Kopf 0 = rechte, Kopf 1 = linke Düse (am H2C 29.12.2026: AMS HT an Kopf 1, Nutzer: linke Düse aktiv).
    fun side(index: Int) = if (index == 0) "rechts" else "links"
    val nozzleLabel = if (otherHead != null && extruders != null) "Düse ${side(extruders.first.index)}" else "Düse"
    val nozzleSub = listOfNotNull(target(nozzleTarget), otherHead?.temp?.let { "Düse ${side(otherHead.index)}: $it°" }).joinToString("\n").ifBlank { null }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, "Zurück", tint = Blue) }
            Column(Modifier.weight(1f)) {
                Text(printer.name, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("3D-Drucker · Status und Steuerung", fontSize = 12.sp, color = muted)
            }
            Text(bambuStateLabel(printer), color = bambuStateColor(printer, text), fontWeight = FontWeight.Bold, fontSize = 13.sp)
        }
        message?.let { Text(it, color = muted, fontSize = 12.sp) }

        if (online && active) CardBlock(panel, text, "Druckauftrag", "", Icons.Default.Print) {
            val job = printer.currentJob
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (job?.previewFile != null) { BambuPreviewImage(client, job.previewFile, previewCache, 64.dp); Spacer(Modifier.width(10.dp)) }
                Column(Modifier.weight(1f)) {
                    Text(job?.title ?: printer.jobName ?: "Druck", color = text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    printer.percent?.let { Text("${it.toInt()} %", color = text, fontSize = 22.sp, fontWeight = FontWeight.Bold) }
                }
            }
            printer.percent?.let { BambuProgressBar((it / 100.0).toFloat(), printer.gcodeState == "PAUSE", muted.copy(alpha = 0.18f)) }
            // Seit 1.67.3: aktueller Schritt wie in der Bambu-App (z. B. „Kalibrierung des Düsenversatzes“).
            bambuStageText(client.cachedText("$id.control.stg_cur") ?: client.cachedText("$id.status.stg_cur"))?.let {
                Text(it, color = text, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            }
            val finish = printer.finishTime?.let { runCatching { java.time.Instant.parse(it) }.getOrNull() }
            SeparatedFlow(listOfNotNull(
                printer.remaining?.takeIf { it != "00:00" }?.let { "Noch $it h" },
                finish?.let { listOfNotNull("Fertig", bambuFinishDay(it), bambuLocalTime(it, "HH:mm")).joinToString(" ") },
                if (printer.layer != null && printer.totalLayers != null && printer.totalLayers > 0) "Schicht ${printer.layer.toInt()}/${printer.totalLayers.toInt()}" else null
            ), muted)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (printer.gcodeState == "PAUSE") Button(onClick = { send("resume", true, "Druck wird fortgesetzt") }) { Icon(Icons.Default.PlayArrow, null); Spacer(Modifier.width(4.dp)); Text("Fortsetzen") }
                else OutlinedButton(onClick = { send("pause", true, "Druck wird pausiert") }) { Icon(Icons.Default.Pause, null); Spacer(Modifier.width(4.dp)); Text("Pause") }
                OutlinedButton(onClick = { confirmStop = true }, colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFD62828))) { Icon(Icons.Default.Stop, null); Spacer(Modifier.width(4.dp)); Text("Abbrechen") }
            }
        }

        CardBlock(panel, text, "Drucker", if (online) "Temperaturen antippen zum Ändern" else "Offline – zuletzt bekannte Werte", Icons.Default.Thermostat) {
            // Seit 1.66.5: Bild oben, Kacheln darunter in zwei Reihen, damit „Düse links“ usw. ausgeschrieben passt.
            BambuPrinterPicture(picture, pictureLoading, Modifier.align(Alignment.CenterHorizontally).size(140.dp).clickable { showPictureMenu = true })
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BambuInfoChip(nozzleLabel, temp(nozzle), Icons.Default.Whatshot, text, Modifier.weight(1f).fillMaxHeight(), sub = nozzleSub, onClick = if (online) ({ editTarget = "nozzle_target_temper" to "Düse"; editValue = nozzleTarget?.toInt()?.toString() ?: "" }) else null)
                BambuInfoChip("Filament", activeTray?.type ?: "–", Icons.Default.Circle, text, Modifier.weight(1f).fillMaxHeight(),
                    sub = activeTray?.let { if (it.unitName == "Externe Spule") it.unitName else "${it.unitName} · Slot ${it.label}" },
                    iconTint = activeTray?.color, onClick = activeTray?.let { tray -> { infoTray = tray } })
            }
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BambuInfoChip("Kammer", chamber?.let { "${it.toInt()} °C" } ?: "–", Icons.Default.Thermostat, text, Modifier.weight(1f).fillMaxHeight())
                BambuInfoChip("Bett", temp(bed), Icons.Default.Layers, text, Modifier.weight(1f).fillMaxHeight(), sub = target(bedTarget), onClick = if (online) ({ editTarget = "bed_target_temper" to "Bett"; editValue = bedTarget?.toInt()?.toString() ?: "" }) else null)
            }
        }

        ams.forEach { unit ->
            CardBlock(panel, text, unit.name, unit.humidity?.let { "Luftfeuchte $it" } ?: "", Icons.Default.Inventory2) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    unit.trays.forEach { tray ->
                        Column(
                            Modifier.width(64.dp).clip(RoundedCornerShape(12.dp))
                                .background(if (tray.active) Green.copy(alpha = 0.18f) else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.08f))
                                .then(if (tray.active) Modifier.border(2.dp, Green, RoundedCornerShape(12.dp)) else Modifier)
                                .clickable(enabled = tray.type != null) { infoTray = tray }
                                .padding(vertical = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(tray.label, color = muted, fontSize = 11.sp)
                            Box(Modifier.padding(vertical = 4.dp).size(30.dp).clip(androidx.compose.foundation.shape.CircleShape)
                                .background(tray.color ?: Color.Transparent)
                                .border(2.dp, if (tray.color == null) muted.copy(alpha = 0.5f) else Color.Black.copy(alpha = 0.25f), androidx.compose.foundation.shape.CircleShape))
                            Text(tray.type ?: "Leer", color = text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                            tray.remain?.let { Text("$it %", color = muted, fontSize = 11.sp) }
                        }
                    }
                }
            }
        }

        if (online) CardBlock(panel, text, "Steuerung", "", Icons.Default.Tune) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Lightbulb, null, tint = Blue)
                Spacer(Modifier.width(8.dp))
                Text("Kammerlicht", color = text, modifier = Modifier.weight(1f))
                Switch(checked = light == "true", onCheckedChange = { send("lightChamber", it, if (it) "Licht an" else "Licht aus") })
            }
            Text("Tempo", color = text, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                BambuSpeedLevels.forEach { (level, label) ->
                    val selected = speed == level
                    Text(label, color = if (selected) Color.White else text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).background(if (selected) Blue else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.10f))
                            .clickable(enabled = active) { send("spd_lvl", level, "Tempo: $label") }.padding(vertical = 10.dp),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center, maxLines = 1)
                }
            }
            if (!active) Text("Das Tempo lässt sich nur während eines Drucks ändern.", color = muted, fontSize = 11.sp)
            fans.forEach { (state, label, value) ->
                var position by remember(state, value) { mutableStateOf((value ?: 0.0).toFloat()) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Air, null, tint = Blue)
                    Spacer(Modifier.width(8.dp))
                    Text(label, color = text, modifier = Modifier.weight(1f))
                    Text("${position.toInt()} %", color = muted, fontSize = 13.sp)
                }
                Slider(value = position, onValueChange = { position = it }, valueRange = 0f..100f, steps = 9,
                    onValueChangeFinished = { send(state, position.toInt(), "$label: ${position.toInt()} %") })
            }
        }

        CardBlock(panel, text, "Live-Kamera", "", Icons.Default.Videocam) {
            val rtspUrl = client.cachedText("$id.camera.ipcam.rtsp_url")
            when {
                !online -> Text("Drucker ist offline.", color = muted, fontSize = 13.sp)
                cameraAccess == null -> Text(cameraAccessError ?: "Kamerazugang wird vom Adapter geladen …", color = muted, fontSize = 13.sp)
                cameraAccess.type == "rtsp" && (rtspUrl == null || !rtspUrl.startsWith("rtsp")) ->
                    Text("Der Drucker gibt den Videostream im Netz nicht frei (camera.ipcam.rtsp_url = ${rtspUrl ?: "leer"}).", color = muted, fontSize = 13.sp)
                // Seit 1.67.0: Das Livebild startet erst nach Tippen auf Play.
                !cameraOn -> Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(12.dp)).background(Color.Black)
                    .clickable { cameraOn = true }, contentAlignment = Alignment.Center) {
                    Box(Modifier.size(64.dp).clip(androidx.compose.foundation.shape.CircleShape).background(Color.White.copy(alpha = 0.85f)), contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.PlayArrow, contentDescription = "Livebild starten", tint = Blue, modifier = Modifier.size(40.dp))
                    }
                }
                else -> {
                    val rtspPath = android.net.Uri.parse(rtspUrl).path?.takeIf { it.isNotBlank() } ?: "/streaming/live/1"
                    val camera: @Composable (Modifier) -> Unit = { m ->
                        if (cameraAccess.type == "rtsp") BambuRtspCameraView(cameraAccess, rtspPath, m) else BambuJpegCameraView(cameraAccess, m)
                    }
                    // Seit 1.67.1: Vollbild (quer) über das Symbol unten rechts; es läuft immer nur ein Livebild.
                    if (cameraFull) {
                        Text("Livebild läuft im Vollbild.", color = muted, fontSize = 13.sp)
                        BambuCameraFullscreen(onClose = { cameraFull = false }) { camera(Modifier.fillMaxSize().background(Color.Black)) }
                    } else Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(12.dp)).background(Color.Black)) {
                        camera(Modifier.fillMaxSize())
                        BambuFullscreenButton(Icons.Default.Fullscreen, "Vollbild", Modifier.align(Alignment.BottomEnd)) { cameraFull = true }
                    }
                    TextButton(onClick = { cameraFull = false; cameraOn = false }) { Text("Kamera ausschalten") }
                }
            }
        }
    }

    if (showPictureMenu) HomePilotDialog(
        onDismissRequest = { showPictureMenu = false },
        title = { Text("Druckerbild") },
        text = { Text("Das Bild wird im ioBroker gespeichert und auf allen Handys angezeigt.") },
        confirmButton = { TextButton(onClick = { showPictureMenu = false; pickImage.launch("image/*") }) { Text("Bild wählen") } },
        dismissButton = {
            Row {
                if (picture != null) TextButton(onClick = {
                    showPictureMenu = false
                    client.deleteFile(BAMBU_PICTURE_META, bambuPicturePath(id)) { ok -> if (ok) picture = null; message = if (ok) "Bild entfernt." else "Bild konnte nicht entfernt werden." }
                }) { Text("Entfernen") }
                TextButton(onClick = { showPictureMenu = false }) { Text("Schließen") }
            }
        }
    )
    infoTray?.let { tray ->
        val official = BambuFilamentColors.lookup(filamentColors, tray.filamentId, tray.colorHex)
        HomePilotDialog(
            onDismissRequest = { infoTray = null },
            title = { Text(if (tray.unitName == "Externe Spule") "Filament – Externe Spule" else "Filament – ${tray.unitName} · Slot ${tray.label}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(44.dp).clip(androidx.compose.foundation.shape.CircleShape).background(tray.color ?: Color.Transparent)
                            .border(2.dp, Color.Black.copy(alpha = 0.2f), androidx.compose.foundation.shape.CircleShape))
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(official?.name ?: bambuColorName(tray.color) ?: "Unbekannte Farbe", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                            Text(official?.type?.takeIf { it.isNotBlank() }?.let { "Bambu Lab $it" } ?: tray.brand ?: tray.type ?: "", fontSize = 14.sp)
                            tray.colorHex?.takeIf { it.length >= 6 }?.let { Text("#" + it.take(6).uppercase(), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        }
                    }
                    if (tray.details.isEmpty()) Text("Der Drucker meldet zu dieser Spule keine weiteren Daten.", fontSize = 13.sp)
                    tray.details.forEach { (label, value) ->
                        Row(Modifier.fillMaxWidth()) {
                            Text(label, modifier = Modifier.weight(1f), fontSize = 14.sp)
                            Text(value, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { infoTray = null }) { Text("Schließen") } }
        )
    }
    if (confirmStop) HomePilotDialog(
        onDismissRequest = { confirmStop = false },
        title = { Text("Druck abbrechen?") },
        text = { Text("Der laufende Druck auf ${printer.name} wird beendet. Das lässt sich nicht rückgängig machen.") },
        confirmButton = { TextButton(onClick = { confirmStop = false; send("stop", true, "Druck wird abgebrochen") }) { Text("Abbrechen", color = Color(0xFFD62828)) } },
        dismissButton = { TextButton(onClick = { confirmStop = false }) { Text("Weiterdrucken") } }
    )
    editTarget?.let { (state, label) ->
        val max = if (state == "bed_target_temper") 120 else 350
        HomePilotDialog(
            onDismissRequest = { editTarget = null },
            title = { Text("Zieltemperatur $label") },
            text = {
                OutlinedTextField(value = editValue, onValueChange = { v -> editValue = v.filter { it.isDigit() }.take(3) }, singleLine = true,
                    label = { Text("°C (0 = aus, höchstens $max)") }, keyboardOptions = KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number))
            },
            confirmButton = {
                val value = editValue.toIntOrNull()
                TextButton(enabled = value != null && value in 0..max, onClick = { editTarget = null; send(state, value!!, "$label: $value °C") }) { Text("Setzen") }
            },
            dismissButton = { TextButton(onClick = { editTarget = null }) { Text("Abbrechen") } }
        )
    }
}

/**
 * Updateprüfung und Hinweis beim App-Start ein/aus – je Handy, Standard an, wird nicht synchronisiert
 * (seit 1.41.0, Nutzerwunsch 07.12.2026). Betrifft nur [StartupUpdateCheck]; die Update-Kachel in den
 * Einstellungen prüft beim Anzeigen immer.
 */
internal object StartupUpdateSetting {
    private const val PREFS = "homepilot_update_settings"
    private const val KEY = "check_on_start"
    fun enabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY, true)
    fun set(context: Context, value: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY, value).apply()
    }
}

// ---------------------------------------------------------------------------------------------
// FRITZ!Box (seit 1.42.0) über den ioBroker-Adapter tr-064: Anrufliste und Neustart.
// Gelesen werden nur ioBroker-Zustände; die Anrufliste schreibt der Adapter nach
// tr-064.0.calllists.all.json (Adapter 4.x aktualisiert sie nach jedem Anruf über den Anrufmonitor).
// ---------------------------------------------------------------------------------------------

private const val FRITZ_PREFIX = "tr-064.0."
private const val FRITZ_CALLS_ID = FRITZ_PREFIX + "calllists.all.json"
private const val FRITZ_REBOOT_ID = FRITZ_PREFIX + "states.reboot"
private const val FRITZ_GUEST_ID = FRITZ_PREFIX + "states.wlanGuest"

/** Standard-WLAN-QR („WIFI:T:WPA;S:…;P:…;;“), wie ihn auch die FRITZ!Box druckt. */
private fun wifiQrPayload(ssid: String, password: String): String {
    fun esc(value: String) = value.replace(Regex("""([\\;,:"])"""), """\\$1""")
    return if (password.isEmpty()) "WIFI:T:nopass;S:${esc(ssid)};;" else "WIFI:T:WPA;S:${esc(ssid)};P:${esc(password)};;"
}
/** Höchste Anruf-ID eines verpassten Anrufs, die auf diesem Handy schon angesehen wurde. */
private const val FRITZ_SEEN_KEY = "fritzLastSeenMissedId"

private data class FritzCall(val id: Long, val type: Int, val name: String, val number: String, val date: String, val duration: String, val device: String) {
    val missed: Boolean get() = type == 2 || type == 10
    val outgoing: Boolean get() = type == 3
}

/** Liest das JSON-Array der Anrufliste; null, wenn der Datenpunkt fehlt oder kein Array enthält. */
private fun parseFritzCalls(raw: String?): List<FritzCall>? {
    if (raw.isNullOrBlank()) return null
    val array = runCatching { org.json.JSONArray(raw) }.getOrNull() ?: return null
    return (0 until array.length()).mapNotNull { index ->
        val o = array.optJSONObject(index) ?: return@mapNotNull null
        val type = o.opt("type").toString().toIntOrNull() ?: return@mapNotNull null
        fun str(key: String) = o.optString(key).takeIf { it.isNotBlank() && it != "null" }.orEmpty()
        val number = str("external").ifBlank { if (type == 3) str("called") else str("caller") }
        FritzCall(o.opt("id").toString().toLongOrNull() ?: 0L, type, str("name"), number, str("date"), str("duration"), str("device"))
    }
}

/** Datum der FRITZ!Box „08.12.26 04:49“ lesbar: heute/gestern mit Uhrzeit, sonst Tag und Monat. */
private fun fritzDateLabel(date: String): String {
    val m = Regex("""^(\d\d)\.(\d\d)\.(\d\d) (\d\d:\d\d)""").find(date) ?: return date
    val (d, mo, y, time) = m.destructured
    val day = runCatching { java.time.LocalDate.of(2000 + y.toInt(), mo.toInt(), d.toInt()) }.getOrNull() ?: return date
    val today = java.time.LocalDate.now()
    return when (day) {
        today -> "heute $time"
        today.minusDays(1) -> "gestern $time"
        else -> if (day.year == today.year) "$d.$mo. $time" else "$d.$mo.$y $time"
    }
}

/** Dauer der FRITZ!Box „h:mm“ kurz: „3 Min.“, „1 Std. 5 Min.“; null bei 0 oder unbekannt. */
private fun fritzDurationLabel(duration: String): String? {
    val m = Regex("""^(\d+):(\d\d)$""").find(duration.trim()) ?: return null
    val hours = m.groupValues[1].toInt()
    val minutes = m.groupValues[2].toInt()
    return when {
        hours == 0 && minutes == 0 -> null
        hours == 0 -> "$minutes Min."
        minutes == 0 -> "$hours Std."
        else -> "$hours Std. $minutes Min."
    }
}

/** Anzahl der verpassten Anrufe, die auf diesem Handy noch nicht angesehen wurden. */
private fun fritzNewMissed(calls: List<FritzCall>, seen: Long): Int = calls.count { it.missed && it.id > seen }

private fun fritzSeen(context: Context, calls: List<FritzCall>?): Long {
    val prefs = context.getSharedPreferences("homepilot", Context.MODE_PRIVATE)
    if (!prefs.contains(FRITZ_SEEN_KEY) && calls != null) {
        // Beim ersten Mal gelten die bisherigen Anrufe als gesehen, sonst wäre alles „neu“.
        val max = calls.filter { it.missed }.maxOfOrNull { it.id } ?: 0L
        prefs.edit().putLong(FRITZ_SEEN_KEY, max).apply()
        return max
    }
    return prefs.getLong(FRITZ_SEEN_KEY, 0L)
}

@Composable
private fun FritzBoxHomeTile(serverUrl: String, connected: Boolean, client: IoBrokerClient, panel: Color, text: Color, onOpen: () -> Unit) {
    val context = LocalContext.current
    var calls by remember { mutableStateOf(parseFritzCalls(client.cachedText(FRITZ_CALLS_ID))) }
    LaunchedEffect(serverUrl, connected) {
        if (connected) while (true) {
            client.getTextState(serverUrl, FRITZ_CALLS_ID) { calls = parseFritzCalls(it) }
            delay(60_000)
        }
    }
    val list = calls
    val newMissed = if (list == null) 0 else fritzNewMissed(list, fritzSeen(context, list))
    CardBlock(panel, text, "FRITZ!Box", "Anrufliste und Neustart", Icons.Default.Router, action = onOpen, modifier = Modifier.clickable(onClick = onOpen)) {
        when {
            !connected -> Text("Verbindung fehlt", color = Color(0xFFD62828), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            list == null -> Text("Keine Anrufliste vom tr-064-Adapter", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
            newMissed > 0 -> Text(if (newMissed == 1) "1 neuer verpasster Anruf" else "$newMissed neue verpasste Anrufe", color = Color(0xFFD62828), fontSize = 13.sp, fontWeight = FontWeight.Bold)
            else -> {
                val last = list.firstOrNull()
                Text(if (last == null) "Noch keine Anrufe" else "Letzter Anruf: " + (last.name.ifBlank { last.number.ifBlank { "Unbekannt" } }) + " · " + fritzDateLabel(last.date),
                    color = text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun FritzBoxScreen(serverUrl: String, connected: Boolean, client: IoBrokerClient, panel: Color, text: Color, guestSsid: String, guestPassword: String, onBack: () -> Unit) {
    val context = LocalContext.current
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val red = Color(0xFFD62828)
    var calls by remember { mutableStateOf(parseFritzCalls(client.cachedText(FRITZ_CALLS_ID))) }
    var loaded by remember { mutableStateOf(calls != null) }
    // Was beim Öffnen noch neu war, bleibt während dieses Besuchs hervorgehoben.
    var seenAtOpen by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(serverUrl, connected) {
        if (connected) while (true) {
            client.getTextState(serverUrl, FRITZ_CALLS_ID) { raw -> calls = parseFritzCalls(raw); loaded = true }
            delay(30_000)
        }
    }
    LaunchedEffect(calls) {
        val list = calls ?: return@LaunchedEffect
        if (seenAtOpen == null) seenAtOpen = fritzSeen(context, list)
        val max = list.filter { it.missed }.maxOfOrNull { it.id } ?: return@LaunchedEffect
        val prefs = context.getSharedPreferences("homepilot", Context.MODE_PRIVATE)
        if (max > prefs.getLong(FRITZ_SEEN_KEY, 0L)) prefs.edit().putLong(FRITZ_SEEN_KEY, max).apply()
    }
    var confirmReboot by remember { mutableStateOf(false) }
    var rebootStatus by remember { mutableStateOf<Pair<Boolean, String>?>(null) }

    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, "Zurück", tint = Blue) }
        Text("FRITZ!Box", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = text)
    }
    if (!connected) Text("Keine Verbindung zu ioBroker.", color = red, fontWeight = FontWeight.SemiBold)

    CardBlock(panel, text, "Anrufliste", "Neueste oben", Icons.Default.Call) {
        val list = calls
        when {
            list == null && !loaded -> Text("Anrufliste wird geladen …", color = muted, fontSize = 12.sp)
            list == null -> Text("Keine Anrufliste gefunden. Im tr-064-Adapter unter „Anruflisten“ die Liste „Alle“ mit JSON aktivieren.", color = muted, fontSize = 12.sp)
            list.isEmpty() -> Text("Noch keine Anrufe.", color = muted, fontSize = 12.sp)
            else -> {
                // Alle Anrufe der Adapterliste direkt untereinander (Nutzerwunsch 08.12.2026, kein eigener Scrollbereich).
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    list.forEach { call ->
                        val isNew = call.missed && call.id > (seenAtOpen ?: Long.MAX_VALUE)
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                                .background(if (isNew) red.copy(alpha = 0.14f) else Color.Transparent)
                                .then(if (isNew) Modifier.border(1.5.dp, red, RoundedCornerShape(12.dp)) else Modifier)
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                when { call.missed -> Icons.Default.CallMissed; call.outgoing -> Icons.Default.CallMade; else -> Icons.Default.CallReceived },
                                contentDescription = when { call.missed -> "Verpasst"; call.outgoing -> "Ausgehend"; else -> "Angenommen" },
                                tint = when { call.missed -> red; call.outgoing -> Blue; else -> Green }, modifier = Modifier.size(20.dp)
                            )
                            Column(Modifier.weight(1f)) {
                                Text(call.name.ifBlank { call.number.ifBlank { "Unbekannt" } }, color = if (call.missed) red else text,
                                    fontWeight = if (isNew) FontWeight.Bold else FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (call.name.isNotBlank() && call.number.isNotBlank()) Text(call.number, color = muted, fontSize = 11.sp)
                                val detail = listOfNotNull(
                                    when { call.missed -> "verpasst"; call.outgoing -> "ausgehend"; else -> "angenommen" },
                                    fritzDurationLabel(call.duration).takeIf { !call.missed }
                                ).joinToString(" · ")
                                Text(detail, color = muted, fontSize = 11.sp)
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text(fritzDateLabel(call.date), color = muted, fontSize = 11.sp)
                                if (isNew) Text("NEU", color = red, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }
    }

    // Gäste-WLAN (seit 1.45.0): Schalter über tr-064; QR-Code aus den Zugangsdaten der gemeinsamen Einrichtung (Admin-Einstellungen).
    var guestOn by remember { mutableStateOf<Boolean?>(client.cachedText(FRITZ_GUEST_ID)?.toBooleanStrictOrNull()) }
    var guestBusy by remember { mutableStateOf(false) }
    LaunchedEffect(serverUrl, connected) {
        if (connected) while (true) {
            if (!guestBusy) client.getTextState(serverUrl, FRITZ_GUEST_ID) { raw -> raw?.toBooleanStrictOrNull()?.let { guestOn = it } }
            delay(15_000)
        }
    }
    CardBlock(panel, text, "Gäste-WLAN", if (guestOn == true) "An" else if (guestOn == false) "Aus" else "Unbekannt", Icons.Default.Wifi) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Gäste-WLAN", color = text, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, modifier = Modifier.weight(1f))
            Switch(checked = guestOn == true, enabled = connected && guestOn != null && !guestBusy, onCheckedChange = { value ->
                guestBusy = true
                guestOn = value
                client.setState(serverUrl, FRITZ_GUEST_ID, value) { ok, _ ->
                    if (!ok) guestOn = !value
                    guestBusy = false
                }
            })
        }
        if (guestSsid.isNotBlank() && guestOn == true) {
            val qr = remember(guestSsid, guestPassword) {
                runCatching { de.homepilot.app.sync.HomePilotPairingQrCode.encode(wifiQrPayload(guestSsid, guestPassword), 640).toBitmap() }.getOrNull()
            }
            if (qr != null) Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Box(Modifier.clip(RoundedCornerShape(14.dp)).background(Color.White).padding(10.dp)) {
                    androidx.compose.foundation.Image(bitmap = qr.asImageBitmap(), contentDescription = "QR-Code Gäste-WLAN", modifier = Modifier.size(220.dp))
                }
            }
            Text(guestSsid, color = text, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
        }
    }
    CardBlock(panel, text, "FRITZ!Box neu starten", "Internet, WLAN und Telefon sind dabei einige Minuten weg", Icons.Default.RestartAlt) {
        Button(enabled = connected, onClick = { confirmReboot = true }, modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(vertical = 8.dp)) { Text("Neu starten") }
        rebootStatus?.let { (ok, message) -> Text(message, color = if (ok) Green else red, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }
    }

    if (confirmReboot) HomePilotDialog(
        onDismissRequest = { confirmReboot = false },
        title = { Text("FRITZ!Box neu starten?") },
        text = { Text("Für einige Minuten sind Internet, WLAN und Telefon weg. Alexa, Kameras und auch HomePilot verlieren in der Zeit die Verbindung und verbinden sich danach selbst wieder.") },
        confirmButton = { TextButton(onClick = {
            confirmReboot = false
            client.setState(serverUrl, FRITZ_REBOOT_ID, true) { ok, message ->
                rebootStatus = ok to (if (ok) "Neustart ausgelöst. Die FRITZ!Box ist in ein paar Minuten wieder da." else message)
            }
        }) { Text("Neu starten", color = red) } },
        dismissButton = { TextButton(onClick = { confirmReboot = false }) { Text("Abbrechen") } }
    )
}

// ---------------------------------------------------------------------------------------------
// Menüpunkt „Mehr“ mit Fernbedienung (Sofabaton) und Heizung (tekmar) – seit 1.47.0
// ---------------------------------------------------------------------------------------------

/** „Helligkeit beim Einschalten“ einer Lampe in Prozent (Standard 100). */
private fun lightOnBrightnessFor(prefs: android.content.SharedPreferences, item: DeviceItem): Int =
    prefs.getInt("lightOnBrightness:" + (item.stateId ?: item.name), 100)

/** Alle lokal gespeicherten Einschalthelligkeiten (Lampen-ID → Prozent) für die gemeinsame Einrichtung. */
private fun readLightOnBrightness(prefs: android.content.SharedPreferences): Map<String, Int> =
    prefs.all.mapNotNull { (key, value) -> if (key.startsWith("lightOnBrightness:") && value is Int) key.removePrefix("lightOnBrightness:") to value else null }.toMap()

/** Liste „Nicht verstanden“ der Sprachsteuerung in ioBroker (seit 1.50.0), von allen Handys gemeinsam. */
private const val VOICE_MISSES_ID = "0_userdata.0.HomePilot.voiceMisses"

private fun recordVoiceMiss(client: IoBrokerClient, alternatives: List<String>) {
    val entry = JSONObject().put("at", System.currentTimeMillis()).put("by", TodoStore.activeDisplayName())
        .put("text", alternatives.firstOrNull().orEmpty()).put("alternatives", JSONArray(alternatives.drop(1).take(4)))
    client.ensureJsonState(VOICE_MISSES_ID, "HomePilot: nicht verstandene Sprachbefehle", JSONObject().put("entries", JSONArray())) { json, _, _ ->
        val old = json?.optJSONArray("entries") ?: JSONArray()
        val list = (0 until old.length()).mapNotNull { old.optJSONObject(it) } + entry
        client.setJsonState(VOICE_MISSES_ID, JSONObject().put("entries", JSONArray(list.takeLast(100)))) { _, _ -> }
    }
}

/** Seiten, die über „Mehr“ geöffnet werden; sie markieren unten „Mehr“. */
private val MORE_MENU_TABS = setOf(Tab.MORE, Tab.SETTINGS, Tab.MEDIA, Tab.HEATING, Tab.VOICE_HELP)

private const val SOFABATON = "sofabaton.0"
/** Datenpunkte des ioBroker-Skripts tekmar-tav.js (Fußbodenheizung über das tekmar-Portal). */
private const val TEKMAR = "0_userdata.0.tekmar"

private fun commonName(obj: JSONObject?): String {
    val raw = obj?.optJSONObject("common")?.opt("name")
    return when (raw) {
        is JSONObject -> raw.optString("de").ifBlank { raw.optString("en") }
        null, JSONObject.NULL -> ""
        else -> raw.toString()
    }
}

/** Erster Sofabaton-Hub (Gerät direkt unter sofabaton.0); einmal je App-Start gesucht. */
private object SofabatonHubCache { @Volatile var hubId: String? = null; @Volatile var searched = false }

private fun findSofabatonHub(client: IoBrokerClient, callback: (String?) -> Unit) {
    if (SofabatonHubCache.hubId != null || SofabatonHubCache.searched) { callback(SofabatonHubCache.hubId); return }
    client.listDevices(SOFABATON) { list, error ->
        val id = list.firstOrNull()?.first
        SofabatonHubCache.hubId = id
        if (error == null) SofabatonHubCache.searched = true
        callback(id)
    }
}

@Composable
private fun MoreTile(title: String, subtitle: String, icon: ImageVector, panel: Color, text: Color, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(panel).clickable(onClick = onClick).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(Modifier.size(42.dp).clip(CircleShape).background(Blue.copy(alpha = if (panel == Color.White) 0.12f else 0.25f)), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = Blue, modifier = Modifier.size(22.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, color = text, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            if (subtitle.isNotBlank()) Text(subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.Default.ChevronRight, contentDescription = null, tint = Blue)
    }
}

@Composable
private fun MoreScreen(serverUrl: String, connected: Boolean, client: IoBrokerClient, panel: Color, text: Color, heatingAllowed: Boolean, onTab: (Tab) -> Unit) {
    var activity by remember { mutableStateOf(SofabatonHubCache.hubId?.let { client.cachedText("$it.currentActivity") }) }
    var heatingMode by remember { mutableStateOf(client.cachedNumber("$TEKMAR.betriebsart")) }
    LaunchedEffect(serverUrl, connected) {
        if (!connected) return@LaunchedEffect
        findSofabatonHub(client) { id -> if (id != null) client.getTextState(serverUrl, "$id.currentActivity") { activity = it ?: "" } }
        if (heatingAllowed) client.getNumericState(serverUrl, "$TEKMAR.betriebsart") { heatingMode = it }
    }
    Text("Mehr", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = text)
    // Seit 1.50.0 per Gedrückthalten und Ziehen sortierbar (Reihenfolge im Benutzerprofil).
    val ids = listOfNotNull("media", if (heatingAllowed) "heating" else null, "voice", "settings")
    ReorderableCards("moreMenuOrder", ids) { id ->
        when (id) {
            "media" -> MoreTile("Fernbedienung", activity?.let { it.ifBlank { "Alles aus" } } ?: "Sofabaton", Icons.Default.SettingsRemote, panel, text) { onTab(Tab.MEDIA) }
            "heating" -> MoreTile("Heizung", heatingMode?.let { TEKMAR_MODES[it.toInt()] } ?: "Fußbodenheizung", Icons.Default.Thermostat, panel, text) { onTab(Tab.HEATING) }
            "voice" -> MoreTile("Sprachbefehle", "Was du sagen kannst", Icons.Default.Mic, panel, text) { onTab(Tab.VOICE_HELP) }
            "settings" -> MoreTile("Einstellungen", "", Icons.Default.Settings, panel, text) { onTab(Tab.SETTINGS) }
        }
    }
}

// --- Fernbedienung: Sofabaton (Adapter ioBroker.sofabaton) ---

private data class SbButton(val id: String, val name: String)
private data class SbActivity(val name: String, val activeId: String, val macros: List<SbButton>, val favorites: List<SbButton>)
private data class SbDevice(val name: String, val powerId: String?, val powerWritable: Boolean, val commands: List<SbButton>)
private data class SbHub(val id: String, val activities: List<SbActivity>, val devices: List<SbDevice>, val remoteKeys: Set<String>)

private fun parseSofabatonHub(hub: String, states: JSONObject, channels: JSONObject): SbHub {
    val stateIds = states.keys().asSequence().map { it.toString() }.toList()
    val channelIds = channels.keys().asSequence().map { it.toString() }.toList()
    fun direct(prefix: String, ids: List<String>) = ids.filter { it.startsWith("$prefix.") && !it.removePrefix("$prefix.").contains('.') }
    fun nameOf(json: JSONObject?, id: String) = commonName(json).ifBlank { id.substringAfterLast('.').replace('_', ' ') }
    fun buttons(prefix: String) = direct(prefix, stateIds).map { SbButton(it, nameOf(states.optJSONObject(it), it)) }.sortedBy { it.name.lowercase() }
    val activities = direct("$hub.activities", channelIds).map { ch ->
        SbActivity(nameOf(channels.optJSONObject(ch), ch), "$ch.active", buttons("$ch.macros"), buttons("$ch.favorites"))
    }.sortedBy { it.name.lowercase() }
    val devices = direct("$hub.devices", channelIds).map { ch ->
        val power = states.optJSONObject("$ch.power")
        SbDevice(nameOf(channels.optJSONObject(ch), ch), if (power != null) "$ch.power" else null,
            power?.optJSONObject("common")?.optBoolean("write", false) == true, buttons("$ch.commands"))
    }.sortedBy { it.name.lowercase() }
    val remote = direct("$hub.remote", stateIds).map { it.substringAfterLast('.') }.toSet()
    return SbHub(hub, activities, devices, remote)
}

/** Tasten der Fernbedienung (Datenpunkte `<hub>.remote.*` des Adapters). */
private data class SbKey(val key: String, val label: String, val icon: ImageVector?)
private val SB_KEYS = listOf(
    SbKey("volumeUp", "Lauter", Icons.Default.Add), SbKey("volumeDown", "Leiser", Icons.Default.Remove),
    SbKey("channelUp", "Kanal hoch", Icons.Default.KeyboardArrowUp), SbKey("channelDown", "Kanal runter", Icons.Default.KeyboardArrowDown),
    SbKey("up", "Hoch", Icons.Default.KeyboardArrowUp), SbKey("down", "Runter", Icons.Default.KeyboardArrowDown),
    SbKey("left", "Links", Icons.Default.KeyboardArrowLeft), SbKey("right", "Rechts", Icons.Default.KeyboardArrowRight),
    SbKey("ok", "OK", null), SbKey("back", "Zurück", Icons.Default.ArrowBack), SbKey("home", "Home", Icons.Default.Home),
    SbKey("menu", "Menü", Icons.Default.Menu), SbKey("mute", "Stumm", Icons.Default.VolumeOff),
    SbKey("rewind", "Zurückspulen", Icons.Default.FastRewind), SbKey("playPause", "Wiedergabe/Pause", Icons.Default.PlayArrow),
    SbKey("forward", "Vorspulen", Icons.Default.FastForward)
).associateBy { it.key }

private val SB_COLOR_KEYS = listOf(Triple("red", "Rot", Color(0xFFD62828)), Triple("green", "Grün", Color(0xFF16845B)), Triple("yellow", "Gelb", Color(0xFFD9A400)), Triple("blue", "Blau", Color(0xFF1769AA)))

@Composable
private fun SofabatonScreen(serverUrl: String, connected: Boolean, client: IoBrokerClient, panel: Color, text: Color) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("homepilot", Context.MODE_PRIVATE) }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val red = Color(0xFFD62828)
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    var hubId by remember { mutableStateOf(SofabatonHubCache.hubId) }
    var hub by remember { mutableStateOf<SbHub?>(null) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var loaded by remember { mutableStateOf(false) }
    var current by remember { mutableStateOf(hubId?.let { client.cachedText("$it.currentActivity") }) }
    var mode by remember { mutableStateOf(hubId?.let { client.cachedText("$it.info.mode") }) }
    val power = remember { mutableStateMapOf<String, Boolean>() }
    var feedback by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    var feedbackJob by remember { mutableStateOf<Job?>(null) }
    var reloadToken by remember { mutableIntStateOf(0) }
    var showAll by remember { mutableStateOf(false) }
    // Ansicht je Handy: Fernbedienung als Bild oder nur Tasten.
    var remoteView by remember { mutableStateOf(prefs.getString("sofabatonView", "remote") != "buttons") }
    val scope = rememberCoroutineScope()

    fun refreshPower(h: SbHub) = h.devices.mapNotNull { it.powerId }.forEach { id -> client.getState(serverUrl, id) { v, _ -> if (v != null) power[id] = v } }
    fun send(id: String, label: String, value: Boolean = true) {
        haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
        client.setState(serverUrl, id, value) { ok, message ->
            feedback = (if (ok) label else message) to ok
            feedbackJob?.cancel()
            feedbackJob = scope.launch { delay(2_000); feedback = null }
        }
    }

    LaunchedEffect(serverUrl, connected, reloadToken) {
        if (!connected) return@LaunchedEffect
        findSofabatonHub(client) { id ->
            hubId = id
            if (id == null) { loaded = true; return@findSofabatonHub }
            client.objectsOfType(id, "state") { states, e1 ->
                client.objectsOfType(id, "channel") { channels, e2 ->
                    loaded = true
                    loadError = e1 ?: e2
                    if (states != null && channels != null) parseSofabatonHub(id, states, channels).also { hub = it; refreshPower(it) }
                }
            }
            client.getTextState(serverUrl, "$id.currentActivity") { current = it ?: "" }
            client.getTextState(serverUrl, "$id.info.mode") { mode = it }
        }
    }
    // Laufende Aktivität und Modus kommen über das Abo der App; nur im Zwischenspeicher nachsehen.
    // Ein/Aus der Geräte alle 30 s aus ioBroker lesen (der Adapter fragt den Hub selbst ab).
    LaunchedEffect(hubId) {
        val id = hubId ?: return@LaunchedEffect
        var round = 0
        while (true) {
            delay(2_000)
            client.cachedText("$id.currentActivity").orEmpty().let { if (it != current) current = it }
            client.cachedText("$id.info.mode")?.let { mode = it }
            if (++round % 15 == 0) hub?.let { refreshPower(it) }
        }
    }

    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Fernbedienung", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = text, modifier = Modifier.weight(1f))
        if (hub != null) IconButton(onClick = { showAll = true }) { Icon(Icons.Default.List, contentDescription = "Alle Befehle", tint = Blue) }
    }
    when {
        !connected -> { Text("Bitte zuerst die ioBroker-Verbindung herstellen.", color = muted); return }
        !loaded -> { Text("Sofabaton wird geladen …", color = muted); return }
        hubId == null -> { Text("Kein Sofabaton-Hub im Adapter sofabaton.0 gefunden.", color = muted); return }
        hub == null -> { Text("Sofabaton-Daten konnten nicht gelesen werden." + (loadError?.let { "\n$it" } ?: ""), color = muted); return }
    }
    val h = hub!!
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(selected = remoteView, onClick = { remoteView = true; prefs.edit().putString("sofabatonView", "remote").apply() },
            label = { Text("Fernbedienung") }, leadingIcon = { Icon(Icons.Default.SettingsRemote, null, modifier = Modifier.size(16.dp)) })
        FilterChip(selected = !remoteView, onClick = { remoteView = false; prefs.edit().putString("sofabatonView", "buttons").apply() },
            label = { Text("Tasten") }, leadingIcon = { Icon(Icons.Default.GridView, null, modifier = Modifier.size(16.dp)) })
    }
    when (mode) {
        "observe" -> Text("Die Sofabaton-App ist gerade verbunden. Solange sie offen ist, kann HomePilot nichts steuern – bitte die App ganz schließen.", color = red, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        "disconnected" -> Text("Der Sofabaton-Hub ist gerade nicht verbunden.", color = red, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
    // Feste Höhe, damit die Seite beim Tippen nicht springt.
    Box(Modifier.fillMaxWidth().height(18.dp), contentAlignment = Alignment.Center) {
        feedback?.let { (msg, ok) -> Text(msg, color = if (ok) Green else red, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1) }
    }
    val running = current?.takeIf { it.isNotBlank() }
    val activity = h.activities.firstOrNull { it.name == running }
    fun key(k: String) = SB_KEYS[k]?.let { sk -> { send("${h.id}.remote.$k", sk.label) } } ?: {}
    if (remoteView) RemoteBody(h, running, activity, ::send, ::key)
    else ButtonsBody(h, running, activity, panel, text, ::send, ::key)
    OutlinedButton(onClick = { showAll = true }, modifier = Modifier.fillMaxWidth()) {
        Icon(Icons.Default.List, null, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Alle Geräte und Befehle")
    }
    if (showAll) SofabatonAllCommands(h, running, power, panel, text, onClose = { showAll = false },
        onSend = { id, label -> send(id, label) },
        onPower = { id, name, on -> power[id] = on; send(id, if (on) "$name ein" else "$name aus", on) },
        onReload = { client.setState(serverUrl, "${h.id}.refresh", true) { _, _ -> }; SofabatonHubCache.searched = false; reloadToken++; showAll = false })
}

/** Schluckt den Rest eines Scrollvorgangs, damit eine innere Liste die Seite nicht mitzieht. */
private object StopOverscroll : androidx.compose.ui.input.nestedscroll.NestedScrollConnection {
    override fun onPostScroll(consumed: androidx.compose.ui.geometry.Offset, available: androidx.compose.ui.geometry.Offset, source: androidx.compose.ui.input.nestedscroll.NestedScrollSource) = available
    override suspend fun onPostFling(consumed: androidx.compose.ui.unit.Velocity, available: androidx.compose.ui.unit.Velocity) = available
}

/** Fernbedienung als Bild: dunkles Gehäuse, oben ein scrollbares Display, darunter echte Tasten. */
@Composable
private fun RemoteBody(h: SbHub, running: String?, activity: SbActivity?, send: (String, String, Boolean) -> Unit, key: (String) -> () -> Unit) {
    val body = androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color(0xFF3A3F47), Color(0xFF202328)))
    val keyColor = Color(0xFF2C3036)
    val keyText = Color(0xFFE3E7EC)
    var displayTab by remember(running) { mutableIntStateOf(if (activity != null && (activity.favorites + activity.macros).isNotEmpty()) 1 else 0) }

    @Composable
    fun RKey(k: String, size: androidx.compose.ui.unit.Dp = 48.dp, color: Color = keyColor) {
        val sk = SB_KEYS[k] ?: return
        val enabled = k in h.remoteKeys
        Box(
            Modifier.size(size).clip(CircleShape).background(color.copy(alpha = if (enabled) 1f else 0.4f))
                .border(1.dp, Color.White.copy(alpha = 0.08f), CircleShape).clickable(enabled = enabled, onClick = key(k)),
            contentAlignment = Alignment.Center
        ) {
            if (sk.icon != null) Icon(sk.icon, contentDescription = sk.label, tint = keyText.copy(alpha = if (enabled) 1f else 0.4f), modifier = Modifier.size(22.dp))
            else Text(sk.label, color = keyText, fontWeight = FontWeight.Bold, fontSize = 15.sp)
        }
    }

    @Composable
    fun Rocker(up: String, down: String, label: String) {
        Column(
            Modifier.width(52.dp).clip(RoundedCornerShape(26.dp)).background(keyColor).border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(26.dp)),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            listOf(up, "", down).forEach { k ->
                if (k.isEmpty()) Text(label, color = keyText.copy(alpha = 0.6f), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                else {
                    val sk = SB_KEYS.getValue(k)
                    val enabled = k in h.remoteKeys
                    Box(Modifier.fillMaxWidth().height(50.dp).clickable(enabled = enabled, onClick = key(k)), contentAlignment = Alignment.Center) {
                        Icon(sk.icon!!, contentDescription = sk.label, tint = keyText.copy(alpha = if (enabled) 1f else 0.4f))
                    }
                }
            }
        }
    }

    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Column(
            Modifier.widthIn(max = 290.dp).fillMaxWidth()
                .clip(RoundedCornerShape(topStart = 44.dp, topEnd = 44.dp, bottomStart = 64.dp, bottomEnd = 64.dp))
                .background(body).padding(horizontal = 18.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Display: spiegelt, was die Fernbedienung zeigt – Aktivitäten oder die Favoriten der laufenden Aktivität.
            Column(
                Modifier.fillMaxWidth().height(210.dp).clip(RoundedCornerShape(16.dp)).background(Color(0xFF0B0D10))
                    .border(2.dp, Color(0xFF4A5059), RoundedCornerShape(16.dp)).padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(running ?: "Alles aus", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Text(java.time.LocalTime.now().format(java.time.format.DateTimeFormatter.ofPattern("HH:mm")), color = Color(0xFF8A939E), fontSize = 11.sp)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("Aktivitäten", "Favoriten").forEachIndexed { i, label ->
                        val sel = displayTab == i
                        Text(label, color = if (sel) Color.White else Color(0xFF8A939E), fontSize = 12.sp, fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal,
                            modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(if (sel) Blue else Color.Transparent).clickable { displayTab = i }.padding(horizontal = 8.dp, vertical = 3.dp))
                    }
                }
                // Seit 1.49.0: Am Ende des Displays nicht die ganze Seite weiterscrollen.
                Column(Modifier.fillMaxWidth().weight(1f).nestedScroll(StopOverscroll).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    @Composable
                    fun Line(label: String, active: Boolean, icon: ImageVector?, onClick: () -> Unit) {
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(if (active) Blue.copy(alpha = 0.35f) else Color(0xFF181C21)).clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (icon != null) Icon(icon, null, tint = if (active) Color.White else Color(0xFF8A939E), modifier = Modifier.size(16.dp))
                            Text(label, color = Color.White, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    if (displayTab == 0) {
                        if (h.activities.isEmpty()) Text("Keine Aktivitäten", color = Color(0xFF8A939E), fontSize = 12.sp)
                        h.activities.forEach { a -> val active = a.name == running; Line(a.name, active, if (active) Icons.Default.PlayArrow else null) { if (!active) send(a.activeId, a.name, true) } }
                    } else {
                        val favs = activity?.let { it.favorites + it.macros }.orEmpty()
                        if (activity == null) Text("Keine Aktivität aktiv", color = Color(0xFF8A939E), fontSize = 12.sp)
                        else if (favs.isEmpty()) Text("Keine Favoriten für ${activity.name}", color = Color(0xFF8A939E), fontSize = 12.sp)
                        favs.forEach { b -> Line(b.name, false, Icons.Default.Star) { send(b.id, b.name, true) } }
                    }
                }
            }
            // Oben wie auf der X1S: Pfeil = im Display zurück (kein Hub-Befehl), Power = alles aus.
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(48.dp).clip(CircleShape).background(keyColor).border(1.dp, Color.White.copy(alpha = 0.08f), CircleShape).clickable { displayTab = 0 },
                    contentAlignment = Alignment.Center
                ) { Icon(Icons.Default.Undo, contentDescription = "Im Display zurück", tint = keyText) }
                Box(
                    Modifier.size(48.dp).clip(CircleShape).background(Color(0xFF8E1F1F)).clickable { send("${h.id}.allOff", "Alles aus", true) },
                    contentAlignment = Alignment.Center
                ) { Icon(Icons.Default.PowerSettingsNew, contentDescription = "Alles aus", tint = Color.White) }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) { RKey("back"); RKey("home"); RKey("menu"); RKey("mute") }
            // Steuerkreuz mit OK in der Mitte.
            Box(Modifier.size(184.dp).clip(CircleShape).background(keyColor).border(1.dp, Color.White.copy(alpha = 0.08f), CircleShape)) {
                @Composable
                fun Arrow(k: String, align: Alignment) {
                    val sk = SB_KEYS.getValue(k)
                    val enabled = k in h.remoteKeys
                    Box(Modifier.align(align).size(60.dp).clip(CircleShape).clickable(enabled = enabled, onClick = key(k)), contentAlignment = Alignment.Center) {
                        Icon(sk.icon!!, contentDescription = sk.label, tint = keyText.copy(alpha = if (enabled) 1f else 0.4f), modifier = Modifier.size(30.dp))
                    }
                }
                Arrow("up", Alignment.TopCenter); Arrow("down", Alignment.BottomCenter); Arrow("left", Alignment.CenterStart); Arrow("right", Alignment.CenterEnd)
                Box(Modifier.align(Alignment.Center)) { RKey("ok", size = 66.dp, color = Color(0xFF3B424B)) }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Rocker("volumeUp", "volumeDown", "VOL")
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    RKey("playPause")
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { RKey("rewind", 42.dp); RKey("forward", 42.dp) }
                }
                Rocker("channelUp", "channelDown", "CH")
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                SB_COLOR_KEYS.forEach { (k, label, c) ->
                    val enabled = k in h.remoteKeys
                    Box(Modifier.size(width = 46.dp, height = 18.dp).clip(RoundedCornerShape(9.dp)).background(c.copy(alpha = if (enabled) 1f else 0.35f)).clickable(enabled = enabled) { send("${h.id}.remote.$k", label, true) })
                }
            }
        }
    }
}

/** Ohne Bild: Aktivitäten, Tasten und Favoriten als Knöpfe. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun ButtonsBody(h: SbHub, running: String?, activity: SbActivity?, panel: Color, text: Color, send: (String, String, Boolean) -> Unit, key: (String) -> () -> Unit) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val soft = Blue.copy(alpha = if (panel == Color.White) 0.10f else 0.22f)
    @Composable
    fun K(k: String, size: androidx.compose.ui.unit.Dp = 50.dp) {
        val sk = SB_KEYS[k] ?: return
        val enabled = k in h.remoteKeys
        Box(Modifier.size(size).clip(CircleShape).background(Blue.copy(alpha = if (panel == Color.White) 0.13f else 0.26f)).clickable(enabled = enabled, onClick = key(k)), contentAlignment = Alignment.Center) {
            if (sk.icon != null) Icon(sk.icon, contentDescription = sk.label, tint = Blue.copy(alpha = if (enabled) 1f else 0.35f), modifier = Modifier.size(24.dp))
            else Text(sk.label, color = Blue, fontWeight = FontWeight.Bold, fontSize = 14.sp)
        }
    }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(soft).padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Läuft gerade", color = muted, fontSize = 12.sp)
                Text(running ?: "Alles aus", color = text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            }
        }
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            h.activities.forEach { a ->
                val active = a.name == running
                FilterChip(selected = active, onClick = { if (!active) send(a.activeId, a.name, true) }, label = { Text(a.name) },
                    leadingIcon = if (active) ({ Icon(Icons.Default.PlayArrow, null, modifier = Modifier.size(16.dp)) }) else null)
            }
        }
    }
    // Seit 1.49.0 immer sichtbar (auch bei „Alles aus“), mit Power-Taste wie auf der Fernbedienung.
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(panel).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Box(Modifier.size(50.dp).clip(CircleShape).background(Color(0xFFD62828).copy(alpha = if (panel == Color.White) 0.14f else 0.30f)).clickable { send("${h.id}.allOff", "Alles aus", true) }, contentAlignment = Alignment.Center) {
                Icon(Icons.Default.PowerSettingsNew, contentDescription = "Alles aus", tint = Color(0xFFD62828), modifier = Modifier.size(24.dp))
            }
            K("mute")
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.CenterHorizontally) { K("volumeUp"); Text("Ton", color = muted, fontSize = 11.sp); K("volumeDown") }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                K("up"); Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { K("left"); K("ok", 56.dp); K("right") }; K("down")
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.CenterHorizontally) { K("channelUp"); Text("Kanal", color = muted, fontSize = 11.sp); K("channelDown") }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) { K("back"); K("home"); K("menu") }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) { K("rewind"); K("playPause"); K("forward") }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            SB_COLOR_KEYS.forEach { (k, label, c) ->
                Box(Modifier.size(width = 56.dp, height = 22.dp).clip(RoundedCornerShape(11.dp)).background(c.copy(alpha = if (k in h.remoteKeys) 1f else 0.35f)).clickable(enabled = k in h.remoteKeys) { send("${h.id}.remote.$k", label, true) })
            }
        }
    }
    val favs = activity?.let { it.favorites + it.macros }.orEmpty()
    if (favs.isNotEmpty()) {
        Text("Favoriten", color = muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            favs.forEach { b -> OutlinedButton(onClick = { send(b.id, b.name, true) }) { Text(b.name, maxLines = 1) } }
        }
    }
}

/** Selten gebrauchte Befehle: alle Geräte mit Ein/Aus und jedem gelernten Befehl, durchsuchbar. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun SofabatonAllCommands(
    h: SbHub, running: String?, power: Map<String, Boolean>, panel: Color, text: Color, onClose: () -> Unit,
    onSend: (String, String) -> Unit, onPower: (String, String, Boolean) -> Unit, onReload: () -> Unit
) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    var query by remember { mutableStateOf("") }
    var expanded by remember { mutableStateOf<String?>(null) }
    val q = query.trim().lowercase()
    HomePilotFullScreenPage(title = "Alle Befehle", onClose = onClose, actions = {
        IconButton(onClick = onReload) { Icon(Icons.Default.Refresh, contentDescription = "Neu laden", tint = Blue) }
    }) {
        OutlinedTextField(value = query, onValueChange = { query = it }, label = { Text("Befehl suchen") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            leadingIcon = { Icon(Icons.Default.Search, null) },
            trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Default.Close, contentDescription = "Leeren") } })
        @Composable
        fun Group(key: String, title: String, subtitle: String, buttons: List<SbButton>, powerId: String? = null, powerWritable: Boolean = false) {
            val shown = if (q.isEmpty() || title.lowercase().contains(q)) buttons else buttons.filter { it.name.lowercase().contains(q) }
            if (q.isNotEmpty() && shown.isEmpty() && !title.lowercase().contains(q)) return
            val open = expanded == key || (q.isNotEmpty() && shown.isNotEmpty())
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Blue.copy(alpha = if (panel == Color.White) 0.08f else 0.18f)).padding(horizontal = 12.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(Modifier.fillMaxWidth().clickable(enabled = shown.isNotEmpty()) { expanded = if (expanded == key) null else key }, verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
                        Text(title, color = text, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        Text(subtitle, color = muted, fontSize = 11.sp)
                    }
                    powerId?.let { pid -> Switch(checked = power[pid] == true, enabled = powerWritable, onCheckedChange = { onPower(pid, title, it) }) }
                    if (shown.isNotEmpty()) Icon(if (open) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null, tint = Blue)
                }
                if (open) androidx.compose.foundation.layout.FlowRow(Modifier.padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    shown.forEach { c -> OutlinedButton(onClick = { onSend(c.id, "$title: ${c.name}") }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) { Text(c.name, fontSize = 12.sp, maxLines = 1) } }
                }
            }
        }
        if (h.activities.any { (it.favorites + it.macros).isNotEmpty() }) Text("Aktivitäten", color = muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        h.activities.filter { (it.favorites + it.macros).isNotEmpty() }.forEach { a ->
            Group("a:${a.name}", a.name, (if (a.name == running) "Läuft · " else "") + "${a.favorites.size} Favoriten, ${a.macros.size} Makros", a.favorites + a.macros)
        }
        if (h.devices.isNotEmpty()) Text("Geräte", color = muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        h.devices.forEach { d -> Group("d:${d.name}", d.name, "${d.commands.size} Befehle", d.commands, d.powerId, d.powerWritable) }
        if (q.isEmpty()) OutlinedButton(onClick = { onSend("${h.id}.findRemote", "Fernbedienung piept") }, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Default.NotificationsActive, null, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Fernbedienung suchen (piept)")
        }
    }
}

// --- Heizung: tekmar-Fußbodenheizung über das Skript tekmar-tav.js ---

private val TEKMAR_MODES = mapOf(0 to "Frostschutz", 1 to "Reduziert", 2 to "Normal", 3 to "Komfort", 4 to "Zeitprogramm")
private val TEKMAR_MODE_ICONS = mapOf(0 to Icons.Default.AcUnit, 1 to Icons.Default.TrendingDown, 2 to Icons.Default.Thermostat, 3 to Icons.Default.Whatshot, 4 to Icons.Default.Schedule)

@Composable
private fun HeatingScreen(serverUrl: String, connected: Boolean, client: IoBrokerClient, panel: Color, text: Color) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val red = Color(0xFFD62828)
    var mode by remember { mutableStateOf(client.cachedNumber("$TEKMAR.betriebsart")?.toInt()) }
    var level by remember { mutableStateOf(client.cachedNumber("$TEKMAR.komfortlevel")?.toInt()) }
    var online by remember { mutableStateOf<Boolean?>(null) }
    var updated by remember { mutableStateOf<Double?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var loaded by remember { mutableStateOf(false) }
    var missing by remember { mutableStateOf(false) }
    var feedback by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    var levelJob by remember { mutableStateOf<Job?>(null) }
    var readToken by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()

    fun read() {
        client.getNumericState(serverUrl, "$TEKMAR.betriebsart") { v -> mode = v?.toInt(); missing = v == null; loaded = true }
        client.getNumericState(serverUrl, "$TEKMAR.komfortlevel") { v -> if (levelJob?.isActive != true) level = v?.toInt() }
        client.getState(serverUrl, "$TEKMAR.info.connection") { v, _ -> online = v }
        client.getNumericState(serverUrl, "$TEKMAR.info.letzteAktualisierung") { updated = it }
        client.getTextState(serverUrl, "$TEKMAR.info.fehler") { error = it }
    }
    /** Das Skript schickt den Wert ans Portal und liest danach neu; deshalb zweimal nachlesen. */
    fun readSoon() = scope.launch { delay(4_000); read(); delay(8_000); read() }
    fun write(id: String, value: Double, label: String) {
        client.setNumericState(serverUrl, id, value) { ok, message ->
            feedback = (if (ok) "$label gesendet" else message) to ok
            scope.launch { delay(3_000); feedback = null }
            if (ok) readSoon()
        }
    }
    // Nur ioBroker lesen (das Skript fragt das Portal selbst ab): beim Öffnen und jede Minute, solange die Seite offen ist.
    LaunchedEffect(serverUrl, connected, readToken) {
        if (!connected) return@LaunchedEffect
        while (true) { read(); delay(60_000) }
    }

    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Heizung", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = text, modifier = Modifier.weight(1f))
        if (connected && !missing) IconButton(onClick = {
            client.setState(serverUrl, "$TEKMAR.aktualisieren", true) { ok, message -> feedback = (if (ok) "Wird aktualisiert …" else message) to ok; if (ok) readSoon() }
        }) { Icon(Icons.Default.Refresh, contentDescription = "Aktualisieren", tint = Blue) }
    }
    when {
        !connected -> { Text("Bitte zuerst die ioBroker-Verbindung herstellen.", color = muted); return }
        !loaded -> { Text("Heizung wird geladen …", color = muted); return }
        missing -> { Text("Keine Heizungsdaten in ioBroker gefunden ($TEKMAR). Das Skript tekmar-tav.js muss im JavaScript-Adapter laufen.", color = muted); return }
    }
    val status = buildString {
        append(if (online == false) "Portal nicht erreichbar" else "Portal verbunden")
        updated?.takeIf { it > 0 }?.let { ms ->
            val t = java.time.Instant.ofEpochMilli(ms.toLong()).atZone(java.time.ZoneId.systemDefault())
            val today = t.toLocalDate() == java.time.LocalDate.now()
            append(" · Stand ").append(t.format(java.time.format.DateTimeFormatter.ofPattern(if (today) "HH:mm" else "dd.MM. HH:mm")))
        }
    }
    Text(status, color = if (online == false) red else muted, fontSize = 12.sp)
    if (online == false) error?.let { Text(it, color = red, fontSize = 12.sp) }
    feedback?.let { (msg, ok) -> Text(msg, color = if (ok) Green else red, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }

    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(panel).padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Betriebsart", color = text, fontWeight = FontWeight.Bold, fontSize = 15.sp)
        TEKMAR_MODES.forEach { (value, label) ->
            val selected = mode == value
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                    .background(if (selected) Blue.copy(alpha = if (panel == Color.White) 0.14f else 0.30f) else Color.Transparent)
                    .clickable(enabled = !selected) { mode = value; write("$TEKMAR.betriebsart", value.toDouble(), label) }
                    .padding(horizontal = 10.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(TEKMAR_MODE_ICONS.getValue(value), null, tint = if (selected) Blue else muted, modifier = Modifier.size(22.dp))
                Text(label, color = text, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal, modifier = Modifier.weight(1f))
                if (selected) Icon(Icons.Default.Check, null, tint = Blue)
            }
        }
    }

    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(panel).padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Komfortstufe", color = text, fontWeight = FontWeight.Bold, fontSize = 15.sp)
        val l = level ?: 0
        // Mehrfaches Tippen wird gesammelt und erst nach einer kurzen Pause einmal ans Portal geschickt.
        fun change(next: Int) {
            level = next.coerceIn(-3, 3)
            levelJob?.cancel()
            levelJob = scope.launch { delay(1_500); write("$TEKMAR.komfortlevel", (level ?: 0).toDouble(), "Komfortstufe ${tekmarLevelLabel(level ?: 0)}") }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            FilledTonalIconButton(onClick = { change(l - 1) }, enabled = level != null && l > -3, modifier = Modifier.size(52.dp)) { Icon(Icons.Default.Remove, contentDescription = "Kühler") }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(level?.let { tekmarLevelLabel(it) } ?: "–", color = text, fontSize = 34.sp, fontWeight = FontWeight.Bold)
                Text(when { l < 0 -> "kühler"; l > 0 -> "wärmer"; else -> "neutral" }, color = muted, fontSize = 12.sp)
            }
            FilledTonalIconButton(onClick = { change(l + 1) }, enabled = level != null && l < 3, modifier = Modifier.size(52.dp)) { Icon(Icons.Default.Add, contentDescription = "Wärmer") }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            (-3..3).forEach { v ->
                val c = when { v < 0 -> Color(0xFF3B82C4); v > 0 -> Color(0xFFE0663A); else -> Color(0xFF9AA5B1) }
                Box(Modifier.weight(1f).height(8.dp).clip(RoundedCornerShape(4.dp)).background(if (level != null && ((v <= l && v >= 0 && l >= 0) || (v >= l && v <= 0 && l <= 0))) c else c.copy(alpha = 0.18f)).clickable(enabled = level != null) { change(v) })
            }
        }
    }
}

private fun tekmarLevelLabel(v: Int) = if (v > 0) "+$v" else v.toString()

// ---------------------------------------------------------------------------------------------
// Sprachsteuerung (seit 1.48.0): Mikrofon im Kopfbereich und Homescreen-Widget. Kein Dauerzuhören.
// Erkennung über die Android-Spracherkennung, Auswertung und Ausführung hier in der App.
// ---------------------------------------------------------------------------------------------

internal const val ACTION_VOICE = "de.homepilot.app.VOICE"

/** Startwünsche für die Spracheingabe (Mikrofon oben oder Widget). */
internal object VoiceLaunch {
    val requests = kotlinx.coroutines.flow.MutableStateFlow(0)
    var handled = 0
    fun request() { requests.value = requests.value + 1 }
    /** Aus MainActivity (onCreate/onNewIntent): App wurde über das Widget geöffnet. */
    fun handleIntent(intent: Intent?) {
        if (intent?.action != ACTION_VOICE) return
        intent.action = null
        request()
    }
}

/** Was die Sprachbefehle brauchen; Getter, damit nach dem Warten auf die Verbindung aktuelle Werte gelesen werden. */
private class VoiceEnv(
    val context: Context,
    val client: IoBrokerClient,
    val serverUrl: () -> String,
    val connected: () -> Boolean,
    val lights: () -> List<DeviceItem>,
    val devices: () -> List<DeviceItem>,
    val heatingAllowed: () -> Boolean,
    val flood: () -> Pair<Boolean, Boolean>,
    val weatherCity: () -> String,
    /** Schalten; mit dem dritten Wert true wie der Schalter der App inkl. „Helligkeit beim Einschalten“. */
    val toggle: (DeviceItem, Boolean, Boolean) -> Unit,
    val setNumeric: (DeviceItem, String, Double) -> Unit,
    val navigate: (Tab, String?) -> Unit,
    val confirm: (String, String, () -> Unit) -> Unit,
    /** Schließt eine offene Sicherheitsfrage (nach Antwort per Sprache). */
    val closeConfirm: () -> Unit = {},
    /** Nicht verstandener Satz (alle Erkennungsvarianten) für die Liste „Nicht verstanden“. */
    val onMiss: (List<String>) -> Unit = {},
    /** Raum für „Licht …“ ohne Raumangabe (seit 1.52.0, Vorgabe Wohnzimmer). */
    val defaultRoom: () -> String = { "Wohnzimmer" }
)

/**
 * Antwort auf einen Sprachbefehl. Mit [followUp] ist es eine Rückfrage: sie wird vorgelesen, danach hört
 * HomePilot einmal von selbst zu und gibt die Antwort an [followUp] (seit 1.50.0).
 */
private data class VoiceReply(val text: String, val ok: Boolean = true, val speak: Boolean = false, val long: Boolean = false,
    val followUp: (suspend (List<String>) -> VoiceReply)? = null,
    /** Bei der Antwort auf [followUp] Sprechpausen zulassen (seit 1.60.0). */
    val patient: Boolean = false)

private fun voiceYes(answers: List<String>): Boolean? {
    for (a in answers.map { voiceNorm(it) }) {
        if (voiceHas(a, "nein", "nicht", "abbrechen", "stopp", "lieber nicht")) return false
        if (voiceHas(a, "ja", "jawohl", "genau", "okay", "ok", "mach", "los", "bitte", "klar", "sicher")) return true
    }
    return null
}

// --- kleine Hilfen: ioBroker-Rückrufe als suspend mit Zeitlimit ---
private suspend fun <T> voiceAwait(block: ((T) -> Unit) -> Unit): T? = kotlinx.coroutines.withTimeoutOrNull(6_000) {
    kotlinx.coroutines.suspendCancellableCoroutine { c -> block { v -> if (c.isActive) c.resumeWith(Result.success(v)) } }
}
private suspend fun VoiceEnv.text(id: String): String? = voiceAwait<String?> { done -> client.getTextState(serverUrl(), id) { done(it) } }
private suspend fun VoiceEnv.num(id: String): Double? = voiceAwait<Double?> { done -> client.getNumericState(serverUrl(), id) { done(it) } }
private suspend fun VoiceEnv.bool(id: String): Boolean? = voiceAwait<Boolean?> { done -> client.getState(serverUrl(), id) { v, _ -> done(v) } }
private suspend fun VoiceEnv.setBool(id: String, value: Boolean = true): Boolean = voiceAwait<Boolean> { done -> client.setState(serverUrl(), id, value) { ok, _ -> done(ok) } } == true
private suspend fun VoiceEnv.setNum(id: String, value: Double): Boolean = voiceAwait<Boolean> { done -> client.setNumericState(serverUrl(), id, value) { ok, _ -> done(ok) } } == true
private suspend fun VoiceEnv.setText(id: String, value: String): Boolean = voiceAwait<Boolean> { done -> client.setTextState(serverUrl(), id, value) { ok, _ -> done(ok) } } == true


private fun voiceWords(cmd: String) = cmd.split(" ").filter { it.isNotBlank() }

private fun levenshtein(a: String, b: String): Int {
    if (a == b) return 0
    val prev = IntArray(b.length + 1) { it }
    for (i in a.indices) {
        var last = prev[0]; prev[0] = i + 1
        for (j in b.indices) {
            val tmp = prev[j + 1]
            prev[j + 1] = minOf(prev[j + 1] + 1, prev[j] + 1, last + if (a[i] == b[j]) 0 else 1)
            last = tmp
        }
    }
    return prev[b.length]
}

/** Wie gut ein Name im Befehl vorkommt: 0 = gar nicht; ganze Übereinstimmung zählt doppelt. */
private fun voiceNameScore(cmd: String, name: String): Int {
    val n = voiceNorm(name)
    if (n.isBlank()) return 0
    if (" $cmd ".contains(" $n ")) return n.length * 2
    if (!n.contains(' ') && n.length >= 5 && " $cmd ".contains(" ${n}s ")) return n.length * 2
    val words = voiceWords(cmd)
    val tokens = voiceWords(n).filter { it.length >= 2 }
    if (tokens.isEmpty()) return 0
    val all = tokens.all { t -> words.any { w -> w == t || (t.length >= 5 && levenshtein(w, t) <= 1) || (t.length >= 4 && w.startsWith(t) && w.length - t.length <= 2) } }
    if (all) return n.length
    // Zusammengesetzte Namen: „Wohnzimmerlicht“ im Befehl als „wohnzimmer licht“.
    val joined = cmd.replace(" ", "")
    if (n.length >= 6 && joined.contains(n.replace(" ", ""))) return n.length
    return 0
}

private fun <T> voiceBest(cmd: String, items: List<T>, name: (T) -> String, bonus: (T) -> Int = { 0 }): T? =
    items.map { it to voiceNameScore(cmd, name(it)) }.filter { it.second > 0 }.maxByOrNull { it.second * 10 + bonus(it.first) }?.first

private fun voiceHas(cmd: String, vararg words: String) = words.any { w -> " $cmd ".contains(" $w ") }
private fun voiceHasPrefix(cmd: String, vararg prefixes: String) = voiceWords(cmd).any { w -> prefixes.any { w.startsWith(it) } }

private fun voiceOn(cmd: String): Boolean? = when {
    voiceHas(cmd, "aus", "ausschalten", "ausmachen", "abschalten", "abstellen") -> false
    voiceHas(cmd, "an", "ein", "einschalten", "anschalten", "anmachen", "anstellen") -> true
    else -> null
}

/** Fragen erkennt man am Anfang; dann wird nichts geschaltet. */
private fun voiceIsQuestion(cmd: String): Boolean {
    val first = voiceWords(cmd).firstOrNull() ?: return false
    return first in setOf("ist", "sind", "welche", "welcher", "welches", "wie", "was", "wann", "wo", "läuft", "hat", "gibt", "brennt", "brennen", "zeig", "lies", "sag")
}

private fun voiceColor(cmd: String): LightColorPreset? {
    val alias = mapOf("lila" to "violett", "rosa" to "pink", "magenta" to "pink", "hellblau" to "türkis", "cyan" to "türkis", "neutralweiß" to "weiß", "neutral" to "weiß")
    val words = voiceWords(cmd).map { alias[it] ?: it }
    return lightColorPresets.firstOrNull { p -> voiceNorm(p.name) in words }
}

private fun voicePercent(cmd: String): Int? {
    Regex("(\\d{1,3}) prozent").find(cmd)?.let { return it.groupValues[1].toInt().coerceIn(0, 100) }
    val words = voiceWords(cmd)
    val i = words.indexOf("prozent")
    if (i > 0) VOICE_NUMBER_WORDS[words[i - 1]]?.let { return it.coerceIn(0, 100) }
    return null
}


/** Spricht Zahlen mit Dezimalkomma. */
private fun voiceFmt(v: Double, digits: Int = 0) = String.format(java.util.Locale.GERMANY, "%.${digits}f", v)

private fun voiceListText(items: List<String>): String = when (items.size) {
    0 -> ""
    1 -> items[0]
    else -> items.dropLast(1).joinToString(", ") + " und " + items.last()
}

/** Probiert die Erkennungsvarianten nacheinander, bis eine verstanden wird. */
private suspend fun runVoiceCommand(alternatives: List<String>, env: VoiceEnv): VoiceReply {
    val candidates = alternatives.map { it to voiceNorm(it) }.filter { it.second.isNotBlank() }.distinctBy { it.second }
    if (candidates.isEmpty()) return VoiceReply("Ich habe nichts verstanden.", ok = false, speak = true)
    // Nach dem Start über das Widget ist die Verbindung oft noch nicht da.
    var waited = 0
    while (!env.connected() && waited < 10_000) { delay(250); waited += 250 }
    for ((raw, cmd) in candidates) {
        val reply = try { handleVoiceCommand(cmd, raw, env) } catch (e: Exception) { VoiceReply("Fehler: ${e.message ?: e.javaClass.simpleName}", ok = false) }
        if (reply != null) return reply
    }
    env.onMiss(alternatives)
    return VoiceReply("Das habe ich nicht verstanden: „${alternatives.first()}“.", ok = false, speak = true)
}

private suspend fun handleVoiceCommand(cmd: String, raw: String, env: VoiceEnv): VoiceReply? {
    val question = voiceIsQuestion(cmd)
    voiceHelp(cmd, env)?.let { return it }
    voiceNavigation(cmd, env)?.let { return it }
    voiceTodoAdd(cmd, raw, env)?.let { return it }
    voiceTodo(cmd, raw, env)?.let { return it }
    voiceHeating(cmd, env)?.let { return it }
    voiceAir(cmd, env)?.let { return it }
    if (!question) voiceSwitch(cmd, env)?.let { return it }
    voiceFritz(cmd, env)?.let { return it }
    voiceRobot(cmd, env, question)?.let { return it }
    voicePrinter(cmd, env)?.let { return it }
    voiceRemote(cmd, env, question)?.let { return it }
    voiceSenec(cmd, env)?.let { return it }
    voicePower(cmd, env)?.let { return it }
    voiceWater(cmd, env)?.let { return it }
    voiceWeather(cmd, env)?.let { return it }
    voiceLightQuery(cmd, env)?.let { return it }
    return null
}

private fun voiceHelp(cmd: String, env: VoiceEnv): VoiceReply? {
    if (!(voiceHas(cmd, "hilfe", "sprachbefehle") || cmd.startsWith("was kannst du") || cmd.startsWith("was kann ich sagen"))) return null
    env.navigate(Tab.VOICE_HELP, null)
    return VoiceReply("Hier sind alle Sprachbefehle.")
}

/** Stimme, Tempo und Tonhöhe der Sprachausgabe (seit 1.52.0), je Handy. */
internal object VoiceSpeech {
    const val DEFAULT_RATE = 1.15f
    const val DEFAULT_PITCH = 1.0f
    private fun prefs(context: Context) = context.getSharedPreferences("homepilot", Context.MODE_PRIVATE)
    fun voiceName(context: Context): String? = prefs(context).getString("ttsVoice", null)
    fun rate(context: Context) = prefs(context).getFloat("ttsRate", DEFAULT_RATE)
    fun pitch(context: Context) = prefs(context).getFloat("ttsPitch", DEFAULT_PITCH)
    fun save(context: Context, voice: String?, rate: Float, pitch: Float) {
        prefs(context).edit().putString("ttsVoice", voice).putFloat("ttsRate", rate).putFloat("ttsPitch", pitch).apply()
    }
    fun apply(tts: android.speech.tts.TextToSpeech, context: Context, voice: String? = voiceName(context), rate: Float = rate(context), pitch: Float = pitch(context)) {
        runCatching {
            tts.language = java.util.Locale.GERMANY
            if (voice != null) tts.voices?.firstOrNull { it.name == voice }?.let { tts.voice = it }
            tts.setSpeechRate(rate)
            tts.setPitch(pitch)
        }
    }
    /** Deutsche Stimmen des Handys, auf dem Gerät vorhandene zuerst. */
    fun germanVoices(tts: android.speech.tts.TextToSpeech): List<android.speech.tts.Voice> = runCatching {
        tts.voices.orEmpty().filter { it.locale.language == "de" && !it.features.orEmpty().contains(android.speech.tts.TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED) }
            .sortedWith(compareBy({ it.isNetworkConnectionRequired }, { it.locale.country != "DE" }, { it.name }))
    }.getOrDefault(emptyList())
}

/** Eine Stimme in der Auswahl: [local] liegt auf dem Handy, [network] ist dieselbe Stimme in besserer Qualität über das Internet. */
internal data class VoiceOption(val code: String, val country: String, val local: String?, val network: String?)

/** Verweis-Eintrag von Google (z. B. „de-DE-language“): keine eigene Stimme, sondern die Standardstimme. */
internal fun isVoiceAlias(name: String) = name.endsWith("-language", ignoreCase = true)

internal fun voiceCode(name: String) = name.substringAfter("-x-", "").substringBefore("-").ifBlank { name.takeLast(12) }

/** Fasst (Name, Land, braucht Internet) zu einer Zeile je Stimme zusammen, ohne Verweis-Einträge. */
internal fun groupVoices(voices: List<Triple<String, String, Boolean>>): List<VoiceOption> =
    voices.filterNot { isVoiceAlias(it.first) }
        .groupBy { it.first.removeSuffix("-local").removeSuffix("-network") }
        .map { (_, same) ->
            VoiceOption(voiceCode(same.first().first), same.first().second,
                same.firstOrNull { !it.third }?.first, same.firstOrNull { it.third }?.first)
        }
        .sortedWith(compareBy({ it.local == null }, { it.country != "DE" }, { it.code }))

/** Inhalt des Bereichs „Stimme“ (seit 1.54.0 in Einstellungen → App). */
@Composable
private fun VoiceSettingsContent(panel: Color, text: Color) {
    val context = LocalContext.current
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    var tts by remember { mutableStateOf<android.speech.tts.TextToSpeech?>(null) }
    var ready by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var voices by remember { mutableStateOf<List<android.speech.tts.Voice>>(emptyList()) }
    // Ein früher gewählter Verweis-Eintrag ist dasselbe wie „Standard des Handys“.
    var selected by remember { mutableStateOf(VoiceSpeech.voiceName(context)?.takeUnless { isVoiceAlias(it) }) }
    var defaultVoice by remember { mutableStateOf<String?>(null) }
    val options = remember(voices) { groupVoices(voices.map { Triple(it.name, it.locale.country, it.isNetworkConnectionRequired) }) }
    var rate by remember { mutableFloatStateOf(VoiceSpeech.rate(context)) }
    var pitch by remember { mutableFloatStateOf(VoiceSpeech.pitch(context)) }
    var showAll by remember { mutableStateOf(false) }
    DisposableEffect(Unit) {
        var engine: android.speech.tts.TextToSpeech? = null
        engine = android.speech.tts.TextToSpeech(context.applicationContext) { status ->
            if (status == android.speech.tts.TextToSpeech.SUCCESS) {
                ready = true
                engine?.let {
                    voices = VoiceSpeech.germanVoices(it)
                    defaultVoice = runCatching { it.language = java.util.Locale.GERMANY; it.voice?.name }.getOrNull()
                }
            } else failed = true
        }
        tts = engine
        onDispose { engine?.stop(); engine?.shutdown() }
    }
    fun preview(voice: String?) {
        val engine = tts ?: return
        if (!ready) return
        VoiceSpeech.apply(engine, context, voice, rate, pitch)
        engine.speak("Der X1C ist in 42 Minuten fertig. Im Wohnzimmer sind zwei Lichter an.", android.speech.tts.TextToSpeech.QUEUE_FLUSH, null, "homepilot-preview")
    }
    fun store() = VoiceSpeech.save(context, selected, rate, pitch)

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        when {
            failed -> Text("Keine Sprachausgabe auf diesem Handy gefunden.", color = muted, fontSize = 12.sp)
            !ready -> Text("Stimmen werden geladen …", color = muted, fontSize = 12.sp)
            else -> {
                @Composable
                fun VoiceRow(label: String, detail: String, value: String?, isSel: Boolean, quality: (@Composable () -> Unit)? = null) {
                    Column(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(if (isSel) Blue.copy(alpha = if (panel == Color.White) 0.12f else 0.28f) else Color.Transparent)
                            .clickable { selected = value; store(); preview(value) }.padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = isSel, onClick = { selected = value; store(); preview(value) })
                            Column(Modifier.weight(1f)) {
                                Text(label, color = text, fontWeight = if (isSel) FontWeight.Bold else FontWeight.Normal, fontSize = 14.sp)
                                if (detail.isNotBlank()) Text(detail, color = muted, fontSize = 11.sp)
                            }
                            IconButton(onClick = { preview(value) }) { Icon(Icons.Default.PlayArrow, contentDescription = "Probehören", tint = Blue) }
                        }
                        quality?.invoke()
                    }
                }
                // Meldet das Handy nur den Verweis-Eintrag, lässt sich die Stimme dahinter nicht auslesen.
                val defaultIndex = options.indexOfFirst { defaultVoice != null && (it.local == defaultVoice || it.network == defaultVoice) }
                val defaultDetail = when {
                    defaultIndex >= 0 -> "Gerade: Stimme ${defaultIndex + 1} (${options[defaultIndex].code})"
                    else -> "Wie in den Android-Einstellungen – das Handy verrät nicht, welche Stimme das ist"
                }
                VoiceRow("Standard des Handys", defaultDetail, null, selected == null)
                val shown = if (showAll) options else options.take(8)
                shown.forEachIndexed { i, option ->
                    key(option.local ?: option.network) {
                        var online by remember { mutableStateOf(option.local == null || (option.network != null && option.network == selected)) }
                        val region = when (option.country) { "DE" -> ""; "AT" -> "Österreich · "; "CH" -> "Schweiz · "; else -> option.country + " · " }
                        val value = if (online) option.network ?: option.local else option.local ?: option.network
                        VoiceRow(
                            "Stimme ${i + 1}", region + option.code + if (option.local == null) " · braucht Internet" else "", value,
                            isSel = selected != null && (selected == option.local || selected == option.network),
                            quality = if (option.local == null || option.network == null) null else ({
                                Row(Modifier.fillMaxWidth().padding(start = 48.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text("bessere Qualität (braucht Internet)", color = muted, fontSize = 11.sp, modifier = Modifier.weight(1f))
                                    Switch(checked = online, onCheckedChange = { on ->
                                        online = on
                                        val picked = if (on) option.network else option.local
                                        selected = picked; store(); preview(picked)
                                    })
                                }
                            })
                        )
                    }
                }
                if (options.size > 8) TextButton(onClick = { showAll = !showAll }) { Text(if (showAll) "Weniger" else "Alle ${options.size} Stimmen") }
                if (voices.isEmpty()) Text("Keine deutschen Stimmen installiert.", color = muted, fontSize = 12.sp)
                Text("Tempo: ${voiceFmt(rate.toDouble(), 2)}×", color = text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Slider(value = rate, onValueChange = { rate = (it * 20).roundToInt() / 20f }, valueRange = 0.7f..1.8f, onValueChangeFinished = { store(); preview(selected) })
                Text("Tonhöhe: ${voiceFmt(pitch.toDouble(), 2)}", color = text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Slider(value = pitch, onValueChange = { pitch = (it * 20).roundToInt() / 20f }, valueRange = 0.6f..1.6f, onValueChangeFinished = { store(); preview(selected) })
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { rate = VoiceSpeech.DEFAULT_RATE; pitch = VoiceSpeech.DEFAULT_PITCH; store(); preview(selected) }) { Text("Zurücksetzen") }
                    OutlinedButton(onClick = {
                        runCatching { context.startActivity(Intent("com.android.settings.TTS_SETTINGS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                    }) { Text("Mehr Stimmen") }
                }
                Text("Mehr Stimmen: in der Android-Sprachausgabe (z. B. Google) weitere deutsche Stimmen installieren.", color = muted, fontSize = 11.sp)
            }
        }
    }
}

/** Liste der Sprachbefehle für die Seite „Sprachbefehle“; bei neuen Befehlen hier ergänzen. */
private data class VoiceHelpSection(val title: String, val icon: ImageVector, val note: String, val examples: List<String>, val adminOnly: Boolean = false)

private val VOICE_HELP = listOf(
    VoiceHelpSection("Licht und Geräte", Icons.Default.Lightbulb,
        "Name wie in HomePilot. Raum + „Licht“ (auch „Wohnzimmerlicht“) schaltet alle Lampen im Raum, nur „Licht“ den Standardraum. „3 mal heller“ geht mehrere Schritte. Einschalten mit der eingestellten „Helligkeit beim Einschalten“; heller/dunkler in Schritten, nie unter 10 %. Farben: Warmweiß, Weiß, Kaltweiß, Rot, Orange, Gelb, Grün, Türkis, Blau, Violett, Pink.",
        listOf("Licht an", "Licht dunkler", "Wand an", "Brunnen aus", "Wohnzimmerlicht aus", "Wohnzimmerlicht 3 mal heller", "Alle Lichter aus", "Wand blau", "Schrank 50 Prozent", "Schrank heller", "Schrank dunkler")),
    VoiceHelpSection("ToDos", Icons.Default.Checklist,
        "Ohne Zusatz persönlich und „Normal“. Mit Uhrzeit gibt es eine Erinnerung zur Fälligkeit, ohne Uhrzeit ist es um 9:00 fällig. Dringlichkeit: dringend, wichtig, niedrig. Beim Ansagen sind Sprechpausen bis etwa 3 Sekunden erlaubt; Antippen der Leiste beendet sofort. Fehlt der Inhalt, fragt HomePilot nach.",
        listOf("ToDo Müll rausbringen morgen 18 Uhr", "ToDo Arzt anrufen Freitag um 10 Uhr dringend", "Gemeinsames ToDo Milch kaufen", "Erinnere mich in 2 Stunden an die Wäsche",
            "ToDo Geschenk kaufen am 20. Dezember", "Was steht auf meiner Liste?", "Müll rausbringen erledigt")),
    VoiceHelpSection("Punkte zu einem ToDo", Icons.Default.PlaylistAdd,
        "Ein Wort aus dem Namen, der Beschreibung oder den Punkten reicht. Mehrere Punkte mit „und“. Passen zwei ToDos gleich gut, fragt HomePilot nach – dann einfach antworten, ohne zu tippen.",
        listOf("Zum Einkauf noch Milch", "Zum Einkauf Milch und Butter", "Füge Schrauben zum Baumarkt hinzu", "Schreib Batterien auf die Einkaufsliste")),
    VoiceHelpSection("Zeitangaben für ToDos", Icons.Default.Schedule, "Lassen sich kombinieren, z. B. „morgen 18 Uhr“.",
        listOf("heute, morgen, übermorgen", "Montag … Sonntag", "am 24. Dezember", "18 Uhr, 18:30, um halb 7", "morgen Vormittag 10 Uhr, 7 Uhr abends", "ohne Uhrzeit: früh 8, Vormittag 10, Mittag 12, Nachmittag 15, Abend 19, Nacht 22 Uhr", "in 30 Minuten, in 2 Stunden, in 3 Tagen")),
    VoiceHelpSection("Fragen", Icons.Default.QuestionAnswer, "Die Antwort wird vorgelesen.",
        listOf("Wie lange druckt der X1C noch?", "Druckt gerade ein Drucker?", "Welche Lichter sind an?", "Ist der Brunnen an?", "Wie viel Strom gerade?",
            "Verpasste Anrufe?", "Wetter morgen?", "Wird es morgen regnen?", "Wie wird das Wetter am Samstag?", "Was läuft im Fernsehen?", "Status X20", "Ist irgendwo Wasser?", "Ist das Gästewlan an?")),
    VoiceHelpSection("Strom, PV und Hausakku", Icons.Default.SolarPower, "Werte vom SENEC-Speicher. „Heute“ kommt aus dem SENEC-Portal und ist nicht ganz minutengenau.",
        listOf("Wie voll ist der Akku?", "Was erzeugt die PV?", "Speisen wir ein?", "Wie viel kommt aus dem Netz?", "Wie viel haben wir heute erzeugt?", "Autarkie heute?", "Wie viel Strom gerade?", "Öffne Hausakku")),
    VoiceHelpSection("Saugroboter", Icons.Default.CleaningServices,
        "Unten = X20+, oben = EVE Plus. Bei einem Raum nimmt HomePilot den Roboter, der ihn kennt; kennen ihn beide oder fehlt der Raum, fragt HomePilot nach. Reinigungsart aus dem Satz: saugen, wischen/putzen, saugen und wischen, saugen vor wischen (EVE Plus nur saugen oder wischen). Ohne Art gilt die Einstellung am Roboter.",
        listOf("Oben saugen", "Unten wischen", "Küche saugen", "Wohnzimmer saugen und wischen", "Küche und Flur erst saugen, dann wischen", "Oben Bad wischen",
            "X20 zur Station", "EVE Pause", "Roboter weiter", "Status X20")),
    VoiceHelpSection("Fernbedienung", Icons.Default.SettingsRemote, "Aktivitäten mit ihrem Namen aus der Sofabaton-App.",
        listOf("Fernsehen starten", "FireTV starten", "Lauter", "3 mal leiser", "Stumm", "Pause", "Alles aus")),
    VoiceHelpSection("FRITZ!Box", Icons.Default.Router, "Vor dem Neustart kommt eine Sicherheitsfrage – „Ja“ oder „Nein“ sagen oder tippen.",
        listOf("Gästewlan an", "Gästewlan aus", "FRITZ!Box neu starten")),
    VoiceHelpSection("Luftreiniger", Icons.Default.Air, "Modi: Auto, Schlaf, Mittel, Turbo. Timer von 1 bis 12 Stunden.",
        listOf("Luftreiniger an", "Luftreiniger auf Turbo", "Luftreiniger Schlafmodus", "Luftreiniger Timer 3 Stunden", "Wie ist die Luft?", "Wie ist der Filter vom Luftreiniger?")),
    VoiceHelpSection("Heizung", Icons.Default.Thermostat, "Betriebsarten: Frostschutz, Reduziert, Normal, Komfort, Zeitprogramm. Komfortstufe −3 bis +3.",
        listOf("Heizung Komfort", "Heizung Zeitprogramm", "Heizung wärmer", "Heizung 2 kühler", "Heizung Stufe minus 1", "Wie ist die Heizung?"), adminOnly = true),
    VoiceHelpSection("Seiten öffnen", Icons.Default.OpenInNew, "Auch Räume lassen sich öffnen.",
        listOf("Öffne ToDo", "Öffne Drucker", "Öffne Fernbedienung", "Öffne FRITZ!Box", "Öffne Energie", "Öffne Hausakku", "Öffne Wohnzimmer", "Hilfe"))
)

@Composable
private fun VoiceHelpScreen(panel: Color, text: Color, heatingAllowed: Boolean, client: IoBrokerClient, connected: Boolean, isAdmin: Boolean, defaultRoom: String) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val context = LocalContext.current
    Text("Sprachbefehle", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = text)
    Text("Oben rechts aufs Mikrofon tippen oder das Widget „HomePilot Sprache“ nutzen. HomePilot hört nur zu, wenn du tippst – oder direkt nach einer Rückfrage. Die Wörter müssen nicht genau so fallen: wichtig sind Name und Aktion, Füllwörter und Reihenfolge sind egal. Fragen beginnen mit wie, was, welche, ist, sind …", color = muted, fontSize = 13.sp)
    OutlinedButton(onClick = { VoiceLaunch.request() }, modifier = Modifier.fillMaxWidth()) {
        Icon(Icons.Default.Mic, null, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Jetzt ausprobieren")
    }
    Text("Stimme und Tempo: Einstellungen → App → Stimme. „Licht an“ ohne Raum schaltet: $defaultRoom.", color = muted, fontSize = 12.sp)
    VOICE_HELP.filter { !it.adminOnly || heatingAllowed }.forEach { section ->
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(panel).padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(section.icon, null, tint = Blue, modifier = Modifier.size(20.dp))
                Text(section.title, color = text, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            }
            Text(section.note, color = muted, fontSize = 12.sp)
            section.examples.forEach { ex -> Text("„$ex“", color = text, fontSize = 14.sp) }
        }
    }
    // Nur für Admins (seit 1.50.0): nicht verstandene Sätze von allen Handys, zum Ergänzen fehlender Formulierungen.
    if (isAdmin) {
        var misses by remember { mutableStateOf<List<JSONObject>?>(null) }
        var reload by remember { mutableIntStateOf(0) }
        LaunchedEffect(connected, reload) {
            if (connected) client.getJsonState(VOICE_MISSES_ID) { json, _ ->
                val arr = json?.optJSONArray("entries") ?: JSONArray()
                misses = (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }.reversed()
            }
        }
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(panel).padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(Icons.Default.HelpOutline, null, tint = Blue, modifier = Modifier.size(20.dp))
                Text("Nicht verstanden", color = text, fontWeight = FontWeight.Bold, fontSize = 16.sp, modifier = Modifier.weight(1f))
                Text("nur Admins", color = muted, fontSize = 11.sp)
            }
            val list = misses
            when {
                list == null -> Text(if (connected) "Wird geladen …" else "Keine Verbindung zu ioBroker.", color = muted, fontSize = 12.sp)
                list.isEmpty() -> Text("Bisher alles verstanden.", color = muted, fontSize = 12.sp)
                else -> {
                    list.take(30).forEach { e ->
                        val at = java.time.Instant.ofEpochMilli(e.optLong("at")).atZone(java.time.ZoneId.systemDefault()).format(java.time.format.DateTimeFormatter.ofPattern("dd.MM. HH:mm"))
                        Text("„${e.optString("text")}“", color = text, fontSize = 14.sp)
                        Text("$at · ${e.optString("by").ifBlank { "unbekannt" }}", color = muted, fontSize = 11.sp)
                    }
                    if (list.size > 30) Text("… und ${list.size - 30} weitere (beim Teilen dabei)", color = muted, fontSize = 11.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = {
                            val body = list.joinToString("\n") { e ->
                                val alts = e.optJSONArray("alternatives")?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty().filter { it.isNotBlank() }
                                "„${e.optString("text")}“ (${e.optString("by")})" + if (alts.isEmpty()) "" else " – auch erkannt: " + alts.joinToString(" | ")
                            }
                            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "HomePilot – nicht verstandene Sprachbefehle:\n$body")
                            context.startActivity(Intent.createChooser(send, "Liste teilen"))
                        }) { Icon(Icons.Default.Share, null, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)); Text("Teilen") }
                        OutlinedButton(onClick = {
                            client.setJsonState(VOICE_MISSES_ID, JSONObject().put("entries", JSONArray())) { _, _ -> reload++ }
                        }) { Text("Leeren") }
                    }
                }
            }
        }
    }
}

// --- Seiten öffnen ---
private suspend fun voiceNavigation(cmd: String, env: VoiceEnv): VoiceReply? {
    val m = Regex("^(öffne|öffnen|zeig mir|zeige mir|zeig|zeige|geh zu|gehe zu|geh auf|wechsel zu|wechsle zu|navigiere zu)( die| den| das| der)? (.+)$").find(cmd) ?: return null
    val target = m.groupValues[3].trim()
    val map = listOf(
        listOf("startseite", "start", "zuhause", "home", "übersicht") to Tab.HOME,
        listOf("favoriten") to Tab.FAVORITES,
        listOf("drucker", "druckerseite") to Tab.BAMBU,
        listOf("todo", "todos", "todo liste", "aufgaben", "liste") to Tab.TODO,
        listOf("mehr") to Tab.MORE,
        listOf("einstellungen") to Tab.SETTINGS,
        listOf("fernbedienung", "fernseher", "tv", "sofabaton") to Tab.MEDIA,
        listOf("heizung", "fußbodenheizung") to Tab.HEATING,
        listOf("fritzbox", "anrufe", "anrufliste", "router") to Tab.FRITZBOX,
        listOf("luftreiniger", "luftfilter") to Tab.AIR,
        listOf("hausakku", "akku", "speicher", "stromspeicher") to Tab.BATTERY,
        listOf("energie", "strom", "verbrauch") to Tab.ENERGY,
        listOf("licht", "lichter", "lampen") to Tab.LIGHTS,
        listOf("geräte") to Tab.DEVICES,
        listOf("räume") to Tab.ROOMS,
        listOf("x20", "saugroboter", "xiaomi") to Tab.X20PLUS,
        listOf("roidmi", "eve", "eve plus") to Tab.ROIDMI,
        listOf("mova", "mähroboter", "mäher") to Tab.MOVA,
        listOf("sicherheit", "wassermelder") to Tab.SAFETY,
        listOf("geräteprobleme", "probleme") to Tab.DEVICE_HEALTH
    )
    map.firstOrNull { (names, _) -> names.any { target == it || target.startsWith("$it ") || target.endsWith(" $it") } }?.let { (_, tab) ->
        if (tab == Tab.HEATING && !env.heatingAllowed()) return VoiceReply("Die Heizung ist für dieses Konto nicht freigegeben.", ok = false)
        env.navigate(tab, null)
        return VoiceReply(tab.label)
    }
    val rooms = (env.lights() + env.devices()).map { it.room }.filter { it != "Nicht zugeordnet" }.distinct()
    voiceBest(target, rooms, { it })?.let { room -> env.navigate(Tab.HOME, room); return VoiceReply(room) }
    return null
}

// --- ToDos ---
private suspend fun voiceTodo(cmd: String, raw: String, env: VoiceEnv): VoiceReply? {
    val ctx = env.context
    // Abfragen
    if ((voiceHas(cmd, "todo", "todos", "aufgaben", "liste", "todo liste")) &&
        (voiceIsQuestion(cmd) || voiceHas(cmd, "vorlesen", "offen", "offene"))) {
        val open = TodoStore.entries.value.filter { !it.item.done }.sortedWith(compareBy<TodoEntry>({ it.item.dueAt ?: Long.MAX_VALUE }, { -it.item.urgency.rank }))
        if (open.isEmpty()) return VoiceReply("Keine offenen ToDos.", speak = true)
        val top = open.take(5).map { e -> e.item.title + (e.item.dueAt?.let { " (${formatTodoDue(it)})" } ?: "") }
        val head = if (open.size == 1) "1 offenes ToDo: " else "${open.size} offene ToDos: "
        return VoiceReply(head + voiceListText(top) + if (open.size > 5) " …" else "", speak = true, long = true)
    }
    // Erledigt
    val doneMatch = Regex("^(?:erledige|hake|streiche)( das todo| todo)? (.+?)( ab)?$").find(cmd)?.groupValues?.get(2)
        ?: Regex("^(?:todo )?(.+?) (?:ist )?(?:erledigt|abhaken|fertig)$").find(cmd)?.groupValues?.get(1)
    if (doneMatch != null && !voiceIsQuestion(cmd)) {
        val open = TodoStore.entries.value.filter { !it.item.done }
        val best = voiceBest(doneMatch, open, { it.item.title }) ?: open.firstOrNull { voiceNorm(it.item.title).contains(doneMatch) }
        if (best != null) {
            TodoStore.setDone(ctx, best.id, true)
            return VoiceReply("Erledigt: ${best.item.title}")
        }
        if (voiceHas(cmd, "erledigt", "erledige", "abhaken")) return VoiceReply("Kein offenes ToDo „$doneMatch“ gefunden.", ok = false)
    }
    // Anlegen (Auswertung in VoiceTodo.kt)
    val body = voiceTodoBody(cmd) ?: return null
    val remind = cmd.startsWith("erinner")
    val draft = parseVoiceTodo(body, raw, java.time.LocalDateTime.now(), shared = voiceHas(cmd, "gemeinsames", "gemeinsame", "gemeinsamen", "gemeinsam"))
    if (draft.title.isNotBlank()) return createVoiceTodo(ctx, draft, remind)
    // Ohne Inhalt nichts eintragen, sondern nachfragen; Tag und Uhrzeit bleiben erhalten (seit 1.60.0).
    return VoiceReply(if (remind) "Woran soll ich dich erinnern?" else "Wofür ist das ToDo?", speak = true, patient = true, followUp = { answers ->
        val answerRaw = answers.firstOrNull { it.isNotBlank() }.orEmpty()
        val answerCmd = voiceNorm(answerRaw)
        val answer = parseVoiceTodo(voiceTodoBody(answerCmd) ?: answerCmd, answerRaw, java.time.LocalDateTime.now(), answer = true)
        if (answer.title.isBlank() || answerCmd in setOf("abbrechen", "abbruch", "nein", "nichts", "egal", "vergiss es", "stopp", "stop"))
            VoiceReply("Kein ToDo eingetragen.", ok = false, speak = true)
        else createVoiceTodo(ctx, draft.completedBy(answer), remind)
    })
}

private fun createVoiceTodo(ctx: Context, draft: VoiceTodoDraft, remind: Boolean): VoiceReply {
    val dueAt = draft.due(java.time.LocalDateTime.now())?.atZone(java.time.ZoneId.systemDefault())?.toInstant()?.toEpochMilli()
    val item = TodoItem(
        id = java.util.UUID.randomUUID().toString(), title = draft.title, urgency = draft.urgency, dueAt = dueAt,
        // Mit Uhrzeit (oder „erinnere mich“) gleich eine Erinnerung zur Fälligkeit.
        reminders = if (dueAt != null && (draft.time != null || remind)) listOf(0) else emptyList(),
        createdBy = TodoStore.activeDisplayName()
    )
    TodoStore.save(ctx, item, if (draft.shared) TodoScope.SHARED else TodoScope.PERSONAL)
    val parts = listOfNotNull(
        draft.title,
        dueAt?.let { formatTodoDue(it) + " Uhr" },
        if (draft.shared) "gemeinsam" else null,
        if (draft.urgency != TodoUrgency.NORMAL) draft.urgency.label else null
    )
    return VoiceReply("Eingetragen: ${parts.joinToString(", ")}", speak = true)
}

// --- Punkte zu einem vorhandenen ToDo (seit 1.50.0) ---
private val TODO_STOPWORDS = setOf("todo", "todos", "liste", "die", "das", "den", "der", "dem", "meine", "meiner", "meinem", "unsere", "unserer", "von", "für", "noch")

/** Wie gut ein Stichwort zu einem ToDo passt (Titel zählt doppelt, Beschreibung und Punkte einfach). */
private fun todoMatchScore(query: String, item: TodoItem): Int {
    val q = voiceWords(voiceNorm(query)).filter { it.length >= 3 && it !in TODO_STOPWORDS }
    if (q.isEmpty()) return 0
    val titleWords = voiceWords(voiceNorm(item.title))
    val otherWords = voiceWords(voiceNorm(item.description + " " + item.subtasks.joinToString(" ") { it.text }))
    fun wordScore(w: String, pool: List<String>) = pool.maxOfOrNull { p ->
        when { p == w -> 3; (w.length >= 4 && p.contains(w)) || (p.length >= 4 && w.contains(p)) -> 2; w.length >= 5 && levenshtein(p, w) <= 1 -> 1; else -> 0 }
    } ?: 0
    var total = 0
    for (w in q) {
        val t = wordScore(w, titleWords) * 2
        val o = wordScore(w, otherWords)
        if (t == 0 && o == 0) return 0
        total += maxOf(t, o)
    }
    return total
}

private fun voiceSplitItems(raw: String): List<String> = raw.split(Regex(" und | sowie | plus ")).map { it.trim().removePrefix("noch ").trim() }
    .filter { it.isNotBlank() }.map { it.replaceFirstChar { c -> c.uppercase() } }

private fun addTodoSubtasks(env: VoiceEnv, entry: TodoEntry, items: List<String>): VoiceReply {
    TodoStore.update(env.context, entry.id) { it.copy(subtasks = it.subtasks + items.map { t -> TodoSubtask(java.util.UUID.randomUUID().toString(), t) }) }
    return VoiceReply("Zu „${entry.item.title}“: ${voiceListText(items)}")
}

private fun voiceTodoAdd(cmd: String, raw: String, env: VoiceEnv): VoiceReply? {
    val open = TodoStore.entries.value.filter { !it.item.done }
    if (open.isEmpty()) return null
    val verbs = "(?:füge|füg|schreib|schreibe|setz|setze|pack|packe|trag|trage|nimm)"
    // Ziel zuerst: „zum Einkauf noch Milch“, „Füge zu Baumarkt Schrauben hinzu“
    val first = Regex("^(?:$verbs )?(?:zu|zum|zur|auf) (?:die |das |den |der |meine |unsere )?(.+?)(?: hinzu| dazu| drauf| mit drauf)?$").find(cmd)?.groupValues?.get(1)
    // Punkte zuerst: „Füge Milch zum Einkauf hinzu“, „Schreib Milch noch auf die Einkaufsliste“
    val second = Regex("^$verbs (.+?) (?:noch )?(?:zu|zum|zur|auf|in) (?:die |das |den |der |meine |unsere )?(.+?)(?: hinzu| dazu| drauf| mit drauf| ein)?$").find(cmd)
    data class Split(val target: String, val items: String)
    val splits = mutableListOf<Split>()
    if (first != null) {
        val words = voiceWords(first)
        val nochAt = words.indexOf("noch")
        if (nochAt in 1 until words.lastIndex) splits.add(Split(words.take(nochAt).joinToString(" "), words.drop(nochAt + 1).joinToString(" ")))
        else for (i in 1 until words.size) splits.add(Split(words.take(i).joinToString(" "), words.drop(i).joinToString(" ")))
    }
    if (second != null) splits.add(Split(second.groupValues[2], second.groupValues[1]))
    if (splits.isEmpty()) return null
    // Beste Aufteilung: das Ziel passt am besten zu einem ToDo; bei Gleichstand bleibt mehr für die Punkte.
    val scored = splits.mapNotNull { sp ->
        val ranking = open.map { it to todoMatchScore(sp.target, it.item) }.filter { it.second > 0 }.sortedByDescending { it.second }
        if (ranking.isEmpty() || voiceSplitItems(sp.items).isEmpty()) null else Triple(sp, ranking, ranking.first().second)
    }
    val best = scored.maxWithOrNull(compareBy<Triple<Split, List<Pair<TodoEntry, Int>>, Int>>({ it.third }, { it.first.items.length })) ?: return null
    val items = voiceSplitItems(best.first.items).map { voiceRestoreCase(voiceNorm(it), raw).replaceFirstChar { c -> c.uppercase() } }
    val ranking = best.second
    val tied = ranking.filter { it.second == ranking.first().second }.map { it.first }
    if (tied.size == 1) return addTodoSubtasks(env, tied.first(), items)
    // Nicht raten: nachfragen und die Antwort auswerten („Samstag“, „der zweite“).
    val choices = tied.take(4)
    val question = "Meinst du " + choices.dropLast(1).joinToString(", ") { "„${it.item.title}“" } + " oder „${choices.last().item.title}“?"
    return VoiceReply(question, speak = true, followUp = { answers ->
        val ordinals = listOf(listOf("erste", "ersten", "erstes", "eins", "1"), listOf("zweite", "zweiten", "zweites", "zwei", "2"), listOf("dritte", "dritten", "drittes", "drei", "3"), listOf("vierte", "vierten", "vier", "4"))
        val picked = answers.map { voiceNorm(it) }.firstNotNullOfOrNull { a ->
            ordinals.indexOfFirst { words -> words.any { voiceHas(a, it) } }.takeIf { it in choices.indices }?.let { choices[it] }
                ?: choices.map { it to todoMatchScore(a, it.item) }.filter { it.second > 0 }.maxByOrNull { it.second }?.first
        }
        if (picked == null) VoiceReply("Nicht eindeutig – nichts hinzugefügt.", ok = false, speak = true) else addTodoSubtasks(env, picked, items)
    })
}

// --- Heizung (tekmar) ---
private suspend fun voiceHeating(cmd: String, env: VoiceEnv): VoiceReply? {
    if (!voiceHasPrefix(cmd, "heizung", "fußbodenheizung")) return null
    if (!env.heatingAllowed()) return VoiceReply("Die Heizung ist für dieses Konto nicht freigegeben.", ok = false)
    val modeWord = mapOf("frostschutz" to 0, "reduziert" to 1, "absenken" to 1, "sparen" to 1, "normal" to 2, "komfort" to 3, "zeitprogramm" to 4, "automatik" to 4, "auto" to 4)
    val mode = voiceWords(cmd).firstNotNullOfOrNull { modeWord[it] }
    if (mode != null && !voiceHas(cmd, "stufe", "komfortstufe")) {
        return if (env.setNum("$TEKMAR.betriebsart", mode.toDouble())) VoiceReply("Heizung: ${TEKMAR_MODES[mode]}") else VoiceReply("Heizung konnte nicht umgestellt werden.", ok = false)
    }
    val current = env.num("$TEKMAR.komfortlevel")?.toInt()
    val words = voiceWords(cmd)
    val target: Int? = when {
        voiceHas(cmd, "wärmer") -> (current ?: 0) + (words.firstNotNullOfOrNull { voiceNumber(it) }?.takeIf { it in 1..6 } ?: 1)
        voiceHas(cmd, "kühler", "kälter") -> (current ?: 0) - (words.firstNotNullOfOrNull { voiceNumber(it) }?.takeIf { it in 1..6 } ?: 1)
        voiceHas(cmd, "stufe", "komfortstufe") -> {
            val i = words.indexOfFirst { it == "stufe" || it == "komfortstufe" }
            val sign = if (words.getOrNull(i + 1) == "minus") -1 else 1
            val n = voiceNumber(words.getOrNull(i + 1)) ?: voiceNumber(words.getOrNull(i + 2))
            n?.let { sign * it }
        }
        else -> null
    }
    if (target != null) {
        val t = target.coerceIn(-3, 3)
        return if (env.setNum("$TEKMAR.komfortlevel", t.toDouble())) VoiceReply("Heizung: Komfortstufe ${tekmarLevelLabel(t)}") else VoiceReply("Komfortstufe konnte nicht gesetzt werden.", ok = false)
    }
    val m = env.num("$TEKMAR.betriebsart")?.toInt() ?: return VoiceReply("Keine Heizungsdaten in ioBroker.", ok = false, speak = true)
    return VoiceReply("Heizung: ${TEKMAR_MODES[m] ?: "unbekannt"}, Komfortstufe ${current?.let { tekmarLevelLabel(it) } ?: "unbekannt"}.", speak = true)
}

// ---------------------------------------------------------------------------------------------
// Luftreiniger (Adapter philips-air, seit 1.62.0). Werte kommen über das bestehende subscribe("*");
// HomePilot fragt das Gerät nie selbst ab. Auswertung in AirPurifier.kt.
// ---------------------------------------------------------------------------------------------

/** Aktueller Stand und ob ioBroker schon geantwortet hat. */
@Composable
private fun rememberAirState(client: IoBrokerClient, connected: Boolean): Pair<AirState?, Boolean> {
    var state by remember { mutableStateOf(AirState.read(client::cachedText)) }
    var loaded by remember { mutableStateOf(state != null) }
    LaunchedEffect(connected) {
        if (!connected) return@LaunchedEffect
        client.getStatesPattern("${AirIds.PREFIX}.*") { state = AirState.read(client::cachedText); loaded = true }
        while (true) { delay(1_000); state = AirState.read(client::cachedText) }
    }
    return state to loaded
}

private fun airLevelColor(level: Int): Color = when (level) { 0 -> Green; 1 -> Color(0xFFB7791F); 2 -> Color(0xFFE0663A); else -> Color(0xFFD62828) }

@Composable
private fun AirHomeTile(serverUrl: String, connected: Boolean, client: IoBrokerClient, panel: Color, text: Color, name: String, room: String, onOpen: () -> Unit) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val red = Color(0xFFD62828)
    val (state, loaded) = rememberAirState(client, connected)
    var error by remember { mutableStateOf<String?>(null) }
    CardBlock(panel, text, name, room, Icons.Default.Air, action = onOpen, modifier = Modifier.clickable(onClick = onOpen)) {
        when {
            !connected -> Text("Verbindung fehlt", color = red, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            state == null -> Text(if (loaded) "Keine Daten vom Adapter philips-air" else "Wird geladen …", color = muted, fontSize = 12.sp)
            else -> Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                ProductPhoto(R.drawable.photo_air, "Philips Luftreiniger AC0950", 104.dp)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        val label = when { state.online == false -> "Nicht erreichbar"; state.power -> listOfNotNull("An", state.modeLabel).joinToString(" · "); else -> "Aus" }
                        Text(label, color = when { state.online == false -> red; state.power -> Green; else -> muted }, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        Switch(checked = state.power, enabled = state.online != false, onCheckedChange = { on ->
                            client.setState(serverUrl, AirIds.POWER, on) { ok, message -> error = if (ok) null else message }
                        })
                    }
                    if (state.online != false) state.pm25?.let { pm -> val level = airPmLevel(pm); Text("Feinstaub ${pm.roundToInt()} µg/m³ · ${airLevelLabel(level)}", color = airLevelColor(level), fontSize = 13.sp) }
                    (state.filterDue ?: state.warning)?.let { Text(it, color = red, fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                    error?.let { Text(it, color = red, fontSize = 12.sp) }
                    Text("Zur Steuerung  ›", color = Blue, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

/** Gerätefoto fest aus der App (seit 1.62.3); nichts wird mehr aus dem Internet geladen. */
@Composable
private fun ProductPhoto(image: Int, description: String, size: androidx.compose.ui.unit.Dp) {
    androidx.compose.foundation.Image(
        painter = androidx.compose.ui.res.painterResource(image),
        contentDescription = description,
        contentScale = ContentScale.Fit,
        modifier = Modifier.size(size).clip(RoundedCornerShape(16.dp)).background(Color.White)
    )
}

@Composable
private fun AirScreen(serverUrl: String, connected: Boolean, client: IoBrokerClient, panel: Color, text: Color, name: String, room: String, onEdit: (() -> Unit)?) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val red = Color(0xFFD62828)
    val scope = rememberCoroutineScope()
    val (current, loaded) = rememberAirState(client, connected)
    val latest by rememberUpdatedState(current)
    var feedback by remember { mutableStateOf<Pair<String, Color>?>(null) }
    var feedbackJob by remember { mutableStateOf<Job?>(null) }
    var confirmReset by remember { mutableStateOf<Boolean?>(null) }
    var resetting by remember { mutableStateOf(false) }
    var moreOpen by remember { mutableStateOf(false) }

    fun show(message: String, color: Color, keep: Boolean = false) {
        feedbackJob?.cancel()
        feedback = message to color
        if (!keep) feedbackJob = scope.launch { delay(4_000); feedback = null }
    }
    fun switchTo(id: String, value: Boolean, label: String) =
        client.setState(serverUrl, id, value) { ok, message -> show(if (ok) "$label gesendet" else message, if (ok) Green else red, keep = !ok) }
    fun choose(id: String, value: String, label: String) =
        client.setTextState(serverUrl, id, value) { ok, message -> show(if (ok) "$label gesendet" else message, if (ok) Green else red, keep = !ok) }
    /** Erfolg erst, wenn das Gerät die volle Laufzeit zurückmeldet. */
    fun reset(hepa: Boolean) {
        val name = if (hepa) "HEPA-Filter" else "Vorfilter"
        fun filter() = if (hepa) latest?.hepaFilter else latest?.preFilter
        resetting = true
        show("$name wird zurückgesetzt …", Color(0xFFB7791F), keep = true)
        client.setState(serverUrl, if (hepa) AirIds.RESET_HEPA else AirIds.RESET_PRE, true) { ok, message ->
            if (!ok) { resetting = false; show(message, red, keep = true) }
            else scope.launch {
                var waited = 0
                while (waited < 60 && filter()?.let { it.left >= it.total - 1 } != true) { delay(1_000); waited++ }
                resetting = false
                if (waited < 60) show("$name zurückgesetzt", Green) else show("Der Luftreiniger hat das Zurücksetzen nicht bestätigt.", red, keep = true)
            }
        }
    }

    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(name, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = text, modifier = Modifier.weight(1f))
        if (onEdit != null) IconButton(onClick = onEdit) { Icon(Icons.Default.Edit, contentDescription = "Gerät bearbeiten", tint = Blue) }
    }
    val state = current
    if (!connected) { Text("Bitte zuerst die ioBroker-Verbindung herstellen.", color = muted); return }
    if (state == null) { Text(if (loaded) "Keine Daten vom Luftreiniger (${AirIds.PREFIX}). Der Adapter philips-air muss laufen und auf das Modell AC0950 eingestellt sein." else "Luftreiniger wird geladen …", color = muted); return }
    val enabled = state.online != false
    if (!enabled) Text("Luftreiniger nicht erreichbar – die Werte sind der letzte bekannte Stand.", color = red, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    state.warning?.let { Text(it, color = red, fontSize = 13.sp, fontWeight = FontWeight.Bold) }
    feedback?.let { (message, color) -> Text(message, color = color, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }

    CardBlock(panel, text, "Luft", room, Icons.Default.Air) {
        @Composable
        fun Value(label: String, value: String, level: Int) = Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(label, color = text, fontSize = 14.sp, modifier = Modifier.weight(1f))
            Text("$value · ${airLevelLabel(level)}", color = airLevelColor(level), fontSize = 14.sp, fontWeight = FontWeight.Bold)
        }
        state.pm25?.let { Value("Feinstaub (PM2,5)", "${it.roundToInt()} µg/m³", airPmLevel(it)) }
        state.allergen?.let { Value("Allergen-Index", it.roundToInt().toString(), airAllergenLevel(it)) }
        if (state.pm25 == null && state.allergen == null) Text("Noch keine Messwerte.", color = muted, fontSize = 12.sp)
    }

    CardBlock(panel, text, "Steuerung", if (state.power) "Eingeschaltet" else "Ausgeschaltet", Icons.Default.Gamepad) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Luftreiniger", color = text, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, modifier = Modifier.weight(1f))
            Switch(checked = state.power, enabled = enabled, onCheckedChange = { switchTo(AirIds.POWER, it, if (it) "Einschalten" else "Ausschalten") })
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            AIR_MODES.forEach { (value, label) ->
                RoidmiModeChoice(label, state.power && state.mode == value, enabled && state.power, Modifier.weight(1f)) { choose(AirIds.MODE, value, label) }
            }
        }
        if (!state.power) Text("Modus und Timer gehen nur, wenn er eingeschaltet ist.", color = muted, fontSize = 11.sp)
        else if (enabled) ScheduleChoice("Ausschalten nach", state.timer ?: "off", AIR_TIMERS) { choose(AirIds.TIMER, it, "Timer") }
    }

    AirScheduleCard(connected, client, panel, text)

    CardBlock(panel, text, "Filter", "Restlaufzeit", Icons.Default.FilterAlt) {
        @Composable
        fun FilterRow(name: String, dueText: String, filter: AirFilter?, hepa: Boolean) {
            if (filter == null) { Text("$name: keine Angabe", color = muted, fontSize = 12.sp); return }
            val color = when { filter.due -> red; filter.soon -> Color(0xFFB7791F); else -> Green }
            Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(name, color = text, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        Text(if (filter.due) dueText else "${filter.percent} % · noch ${filter.left} Stunden", color = color, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                    TextButton(enabled = enabled && !resetting, onClick = { confirmReset = hepa }) { Text("Zurücksetzen") }
                }
                Box(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)).background(color.copy(alpha = 0.18f))) {
                    Box(Modifier.fillMaxWidth(filter.percent / 100f).fillMaxHeight().background(color))
                }
            }
        }
        FilterRow("Vorfilter", "Jetzt reinigen", state.preFilter, false)
        FilterRow("HEPA-Filter", "Jetzt wechseln", state.hepaFilter, true)
    }

    CardBlock(panel, text, "Weitere Einstellungen", "Display, Töne, Tastensperre", Icons.Default.Tune, action = { moreOpen = !moreOpen },
        actionIcon = if (moreOpen) Icons.Default.ExpandLess else Icons.Default.ExpandMore, modifier = Modifier.clickable { moreOpen = !moreOpen }) {
        if (moreOpen) {
            @Composable
            fun Toggle(label: String, value: Boolean?, id: String) = Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(label, color = text, fontSize = 14.sp, modifier = Modifier.weight(1f))
                Switch(checked = value == true, enabled = enabled && value != null, onCheckedChange = { switchTo(id, it, label) })
            }
            Toggle("Tastensperre am Gerät", state.childLock, AirIds.CHILD_LOCK)
            Toggle("Tastentöne", state.beep, AirIds.BEEP)
            if (enabled) {
                state.display?.let { ScheduleChoice("Display", it, AIR_DISPLAY) { v -> choose(AirIds.DISPLAY, v, "Display") } }
                state.index?.let { ScheduleChoice("Anzeige am Gerät", it, AIR_INDEX) { v -> choose(AirIds.INDEX, v, "Anzeige") } }
            }
        }
    }

    confirmReset?.let { hepa ->
        HomePilotDialog(
            onDismissRequest = { confirmReset = null },
            title = { Text(if (hepa) "HEPA-Filter zurücksetzen?" else "Vorfilter zurücksetzen?") },
            text = { Text(if (hepa) "Nur bestätigen, wenn du den HEPA-Filter gewechselt hast. Die Laufzeit beginnt dann von vorn." else "Nur bestätigen, wenn du den Vorfilter gereinigt hast. Die Laufzeit beginnt dann von vorn.") },
            confirmButton = { TextButton(onClick = { confirmReset = null; reset(hepa) }) { Text("Zurücksetzen") } },
            dismissButton = { TextButton(onClick = { confirmReset = null }) { Text("Abbrechen") } }
        )
    }
}

/** Zeitpläne des Luftreinigers: Anzeige und Bearbeitung; ausgeführt werden sie vom ioBroker-Skript. */
@Composable
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
private fun AirScheduleCard(connected: Boolean, client: IoBrokerClient, panel: Color, text: Color) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val red = Color(0xFFD62828)
    var items by remember { mutableStateOf<List<AirSchedule>?>(null) }
    var script by remember { mutableStateOf<AirScheduleScript?>(null) }
    var now by remember { mutableStateOf(java.time.LocalDateTime.now()) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf<AirSchedule?>(null) }
    var deleting by remember { mutableStateOf<AirSchedule?>(null) }

    fun parse(raw: String?) = raw?.let { runCatching { AirSchedule.listFrom(JSONObject(it)) }.getOrNull() }
    LaunchedEffect(connected) {
        if (!connected) return@LaunchedEffect
        client.getStatesPattern("$AIR_SCHEDULE_ID*") {
            items = parse(client.cachedText(AIR_SCHEDULE_ID)) ?: items ?: emptyList()
            script = AirScheduleScript.read(client.cachedText(AIR_SCHEDULE_STATUS_ID), System.currentTimeMillis())
        }
        while (true) {
            delay(2_000)
            now = java.time.LocalDateTime.now()
            if (!busy) parse(client.cachedText(AIR_SCHEDULE_ID))?.let { items = it }
            if (script != null) script = AirScheduleScript.read(client.cachedText(AIR_SCHEDULE_STATUS_ID), System.currentTimeMillis())
        }
    }

    /** Liest vor dem Schreiben den aktuellen Stand, damit Änderungen vom anderen Handy erhalten bleiben. */
    fun change(update: (List<AirSchedule>) -> List<AirSchedule>) {
        busy = true; error = null
        client.ensureJsonState(AIR_SCHEDULE_ID, "HomePilot: Zeitpläne Luftreiniger", AirSchedule.document(emptyList())) { doc, _, readError ->
            if (doc == null) { busy = false; error = readError ?: "Zeitpläne konnten nicht gelesen werden."; return@ensureJsonState }
            val next = update(AirSchedule.listFrom(doc))
            client.setJsonState(AIR_SCHEDULE_ID, AirSchedule.document(next)) { ok, writeError ->
                busy = false
                if (ok) items = next else error = "Nicht gespeichert: ${writeError ?: "unbekannter Fehler"}"
            }
        }
    }
    fun save(item: AirSchedule) = change { list -> if (list.any { it.id == item.id }) list.map { if (it.id == item.id) item else it } else list + item }
    fun newId() = java.util.UUID.randomUUID().toString()

    CardBlock(panel, text, "Zeitpläne", "", Icons.Default.Schedule) {
        val list = items
        if (list == null) { Text("Wird geladen …", color = muted, fontSize = 12.sp); return@CardBlock }
        if (script?.running == false) Text("Das ioBroker-Skript „luftreiniger-zeitplan“ läuft nicht. Ohne das Skript wird nichts geschaltet.", color = red, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        else script?.error?.let { Text(it, color = red, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }
        error?.let { Text(it, color = red, fontSize = 12.sp) }
        list.forEach { item ->
            val today = now.toLocalDate()
            val coming = item.next(now, 3)
            Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).clickable(enabled = !busy) { editing = item }) {
                        Text(item.title, color = text, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        Text(item.action, color = text, fontSize = 13.sp)
                        Text(item.repeat, color = muted, fontSize = 12.sp)
                    }
                    IconButton(enabled = !busy, onClick = { editing = item }) { Icon(Icons.Default.Edit, contentDescription = "Zeitplan bearbeiten", tint = Blue) }
                    Switch(checked = item.enabled, enabled = !busy, onCheckedChange = { on -> change { l -> l.map { if (it.id == item.id) it.copy(enabled = on) else it } } })
                }
                if (item.enabled) {
                    Text(if (coming.isEmpty()) "Keine weiteren Termine" else "Nächste: " + coming.joinToString(", ") { AirSchedule.dateLabel(it) }, color = muted, fontSize = 12.sp)
                    val skipped = item.skip.filter { it >= today }.sorted()
                    if (skipped.isNotEmpty()) Text("Übersprungen: " + skipped.joinToString(", ") { AirSchedule.dateLabel(it) }, color = Color(0xFFB7791F), fontSize = 12.sp)
                    // Seit 1.67.0: „Nur <Tag> überspringen“ und „Ganze Woche überspringen“ (alle noch kommenden Termine der Kalenderwoche des nächsten Termins).
                    fun skipDays(days: Collection<java.time.LocalDate>) = change { l -> l.map { s -> if (s.id == item.id) s.copy(skip = s.skip.filter { it >= today.minusDays(1) }.toSet() + days) else s } }
                    androidx.compose.foundation.layout.FlowRow {
                        coming.firstOrNull()?.takeIf { item.every > 0 }?.let { day ->
                            TextButton(enabled = !busy, onClick = { skipDays(listOf(day)) }) { Text("Nur ${AirSchedule.dateLabel(day)} überspringen", fontSize = 12.sp) }
                            val weekEnd = day.with(java.time.temporal.TemporalAdjusters.nextOrSame(java.time.DayOfWeek.SUNDAY))
                            val week = item.next(now, 7).filter { it <= weekEnd }
                            if (week.size > 1) TextButton(enabled = !busy, onClick = { skipDays(week) }) { Text("Ganze Woche überspringen", fontSize = 12.sp) }
                        }
                        if (skipped.isNotEmpty()) TextButton(enabled = !busy, onClick = { change { l -> l.map { if (it.id == item.id) it.copy(skip = emptySet()) else it } } }) { Text("Rückgängig", fontSize = 12.sp) }
                    }
                }
            }
            Divider()
        }
        if (list.isEmpty()) OutlinedButton(enabled = connected && !busy, onClick = { editing = AirSchedule.nightShift(newId(), now.toLocalDate()) }, modifier = Modifier.fillMaxWidth()) { Text("Nachtschicht-Plan anlegen") }
        OutlinedButton(enabled = connected && !busy, onClick = {
            editing = AirSchedule(newId(), true, "sleep", "auto", (1..7).toSet(), "22:00", "07:00", now.toLocalDate(), 1)
        }, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Default.Add, null); Spacer(Modifier.width(6.dp)); Text("Zeitplan hinzufügen") }
    }

    editing?.let { original ->
        AirScheduleEditor(original, isNew = items.orEmpty().none { it.id == original.id }, now = now, onDismiss = { editing = null },
            onDelete = { editing = null; deleting = original }, onSave = { editing = null; save(it) })
    }
    deleting?.let { item ->
        HomePilotDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Zeitplan löschen?") },
            text = { Text("${item.title}\n${item.action}") },
            confirmButton = { TextButton(onClick = { deleting = null; change { l -> l.filter { it.id != item.id } } }) { Text("Löschen") } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Abbrechen") } }
        )
    }
}

@Composable
private fun AirScheduleEditor(original: AirSchedule, isNew: Boolean, now: java.time.LocalDateTime, onDismiss: () -> Unit, onDelete: () -> Unit, onSave: (AirSchedule) -> Unit) {
    val context = LocalContext.current
    var draft by remember(original.id) { mutableStateOf(original) }
    val problem = when {
        draft.from == draft.to -> "Beginn und Ende dürfen nicht gleich sein."
        draft.every > 0 && draft.days.isEmpty() -> "Bitte mindestens einen Wochentag wählen."
        else -> null
    }
    @Composable
    fun TimeButton(label: String, value: String, modifier: Modifier, onPicked: (String) -> Unit) = OutlinedButton(modifier = modifier, onClick = {
        val t = java.time.LocalTime.parse(value)
        android.app.TimePickerDialog(context, { _, h, m -> onPicked("%02d:%02d".format(java.util.Locale.ROOT, h, m)) }, t.hour, t.minute, true).show()
    }) { Text("$label $value") }

    HomePilotDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isNew) "Neuer Zeitplan" else "Zeitplan bearbeiten") },
        text = {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TimeButton("Von", draft.from, Modifier.weight(1f)) { draft = draft.copy(from = it) }
                    TimeButton("Bis", draft.to, Modifier.weight(1f)) { draft = draft.copy(to = it) }
                }
                if (draft.to < draft.from) Text("Endet am nächsten Tag.", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                ScheduleChoice("In dieser Zeit", draft.mode, AIR_SCHEDULE_MODES) { draft = draft.copy(mode = it) }
                ScheduleChoice("Danach", draft.after, AIR_SCHEDULE_MODES) { draft = draft.copy(after = it) }
                ScheduleChoice("Wiederholung", draft.every.toString(), AIR_REPEATS.map { it.first.toString() to it.second }) { draft = draft.copy(every = it.toInt()) }
                OutlinedButton(modifier = Modifier.fillMaxWidth(), onClick = {
                    val d = draft.start
                    android.app.DatePickerDialog(context, { _, y, m, day -> draft = draft.copy(start = java.time.LocalDate.of(y, m + 1, day)) }, d.year, d.monthValue - 1, d.dayOfMonth).show()
                }) {
                    Text((if (draft.every == 0) "Am " else "Ab ") + AirSchedule.dateLabel(draft.start) + draft.start.year.toString(), modifier = Modifier.weight(1f), textAlign = TextAlign.Start)
                    Icon(Icons.Default.CalendarMonth, contentDescription = "Datum wählen")
                }
                if (draft.every > 0) {
                    if (draft.every > 1) Text("Die Woche mit diesem Datum ist die erste, danach wird weitergezählt.", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("Wochentage", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    listOf(1..4, 5..7).forEach { range ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            range.forEach { day ->
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Checkbox(checked = day in draft.days, onCheckedChange = { on -> draft = draft.copy(days = if (on) draft.days + day else draft.days - day) })
                                    Text(AirSchedule.daysLabel(setOf(day)), fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
                if (problem != null) Text(problem, fontSize = 12.sp, color = Color(0xFFD62828), fontWeight = FontWeight.SemiBold)
                else draft.next(now, 6).let { dates ->
                    Text(if (dates.isEmpty()) "Keine Termine mehr, das Datum ist vorbei." else "Nächste Termine: " + dates.joinToString(", ") { AirSchedule.dateLabel(it) }, fontSize = 12.sp, color = Blue, fontWeight = FontWeight.SemiBold)
                }
                if (!isNew) TextButton(onClick = onDelete) { Text("Zeitplan löschen", color = Color(0xFFD62828)) }
            }
        },
        confirmButton = { TextButton(enabled = problem == null, onClick = { onSave(draft) }) { Text("Speichern") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } }
    )
}

private suspend fun voiceAir(cmd: String, env: VoiceEnv): VoiceReply? {
    val command = parseAirVoice(cmd) ?: return null
    voiceAwait<Boolean> { done -> env.client.getStatesPattern("${AirIds.PREFIX}.*") { done(true) } }
    val state = AirState.read(env.client::cachedText) ?: return VoiceReply("Keine Daten vom Luftreiniger in ioBroker.", ok = false, speak = true)
    if (state.online == false) return VoiceReply("Der Luftreiniger ist nicht erreichbar.", ok = false, speak = true)
    val failed = VoiceReply("Der Luftreiniger konnte nicht geschaltet werden.", ok = false)
    val airText = state.pm25?.let { "Der Feinstaubwert ist ${it.roundToInt()}, das ist ${airLevelLabel(airPmLevel(it))}." } ?: "Der Feinstaubwert ist unbekannt."
    /** Modus und Timer nimmt das Gerät nur eingeschaltet an. */
    suspend fun ensureOn(): Boolean {
        if (state.power) return true
        if (!env.setBool(AirIds.POWER, true)) return false
        delay(2_000)
        return true
    }
    return when (command) {
        is AirVoice.Power -> if (env.setBool(AirIds.POWER, command.on)) VoiceReply("Luftreiniger ${if (command.on) "an" else "aus"}") else failed
        is AirVoice.Mode -> if (ensureOn() && env.setText(AirIds.MODE, command.mode)) VoiceReply("Luftreiniger: ${AIR_MODES.first { it.first == command.mode }.second}") else failed
        is AirVoice.Timer -> when {
            command.hours == 0 -> if (env.setText(AirIds.TIMER, "off")) VoiceReply("Luftreiniger: Timer aus") else failed
            !state.power -> VoiceReply("Der Luftreiniger ist aus, der Timer geht nur, wenn er läuft.", ok = false, speak = true)
            env.setText(AirIds.TIMER, "${command.hours}h") -> VoiceReply("Luftreiniger geht in ${if (command.hours == 1) "einer Stunde" else "${command.hours} Stunden"} aus")
            else -> failed
        }
        AirVoice.TimerUnclear -> VoiceReply("Der Timer geht von 1 bis 12 Stunden.", ok = false, speak = true)
        AirVoice.Air -> VoiceReply(airText, speak = true)
        AirVoice.Filter -> {
            fun part(name: String, due: String, f: AirFilter?) = f?.let { if (it.due) "$name: $due" else "$name noch ${it.percent} Prozent" }
            val parts = listOfNotNull(part("Vorfilter", "jetzt reinigen", state.preFilter), part("HEPA-Filter", "jetzt wechseln", state.hepaFilter))
            VoiceReply(if (parts.isEmpty()) "Der Filterstand ist unbekannt." else voiceListText(parts) + ".", ok = parts.isNotEmpty(), speak = true)
        }
        AirVoice.Status -> VoiceReply("Der Luftreiniger ist ${if (state.power) "an" + (state.modeLabel?.let { ", Modus $it" } ?: "") else "aus"}. $airText" + (state.filterDue?.let { " $it." } ?: ""), speak = true)
    }
}

// --- Lichter und Geräte schalten ---
private suspend fun voiceSwitch(cmd: String, env: VoiceEnv): VoiceReply? {
    val on = voiceOn(cmd)
    val color = voiceColor(cmd)
    val percent = voicePercent(cmd)
    val brighter = voiceHas(cmd, "heller")
    val darker = voiceHas(cmd, "dunkler")
    if (on == null && color == null && percent == null && !brighter && !darker) return null
    val lights = env.lights().filter { it.stateId != null }
    val all = (lights + env.devices()).filter { it.stateId != null && it.writable }
    val roomNames = all.map { it.room }.filter { it != "Nicht zugeordnet" }.distinct()
    val lightWords = listOf("beleuchtung", "lichter", "licht", "lampen", "lampe")
    // Seit 1.52.0 auch zusammengeschrieben: „Wohnzimmerlicht“, „Küchenlampe“.
    fun compoundRoom(name: String): Boolean {
        val n = voiceNorm(name).replace(" ", "")
        if (n.length < 3) return false
        return voiceWords(cmd).any { w -> w.startsWith(n) && w.length > n.length && lightWords.any { lw -> w.removePrefix(n).removePrefix("n").removePrefix("s").removePrefix("e") == lw || w.removePrefix(n) == lw } }
    }
    val compound = roomNames.firstOrNull { compoundRoom(it) }
    var room = compound ?: voiceBest(cmd, roomNames, { it })
    val device = voiceBest(cmd, all, { it.name }, { if (room != null && it.room == room) 1 else 0 })
    val groupWords = compound != null || voiceHas(cmd, *lightWords.toTypedArray()) || voiceWords(cmd).any { w -> lightWords.any { w.endsWith(it) && w.length > it.length + 2 } }
    val allLights = voiceHas(cmd, "alle", "überall", "sämtliche") && groupWords
    val deviceExact = device != null && " $cmd ".contains(" ${voiceNorm(device.name)} ")
    // Seit 1.52.0: Nur „Licht …“ ohne Raum und Gerät = Standardraum (Vorgabe Wohnzimmer), wie bei Alexa.
    if (room == null && groupWords && !allLights && (device == null || !deviceExact)) {
        val fallback = env.defaultRoom()
        room = roomNames.firstOrNull { it.equals(fallback, ignoreCase = true) }
    }
    val targets: List<DeviceItem> = when {
        device != null && (deviceExact || !(groupWords && (room != null || allLights))) -> listOf(device)
        allLights -> lights
        room != null && groupWords -> lights.filter { it.room == room }
        else -> emptyList()
    }
    if (targets.isEmpty()) return null
    val label = when {
        targets.size == 1 -> targets[0].name
        allLights -> "Alle Lichter"
        else -> "$room: ${targets.size} Lichter"
    }
    if (color != null) {
        val usable = targets.filter { lightPresetsFor(it).any { p -> p.name == color.name } }
        if (usable.isEmpty()) return VoiceReply("$label kann keine Farbe ${color.name}.", ok = false)
        usable.forEach { applyLightColor(it, color, { i, v -> env.toggle(i, v, true) }, env.setNumeric) }
        return VoiceReply("$label: ${color.name}")
    }
    // „3 mal heller“, „2x dunkler“, „doppelt so hell“ (seit 1.52.0)
    val steps = (Regex("(\\d+) ?(?:mal|x)\\b").find(cmd)?.groupValues?.get(1)?.toIntOrNull()
        ?: voiceWords(cmd).zipWithNext().firstOrNull { it.second == "mal" }?.let { voiceNumber(it.first) }
        ?: if (voiceHas(cmd, "viel", "deutlich")) 2 else 1).coerceIn(1, 6)
    if (percent != null || brighter || darker) {
        val dimmable = targets.filter { it.brightnessId != null }
        if (dimmable.isEmpty()) return VoiceReply("$label lässt sich nicht dimmen.", ok = false)
        dimmable.forEach { listed ->
            // Skala des Helligkeits-Datenpunkts aus ioBroker, falls nicht bekannt (z. B. Hue „level“ 0–100 statt „bri“ 0–254).
            val item = if (listed.brightMin != null && listed.brightMax != null) listed else {
                val common = voiceAwait<JSONObject?> { done -> env.client.getObject(listed.brightnessId!!) { o, _ -> done(o) } }?.optJSONObject("common")
                val min = common?.optDouble("min")?.takeIf { !it.isNaN() }
                val max = common?.optDouble("max")?.takeIf { !it.isNaN() }
                if (min != null && max != null && max > min) listed.copy(brightMin = min, brightMax = max) else listed
            }
            // Seit 1.50.0: aktuellen Wert frisch aus ioBroker, Schritte relativ und nie unter 10 % (darunter nur mit Prozentangabe).
            val raw = env.num(item.brightnessId!!) ?: item.currentBrightness
            val currentPct = if (item.initialOn) raw?.let { brightnessPercent(item, it) } ?: 100.0 else 0.0
            var pct = currentPct
            if (percent != null) pct = percent.toDouble().coerceIn(1.0, 100.0)
            else repeat(steps) {
                pct = if (brighter) maxOf(pct * 1.5, pct + 10.0, 20.0).coerceAtMost(100.0)
                else maxOf(pct * 0.67, 10.0).coerceAtMost(pct.coerceAtLeast(10.0))
            }
            if (!item.initialOn) { env.toggle(item, true, false); delay(600) }
            env.setNumeric(item, item.brightnessId, brightnessRaw(item, pct))
        }
        return VoiceReply("$label: ${percent?.let { "$it %" } ?: ((if (steps > 1) "$steps × " else "") + if (brighter) "heller" else "dunkler")}")
    }
    targets.forEach { env.toggle(it, on!!, true) }
    return VoiceReply("$label ${if (on == true) "an" else "aus"}")
}

// --- FRITZ!Box ---
private suspend fun voiceFritz(cmd: String, env: VoiceEnv): VoiceReply? {
    if (voiceHas(cmd, "gästewlan")) {
        val on = voiceOn(cmd)
        if (on != null && !voiceIsQuestion(cmd)) {
            return if (env.setBool(FRITZ_GUEST_ID, on)) VoiceReply("Gäste-WLAN ${if (on) "an" else "aus"}") else VoiceReply("Gäste-WLAN konnte nicht geschaltet werden.", ok = false)
        }
        val state = env.bool(FRITZ_GUEST_ID) ?: return VoiceReply("Gäste-WLAN-Status unbekannt.", ok = false, speak = true)
        return VoiceReply("Das Gäste-WLAN ist ${if (state) "an" else "aus"}.", speak = true)
    }
    if (voiceHas(cmd, "fritzbox", "router") && (voiceHasPrefix(cmd, "neustart", "neu") || voiceHas(cmd, "starten", "neustarten"))) {
        val reboot = { env.client.setState(env.serverUrl(), FRITZ_REBOOT_ID, true) { _, _ -> } }
        env.confirm("FRITZ!Box neu starten?", "Internet und Telefon sind dann einige Minuten weg.") { reboot() }
        return VoiceReply("FRITZ!Box wirklich neu starten? Ja oder nein?", speak = true, followUp = { answers ->
            when (voiceYes(answers)) {
                true -> { env.closeConfirm(); reboot(); VoiceReply("FRITZ!Box startet neu.") }
                false -> { env.closeConfirm(); VoiceReply("Abgebrochen.", ok = false) }
                null -> VoiceReply("Nicht verstanden – bitte im Fenster bestätigen.", ok = false, speak = true)
            }
        })
    }
    if (voiceHasPrefix(cmd, "anruf", "angerufen")) {
        val calls = parseFritzCalls(env.text(FRITZ_CALLS_ID)) ?: return VoiceReply("Keine Anrufliste in ioBroker.", ok = false, speak = true)
        val prefs = env.context.getSharedPreferences("homepilot", Context.MODE_PRIVATE)
        val seen = prefs.getLong(FRITZ_SEEN_KEY, Long.MAX_VALUE)
        val missed = calls.filter { it.missed && it.id > seen }
        if (missed.isEmpty()) {
            val last = calls.firstOrNull { it.missed }
            return VoiceReply("Keine neuen verpassten Anrufe." + (last?.let { " Der letzte verpasste war von ${it.name.ifBlank { it.number.ifBlank { "unbekannt" } }}, ${fritzDateLabel(it.date)}." } ?: ""), speak = true)
        }
        val who = missed.take(3).map { "${it.name.ifBlank { it.number.ifBlank { "unbekannt" } }} ${fritzDateLabel(it.date)}" }
        return VoiceReply((if (missed.size == 1) "1 verpasster Anruf: " else "${missed.size} verpasste Anrufe: ") + voiceListText(who) + ".", speak = true)
    }
    return null
}

// --- Saugroboter ---
/** Reinigungsart aus dem Satz (seit 1.51.0); Werte wie `x20Plus.control.cleaningMode`. */
private enum class VoiceCleanMode(val x20: Int, val label: String) {
    BOTH(0, "Saugen und Wischen"), MOP(1, "Wischen"), VACUUM(2, "Saugen"), VACUUM_THEN_MOP(3, "Saugen vor Wischen")
}

private fun voiceCleanMode(cmd: String): VoiceCleanMode? {
    // „Sauger“/„Saugroboter“/„Wischroboter“ sind Gerätenamen, keine Reinigungsart.
    val nouns = setOf("sauger", "saugroboter", "wischroboter", "staubsauger")
    val words = voiceWords(cmd).filter { it !in nouns }
    val vac = words.any { it.startsWith("saug") }
    val mop = words.any { w -> listOf("wisch", "putz", "mopp", "nass").any { w.startsWith(it) } }
    return when {
        vac && mop && (voiceHas(cmd, "vor", "erst", "zuerst", "dann", "danach", "anschließend")) -> VoiceCleanMode.VACUUM_THEN_MOP
        vac && mop -> VoiceCleanMode.BOTH
        vac -> VoiceCleanMode.VACUUM
        mop -> VoiceCleanMode.MOP
        else -> null
    }
}

private enum class VoiceRobot(val label: String) { X20("X20+ (unten)"), EVE("EVE Plus (oben)") }

private suspend fun voiceRobot(cmd: String, env: VoiceEnv, question: Boolean): VoiceReply? {
    val x20 = "roidmi.0.x20Plus."
    val eve = "roidmi.0.evePlus."
    // Stockwerke (seit 1.51.0): unten = X20+, oben = EVE Plus.
    val up = voiceHas(cmd, "oben", "obergeschoss", "og", "dachgeschoss")
    val down = voiceHas(cmd, "unten", "erdgeschoss", "eg")
    val namedEve = voiceHas(cmd, "roidmi", "eve") || up
    val namedX20 = voiceHas(cmd, "x20", "xiaomi") || down
    val named: VoiceRobot? = when { namedEve && !namedX20 -> VoiceRobot.EVE; namedX20 && !namedEve -> VoiceRobot.X20; else -> null }
    val genericRobot = voiceHas(cmd, "saugroboter", "staubsauger", "sauger", "roboter", "wischroboter")
    val mode = voiceCleanMode(cmd)
    val cleanVerb = mode != null || voiceHasPrefix(cmd, "reinig")
    if (named == null && !genericRobot && !cleanVerb) return null

    // Status und einfache Befehle
    if (question || voiceHasPrefix(cmd, "status", "akku")) {
        if (named == null && !genericRobot) return null
        val robot = named ?: VoiceRobot.X20
        val prefix = if (robot == VoiceRobot.EVE) eve else x20
        val battery = env.num(prefix + "status.battery")
        if (robot == VoiceRobot.EVE) {
            val status = env.text(eve + "status.stateText")
            return VoiceReply("EVE Plus: " + listOfNotNull(status, battery?.let { "Akku ${voiceFmt(it)} %" }).joinToString(", ").ifBlank { "keine Daten" } + ".", speak = true)
        }
        val status = env.text(x20 + "status.statusText") ?: x20PlusStatusLabel(env.num(x20 + "status.vacuumState")?.toInt())
        val water = env.num(x20 + "water.percent")
        return VoiceReply("X20+: ${listOfNotNull(status, battery?.let { "Akku ${voiceFmt(it)} %" }, water?.let { "Frischwasser ${voiceFmt(it)} %" }).joinToString(", ")}.", speak = true)
    }
    val simple = when {
        voiceHas(cmd, "pause", "pausieren", "anhalten", "stopp", "stop", "stoppen") -> "pause"
        voiceHasPrefix(cmd, "station", "zurück", "laden", "basis", "heim") || voiceHas(cmd, "nach hause") -> "dock"
        voiceHasPrefix(cmd, "fortsetzen", "weiter") -> "resume"
        else -> null
    }
    if (simple != null) {
        if (named == null && !genericRobot) return null
        val robot = named ?: VoiceRobot.X20
        val id = when { robot == VoiceRobot.EVE -> eve + "control." + simple; simple == "dock" -> x20 + "control.returnToDock"; simple == "resume" -> x20 + "control.start"; else -> x20 + "control.pause" }
        val label = mapOf("pause" to "pausiert", "dock" to "fährt zur Station", "resume" to "macht weiter")[simple]
        return if (env.setBool(id)) VoiceReply("${robot.label} $label") else VoiceReply("${robot.label}: Befehl fehlgeschlagen.", ok = false)
    }

    // Reinigung: Räume beider Roboter lesen
    val x20Rooms = runCatching {
        val json = org.json.JSONArray(env.text(x20 + "rooms.roomsJson") ?: "[]")
        (0 until json.length()).mapNotNull { i -> json.optJSONObject(i)?.let { o -> o.optInt("segmentId", -1).takeIf { it > 0 }?.let { it to o.optString("name").trim() } } }.filter { it.second.isNotBlank() }
    }.getOrDefault(emptyList())
    val eveRooms = runCatching {
        val json = org.json.JSONArray(env.text(eve + "map.roomsJson") ?: "[]")
        (0 until json.length()).mapNotNull { i -> json.optJSONObject(i)?.let { o -> o.optInt("id", -1).takeIf { it > 0 }?.let { it to o.optString("name").trim() } } }.filter { it.second.isNotBlank() }
    }.getOrDefault(emptyList())
    val x20Picked = x20Rooms.filter { voiceNameScore(cmd, it.second) > 0 }
    val evePicked = eveRooms.filter { voiceNameScore(cmd, it.second) > 0 }

    suspend fun clean(robot: VoiceRobot): VoiceReply {
        val rooms = if (robot == VoiceRobot.EVE) evePicked else x20Picked
        val where = if (rooms.isEmpty()) "ganzes Stockwerk" else voiceListText(rooms.map { it.second })
        if (robot == VoiceRobot.X20) {
            // Reinigungsart vorher setzen; der Adapter übernimmt sie auch bei der Raumreinigung.
            if (mode != null) { env.setNum(x20 + "control.cleaningMode", mode.x20.toDouble()); delay(400) }
            val ok = if (rooms.isEmpty()) env.setBool(x20 + "control.start") else {
                val suction = env.num(x20 + "status.suction")?.toInt() ?: 1
                val water = env.num(x20 + "status.mopMode")?.toInt() ?: 2
                val payload = org.json.JSONObject().put("rooms", org.json.JSONArray().apply {
                    rooms.forEach { (id, _) -> put(org.json.JSONObject().put("segmentId", id).put("repeat", 1).put("suction", suction).put("water", water)) }
                }).toString()
                env.setText(x20 + "control.cleanRooms", payload)
            }
            return if (ok) VoiceReply("${robot.label}: $where" + (mode?.let { " – ${it.label}" } ?: "")) else VoiceReply("X20+: Reinigung konnte nicht gestartet werden.", ok = false)
        }
        // EVE Plus kennt nur Saugen oder Wischen.
        if (mode == VoiceCleanMode.BOTH || mode == VoiceCleanMode.VACUUM_THEN_MOP)
            return VoiceReply("Der EVE Plus kann nur saugen oder wischen, nicht beides in einem Durchgang.", ok = false, speak = true)
        if (mode != null) { env.setNum(eve + "status.sweepType", if (mode == VoiceCleanMode.MOP) 1.0 else 0.0); delay(400) }
        val ok = if (rooms.isEmpty()) env.setBool(eve + "control.start") else {
            val mapId = env.num(eve + "map.mapId")?.toInt()?.takeIf { it > 0 } ?: return VoiceReply("EVE Plus: keine Raumkarte importiert.", ok = false)
            env.setText(eve + "control.cleanRooms", org.json.JSONObject().put("mapId", mapId).put("roomIds", org.json.JSONArray(rooms.map { it.first }.sorted())).toString())
        }
        return if (ok) VoiceReply("${robot.label}: $where" + (mode?.let { " – ${it.label}" } ?: "")) else VoiceReply("EVE Plus: Reinigung konnte nicht gestartet werden.", ok = false)
    }

    val start = cleanVerb || voiceHasPrefix(cmd, "start", "los")
    if (!start || question) return null
    if (named != null) return clean(named)
    // Roboter automatisch: wer den Raum kennt.
    val inX20 = x20Picked.isNotEmpty(); val inEve = evePicked.isNotEmpty()
    return when {
        inX20 && !inEve -> clean(VoiceRobot.X20)
        inEve && !inX20 -> clean(VoiceRobot.EVE)
        inX20 && inEve || genericRobot || cleanVerb -> {
            val what = if (inX20) voiceListText(x20Picked.map { it.second }) else "das ganze Stockwerk"
            VoiceReply("Welcher Roboter für $what – unten (X20) oder oben (EVE)?", speak = true, followUp = { answers ->
                val a = answers.map { voiceNorm(it) }
                when {
                    a.any { voiceHas(it, "unten", "x20", "xiaomi", "erdgeschoss", "erste", "ersten") } -> clean(VoiceRobot.X20)
                    a.any { voiceHas(it, "oben", "eve", "roidmi", "obergeschoss", "zweite", "zweiten") } -> clean(VoiceRobot.EVE)
                    else -> VoiceReply("Nicht verstanden – kein Roboter gestartet.", ok = false, speak = true)
                }
            })
        }
        else -> null
    }
}

// --- Fernbedienung (Sofabaton) ---
private suspend fun voiceRemote(cmd: String, env: VoiceEnv, question: Boolean): VoiceReply? {
    val remoteWords = voiceHas(cmd, "fernseher", "fernsehen", "tv", "fernbedienung", "lauter", "leiser", "stumm", "alles aus", "ton aus", "ton an")
    val hub = voiceAwait<String?> { done -> findSofabatonHub(env.client) { done(it) } } ?: return if (remoteWords) VoiceReply("Keine Fernbedienung gefunden.", ok = false) else null
    val channels = voiceAwait<JSONObject?> { done -> env.client.objectsOfType("$hub.activities", "channel") { o, _ -> done(o) } }
    val activities = channels?.keys()?.asSequence()?.map { it.toString() }
        ?.filter { !it.removePrefix("$hub.activities.").contains('.') }
        ?.map { it to commonName(channels.optJSONObject(it)).ifBlank { it.substringAfterLast('.').replace('_', ' ') } }?.toList().orEmpty()
    if (question && remoteWords) {
        val current = env.text("$hub.currentActivity")
        return VoiceReply(if (current.isNullOrBlank()) "Gerade läuft nichts." else "Es läuft: $current.", speak = true)
    }
    val activity = voiceBest(cmd, activities, { it.second })
    if (activity != null && voiceOn(cmd) != false && (voiceOn(cmd) == true || voiceHasPrefix(cmd, "start"))) {
        return if (env.setBool("${activity.first}.active")) VoiceReply("${activity.second} startet") else VoiceReply("${activity.second} konnte nicht gestartet werden.", ok = false)
    }
    val times = voiceWords(cmd).firstNotNullOfOrNull { voiceNumber(it)?.takeIf { n -> n in 2..10 } } ?: 1
    val key = when {
        voiceHas(cmd, "lauter") -> "volumeUp"
        voiceHas(cmd, "leiser") -> "volumeDown"
        voiceHas(cmd, "stumm", "ton aus", "ton an") -> "mute"
        voiceHas(cmd, "pause", "weiter", "abspielen", "play", "wiedergabe") && remoteWords -> "playPause"
        voiceHas(cmd, "alles aus") || (voiceOn(cmd) == false && (voiceHas(cmd, "fernseher", "fernsehen", "tv") || activity != null)) -> "allOff"
        else -> return null
    }
    if (key == "allOff") return if (env.setBool("$hub.allOff")) VoiceReply("Alles aus") else VoiceReply("Befehl fehlgeschlagen.", ok = false)
    repeat(times) { i -> if (i > 0) delay(350); env.setBool("$hub.remote.$key") }
    return VoiceReply(mapOf("volumeUp" to "Lauter", "volumeDown" to "Leiser", "mute" to "Stumm", "playPause" to "Wiedergabe/Pause")[key]!! + if (times > 1) " ×$times" else "")
}

// --- Abfragen ---
private suspend fun voicePrinter(cmd: String, env: VoiceEnv): VoiceReply? {
    val printers = voiceAwait<List<Pair<String, String>>> { done -> env.client.listDevices(BAMBU_ADAPTER) { list, _ -> done(list) } }.orEmpty()
    val named = voiceBest(cmd, printers, { it.second })
    if (named == null && !voiceHasPrefix(cmd, "drucker", "druck")) return null
    if (printers.isEmpty()) return VoiceReply("Keine Drucker gefunden.", ok = false, speak = true)
    suspend fun describe(p: Pair<String, String>, onlyActive: Boolean): String? {
        val state = env.text("${p.first}.status.gcode_state")?.uppercase()
        if (!bambuActive(state)) return if (onlyActive) null else "${p.second} druckt nicht."
        val percent = env.num("${p.first}.print.mc_percent")
        val remaining = env.text("${p.first}.print.mc_remaining_time")
        val finish = env.text("${p.first}.print.finishTime")?.let { runCatching { java.time.Instant.parse(it) }.getOrNull() }
        val rem = remaining?.let { Regex("(\\d+):(\\d+)").find(it) }?.let { r ->
            val h = r.groupValues[1].toInt(); val m = r.groupValues[2].toInt()
            listOfNotNull(if (h > 0) (if (h == 1) "1 Stunde" else "$h Stunden") else null, if (m > 0 || h == 0) "$m Minuten" else null).joinToString(" ")
        }
        val pause = if (state == "PAUSE") " (pausiert)" else ""
        return "${p.second}$pause: ${percent?.let { voiceFmt(it) + " %" } ?: "läuft"}" +
            (rem?.let { ", noch $it" } ?: "") + (finish?.let { ", fertig ${bambuFinishDay(it)?.plus(" ").orEmpty()}um ${bambuLocalTime(it, "HH:mm")} Uhr" } ?: "")
    }
    val lines = if (named != null) listOfNotNull(describe(named, false)) else printers.mapNotNull { describe(it, true) }
    return VoiceReply(if (lines.isEmpty()) "Kein Drucker druckt gerade." else lines.joinToString(". ") + ".", speak = true)
}

private fun voicePower(cmd: String, env: VoiceEnv): VoiceReply? {
    if (!voiceHasPrefix(cmd, "strom", "verbrauch", "leistung", "watt")) return null
    val measured = (env.devices() + env.lights()).filter { (it.powerWatts ?: 0.0) > 0.0 }
    if (measured.isEmpty()) return VoiceReply("Gerade keine Verbrauchswerte.", speak = true)
    val sum = measured.sumOf { it.powerWatts ?: 0.0 }
    val top = measured.sortedByDescending { it.powerWatts }.take(3).filter { (it.powerWatts ?: 0.0) >= ACTIVE_POWER_THRESHOLD_W }
    val house = env.client.cachedNumber(SenecIds.HOUSE)
    val head = if (house != null) "Das Haus braucht gerade ${voiceWatt(house)}, davon gemessen ${voiceWatt(sum)}." else "Gerade ${voiceFmt(sum)} Watt."
    return VoiceReply(head + if (top.isEmpty()) "" else " Am meisten: " + voiceListText(top.map { "${it.name} ${voiceFmt(it.powerWatts ?: 0.0)} Watt" }) + ".", speak = true)
}

private fun voiceWater(cmd: String, env: VoiceEnv): VoiceReply? {
    if (!(voiceHasPrefix(cmd, "wassermelder", "wasseralarm") || (voiceHas(cmd, "wasser") && voiceHasPrefix(cmd, "küche", "irgendwo", "alarm", "melder")))) return null
    val (alarm, known) = env.flood()
    return VoiceReply(when { !known -> "Der Wassermelder meldet gerade nichts."; alarm -> "Achtung: Der Wassermelder meldet Wasser!"; else -> "Kein Wasser erkannt." }, ok = !alarm, speak = true)
}

private suspend fun voiceWeather(cmd: String, env: VoiceEnv): VoiceReply? {
    // Seit 1.50.0 mehr Wörter, auch ohne Fragewort am Anfang („Wird es morgen regnen?“, „Brauch ich einen Regenschirm“).
    if (!voiceHasPrefix(cmd, "wetter", "regnet", "regen", "regn", "temperatur", "schnee", "schnei", "sonnig", "sonne", "grad", "frost", "friert", "glatt", "glät", "gewitter", "sturm", "wind") &&
        !voiceHas(cmd, "warm", "kalt", "kälter", "heiß")) return null
    val city = env.weatherCity()
    if (city.isBlank()) return VoiceReply("Bitte in den Einstellungen einen Ort fürs Wetter eintragen.", ok = false)
    val result = runCatching { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { fetchWeather(city) } }.getOrElse { return VoiceReply("Wetter nicht verfügbar: ${it.message}", ok = false) }
    val weekdays = listOf("montag", "dienstag", "mittwoch", "donnerstag", "freitag", "samstag", "sonntag")
    val today = java.time.LocalDate.now()
    val index = when {
        voiceHas(cmd, "übermorgen") -> 2
        voiceHas(cmd, "morgen") -> 1
        else -> weekdays.indexOfFirst { voiceHas(cmd, it) }.takeIf { it >= 0 }?.let { wd -> ((wd + 1 - today.dayOfWeek.value + 7) % 7).let { if (it == 0) 7 else it } } ?: 0
    }
    val parts = result.first.split("|")
    if (index == 0) {
        val day = result.second.firstOrNull()
        return VoiceReply("Jetzt ${parts.getOrNull(1)?.toDoubleOrNull()?.let { voiceFmt(it) } ?: "–"} Grad, ${weatherDescription(parts.getOrNull(2)?.toIntOrNull() ?: -1)}." +
            (day?.let { " Heute ${voiceFmt(it.low)} bis ${voiceFmt(it.high)} Grad" + (it.rain?.let { r -> ", Regenwahrscheinlichkeit $r Prozent" } ?: "") + "." } ?: ""), speak = true)
    }
    val day = result.second.getOrNull(index) ?: return VoiceReply("Die Vorhersage reicht nur 5 Tage.", ok = false, speak = true)
    val label = when (index) { 1 -> "Morgen"; 2 -> "Übermorgen"; else -> weekdays[(today.plusDays(index.toLong()).dayOfWeek.value - 1)].replaceFirstChar { it.uppercase() } }
    return VoiceReply("$label: ${weatherDescription(day.code)}, ${voiceFmt(day.low)} bis ${voiceFmt(day.high)} Grad" + (day.rain?.let { ", Regenwahrscheinlichkeit $it Prozent" } ?: "") + ".", speak = true)
}

private fun voiceLightQuery(cmd: String, env: VoiceEnv): VoiceReply? {
    if (!voiceIsQuestion(cmd)) return null
    if (voiceHas(cmd, "welche", "welches") && voiceHasPrefix(cmd, "licht", "lampe")) {
        val on = env.lights().filter { it.initialOn }
        return VoiceReply(if (on.isEmpty()) "Alle Lichter sind aus." else (if (on.size == 1) "An ist: " else "An sind: ") + voiceListText(on.map { it.name }) + ".", speak = true)
    }
    if (voiceHas(cmd, "welche", "welches") && voiceHasPrefix(cmd, "gerät", "steckdose")) {
        val on = env.devices().filter { it.initialOn }
        return VoiceReply(if (on.isEmpty()) "Alle Geräte sind aus." else (if (on.size == 1) "An ist: " else "An sind: ") + voiceListText(on.map { it.name }) + ".", speak = true)
    }
    val item = voiceBest(cmd, env.lights() + env.devices(), { it.name }) ?: return null
    val power = item.powerWatts?.takeIf { it > 0.0 }?.let { ", ${voiceFmt(it)} Watt" } ?: ""
    return VoiceReply("${item.name} ist ${if (item.initialOn) "an" else "aus"}$power.", speak = true)
}

// --- Oberfläche der Spracheingabe: Leiste über der unteren Menüleiste ---

/** So lange darf man beim Ansagen eines ToDos schweigen, bevor es eingetragen wird. */
private const val VOICE_TODO_PAUSE_MS = 3_000L

private sealed class VoicePhase {
    object Idle : VoicePhase()
    data class Listening(val partial: String) : VoicePhase()
    data class Working(val heard: String) : VoicePhase()
    data class Done(val heard: String?, val reply: VoiceReply) : VoicePhase()
}

@Composable
private fun VoiceHost(env: VoiceEnv, bias: () -> List<String>, panel: Color, text: Color) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    var phase by remember { mutableStateOf<VoicePhase>(VoicePhase.Idle) }
    var hideJob by remember { mutableStateOf<Job?>(null) }
    var confirm by remember { mutableStateOf<Triple<String, String, () -> Unit>?>(null) }
    val recognizer = remember {
        if (android.speech.SpeechRecognizer.isRecognitionAvailable(context)) android.speech.SpeechRecognizer.createSpeechRecognizer(context) else null
    }
    var tts by remember { mutableStateOf<android.speech.tts.TextToSpeech?>(null) }
    var ttsReady by remember { mutableStateOf(false) }
    var pendingSpeech by remember { mutableStateOf<String?>(null) }
    /** Offene Rückfrage (seit 1.50.0): die nächste Spracheingabe ist die Antwort darauf. */
    var followUp by remember { mutableStateOf<(suspend (List<String>) -> VoiceReply)?>(null) }
    /** Wird nach dem Vorlesen einer Rückfrage ausgeführt (zuhören). */
    var afterSpeech by remember { mutableStateOf<(() -> Unit)?>(null) }
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    DisposableEffect(Unit) { onDispose { recognizer?.destroy(); tts?.shutdown() } }

    fun runAfterSpeech() { val next = afterSpeech; afterSpeech = null; next?.invoke() }

    fun speak(line: String, then: (() -> Unit)? = null) {
        afterSpeech = then
        val utterance = if (then != null) "homepilot-followup" else "homepilot-voice"
        val engine = tts
        if (engine != null && ttsReady) { VoiceSpeech.apply(engine, context); engine.speak(line, android.speech.tts.TextToSpeech.QUEUE_FLUSH, null, utterance); return }
        pendingSpeech = line
        if (engine == null) {
            var created: android.speech.tts.TextToSpeech? = null
            created = android.speech.tts.TextToSpeech(context.applicationContext) { status ->
                if (status == android.speech.tts.TextToSpeech.SUCCESS) {
                    created?.let { VoiceSpeech.apply(it, context) }
                    created?.setOnUtteranceProgressListener(object : android.speech.tts.UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) {}
                        override fun onDone(utteranceId: String?) { if (utteranceId == "homepilot-followup") mainHandler.post { runAfterSpeech() } }
                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) { if (utteranceId == "homepilot-followup") mainHandler.post { runAfterSpeech() } }
                    })
                    ttsReady = true
                    pendingSpeech?.let { created?.speak(it, android.speech.tts.TextToSpeech.QUEUE_FLUSH, null, if (afterSpeech != null) "homepilot-followup" else "homepilot-voice") }
                    pendingSpeech = null
                } else mainHandler.post { runAfterSpeech() }
            }
            tts = created
        }
    }

    lateinit var listenRef: () -> Unit

    // Länger zuhören bei ToDos (seit 1.60.0): Die Erkennung endet bei der ersten Sprechpause. Dann bleibt der Text hier
    // stehen, HomePilot hört gleich weiter zu und hängt an, bis VOICE_TODO_PAUSE_MS lang nichts mehr kommt.
    var heardSoFar by remember { mutableStateOf<List<String>>(emptyList()) }
    var patientAnswer by remember { mutableStateOf(false) }
    var endRequested by remember { mutableStateOf(false) }
    var listenSession by remember { mutableIntStateOf(0) }
    var pauseJob by remember { mutableStateOf<Job?>(null) }

    fun resetListening() { listenSession++; pauseJob?.cancel(); heardSoFar = emptyList(); endRequested = false }

    fun finish(heard: String?, reply: VoiceReply) {
        phase = VoicePhase.Done(heard, reply)
        hideJob?.cancel()
        if (reply.followUp != null) {
            // Rückfrage: vorlesen, danach ohne Tippen einmal zuhören.
            followUp = reply.followUp
            patientAnswer = reply.patient
            speak(reply.text) { if (followUp != null) listenRef() }
            return
        }
        if (reply.speak) speak(reply.text)
        hideJob = scope.launch { delay(if (reply.long) 9_000 else if (reply.ok) 3_500 else 5_000); phase = VoicePhase.Idle }
    }

    val envWithConfirm = VoiceEnv(env.context, env.client, env.serverUrl, env.connected, env.lights, env.devices, env.heatingAllowed, env.flood,
        env.weatherCity, env.toggle, env.setNumeric, env.navigate,
        confirm = { title, detail, action -> confirm = Triple(title, detail, action) },
        closeConfirm = { confirm = null },
        onMiss = env.onMiss, defaultRoom = env.defaultRoom)

    fun execute(results: List<String>) {
        val pending = followUp
        if (pending != null) {
            followUp = null
            if (results.isEmpty()) { finish(null, VoiceReply("Keine Antwort.", ok = false)); return }
            phase = VoicePhase.Working(results.first())
            scope.launch { finish(results.first(), pending(results)) }
            return
        }
        if (results.isEmpty()) { finish(null, VoiceReply("Ich habe nichts verstanden.", ok = false, speak = true)); return }
        phase = VoicePhase.Working(results.first())
        scope.launch { finish(results.first(), runVoiceCommand(results, envWithConfirm)) }
    }

    // Ohne eingebaute Erkennung: Dialog der Spracherkennung (z. B. Google) öffnen.
    val fallbackLauncher = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()) { result ->
        val list = result.data?.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS).orEmpty()
        if (result.resultCode == android.app.Activity.RESULT_OK) execute(list) else phase = VoicePhase.Idle
    }

    fun recognizerIntent() = Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL, android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE, "de-DE")
        putExtra(android.speech.RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        putExtra(android.speech.RecognizerIntent.EXTRA_MAX_RESULTS, 5)
        putExtra(android.speech.RecognizerIntent.EXTRA_PROMPT, "Was soll HomePilot tun?")
        // Gerätenamen als Hinweis, damit „Wand“, „X20“ oder Druckernamen besser erkannt werden.
        if (Build.VERSION.SDK_INT >= 33) putStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_BIASING_STRINGS, ArrayList(bias().distinct().take(100)))
    }

    fun executeHeard() {
        val all = heardSoFar
        resetListening()
        recognizer?.cancel()
        execute(all)
    }

    fun armPause(ms: Long) {
        pauseJob?.cancel()
        pauseJob = scope.launch { delay(ms); if (phase is VoicePhase.Listening && heardSoFar.isNotEmpty()) executeHeard() }
    }

    /** Antippen der Leiste: fertig gesprochen. */
    fun endListening() {
        endRequested = true
        recognizer?.stopListening()
        if (heardSoFar.isNotEmpty()) armPause(1_500)
    }

    fun listenSegment() {
        val r = recognizer ?: return
        val mine = ++listenSession
        r.setRecognitionListener(object : android.speech.RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) { if (mine == listenSession && heardSoFar.isNotEmpty() && !endRequested) armPause(VOICE_TODO_PAUSE_MS) }
            override fun onBeginningOfSpeech() { if (mine == listenSession && heardSoFar.isNotEmpty() && !endRequested) armPause(VOICE_TODO_PAUSE_MS) }
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
            override fun onPartialResults(partialResults: Bundle?) {
                if (mine != listenSession) return
                val part = partialResults?.getStringArrayList(android.speech.SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.takeIf { it.isNotBlank() } ?: return
                if (!endRequested) pauseJob?.cancel()
                if (phase is VoicePhase.Listening) phase = VoicePhase.Listening(listOfNotNull(heardSoFar.firstOrNull(), part).joinToString(" "))
            }
            override fun onResults(results: Bundle?) {
                if (mine != listenSession) return
                pauseJob?.cancel()
                val now = results?.getStringArrayList(android.speech.SpeechRecognizer.RESULTS_RECOGNITION).orEmpty().filter { it.isNotBlank() }
                val all = when { heardSoFar.isEmpty() -> now; now.isEmpty() -> heardSoFar; else -> heardSoFar.map { "$it ${now.first()}" } }
                val patient = if (followUp != null) patientAnswer else all.any { isVoiceTodoStart(voiceNorm(it)) }
                if (!patient || endRequested || now.isEmpty()) { resetListening(); execute(all); return }
                heardSoFar = all
                phase = VoicePhase.Listening(all.first())
                armPause(VOICE_TODO_PAUSE_MS + 2_000) // falls die Erkennung nicht wieder startet
                mainHandler.postDelayed({
                    if (mine == listenSession && phase is VoicePhase.Listening) { if (endRequested) executeHeard() else listenSegment() }
                }, 150)
            }
            override fun onError(error: Int) {
                if (mine != listenSession || phase !is VoicePhase.Listening) return
                // Nach einer Sprechpause kam nichts mehr: mit dem bisher Gesagten weitermachen.
                if (heardSoFar.isNotEmpty()) { executeHeard(); return }
                if (followUp != null && (error == android.speech.SpeechRecognizer.ERROR_NO_MATCH || error == android.speech.SpeechRecognizer.ERROR_SPEECH_TIMEOUT)) {
                    followUp = null
                    finish(null, VoiceReply("Keine Antwort.", ok = false))
                    return
                }
                followUp = null
                val msg = when (error) {
                    android.speech.SpeechRecognizer.ERROR_NO_MATCH, android.speech.SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Nichts verstanden."
                    android.speech.SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Mikrofon nicht erlaubt."
                    android.speech.SpeechRecognizer.ERROR_NETWORK, android.speech.SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Spracherkennung braucht gerade Internet."
                    else -> "Spracherkennung nicht verfügbar (Fehler $error)."
                }
                finish(null, VoiceReply(msg, ok = false))
            }
        })
        r.startListening(recognizerIntent())
    }

    fun listen() {
        hideJob?.cancel()
        resetListening()
        if (recognizer == null) {
            try { fallbackLauncher.launch(recognizerIntent()) } catch (_: Exception) { finish(null, VoiceReply("Auf diesem Handy ist keine Spracherkennung vorhanden.", ok = false)) }
            return
        }
        phase = VoicePhase.Listening("")
        listenSegment()
    }
    listenRef = { listen() }

    val permissionLauncher = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) listen() else finish(null, VoiceReply("Für die Sprachsteuerung braucht HomePilot das Mikrofon.", ok = false))
    }

    fun start() {
        if (recognizer != null && context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        else listen()
    }

    val requests by VoiceLaunch.requests.collectAsState()
    LaunchedEffect(requests) {
        if (requests > VoiceLaunch.handled) {
            VoiceLaunch.handled = requests
            if (phase is VoicePhase.Listening) { endListening(); return@LaunchedEffect }
            start()
        }
    }

    confirm?.let { (title, detail, action) ->
        HomePilotDialog(
            onDismissRequest = { confirm = null },
            title = { Text(title) },
            text = { Text(detail) },
            confirmButton = { TextButton(onClick = { confirm = null; followUp = null; recognizer?.cancel(); action(); finish(null, VoiceReply("Ausgeführt: ${title.removeSuffix("?")}")) }) { Text("Ja") } },
            dismissButton = { TextButton(onClick = { confirm = null; followUp = null; recognizer?.cancel(); finish(null, VoiceReply("Abgebrochen.", ok = false)) }) { Text("Abbrechen") } }
        )
    }

    val current = phase
    if (current is VoicePhase.Idle) return
    val red = Color(0xFFD62828)
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp).clip(RoundedCornerShape(18.dp)).background(panel)
            .border(1.dp, Blue.copy(alpha = 0.35f), RoundedCornerShape(18.dp))
            .clickable { if (current is VoicePhase.Listening) endListening() else { hideJob?.cancel(); phase = VoicePhase.Idle } }
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        when (current) {
            is VoicePhase.Listening -> {
                val pulse = androidx.compose.animation.core.rememberInfiniteTransition(label = "mic")
                val scale by pulse.animateFloat(0.85f, 1.15f, androidx.compose.animation.core.infiniteRepeatable<Float>(tween(600), androidx.compose.animation.core.RepeatMode.Reverse), label = "micScale")
                Box(Modifier.size(38.dp).graphicsLayer { scaleX = scale; scaleY = scale }.clip(CircleShape).background(Blue), contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.Mic, contentDescription = null, tint = Color.White)
                }
                Column(Modifier.weight(1f)) {
                    Text(if (heardSoFar.isNotEmpty()) "Ich höre weiter zu … (antippen = fertig)" else if (followUp != null) "Deine Antwort …" else "Ich höre zu …", color = muted, fontSize = 12.sp)
                    Text(current.partial.ifBlank { "Sag z. B. „Wand blau“" }, color = text, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                IconButton(onClick = { resetListening(); recognizer?.cancel(); followUp = null; phase = VoicePhase.Idle }) { Icon(Icons.Default.Close, contentDescription = "Abbrechen", tint = muted) }
            }
            is VoicePhase.Working -> {
                CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 3.dp, color = Blue)
                Column(Modifier.weight(1f)) {
                    Text("„${current.heard}“", color = text, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            is VoicePhase.Done -> {
                Icon(if (current.reply.ok) Icons.Default.CheckCircle else Icons.Default.Info, contentDescription = null, tint = if (current.reply.ok) Green else red, modifier = Modifier.size(28.dp))
                Column(Modifier.weight(1f)) {
                    current.heard?.let { Text("„$it“", color = muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    Text(current.reply.text, color = text, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                }
                IconButton(onClick = { hideJob?.cancel(); VoiceLaunch.request() }) { Icon(Icons.Default.Mic, contentDescription = "Noch ein Befehl", tint = Blue) }
            }
            VoicePhase.Idle -> {}
        }
    }
}

// --- Homescreen-Widget: ein Mikrofon-Knopf, der HomePilot öffnet und sofort zuhört ---

class HomePilotVoiceWidget : android.appwidget.AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: android.appwidget.AppWidgetManager, ids: IntArray) {
        val intent = Intent(context, MainActivity::class.java).setAction(ACTION_VOICE)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val pending = android.app.PendingIntent.getActivity(context, 4711, intent, android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT)
        ids.forEach { id ->
            val views = android.widget.RemoteViews(context.packageName, R.layout.widget_voice)
            views.setOnClickPendingIntent(R.id.widget_voice_button, pending)
            manager.updateAppWidget(id, views)
        }
    }
}

// ---------------------------------------------------------------------------------------------
// SENEC-Hausakku (seit 1.55.0): nur Werte, die der Adapter senec.0 ohnehin in ioBroker schreibt.
// HomePilot fragt den Speicher nie selbst ab; Live-Werte kommen über das bestehende subscribe("*").
// ---------------------------------------------------------------------------------------------

private object SenecIds {
    const val PV = "senec.0.ENERGY.GUI_INVERTER_POWER"
    const val HOUSE = "senec.0.ENERGY.GUI_HOUSE_POW"
    /** Positiv = Netzbezug, negativ = Einspeisung. */
    const val GRID = "senec.0.ENERGY.GUI_GRID_POW"
    /** Positiv = Akku lädt, negativ = Akku entlädt. */
    const val BATTERY = "senec.0.ENERGY.GUI_BAT_DATA_POWER"
    const val SOC = "senec.0.ENERGY.GUI_BAT_DATA_FUEL_CHARGE"
    const val STATUS = "senec.0.ENERGY.STAT_STATE_Text"
    const val BATTERY_TEMP = "senec.0.TEMPMEASURE.BATTERY_TEMP"
    const val ENERGY_PATTERN = "senec.0.ENERGY.*"
    /** Tageswerte aus dem SENEC-Portal (App-API des Adapters). */
    const val TODAY_PATTERN = "senec.0._api.Anlagen.*.Dashboard.today.*"
    val TODAY = Regex("""^senec\.0\._api\.Anlagen\.[^.]+\.Dashboard\.today\.([A-Za-z]+)$""")
}

private data class SenecToday(val generatedWh: Double?, val consumedWh: Double?, val gridDrawWh: Double?, val gridFeedWh: Double?,
    val batteryChargeWh: Double?, val batteryDischargeWh: Double?, val selfSufficiency: Double?)

private data class SenecSnapshot(val pv: Double?, val house: Double?, val grid: Double?, val battery: Double?, val soc: Double?,
    val status: String?, val today: SenecToday?) {
    val available: Boolean get() = soc != null || pv != null || house != null
}

/** „LADEN (14)“ → „Laden“: Statuscode des Adapters weg, normale Schreibweise. */
private fun senecStatusText(raw: String?): String? = raw
    ?.replace(Regex("""\s*\(\d+\)\s*$"""), "")?.trim()
    ?.lowercase(java.util.Locale.GERMANY)
    ?.replaceFirstChar { it.titlecase(java.util.Locale.GERMANY) }
    ?.takeIf { it.isNotBlank() }

private fun readSenec(client: IoBrokerClient): SenecSnapshot {
    val todayIds = client.cachedIds("senec.0._api.Anlagen.").mapNotNull { id -> SenecIds.TODAY.find(id)?.groupValues?.get(1)?.let { it to id } }.toMap()
    fun t(key: String) = todayIds[key]?.let { client.cachedNumber(it) }
    val today = if (todayIds.isEmpty()) null else SenecToday(t("powerGenerationInWh"), t("powerConsumptionInWh"), t("gridDrawInWh"), t("gridFeedInInWh"),
        t("batteryChargeInWh"), t("batteryDischargeInWh"), t("selfSufficiencyInPercent"))
    return SenecSnapshot(client.cachedNumber(SenecIds.PV), client.cachedNumber(SenecIds.HOUSE), client.cachedNumber(SenecIds.GRID),
        client.cachedNumber(SenecIds.BATTERY), client.cachedNumber(SenecIds.SOC), senecStatusText(client.cachedText(SenecIds.STATUS)),
        today?.takeIf { listOf(it.generatedWh, it.consumedWh, it.gridDrawWh, it.gridFeedWh).any { v -> v != null } })
}

/**
 * Aktuelle SENEC-Werte. Beim ersten Mal einmal aus ioBroker gelesen, danach nur aus dem Zwischenspeicher,
 * den die laufende ioBroker-Verbindung ohnehin aktuell hält (alle 3 s neu angezeigt, keine Abfragen).
 */
@Composable
private fun rememberSenec(client: IoBrokerClient, connected: Boolean): SenecSnapshot {
    var snap by remember { mutableStateOf(readSenec(client)) }
    LaunchedEffect(connected) {
        if (!connected) return@LaunchedEffect
        if (client.cachedNumber(SenecIds.SOC) == null) client.getStatesPattern(SenecIds.ENERGY_PATTERN) { snap = readSenec(client) }
        if (snap.today == null) client.getStatesPattern(SenecIds.TODAY_PATTERN) { snap = readSenec(client) }
        while (true) { snap = readSenec(client); delay(3_000) }
    }
    return snap
}

private fun senecW(value: Double?): String = when {
    value == null -> "–"
    abs(value) >= 1000 -> String.format(java.util.Locale.GERMANY, "%.1f kW", value / 1000.0)
    else -> String.format(java.util.Locale.GERMANY, "%.0f W", value)
}
private fun senecKwh(wh: Double?): String = wh?.let { String.format(java.util.Locale.GERMANY, "%.1f kWh", it / 1000.0) } ?: "–"
private fun senecPercent(v: Double?): String = v?.let { String.format(java.util.Locale.GERMANY, "%.0f %%", it) } ?: "–"
private const val SENEC_FLOW_MIN_W = 5.0

/** SENEC lässt immer 1 % im Akku: gerundet höchstens 1 % heißt „leer“. */
private fun senecEmpty(soc: Double?): Boolean = soc != null && soc.roundToInt() <= 1
/** Gerundet 100 % heißt „voll“ (seit 1.62.0). */
private fun senecFull(soc: Double?): Boolean = soc != null && soc.roundToInt() >= 100

/** Kompakte Werte für die Energie-Kachel der Startseite. */
@Composable
private fun SenecMiniGrid(s: SenecSnapshot, text: Color) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val red = Color(0xFFD62828)
    @Composable
    fun Cell(modifier: Modifier, icon: ImageVector, label: String, value: String, color: Color = text) {
        Row(modifier.clip(RoundedCornerShape(12.dp)).background(Blue.copy(alpha = 0.08f)).padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = Blue, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Column {
                Text(label, color = muted, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(value, color = color, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1)
            }
        }
    }
    val grid = s.grid
    Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(vertical = 2.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Cell(Modifier.weight(1f), Icons.Default.SolarPower, "PV", senecW(s.pv))
            Cell(Modifier.weight(1f), Icons.Default.BatteryChargingFull, "Akku" + (s.status?.replace(Regex("^Akku\\s+", RegexOption.IGNORE_CASE), "")?.let { " · $it" } ?: ""), senecPercent(s.soc))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Cell(Modifier.weight(1f), Icons.Default.Home, "Haus", senecW(s.house))
            when {
                grid == null -> Cell(Modifier.weight(1f), Icons.Default.ElectricalServices, "Netz", "–")
                grid > SENEC_FLOW_MIN_W -> Cell(Modifier.weight(1f), Icons.Default.ElectricalServices, "Netzbezug", senecW(grid), red)
                grid < -SENEC_FLOW_MIN_W -> Cell(Modifier.weight(1f), Icons.Default.ElectricalServices, "Einspeisung", senecW(-grid), Green)
                else -> Cell(Modifier.weight(1f), Icons.Default.ElectricalServices, "Netz", "0 W")
            }
        }
    }
}

/** Energiefluss: PV oben, Netz links, Akku rechts, Haus unten; aktive Wege kräftig, ruhende blass. */
@Composable
private fun SenecFlowCard(s: SenecSnapshot, panel: Color, text: Color, onBattery: () -> Unit) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val red = Color(0xFFD62828)
    val pv = s.pv ?: 0.0
    val grid = s.grid ?: 0.0
    val bat = s.battery ?: 0.0
    val house = s.house ?: 0.0
    @Composable
    fun Node(modifier: Modifier, icon: ImageVector, title: String, value: String, valueColor: Color = text) {
        Column(modifier.width(112.dp).clip(RoundedCornerShape(14.dp)).background(panel).padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, null, tint = Blue, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(4.dp))
                Text(title, color = muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(value, color = valueColor, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1)
        }
    }
    CardBlock(panel, text, "Energiefluss", s.status?.let { "Hausakku: $it" } ?: "Live vom SENEC-Speicher", Icons.Default.SolarPower) {
        Box(Modifier.fillMaxWidth().height(206.dp).padding(vertical = 4.dp)) {
            Canvas(Modifier.fillMaxSize()) {
                val center = Offset(size.width / 2f, size.height / 2f)
                fun line(to: Offset, color: Color, active: Boolean) =
                    drawLine(color.copy(alpha = if (active) 0.9f else 0.2f), center, to, strokeWidth = if (active) 6f else 3f, cap = StrokeCap.Round)
                line(Offset(size.width / 2f, 20f), Green, pv >= SENEC_FLOW_MIN_W)
                line(Offset(40f, size.height / 2f), if (grid > 0) red else Green, abs(grid) >= SENEC_FLOW_MIN_W)
                line(Offset(size.width - 40f, size.height / 2f), Green, abs(bat) >= SENEC_FLOW_MIN_W)
                line(Offset(size.width / 2f, size.height - 20f), Blue, house >= SENEC_FLOW_MIN_W)
                drawCircle(Blue, 9f, center)
            }
            Node(Modifier.align(Alignment.TopCenter), Icons.Default.SolarPower, "PV", senecW(s.pv))
            Node(Modifier.align(Alignment.CenterStart), Icons.Default.ElectricalServices,
                when { grid > SENEC_FLOW_MIN_W -> "Netzbezug"; grid < -SENEC_FLOW_MIN_W -> "Einspeisung"; else -> "Netz" },
                if (s.grid == null) "–" else senecW(abs(grid)), when { grid > SENEC_FLOW_MIN_W -> red; grid < -SENEC_FLOW_MIN_W -> Green; else -> text })
            Node(Modifier.align(Alignment.CenterEnd).clip(RoundedCornerShape(14.dp)).clickable(onClick = onBattery), Icons.Default.BatteryChargingFull,
                "Akku " + senecPercent(s.soc),
                when { s.battery == null -> "–"; bat > SENEC_FLOW_MIN_W -> "+" + senecW(bat); bat < -SENEC_FLOW_MIN_W -> "−" + senecW(-bat); senecEmpty(s.soc) -> "leer"; senecFull(s.soc) -> "voll"; else -> "ruht" })
            Node(Modifier.align(Alignment.BottomCenter), Icons.Default.Home, "Haus", senecW(s.house))
        }
        Text("Akku antippen für Details. + lädt, − gibt Strom ab.", color = muted, fontSize = 11.sp)
    }
}

@Composable
private fun SenecTodayCard(t: SenecToday, panel: Color, text: Color) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    @Composable
    fun Pair2(l1: String, v1: String, l2: String, v2: String) {
        Row(Modifier.fillMaxWidth()) {
            Row(Modifier.weight(1f)) { Text("$l1 ", color = muted, fontSize = 13.sp); Text(v1, color = text, fontWeight = FontWeight.SemiBold, fontSize = 13.sp) }
            Row(Modifier.weight(1f)) { Text("$l2 ", color = muted, fontSize = 13.sp); Text(v2, color = text, fontWeight = FontWeight.SemiBold, fontSize = 13.sp) }
        }
    }
    CardBlock(panel, text, "Heute", "Stand laut SENEC-Portal, nicht minutengenau", Icons.Default.Today) {
        Pair2("Erzeugt", senecKwh(t.generatedWh), "Verbraucht", senecKwh(t.consumedWh))
        Pair2("Netzbezug", senecKwh(t.gridDrawWh), "Eingespeist", senecKwh(t.gridFeedWh))
        Pair2("Akku geladen", senecKwh(t.batteryChargeWh), "Akku entladen", senecKwh(t.batteryDischargeWh))
        if (t.selfSufficiency != null) Pair2("Autarkie", senecPercent(t.selfSufficiency), "", "")
    }
}

private data class SenecBattery(val tempC: Double?, val soh: List<Double>, val cycles: List<Double>, val cellsMv: List<Double>)

/** Zahlen eines Datenpunkts: Einzelwert, JSON-Array oder Unterpunkte `.0`, `.1` … (so legt der Adapter Arrays an). */
private fun senecNumbers(client: IoBrokerClient, base: String): List<Double> {
    fun fromArray(arr: JSONArray) = (0 until arr.length()).mapNotNull { i -> if (arr.isNull(i)) null else arr.optDouble(i).takeIf { it.isFinite() } }
    when (val raw = client.cachedRaw(base)) {
        is JSONArray -> return fromArray(raw)
        is Number -> return listOf(raw.toDouble())
        is String -> if (raw.trim().startsWith("[")) runCatching { JSONArray(raw) }.getOrNull()?.let { return fromArray(it) }
            else raw.toDoubleOrNull()?.let { return listOf(it) }
    }
    return client.cachedIds("$base.").mapNotNull { id -> id.removePrefix("$base.").toIntOrNull()?.let { it to id } }
        .sortedBy { it.first }.mapNotNull { client.cachedNumber(it.second) }
}

private fun readSenecBattery(client: IoBrokerClient): SenecBattery {
    val cells = listOf("A", "B", "C", "D").flatMap { m -> senecNumbers(client, "senec.0.BMS.CELL_VOLTAGES_MODULE_$m") }.filter { it > 0 }
        .let { list -> if (list.isNotEmpty() && list.all { it < 10 }) list.map { it * 1000 } else list }
    return SenecBattery(
        tempC = client.cachedNumber(SenecIds.BATTERY_TEMP),
        soh = senecNumbers(client, "senec.0.BMS.SOH").filter { it > 0 },
        cycles = senecNumbers(client, "senec.0.BMS.CYCLES").filter { it > 0 },
        cellsMv = cells
    )
}

/** Seite „Hausakku“ (Tab.BATTERY): Ladestand, Zustand und Zellspannungen; BMS-Werte einmal je Minute aus ioBroker. */
@Composable
private fun SenecBatteryScreen(connected: Boolean, client: IoBrokerClient, panel: Color, text: Color) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val s = rememberSenec(client, connected)
    var details by remember { mutableStateOf(readSenecBattery(client)) }
    LaunchedEffect(connected) {
        if (connected) while (true) {
            client.getStatesPattern("senec.0.BMS.*") { details = readSenecBattery(client) }
            client.getStatesPattern("senec.0.TEMPMEASURE.*") { details = readSenecBattery(client) }
            delay(60_000)
        }
    }
    Text("Hausakku", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = text)
    if (!s.available) {
        Text(if (connected) "Keine Werte vom SENEC-Adapter (senec.0) gefunden." else "Keine Verbindung zu ioBroker.", color = muted)
        return
    }
    val bat = s.battery ?: 0.0
    CardBlock(panel, text, "Ladestand", s.status ?: "", Icons.Default.BatteryChargingFull) {
        Text(senecPercent(s.soc), fontSize = 30.sp, fontWeight = FontWeight.Bold, color = Blue)
        val fraction = ((s.soc ?: 0.0) / 100.0).coerceIn(0.0, 1.0).toFloat()
        Box(Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(5.dp)).background(Blue.copy(alpha = 0.15f))) {
            Box(Modifier.fillMaxWidth(fraction).height(10.dp).clip(RoundedCornerShape(5.dp)).background(Green))
        }
        Text(when { s.battery == null -> "Leistung unbekannt"; bat > SENEC_FLOW_MIN_W -> "Lädt mit ${senecW(bat)}"; bat < -SENEC_FLOW_MIN_W -> "Gibt ${senecW(-bat)} ans Haus ab"; else -> "Ruht" },
            color = text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
    CardBlock(panel, text, "Zustand", "Werte des Batteriemanagements", Icons.Default.HealthAndSafety) {
        @Composable
        fun Line(label: String, value: String) {
            Row(Modifier.fillMaxWidth()) { Text(label, color = muted, fontSize = 13.sp, modifier = Modifier.weight(1f)); Text(value, color = text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
        }
        Line("Temperatur", details.tempC?.let { String.format(java.util.Locale.GERMANY, "%.1f °C", it) } ?: "–")
        Line("Gesundheit", if (details.soh.isEmpty()) "–" else details.soh.joinToString(" · ") { senecPercent(it) })
        Line("Ladezyklen", if (details.cycles.isEmpty()) "–" else details.cycles.joinToString(" · ") { String.format(java.util.Locale.GERMANY, "%.0f", it) })
    }
    val cells = details.cellsMv
    if (cells.isNotEmpty()) CardBlock(panel, text, "Zellspannungen", "${cells.size} Zellen", Icons.Default.BarChart) {
        val min = cells.min(); val max = cells.max()
        Row(Modifier.fillMaxWidth().height(70.dp), horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.Bottom) {
            cells.forEach { mv ->
                val share = if (max - min < 1.0) 1f else (0.25 + 0.75 * (mv - min) / (max - min)).toFloat()
                val color = when (mv) { min -> Color(0xFFE29A25); max -> Green; else -> Blue.copy(alpha = 0.6f) }
                Box(Modifier.weight(1f).fillMaxHeight(share).clip(RoundedCornerShape(3.dp)).background(color))
            }
        }
        Text(String.format(java.util.Locale.GERMANY, "Niedrigste %.0f mV · höchste %.0f mV · Abweichung %.0f mV", min, max, max - min), color = text, fontSize = 12.sp)
        Text("Aussagekräftig bei mittlerem Ladestand (30–70 %). Leer oder voll gehen die Zellen naturgemäß weiter auseinander.", color = muted, fontSize = 11.sp)
    }
}

// --- Sprache: Strom, PV und Hausakku (seit 1.55.0) ---
private fun voiceWatt(v: Double): String = if (abs(v) >= 1000) voiceFmt(v / 1000.0, 1) + " Kilowatt" else voiceFmt(v) + " Watt"
private fun voiceKwh(wh: Double?): String? = wh?.let { voiceFmt(it / 1000.0, 1) + " Kilowattstunden" }

private suspend fun voiceSenec(cmd: String, env: VoiceEnv): VoiceReply? {
    val akku = voiceHasPrefix(cmd, "akku", "hausakku", "speicher", "stromspeicher")
    val pv = voiceHasPrefix(cmd, "pv", "solar", "photovoltaik", "erzeug")
    val grid = voiceHasPrefix(cmd, "einspeis", "netzbezug", "speisen") || voiceHas(cmd, "netz")
    val autark = voiceHasPrefix(cmd, "autark")
    if (!(akku || pv || grid || autark)) return null
    val soc = env.num(SenecIds.SOC)
    val pvNow = env.num(SenecIds.PV)
    if (soc == null && pvNow == null) return null // kein SENEC-Adapter: anderen Befehlen überlassen
    if (voiceHas(cmd, "heute") || autark) {
        var today = readSenec(env.client).today
        if (today == null) {
            voiceAwait<Map<String, JSONObject>> { done -> env.client.getStatesPattern(SenecIds.TODAY_PATTERN) { done(it) } }
            today = readSenec(env.client).today
        }
        if (today == null) return VoiceReply("Für heute liegen noch keine Werte vom SENEC-Portal vor.", speak = true)
        val parts = listOfNotNull(
            voiceKwh(today.generatedWh)?.let { "erzeugt $it" },
            voiceKwh(today.consumedWh)?.let { "verbraucht $it" },
            voiceKwh(today.gridDrawWh)?.let { "aus dem Netz $it" },
            voiceKwh(today.gridFeedWh)?.let { "eingespeist $it" })
        val self = today.selfSufficiency?.let { " Autarkie ${voiceFmt(it)} Prozent." } ?: ""
        return VoiceReply("Heute " + voiceListText(parts) + "." + self, speak = true, long = true)
    }
    val bat = env.num(SenecIds.BATTERY)
    val house = env.num(SenecIds.HOUSE)
    val g = env.num(SenecIds.GRID)
    fun gridText(): String? = g?.let { when { it > SENEC_FLOW_MIN_W -> "Aus dem Netz kommen ${voiceWatt(it)}."; it < -SENEC_FLOW_MIN_W -> "Wir speisen ${voiceWatt(-it)} ein."; else -> "Über das Netz fließt gerade kaum Strom." } }
    if (akku) {
        if (senecEmpty(soc) && (bat == null || abs(bat) <= SENEC_FLOW_MIN_W)) return VoiceReply("Der Hausakku ist leer.", speak = true)
        if (senecFull(soc) && (bat == null || abs(bat) <= SENEC_FLOW_MIN_W)) return VoiceReply("Der Hausakku ist voll.", speak = true)
        val head = soc?.let { "Der Hausakku ist zu ${voiceFmt(it)} Prozent geladen" } ?: "Der Ladestand ist unbekannt"
        val flow = when { bat == null -> ""; bat > SENEC_FLOW_MIN_W -> " und lädt mit ${voiceWatt(bat)}"; bat < -SENEC_FLOW_MIN_W -> " und gibt ${voiceWatt(-bat)} ans Haus ab"; else -> "" }
        return VoiceReply("$head$flow.", speak = true)
    }
    if (grid && !pv) return VoiceReply(gridText() ?: "Der Netzwert ist gerade unbekannt.", speak = true)
    val pvText = pvNow?.let { if (it < SENEC_FLOW_MIN_W) "Die PV erzeugt gerade nichts." else "Die PV erzeugt gerade ${voiceWatt(it)}." } ?: "Der PV-Wert ist gerade unbekannt."
    val houseText = house?.let { " Das Haus braucht ${voiceWatt(it)}." } ?: ""
    return VoiceReply(pvText + houseText + (gridText()?.let { " $it" } ?: ""), speak = true)
}
