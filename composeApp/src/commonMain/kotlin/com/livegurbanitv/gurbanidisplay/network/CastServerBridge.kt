package com.livegurbanitv.gurbanidisplay.network

import androidx.compose.ui.text.font.FontFamily
import com.livegurbanitv.gurbanidisplay.model.BroadcastPayload
import kotlinx.coroutines.flow.StateFlow

enum class KirtanTrackingState {
    IDLE,
    GLOBAL_DISCOVERY_LONG,
    LOCKED_SHABAD_FAST_3_4,
    MUSIC_INTERLUDE_NEXT_LINE
}

interface PlatformCastBridge {
    val isServerRunning: StateFlow<Boolean>
    val serverUrl: StateFlow<String>
    val connectedScreensCount: StateFlow<Int>

    // Microphone Kirtan Listener State
    val isListening: StateFlow<Boolean>
    val liveRecognizedSpeech: StateFlow<String>
    val voiceStatusMessage: StateFlow<String>
    val kirtanState: StateFlow<KirtanTrackingState>

    // Internet Audio Stream URL State
    val isStreamListening: StateFlow<Boolean>
    val streamStatusMessage: StateFlow<String>
    val isStreamAudioMuted: StateFlow<Boolean>
    val isOfflineVoiceModelReady: StateFlow<Boolean>
    val voiceModelDownloadProgress: StateFlow<Float>

    fun getGurmukhiFontFamily(): FontFamily = FontFamily.SansSerif

    fun loadBundledVersesJson(): String = ""
    fun savePersistedVersesJson(rawJson: String) {}
    fun loadPersistedVersesJson(): String = ""

    fun startLocalDisplayServer(port: Int = 51430)
    fun stopLocalDisplayServer()
    fun broadcastPangti(payload: BroadcastPayload)
    fun openWifiDirectOrCastSettings()

    // Microphone Controls
    fun startVoiceListening()
    fun stopVoiceListening()
    fun notifyMainShabadLocked(isLocked: Boolean) {}
    fun forceNewShabadSearch() {}

    // Internet Audio Stream URL Controls
    fun downloadOfflineVoiceModel() {}
    fun startStreamUrlListening(streamUrl: String) {}
    fun stopStreamUrlListening() {}
    fun toggleStreamAudioMute() {}
    fun saveLastStreamUrl(url: String) {}
    fun loadLastStreamUrl(): String = ""

    fun saveSelectedMeaningLanguages(codes: List<String>) {}
    fun loadSelectedMeaningLanguages(): List<String> = listOf("pa", "en")
}

expect fun providePlatformCastBridge(): PlatformCastBridge
