package de.homepilot.app

import android.Manifest
import android.app.AlarmManager
import android.app.DatePickerDialog
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.TimePickerDialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.drawable.Icon as PlatformIcon
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID

private val TodoBlue = Color(0xFF1769AA)
private val TodoGreen = Color(0xFF16845B)
private val TodoRed = Color(0xFFC62828)

private const val MINUTE_MS = 60_000L

internal enum class TodoUrgency(val label: String, val rank: Int, val color: Color) {
    LOW("Niedrig", 0, Color(0xFF7A8797)),
    NORMAL("Normal", 1, TodoBlue),
    HIGH("Hoch", 2, Color(0xFFE29A25)),
    URGENT("Dringend", 3, TodoRed);

    companion object {
        fun from(raw: String?) = entries.firstOrNull { it.name == raw } ?: NORMAL
    }
}

/** Ein ToDo. Wird mit ioBroker und gekoppelten Smartphones abgeglichen (pro Eintrag, neuere Änderung gewinnt). */
/** Unterpunkt eines ToDos (seit 1.50.0), z. B. „Milch“ im ToDo „Einkaufen“. */
internal data class TodoSubtask(val id: String, val text: String, val done: Boolean = false) {
    fun toJson(): JSONObject = JSONObject().put("id", id).put("text", text).put("done", done)
    companion object {
        fun fromJson(json: JSONObject?): TodoSubtask? {
            val text = json?.optString("text")?.takeIf { it.isNotBlank() } ?: return null
            return TodoSubtask(json.optString("id").ifBlank { UUID.randomUUID().toString() }, text, json.optBoolean("done", false))
        }
    }
}

internal data class TodoItem(
    val id: String,
    val title: String,
    val description: String = "",
    val urgency: TodoUrgency = TodoUrgency.NORMAL,
    /** Fälligkeit als Zeitpunkt (Datum + Uhrzeit), null = keine Fälligkeit. */
    val dueAt: Long? = null,
    /** Erinnerungen, jeweils so viele Minuten vor der Fälligkeit (leer = keine Erinnerung). */
    val reminders: List<Int> = emptyList(),
    val done: Boolean = false,
    val doneAt: Long? = null,
    val createdAt: Long = System.currentTimeMillis(),
    /** Anzeigename des Kontos, das das ToDo angelegt hat. */
    val createdBy: String = "",
    val updatedAt: Long = System.currentTimeMillis(),
    /** Abhakbare Unterpunkte (seit 1.50.0). */
    val subtasks: List<TodoSubtask> = emptyList()
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("title", title)
        put("description", description)
        put("urgency", urgency.name)
        dueAt?.let { put("dueAt", it) }
        if (reminders.isNotEmpty()) {
            put("reminders", JSONArray().apply { reminders.distinct().sorted().forEach { put(it) } })
            // Für HomePilot bis 1.34 (kannte nur eine Erinnerung).
            put("reminderMinutesBefore", reminders.minOrNull())
        }
        put("done", done)
        doneAt?.let { put("doneAt", it) }
        put("createdAt", createdAt)
        put("createdBy", createdBy)
        put("updatedAt", updatedAt)
        if (subtasks.isNotEmpty()) put("subtasks", JSONArray().apply { subtasks.forEach { put(it.toJson()) } })
    }

    companion object {
        fun fromJson(json: JSONObject): TodoItem? {
            val id = json.optString("id").takeIf { it.isNotBlank() } ?: return null
            val title = json.optString("title").takeIf { it.isNotBlank() } ?: return null
            fun optLong(key: String) = if (json.has(key) && !json.isNull(key)) json.optLong(key) else null
            val createdAt = json.optLong("createdAt", 0L)
            return TodoItem(
                id = id,
                title = title,
                description = json.optString("description"),
                urgency = TodoUrgency.from(json.optString("urgency")),
                dueAt = optLong("dueAt"),
                reminders = json.optJSONArray("reminders")?.let { array ->
                    (0 until array.length()).mapNotNull { i -> array.optInt(i, -1).takeIf { it >= 0 } }.distinct().sorted()
                } ?: listOfNotNull(optLong("reminderMinutesBefore")?.toInt()),
                done = json.optBoolean("done", false),
                doneAt = optLong("doneAt"),
                createdAt = createdAt,
                createdBy = json.optString("createdBy"),
                updatedAt = json.optLong("updatedAt", createdAt),
                subtasks = json.optJSONArray("subtasks")?.let { array -> (0 until array.length()).mapNotNull { TodoSubtask.fromJson(array.optJSONObject(it)) } }.orEmpty()
            )
        }
    }
}

/**
 * Eine ToDo-Liste (persönliche Liste eines Kontos oder die gemeinsame Liste) als synchronisiertes
 * Dokument. Gelöschte Einträge bleiben als Löschmarke ([deleted]) erhalten, damit andere Geräte sie
 * nicht wieder einspielen.
 */
internal data class TodoDoc(
    val items: Map<String, TodoItem> = emptyMap(),
    val deleted: Map<String, Long> = emptyMap()
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("schemaVersion", SCHEMA_VERSION)
        put("items", JSONArray().apply { items.values.sortedBy { it.id }.forEach { put(it.toJson()) } })
        put("deleted", JSONObject().apply { deleted.toSortedMap().forEach { (id, at) -> put(id, at) } })
    }

    /** Vergleich ohne Rücksicht auf Reihenfolge/Formatierung. */
    fun sameAs(other: TodoDoc) = toJson().toString() == other.toJson().toString()

    companion object {
        const val SCHEMA_VERSION = 1
        /** Löschmarken werden nach 90 Tagen entfernt. */
        private const val TOMBSTONE_TTL_MS = 90L * 24 * 60 * 60 * 1000

        fun fromJson(json: JSONObject): TodoDoc? {
            val version = json.optInt("schemaVersion", -1)
            if (version !in 1..SCHEMA_VERSION) return null
            val array = json.optJSONArray("items") ?: JSONArray()
            val items = (0 until array.length()).mapNotNull { array.optJSONObject(it)?.let(TodoItem::fromJson) }.associateBy { it.id }
            val deletedJson = json.optJSONObject("deleted") ?: JSONObject()
            val deleted = LinkedHashMap<String, Long>()
            deletedJson.keys().forEach { key -> deleted[key] = deletedJson.optLong(key) }
            return TodoDoc(items, deleted)
        }

        /** Führt zwei Stände eintragsweise zusammen; das Ergebnis ist auf allen Geräten gleich. */
        fun merge(a: TodoDoc, b: TodoDoc, now: Long = System.currentTimeMillis()): TodoDoc {
            val deleted = HashMap<String, Long>()
            (a.deleted.keys + b.deleted.keys).forEach { id ->
                val at = maxOf(a.deleted[id] ?: 0L, b.deleted[id] ?: 0L)
                if (at > now - TOMBSTONE_TTL_MS) deleted[id] = at
            }
            val items = HashMap<String, TodoItem>()
            (a.items.keys + b.items.keys).forEach { id ->
                val x = a.items[id]
                val y = b.items[id]
                val winner = when {
                    x == null -> y
                    y == null -> x
                    x.updatedAt != y.updatedAt -> if (x.updatedAt > y.updatedAt) x else y
                    else -> if (x.toJson().toString() >= y.toJson().toString()) x else y
                } ?: return@forEach
                val deletedAt = deleted[id]
                if (deletedAt != null && deletedAt >= winner.updatedAt) return@forEach
                items[id] = winner
            }
            // Löschmarken, die von einer neueren Änderung überholt wurden, entfallen.
            items.keys.forEach { deleted.remove(it) }
            return TodoDoc(items, deleted)
        }
    }
}

/** Liste, zu der ein ToDo gehört. */
internal enum class TodoScope { PERSONAL, SHARED }

internal data class TodoEntry(val item: TodoItem, val scope: TodoScope) {
    val id get() = item.id
}

internal enum class TodoSort(val label: String) {
    DUE("Fälligkeit"),
    URGENCY("Dringlichkeit"),
    NAME("Name"),
    CREATED("Erstellt"),
    MANUAL("Eigene Reihenfolge")
}

/** ioBroker-Datenpunkte der ToDo-Listen. */
internal object TodoIoBrokerIds {
    const val SHARED = "0_userdata.0.HomePilot.todos.shared"
    fun user(username: String) = "0_userdata.0.HomePilot.todos.users.${homePilotProfileIdSegment(username.trim().lowercase())}"
}

/**
 * Lokale Kopie aller ToDo-Listen dieses Smartphones: die gemeinsame Liste und die persönlichen
 * Listen der Konten, die hier angemeldet waren. Angezeigt und erinnert werden die gemeinsame Liste
 * und die Liste des angemeldeten Kontos. Erinnerungszustand („schon erinnert“, „erneut erinnern“)
 * gilt nur für dieses Smartphone und wird nicht abgeglichen.
 */
internal object TodoStore {
    private const val PREFS = "homepilot_todos"
    private const val DOC_PREFIX = "doc:"
    const val SHARED_KEY = "shared"
    private const val KEY_ACTIVE_USER = "activeUser"
    private const val KEY_ACTIVE_NAME = "activeDisplayName"
    private const val KEY_REMINDER_STATE = "reminderState"
    private const val KEY_PENDING = "pendingReminders"
    /** Liste aus 1.32.0 (nur lokal, ohne Konto) – wird beim ersten Anmelden in die persönliche Liste übernommen. */
    private const val KEY_LEGACY_ITEMS = "items"
    const val KEY_SORT = "sort"
    const val KEY_SORT_DESC = "sortDescending"
    const val KEY_FILTER = "filter"
    /** Eigene Reihenfolge (in den allgemeinen HomePilot-Einstellungen, wird mit dem Benutzerprofil abgeglichen). */
    const val MANUAL_ORDER_KEY = "todoOrder"
    private const val MAX_DOCS = 200

