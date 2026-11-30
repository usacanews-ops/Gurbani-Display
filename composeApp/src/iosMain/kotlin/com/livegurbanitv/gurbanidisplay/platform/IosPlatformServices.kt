package com.livegurbanitv.gurbanidisplay.platform

import androidx.compose.ui.text.font.FontFamily
import com.livegurbanitv.gurbanidisplay.model.BroadcastPayload
import com.livegurbanitv.gurbanidisplay.network.PlatformCastBridge
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import platform.Foundation.NSURL
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationOpenSettingsURLString

actual fun provideGurmukhiFontFamily(): FontFamily = FontFamily.SansSerif

object IosPlatformServices : PlatformCastBridge {
    private val _isServerRunning = MutableStateFlow(false)
    override val isServerRunning: StateFlow<Boolean> = _isServerRunning

    private val _serverUrl = MutableStateFlow("http://iphone-local.local:8080")
    override val serverUrl: StateFlow<String> = _serverUrl

    private val _connectedScreensCount = MutableStateFlow(0)
    override val connectedScreensCount: StateFlow<Int> = _connectedScreensCount

    private val _isListening = MutableStateFlow(false)
    override val isListening: StateFlow<Boolean> = _isListening

    private val _liveRecognizedSpeech = MutableStateFlow("")
    override val liveRecognizedSpeech: StateFlow<String> = _liveRecognizedSpeech

    private val _voiceStatusMessage = MutableStateFlow("Tap Listen to start SFSpeechRecognizer")
    override val voiceStatusMessage: StateFlow<String> = _voiceStatusMessage

    private val _isOfflineVoiceModelReady = MutableStateFlow(true)
    override val isOfflineVoiceModelReady: StateFlow<Boolean> = _isOfflineVoiceModelReady

    private val _voiceModelDownloadProgress = MutableStateFlow(1f)
    override val voiceModelDownloadProgress: StateFlow<Float> = _voiceModelDownloadProgress

    override fun startLocalDisplayServer(port: Int) {
        _isServerRunning.value = true
    }

    override fun stopLocalDisplayServer() {
        _isServerRunning.value = false
    }

    override fun broadcastPangti(payload: BroadcastPayload) {
    }

    override fun openWifiDirectOrCastSettings() {
        val url = NSURL.URLWithString(UIApplicationOpenSettingsURLString)
        if (url != null) {
            UIApplication.sharedApplication.openURL(url)
        }
    }

    override fun pickAndExtractPdfPages(onExtracted: (title: String, pages: List<String>) -> Unit) {
    }

    override fun startVoiceListening() {
        _isListening.value = true
        _voiceStatusMessage.value = "Listening on iOS..."
    }

    override fun stopVoiceListening() {
        _isListening.value = false
        _voiceStatusMessage.value = "Stopped"
    }
}
