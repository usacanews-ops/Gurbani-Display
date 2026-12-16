package com.livegurbanitv.gurbanidisplay.platform

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.Bundle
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
import java.net.ServerSocket
import java.net.URL
import java.nio.ByteOrder
import java.text.Normalizer
import java.util.concurrent.CopyOnWriteArraySet
import java.util.zip.ZipInputStream
import kotlin.time.Duration.Companion.seconds

object AndroidPlatformServices : PlatformCastBridge {

    private var appContext: Context? = null
    private var activityRef: WeakReference<Activity>? = null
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

    private val _isStreamListening = MutableStateFlow(false)
    override val isStreamListening: StateFlow<Boolean> = _isStreamListening

    private val _streamStatusMessage = MutableStateFlow("Enter Kirtan stream URL & tap Listen to URL")
    override val streamStatusMessage: StateFlow<String> = _streamStatusMessage

    private val _isStreamAudioMuted = MutableStateFlow(false)
    override val isStreamAudioMuted: StateFlow<Boolean> = _isStreamAudioMuted

    private val _isOfflineVoiceModelReady = MutableStateFlow(false)
    override val isOfflineVoiceModelReady: StateFlow<Boolean> = _isOfflineVoiceModelReady

    private val _voiceModelDownloadProgress = MutableStateFlow(0f)
    override val voiceModelDownloadProgress: StateFlow<Float> = _voiceModelDownloadProgress

    private var serverEngine: EmbeddedServer<CIOApplicationEngine, CIOApplicationEngine.Configuration>? = null
    private val sessions = CopyOnWriteArraySet<DefaultWebSocketServerSession>()
    private var latestPayloadJson: String = Json.encodeToString(BroadcastPayload())
    private val serverScope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    private var speechRecognizer: SpeechRecognizer? = null
    private var muteRestoreJob: Job? = null
    private var restartCycleJob: Job? = null
    private var acousticWatchdogJob: Job? = null
    private var keepListeningLoop = false

    private var voskModel: Model? = null
    private var streamDecoderJob: Job? = null