    fun userKey(username: String) = "user:" + username.trim().lowercase()

    /** Erinnerungszustand pro ToDo auf diesem Gerät. */
    /**
     * [firedFor]: Erinnerungszeitpunkte bis einschließlich dieses Zeitpunkts sind erledigt.
     * [key]: Fälligkeit/Erinnerungen, für die dieser Zustand gilt – ändern sie sich, beginnt er neu.
     */
    internal data class ReminderState(val firedFor: Long? = null, val snoozeUntil: Long? = null, val key: String? = null)

    private val lock = Any()
    private var prefs: SharedPreferences? = null
    private val docs = HashMap<String, TodoDoc>()
    private val reminderStates = HashMap<String, ReminderState>()
    private var activeUser = ""
    private var activeDisplayName = ""
    private val entriesFlow = MutableStateFlow<List<TodoEntry>>(emptyList())
    private val pendingFlow = MutableStateFlow<List<String>>(emptyList())
    private val changeFlow = MutableStateFlow(0)
    private val reminderFlow = MutableStateFlow<Map<String, ReminderState>>(emptyMap())

    /** Sichtbare ToDos: gemeinsame Liste + Liste des angemeldeten Kontos. */
    val entries: StateFlow<List<TodoEntry>> get() = entriesFlow
    /** Ausgelöste Erinnerungen, die in der App noch nicht beantwortet wurden. */
    val pending: StateFlow<List<String>> get() = pendingFlow
    /** Zählt lokale Änderungen hoch (Auslöser für den Abgleich mit ioBroker). */
    val localChanges: StateFlow<Int> get() = changeFlow
    val reminderStatesFlow: StateFlow<Map<String, ReminderState>> get() = reminderFlow

    fun init(context: Context) {
        synchronized(lock) {
            if (prefs != null) return
            val p = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            prefs = p
            p.all.keys.filter { it.startsWith(DOC_PREFIX) }.forEach { key ->
                val doc = runCatching { TodoDoc.fromJson(JSONObject(p.getString(key, "{}") ?: "{}")) }.getOrNull()
                if (doc != null) docs[key.removePrefix(DOC_PREFIX)] = doc
            }
            runCatching {
                val json = JSONObject(p.getString(KEY_REMINDER_STATE, "{}") ?: "{}")
                json.keys().forEach { id ->
                    val s = json.optJSONObject(id) ?: return@forEach
                    fun optLong(key: String) = if (s.has(key) && !s.isNull(key)) s.optLong(key) else null
                    reminderStates[id] = ReminderState(optLong("firedFor"), optLong("snoozeUntil"), s.optString("key").takeIf { it.isNotBlank() })
                }
            }
            activeUser = p.getString(KEY_ACTIVE_USER, "").orEmpty()
            activeDisplayName = p.getString(KEY_ACTIVE_NAME, "").orEmpty()
            pendingFlow.value = runCatching {
                val array = JSONArray(p.getString(KEY_PENDING, "[]") ?: "[]")
                (0 until array.length()).mapNotNull { array.optString(it).takeIf(String::isNotBlank) }
            }.getOrDefault(emptyList())
            publish()
        }
    }

    fun prefs(context: Context): SharedPreferences { init(context); return prefs!! }

    fun activeUser(): String = activeUser
    fun activeDisplayName(): String = activeDisplayName

    private fun visibleKeys(): List<String> = listOf(SHARED_KEY, userKey(activeUser))

    /** Muss unter [lock] aufgerufen werden. */
    private fun publish() {
        val list = ArrayList<TodoEntry>()
        docs[userKey(activeUser)]?.items?.values?.forEach { list.add(TodoEntry(it, TodoScope.PERSONAL)) }
        docs[SHARED_KEY]?.items?.values?.forEach { list.add(TodoEntry(it, TodoScope.SHARED)) }
        entriesFlow.value = list
        pendingFlow.value = pendingFlow.value.filter { id -> list.any { it.id == id && !it.item.done } }
        reminderFlow.value = HashMap(reminderStates)
    }

    private fun persistDoc(key: String) {
        val p = prefs ?: return
        val doc = docs[key] ?: return
        p.edit().putString(DOC_PREFIX + key, doc.toJson().toString()).commit()
    }

    private fun persistMeta() {
        val p = prefs ?: return
        p.edit()
            .putString(KEY_PENDING, JSONArray(pendingFlow.value).toString())
            .putString(KEY_REMINDER_STATE, JSONObject().apply {
                reminderStates.forEach { (id, s) ->
                    put(id, JSONObject().apply {
                        s.firedFor?.let { put("firedFor", it) }
                        s.snoozeUntil?.let { put("snoozeUntil", it) }
                        s.key?.let { put("key", it) }
                    })
                }
            }.toString())
            .commit()
    }

    /** Angemeldetes Konto setzen (leer = abgemeldet). Plant Erinnerungen passend neu. */
    fun setActiveUser(context: Context, username: String, displayName: String) {
        init(context)
        val normalized = username.trim().lowercase()
        val before: List<TodoEntry>
        synchronized(lock) {
            before = entriesFlow.value
            activeUser = normalized
            activeDisplayName = displayName.trim()
            val p = prefs!!
            p.edit().putString(KEY_ACTIVE_USER, normalized).putString(KEY_ACTIVE_NAME, activeDisplayName).commit()
            // Liste aus 1.32.0 einmalig in die persönliche Liste des ersten angemeldeten Kontos übernehmen.
            val legacy = p.getString(KEY_LEGACY_ITEMS, null)
            if (normalized.isNotBlank() && legacy != null) {
                val items = runCatching {
                    val array = JSONArray(legacy)
                    (0 until array.length()).mapNotNull { array.optJSONObject(it)?.let(TodoItem::fromJson) }
                }.getOrDefault(emptyList())
                val key = userKey(normalized)
                val now = System.currentTimeMillis()
                val current = docs[key] ?: TodoDoc()
                docs[key] = current.copy(items = current.items + items.associate { it.id to it.copy(createdBy = activeDisplayName, updatedAt = now) })
                persistDoc(key)
                p.edit().remove(KEY_LEGACY_ITEMS).commit()
                changeFlow.value++
            }
            publish()
        }
        (before.map { it.id } - entriesFlow.value.map { it.id }.toSet()).forEach {
            TodoReminders.cancel(context, it)
            TodoReminders.cancelNotification(context, it)
        }
        TodoReminders.rescheduleAll(context)
    }

    fun entry(id: String): TodoEntry? = entriesFlow.value.firstOrNull { it.id == id }
    fun get(id: String): TodoItem? = entry(id)?.item
    fun reminderState(id: String): ReminderState = synchronized(lock) { reminderStates[id] ?: ReminderState() }

    fun setReminderState(context: Context, id: String, state: ReminderState) {
        init(context)
        synchronized(lock) {
            reminderStates[id] = state
            reminderFlow.value = HashMap(reminderStates)
            persistMeta()
        }
    }

    /** Lokale Änderung: speichert in der Liste [scope] (und entfernt das ToDo ggf. aus der anderen Liste). */
    fun save(context: Context, item: TodoItem, scope: TodoScope) {
        init(context)
        val stamped = item.copy(updatedAt = maxOf(System.currentTimeMillis(), item.updatedAt + 1))
        synchronized(lock) {
            val target = if (scope == TodoScope.SHARED) SHARED_KEY else userKey(activeUser)
            visibleKeys().filter { it != target }.forEach { other ->
                val doc = docs[other] ?: return@forEach
                if (stamped.id in doc.items) {
                    docs[other] = doc.copy(items = doc.items - stamped.id, deleted = doc.deleted + (stamped.id to stamped.updatedAt - 1))
                    persistDoc(other)
                }
            }
            val doc = docs[target] ?: TodoDoc()
            docs[target] = doc.copy(items = doc.items + (stamped.id to stamped), deleted = doc.deleted - stamped.id)
            persistDoc(target)
            publish()
            persistMeta()
            changeFlow.value++
        }
        afterItemChanged(context, stamped.id)
    }

    fun update(context: Context, id: String, transform: (TodoItem) -> TodoItem) {
        val current = entry(id) ?: return
        save(context, transform(current.item), current.scope)
    }

    fun delete(context: Context, id: String) {
        init(context)
        synchronized(lock) {
            val now = System.currentTimeMillis()
            visibleKeys().forEach { key ->
                val doc = docs[key] ?: return@forEach
                if (id in doc.items) {
                    docs[key] = doc.copy(items = doc.items - id, deleted = doc.deleted + (id to now))
                    persistDoc(key)
                }
            }
            reminderStates.remove(id)
            publish()
            persistMeta()
            changeFlow.value++
        }
        afterItemChanged(context, id)
    }

    fun deleteDone(context: Context) {
        entriesFlow.value.filter { it.item.done }.forEach { delete(context, it.id) }
    }

    fun setDone(context: Context, id: String, done: Boolean) =
        update(context, id) { it.copy(done = done, doneAt = if (done) System.currentTimeMillis() else null) }

