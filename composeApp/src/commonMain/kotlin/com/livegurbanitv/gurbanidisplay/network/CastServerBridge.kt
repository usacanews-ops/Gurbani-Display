package com.livegurbanitv.gurbanidisplay.network

import com.livegurbanitv.gurbanidisplay.model.BroadcastPayload
import kotlinx.coroutines.flow.StateFlow

interface PlatformCastBridge {
    val isServerRunning: StateFlow<Boolean>
    val serverUrl: StateFlow<String>
    val connectedScreensCount: StateFlow<Int>

    val isListening: StateFlow<Boolean>
    val liveRecognizedSpeech: StateFlow<String>
    val voiceStatusMessage: StateFlow<String>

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
        // Default no-op for platforms using pickAndExtractPdfPages
    }

    fun startVoiceListening()
    fun stopVoiceListening()
}

expect fun providePlatformCastBridge(): PlatformCastBridge
