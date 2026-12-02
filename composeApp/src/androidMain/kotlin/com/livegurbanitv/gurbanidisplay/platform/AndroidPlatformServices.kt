package com.livegurbanitv.gurbanidisplay.platform

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import com.livegurbanitv.gurbanidisplay.model.BroadcastPayload
import com.livegurbanitv.gurbanidisplay.network.KirtanTrackingState
import com.livegurbanitv.gurbanidisplay.network.PlatformCastBridge
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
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
import java.io.File
import java.lang.ref.WeakReference
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.text.Normalizer
import java.util.concurrent.CopyOnWriteArraySet
import kotlin.time.Duration.Companion.seconds

object AndroidPlatformServices : PlatformCastBridge {

    private var appContext: Context? = null
    private var activityRef: WeakReference<Activity>? = null
    private var pdfBatchInvoker: ((onProgress: (Int, Int) -> Unit, onPageBatch: (title: String, pageNum: Int, text: String) -> Unit, onComplete: (String) -> Unit) -> Unit)? = null
    private var micRequester: (() -> Unit)? = null

    private var activePort: Int = 51430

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

    private var serverEngine: EmbeddedServer<CIOApplicationEngine, CIOApplicationEngine.Configuration>? = null
    private val sessions = CopyOnWriteArraySet<DefaultWebSocketServerSession>()
    private var latestPayloadJson: String = Json.encodeToString(BroadcastPayload())
    private val serverScope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    private var speechRecognizer: SpeechRecognizer? = null
    private var muteRestoreJob: Job? = null
    private var restartCycleJob: Job? = null
    private var acousticWatchdogJob: Job? = null
    private var keepListeningLoop = false

    private var isShabadLocked = false
    private var lastVocalActivityMs = 0L
    private var lastMusicActivityMs = 0L
    private var lineBufferClearedForInterlude = false
    private val wordsBuffer = ArrayDeque<String>()

    fun attachActivity(
        activity: Activity,
        launchPicker: (
            onProgress: (Int, Int) -> Unit,
            onPageBatch: (title: String, pageNum: Int, text: String) -> Unit,
            onComplete: (String) -> Unit
        ) -> Unit,
        requestMic: () -> Unit
    ) {
        appContext = activity.applicationContext
        activityRef = WeakReference(activity)
        pdfBatchInvoker = launchPicker
        micRequester = requestMic
    }

    override fun notifyMainShabadLocked(isLocked: Boolean) {
        isShabadLocked = isLocked
        if (isLocked) {
            _kirtanState.value = KirtanTrackingState.LOCKED_SHABAD_FAST_3_4
            _voiceStatusMessage.value = "Main Shabad Locked • Matching 3–4 words in ±12 pangtis"
        } else {
            _kirtanState.value = if (_isListening.value) KirtanTrackingState.GLOBAL_DISCOVERY_LONG else KirtanTrackingState.IDLE
        }
    }

    override fun forceNewShabadSearch() {
        isShabadLocked = false
        wordsBuffer.clear()
        _liveRecognizedSpeech.value = ""
        _kirtanState.value = KirtanTrackingState.GLOBAL_DISCOVERY_LONG
        _voiceStatusMessage.value = "New Shabad Mode • Listening longer across all Banis..."
    }

    fun onMicPermissionGranted() {
        startVoiceListening()
    }