    /** Dokument einer Liste für den Abgleich. */
    fun doc(key: String): TodoDoc = synchronized(lock) { docs[key] ?: TodoDoc() }

    /** Alle lokal vorhandenen Listen (für den Abgleich mit gekoppelten Smartphones). */
    fun allDocs(context: Context): Map<String, TodoDoc> { init(context); return synchronized(lock) { HashMap(docs) } }

    /**
     * Fremden Stand (ioBroker oder gekoppeltes Smartphone) einarbeiten. Gibt den zusammengeführten
     * Stand zurück; true im zweiten Wert, wenn sich lokal etwas geändert hat.
     */
    fun mergeRemote(context: Context, key: String, remote: TodoDoc): Pair<TodoDoc, Boolean> {
        init(context)
        if (key != SHARED_KEY && !key.startsWith("user:")) return remote to false
        val merged: TodoDoc
        val changed: Boolean
        val before: Map<String, TodoItem>
        synchronized(lock) {
            if (key !in docs && docs.size >= MAX_DOCS) return remote to false
            val local = docs[key] ?: TodoDoc()
            before = local.items
            merged = TodoDoc.merge(local, remote)
            changed = !merged.sameAs(local)
            if (changed) {
                docs[key] = merged
                persistDoc(key)
                publish()
                persistMeta()
            }
        }
        if (changed && key in visibleKeys()) {
            (before.keys + merged.items.keys).filter { id -> before[id] != merged.items[id] }.forEach { afterItemChanged(context, it) }
        }
        return merged to changed
    }

    private fun afterItemChanged(context: Context, id: String) {
        val item = get(id)
        if (item == null || item.done) {
            TodoReminders.cancel(context, id)
            TodoReminders.cancelNotification(context, id)
            clearPending(context, id, cancelNotification = false)
        } else TodoReminders.schedule(context, item)
    }

    fun addPending(context: Context, id: String) {
        init(context)
        synchronized(lock) {
            if (id !in pendingFlow.value) {
                pendingFlow.value = pendingFlow.value + id
                persistMeta()
            }
        }
    }

    fun clearPending(context: Context, id: String, cancelNotification: Boolean = true) {
        init(context)
        synchronized(lock) {
            if (id in pendingFlow.value) {
                pendingFlow.value = pendingFlow.value - id
                persistMeta()
            }
        }
        if (cancelNotification) TodoReminders.cancelNotification(context, id)
    }
}

/** Planung (AlarmManager), Push-Benachrichtigung und Öffnen aus der Benachrichtigung. */
internal object TodoReminders {
    private val CHANNEL = PushType.TODO.channelId
    const val ACTION_FIRE = "de.homepilot.app.TODO_REMINDER"
    const val ACTION_DONE = "de.homepilot.app.TODO_DONE"
    const val ACTION_OPEN = "de.homepilot.app.OPEN_TODO"
    const val EXTRA_ID = "todoId"

    private val openRequestFlow = MutableStateFlow<String?>(null)
    /** Wird gesetzt, wenn die App über eine Erinnerung geöffnet wurde. */
    val openRequest: StateFlow<String?> get() = openRequestFlow
    fun consumeOpenRequest() { openRequestFlow.value = null }

    fun reminderKey(item: TodoItem) = "${item.dueAt}|${item.reminders.distinct().sorted().joinToString(",")}"

    /** Reguläre Erinnerungszeitpunkte aus Fälligkeit und Vorläufen. */
    fun baseTriggers(item: TodoItem): List<Long> {
        val due = item.dueAt ?: return emptyList()
        return item.reminders.distinct().map { due - it * MINUTE_MS }.sorted()
    }

    /**
     * Zustand passend zur aktuellen Fälligkeit/Erinnerungsauswahl. Wurde diese geändert (auch auf einem
     * anderen Gerät), beginnt der Zustand neu: „Erneut erinnern“ entfällt, Zeitpunkte, die jetzt schon
     * vorbei sind, entfallen ebenfalls.
     */
    fun effectiveState(item: TodoItem, state: TodoStore.ReminderState, now: Long = System.currentTimeMillis()): TodoStore.ReminderState {
        val key = reminderKey(item)
        return if (state.key == key) state else TodoStore.ReminderState(firedFor = now, key = key)
    }

    private fun normalizedState(context: Context, item: TodoItem): TodoStore.ReminderState {
        val stored = TodoStore.reminderState(item.id)
        val effective = effectiveState(item, stored)
        if (effective != stored) TodoStore.setReminderState(context, item.id, effective)
        return effective
    }

    /** Aktive „Erneut erinnern“-Zeit, falls vorhanden. */
    fun snoozedUntil(item: TodoItem, state: TodoStore.ReminderState): Long? {
        val s = effectiveState(item, state)
        return s.snoozeUntil?.takeIf { it > (s.firedFor ?: Long.MIN_VALUE) }
    }

    /**
     * Nächster Erinnerungszeitpunkt. Mehrere verpasste Zeitpunkte (z. B. Gerät war aus) werden zu einer
     * Erinnerung zusammengefasst.
     */
    fun nextTrigger(item: TodoItem, state: TodoStore.ReminderState, now: Long = System.currentTimeMillis()): Long? {
        if (item.done) return null
        val s = effectiveState(item, state, now)
        val after = s.firedFor ?: Long.MIN_VALUE
        val candidates = (baseTriggers(item) + listOfNotNull(s.snoozeUntil)).filter { it > after }
        if (candidates.isEmpty()) return null
        return candidates.filter { it <= now }.maxOrNull() ?: candidates.min()
    }

    /** „Erneut erinnern“ zum Zeitpunkt [at] (zusätzlich zu den weiteren Erinnerungen). */
    fun snooze(context: Context, id: String, at: Long) {
        val item = TodoStore.get(id) ?: return
        val state = normalizedState(context, item)
        TodoStore.setReminderState(context, id, state.copy(snoozeUntil = at))
        schedule(context, item)
    }

    private fun alarmIntent(context: Context, id: String): PendingIntent =
        PendingIntent.getBroadcast(
            context, id.hashCode(),
            Intent(context, TodoReminderReceiver::class.java).setAction(ACTION_FIRE).putExtra(EXTRA_ID, id),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

    fun cancel(context: Context, id: String) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        am.cancel(alarmIntent(context, id))
    }

    fun exactAlarmsAllowed(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        val am = context.getSystemService(AlarmManager::class.java) ?: return false
        return am.canScheduleExactAlarms()
    }

    fun schedule(context: Context, item: TodoItem) {
        cancel(context, item.id)
        if (item.done || BuildConfig.DEBUG) return // Testversion: keine ToDo-Wecker doppelt zur echten App.
        val state = normalizedState(context, item)
        val trigger = nextTrigger(item, state) ?: return
        // Verpasste Erinnerungen (z. B. Gerät war aus) kommen sofort.
        val at = maxOf(trigger, System.currentTimeMillis() + 2_000L)
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        val pi = alarmIntent(context, item.id)
        try {
            if (exactAlarmsAllowed(context)) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        } catch (_: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        }
    }

    fun rescheduleAll(context: Context) {
        TodoStore.init(context)
        TodoStore.entries.value.forEach { schedule(context, it.item) }
    }

    /** Vom AlarmManager aufgerufen. */
    fun fire(context: Context, id: String) {
        TodoStore.init(context)
        val item = TodoStore.get(id) ?: return
        val state = normalizedState(context, item)
        val trigger = nextTrigger(item, state) ?: return
        if (trigger > System.currentTimeMillis() + MINUTE_MS) { schedule(context, item); return }
        TodoStore.setReminderState(context, id, state.copy(firedFor = trigger))
        TodoStore.addPending(context, id)
        showNotification(context, item)
        // Nächste Erinnerung (z. B. „15 Minuten vorher“ nach „1 Tag vorher“) planen.
        schedule(context, item)
    }

    const val ACTION_TEST = "de.homepilot.app.TODO_TEST"

