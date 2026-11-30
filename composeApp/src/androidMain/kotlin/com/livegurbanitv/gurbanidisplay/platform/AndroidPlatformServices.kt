package com.livegurbanitv.gurbanidisplay.platform

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import com.livegurbanitv.gurbanidisplay.model.BroadcastPayload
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
import java.lang.ref.WeakReference
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.concurrent.CopyOnWriteArraySet
import kotlin.time.Duration.Companion.seconds

object AndroidPlatformServices : PlatformCastBridge {

    private var activityRef: WeakReference<Activity>? = null
    private var pdfBatchInvoker: ((onProgress: (Int, Int) -> Unit, onPageBatch: (title: String, pageNum: Int, text: String) -> Unit, onComplete: (String) -> Unit) -> Unit)? = null
    private var micRequester: (() -> Unit)? = null

    private val _isServerRunning = MutableStateFlow(false)
    override val isServerRunning: StateFlow<Boolean> = _isServerRunning

    private val _serverUrl = MutableStateFlow("http://192.168.43.1:8080")
    override val serverUrl: StateFlow<String> = _serverUrl

    private val _connectedScreensCount = MutableStateFlow(0)
    override val connectedScreensCount: StateFlow<Int> = _connectedScreensCount

    private val _isListening = MutableStateFlow(false)
    override val isListening: StateFlow<Boolean> = _isListening

    private val _liveRecognizedSpeech = MutableStateFlow("")
    override val liveRecognizedSpeech: StateFlow<String> = _liveRecognizedSpeech

    private val _voiceStatusMessage = MutableStateFlow("Tap the green microphone button to listen")
    override val voiceStatusMessage: StateFlow<String> = _voiceStatusMessage

    private var serverEngine: EmbeddedServer<CIOApplicationEngine, CIOApplicationEngine.Configuration>? = null
    private val sessions = CopyOnWriteArraySet<DefaultWebSocketServerSession>()
    private var latestPayloadJson: String = Json.encodeToString(BroadcastPayload())
    private val serverScope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    private var speechRecognizer: SpeechRecognizer? = null
    private var keepListeningLoop = false

    fun attachActivity(
        activity: Activity,
        launchPicker: (
            onProgress: (Int, Int) -> Unit,
            onPageBatch: (title: String, pageNum: Int, text: String) -> Unit,
            onComplete: (String) -> Unit
        ) -> Unit,
        requestMic: () -> Unit
    ) {
        activityRef = WeakReference(activity)
        pdfBatchInvoker = launchPicker
        micRequester = requestMic
    }

    fun onMicPermissionGranted() {
        startRecognitionInternal()
    }

    override fun startVoiceListening() {
        val act = activityRef?.get() ?: return
        val hasPerm = act.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (!hasPerm) {
            micRequester?.invoke()
            return
        }
        startRecognitionInternal()
    }

    override fun stopVoiceListening() {
        keepListeningLoop = false
        _isListening.value = false
        _voiceStatusMessage.value = "Listening stopped"
        activityRef?.get()?.runOnUiThread {
            speechRecognizer?.stopListening()
            speechRecognizer?.destroy()
            speechRecognizer = null
        }
    }

    private fun startRecognitionInternal() {
        val act = activityRef?.get() ?: return
        keepListeningLoop = true
        _isListening.value = true
        _voiceStatusMessage.value = "Listening in Punjabi (pa-IN)..."

        act.runOnUiThread {
            speechRecognizer?.destroy()
            speechRecognizer = SpeechRecognizer.createSpeechRecognizer(act).apply {
                setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) {
                        _voiceStatusMessage.value = "Listening to Raagi / Voice..."
                    }
                    override fun onBeginningOfSpeech() {
                        _voiceStatusMessage.value = "Hearing Shabad..."
                    }
                    override fun onRmsChanged(rmsdB: Float) {}
                    override fun onBufferReceived(buffer: ByteArray?) {}
                    override fun onEndOfSpeech() {}

                    override fun onPartialResults(partialResults: Bundle?) {
                        val best = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                        if (!best.isNullOrBlank()) {
                            _liveRecognizedSpeech.value = best
                        }
                    }

                    override fun onResults(results: Bundle?) {
                        val best = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                        if (!best.isNullOrBlank()) {
                            _liveRecognizedSpeech.value = best
                        }
                        if (keepListeningLoop) restartCycle()
                    }

                    override fun onError(error: Int) {
                        if (keepListeningLoop) restartCycle()
                    }

                    override fun onEvent(eventType: Int, params: Bundle?) {}
                })
                startListening(buildPunjabiSpeechIntent())
            }
        }
    }

    private fun restartCycle() {
        activityRef?.get()?.runOnUiThread {
            try {
                speechRecognizer?.startListening(buildPunjabiSpeechIntent())
            } catch (_: Exception) { }
        }
    }

    private fun buildPunjabiSpeechIntent(): Intent {
        return Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "pa-IN")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
        }
    }

    override fun startLocalDisplayServer(port: Int) {
        if (_isServerRunning.value) return
        _serverUrl.value = "http://${getLocalIpAddress()}:$port"

        serverScope.launch {
            try {
                serverEngine = embeddedServer(CIO, port = port, host = "0.0.0.0") {
                    install(WebSockets) {
                        pingPeriod = 15.seconds
                        timeout = 30.seconds
                    }
                    routing {
                        get("/") {
                            call.respondText(buildProjectorHtml(), ContentType.Text.Html)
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
                _isServerRunning.value = true
            } catch (_: Exception) {
                _isServerRunning.value = false
            }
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
        // Handled via startStreamingPdfPicker for large PDF safety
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
                            val pageText = stripper.getText(doc)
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
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            while (interfaces.hasMoreElements()) {
                val intf = interfaces.nextElement()
                val addrs = intf.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (!addr.isLoopbackAddress && addr is Inet4Address) {
                        return addr.hostAddress ?: "192.168.43.1"
                    }
                }
            }
        } catch (_: Exception) { }
        return "192.168.43.1"
    }

    private fun buildProjectorHtml(): String {
        return """
<!DOCTYPE html>
<html lang="pa">
<head>
<meta charset="UTF-8" />
<meta name="viewport" content="width=device-width, initial-scale=1.0" />
<title>Live Gurbani TV Display</title>
<style>
  * { box-sizing: border-box; margin: 0; padding: 0; }
  body {
    background: #060D1A;
    color: #FFFFFF;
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
    color: #FFD166;
    font-size: 5.2vw;
    font-weight: 700;
    line-height: 1.45;
    margin-bottom: 2.5vh;
    text-shadow: 0 4px 20px rgba(0,0,0,0.8);
  }
  #translit {
    color: #A5F3FC;
    font-size: 2.3vw;
    margin-bottom: 2vh;
  }
  #translation {
    color: #F8FAFC;
    font-size: 2.5vw;
    line-height: 1.4;
    max-width: 88vw;
  }
  #meta {
    position: fixed;
    bottom: 2vh;
    right: 3vw;
    font-size: 1.3vw;
    color: #94A3B8;
  }
</style>
</head>
<body>
  <div id="stage">
    <div id="gurmukhi">ੴ ਸਤਿਗੁਰ ਪ੍ਰਸਾਦਿ ॥</div>
    <div id="translit">Live Gurbani TV Display Connected</div>
    <div id="translation">Waiting for Shabad selection...</div>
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
      document.getElementById('gurmukhi').style.fontSize = (5.2 * (data.fontScale || 1)) + 'vw';
      document.getElementById('translit').textContent = data.transliteration || '';
      document.getElementById('translation').textContent = data.translation || '';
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
