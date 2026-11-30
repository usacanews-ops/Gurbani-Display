package com.livegurbanitv.gurbanidisplay.platform

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.net.Uri
import android.provider.OpenableColumns
import android.provider.Settings
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import com.livegurbanitv.gurbanidisplay.model.BroadcastPayload
import com.livegurbanitv.gurbanidisplay.network.PlatformCastBridge
import com.livegurbanitv.gurbanidisplay.pdf.GurmukhiLineFormatter
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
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
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.vosk.Model
import org.vosk.Recognizer
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.lang.ref.WeakReference
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.URL
import java.text.Normalizer
import java.util.concurrent.CopyOnWriteArraySet
import java.util.zip.ZipInputStream
import kotlin.time.Duration.Companion.seconds

object AndroidPlatformServices : PlatformCastBridge {

    private var appContext: Context? = null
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

    private val _isOfflineVoiceModelReady = MutableStateFlow(false)
    override val isOfflineVoiceModelReady: StateFlow<Boolean> = _isOfflineVoiceModelReady

    private val _voiceModelDownloadProgress = MutableStateFlow(0f)
    override val voiceModelDownloadProgress: StateFlow<Float> = _voiceModelDownloadProgress

    private var serverEngine: EmbeddedServer<CIOApplicationEngine, CIOApplicationEngine.Configuration>? = null
    private val sessions = CopyOnWriteArraySet<DefaultWebSocketServerSession>()
    private var latestPayloadJson: String = Json.encodeToString(BroadcastPayload())
    private val serverScope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    private var voskModel: Model? = null
    private var audioRecordJob: Job? = null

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
        checkOfflineModelInstalled()
    }

    private fun checkOfflineModelInstalled() {
        val ctx = appContext ?: return
        val modelDir = File(ctx.filesDir, "vosk-gurbani-model")
        _isOfflineVoiceModelReady.value = modelDir.exists() && (modelDir.listFiles()?.isNotEmpty() == true)
    }

    /**
     * Parses the embedded SriGuruGranthSahibJiDarpanEnglish.pdf from assets,
     * grouping Red (Gurmukhi), Black (Pronunciation), and Blue (Meaning) lines.
     */
    override fun extractEmbeddedDarpanPdf(
        onEntryExtracted: (docTitle: String, pageNum: Int, gurmukhi: String, pronunciation: String, meaning: String) -> Unit,
        onComplete: () -> Unit
    ) {
        val ctx = appContext ?: run {
            onComplete()
            return
        }
        try {
            val assets = ctx.assets.list("")?.toSet().orEmpty()
            if ("SriGuruGranthSahibJiDarpanEnglish.pdf" !in assets) {
                onComplete()
                return
            }

            val tempPdf = File(ctx.cacheDir, "embedded_darpan.pdf")
            if (!tempPdf.exists()) {
                ctx.assets.open("SriGuruGranthSahibJiDarpanEnglish.pdf").use { input ->
                    FileOutputStream(tempPdf).use { output -> input.copyTo(output) }
                }
            }

            val docTitle = "Sri Guru Granth Sahib Ji Darpan"
            PDDocument.load(tempPdf, MemoryUsageSetting.setupTempFileOnly()).use { doc ->
                val stripper = DarpanColorTextStripper()
                for (page in 1..doc.numberOfPages) {
                    stripper.resetPageBuffers()
                    stripper.startPage = page
                    stripper.endPage = page
                    stripper.getText(doc)

                    val entries = stripper.buildStructuredEntries()
                    for (entry in entries) {
                        val subLines = GurmukhiLineFormatter.segmentIntoPangtis(entry.gurmukhi)
                        subLines.forEachIndexed { idx, lineText ->
                            onEntryExtracted(
                                docTitle,
                                page,
                                lineText,
                                if (idx == 0) entry.pronunciation else "",
                                if (idx == 0) entry.meaning else ""
                            )
                        }
                    }
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        } finally {
            onComplete()
        }
    }

    private data class DarpanRow(
        val gurmukhi: String,
        val pronunciation: String,
        val meaning: String
    )

    private class DarpanColorTextStripper : PDFTextStripper() {
        private val redBuf = StringBuilder()
        private val blackBuf = StringBuilder()
        private val blueBuf = StringBuilder()
        private val rows = mutableListOf<DarpanRow>()
        private var lastColorTag = ""

        init {
            sortByPosition = true
        }

        fun resetPageBuffers() {
            redBuf.clear()
            blackBuf.clear()
            blueBuf.clear()
            rows.clear()
            lastColorTag = ""
        }

        override fun processTextPosition(text: TextPosition) {
            val unicode = text.unicode ?: return
            val color = graphicsState?.nonStrokingColor
            val rgb = runCatching { color?.toRGB() }.getOrNull() ?: 0
            val r = (rgb shr 16) and 0xFF
            val g = (rgb shr 8) and 0xFF
            val b = rgb and 0xFF

            val tag = when {
                r > 130 && g < 90 && b < 90 -> "RED"
                b > 110 && r < 95 -> "BLUE"
                else -> "BLACK"
            }

            // When a new RED Gurmukhi line starts after previous BLUE/BLACK blocks, flush previous row
            if (tag == "RED" && lastColorTag != "RED" && redBuf.isNotEmpty()) {
                flushCurrentRow()
            }
            lastColorTag = tag

            when (tag) {
                "RED" -> redBuf.append(unicode)
                "BLUE" -> blueBuf.append(unicode)
                else -> blackBuf.append(unicode)
            }
        }

        private fun flushCurrentRow() {
            val g = Normalizer.normalize(redBuf.toString().replace(Regex("\\s+"), " ").trim(), Normalizer.Form.NFC)
            val p = blackBuf.toString().replace(Regex("\\s+"), " ").trim()
            val m = blueBuf.toString().replace(Regex("\\s+"), " ").trim()
            if (g.isNotEmpty()) {
                rows.add(DarpanRow(gurmukhi = g, pronunciation = p, meaning = m))
            }
            redBuf.clear()
            blackBuf.clear()
            blueBuf.clear()
        }

        fun buildStructuredEntries(): List<DarpanRow> {
            flushCurrentRow()
            return rows.toList()
        }
    }

    override fun downloadOfflineVoiceModel() {
        val ctx = appContext ?: return
        if (_voiceModelDownloadProgress.value > 0f) return

        serverScope.launch(Dispatchers.IO) {
            try {
                _voiceStatusMessage.value = "Downloading offline neural voice model (42 MB)..."
                _voiceModelDownloadProgress.value = 0.05f

                val modelUrl = URL("https://alphacephei.com/vosk/models/vosk-model-small-hi-0.22.zip")
                val conn = (modelUrl.openConnection() as HttpURLConnection).apply {
                    connectTimeout = 15000
                    readTimeout = 30000
                    instanceFollowRedirects = true
                }
                val totalBytes = conn.contentLength.coerceAtLeast(42_000_000)
                val zipFile = File(ctx.cacheDir, "vosk_model.zip")

                BufferedInputStream(conn.inputStream).use { input ->
                    FileOutputStream(zipFile).use { output ->
                        val buf = ByteArray(16384)
                        var downloaded = 0L
                        var read: Int
                        while (input.read(buf).also { read = it } != -1) {
                            output.write(buf, 0, read)
                            downloaded += read
                            _voiceModelDownloadProgress.value = (downloaded.toFloat() / totalBytes).coerceIn(0.05f, 0.85f)
                        }
                    }
                }

                _voiceStatusMessage.value = "Unpacking offline voice engine..."
                val destDir = File(ctx.filesDir, "vosk-gurbani-model")
                if (destDir.exists()) destDir.deleteRecursively()
                destDir.mkdirs()

                ZipInputStream(zipFile.inputStream().buffered()).use { zis ->
                    var entry = zis.nextEntry
                    while (entry != null) {
                        val relPath = entry.name.substringAfter('/', "")
                        if (relPath.isNotEmpty()) {
                            val outFile = File(destDir, relPath)
                            if (entry.isDirectory) {
                                outFile.mkdirs()
                            } else {
                                outFile.parentFile?.mkdirs()
                                FileOutputStream(outFile).use { zis.copyTo(it) }
                            }
                        }
                        zis.closeEntry()
                        entry = zis.nextEntry
                    }
                }
                zipFile.delete()
                _voiceModelDownloadProgress.value = 1.0f
                _isOfflineVoiceModelReady.value = true
                _voiceStatusMessage.value = "Offline Voice Engine Ready! Tap green button to listen."
            } catch (e: Exception) {
                _voiceModelDownloadProgress.value = 0f
                _voiceStatusMessage.value = "Download failed: ${e.message}. Check internet and retry."
            }
        }
    }

    fun onMicPermissionGranted() {
        startVoiceListening()
    }

    @SuppressLint("MissingPermission")
    override fun startVoiceListening() {
        val act = activityRef?.get() ?: return
        val ctx = appContext ?: return
        val hasPerm = act.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (!hasPerm) {
            micRequester?.invoke()
            return
        }

        val modelDir = File(ctx.filesDir, "vosk-gurbani-model")
        if (!modelDir.exists() || modelDir.listFiles().isNullOrEmpty()) {
            _voiceStatusMessage.value = "Tap 'Download Offline Voice Engine Now' above first."
            return
        }

        if (_isListening.value) return
        _isListening.value = true
        _voiceStatusMessage.value = "Starting Kirtan / Slow Singing Listener..."

        audioRecordJob?.cancel()
        audioRecordJob = serverScope.launch(Dispatchers.IO) {
            var recorder: AudioRecord? = null
            var recognizer: Recognizer? = null
            try {
                if (voskModel == null) {
                    voskModel = Model(modelDir.absolutePath)
                }
                recognizer = Recognizer(voskModel, 16000.0f)

                val sampleRate = 16000
                val minBuf = AudioRecord.getMinBufferSize(
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                ).coerceAtLeast(4096)

                // VOICE_PERFORMANCE preserves slow raag alaaps and harmonium-accompanied vocals without aggressive AGC clipping
                recorder = AudioRecord(
                    MediaRecorder.AudioSource.VOICE_PERFORMANCE,
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    minBuf * 2
                )

                if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                    _voiceStatusMessage.value = "Microphone hardware busy."
                    _isListening.value = false
                    return@launch
                }

                recorder.startRecording()
                _voiceStatusMessage.value = "Listening to Slow Kirtan / Raag (Rolling Window Active)..."

                val buffer = ShortArray(2048)
                val jsonParser = Json { ignoreUnknownKeys = true }
                // Rolling window accumulates slow words across pauses & alaaps so slow singing isn't lost
                val rollingFinalWords = ArrayDeque<String>()

                while (isActive && _isListening.value) {
                    val readCount = recorder.read(buffer, 0, buffer.size)
                    if (readCount > 0) {
                        // Gentle software gain boost (1.8x) for distant stage singing
                        for (i in 0 until readCount) {
                            val boosted = (buffer[i] * 1.8f).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                            buffer[i] = boosted.toShort()
                        }

                        val isFinal = recognizer.acceptWaveForm(buffer, readCount)
                        val rawJson = if (isFinal) recognizer.result else recognizer.partialResult
                        val key = if (isFinal) "text" else "partial"
                        val heardRaw = runCatching {
                            jsonParser.parseToJsonElement(rawJson).jsonObject[key]?.jsonPrimitive?.content
                        }.getOrNull().orEmpty().trim()

                        if (heardRaw.isNotEmpty()) {
                            val gurmukhiChunk = devanagariToGurmukhi(heardRaw)
                            if (isFinal) {
                                gurmukhiChunk.split(Regex("\\s+")).filter { it.isNotBlank() }.forEach { w ->
                                    rollingFinalWords.addLast(w)
                                    while (rollingFinalWords.size > 16) rollingFinalWords.removeFirst()
                                }
                                _liveRecognizedSpeech.value = rollingFinalWords.joinToString(" ")
                            } else {
                                val combined = (rollingFinalWords.toList() + gurmukhiChunk)
                                    .takeLast(16)
                                    .joinToString(" ")
                                _liveRecognizedSpeech.value = combined
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                _voiceStatusMessage.value = "Audio engine error: ${e.message}"
            } finally {
                try {
                    recorder?.stop()
                    recorder?.release()
                } catch (_: Exception) { }
                try {
                    recognizer?.close()
                } catch (_: Exception) { }
                _isListening.value = false
            }
        }
    }

    override fun stopVoiceListening() {
        _isListening.value = false
        audioRecordJob?.cancel()
        _voiceStatusMessage.value = "Listening stopped"
    }

    private fun devanagariToGurmukhi(input: String): String {
        val cleaned = input
            .replace("\u0916\u093C", "\u0A59")
            .replace("\u0917\u093C", "\u0A5A")
            .replace("\u091C\u093C", "\u0A5B")
            .replace("\u0921\u093C", "\u0A5C")
            .replace("\u0922\u093C", "\u0A5C")
            .replace("\u092B\u093C", "\u0A5E")

        val sb = StringBuilder(cleaned.length)
        for (ch in cleaned) {
            val mapped = when (ch) {
                '\u0905' -> '\u0A05'
                '\u0906' -> '\u0A06'
                '\u0907' -> '\u0A07'
                '\u0908' -> '\u0A08'
                '\u0909' -> '\u0A09'
                '\u090A' -> '\u0A0A'
                '\u090F' -> '\u0A0F'
                '\u0910' -> '\u0A10'
                '\u0913' -> '\u0A13'
                '\u0914' -> '\u0A14'
                '\u0915' -> '\u0A15'
                '\u0916' -> '\u0A16'
                '\u0917' -> '\u0A17'
                '\u0918' -> '\u0A18'
                '\u0919' -> '\u0A19'
                '\u091A' -> '\u0A1A'
                '\u091B' -> '\u0A1B'
                '\u091C' -> '\u0A1C'
                '\u091D' -> '\u0A1D'
                '\u091E' -> '\u0A1E'
                '\u091F' -> '\u0A1F'
                '\u0920' -> '\u0A20'
                '\u0921' -> '\u0A21'
                '\u0922' -> '\u0A22'
                '\u0923' -> '\u0A23'
                '\u0924' -> '\u0A24'
                '\u0925' -> '\u0A25'
                '\u0926' -> '\u0A26'
                '\u0927' -> '\u0A27'
                '\u0928' -> '\u0A28'
                '\u092A' -> '\u0A2A'
                '\u092B' -> '\u0A2B'
                '\u092C' -> '\u0A2C'
                '\u092D' -> '\u0A2D'
                '\u092E' -> '\u0A2E'
                '\u092F' -> '\u0A2F'
                '\u0930' -> '\u0A30'
                '\u0932', '\u0933' -> '\u0A32'
                '\u0935' -> '\u0A35'
                '\u0936', '\u0937' -> '\u0A36'
                '\u0938' -> '\u0A38'
                '\u0939' -> '\u0A39'
                '\u093E' -> '\u0A3E'
                '\u093F' -> '\u0A3F'
                '\u0940' -> '\u0A40'
                '\u0941' -> '\u0A41'
                '\u0942' -> '\u0A42'
                '\u0947' -> '\u0A47'
                '\u0948' -> '\u0A48'
                '\u094B' -> '\u0A4B'
                '\u094C' -> '\u0A4C'
                '\u0902' -> '\u0A02'
                '\u0901' -> '\u0A70'
                '\u094D' -> '\u0A4D'
                else -> ch
            }
            sb.append(mapped)
        }
        return Normalizer.normalize(sb.toString(), Normalizer.Form.NFC)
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

    // Trilinear Darpan TV Display: Red Gurmukhi, Black Pronunciation, Blue Meaning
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
    <div id="pronunciation">Ik-oankaar satgur parsaad.</div>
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