    fun ensureChannel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL) == null) {
            manager.createNotificationChannel(NotificationChannel(CHANNEL, "HomePilot ToDo-Erinnerungen", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Erinnerungen an fällige ToDos"
                enableVibration(true)
            })
        }
    }

    private fun notificationId(id: String) = 8_000_000 + (id.hashCode() and 0x7FFFF)

    fun openAppIntent(context: Context, id: String, requestOffset: Int): PendingIntent =
        PendingIntent.getActivity(
            context, id.hashCode() * 31 + requestOffset,
            Intent(context, MainActivity::class.java).setAction(ACTION_OPEN).putExtra(EXTRA_ID, id)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

    fun showNotification(context: Context, item: TodoItem) {
        if (!PushSettings.allowed(context, PushType.TODO)) return
        if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        ensureChannel(context)
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val donePi = PendingIntent.getBroadcast(
            context, item.id.hashCode() * 31 + 2,
            Intent(context, TodoReminderReceiver::class.java).setAction(ACTION_DONE).putExtra(EXTRA_ID, item.id),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val shared = TodoStore.entry(item.id)?.scope == TodoScope.SHARED
        val dueText = item.dueAt?.let { "Fällig ${formatTodoDue(it)}" } ?: "Erinnerung"
        val summary = listOfNotNull(dueText, item.urgency.label, "Gemeinsam".takeIf { shared }).joinToString(" · ")
        val body = listOf(summary, item.description.trim()).filter { it.isNotBlank() }.joinToString("\n")
        val notification = Notification.Builder(context, CHANNEL)
            .setSmallIcon(HomePilotNotify.SMALL_ICON)
            .setLargeIcon(HomePilotNotify.largeIcon(context, HomePilotNotify.Badge.BELL))
            .setColor(TodoBlue.toArgb())
            .setContentTitle("ToDo: ${item.title}")
            .setContentText(summary)
            .setStyle(Notification.BigTextStyle().bigText(body))
            .setCategory(Notification.CATEGORY_REMINDER)
            .setContentIntent(openAppIntent(context, item.id, 1))
            .addAction(Notification.Action.Builder(PlatformIcon.createWithResource(context, android.R.drawable.checkbox_on_background), "Erledigt", donePi).build())
            .addAction(Notification.Action.Builder(PlatformIcon.createWithResource(context, android.R.drawable.ic_popup_reminder), "Später / Verschieben", openAppIntent(context, item.id, 3)).build())
            .setAutoCancel(true)
            .build()
        manager.notify(notificationId(item.id), notification)
    }

    /** Test-Erinnerung: sofort ([delayMs] = 0) oder über den Wecker (prüft Alarm, Autostart, Energiesparen). */
    fun sendTest(context: Context, delayMs: Long) {
        if (delayMs <= 0) { showTestNotification(context); return }
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        val pi = PendingIntent.getBroadcast(
            context, 7_399,
            Intent(context, TodoReminderReceiver::class.java).setAction(ACTION_TEST),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val at = System.currentTimeMillis() + delayMs
        try {
            if (exactAlarmsAllowed(context)) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        } catch (_: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        }
    }

    fun showTestNotification(context: Context) {
        if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        ensureChannel(context)
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val time = LocalDateTime.now(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("HH:mm:ss", Locale.GERMAN))
        manager.notify(7_398, Notification.Builder(context, CHANNEL)
            .setSmallIcon(HomePilotNotify.SMALL_ICON)
            .setLargeIcon(HomePilotNotify.largeIcon(context, HomePilotNotify.Badge.BELL))
            .setContentTitle("HomePilot: Test-Nachricht")
            .setContentText("Push-Nachrichten funktionieren ($time).")
            .setCategory(Notification.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .build())
    }

    fun cancelNotification(context: Context, id: String) {
        context.getSystemService(NotificationManager::class.java)?.cancel(notificationId(id))
    }

    /** Aus MainActivity (onCreate/onNewIntent): App wurde über eine Erinnerung geöffnet. */
    fun handleLaunchIntent(context: Context, intent: Intent?) {
        val launch = intent ?: return
        if (launch.action != ACTION_OPEN) return
        val id = launch.getStringExtra(EXTRA_ID) ?: return
        TodoStore.init(context)
        val item = TodoStore.get(id) ?: return
        if (!item.done) TodoStore.addPending(context, id)
        openRequestFlow.value = id
        launch.action = null
    }
}

class TodoReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == TodoReminders.ACTION_TEST) { TodoReminders.showTestNotification(context); return }
        val id = intent.getStringExtra(TodoReminders.EXTRA_ID) ?: return
        when (intent.action) {
            TodoReminders.ACTION_FIRE -> TodoReminders.fire(context, id)
            TodoReminders.ACTION_DONE -> {
                TodoStore.init(context)
                TodoStore.setDone(context, id, true)
                TodoStore.clearPending(context, id)
            }
        }
    }
}

/** Plant Erinnerungen nach Neustart des Smartphones oder nach einem App-Update neu. */
class TodoRescheduleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action in setOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED)) {
            if (intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) ApkInstaller.onPackageReplaced(context)
            TodoReminders.rescheduleAll(context)
            HomePilotPushService.sync(context)
        }
    }
}

// ---------- Formatierung ----------

private val zone: ZoneId get() = ZoneId.systemDefault()
private val dueFormatter = DateTimeFormatter.ofPattern("EE dd.MM.yyyy, HH:mm", Locale.GERMAN)
private val dueFormatterThisYear = DateTimeFormatter.ofPattern("EE dd.MM., HH:mm", Locale.GERMAN)
private val timeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.GERMAN)

internal fun formatTodoDue(millis: Long): String {
    val dt = LocalDateTime.ofInstant(Instant.ofEpochMilli(millis), zone)
    val today = LocalDate.now(zone)
    val time = dt.format(timeFormatter)
    return when (dt.toLocalDate()) {
        today -> "heute, $time"
        today.plusDays(1) -> "morgen, $time"
        today.minusDays(1) -> "gestern, $time"
        // Jahr nur, wenn es nicht das aktuelle ist.
        else -> dt.format(if (dt.year == today.year) dueFormatterThisYear else dueFormatter)
    }
}

internal fun formatTodoDuration(minutes: Int): String = when {
    minutes == 0 -> "zum Fälligkeitszeitpunkt"
    minutes % (7 * 24 * 60) == 0 -> (minutes / (7 * 24 * 60)).let { if (it == 1) "1 Woche" else "$it Wochen" }
    minutes % (24 * 60) == 0 -> (minutes / (24 * 60)).let { if (it == 1) "1 Tag" else "$it Tage" }
    minutes % 60 == 0 -> (minutes / 60).let { if (it == 1) "1 Stunde" else "$it Stunden" }
    else -> "$minutes Minuten"
}

private fun reminderChipLabel(minutes: Int): String = when {
    minutes == 0 -> "Bei Fälligkeit"
    minutes % (7 * 24 * 60) == 0 -> "${minutes / (7 * 24 * 60)} Wo."
    minutes % (24 * 60) == 0 -> "${minutes / (24 * 60)} ${if (minutes == 24 * 60) "Tag" else "Tage"}"
    minutes % 60 == 0 -> "${minutes / 60} Std."
    else -> "$minutes Min."
}

/** z. B. „1 Tag und 15 Minuten vorher“. */
private fun remindersSummary(reminders: List<Int>): String {
    if (reminders.isEmpty()) return "Keine Erinnerung"
    val sorted = reminders.distinct().sortedDescending()
    val before = sorted.filter { it > 0 }.map(::formatTodoDuration)
    val parts = ArrayList<String>()
    if (before.isNotEmpty()) parts += (if (before.size == 1) before[0] else before.dropLast(1).joinToString(", ") + " und " + before.last()) + " vorher"
    if (0 in sorted) parts += "bei Fälligkeit"
    return parts.joinToString(" und ")
}

private val reminderPresets: List<Int> = listOf(0, 5, 15, 30, 60, 120, 24 * 60, 2 * 24 * 60, 7 * 24 * 60)
private val snoozePresets = listOf(5, 10, 15, 30, 60, 120, 240, 24 * 60)
private val postponePresets = listOf(60, 3 * 60, 24 * 60, 2 * 24 * 60, 7 * 24 * 60)

private fun defaultDue(): Long = LocalDateTime.of(LocalDate.now(zone).plusDays(1), LocalTime.of(9, 0)).atZone(zone).toInstant().toEpochMilli()

private fun pickDateTime(context: Context, initial: Long?, onPicked: (Long) -> Unit) {
    val start = LocalDateTime.ofInstant(Instant.ofEpochMilli(initial ?: defaultDue()), zone)
    DatePickerDialog(context, { _, year, month, day ->
        TimePickerDialog(context, { _, hour, minute ->
            onPicked(LocalDateTime.of(year, month + 1, day, hour, minute).atZone(zone).toInstant().toEpochMilli())
        }, start.hour, start.minute, true).show()
    }, start.year, start.monthValue - 1, start.dayOfMonth).show()
}

private fun sortTodos(entries: List<TodoEntry>, sort: TodoSort, descending: Boolean, manualOrder: List<String>): List<TodoEntry> {
    val sorted = when (sort) {
        TodoSort.DUE -> entries.sortedWith(compareBy<TodoEntry> { it.item.dueAt == null }.thenBy { it.item.dueAt ?: 0L }.thenByDescending { it.item.urgency.rank })
        TodoSort.URGENCY -> entries.sortedWith(compareByDescending<TodoEntry> { it.item.urgency.rank }.thenBy { it.item.dueAt == null }.thenBy { it.item.dueAt ?: 0L })
        TodoSort.NAME -> entries.sortedBy { it.item.title.lowercase(Locale.GERMAN) }
        TodoSort.CREATED -> entries.sortedByDescending { it.item.createdAt }
        TodoSort.MANUAL -> return entries.sortedBy { manualOrder.indexOf(it.id).let { i -> if (i < 0) Int.MAX_VALUE else i } }
    }
    if (!descending) return sorted
    // Umkehren, aber Einträge ohne Fälligkeit bleiben bei „Fälligkeit“ unten.
    return if (sort == TodoSort.DUE) sorted.filter { it.item.dueAt != null }.reversed() + sorted.filter { it.item.dueAt == null } else sorted.reversed()
}

private enum class TodoFilter(val label: String) { ALL("Alle"), PERSONAL("Meine"), SHARED("Gemeinsam") }

// ---------- Oberfläche ----------

