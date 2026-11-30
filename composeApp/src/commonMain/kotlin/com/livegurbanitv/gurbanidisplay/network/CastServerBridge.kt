package com.livegurbanitv.gurbanidisplay.network

import androidx.compose.ui.text.font.FontFamily
import com.livegurbanitv.gurbanidisplay.model.BroadcastPayload
import kotlinx.coroutines.flow.StateFlow

interface PlatformCastBridge {
    val isServerRunning: StateFlow<Boolean>
    val serverUrl: StateFlow<String>
    val connectedScreensCount: StateFlow<Int>

    val isListening: StateFlow<Boolean>
    val liveRecognizedSpeech: StateFlow<String>
    val voiceStatusMessage: StateFlow<String>
    val isOfflineVoiceModelReady: StateFlow<Boolean>
    val voiceModelDownloadProgress: StateFlow<Float>

    fun getGurmukhiFontFamily(): FontFamily = FontFamily.SansSerif

    fun loadBundledVersesJson(): String = ""
    fun savePersistedVersesJson(rawJson: String) {}
    fun loadPersistedVersesJson(): String = ""

    fun startLocalDisplayServer(port: Int = 8080)
    fun stopLocalDisplayServer()
    fun broadcastPangti(payload: BroadcastPayload)
    fun openWifiDirectOrCastSettings()
    fun pickAndExtractPdfPages(onExtracted: (title: String, pages: List<String>) -> Unit)

    fun startStreamingPdfPicker(
        onProgress: (currentPage: Int, totalPages: Int) -> Unit,
        onPageExtracted: (title: String, pageNum: Int, text: String) -> Unit,
        onComplete: (title: String) -> Unit
    ) {
    }

    fun downloadOfflineVoiceModel() {}
    fun startVoiceListening()
    fun stopVoiceListening()

    fun savePersistedPdfCache(serializedData: String) {}
    fun loadPersistedPdfCache(): String = ""
    fun saveSelectedMeaningLanguages(codes: List<String>) {}
    fun loadSelectedMeaningLanguages(): List<String> = listOf("pa", "en")
}

expect fun providePlatformCastBridge(): PlatformCastBridge
