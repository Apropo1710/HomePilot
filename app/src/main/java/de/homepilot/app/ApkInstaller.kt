package de.homepilot.app

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.FileProvider
import java.io.File

/**
 * Installiert ein heruntergeladenes HomePilot-Update über die PackageInstaller-Schnittstelle
 * (Nutzerfreigabe 19.12.2026, ausdrücklich für diese Updater-Änderung).
 *
 * Ab Android 12 darf sich eine App mit `REQUEST_INSTALL_PACKAGES` selbst aktualisieren, ohne dass
 * Android nachfragt (`USER_ACTION_NOT_REQUIRED`). Verlangt das System (oder der Hersteller) trotzdem
 * eine Bestätigung, öffnet [ApkInstallResultReceiver] den Bestätigungsdialog. Scheitert die Sitzung,
 * fällt HomePilot auf die bisherige Übergabe per `ACTION_VIEW` zurück.
 */
internal object ApkInstaller {
    private const val ACTION_RESULT = "de.homepilot.app.APK_INSTALL_RESULT"
    private const val PREFS = "homepilot_update_install"
    private const val KEY_PENDING_VERSION = "pendingVersion"
    private const val CHANNEL_ID = "homepilot_updates"

    /** Startet die Installation. Gibt einen kurzen Status für die Update-Kachel zurück. */
    fun install(context: Context, apk: File, version: String): String {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_PENDING_VERSION, version).apply()
        return try {
            installWithSession(context, apk)
            "Update wird installiert. HomePilot schließt sich dabei kurz."
        } catch (error: Exception) {
            installWithViewIntent(context, apk)
            "Android-Installationsdialog wurde geöffnet. Bitte die Installation dort bestätigen."
        }
    }

    private fun installWithSession(context: Context, apk: File) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            setSize(apk.length())
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                setPackageSource(PackageInstaller.PACKAGE_SOURCE_DOWNLOADED_FILE)
            }
        }
        val sessionId = installer.createSession(params)
        try {
            installer.openSession(sessionId).use { session ->
                apk.inputStream().use { input ->
                    session.openWrite("HomePilot.apk", 0, apk.length()).use { output ->
                        input.copyTo(output)
                        session.fsync(output)
                    }
                }
                val callback = Intent(context, ApkInstallResultReceiver::class.java).setAction(ACTION_RESULT).setPackage(context.packageName)
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                    (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0)
                session.commit(PendingIntent.getBroadcast(context, sessionId, callback, flags).intentSender)
            }
        } catch (error: Exception) {
            runCatching { installer.abandonSession(sessionId) }
            throw error
        }
    }

    /** Bisherige Übergabe an den Android-Installer (KlimaPilot 0.4.21), jetzt nur noch Rückfallweg. */
    internal fun installWithViewIntent(context: Context, apk: File) {
        val uri = FileProvider.getUriForFile(context, context.packageName + ".fileprovider", apk)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            clipData = android.content.ClipData.newUri(context.contentResolver, "HomePilot APK", uri)
        }
        context.startActivity(intent)
    }

    internal fun downloadedApk(context: Context) = File(File(context.cacheDir, "updates"), "HomePilot.apk")

    /**
     * Nach erfolgreichem Update (MY_PACKAGE_REPLACED): Android beendet die App dabei. HomePilot versucht,
     * sich wieder zu öffnen (gelingt nur, wenn das System das Starten aus dem Hintergrund erlaubt, bei
     * Xiaomi z. B. „Pop-up-Fenster im Hintergrund anzeigen“), und meldet sich zusätzlich per Nachricht.
     */
    internal fun onPackageReplaced(context: Context) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val version = prefs.getString(KEY_PENDING_VERSION, null) ?: return
        prefs.edit().remove(KEY_PENDING_VERSION).apply()
        runCatching { downloadedApk(context).delete() }
        notify(context, "HomePilot wurde aktualisiert", "Version $version ist installiert. Antippen zum Öffnen.")
        context.packageManager.getLaunchIntentForPackage(context.packageName)?.let { launch ->
            runCatching { context.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        }
    }

    internal fun notify(context: Context, title: String, text: String) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(NotificationChannel(CHANNEL_ID, "App-Updates", NotificationManager.IMPORTANCE_DEFAULT))
        }
        val open = context.packageManager.getLaunchIntentForPackage(context.packageName)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val content = open?.let { PendingIntent.getActivity(context, 0, it, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE) }
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(HomePilotNotify.SMALL_ICON)
            .setContentTitle(title)
            .setContentText(text)
            .setAutoCancel(true)
            .apply { if (content != null) setContentIntent(content) }
            .build()
        runCatching { manager.notify(4711, notification) }
    }

    internal fun clearPending(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(KEY_PENDING_VERSION).apply()
    }
}

/** Ergebnis der Installationssitzung. */
class ApkInstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                // Android oder der Hersteller verlangt eine Bestätigung: Dialog des Systems öffnen.
                @Suppress("DEPRECATION")
                val confirm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
                    intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                else intent.getParcelableExtra(Intent.EXTRA_INTENT)
                if (confirm != null) {
                    confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    runCatching { context.startActivity(confirm) }.onFailure { fallback(context) }
                } else fallback(context)
            }
            PackageInstaller.STATUS_SUCCESS -> Unit // MY_PACKAGE_REPLACED meldet sich in der neuen Version.
            PackageInstaller.STATUS_FAILURE_ABORTED -> ApkInstaller.clearPending(context) // Nutzer hat abgebrochen.
            else -> fallback(context)
        }
    }

    private fun fallback(context: Context) {
        val apk = ApkInstaller.downloadedApk(context)
        if (apk.exists()) runCatching { ApkInstaller.installWithViewIntent(context, apk) }.onFailure {
            ApkInstaller.notify(context, "HomePilot-Update fehlgeschlagen", "Bitte in den Einstellungen erneut versuchen.")
        }
    }
}
