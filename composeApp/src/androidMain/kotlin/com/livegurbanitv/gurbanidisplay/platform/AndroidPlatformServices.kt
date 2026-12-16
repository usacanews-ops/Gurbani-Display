package com.livegurbanitv.gurbanidisplay.platform

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.annotation.OptIn
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.TeeAudioProcessor
import com.livegurbanitv.gurbanidisplay.model.BroadcastPayload
import com.livegurbanitv.gurbanidisplay.network.KirtanTrackingState
import com.livegurbanitv.gurbanidisplay.network.PlatformCastBridge
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.cio.*
import io.ktor.server.engine.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import io.ktor.server.websocket.*
import io.ktor.websocket.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.lang.ref.WeakReference
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.concurrent.CopyOnWriteArraySet
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager
import kotlin.time.Duration.Companion.seconds

object AndroidPlatformServices : PlatformCastBridge {

    private var appContext: Context? = null
    private var activityRef: WeakReference<Activity>? = null
    private var micRequester: (() -> Unit)? = null
    private var pendingStreamUrlAfterPerm: String? = null

    private var activePort: Int = 51430
    @Volatile
    private var activeUpstreamStreamUrl: String = ""

    private val _isServerRunning = MutableStateFlow(false)
    override val isServerRunning: StateFlow<Boolean> = _isServerRunning

    private val _serverUrl = MutableStateFlow("http://192.168.43.1:51430")
    override val serverUrl: StateFlow<String> = _serverUrl

    private val _connectedScreensCount = MutableStateFlow(0)
    override val connectedScreensCount: StateFlow<Int> = _connectedScreensCount

    private val _isListening = MutableStateFlow(false)
    override val isListening: StateFlow<Boolean> = _isListening

    private val _liveRecognizedSpeech = MutableStateFlow("")
    override val liveRecognizedSpeech: StateFlow<String> = _liveRecognizedSpeech

    private val _voiceStatusMessage = MutableStateFlow("Ready • Tap green button to listen silently")
    override val voiceStatusMessage: StateFlow<String> = _voiceStatusMessage

    private val _kirtanState = MutableStateFlow(KirtanTrackingState.IDLE)
    override val kirtanState: StateFlow<KirtanTrackingState> = _kirtanState

    private val _isStreamPlaying = MutableStateFlow(false)
    override val isStreamPlaying: StateFlow<Boolean> = _isStreamPlaying

    private val _streamStatusMessage = MutableStateFlow("Enter Kirtan audio stream URL & tap Play & Listen")
    override val streamStatusMessage: StateFlow<String> = _streamStatusMessage

    private val _isStreamAudioMuted = MutableStateFlow(false)
    override val isStreamAudioMuted: StateFlow<Boolean> = _isStreamAudioMuted

    private var serverEngine: EmbeddedServer<CIOApplicationEngine, CIOApplicationEngine.Configuration>? = null
    private val sessions = CopyOnWriteArraySet<DefaultWebSocketServerSession>()
    private var latestPayloadJson: String = Json.encodeToString(BroadcastPayload())
    private val serverScope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    private var speechRecognizer: SpeechRecognizer? = null
    private var exoPlayer: ExoPlayer? = null
    private var streamRelaySocket: ServerSocket? = null
    private var streamRelayJob: Job? = null
    private val streamLogs = ArrayDeque<String>()

    // Direct Digital PCM Pipe (bypasses physical mic on Android 13+)
    @Volatile
    private var useDirectStreamPcmPipe = false
    @Volatile
    private var activePcmPipeWriteStream: ParcelFileDescriptor.AutoCloseOutputStream? = null
    private var activePcmPipeReadFd: ParcelFileDescriptor? = null

    private var muteRestoreJob: Job? = null
    private var restartCycleJob: Job? = null
    private var acousticWatchdogJob: Job? = null
    private var keepListeningLoop = false

    private var isShabadLocked = false
    private var unmatchedWordsWhileLocked = 0
    private var lastVocalActivityMs = 0L
    private var lastMusicActivityMs = 0L
    private var lineBufferClearedForInterlude = false
    private val wordsBuffer = ArrayDeque<String>()

    fun attachActivity(
        activity: Activity,
        requestMic: () -> Unit
    ) {
        appContext = activity.applicationContext
        activityRef = WeakReference(activity)
        micRequester = requestMic
    }

    fun onMicPermissionGranted() {
        val pendingUrl = pendingStreamUrlAfterPerm
        if (!pendingUrl.isNullOrBlank()) {
            pendingStreamUrlAfterPerm = null
            startStreamUrlPlayAndListen(pendingUrl)
        } else {
            startVoiceListening()
        }
    }

    override fun saveLastStreamUrl(url: String) {
        val ctx = appContext ?: return
        ctx.getSharedPreferences("gurbani_tv_prefs", Context.MODE_PRIVATE)
            .edit().putString("last_stream_url", url).apply()
    }

    override fun loadLastStreamUrl(): String {
        val ctx = appContext ?: return ""
        return ctx.getSharedPreferences("gurbani_tv_prefs", Context.MODE_PRIVATE)
            .getString("last_stream_url", "") ?: ""
    }

