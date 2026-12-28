package de.homepilot.app

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.DataInputStream
import java.net.InetSocketAddress
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

/**
 * Kameras der BambuLab-Drucker im Heimnetz (seit 1.64.0). Die Drucker nutzen selbst signierte
 * Zertifikate, deshalb wird das Zertifikat nicht geprüft – nur für die Drucker-IP aus dem Adapter.
 * Zugangsdaten kommen vom Adapter BambuLab Connect (sendTo „getCameraAccess“) und werden nicht gespeichert.
 */
internal data class BambuCameraAccess(val host: String, val accessCode: String, val type: String)

internal object BambuCameraTls {
    private val trustAll = object : X509TrustManager {
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }
    val socketFactory: SSLSocketFactory by lazy {
        SSLContext.getInstance("TLS").apply { init(null, arrayOf<TrustManager>(trustAll), java.security.SecureRandom()) }.socketFactory
    }
}

/**
 * A1 und P1: Einzelbilder (JPEG) über TLS auf Port 6000. Anmeldung mit 80 Byte
 * (0x40, 0x3000, 0, 0, Benutzer „bblp“ und Access Code auf je 32 Byte), danach je Bild
 * 16 Byte Kopf (Länge in den ersten 4 Byte, Little Endian) und das JPEG.
 * Protokoll nach der Home-Assistant-Integration ha-bambulab.
 */
internal suspend fun bambuJpegStream(access: BambuCameraAccess, onFrame: (ByteArray) -> Unit) = withContext(Dispatchers.IO) {
    val raw = java.net.Socket()
    raw.connect(InetSocketAddress(access.host, 6000), 5_000)
    raw.soTimeout = 15_000
    // Leaving the page cancels the coroutine; closing the socket ends a blocking read at once.
    coroutineContext[kotlinx.coroutines.Job]?.invokeOnCompletion { runCatching { raw.close() } }
    val socket = BambuCameraTls.socketFactory.createSocket(raw, access.host, 6000, true) as SSLSocket
    socket.use {
        socket.startHandshake()
        val auth = ByteBuffer.allocate(80).order(ByteOrder.LITTLE_ENDIAN)
        auth.putInt(0x40); auth.putInt(0x3000); auth.putInt(0); auth.putInt(0)
        auth.put("bblp".toByteArray().copyOf(32))
        auth.put(access.accessCode.toByteArray().copyOf(32))
        socket.outputStream.apply { write(auth.array()); flush() }
        val input = DataInputStream(socket.inputStream.buffered())
        val header = ByteArray(16)
        while (isActive) {
            input.readFully(header)
            val size = ByteBuffer.wrap(header, 0, 4).order(ByteOrder.LITTLE_ENDIAN).int
            if (size <= 0 || size > 8_000_000) throw IllegalStateException("Ungültige Bildgröße $size")
            val frame = ByteArray(size)
            input.readFully(frame)
            if (frame.size > 4 && frame[0] == 0xFF.toByte() && frame[1] == 0xD8.toByte()) onFrame(frame)
        }
    }
}

/** Laufendes Bild der A1/P1-Kamera; verbindet neu, solange die Ansicht offen ist. */
@Composable
internal fun BambuJpegCameraView(access: BambuCameraAccess, modifier: Modifier = Modifier) {
    var frame by remember { mutableStateOf<ImageBitmap?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(access) {
        while (isActive) {
            try {
                bambuJpegStream(access) { bytes ->
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.let { frame = it.asImageBitmap(); error = null }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                error = "Kamera nicht erreichbar: ${e.message ?: e.javaClass.simpleName}"
            }
            kotlinx.coroutines.delay(5_000)
        }
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        val current = frame
        if (current != null) Image(current, contentDescription = "Live-Kamera", contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
        else Text(error ?: "Kamera wird verbunden …", color = androidx.compose.ui.graphics.Color.White, fontSize = 13.sp, modifier = Modifier.padding(12.dp))
    }
}

/**
 * X1, H2 und P2: RTSP über TLS auf Port 322 (rtsps://bblp:<Code>@<IP>:322/streaming/live/1).
 * Der Player bekommt eine TLS-Socket-Fabrik. Zuerst mit „rtsps“ in den RTSP-Anfragen, bei Fehler
 * mit „rtsp“ (seit 1.64.1; 1.64.0 nur „rtsp“ → am H2C ERROR_CODE_IO_UNSPECIFIED, 28.12.2026).
 * Die Fehlerursache wird vollständig angezeigt, damit sie sich vom Handy aus bestimmen lässt.
 */
@Composable
internal fun BambuRtspCameraView(access: BambuCameraAccess, path: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val schemes = listOf("rtsps", "rtsp")
    var attempt by remember(access, path) { mutableStateOf(0) }
    val errors = remember(access, path) { androidx.compose.runtime.mutableStateListOf<String>() }
    var playing by remember(access, path) { mutableStateOf(false) }
    val scheme = schemes.getOrNull(attempt)
    val created = remember<Pair<androidx.media3.exoplayer.ExoPlayer?, String?>>(access, path, attempt) {
        if (scheme == null) return@remember null to null
        try {
            val code = android.net.Uri.encode(access.accessCode)
            val uri = "$scheme://bblp:$code@${access.host}:322$path"
            val source = androidx.media3.exoplayer.rtsp.RtspMediaSource.Factory()
                .setForceUseRtpTcp(true)
                .setSocketFactory(BambuCameraTls.socketFactory)
                .setTimeoutMs(10_000)
                .createMediaSource(androidx.media3.common.MediaItem.fromUri(uri))
            androidx.media3.exoplayer.ExoPlayer.Builder(context).build().apply {
                setMediaSource(source)
                volume = 0f
                playWhenReady = true
                addListener(object : androidx.media3.common.Player.Listener {
                    override fun onPlayerError(e: androidx.media3.common.PlaybackException) {
                        errors.add("$scheme: " + bambuErrorChain(e))
                        attempt++
                    }
                    override fun onIsPlayingChanged(isPlaying: Boolean) { if (isPlaying) playing = true }
                })
                prepare()
            } to null
        } catch (e: Exception) {
            null to "$scheme: " + bambuErrorChain(e)
        }
    }
    val player = created.first
    LaunchedEffect(created) { created.second?.let { errors.add(it); attempt++ } }
    DisposableEffect(player) { onDispose { player?.release() } }
    Box(modifier, contentAlignment = Alignment.Center) {
        if (player != null) AndroidView(
            factory = { ctx -> androidx.media3.ui.PlayerView(ctx).apply { useController = false } },
            update = { view -> view.player = player },
            modifier = Modifier.fillMaxSize()
        )
        if (!playing) Text(
            if (player == null) "Kamera nicht erreichbar.\n" + errors.joinToString("\n") else "Kamera wird verbunden …",
            color = androidx.compose.ui.graphics.Color.White, fontSize = 12.sp,
            modifier = Modifier.padding(12.dp)
        )
    }
}

/** Fehler mit allen Ursachen („IOException: … ← SSLHandshakeException: …“), höchstens fünf Stufen. */
private fun bambuErrorChain(e: Throwable): String {
    val parts = mutableListOf<String>()
    var current: Throwable? = e
    while (current != null && parts.size < 5) {
        val name = if (current is androidx.media3.common.PlaybackException) current.errorCodeName else current.javaClass.simpleName
        parts += listOfNotNull(name, current.message?.takeIf { it.isNotBlank() && current !is androidx.media3.common.PlaybackException }).joinToString(": ")
        current = current.cause?.takeIf { it !== current }
    }
    return parts.joinToString(" ← ")
}