@Composable
internal fun TodoChoice(label: String, selected: Boolean, color: Color = TodoBlue, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier.clip(RoundedCornerShape(12.dp))
            .background(if (selected) color else color.copy(alpha = 0.12f))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = if (selected) Color.White else color, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
private fun DurationPicker(presets: List<Int>, selected: Int?, onSelected: (Int) -> Unit, customLabel: String = "Eigener Zeitraum") {
    var custom by remember { mutableStateOf(presets.isEmpty()) }
    var amount by remember { mutableStateOf("") }
    var unit by remember { mutableIntStateOf(60) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        presets.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                row.forEach { minutes ->
                    TodoChoice(formatTodoDuration(minutes), selected == minutes && !custom, modifier = Modifier.weight(1f)) { custom = false; onSelected(minutes) }
                }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        TodoChoice(customLabel, custom, modifier = Modifier.fillMaxWidth()) { custom = true }
        if (custom) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(
                    value = amount, onValueChange = { amount = it.filter(Char::isDigit).take(4) },
                    label = { Text("Anzahl") }, singleLine = true, modifier = Modifier.width(96.dp),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                )
                listOf(1 to "Min.", 60 to "Std.", 24 * 60 to "Tage").forEach { (factor, label) ->
                    TodoChoice(label, unit == factor) { unit = factor }
                }
            }
            val value = amount.toIntOrNull()?.takeIf { it > 0 }
            Button(onClick = { value?.let { onSelected(it * unit) } }, enabled = value != null, colors = ButtonDefaults.buttonColors(containerColor = TodoBlue)) {
                Text("Übernehmen")
            }
        }
    }
}

@Composable
internal fun TodoScreen(panel: Color, text: Color) {
    val context = LocalContext.current
    val todoPrefs = remember { TodoStore.prefs(context) }
    val entries by TodoStore.entries.collectAsState()
    val reminderStates by TodoStore.reminderStatesFlow.collectAsState()
    val mainPrefs = remember { context.getSharedPreferences("homepilot", Context.MODE_PRIVATE) }
    var sort by remember { mutableStateOf(runCatching { TodoSort.valueOf(todoPrefs.getString(TodoStore.KEY_SORT, TodoSort.DUE.name)!!) }.getOrDefault(TodoSort.DUE)) }
    var descending by remember { mutableStateOf(todoPrefs.getBoolean(TodoStore.KEY_SORT_DESC, false)) }
    var filter by remember { mutableStateOf(runCatching { TodoFilter.valueOf(todoPrefs.getString(TodoStore.KEY_FILTER, TodoFilter.ALL.name)!!) }.getOrDefault(TodoFilter.ALL)) }
    var sortMenu by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<TodoEntry?>(null) }
    // Abhaken und Wiederöffnen erst nach Bestätigung (Nutzerwunsch 04.12.2026).
    var confirmToggle by remember { mutableStateOf<TodoEntry?>(null) }
    var allSubtasksDone by remember { mutableStateOf(false) }
    /** Unterpunkt umschalten; sind danach alle erledigt, wird gefragt, ob das ganze ToDo erledigt ist. */
    fun toggleSubtask(entry: TodoEntry, subId: String) {
        val subs = entry.item.subtasks.map { if (it.id == subId) it.copy(done = !it.done) else it }
        TodoStore.update(context, entry.id) { it.copy(subtasks = subs) }
        if (subs.isNotEmpty() && subs.all { it.done } && !entry.item.done) { allSubtasksDone = true; confirmToggle = entry }
    }
    var creating by remember { mutableStateOf(false) }
    var showDone by remember { mutableStateOf(false) }
    var confirmDeleteDone by remember { mutableStateOf(false) }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val filtered = entries.filter {
        when (filter) {
            TodoFilter.ALL -> true
            TodoFilter.PERSONAL -> it.scope == TodoScope.PERSONAL
            TodoFilter.SHARED -> it.scope == TodoScope.SHARED
        }
    }
    val open = filtered.filterNot { it.item.done }
    val done = filtered.filter { it.item.done }.sortedByDescending { it.item.doneAt ?: 0L }
    val manualOrder = remember(entries, sort) { mainPrefs.getString(TodoStore.MANUAL_ORDER_KEY, "").orEmpty().split("|").filter(String::isNotBlank) }
    val sortedOpen = sortTodos(open, sort, descending, manualOrder)
    val ownName = TodoStore.activeDisplayName()

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("ToDo", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = text, modifier = Modifier.weight(1f))
            Button(onClick = { creating = true }, colors = ButtonDefaults.buttonColors(containerColor = TodoBlue)) {
                Icon(Icons.Default.Add, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("Neu")
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            TodoFilter.entries.forEach { option ->
                TodoChoice(option.label, filter == option, modifier = Modifier.weight(1f)) {
                    filter = option
                    todoPrefs.edit().putString(TodoStore.KEY_FILTER, option.name).apply()
                }
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box {
                OutlinedButton(onClick = { sortMenu = true }) {
                    Icon(Icons.Default.Sort, null, modifier = Modifier.size(16.dp), tint = TodoBlue)
                    Spacer(Modifier.width(6.dp))
                    Text("Sortieren: ${sort.label}", fontSize = 12.sp, color = text)
                }
                DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                    TodoSort.entries.forEach { option ->
                        DropdownMenuItem(text = { Text(option.label) }, onClick = {
                            sort = option; sortMenu = false
                            todoPrefs.edit().putString(TodoStore.KEY_SORT, option.name).apply()
                            if (option == TodoSort.MANUAL) {
                                // Eigene Reihenfolge startet mit der zuletzt angezeigten Sortierung.
                                val existing = mainPrefs.getString(TodoStore.MANUAL_ORDER_KEY, "").orEmpty().split("|").filter(String::isNotBlank)
                                if (existing.isEmpty()) mainPrefs.edit().putString(TodoStore.MANUAL_ORDER_KEY, sortedOpen.joinToString("|") { it.id }).apply()
                            }
                        }, leadingIcon = { if (option == sort) Icon(Icons.Default.Check, null, tint = TodoBlue) })
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            if (sort != TodoSort.MANUAL) IconButton(onClick = {
                descending = !descending
                todoPrefs.edit().putBoolean(TodoStore.KEY_SORT_DESC, descending).apply()
            }) { Icon(if (descending) Icons.Default.ArrowDownward else Icons.Default.ArrowUpward, if (descending) "Absteigend" else "Aufsteigend", tint = TodoBlue) }
        }
        if (sort == TodoSort.MANUAL && sortedOpen.size > 1) Text("Gedrückt halten und ziehen, um die Reihenfolge zu ändern.", color = muted, fontSize = 11.sp)
        if (open.isEmpty()) Text("Keine offenen ToDos. Mit „Neu“ legst du eins an.", color = muted)

        val byId = sortedOpen.associateBy { it.id }
        if (sort == TodoSort.MANUAL) {
            ReorderableCards(TodoStore.MANUAL_ORDER_KEY, sortedOpen.map { it.id }) { id ->
                byId[id]?.let { entry -> TodoCard(entry, reminderStates[id], ownName, panel, text, onEdit = { editing = entry }, onToggleDone = { confirmToggle = entry }, onToggleSubtask = { subId -> toggleSubtask(entry, subId) }) }
            }
        } else {
            sortedOpen.forEach { entry ->
                key(entry.id) { TodoCard(entry, reminderStates[entry.id], ownName, panel, text, onEdit = { editing = entry }, onToggleDone = { confirmToggle = entry }, onToggleSubtask = { subId -> toggleSubtask(entry, subId) }) }
            }
        }

        if (done.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { showDone = !showDone }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(if (showDone) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null, tint = muted)
                Spacer(Modifier.width(6.dp))
                Text("Erledigt (${done.size})", color = text, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                if (showDone) TextButton(onClick = { confirmDeleteDone = true }) { Text("Alle löschen", color = TodoRed) }
            }
            if (showDone) done.forEach { entry ->
                key(entry.id) { TodoCard(entry, null, ownName, panel, text, onEdit = { editing = entry }, onToggleDone = { confirmToggle = entry }) }
            }
        }
    }

    if (creating) TodoEditPage(null, if (filter == TodoFilter.SHARED) TodoScope.SHARED else TodoScope.PERSONAL, onDismiss = { creating = false }) { item, scope ->
        TodoStore.save(context, item.copy(createdBy = ownName), scope); creating = false
    }
    confirmToggle?.let { entry ->
        val reopen = entry.item.done
        HomePilotDialog(
            onDismissRequest = { confirmToggle = null; allSubtasksDone = false },
            title = { Text(if (reopen) "ToDo wieder öffnen?" else if (allSubtasksDone) "Alle Punkte erledigt" else "ToDo erledigt?") },
            text = { Text(if (reopen) "„${entry.item.title}“ wieder als offen markieren?" else "„${entry.item.title}“ als erledigt markieren?") },
            confirmButton = {
                TextButton(onClick = { TodoStore.setDone(context, entry.id, !reopen); confirmToggle = null; allSubtasksDone = false }) {
                    Text(if (reopen) "Wieder öffnen" else "Erledigt")
                }
            },
            dismissButton = { TextButton(onClick = { confirmToggle = null; allSubtasksDone = false }) { Text(if (allSubtasksDone) "Noch nicht" else "Abbrechen") } }
        )
    }
    editing?.let { current ->
        TodoEditPage(current.item, current.scope, onDismiss = { editing = null }, onDelete = { TodoStore.delete(context, current.id); editing = null }) { item, scope ->
            TodoStore.save(context, item, scope); editing = null
        }
    }
    if (confirmDeleteDone) HomePilotDialog(
        onDismissRequest = { confirmDeleteDone = false },
        title = { Text("Erledigte löschen?") },
        text = { Text("Alle ${done.size} angezeigten erledigten ToDos werden endgültig gelöscht – gemeinsame auch für alle anderen.") },
        confirmButton = { TextButton(onClick = { done.forEach { TodoStore.delete(context, it.id) }; confirmDeleteDone = false }) { Text("Löschen", color = TodoRed) } },
        dismissButton = { TextButton(onClick = { confirmDeleteDone = false }) { Text("Abbrechen") } }
    )
}

@Composable
private fun TodoCard(entry: TodoEntry, reminderState: TodoStore.ReminderState?, ownName: String, panel: Color, text: Color, onEdit: () -> Unit, onToggleDone: () -> Unit, onToggleSubtask: (String) -> Unit = {}) {
    val item = entry.item
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val now = System.currentTimeMillis()
    val overdue = !item.done && item.dueAt != null && item.dueAt < now
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
            .background(TodoBlue.copy(alpha = if (panel == Color.White) 0.10f else 0.22f))
            .clickable(onClick = onEdit)
            .padding(start = 4.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onToggleDone) {
            Icon(
                if (item.done) Icons.Default.CheckCircle else Icons.Default.Done,
                if (item.done) "Wieder öffnen" else "Als erledigt markieren",
                tint = if (item.done) TodoGreen else item.urgency.color,
                modifier = Modifier.size(28.dp)
            )
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    item.title, color = if (item.done) muted else text, fontWeight = FontWeight.Bold, fontSize = 15.sp,
                    maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                    textDecoration = if (item.done) TextDecoration.LineThrough else null
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    item.urgency.label, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(item.urgency.color).padding(horizontal = 7.dp, vertical = 2.dp)
                )
            }
            if (entry.scope == TodoScope.SHARED) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Group, null, tint = TodoBlue, modifier = Modifier.size(13.dp))
                    Spacer(Modifier.width(4.dp))
                    val by = item.createdBy.takeIf { it.isNotBlank() && !it.equals(ownName, ignoreCase = true) }
                    Text(if (by != null) "Gemeinsam · von $by" else "Gemeinsam", color = TodoBlue, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            item.dueAt?.let { due ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Event, null, tint = if (overdue) TodoRed else muted, modifier = Modifier.size(13.dp))
                    Spacer(Modifier.width(4.dp))
                    Text((if (overdue) "Überfällig seit " else "Fällig ") + formatTodoDue(due), color = if (overdue) TodoRed else muted, fontSize = 12.sp, fontWeight = if (overdue) FontWeight.SemiBold else FontWeight.Normal)
                }
            }
            if (!item.done) {
                val snoozed = TodoReminders.snoozedUntil(item, reminderState ?: TodoStore.ReminderState())
                if (item.dueAt != null && item.reminders.isNotEmpty()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.NotificationsActive, null, tint = muted, modifier = Modifier.size(13.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Erinnerung " + remindersSummary(item.reminders), color = muted, fontSize = 12.sp)
                    }
                }
                // Eigene Zeile; geschützte Leerzeichen, damit Wochentag und Datum nicht getrennt umbrechen.
                snoozed?.let { until ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Snooze, null, tint = muted, modifier = Modifier.size(13.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Erneut: " + formatTodoDue(until).replace(' ', '\u00A0'), color = muted, fontSize = 12.sp)
                    }
                }
            }
            if (item.description.isNotBlank()) Text(item.description, color = muted, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            // Unterpunkte direkt auf der Karte abhaken (seit 1.50.0).
            if (item.subtasks.isNotEmpty()) {
                val doneCount = item.subtasks.count { it.done }
                Text("$doneCount/${item.subtasks.size} Punkte erledigt", color = if (doneCount == item.subtasks.size) TodoGreen else muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                if (!item.done) item.subtasks.forEach { sub ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { onToggleSubtask(sub.id) }.padding(vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(if (sub.done) Icons.Default.CheckBox else Icons.Default.CheckBoxOutlineBlank, if (sub.done) "Wieder öffnen" else "Abhaken",
                            tint = if (sub.done) TodoGreen else TodoBlue, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(sub.text, color = if (sub.done) muted else text, fontSize = 14.sp, textDecoration = if (sub.done) TextDecoration.LineThrough else null)
                    }
                }
            }
        }
    }
}