    override fun toggleStreamAudioMute() {
        val newMuted = !_isStreamAudioMuted.value
        _isStreamAudioMuted.value = newMuted
        val vol = if (newMuted) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) 0.0f else 0.28f
        } else {
            1.0f
        }
        activityRef?.get()?.runOnUiThread {
            try {
                exoPlayer?.volume = vol
            } catch (_: Exception) { }
        }
    }

    @Synchronized
    private fun appendStreamLog(step: String) {
        if (streamLogs.lastOrNull() == "• $step") return
        streamLogs.addLast("• $step")
        while (streamLogs.size > 4) streamLogs.removeFirst()
        _streamStatusMessage.value = streamLogs.joinToString("\n")
    }

    @Synchronized
    private fun clearStreamLogs() {
        streamLogs.clear()
    }

    private fun closeActivePcmPipe() {
        try { activePcmPipeWriteStream?.close() } catch (_: Exception) { }
        activePcmPipeWriteStream = null
        try { activePcmPipeReadFd?.close() } catch (_: Exception) { }
        activePcmPipeReadFd = null
    }

    @OptIn(UnstableApi::class)
    private fun createStreamPcmTapProcessor(): TeeAudioProcessor {
        return TeeAudioProcessor(object : TeeAudioProcessor.AudioBufferSink {
            private var currentSampleRate = 44100
            private var currentChannels = 2
            private var currentEncoding = C.ENCODING_PCM_16BIT
            private var resamplePhase = 0.0

            override fun flush(sampleRateHz: Int, channelCount: Int, encoding: Int) {
                currentSampleRate = sampleRateHz.coerceAtLeast(8000)
                currentChannels = channelCount.coerceAtLeast(1)
                currentEncoding = encoding
                resamplePhase = 0.0
            }

            override fun handleBuffer(buffer: ByteBuffer) {
                val pipeOut = activePcmPipeWriteStream ?: return
                if (!useDirectStreamPcmPipe || currentEncoding != C.ENCODING_PCM_16BIT) return

                val dup = buffer.duplicate().order(ByteOrder.LITTLE_ENDIAN)
                val totalShorts = dup.remaining() / 2
                val frames = totalShorts / currentChannels
                if (frames <= 0) return

                val step = currentSampleRate.toDouble() / 16000.0
                val outEstimated = ((frames / step).toInt() + 4) * 2
                val outBytes = ByteArray(outEstimated)
                var outPos = 0

                while (resamplePhase < frames) {
                    val idx = resamplePhase.toInt()
                    val monoSample: Int = if (currentChannels >= 2) {
                        val l = dup.getShort(idx * currentChannels * 2).toInt()
                        val r = dup.getShort((idx * currentChannels + 1) * 2).toInt()
                        (l + r) / 2
                    } else {
                        dup.getShort(idx * 2).toInt()
                    }

                    if (outPos + 1 < outBytes.size) {
                        outBytes[outPos++] = (monoSample and 0xFF).toByte()
                        outBytes[outPos++] = ((monoSample shr 8) and 0xFF).toByte()
                    }
                    resamplePhase += step
                }
                resamplePhase -= frames

                if (outPos > 0) {
                    try {
                        pipeOut.write(outBytes, 0, outPos)
                    } catch (_: Exception) {
                    }
                }
            }
        })
    }

    @OptIn(UnstableApi::class)
    override fun startStreamUrlPlayAndListen(streamUrl: String) {
        val act = activityRef?.get() ?: return
        val hasPerm = act.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (!hasPerm) {
            pendingStreamUrlAfterPerm = streamUrl
            micRequester?.invoke()
            return
        }

        val cleanedUrl = streamUrl.trim()
            .substringAfter("](")
            .removePrefix("[")
            .removeSuffix(")")
            .trim()

        if (cleanedUrl.isBlank()) return

        stopStreamUrlPlayAndListen()
        clearStreamLogs()
        activeUpstreamStreamUrl = cleanedUrl
        appendStreamLog("1. Starting local HTTP/1.0 relay...")

        streamRelayJob = serverScope.launch(Dispatchers.IO) {
            try {
                val relayServer = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
                streamRelaySocket = relayServer
                val relayPort = relayServer.localPort
                appendStreamLog("2. Relay ready on 127.0.0.1:$relayPort")

                launch(Dispatchers.IO) {
                    while (isActive && activeUpstreamStreamUrl.isNotEmpty() && !relayServer.isClosed) {
                        val client = try {
                            relayServer.accept()
                        } catch (_: Exception) {
                            break
                        }
                        launch(Dispatchers.IO) {
                            handleRelayClient(client, cleanedUrl)
                        }
                    }
                }

                val localStreamUrl = "http://127.0.0.1:$relayPort/stream"
                appendStreamLog("3. Starting ExoPlayer (Direct Digital PCM)...")

                withContext(Dispatchers.Main) {
                    try {
                        val loadControl = DefaultLoadControl.Builder()
                            .setBufferDurationsMs(2000, 10000, 1000, 1500)
                            .build()

                        val pcmTap = createStreamPcmTapProcessor()
                        val renderersFactory = object : DefaultRenderersFactory(act) {
                            override fun buildAudioSink(
                                context: Context,
                                enableFloatOutput: Boolean,
                                enableAudioTrackPlaybackParams: Boolean
                            ): AudioSink {
                                return DefaultAudioSink.Builder(context)
                                    .setAudioProcessors(arrayOf(pcmTap))
                                    .build()
                            }
                        }

                        val player = ExoPlayer.Builder(act, renderersFactory)
                            .setLoadControl(loadControl)
                            .setAudioAttributes(
                                AudioAttributes.Builder()
                                    .setUsage(C.USAGE_MEDIA)
                                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                                    .build(),
                                false
                            )
                            .build()

                        player.addListener(object : Player.Listener {
                            override fun onPlaybackStateChanged(playbackState: Int) {
                                when (playbackState) {
                                    Player.STATE_BUFFERING -> {
                                        if (!_isStreamPlaying.value) {
                                            appendStreamLog("ExoPlayer buffering audio...")
                                        }
                                    }
                                    Player.STATE_READY -> {
                                        if (!_isStreamPlaying.value) {
                                            _isStreamPlaying.value = true
                                            val directMode = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                                            appendStreamLog(
                                                if (directMode)
                                                    "5. Direct Digital Audio -> pa-IN (Mic Off!)"
                                                else
                                                    "5. Playing live! Listening (pa-IN)..."
                                            )
                                            startVoiceListeningInternal(
                                                fromStream = true,
                                                directPcm = directMode
                                            )
                                        }
                                    }
                                    Player.STATE_ENDED -> {
                                        _isStreamPlaying.value = false
                                        appendStreamLog("Stream ended")
                                        stopVoiceListening()
                                    }
                                }
                            }

                            override fun onPlayerError(error: PlaybackException) {
                                _isStreamPlaying.value = false
                                appendStreamLog("ExoPlayer error: ${error.errorCodeName}")
                                stopVoiceListening()
                            }
                        })

                        val vol = if (_isStreamAudioMuted.value) {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) 0.0f else 0.28f
                        } else {
                            1.0f
                        }
                        player.volume = vol
                        player.setMediaItem(MediaItem.fromUri(localStreamUrl))
                        player.prepare()
                        player.playWhenReady = true
                        exoPlayer = player
                    } catch (e: Exception) {
                        _isStreamPlaying.value = false
                        appendStreamLog("ExoPlayer init failed: ${e.message}")
                    }
                }
            } catch (e: Exception) {
                _isStreamPlaying.value = false
                appendStreamLog("Relay error: ${e.message}")
            }
        }
    }

    private fun handleRelayClient(client: Socket, upstreamUrl: String) {
        var upstreamSocket: Closeable? = null
        var upstreamIn: InputStream? = null
        try {
            client.tcpNoDelay = true
            client.soTimeout = 15000
            val clientIn = BufferedInputStream(client.getInputStream(), 2048)
            val clientOut = client.getOutputStream()

            val requestLine = readAsciiLine(clientIn).orEmpty()
            while (true) {
                val hdr = readAsciiLine(clientIn) ?: break
                if (hdr.isEmpty()) break
            }

            if (requestLine.startsWith("HEAD", ignoreCase = true)) {
                val headResp = "HTTP/1.0 200 OK\r\n" +
                    "Content-Type: audio/mpeg\r\n" +
                    "Accept-Ranges: none\r\n" +
                    "Connection: close\r\n\r\n"
                clientOut.write(headResp.toByteArray(Charsets.US_ASCII))
                clientOut.flush()
                return
            }

            val (sock, input, mimeType) = openShoutcastRawStream(upstreamUrl)
            upstreamSocket = sock
            upstreamIn = input

            val headers = "HTTP/1.0 200 OK\r\n" +
                "Content-Type: $mimeType\r\n" +
                "Accept-Ranges: none\r\n" +
                "Cache-Control: no-cache\r\n" +
                "Connection: close\r\n\r\n"
            clientOut.write(headers.toByteArray(Charsets.US_ASCII))
            clientOut.flush()

            val buf = ByteArray(1024)
            var totalBytes = 0L
            var lastLoggedKb = 0L

            while (activeUpstreamStreamUrl.isNotEmpty() && !client.isClosed) {
                val read = input.read(buf)
                if (read == -1) break
                clientOut.write(buf, 0, read)
                clientOut.flush()

                totalBytes += read
                if (!_isStreamPlaying.value) {
                    val kb = totalBytes / 1024
                    if (kb >= lastLoggedKb + 4) {
                        lastLoggedKb = kb
                        appendStreamLog("4. Streaming audio: $kb KB received...")
                    }
                }
            }
        } catch (e: Exception) {
            val msg = e.message.orEmpty()
            val isLocalClose = msg.contains("Broken pipe", ignoreCase = true) ||
                msg.contains("Connection reset by peer", ignoreCase = true) ||
                msg.contains("Socket closed", ignoreCase = true)
            if (!isLocalClose && activeUpstreamStreamUrl.isNotEmpty()) {
                appendStreamLog("Upstream error: $msg")
            }
        } finally {
            try { upstreamIn?.close() } catch (_: Exception) { }
            try { upstreamSocket?.close() } catch (_: Exception) { }
            try { client.close() } catch (_: Exception) { }
        }
    }

    override fun stopStreamUrlPlayAndListen() {
        _isStreamPlaying.value = false
        useDirectStreamPcmPipe = false
        activeUpstreamStreamUrl = ""
        closeActivePcmPipe()
        streamRelayJob?.cancel()
        streamRelayJob = null
        try { streamRelaySocket?.close() } catch (_: Exception) { }
        streamRelaySocket = null

        val playerToRelease = exoPlayer
        exoPlayer = null
        if (playerToRelease != null) {
            activityRef?.get()?.runOnUiThread {
                try {
                    playerToRelease.stop()
                    playerToRelease.release()
                } catch (_: Exception) { }
            }
        }

        _streamStatusMessage.value = "Stream stopped"
        stopVoiceListening()
    }

    @SuppressLint("CustomX509TrustManager", "TrustAllX509TrustManager")
    private fun openShoutcastRawStream(rawUrl: String): Triple<Closeable, InputStream, String> {
        var currentUrl = rawUrl.trim().replace(" ", "%20")
        var redirects = 0

        val trustAllCerts = arrayOf<TrustManager>(object : X509TrustManager {
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
            override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) {}
            override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {}
        })
        val sslContext = SSLContext.getInstance("TLS").apply {
            init(null, trustAllCerts, SecureRandom())
        }

        while (redirects < 6) {
            val uri = URI(currentUrl)
            val isHttps = uri.scheme.equals("https", ignoreCase = true)
            val host = uri.host ?: throw IllegalArgumentException("Invalid host in URL")
            val port = if (uri.port > 0) uri.port else if (isHttps) 443 else 80
            val pathWithQuery = buildString {
                append(if (uri.rawPath.isNullOrEmpty()) "/" else uri.rawPath)
                if (!uri.rawQuery.isNullOrEmpty()) append("?").append(uri.rawQuery)
            }

            appendStreamLog("Connecting TCP to $host:$port...")
            val rawSocket = Socket()
            rawSocket.soTimeout = 20000
            rawSocket.tcpNoDelay = true
            rawSocket.connect(InetSocketAddress(host, port), 12000)

            val socket: Socket = if (isHttps) {
                appendStreamLog("TLS handshake ($host)...")
                (sslContext.socketFactory.createSocket(rawSocket, host, port, true) as SSLSocket).apply {
                    val params = sslParameters
                    if (!host.matches(Regex("^\\d+\\.\\d+\\.\\d+\\.\\d+$"))) {
                        params.serverNames = listOf(SNIHostName(host))
                    }
                    sslParameters = params
                    startHandshake()
                }
            } else {
                rawSocket
            }

            val out: OutputStream = socket.getOutputStream()
            val req = "GET $pathWithQuery HTTP/1.0\r\n" +
                "Host: $host:$port\r\n" +
                "User-Agent: VLC/3.0.18 LibVLC/3.0.18\r\n" +
                "Icy-MetaData: 0\r\n" +
                "Accept: */*\r\n" +
                "Connection: keep-alive\r\n\r\n"
            out.write(req.toByteArray(Charsets.US_ASCII))
            out.flush()

            val bufferedIn = BufferedInputStream(socket.getInputStream(), 8192)
            val headerLines = ArrayList<String>()
            while (true) {
                val line = readAsciiLine(bufferedIn) ?: break
                if (line.isEmpty()) break
                headerLines.add(line)
            }

            val statusLine = headerLines.firstOrNull().orEmpty()
            val ctLine = headerLines.firstOrNull { it.startsWith("Content-Type:", ignoreCase = true) }
                ?.substringAfter(":")?.trim().orEmpty()
            appendStreamLog("Server: ${statusLine.ifBlank { "OK" }} (${ctLine.ifBlank { "audio" }})")

            if (statusLine.contains(" 301 ") || statusLine.contains(" 302 ") || statusLine.contains(" 307 ") || statusLine.contains(" 308 ")) {
                val locLine = headerLines.firstOrNull { it.startsWith("Location:", ignoreCase = true) }
                val loc = locLine?.substringAfter(":")?.trim()
                socket.close()
                if (loc.isNullOrEmpty()) throw IllegalStateException("Redirect without Location")
                currentUrl = URI(currentUrl).resolve(loc).toString().replace(" ", "%20")
                redirects++
                continue
            }

            if (!statusLine.contains("200")) {
                socket.close()
                throw IllegalStateException("Server returned: $statusLine")
            }

            if (ctLine.contains("scpls", ignoreCase = true) ||
                ctLine.contains("mpegurl", ignoreCase = true) ||
                currentUrl.endsWith(".pls", ignoreCase = true) ||
                currentUrl.endsWith(".m3u", ignoreCase = true)
            ) {
                val playlistText = bufferedIn.bufferedReader(Charsets.UTF_8).use { it.readText() }
                socket.close()
                val extractedUrl = playlistText.lineSequence()
                    .map { it.trim() }
                    .firstOrNull {
                        it.startsWith("File1=", ignoreCase = true) ||
                            it.startsWith("http://", ignoreCase = true) ||
                            it.startsWith("https://", ignoreCase = true)
                    }
                    ?.substringAfter("File1=", missingDelimiterValue = "")
                    ?.ifBlank { null }
                    ?: playlistText.lineSequence().map { it.trim() }.firstOrNull { it.startsWith("http", ignoreCase = true) }
                    ?: throw IllegalStateException("No stream URL found inside playlist")
                appendStreamLog("Playlist -> $extractedUrl")
                currentUrl = extractedUrl.trim().replace(" ", "%20")
                redirects++
                continue
            }

            val mimeType = when {
                ctLine.contains("aac", ignoreCase = true) -> "audio/aac"
                ctLine.contains("ogg", ignoreCase = true) -> "audio/ogg"
                ctLine.isNotBlank() -> ctLine.substringBefore(";").trim()
                else -> "audio/mpeg"
            }

            return Triple(socket, bufferedIn, mimeType)
        }
        throw IllegalStateException("Too many redirects")
    }

    private fun readAsciiLine(input: InputStream): String? {
        val baos = ByteArrayOutputStream(128)
        while (true) {
            val b = input.read()
            if (b == -1) return if (baos.size() == 0) null else baos.toString("US-ASCII")
            if (b == '\n'.code) break
            if (b != '\r'.code) baos.write(b)
        }
        return baos.toString("US-ASCII")
    }

    override fun notifyMainShabadLocked(isLocked: Boolean) {
        isShabadLocked = isLocked
        unmatchedWordsWhileLocked = 0
        if (isLocked) {
            wordsBuffer.clear()
            _kirtanState.value = KirtanTrackingState.LOCKED_SHABAD_FAST_3_4
            _voiceStatusMessage.value = "Shabad Locked • Matching initial 2–3 words (≥65%)"
            if (_isStreamPlaying.value) {
                _streamStatusMessage.value = "Direct Stream • Shabad Locked (2–3 words ≥65%)"
            }
        } else {
            _kirtanState.value = if (_isListening.value) KirtanTrackingState.GLOBAL_DISCOVERY_LONG else KirtanTrackingState.IDLE
        }
    }

    override fun notifyPangtiMatched() {
        unmatchedWordsWhileLocked = 0
        wordsBuffer.clear()
    }

    override fun forceNewShabadSearch() {
        isShabadLocked = false
        unmatchedWordsWhileLocked = 0
        wordsBuffer.clear()
        _liveRecognizedSpeech.value = ""
        _kirtanState.value = KirtanTrackingState.GLOBAL_DISCOVERY_LONG
        _voiceStatusMessage.value = "New Shabad Mode • Listening for 6–8+ words (≥65%)..."
        if (_isStreamPlaying.value) {
            _streamStatusMessage.value = "Direct Stream • Searching all Banis (6–8+ words)..."
        }
    }

    override fun startVoiceListening() {
        if (_isStreamPlaying.value) {
            stopStreamUrlPlayAndListen()
        }
        startVoiceListeningInternal(fromStream = false, directPcm = false)
    }

    private fun startVoiceListeningInternal(fromStream: Boolean, directPcm: Boolean) {
        val act = activityRef?.get() ?: return
        val hasPerm = act.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (!hasPerm) {
            micRequester?.invoke()
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(act)) {
            _voiceStatusMessage.value = "Google Speech Service unavailable on this device."
            return
        }

        useDirectStreamPcmPipe = directPcm && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
        keepListeningLoop = true
        _isListening.value = true
        unmatchedWordsWhileLocked = 0
        wordsBuffer.clear()
        _liveRecognizedSpeech.value = ""
        lastVocalActivityMs = System.currentTimeMillis()
        lastMusicActivityMs = System.currentTimeMillis()
        _kirtanState.value = if (isShabadLocked)
            KirtanTrackingState.LOCKED_SHABAD_FAST_3_4
        else
            KirtanTrackingState.GLOBAL_DISCOVERY_LONG

        startAcousticWatchdog()
        muteSystemBeepTemporarily(550L)

        act.runOnUiThread {
            try {
                speechRecognizer?.destroy()
                speechRecognizer = SpeechRecognizer.createSpeechRecognizer(act).apply {
                    setRecognitionListener(object : RecognitionListener {
                        override fun onReadyForSpeech(params: Bundle?) {
                            val modeTag = if (useDirectStreamPcmPipe) "Direct Stream (No Mic)" else "Playing Stream"
                            val msg = when (_kirtanState.value) {
                                KirtanTrackingState.LOCKED_SHABAD_FAST_3_4 ->
                                    "Shabad Locked • Tracking initial 2–3 words (≥65%)..."
                                KirtanTrackingState.MUSIC_INTERLUDE_NEXT_LINE ->
                                    "Music playing • Ready for initial 2–3 words of next line..."
                                else ->
                                    "Listening for 6–8+ words (≥65% Gurbani match)..."
                            }
                            _voiceStatusMessage.value = msg
                            if (fromStream || _isStreamPlaying.value) {
                                _streamStatusMessage.value = "$modeTag • $msg"
                            }
                        }

                        override fun onBeginningOfSpeech() {
                            lastVocalActivityMs = System.currentTimeMillis()
                            lastMusicActivityMs = lastVocalActivityMs
                            lineBufferClearedForInterlude = false
                            if (isShabadLocked) {
                                _kirtanState.value = KirtanTrackingState.LOCKED_SHABAD_FAST_3_4
                            }
                        }

                        override fun onRmsChanged(rmsdB: Float) {
                            if (rmsdB > 2.2f) {
                                lastMusicActivityMs = System.currentTimeMillis()
                            }
                        }

                        override fun onBufferReceived(buffer: ByteArray?) {}

                        override fun onEndOfSpeech() {
                            muteSystemBeepTemporarily(550L)
                        }

                        override fun onPartialResults(partialResults: Bundle?) {
                            val best = partialResults
                                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                                ?.firstOrNull()
                            if (!best.isNullOrBlank()) {
                                lastVocalActivityMs = System.currentTimeMillis()
                                lastMusicActivityMs = lastVocalActivityMs
                                // Retain up to 20 words so if 15–20 words go unmatched, global discovery has full context
                                val maxKeep = 20
                                val combinedWords = (wordsBuffer.toList() + best)
                                    .joinToString(" ")
                                    .split(Regex("\\s+"))
                                    .filter { it.isNotBlank() }
                                    .takeLast(maxKeep)

                                if (isShabadLocked && combinedWords.size >= 15) {
                                    isShabadLocked = false
                                    unmatchedWordsWhileLocked = 0
                                    _kirtanState.value = KirtanTrackingState.GLOBAL_DISCOVERY_LONG
                                    _voiceStatusMessage.value = "15+ words unmatched • Searching all Banis for new Shabad..."
                                    if (_isStreamPlaying.value) {
                                        _streamStatusMessage.value = "Direct Stream • 15+ words unmatched, searching new Shabad..."
                                    }
                                }
                                _liveRecognizedSpeech.value = combinedWords.joinToString(" ")
                            }
                        }

                        override fun onResults(results: Bundle?) {
                            muteSystemBeepTemporarily(550L)
                            val best = results
                                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                                ?.firstOrNull()
                                .orEmpty()
                                .trim()

                            if (best.isNotEmpty()) {
                                lastVocalActivityMs = System.currentTimeMillis()
                                lastMusicActivityMs = lastVocalActivityMs
                                val maxKeep = 20
                                val newWords = best.split(Regex("\\s+")).filter { it.isNotBlank() }
                                newWords.forEach { w ->
                                    wordsBuffer.addLast(w)
                                    while (wordsBuffer.size > maxKeep) wordsBuffer.removeFirst()
                                }

                                if (isShabadLocked) {
                                    unmatchedWordsWhileLocked += newWords.size
                                    if (unmatchedWordsWhileLocked >= 15 || wordsBuffer.size >= 15) {
                                        isShabadLocked = false
                                        unmatchedWordsWhileLocked = 0
                                        _kirtanState.value = KirtanTrackingState.GLOBAL_DISCOVERY_LONG
                                        _voiceStatusMessage.value = "15–20 words unmatched • Searching all Banis for new Shabad..."
                                        if (_isStreamPlaying.value) {
                                            _streamStatusMessage.value = "Direct Stream • 15–20 words unmatched, searching new Shabad..."
                                        }
                                    }
                                }
                                _liveRecognizedSpeech.value = wordsBuffer.joinToString(" ")
                            }

                            if (keepListeningLoop) {
                                scheduleNextSilentCycle(150L)
                            } else {
                                _isListening.value = false
                            }
                        }

                        override fun onError(error: Int) {
                            muteSystemBeepTemporarily(550L)
                            if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                                stopVoiceListening()
                                return
                            }
                            if (keepListeningLoop) {
                                scheduleNextSilentCycle(350L)
                            } else {
                                _isListening.value = false
                            }
                        }

                        override fun onEvent(eventType: Int, params: Bundle?) {}
                    })
                    startListening(buildPunjabiIntent())
                }
            } catch (e: Exception) {
                _isListening.value = false
                _voiceStatusMessage.value = "Voice init failed: ${e.message}"
            }
        }
    }

    private fun startAcousticWatchdog() {
        acousticWatchdogJob?.cancel()
        acousticWatchdogJob = serverScope.launch {
            while (isActive && keepListeningLoop) {
                delay(500L)
                val now = System.currentTimeMillis()
                val vocalGapMs = now - lastVocalActivityMs
                val musicGapMs = now - lastMusicActivityMs

                if (isShabadLocked) {
                    if (vocalGapMs >= 8000L && musicGapMs >= 8000L) {
                        isShabadLocked = false
                        unmatchedWordsWhileLocked = 0
                        wordsBuffer.clear()
                        _liveRecognizedSpeech.value = ""
                        _kirtanState.value = KirtanTrackingState.GLOBAL_DISCOVERY_LONG
                        _voiceStatusMessage.value = "Shabad ended • Listening for 6–8+ words of next Shabad..."
                        if (_isStreamPlaying.value) {
                            _streamStatusMessage.value = "Direct Stream • Searching for next Shabad..."
                        }
                    } else if (vocalGapMs >= 1600L && musicGapMs < 1600L && !lineBufferClearedForInterlude && unmatchedWordsWhileLocked < 12) {
                        lineBufferClearedForInterlude = true
                        wordsBuffer.clear()
                        _kirtanState.value = KirtanTrackingState.MUSIC_INTERLUDE_NEXT_LINE
                        _voiceStatusMessage.value = "Music interlude • Ready for initial 2–3 words of next line..."
                    }
                }
            }
        }
    }

    private fun scheduleNextSilentCycle(delayMs: Long) {
        restartCycleJob?.cancel()
        restartCycleJob = serverScope.launch {
            delay(delayMs)
            if (!keepListeningLoop) return@launch
            muteSystemBeepTemporarily(550L)
            withContext(Dispatchers.Main) {
                try {
                    speechRecognizer?.cancel()
                    speechRecognizer?.startListening(buildPunjabiIntent())
                } catch (_: Exception) { }
            }
        }
    }

    private fun buildPunjabiIntent(): Intent {
        val completeSilenceMs = if (isShabadLocked) 1400L else 4800L
        val possibleSilenceMs = if (isShabadLocked) 950L else 3600L

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "pa-IN")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "pa-IN")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, completeSilenceMs)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, possibleSilenceMs)
        }

        if (useDirectStreamPcmPipe && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            try {
                closeActivePcmPipe()
                val pipe = ParcelFileDescriptor.createPipe()
                val readFd = pipe[0]
                val writeFd = pipe[1]
                activePcmPipeReadFd = readFd
                activePcmPipeWriteStream = ParcelFileDescriptor.AutoCloseOutputStream(writeFd)

                intent.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, readFd)
                intent.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
                intent.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
                intent.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, 16000)
            } catch (_: Exception) {
                closeActivePcmPipe()
            }
        }

        return intent
    }

    override fun stopVoiceListening() {
        keepListeningLoop = false
        useDirectStreamPcmPipe = false
        closeActivePcmPipe()
        restartCycleJob?.cancel()
        acousticWatchdogJob?.cancel()
        muteSystemBeepTemporarily(550L)
        _isListening.value = false
        _kirtanState.value = KirtanTrackingState.IDLE
        _voiceStatusMessage.value = "Stopped • Tap green button to listen"
        activityRef?.get()?.runOnUiThread {
            try {
                speechRecognizer?.stopListening()
                speechRecognizer?.destroy()
            } catch (_: Exception) { }
            speechRecognizer = null
        }
    }

    private fun muteSystemBeepTemporarily(durationMs: Long) {
        val ctx = appContext ?: return
        val audioManager = ctx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        muteRestoreJob?.cancel()
        try {
            audioManager.adjustStreamVolume(AudioManager.STREAM_NOTIFICATION, AudioManager.ADJUST_MUTE, 0)
            audioManager.adjustStreamVolume(AudioManager.STREAM_SYSTEM, AudioManager.ADJUST_MUTE, 0)
        } catch (_: Exception) { }

        muteRestoreJob = serverScope.launch(Dispatchers.Main) {
            delay(durationMs)
            try {
                audioManager.adjustStreamVolume(AudioManager.STREAM_NOTIFICATION, AudioManager.ADJUST_UNMUTE, 0)
                audioManager.adjustStreamVolume(AudioManager.STREAM_SYSTEM, AudioManager.ADJUST_UNMUTE, 0)
            } catch (_: Exception) { }
        }
    }

    override fun loadBundledVersesJson(): String {
        val ctx = appContext ?: return ""
        return try {
            val assets = ctx.assets.list("")?.toSet().orEmpty()
            if ("verses.json" in assets) {
                ctx.assets.open("verses.json").bufferedReader(Charsets.UTF_8).use { it.readText() }
            } else {
                ""
            }
        } catch (_: Exception) {
            ""
        }
    }

    override fun savePersistedVersesJson(rawJson: String) {
        val ctx = appContext ?: return
        try {
            File(ctx.filesDir, "synced_verses.json").writeText(rawJson, Charsets.UTF_8)
        } catch (_: Exception) { }
    }

    override fun loadPersistedVersesJson(): String {
        val ctx = appContext ?: return ""
        return try {
            val file = File(ctx.filesDir, "synced_verses.json")
            if (file.exists()) file.readText(Charsets.UTF_8) else ""
        } catch (_: Exception) {
            ""
        }
    }

    override fun getGurmukhiFontFamily(): FontFamily {
        val ctx = appContext ?: return FontFamily.SansSerif
        return try {
            val assetList = ctx.assets.list("fonts")?.toSet().orEmpty()
            val regFile = File(ctx.filesDir, "NotoSansGurmukhi-Regular.ttf")
            val boldFile = File(ctx.filesDir, "NotoSansGurmukhi-Bold.ttf")

            if ("NotoSansGurmukhi-Regular.ttf" in assetList && !regFile.exists()) {
                ctx.assets.open("fonts/NotoSansGurmukhi-Regular.ttf").use { input ->
                    regFile.outputStream().use { input.copyTo(it) }
                }
            }
            if ("NotoSansGurmukhi-Bold.ttf" in assetList && !boldFile.exists()) {
                ctx.assets.open("fonts/NotoSansGurmukhi-Bold.ttf").use { input ->
                    boldFile.outputStream().use { input.copyTo(it) }
                }
            }

            if (regFile.exists() && regFile.length() > 1024 && boldFile.exists() && boldFile.length() > 1024) {
                FontFamily(
                    Font(regFile, FontWeight.Normal),
                    Font(boldFile, FontWeight.Bold)
                )
            } else {
                FontFamily.SansSerif
            }
        } catch (_: Exception) {
            FontFamily.SansSerif
        }
    }

    override fun saveSelectedMeaningLanguages(codes: List<String>) {
        val ctx = appContext ?: return
        val prefs = ctx.getSharedPreferences("gurbani_tv_prefs", Context.MODE_PRIVATE)
        prefs.edit().putString("meaning_langs", codes.take(3).joinToString(",")).apply()
    }

    override fun loadSelectedMeaningLanguages(): List<String> {
        val ctx = appContext ?: return listOf("pa", "en")
        val prefs = ctx.getSharedPreferences("gurbani_tv_prefs", Context.MODE_PRIVATE)
        val raw = prefs.getString("meaning_langs", null) ?: return listOf("pa", "en")
        return raw.split(",").filter { it.isNotBlank() }.take(3)
    }

    fun refreshServerIpAddress() {
        _serverUrl.value = "http://${getLocalIpAddress()}:$activePort"
    }

    override fun startLocalDisplayServer(port: Int) {
        if (_isServerRunning.value && serverEngine != null) {
            refreshServerIpAddress()
            return
        }

        val candidatePorts = listOf(51430, 52080, 58080, 38080, 45080, 0)

        serverScope.launch {
            for (candidate in candidatePorts) {
                try {
                    val freePort = ServerSocket(candidate).use { it.localPort }

                    serverEngine?.stop(100, 200)
                    serverEngine = embeddedServer(CIO, port = freePort, host = "0.0.0.0") {
                        install(WebSockets) {
                            pingPeriod = 15.seconds
                            timeout = 30.seconds
                        }
                        routing {
                            get("/") {
                                call.respondText(buildProjectorHtml(), ContentType.Text.Html)
                            }
                            get("/ping") {
                                call.respondText("OK - Live Gurbani TV Active on $freePort", ContentType.Text.Plain)
                            }
                            webSocket("/live") {
                                sessions.add(this)
                                _connectedScreensCount.value = sessions.size
                                try {
                                    send(Frame.Text(latestPayloadJson))
                                    for (frame in incoming) { }
                                } finally {
                                    sessions.remove(this)
                                    _connectedScreensCount.value = sessions.size
                                }
                            }
                        }
                    }.start(wait = false)

                    activePort = freePort
                    _isServerRunning.value = true
                    refreshServerIpAddress()
                    return@launch
                } catch (_: Exception) {
                }
            }
            _isServerRunning.value = false
        }
    }

    override fun stopLocalDisplayServer() {
        serverEngine?.stop(500, 1000)
        serverEngine = null
        sessions.clear()
        _connectedScreensCount.value = 0
        _isServerRunning.value = false
    }

    override fun broadcastPangti(payload: BroadcastPayload) {
        latestPayloadJson = Json.encodeToString(payload)
        serverScope.launch {
            sessions.forEach { session ->
                try {
                    session.send(Frame.Text(latestPayloadJson))
                } catch (_: Exception) { }
            }
        }
    }

    override fun openWifiDirectOrCastSettings() {
        val act = activityRef?.get() ?: return
        try {
            act.startActivity(Intent(Settings.ACTION_CAST_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {
            act.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    private fun getLocalIpAddress(): String {
        var fallbackIp: String? = null
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            while (interfaces.hasMoreElements()) {
                val intf = interfaces.nextElement()
                if (!intf.isUp || intf.isLoopback) continue
                val name = intf.name.lowercase()
                val addrs = intf.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (!addr.isLoopbackAddress && addr is Inet4Address) {
                        val ip = addr.hostAddress ?: continue
                        if (name.startsWith("wlan") || name.startsWith("ap") || name.startsWith("swlan")) {
                            return ip
                        }
                        if (!name.startsWith("rmnet") && !name.startsWith("ccmni")) {
                            fallbackIp = ip
                        }
                    }
                }
            }
        } catch (_: Exception) { }
        return fallbackIp ?: "192.168.43.1"
    }

    private fun buildProjectorHtml(): String {
        return """
<!DOCTYPE html>
<html lang="pa">
<head>
<meta charset="UTF-8" />
<meta name="viewport" content="width=device-width, initial-scale=1.0" />
<title>Live Gurbani TV Display</title>
<link href="https://fonts.googleapis.com/css2?family=Noto+Sans+Gurmukhi:wght@400;700&display=swap" rel="stylesheet">
<style>
  * { box-sizing: border-box; margin: 0; padding: 0; }
  body {
    background: #FFFFFF;
    color: #111827;
    font-family: 'Noto Sans Gurmukhi', system-ui, sans-serif;
    height: 100vh;
    display: flex;
    flex-direction: column;
    justify-content: center;
    align-items: center;
    text-align: center;
    padding: 4vw 4vw 8vh 4vw;
    overflow: hidden;
  }
  #stage {
    display: none;
    flex-direction: column;
    align-items: center;
    width: 100%;
  }
  #gurmukhi {
    color: #C8102E;
    font-size: 5.0vw;
    font-weight: 700;
    line-height: 1.45;
    margin-bottom: 2.0vh;
  }
  #pronunciation {
    color: #111827;
    font-size: 2.5vw;
    font-weight: 600;
    line-height: 1.35;
    max-width: 90vw;
    margin-bottom: 1.8vh;
  }
  .meaning-line {
    color: #0B5394;
    font-size: 2.4vw;
    font-weight: 500;
    line-height: 1.4;
    max-width: 90vw;
    margin-bottom: 1.2vh;
  }
  #idle-qr-box {
    display: flex;
    flex-direction: column;
    align-items: center;
    justify-content: center;
    gap: 2.2vh;
  }
  #qr-canvas {
    width: 26vmin;
    height: 26vmin;
    padding: 1.5vmin;
    background: #FFFFFF;
    border: 4px solid #0F2942;
    border-radius: 18px;
  }
  #connect-url {
    font-size: 3.0vw;
    font-weight: 800;
    color: #0F2942;
    letter-spacing: 0.5px;
  }
  #connect-hint {
    font-size: 1.7vw;
    color: #475569;
    font-weight: 600;
  }
  #brand-left {
    position: fixed;
    bottom: 2.2vh;
    left: 3vw;
    font-size: 1.8vw;
    font-weight: 700;
    color: #0F2942;
  }
  #meta {
    position: fixed;
    bottom: 2.2vh;
    right: 3vw;
    font-size: 2.2vw;
    font-weight: 700;
    color: #1E293B;
  }
</style>
</head>
<body>
  <div id="idle-qr-box">
    <canvas id="qr-canvas" width="290" height="290"></canvas>
    <div id="connect-url"></div>
    <div id="connect-hint">Scan QR Code or open IP:Port to connect</div>
  </div>

  <div id="stage">
    <div id="gurmukhi"></div>
    <div id="pronunciation"></div>
    <div id="meanings"></div>
  </div>

  <div id="brand-left">Live Gurbani TV</div>
  <div id="meta"></div>

<script>
  function renderQr(canvas, text) {
    const bytes = new TextEncoder().encode(text);
    const ver = bytes.length <= 32 ? 2 : 3;
    const size = 17 + ver * 4;
    const cap = ver === 2 ? 34 : 55;
    const eccLen = ver === 2 ? 10 : 15;
    const bits = [];
    const pushBits = (val, n) => { for (let i = n - 1; i >= 0; i--) bits.push((val >>> i) & 1); };
    pushBits(4, 4);
    pushBits(bytes.length, 8);
    bytes.forEach(b => pushBits(b, 8));
    pushBits(0, Math.min(4, cap * 8 - bits.length));
    while (bits.length % 8 !== 0) bits.push(0);
    const cw = [];
    for (let i = 0; i < bits.length; i += 8) {
      let v = 0;
      for (let b = 0; b < 8; b++) v = (v << 1) | bits[i + b];
      cw.push(v);
    }
    const pads = [0xEC, 0x11];
    for (let p = 0; cw.length < cap; p++) cw.push(pads[p % 2]);

    const gfMul = (x, y) => {
      let z = 0;
      for (let i = 7; i >= 0; i--) {
        z = (z << 1) ^ ((z >>> 7) * 0x11D);
        z ^= ((y >>> i) & 1) * x;
      }
      return z;
    };
    const gen = new Array(eccLen + 1).fill(0);
    gen[0] = 1;
    let root = 1;
    for (let i = 0; i < eccLen; i++) {
      for (let j = eccLen; j >= 1; j--) gen[j] = gen[j - 1] ^ gfMul(gen[j], root);
      gen[0] = gfMul(gen[0], root);
      root = gfMul(root, 2);
    }
    const rem = new Array(eccLen).fill(0);
    for (const b of cw) {
      const f = b ^ rem[0];
      for (let i = 0; i < eccLen - 1; i++) rem[i] = rem[i + 1];
      rem[eccLen - 1] = 0;
      for (let i = 0; i < eccLen; i++) rem[i] ^= gfMul(gen[i + 1], f);
    }
    const all = cw.concat(rem);

    const mod = Array.from({ length: size }, () => new Array(size).fill(false));
    const fn = Array.from({ length: size }, () => new Array(size).fill(false));
    const setFn = (x, y, d) => { if (x >= 0 && x < size && y >= 0 && y < size) { mod[y][x] = d; fn[y][x] = true; } };
    const finder = (cx, cy) => {
      for (let dy = -4; dy <= 4; dy++)
        for (let dx = -4; dx <= 4; dx++) {
          const dist = Math.max(Math.abs(dx), Math.abs(dy));
          setFn(cx + dx, cy + dy, dist !== 2 && dist <= 3);
        }
    };
    finder(3, 3); finder(size - 4, 3); finder(3, size - 4);
    const ac = size - 7;
    for (let dy = -2; dy <= 2; dy++)
      for (let dx = -2; dx <= 2; dx++)
        setFn(ac + dx, ac + dy, Math.max(Math.abs(dx), Math.abs(dy)) !== 1);
    for (let i = 8; i < size - 8; i++) { setFn(i, 6, i % 2 === 0); setFn(6, i, i % 2 === 0); }
    for (let i = 0; i <= 8; i++) { if (!fn[8][i]) fn[8][i] = true; if (!fn[i][8]) fn[i][8] = true; }
    for (let i = 0; i <= 7; i++) { fn[8][size - 1 - i] = true; fn[size - 1 - i][8] = true; }
    setFn(8, size - 8, true);

    let bi = 0, up = true;
    for (let r = size - 1; r >= 1; r -= 2) {
      if (r === 6) r--;
      for (let v = 0; v < size; v++) {
        const y = up ? size - 1 - v : v;
        for (let j = 0; j < 2; j++) {
          const x = r - j;
          if (!fn[y][x]) {
            let d = bi < all.length * 8 ? (((all[bi >>> 3] >>> (7 - (bi & 7))) & 1) !== 0) : false;
            bi++;
            if ((x + y) % 2 === 0) d = !d;
            mod[y][x] = d;
          }
        }
      }
      up = !up;
    }
    const fmt = 0x77C4;
    for (let i = 0; i <= 5; i++) setFn(8, i, ((fmt >>> i) & 1) !== 0);
    setFn(8, 7, ((fmt >>> 6) & 1) !== 0); setFn(8, 8, ((fmt >>> 7) & 1) !== 0); setFn(7, 8, ((fmt >>> 8) & 1) !== 0);
    for (let i = 9; i <= 14; i++) setFn(14 - i, 8, ((fmt >>> i) & 1) !== 0);
    for (let i = 0; i <= 7; i++) setFn(size - 1 - i, 8, ((fmt >>> i) & 1) !== 0);
    for (let i = 8; i <= 14; i++) setFn(8, size - 15 + i, ((fmt >>> i) & 1) !== 0);

    const ctx = canvas.getContext('2d');
    ctx.fillStyle = '#FFFFFF';
    ctx.fillRect(0, 0, canvas.width, canvas.height);
    const cell = canvas.width / size;
    ctx.fillStyle = '#000000';
    for (let y = 0; y < size; y++)
      for (let x = 0; x < size; x++)
        if (mod[y][x]) ctx.fillRect(x * cell, y * cell, cell + 0.5, cell + 0.5);
  }

  const pageUrl = location.origin;
  document.getElementById('connect-url').textContent = pageUrl;
  renderQr(document.getElementById('qr-canvas'), pageUrl);

  function showIdleQr(show) {
    document.getElementById('idle-qr-box').style.display = show ? 'flex' : 'none';
    document.getElementById('stage').style.display = show ? 'none' : 'flex';
  }

  function connect() {
    const ws = new WebSocket('ws://' + location.host + '/live');
    ws.onmessage = (event) => {
      const data = JSON.parse(event.data);
      const hasContent = !data.isBlankScreen && data.gurmukhi && data.gurmukhi.trim().length > 0;
      if (!hasContent) {
        showIdleQr(true);
        document.getElementById('meta').textContent = '';
        return;
      }
      showIdleQr(false);
      document.getElementById('gurmukhi').textContent = data.gurmukhi;
      document.getElementById('gurmukhi').style.fontSize = (5.0 * (data.fontScale || 1)) + 'vw';
      document.getElementById('pronunciation').textContent = data.transliteration || '';
      const container = document.getElementById('meanings');
      container.innerHTML = '';
      const list = (data.orderedMeanings && data.orderedMeanings.length > 0)
        ? data.orderedMeanings
        : (data.translation ? data.translation.split('\n') : []);
      list.forEach((text) => {
        const div = document.createElement('div');
        div.className = 'meaning-line';
        div.textContent = text;
        container.appendChild(div);
      });
      document.getElementById('meta').textContent = data.sourceInfo || '';
    };
    ws.onclose = () => setTimeout(connect, 1500);
  }
  connect();
</script>
</body>
</html>
        """.trimIndent()
    }
}
