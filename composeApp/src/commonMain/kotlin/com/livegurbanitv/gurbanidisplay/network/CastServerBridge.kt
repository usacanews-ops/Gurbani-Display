package com.livegurbanitv.gurbanidisplay.network

import androidx.compose.ui.text.font.FontFamily
import com.livegurbanitv.gurbanidisplay.model.BroadcastPayload
import kotlinx.coroutines.flow.StateFlow

enum class KirtanTrackingState {
    IDLE,
    GLOBAL_DISCOVERY_LONG,    // Searching all Banis (long phrase) for a new Shabad
    LOCKED_SHABAD_FAST_3_4,   // Main Shabad found -> matching 3-4 words in ±12 pangtis
    MUSIC_INTERLUDE_NEXT_LINE // Voice paused, tabla/harmonium playing -> ready for next line in same Shabad
}

interface PlatformCastBridge {
    val isServerRunning: StateFlow<Boolean>
    val serverUrl: StateFlow<String>
    val connectedScreensCount: StateFlow<Int>

    val isListening: StateFlow<Boolean>
    val liveRecognizedSpeech: StateFlow<String>
    val voiceStatusMessage: StateFlow<String>
    val kirtanState: StateFlow<KirtanTrackingState>

    fun getGurmukhiFontFamily(): FontFamily = FontFamily.SansSerif

    fun loadBundledVersesJson(): String = ""
    fun savePersistedVersesJson(rawJson: String) {}
    fun loadPersistedVersesJson(): String = ""

    fun startLocalDisplayServer(port: Int = 51430)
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

    fun startVoiceListening()
    fun stopVoiceListening()
    fun notifyMainShabadLocked(isLocked: Boolean) {}
    fun forceNewShabadSearch() {}

    fun savePersistedPdfCache(serializedData: String) {}
    fun loadPersistedPdfCache(): String = ""
    fun saveSelectedMeaningLanguages(codes: List<String>) {}
    fun loadSelectedMeaningLanguages(): List<String> = listOf("pa", "en")
}

expect fun providePlatformCastBridge(): PlatformCastBridge