@Composable
private fun TodoEditPage(existing: TodoItem?, initialScope: TodoScope, onDismiss: () -> Unit, onDelete: (() -> Unit)? = null, onSave: (TodoItem, TodoScope) -> Unit) {
    val context = LocalContext.current
    var title by remember { mutableStateOf(existing?.title.orEmpty()) }
    var description by remember { mutableStateOf(existing?.description.orEmpty()) }
    val subtasks = remember { mutableStateListOf<TodoSubtask>().apply { addAll(existing?.subtasks.orEmpty()) } }
    var newSubtask by remember { mutableStateOf("") }
    var addingSubtask by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    fun finishSubtask() {
        newSubtask.trim().takeIf { it.isNotBlank() }?.let { subtasks.add(TodoSubtask(UUID.randomUUID().toString(), it)) }
        newSubtask = ""
        keyboard?.hide()
        focusManager.clearFocus()
        addingSubtask = false
    }
    var urgency by remember { mutableStateOf(existing?.urgency ?: TodoUrgency.NORMAL) }
    var dueAt by remember { mutableStateOf(existing?.dueAt) }
    var reminders by remember { mutableStateOf(existing?.reminders.orEmpty()) }
    var scope by remember { mutableStateOf(initialScope) }
    var customReminder by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant

    // Eigene Seite statt Dialog: volle Höhe über der Tastatur, „Speichern“ oben immer sichtbar.
    HomePilotFullScreenPage(
        title = if (existing == null) "Neues ToDo" else "ToDo bearbeiten",
        onClose = onDismiss,
        actions = {
            TextButton(enabled = title.isNotBlank(), onClick = {
                    val base = existing ?: TodoItem(id = UUID.randomUUID().toString(), title = title.trim())
                    onSave(base.copy(
                        title = title.trim(),
                        description = description.trim(),
                        subtasks = (subtasks.toList() + listOfNotNull(newSubtask.trim().takeIf { it.isNotBlank() }?.let { TodoSubtask(UUID.randomUUID().toString(), it) })),
                        urgency = urgency,
                        dueAt = dueAt,
                        reminders = if (dueAt == null) emptyList() else reminders
                    ), scope)
                }) { Text("Speichern") }
        }
    ) {
        OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Text("Liste", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            TodoChoice("Nur für mich", scope == TodoScope.PERSONAL, modifier = Modifier.weight(1f)) { scope = TodoScope.PERSONAL }
            TodoChoice("Gemeinsam", scope == TodoScope.SHARED, modifier = Modifier.weight(1f)) { scope = TodoScope.SHARED }
        }
        if (scope == TodoScope.SHARED) Text("Gemeinsame ToDos sehen und bearbeiten alle HomePilot-Benutzer; Erinnerungen kommen auf jedem Smartphone.", color = muted, fontSize = 11.sp)
        Text("Dringlichkeit", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
        TodoUrgency.entries.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                row.forEach { option ->
                    TodoChoice(option.label, urgency == option, option.color, Modifier.weight(1f)) { urgency = option }
                }
            }
        }
        OutlinedTextField(value = description, onValueChange = { description = it }, label = { Text("Beschreibung (optional)") }, minLines = 2, maxLines = 6, modifier = Modifier.fillMaxWidth())
        Text("Punkte (optional)", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
        subtasks.forEachIndexed { index, sub ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { subtasks[index] = sub.copy(done = !sub.done) }) {
                    Icon(if (sub.done) Icons.Default.CheckBox else Icons.Default.CheckBoxOutlineBlank, null, tint = if (sub.done) TodoGreen else TodoBlue)
                }
                Text(sub.text, modifier = Modifier.weight(1f), textDecoration = if (sub.done) TextDecoration.LineThrough else null)
                IconButton(onClick = { subtasks.removeAt(index) }) { Icon(Icons.Default.Close, "Punkt löschen", tint = muted) }
            }
        }
        // Haken und Enter schließen den Punkt ab (Feld und Tastatur zu); der nächste kommt über „Punkt hinzufügen“ (seit 1.68.0).
        if (addingSubtask) {
            val subtaskFocus = remember { FocusRequester() }
            LaunchedEffect(Unit) { subtaskFocus.requestFocus() }
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(value = newSubtask, onValueChange = { newSubtask = it }, label = { Text("Neuer Punkt") }, singleLine = true,
                    modifier = Modifier.weight(1f).focusRequester(subtaskFocus),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { finishSubtask() }))
                IconButton(onClick = { finishSubtask() }) {
                    if (newSubtask.isBlank()) Icon(Icons.Default.Close, "Eingabe schließen", tint = muted)
                    else Icon(Icons.Default.Check, "Punkt übernehmen", tint = TodoGreen)
                }
            }
        } else TextButton(onClick = { addingSubtask = true }) {
            Icon(Icons.Default.Add, null, modifier = Modifier.size(18.dp), tint = TodoBlue)
            Spacer(Modifier.width(6.dp))
            Text("Punkt hinzufügen", color = TodoBlue)
        }
        Text("Fälligkeit (optional)", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = { pickDateTime(context, dueAt) { dueAt = it } }, modifier = Modifier.weight(1f)) {
                Icon(Icons.Default.Event, null, modifier = Modifier.size(16.dp), tint = TodoBlue)
                Spacer(Modifier.width(6.dp))
                Text(dueAt?.let { formatTodoDue(it) } ?: "Datum und Uhrzeit wählen", fontSize = 13.sp, maxLines = 1)
            }
            if (dueAt != null) IconButton(onClick = { dueAt = null; reminders = emptyList() }) { Icon(Icons.Default.Close, "Fälligkeit entfernen") }
        }
        Text("Erinnerungen", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
        if (dueAt == null) Text("Für eine Erinnerung zuerst eine Fälligkeit festlegen.", color = muted, fontSize = 12.sp)
        else {
            Text("Mehrere möglich – antippen zum An- und Abwählen.", color = muted, fontSize = 11.sp)
            val options = (reminderPresets + reminders).distinct().sorted()
            options.chunked(3).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    row.forEach { minutes ->
                        TodoChoice(reminderChipLabel(minutes), minutes in reminders, modifier = Modifier.weight(1f)) {
                            reminders = if (minutes in reminders) reminders - minutes else (reminders + minutes).sorted()
                        }
                    }
                    repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
            if (!customReminder) TextButton(onClick = { customReminder = true }) {
                Icon(Icons.Default.Add, null, modifier = Modifier.size(16.dp), tint = TodoBlue)
                Spacer(Modifier.width(4.dp))
                Text("Eigener Zeitpunkt", color = TodoBlue)
            } else DurationPicker(emptyList(), null, onSelected = { minutes ->
                reminders = (reminders + minutes).distinct().sorted(); customReminder = false
            }, customLabel = "Wie lange vorher?")
            Text(remindersSummary(reminders), color = muted, fontSize = 12.sp)
            val now = System.currentTimeMillis()
            if (reminders.any { dueAt!! - it * MINUTE_MS < now }) Text("Erinnerungen, deren Zeitpunkt schon vorbei ist, entfallen.", color = muted, fontSize = 11.sp)
        }
        if (existing != null && onDelete != null) TextButton(onClick = { confirmDelete = true }) {
            Icon(Icons.Default.Delete, null, tint = TodoRed, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(4.dp))
            Text("ToDo löschen", color = TodoRed)
        }
    }
    if (confirmDelete) HomePilotDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("ToDo löschen?") },
        text = { Text("„${existing?.title}“ wird endgültig gelöscht" + if (initialScope == TodoScope.SHARED) " – auch für alle anderen." else ".") },
        confirmButton = { TextButton(onClick = { confirmDelete = false; onDelete?.invoke() }) { Text("Löschen", color = TodoRed) } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Abbrechen") } }
    )
}