    private var isShabadLocked = false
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
        checkOfflineModelInstalled()
    }

    private fun checkOfflineModelInstalled() {
        val ctx = appContext ?: return
        val modelDir = File(ctx.filesDir, "vosk-gurbani-model")
        _isOfflineVoiceModelReady.value = modelDir.exists() && (modelDir.listFiles()?.isNotEmpty() == true)
    }

    override fun downloadOfflineVoiceModel() {
        val ctx = appContext ?: return
        if (_voiceModelDownloadProgress.value > 0f) return

        serverScope.launch(Dispatchers.IO) {
            try {
                _streamStatusMessage.value = "Downloading stream decoder model (42 MB)..."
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

                _streamStatusMessage.value = "Unpacking stream decoder..."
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
                _streamStatusMessage.value = "Stream Decoder Ready! Tap LISTEN TO URL."
            } catch (e: Exception) {
                _voiceModelDownloadProgress.value = 0f
                _streamStatusMessage.value = "Download failed: ${e.message}"
            }
        }
    }

    override fun toggleStreamAudioMute() {
        _isStreamAudioMuted.value = !_isStreamAudioMuted.value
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

    /**
     * Connects to a live Internet Kirtan audio stream URL, decodes compressed frames via MediaExtractor + MediaCodec,
     * resamples PCM to 16 kHz mono, transcribes via Vosk, and pushes only verified Gurbani words to VoiceShabadMatcher.
     */
    override fun startStreamUrlListening(streamUrl: String) {
        val ctx = appContext ?: return
        val modelDir = File(ctx.filesDir, "vosk-gurbani-model")
        if (!modelDir.exists() || modelDir.listFiles().isNullOrEmpty()) {
            _streamStatusMessage.value = "Tap 'Download Stream Decoder Now' above first."
            return
        }

        if (_isStreamListening.value) return
        stopVoiceListening()

        _isStreamListening.value = true
        wordsBuffer.clear()
        _liveRecognizedSpeech.value = ""
        _kirtanState.value = if (isShabadLocked)
            KirtanTrackingState.LOCKED_SHABAD_FAST_3_4
        else
            KirtanTrackingState.GLOBAL_DISCOVERY_LONG
        _streamStatusMessage.value = "Connecting to stream URL..."

        streamDecoderJob?.cancel()
        streamDecoderJob = serverScope.launch(Dispatchers.IO) {
            var extractor: MediaExtractor? = null
            var codec: MediaCodec? = null
            var recognizer: Recognizer? = null
            var audioTrack: AudioTrack? = null

            try {
                if (voskModel == null) {
                    voskModel = Model(modelDir.absolutePath)
                }
                recognizer = Recognizer(voskModel, 16000.0f)

                extractor = MediaExtractor()
                val headers = mapOf(
                    "User-Agent" to "LiveGurbaniTV/1.0",
                    "Icy-MetaData" to "0"
                )
                extractor.setDataSource(streamUrl, headers)

                var audioTrackIndex = -1
                var audioFormat: MediaFormat? = null
                for (i in 0 until extractor.trackCount) {
                    val fmt = extractor.getTrackFormat(i)
                    val mime = fmt.getString(MediaFormat.KEY_MIME) ?: ""
                    if (mime.startsWith("audio/")) {
                        audioTrackIndex = i
                        audioFormat = fmt
                        break
                    }
                }

                if (audioTrackIndex < 0 || audioFormat == null) {
                    _streamStatusMessage.value = "No audio track found at URL."
                    _isStreamListening.value = false
                    return@launch
                }

                extractor.selectTrack(audioTrackIndex)
                val mime = audioFormat.getString(MediaFormat.KEY_MIME)!!
                var sampleRate = if (audioFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE))
                    audioFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE) else 44100
                var channelCount = if (audioFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT))
                    audioFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT) else 2

                codec = MediaCodec.createDecoderByType(mime)
                codec.configure(audioFormat, null, null, 0)
                codec.start()

                fun createMonitorTrack(rate: Int, channels: Int): AudioTrack {
                    val chMask = if (channels == 1) AudioFormat.CHANNEL_OUT_MONO else AudioFormat.CHANNEL_OUT_STEREO
                    val bufSize = AudioTrack.getMinBufferSize(rate, chMask, AudioFormat.ENCODING_PCM_16BIT).coerceAtLeast(4096)
                    return AudioTrack.Builder()
                        .setAudioAttributes(
                            AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_MEDIA)
                                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                                .build()
                        )
                        .setAudioFormat(
                            AudioFormat.Builder()
                                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                                .setSampleRate(rate)
                                .setChannelMask(chMask)
                                .build()
                        )
                        .setBufferSizeInBytes(bufSize * 2)
                        .setTransferMode(AudioTrack.MODE_STREAM)
                        .build()
                        .apply { play() }
                }

                audioTrack = createMonitorTrack(sampleRate, channelCount)
                _streamStatusMessage.value = "Listening Live ($sampleRate Hz) • Filtering Gurbani Only..."

                val bufferInfo = MediaCodec.BufferInfo()
                val jsonParser = Json { ignoreUnknownKeys = true }
                val resampleAccumulator = ShortArray(4096)
                var resampleCount = 0

                while (isActive && _isStreamListening.value) {
                    val inIndex = codec.dequeueInputBuffer(10000L)
                    if (inIndex >= 0) {
                        val inBuf = codec.getInputBuffer(inIndex)
                        if (inBuf != null) {
                            val sampleSize = extractor.readSampleData(inBuf, 0)
                            if (sampleSize < 0) {
                                // Live stream temporarily stalled or ended; signal EOS and break
                                codec.queueInputBuffer(inIndex, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            } else {
                                codec.queueInputBuffer(inIndex, 0, sampleSize, extractor.sampleTime, 0)
                                extractor.advance()
                            }
                        }
                    }

                    val outIndex = codec.dequeueOutputBuffer(bufferInfo, 10000L)
                    if (outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        val newFmt = codec.outputFormat
                        if (newFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                            sampleRate = newFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        }
                        if (newFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                            channelCount = newFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        }
                        try {
                            audioTrack?.stop()
                            audioTrack?.release()
                        } catch (_: Exception) { }
                        audioTrack = createMonitorTrack(sampleRate, channelCount)
                    } else if (outIndex >= 0) {
                        val outBuf = codec.getOutputBuffer(outIndex)
                        if (outBuf != null && bufferInfo.size > 0) {
                            outBuf.position(bufferInfo.offset)
                            outBuf.limit(bufferInfo.offset + bufferInfo.size)

                            val pcmBytes = ByteArray(bufferInfo.size)
                            outBuf.get(pcmBytes)

                            // Optional live audio playback on phone speaker (respects Mute toggle)
                            if (!_isStreamAudioMuted.value) {
                                audioTrack?.write(pcmBytes, 0, pcmBytes.size, AudioTrack.WRITE_NON_BLOCKING)
                            }

                            // Downmix stereo -> mono and resample to 16,000 Hz for Vosk
                            val shortBuf = java.nio.ByteBuffer.wrap(pcmBytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                            val totalShorts = shortBuf.remaining()
                            val frames = totalShorts / channelCount.coerceAtLeast(1)
                            val step = sampleRate.toDouble() / 16000.0
                            var pos = 0.0

                            while (pos.toInt() < frames) {
                                val frameIdx = pos.toInt()
                                val sampleVal = if (channelCount >= 2) {
                                    val l = shortBuf.get(frameIdx * channelCount).toInt()
                                    val r = shortBuf.get(frameIdx * channelCount + 1).toInt()
                                    ((l + r) / 2).toShort()
                                } else {
                                    shortBuf.get(frameIdx)
                                }
                                resampleAccumulator[resampleCount++] = sampleVal
                                if (resampleCount >= 2048) {
                                    val isFinal = recognizer.acceptWaveForm(resampleAccumulator, resampleCount)
                                    resampleCount = 0
                                    val rawJson = if (isFinal) recognizer.result else recognizer.partialResult
                                    val key = if (isFinal) "text" else "partial"
                                    val heardRaw = runCatching {
                                        jsonParser.parseToJsonElement(rawJson).jsonObject[key]?.jsonPrimitive?.content
                                    }.getOrNull().orEmpty().trim()

                                    if (heardRaw.isNotEmpty()) {
                                        val gurmukhiChunk = devanagariToGurmukhi(heardRaw)
                                        val maxKeep = if (isShabadLocked) 3 else 15
                                        if (isFinal) {
                                            gurmukhiChunk.split(Regex("\\s+")).filter { it.isNotBlank() }.forEach { w ->
                                                wordsBuffer.addLast(w)
                                                while (wordsBuffer.size > maxKeep) wordsBuffer.removeFirst()
                                            }
                                            _liveRecognizedSpeech.value = wordsBuffer.joinToString(" ")
                                        } else {
                                            val combined = (wordsBuffer.toList() + gurmukhiChunk)
                                                .joinToString(" ")
                                                .split(Regex("\\s+"))
                                                .filter { it.isNotBlank() }
                                                .takeLast(maxKeep)
                                                .joinToString(" ")
                                            _liveRecognizedSpeech.value = combined
                                        }
                                    }
                                }
                                pos += step
                            }
                        }
                        codec.releaseOutputBuffer(outIndex, false)
                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            break
                        }
                    }
                }
            } catch (e: Exception) {
                _streamStatusMessage.value = "Stream error: ${e.message ?: "Check URL & Internet"}"
            } finally {
                try { audioTrack?.stop(); audioTrack?.release() } catch (_: Exception) { }
                try { codec?.stop(); codec?.release() } catch (_: Exception) { }
                try { extractor?.release() } catch (_: Exception) { }
                try { recognizer?.close() } catch (_: Exception) { }
                _isStreamListening.value = false
                if (_streamStatusMessage.value.startsWith("Listening")) {
                    _streamStatusMessage.value = "Stream stopped"
                }
            }
        }
    }

    override fun stopStreamUrlListening() {
        _isStreamListening.value = false
        streamDecoderJob?.cancel()
        _streamStatusMessage.value = "Stream stopped"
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
                '\u0905' -> '\u0A05'; '\u0906' -> '\u0A06'; '\u0907' -> '\u0A07'; '\u0908' -> '\u0A08'
                '\u0909' -> '\u0A09'; '\u090A' -> '\u0A0A'; '\u090F' -> '\u0A0F'; '\u0910' -> '\u0A10'
                '\u0913' -> '\u0A13'; '\u0914' -> '\u0A14'; '\u0915' -> '\u0A15'; '\u0916' -> '\u0A16'
                '\u0917' -> '\u0A17'; '\u0918' -> '\u0A18'; '\u0919' -> '\u0A19'; '\u091A' -> '\u0A1A'
                '\u091B' -> '\u0A1B'; '\u091C' -> '\u0A1C'; '\u091D' -> '\u0A1D'; '\u091E' -> '\u0A1E'
                '\u091F' -> '\u0A1F'; '\u0920' -> '\u0A20'; '\u0921' -> '\u0A21'; '\u0922' -> '\u0A22'
                '\u0923' -> '\u0A23'; '\u0924' -> '\u0A24'; '\u0925' -> '\u0A25'; '\u0926' -> '\u0A26'
                '\u0927' -> '\u0A27'; '\u0928' -> '\u0A28'; '\u092A' -> '\u0A2A'; '\u092B' -> '\u0A2B'
                '\u092C' -> '\u0A2C'; '\u092D' -> '\u0A2D'; '\u092E' -> '\u0A2E'; '\u092F' -> '\u0A2F'
                '\u0930' -> '\u0A30'; '\u0932', '\u0933' -> '\u0A32'; '\u0935' -> '\u0A35'
                '\u0936', '\u0937' -> '\u0A36'; '\u0938' -> '\u0A38'; '\u0939' -> '\u0A39'
                '\u093E' -> '\u0A3E'; '\u093F' -> '\u0A3F'; '\u0940' -> '\u0A40'; '\u0941' -> '\u0A41'
                '\u0942' -> '\u0A42'; '\u0947' -> '\u0A47'; '\u0948' -> '\u0A48'; '\u094B' -> '\u0A4B'
                '\u094C' -> '\u0A4C'; '\u0902' -> '\u0A02'; '\u0901' -> '\u0A70'; '\u094D' -> '\u0A4D'
                else -> ch
            }
            sb.append(mapped)
        }
        return Normalizer.normalize(sb.toString(), Normalizer.Form.NFC)
    }

    override fun notifyMainShabadLocked(isLocked: Boolean) {
        isShabadLocked = isLocked
        if (isLocked) {
            wordsBuffer.clear()
            _kirtanState.value = KirtanTrackingState.LOCKED_SHABAD_FAST_3_4
            _voiceStatusMessage.value = "Shabad Locked • Matching initial 2–3 words (≥65%)"
            _streamStatusMessage.value = "Shabad Locked • Tracking initial 2–3 words (≥65%)"
        } else {
            _kirtanState.value = if (_isListening.value || _isStreamListening.value)
                KirtanTrackingState.GLOBAL_DISCOVERY_LONG else KirtanTrackingState.IDLE
        }
    }

    override fun forceNewShabadSearch() {
        isShabadLocked = false
        wordsBuffer.clear()
        _liveRecognizedSpeech.value = ""
        _kirtanState.value = KirtanTrackingState.GLOBAL_DISCOVERY_LONG
        _voiceStatusMessage.value = "New Shabad Mode • Listening for 6–8+ words (≥65%)..."
        _streamStatusMessage.value = "New Shabad Mode • Listening for 6–8+ words (≥65%)..."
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

        stopStreamUrlListening()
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
                                    "Shabad Locked • Tracking initial 2–3 words (≥65%)..."
                                KirtanTrackingState.MUSIC_INTERLUDE_NEXT_LINE ->
                                    "Music playing • Ready for initial 2–3 words of next line..."
                                else ->
                                    "Listening for 6–8+ words (≥65% match) across all Banis..."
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
                                val maxKeep = if (isShabadLocked) 3 else 15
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
                                val maxKeep = if (isShabadLocked) 3 else 15
                                best.split(Regex("\\s+")).filter { it.isNotBlank() }.forEach { w ->
                                    wordsBuffer.addLast(w)
                                    while (wordsBuffer.size > maxKeep) wordsBuffer.removeFirst()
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
                        wordsBuffer.clear()
                        _liveRecognizedSpeech.value = ""
                        _kirtanState.value = KirtanTrackingState.GLOBAL_DISCOVERY_LONG
                        _voiceStatusMessage.value = "Shabad ended • Listening for 6–8+ words of next Shabad..."
                    } else if (vocalGapMs >= 1600L && musicGapMs < 1600L && !lineBufferClearedForInterlude) {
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
