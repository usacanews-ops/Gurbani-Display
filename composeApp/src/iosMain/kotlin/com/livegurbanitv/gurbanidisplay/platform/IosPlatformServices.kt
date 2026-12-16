package com.livegurbanitv.gurbanidisplay.platform

import com.livegurbanitv.gurbanidisplay.model.BroadcastPayload
import com.livegurbanitv.gurbanidisplay.network.KirtanTrackingState
import com.livegurbanitv.gurbanidisplay.network.PlatformCastBridge
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import platform.Foundation.NSURL
import platform.Foundation.NSUserDefaults
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationOpenSettingsURLString

object IosPlatformServices : PlatformCastBridge {
    private val _isServerRunning = MutableStateFlow(false)
    override val isServerRunning: StateFlow<Boolean> = _isServerRunning

    private val _serverUrl = MutableStateFlow("http://iphone-local.local:51430")
    override val serverUrl: StateFlow<String> = _serverUrl

    private val _connectedScreensCount = MutableStateFlow(0)
    override val connectedScreensCount: StateFlow<Int> = _connectedScreensCount

    private val _isListening = MutableStateFlow(false)
    override val isListening: StateFlow<Boolean> = _isListening

    private val _liveRecognizedSpeech = MutableStateFlow("")
    override val liveRecognizedSpeech: StateFlow<String> = _liveRecognizedSpeech

    private val _voiceStatusMessage = MutableStateFlow("Ready • Tap green button for Voice Search")
    override val voiceStatusMessage: StateFlow<String> = _voiceStatusMessage

    private val _kirtanState = MutableStateFlow(KirtanTrackingState.IDLE)
    override val kirtanState: StateFlow<KirtanTrackingState> = _kirtanState

    private val _isStreamListening = MutableStateFlow(false)
    override val isStreamListening: StateFlow<Boolean> = _isStreamListening

    private val _streamStatusMessage = MutableStateFlow("Enter Kirtan stream URL & tap Listen to URL")
    override val streamStatusMessage: StateFlow<String> = _streamStatusMessage

    private val _isStreamAudioMuted = MutableStateFlow(false)
    override val isStreamAudioMuted: StateFlow<Boolean> = _isStreamAudioMuted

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

    override fun startVoiceListening() {
        _isListening.value = true
        _voiceStatusMessage.value = "Listening on iOS..."
    }

    override fun stopVoiceListening() {
        _isListening.value = false
        _voiceStatusMessage.value = "Voice search ready"
    }

    override fun saveSelectedMeaningLanguages(codes: List<String>) {
        NSUserDefaults.standardUserDefaults.setObject(
            codes.take(3).joinToString(","),
            forKey = "meaning_langs"
        )
    }

    override fun loadSelectedMeaningLanguages(): List<String> {
        val raw = NSUserDefaults.standardUserDefaults.stringForKey("meaning_langs")
            ?: return listOf("pa", "en")
        return raw.split(",").filter { it.isNotBlank() }.take(3)
    }
}