private enum class ReminderMode { MAIN, SNOOZE, POSTPONE }

/** Zeigt ausgelöste Erinnerungen in der App an (auf jeder Seite). */
@Composable
internal fun TodoReminderHost() {
    val context = LocalContext.current
    val pending by TodoStore.pending.collectAsState()
    val entries by TodoStore.entries.collectAsState()
    val entry = pending.firstNotNullOfOrNull { id -> entries.firstOrNull { it.id == id && !it.item.done } } ?: return
    val item = entry.item
    var mode by remember(item.id) { mutableStateOf(ReminderMode.MAIN) }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    fun close() = TodoStore.clearPending(context, item.id)

    HomePilotDialog(
        // Nicht versehentlich durch Tippen daneben schließen – dafür gibt es „Schließen“.
        onDismissRequest = {},
        dismissOnClickOutside = false,
        icon = { Icon(Icons.Default.NotificationsActive, null, tint = item.urgency.color) },
        title = { Text(item.title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        item.urgency.label, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(item.urgency.color).padding(horizontal = 7.dp, vertical = 2.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    item.dueAt?.let { Text("Fällig " + formatTodoDue(it), fontSize = 13.sp, color = if (it < System.currentTimeMillis()) TodoRed else muted) }
                }
                if (entry.scope == TodoScope.SHARED) Text("Gemeinsames ToDo", color = TodoBlue, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                if (item.description.isNotBlank()) Text(item.description, fontSize = 13.sp)
                when (mode) {
                    ReminderMode.MAIN -> Unit
                    ReminderMode.SNOOZE -> {
                        Text("Erneut erinnern in …", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                        DurationPicker(snoozePresets, null, onSelected = { minutes ->
                            TodoReminders.snooze(context, item.id, System.currentTimeMillis() + minutes * MINUTE_MS)
                            close()
                        })
                    }
                    ReminderMode.POSTPONE -> {
                        Text("Fälligkeit verschieben um …", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                        DurationPicker(postponePresets, null, onSelected = { minutes ->
                            val now = System.currentTimeMillis()
                            val shifted = (item.dueAt ?: now) + minutes * MINUTE_MS
                            val newDue = if (shifted <= now) now + minutes * MINUTE_MS else shifted
                            TodoStore.update(context, item.id) { it.copy(dueAt = newDue) }
                            close()
                        })
                        OutlinedButton(onClick = {
                            pickDateTime(context, item.dueAt) { picked ->
                                TodoStore.update(context, item.id) { it.copy(dueAt = picked) }
                                close()
                            }
                        }, modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Default.Event, null, modifier = Modifier.size(16.dp), tint = TodoBlue)
                            Spacer(Modifier.width(6.dp))
                            Text("Neues Datum und Uhrzeit wählen")
                        }
                    }
                }
                if (mode == ReminderMode.MAIN) {
                    Button(onClick = { mode = ReminderMode.SNOOZE }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = TodoBlue)) {
                        Icon(Icons.Default.Snooze, null, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Erneut erinnern …")
                    }
                    Button(onClick = { mode = ReminderMode.POSTPONE }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = TodoBlue)) {
                        Icon(Icons.Default.Event, null, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Fälligkeit verschieben …")
                    }
                    Button(onClick = { TodoStore.setDone(context, item.id, true); close() }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = TodoGreen)) {
                        Icon(Icons.Default.Check, null, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Erledigt")
                    }
                } else TextButton(onClick = { mode = ReminderMode.MAIN }) { Text("Zurück") }
            }
        },
        confirmButton = { TextButton(onClick = { close() }) { Text("Schließen") } }
    )
}


// ---------- Einstellungen → Push-Nachrichten ----------

private data class ReminderCheck(
    val notificationsAllowed: Boolean,
    /** Eingeschaltete Nachrichtenarten, deren Systemkanal ausgeschaltet ist. */
    val disabledChannels: List<PushType>,
    val exactAlarms: Boolean,
    val batteryUnrestricted: Boolean,
    val service: PushServiceState
)

private fun readReminderCheck(context: Context): ReminderCheck {
    TodoReminders.ensureChannel(context)
    HomePilotNotify.ensureChannels(context)
    val manager = context.getSystemService(NotificationManager::class.java)
    val permission = Build.VERSION.SDK_INT < 33 || context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    val notifications = permission && manager?.areNotificationsEnabled() == true
    val disabled = PushType.entries.filter { type ->
        PushSettings.typeOn(context, type) && manager?.getNotificationChannel(type.channelId)?.importance == NotificationManager.IMPORTANCE_NONE
    }
    val power = context.getSystemService(android.os.PowerManager::class.java)
    return ReminderCheck(
        notificationsAllowed = notifications,
        disabledChannels = disabled,
        exactAlarms = TodoReminders.exactAlarmsAllowed(context),
        batteryUnrestricted = power?.isIgnoringBatteryOptimizations(context.packageName) == true,
        service = HomePilotPushService.state(context)
    )
}

private fun startFirst(context: Context, vararg intents: Intent): Boolean {
    intents.forEach { intent ->
        try {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return true
        } catch (_: Exception) { }
    }
    return false
}

private fun appDetailsIntent(context: Context) =
    Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:" + context.packageName))

private fun openNotificationSettings(context: Context) {
    startFirst(context,
        Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName),
        appDetailsIntent(context))
}

/** Öffnet den ersten ausgeschalteten Kanal, sonst die Benachrichtigungen der App. */
private fun openChannelSettings(context: Context, channelId: String?) {
    val channelIntent = channelId?.let {
        Intent(android.provider.Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
            .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName)
            .putExtra(android.provider.Settings.EXTRA_CHANNEL_ID, it)
    }
    startFirst(context, *listOfNotNull(
        channelIntent,
        Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName),
        appDetailsIntent(context)
    ).toTypedArray())
}

private fun openExactAlarmSettings(context: Context) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        startFirst(context,
            Intent(android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, android.net.Uri.parse("package:" + context.packageName)),
            appDetailsIntent(context))
    } else startFirst(context, appDetailsIntent(context))
}

private fun openBatterySettingsForReminders(context: Context) {
    startFirst(context, appDetailsIntent(context), Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
}

/** Hersteller, die Apps ohne „Autostart“ im Hintergrund blockieren (nicht per Android-Schnittstelle prüfbar). */
private val autostartIntents: List<Pair<String, android.content.ComponentName>> = listOf(
    "xiaomi" to android.content.ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"),
    "huawei" to android.content.ComponentName("com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"),
    "honor" to android.content.ComponentName("com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"),
    "oppo" to android.content.ComponentName("com.coloros.safecenter", "com.coloros.safecenter.permission.startup.StartupAppListActivity"),
    "realme" to android.content.ComponentName("com.coloros.safecenter", "com.coloros.safecenter.permission.startup.StartupAppListActivity"),
    "oneplus" to android.content.ComponentName("com.oneplus.security", "com.oneplus.security.chainlaunch.view.ChainLaunchAppListActivity"),
    "vivo" to android.content.ComponentName("com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity")
)

private fun manufacturerKey(): String {
    val m = (Build.MANUFACTURER + " " + Build.BRAND).lowercase(Locale.ROOT)
    return when {
        "xiaomi" in m || "redmi" in m || "poco" in m -> "xiaomi"
        else -> autostartIntents.map { it.first }.firstOrNull { it in m } ?: ""
    }
}

private fun openAutostartSettings(context: Context) {
    val key = manufacturerKey()
    val specific = autostartIntents.filter { it.first == key }.map { Intent().setComponent(it.second) }
    startFirst(context, *(specific + appDetailsIntent(context)).toTypedArray())
}

@Composable
private fun ReminderCheckRow(ok: Boolean?, title: String, detail: String, text: Color, buttonLabel: String?, onClick: () -> Unit) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Icon(
            when (ok) { true -> Icons.Default.CheckCircle; false -> Icons.Default.Error; null -> Icons.Default.Info },
            null,
            tint = when (ok) { true -> TodoGreen; false -> TodoRed; null -> Color(0xFFE29A25) },
            modifier = Modifier.size(22.dp)
        )
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = text, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            Text(detail, color = muted, fontSize = 11.sp)
        }
        if (buttonLabel != null) TextButton(onClick = onClick) { Text(buttonLabel, color = TodoBlue, fontSize = 12.sp) }
    }
}