    override fun startVoiceListening() {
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

        keepListeningLoop = true
        _isListening.value = true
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
                            _voiceStatusMessage.value = when (_kirtanState.value) {
                                KirtanTrackingState.LOCKED_SHABAD_FAST_3_4 ->
                                    "Shabad Locked • Tracking 3–4 words in ±12 pangtis..."
                                KirtanTrackingState.MUSIC_INTERLUDE_NEXT_LINE ->
                                    "Music playing • Ready for next pangti in Shabad..."
                                else ->
                                    "Listening to find Shabad across all Banis..."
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
                            // Harmonium / Tabla interlude typically registers > 2.2 dB above room noise floor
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
                                val maxKeep = if (isShabadLocked) 4 else 15
                                val combined = (wordsBuffer.toList() + best)
                                    .joinToString(" ")
                                    .split(Regex("\\s+"))
                                    .filter { it.isNotBlank() }
                                    .takeLast(maxKeep)
                                    .joinToString(" ")
                                _liveRecognizedSpeech.value = combined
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
                                val maxKeep = if (isShabadLocked) 4 else 15
                                best.split(Regex("\\s+")).filter { it.isNotBlank() }.forEach { w ->
                                    wordsBuffer.addLast(w)
                                    while (wordsBuffer.size > maxKeep) wordsBuffer.removeFirst()
                                }
                                _liveRecognizedSpeech.value = wordsBuffer.joinToString(" ")
                            }

                            if (keepListeningLoop) {
                                // Ultra-fast 150ms restart so zero syllables are missed between pangtis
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

    /**
     * Monitors vocal gap vs music continuity every 500ms:
     * - Rule 3: Voice pauses >= 1.6s while harmonium/tabla continues -> prepare for next line in same Shabad.
     * - Rule 4 & 6: Both voice AND music stop >= 4.5s -> Shabad ended -> unlock and listen longer for new Shabad.
     */
    private fun startAcousticWatchdog() {
        acousticWatchdogJob?.cancel()
        acousticWatchdogJob = serverScope.launch {
            while (isActive && keepListeningLoop) {
                delay(500L)
                val now = System.currentTimeMillis()
                val vocalGapMs = now - lastVocalActivityMs
                val musicGapMs = now - lastMusicActivityMs

                if (isShabadLocked) {
                    if (vocalGapMs >= 4500L && musicGapMs >= 4500L) {
                        // Rule 4 & 6: Both singing and music stopped -> New Shabad starting
                        isShabadLocked = false
                        wordsBuffer.clear()
                        _liveRecognizedSpeech.value = ""
                        _kirtanState.value = KirtanTrackingState.GLOBAL_DISCOVERY_LONG
                        _voiceStatusMessage.value = "Shabad ended • Listening longer for next Shabad across all Banis..."
                    } else if (vocalGapMs >= 1600L && musicGapMs < 1500L && !lineBufferClearedForInterlude) {
                        // Rule 3: Voice gap detected while music continues -> Next pangti in same Shabad coming
                        lineBufferClearedForInterlude = true
                        wordsBuffer.clear()
                        _kirtanState.value = KirtanTrackingState.MUSIC_INTERLUDE_NEXT_LINE
                        _voiceStatusMessage.value = "Music interlude • Ready for next line in same Shabad..."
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
        // Long capture window when discovering a new Shabad; fast 1.5s commit when locked on ±12 pangtis
        val completeSilenceMs = if (isShabadLocked) 1500L else 4500L
        val possibleSilenceMs = if (isShabadLocked) 1100L else 3500L

        return Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "pa-IN")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "pa-IN")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, completeSilenceMs)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, possibleSilenceMs)
        }
    }

    override fun stopVoiceListening() {
        keepListeningLoop = false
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

    override fun savePersistedPdfCache(serializedData: String) {
        val ctx = appContext ?: return
        serverScope.launch(Dispatchers.IO) {
            try {
                File(ctx.filesDir, "saved_pdf_index.tsv").writeText(serializedData, Charsets.UTF_8)
            } catch (_: Exception) { }
        }
    }

    override fun loadPersistedPdfCache(): String {
        val ctx = appContext ?: return ""
        return try {
            val file = File(ctx.filesDir, "saved_pdf_index.tsv")
            if (file.exists()) file.readText(Charsets.UTF_8) else ""
        } catch (_: Exception) {
            ""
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

    override fun pickAndExtractPdfPages(onExtracted: (title: String, pages: List<String>) -> Unit) {
    }

    override fun startStreamingPdfPicker(
        onProgress: (currentPage: Int, totalPages: Int) -> Unit,
        onPageExtracted: (title: String, pageNum: Int, text: String) -> Unit,
        onComplete: (title: String) -> Unit
    ) {
        pdfBatchInvoker?.invoke(onProgress, onPageExtracted, onComplete)
    }

    fun streamPdfFromUri(
        context: Context,
        uri: Uri,
        onProgress: (Int, Int) -> Unit,
        onPageExtracted: (String, Int, String) -> Unit,
        onComplete: (String) -> Unit
    ) {
        serverScope.launch(Dispatchers.IO) {
            val title = queryDisplayName(context, uri)
            try {
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    PDDocument.load(stream, MemoryUsageSetting.setupTempFileOnly()).use { doc ->
                        val total = doc.numberOfPages
                        val stripper = PDFTextStripper().apply {
                            sortByPosition = true
                        }
                        for (p in 1..total) {
                            stripper.startPage = p
                            stripper.endPage = p
                            val pageText = Normalizer.normalize(stripper.getText(doc), Normalizer.Form.NFC)
                            onPageExtracted(title, p, pageText)
                            if (p % 10 == 0 || p == total) {
                                withContext(Dispatchers.Main) {
                                    onProgress(p, total)
                                }
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                e.printStackTrace()
            } finally {
                withContext(Dispatchers.Main) {
                    onComplete(title)
                }
            }
        }
    }

    private fun queryDisplayName(context: Context, uri: Uri): String {
        var name = uri.lastPathSegment ?: "Gurbani_Document.pdf"
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && cursor.moveToFirst()) {
                name = cursor.getString(idx) ?: name
            }
        }
        return name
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
    padding: 4vw;
    overflow: hidden;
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
  #meta {
    position: fixed;
    bottom: 2vh;
    right: 3vw;
    font-size: 1.3vw;
    color: #475569;
  }
</style>
</head>
<body>
  <div id="stage">
    <div id="gurmukhi">ੴ ਸਤਿਗੁਰ ਪ੍ਰਸਾਦਿ ॥</div>
    <div id="pronunciation">ikOankaar satigur prasaad ||</div>
    <div id="meanings"></div>
  </div>
  <div id="meta">Live Gurbani TV</div>
<script>
  function connect() {
    const ws = new WebSocket('ws://' + location.host + '/live');
    ws.onmessage = (event) => {
      const data = JSON.parse(event.data);
      const stage = document.getElementById('stage');
      if (data.isBlankScreen) {
        stage.style.opacity = '0';
        return;
      }
      stage.style.opacity = '1';
      document.getElementById('gurmukhi').textContent = data.gurmukhi || '';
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