/** Einstellungsbereich „Push-Nachrichten“ (bis 1.42 „Erinnerungen“): nur Schalter je Nachrichtenart. Seit 1.57.0 liegen die Systemprüfungen in [BackgroundDeliverySettingsSection]. */
@Composable
internal fun TodoReminderSettingsSection(panel: Color, text: Color, expanded: Boolean, onToggle: () -> Unit) {
    val context = LocalContext.current
    var pushRevision by remember { mutableStateOf(0) }
    val master = remember(pushRevision) { PushSettings.master(context) }
    SettingsMenuSection(
        panel, text, "Push-Nachrichten",
        if (master) "Welche Nachrichten dieses Handy bekommt" else "Alle Push-Nachrichten sind aus",
        Icons.Default.NotificationsActive, expanded, onToggle
    ) {
        PushTypeSettings(text, pushRevision, expanded) { pushRevision++ }
    }
}

/** Seit 1.57.0 (Nutzerwunsch 19.12.2026): „Hintergrund & Zustellung“ – ersetzt „Energiesparen“ und die Einrichtung unter Push-Nachrichten. Rot markiert, wenn eine prüfbare Einstellung nicht passt. */
@Composable
internal fun BackgroundDeliverySettingsSection(panel: Color, text: Color, expanded: Boolean, onToggle: () -> Unit) {
    val context = LocalContext.current
    var check by remember { mutableStateOf(readReminderCheck(context)) }
    var testInfo by remember { mutableStateOf<String?>(null) }
    var presenceTick by remember { mutableStateOf(0) }
    // Nach Rückkehr aus den Systemeinstellungen neu prüfen.
    LaunchedEffect(expanded) {
        while (expanded) {
            check = readReminderCheck(context)
            presenceTick++
            kotlinx.coroutines.delay(1_500)
        }
    }
    val autostartKey = remember { manufacturerKey() }
    val problems = listOf(check.notificationsAllowed, check.disabledChannels.isEmpty(), check.exactAlarms, check.batteryUnrestricted,
        check.service != PushServiceState.STOPPED).count { !it }
    SettingsMenuSection(
        panel, text, "Hintergrund & Zustellung",
        when {
            problems > 0 -> "$problems Einstellung${if (problems == 1) "" else "en"} prüfen"
            autostartKey.isNotBlank() -> "Alles in Ordnung · Autostart selbst prüfen"
            else -> "Alles in Ordnung"
        },
        if (problems > 0) Icons.Default.Error else Icons.Default.BatteryChargingFull, expanded, onToggle,
        alert = problems > 0
    ) {
        ReminderCheckRow(check.notificationsAllowed, "Benachrichtigungen", if (check.notificationsAllowed) "Erlaubt" else "Nicht erlaubt",
            text, if (check.notificationsAllowed) "Öffnen" else "Erlauben") { openNotificationSettings(context) }
        val channelsOk = check.disabledChannels.isEmpty()
        ReminderCheckRow(channelsOk, "Kanäle",
            if (channelsOk) "Alle an" else "Aus: " + check.disabledChannels.joinToString(", ") { it.label },
            text, if (channelsOk) "Öffnen" else "Einschalten") { openChannelSettings(context, check.disabledChannels.firstOrNull()?.channelId) }
        if (check.service != PushServiceState.NOT_NEEDED) ReminderCheckRow(
            when (check.service) { PushServiceState.CONNECTED -> true; PushServiceState.STOPPED -> false; else -> null },
            "Hintergrunddienst", check.service.label, text,
            if (check.service == PushServiceState.STOPPED) "Starten" else null) { HomePilotPushService.sync(context) }
        ReminderCheckRow(check.exactAlarms, "Pünktliche Zustellung", if (check.exactAlarms) "Erlaubt" else "Nicht erlaubt",
            text, if (check.exactAlarms) null else "Erlauben") { openExactAlarmSettings(context) }
        ReminderCheckRow(check.batteryUnrestricted, "Akku ohne Einschränkungen", if (check.batteryUnrestricted) "Ja" else "Eingeschränkt",
            text, "Öffnen") { openBatterySettingsForReminders(context) }
        if (autostartKey.isNotBlank()) ReminderCheckRow(null, "Autostart",
            "Bei ${Build.MANUFACTURER} muss Autostart an sein. Lässt sich nicht prüfen.",
            text, "Öffnen") { openAutostartSettings(context) }
        // Seit 1.69.0: Zuhause-Meldung an ioBroker (Statistik), je Handy abschaltbar.
        var presenceOn by remember { mutableStateOf(HomePilotPresence.enabled(context)) }
        val presenceStatus = remember(check, presenceTick, presenceOn) { HomePilotPresence.status(context) }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Zuhause-Meldung an ioBroker", color = text, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                Text(presenceStatus, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp)
            }
            Switch(checked = presenceOn, onCheckedChange = { HomePilotPresence.setEnabled(context, it); presenceOn = it })
        }
        HorizontalDivider()
        Text("Test-Nachricht", color = text, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(onClick = {
                TodoReminders.sendTest(context, 0)
                testInfo = if (check.notificationsAllowed) "Gesendet." else "Benachrichtigungen sind nicht erlaubt."
            }, modifier = Modifier.weight(1f)) { Text("Jetzt", fontSize = 12.sp) }
            Button(onClick = {
                TodoReminders.sendTest(context, 60_000L)
                testInfo = "Kommt in 1 Minute – App jetzt schließen."
            }, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = TodoBlue)) { Text("In 1 Minute", fontSize = 12.sp) }
        }
        testInfo?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp) }
    }
}

/** Seit 1.43.0: Hauptschalter und Schalter je Nachrichtenart, nur für dieses Handy. */
@Composable
private fun PushTypeSettings(text: Color, revision: Int, expanded: Boolean, onChanged: () -> Unit) {
    val context = LocalContext.current
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    // Geräteliste kommt vom Hintergrunddienst; bei offenem Bereich nachlesen.
    var devices by remember { mutableStateOf(PushSettings.applianceDevices(context)) }
    LaunchedEffect(expanded) {
        while (expanded) { devices = PushSettings.applianceDevices(context); kotlinx.coroutines.delay(2_000) }
    }
    val master = remember(revision) { PushSettings.master(context) }
    @Composable
    fun SwitchRow(title: String, checked: Boolean, enabled: Boolean = true, indent: Boolean = false, onChange: (Boolean) -> Unit) {
        Row(Modifier.fillMaxWidth().padding(start = if (indent) 16.dp else 0.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = if (enabled) text else muted, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, modifier = Modifier.weight(1f))
            Switch(checked = checked, enabled = enabled, onCheckedChange = { onChange(it); onChanged() })
        }
    }
    SwitchRow("Push-Nachrichten auf diesem Handy", master) { PushSettings.setMaster(context, it) }
    PushType.entries.forEach { type ->
        val on = remember(revision) { PushSettings.typeOn(context, type) }
        SwitchRow(type.label, on, enabled = master) { PushSettings.setType(context, type, it) }
        if (type == PushType.WATER && master && !on) Text("Achtung: Ohne diese Nachricht erfährst du von Wasser in der Küche nur, wenn du HomePilot öffnest.", color = Color(0xFFD62828), fontSize = 11.sp)
        if (type == PushType.APPLIANCE && master && on) {
            val atHome = remember(revision) { PushSettings.applianceAtHome(context) }
            SwitchRow("Auch wenn ich zu Hause bin", atHome, indent = true) { PushSettings.setApplianceAtHome(context, it) }
            devices.forEach { name ->
                val deviceOn = remember(revision, name) { PushSettings.deviceOn(context, name) }
                SwitchRow(name, deviceOn, indent = true) { PushSettings.setDeviceOn(context, name, it) }
            }
        }
        if (type == PushType.ENERGY && master && on) {
            val full = remember(revision) { PushSettings.energyFull(context) }
            val surplus = remember(revision) { PushSettings.energySurplus(context) }
            val morning = remember(revision) { PushSettings.energyMorning(context) }
            SwitchRow("Hausakku voll", full, indent = true) { PushSettings.setEnergyFull(context, it) }
            SwitchRow("Strom-Überschuss (ab ${PushSettings.surplusWatts(context)} W, ${PushSettings.surplusMinutes(context)} Min.)", surplus, indent = true) { PushSettings.setEnergySurplus(context, it) }
            SwitchRow("Sonnenprognose am Morgen", morning, indent = true) { PushSettings.setEnergyMorning(context, it) }
        }
    }
}
